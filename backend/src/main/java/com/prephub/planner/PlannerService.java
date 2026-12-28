package com.prephub.planner;

import com.prephub.planner.PlannerDtos.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class PlannerService {

    /** How far back missed occurrences of repeating tasks are filled in (they count as not done). */
    private static final int BACKFILL_DAYS = 89;

    private final JdbcTemplate jdbc;
    private final ZoneId zone;

    public PlannerService(JdbcTemplate jdbc, @Value("${prephub.timezone:Asia/Kolkata}") String zone) {
        this.jdbc = jdbc;
        this.zone = ZoneId.of(zone);
    }

    LocalDate today() { return LocalDate.now(zone); }

    /* ------------------------------------------------------------ settings */

    public Settings settings() {
        Integer t = jdbc.queryForObject("SELECT daily_target_pct FROM planner_settings WHERE id = 1", Integer.class);
        return new Settings(t == null ? 80 : t);
    }

    public Settings updateSettings(Settings s) {
        int v = PlannerMath.clamp(s.dailyTargetPct(), 10, 100);
        jdbc.update("UPDATE planner_settings SET daily_target_pct = ? WHERE id = 1", v);
        return new Settings(v);
    }

    /* ------------------------------------------------------------ day view */

    @Transactional
    public DayView day(LocalDate date) {
        materialize(date, date);
        List<Task> tasks = withLabels(jdbc.query("SELECT * FROM planned_tasks WHERE task_date = ? ORDER BY sort_order, id",
                TASK, java.sql.Date.valueOf(date)));
        // Repeating tasks are not "overdue": tomorrow has its own occurrence.
        List<Task> overdue = date.equals(today())
                ? jdbc.query("SELECT * FROM planned_tasks WHERE task_date < ? AND task_date >= ? AND carried_over = FALSE " +
                        "AND recurrence_id IS NULL AND status IN ('TODO','IN_PROGRESS','PARTIAL') ORDER BY task_date DESC, id",
                TASK, java.sql.Date.valueOf(date), java.sql.Date.valueOf(date.minusDays(14)))
                : List.of();
        return new DayView(date, tasks, summarise(date, tasks, settings().dailyTargetPct()), overdue);
    }

    static DaySummary summarise(LocalDate date, List<Task> tasks, int target) {
        int done = 0, partial = 0, inProg = 0, todo = 0, skipped = 0, plannedMin = 0, actualMin = 0;
        List<int[]> contribs = new ArrayList<>();
        for (Task t : tasks) {
            switch (t.status()) {
                case "DONE" -> done++;
                case "PARTIAL" -> partial++;
                case "IN_PROGRESS" -> inProg++;
                case "SKIPPED" -> skipped++;
                default -> todo++;
            }
            contribs.add(new int[]{PlannerMath.contribution(t.status(), t.progressPct())});
            if (t.estimateMin() != null) plannedMin += t.estimateMin();
            if (t.actualMin() != null) actualMin += t.actualMin();
        }
        Integer score = PlannerMath.dayScore(contribs);
        return new DaySummary(date, tasks.size(), done, partial, inProg, todo, skipped, score, target,
                score != null && score >= target, plannedMin, actualMin);
    }

    /* ------------------------------------------------------------ CRUD */

    @Transactional
    public Task create(TaskRequest r) {
        LocalDate date = r.taskDate() == null ? today() : r.taskDate();
        if (r.repeatDays() != null && !r.repeatDays().isEmpty()) {
            Recurrence rec = createRecurrence(new RecurrenceRequest(r.title(), r.category(), r.priority(), r.estimateMin(), r.repeatDays()), date);
            if (Boolean.TRUE.equals(r.saveAsTemplate()))
                saveTemplate(new Template(null, rec.title(), rec.category(), rec.priority(), rec.estimateMin()));
            // Return the occurrence on the chosen date, or the next one if that weekday isn't included.
            LocalDate first = nextOccurrence(PlannerMath.mask(rec.days()), date);
            materialize(first, first);
            List<Task> l = jdbc.query("SELECT * FROM planned_tasks WHERE recurrence_id = ? AND task_date = ?", TASK,
                    rec.id(), java.sql.Date.valueOf(first));
            return l.isEmpty() ? null : l.get(0).withRepeatLabel(rec.label());
        }
        String title = cleanTitle(r.title());
        String cat = cleanCategory(r.category());
        String pr = cleanPriority(r.priority());
        Integer est = r.estimateMin() == null ? null : PlannerMath.clamp(r.estimateMin(), 1, 1440);
        long id = insert(title, cat, date, pr, est, trimToNull(r.notes(), 1000), nextSort(date), null, 0, null);
        if (Boolean.TRUE.equals(r.saveAsTemplate())) saveTemplate(new Template(null, title, cat, pr, est));
        return get(id);
    }

    @Transactional
    public Task update(long id, TaskRequest r) {
        Task t = get(id);
        jdbc.update("UPDATE planned_tasks SET title = ?, category = ?, task_date = ?, priority = ?, estimate_min = ?, notes = ? WHERE id = ?",
                r.title() == null ? t.title() : cleanTitle(r.title()),
                r.category() == null ? t.category() : cleanCategory(r.category()),
                java.sql.Date.valueOf(r.taskDate() == null || t.recurrenceId() != null ? t.taskDate() : r.taskDate()),
                r.priority() == null ? t.priority() : cleanPriority(r.priority()),
                r.estimateMin() == null ? t.estimateMin() : Integer.valueOf(PlannerMath.clamp(r.estimateMin(), 1, 1440)),
                r.notes() == null ? t.notes() : trimToNull(r.notes(), 1000), id);
        return get(id);
    }

    @Transactional
    public Task setStatus(long id, StatusRequest r) {
        get(id);
        Object[] n;
        try { n = PlannerMath.normalise(r.status(), r.progressPct()); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
        String status = (String) n[0];
        int pct = (Integer) n[1];
        Timestamp completed = status.equals("DONE") ? Timestamp.from(Instant.now()) : null;
        jdbc.update("UPDATE planned_tasks SET status = ?, progress_pct = ?, completed_at = ?, " +
                        "actual_min = COALESCE(?, actual_min), notes = COALESCE(?, notes) WHERE id = ?",
                status, pct, completed,
                r.actualMin() == null ? null : PlannerMath.clamp(r.actualMin(), 0, 1440),
                trimToNull(r.notes(), 1000), id);
        return get(id);
    }

    /** Deleting one occurrence of a repeating task only removes that day; the rule keeps going. */
    @Transactional
    public void delete(long id) {
        Task t = get(id);
        if (t.recurrenceId() != null) addSkip(t.recurrenceId(), t.taskDate());
        jdbc.update("DELETE FROM planned_tasks WHERE id = ?", id);
    }

    /** Re-use a past task (or re-tick a task) on another date as a fresh one-off TODO. */
    @Transactional
    public Task copy(long id, LocalDate date) {
        Task t = get(id);
        return create(new TaskRequest(t.title(), t.category(), date == null ? today() : date, t.priority(),
                t.estimateMin(), null, false, null));
    }

    /** Move unfinished one-off tasks forward; the originals stay on their day (history is honest) but are marked carried. */
    @Transactional
    public List<Task> carryOver(List<Long> ids, LocalDate to) {
        LocalDate target = to == null ? today() : to;
        List<Task> out = new ArrayList<>();
        for (Long id : ids) {
            Task t = get(id);
            if (t.carriedOver() || t.recurrenceId() != null || !PlannerMath.OPEN.contains(t.status())) continue;
            int pct = t.status().equals("TODO") ? 0 : t.progressPct();
            long newId = insert(t.title(), t.category(), target, t.priority(), t.estimateMin(), t.notes(),
                    nextSort(target), t.id(), pct, null);
            if (pct > 0) jdbc.update("UPDATE planned_tasks SET status = 'IN_PROGRESS' WHERE id = ?", newId);
            jdbc.update("UPDATE planned_tasks SET carried_over = TRUE WHERE id = ?", t.id());
            out.add(get(newId));
        }
        return out;
    }

    @Transactional
    public List<Task> carryDay(LocalDate from, LocalDate to) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM planned_tasks WHERE task_date = ? AND carried_over = FALSE " +
                        "AND recurrence_id IS NULL AND status IN ('TODO','IN_PROGRESS','PARTIAL') ORDER BY sort_order, id",
                Long.class, java.sql.Date.valueOf(from));
        return carryOver(ids, to);
    }

    /* ------------------------------------------------------------ repeating tasks */

    public List<Recurrence> recurrences() {
        LocalDate today = today();
        return jdbc.query("SELECT * FROM task_recurrences WHERE end_date IS NULL OR end_date >= ? ORDER BY title",
                (rs, i) -> mapRecurrence(rs, today), java.sql.Date.valueOf(today));
    }

    @Transactional
    public Recurrence createRecurrence(RecurrenceRequest r, LocalDate start) {
        int mask = maskOrBadRequest(r.days());
        String title = cleanTitle(r.title());
        Integer est = r.estimateMin() == null ? null : PlannerMath.clamp(r.estimateMin(), 1, 1440);
        LocalDate from = start == null ? today() : start;
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO task_recurrences (title, category, priority, estimate_min, days_mask, start_date, created_at) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title); ps.setString(2, cleanCategory(r.category())); ps.setString(3, cleanPriority(r.priority()));
            if (est == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, est);
            ps.setInt(5, mask); ps.setDate(6, java.sql.Date.valueOf(from)); ps.setTimestamp(7, Timestamp.from(Instant.now()));
            return ps;
        }, kh);
        return recurrence(Objects.requireNonNull(kh.getKey()).longValue());
    }

    /** Turn an existing one-off task into a repeating one; that task becomes the first occurrence. */
    @Transactional
    public Task makeRepeating(long taskId, RepeatRequest r) {
        Task t = get(taskId);
        if (t.recurrenceId() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "This task already repeats");
        Recurrence rec = createRecurrence(new RecurrenceRequest(t.title(), t.category(), t.priority(), t.estimateMin(),
                r == null ? null : r.days()), t.taskDate());
        if (PlannerMath.matches(PlannerMath.mask(rec.days()), t.taskDate()))
            jdbc.update("UPDATE planned_tasks SET recurrence_id = ? WHERE id = ?", rec.id(), taskId);
        return get(taskId).withRepeatLabel(rec.label());
    }

    /** Change title/category/days. Untouched future occurrences (TODO, after today) follow the new rule. */
    @Transactional
    public Recurrence updateRecurrence(long id, RecurrenceRequest r) {
        Recurrence cur = recurrence(id);
        int mask = r.days() == null ? PlannerMath.mask(cur.days()) : maskOrBadRequest(r.days());
        String title = r.title() == null ? cur.title() : cleanTitle(r.title());
        String cat = r.category() == null ? cur.category() : cleanCategory(r.category());
        String pr = r.priority() == null ? cur.priority() : cleanPriority(r.priority());
        Integer est = r.estimateMin() == null ? cur.estimateMin() : Integer.valueOf(PlannerMath.clamp(r.estimateMin(), 1, 1440));
        jdbc.update("UPDATE task_recurrences SET title = ?, category = ?, priority = ?, estimate_min = ?, days_mask = ? WHERE id = ?",
                title, cat, pr, est, mask, id);
        java.sql.Date today = java.sql.Date.valueOf(today());
        jdbc.update("UPDATE planned_tasks SET title = ?, category = ?, priority = ?, estimate_min = ? " +
                "WHERE recurrence_id = ? AND task_date >= ? AND status = 'TODO'", title, cat, pr, est, id, today);
        List<Map<String, Object>> future = jdbc.queryForList(
                "SELECT id, task_date FROM planned_tasks WHERE recurrence_id = ? AND task_date > ? AND status = 'TODO'", id, today);
        for (Map<String, Object> row : future) {
            LocalDate d = ((java.sql.Date) row.get("task_date")).toLocalDate();
            if (!PlannerMath.matches(mask, d)) jdbc.update("DELETE FROM planned_tasks WHERE id = ?", ((Number) row.get("id")).longValue());
        }
        return recurrence(id);
    }

    /** Stop repeating from tomorrow. Past and today's occurrences stay (your history is kept). */
    @Transactional
    public void stopRecurrence(long id) {
        recurrence(id);
        LocalDate today = today();
        jdbc.update("UPDATE task_recurrences SET end_date = ? WHERE id = ?", java.sql.Date.valueOf(today), id);
        jdbc.update("DELETE FROM planned_tasks WHERE recurrence_id = ? AND task_date > ? AND status = 'TODO'",
                id, java.sql.Date.valueOf(today));
    }

    /**
     * Creates the planned_tasks rows for repeating tasks in [from, to] that don't exist yet.
     * Idempotent: guarded by the (recurrence_id, task_date) unique index and the skip list.
     */
    void materialize(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) return;
        List<Object[]> rules = jdbc.query(
                "SELECT * FROM task_recurrences WHERE start_date <= ? AND (end_date IS NULL OR end_date >= ?)",
                (rs, i) -> new Object[]{rs.getLong("id"), rs.getString("title"), rs.getString("category"), rs.getString("priority"),
                        nInt(rs, "estimate_min"), rs.getString("notes"), rs.getInt("days_mask"),
                        rs.getDate("start_date").toLocalDate(), rs.getDate("end_date") == null ? null : rs.getDate("end_date").toLocalDate()},
                java.sql.Date.valueOf(to), java.sql.Date.valueOf(from));
        if (rules.isEmpty()) return;
        Set<String> existing = new HashSet<>();
        jdbc.query("SELECT recurrence_id, task_date FROM planned_tasks WHERE recurrence_id IS NOT NULL AND task_date BETWEEN ? AND ?",
                (RowCallbackHandlerAdapter) rs -> existing.add(rs.getLong(1) + "|" + rs.getDate(2).toLocalDate()),
                java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
        jdbc.query("SELECT recurrence_id, task_date FROM task_recurrence_skips WHERE task_date BETWEEN ? AND ?",
                (RowCallbackHandlerAdapter) rs -> existing.add(rs.getLong(1) + "|" + rs.getDate(2).toLocalDate()),
                java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            for (Object[] r : rules) {
                long rid = (Long) r[0];
                if (!PlannerMath.applies((Integer) r[6], (LocalDate) r[7], (LocalDate) r[8], d)) continue;
                if (existing.contains(rid + "|" + d)) continue;
                try {
                    insert((String) r[1], (String) r[2], d, (String) r[3], (Integer) r[4], (String) r[5], nextSort(d), null, 0, rid);
                } catch (DataIntegrityViolationException race) {
                    // created concurrently by another request: fine
                }
            }
        }
    }

    /** Small functional alias so the lambda resolves to RowCallbackHandler unambiguously. */
    @FunctionalInterface
    interface RowCallbackHandlerAdapter extends org.springframework.jdbc.core.RowCallbackHandler {}

    private void addSkip(long recurrenceId, LocalDate date) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM task_recurrence_skips WHERE recurrence_id = ? AND task_date = ?",
                Integer.class, recurrenceId, java.sql.Date.valueOf(date));
        if (n == null || n == 0)
            jdbc.update("INSERT INTO task_recurrence_skips (recurrence_id, task_date) VALUES (?, ?)", recurrenceId, java.sql.Date.valueOf(date));
    }

    private Recurrence recurrence(long id) {
        List<Recurrence> l = jdbc.query("SELECT * FROM task_recurrences WHERE id = ?", (rs, i) -> mapRecurrence(rs, today()), id);
        if (l.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Repeating task not found");
        return l.get(0);
    }

    private static Recurrence mapRecurrence(ResultSet rs, LocalDate today) throws SQLException {
        int mask = rs.getInt("days_mask");
        java.sql.Date end = rs.getDate("end_date");
        LocalDate endDate = end == null ? null : end.toLocalDate();
        return new Recurrence(rs.getLong("id"), rs.getString("title"), rs.getString("category"), rs.getString("priority"),
                nInt(rs, "estimate_min"), PlannerMath.days(mask), PlannerMath.label(mask), rs.getDate("start_date").toLocalDate(),
                endDate, endDate == null || !endDate.isBefore(today));
    }

    private static LocalDate nextOccurrence(int mask, LocalDate from) {
        LocalDate d = from;
        for (int i = 0; i < 7 && !PlannerMath.matches(mask, d); i++) d = d.plusDays(1);
        return d;
    }

    private List<Task> withLabels(List<Task> tasks) {
        if (tasks.stream().noneMatch(t -> t.recurrenceId() != null)) return tasks;
        Map<Long, String> labels = new HashMap<>();
        jdbc.query("SELECT id, days_mask FROM task_recurrences",
                (RowCallbackHandlerAdapter) rs -> labels.put(rs.getLong(1), PlannerMath.label(rs.getInt(2))));
        return tasks.stream().map(t -> t.recurrenceId() == null ? t : t.withRepeatLabel(labels.get(t.recurrenceId()))).toList();
    }

    private static int maskOrBadRequest(List<String> days) {
        try { return PlannerMath.mask(days); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
    }

    /* ------------------------------------------------------------ templates / library */

    public List<Template> templates() {
        return jdbc.query("SELECT * FROM task_templates ORDER BY title", (rs, i) -> new Template(rs.getLong("id"),
                rs.getString("title"), rs.getString("category"), rs.getString("priority"), nInt(rs, "estimate_min")));
    }

    public Template saveTemplate(Template t) {
        String title = cleanTitle(t.title());
        int updated = jdbc.update("UPDATE task_templates SET category = ?, priority = ?, estimate_min = ? WHERE title = ?",
                cleanCategory(t.category()), cleanPriority(t.priority()), t.estimateMin(), title);
        if (updated == 0)
            jdbc.update("INSERT INTO task_templates (title, category, priority, estimate_min, created_at) VALUES (?, ?, ?, ?, ?)",
                    title, cleanCategory(t.category()), cleanPriority(t.priority()), t.estimateMin(), Timestamp.from(Instant.now()));
        return jdbc.queryForObject("SELECT * FROM task_templates WHERE title = ?", (rs, i) -> new Template(rs.getLong("id"),
                rs.getString("title"), rs.getString("category"), rs.getString("priority"), nInt(rs, "estimate_min")), title);
    }

    public void deleteTemplate(long id) { jdbc.update("DELETE FROM task_templates WHERE id = ?", id); }

    /** Pinned templates first, then recently used one-off task titles (last 90 days), with how often they got done. */
    public List<LibraryItem> library(String q) {
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        Map<String, LibraryItem> byTitle = new LinkedHashMap<>();
        for (Template t : templates()) {
            if (!t.title().toLowerCase(Locale.ROOT).contains(needle)) continue;
            byTitle.put(t.title().toLowerCase(Locale.ROOT),
                    new LibraryItem(t.title(), t.category(), t.priority(), t.estimateMin(), t.id(), 0, 0, null, null));
        }
        jdbc.query("""
            SELECT p.title, p.category, p.priority, p.estimate_min, p.task_date, p.status, s.times, s.dones
            FROM planned_tasks p
            JOIN (SELECT LOWER(title) lt, MAX(id) max_id, COUNT(*) times,
                         SUM(CASE WHEN status = 'DONE' THEN 1 ELSE 0 END) dones
                  FROM planned_tasks WHERE task_date >= ? AND carried_from_id IS NULL AND recurrence_id IS NULL
                  GROUP BY LOWER(title)) s
              ON p.id = s.max_id
            WHERE LOWER(p.title) LIKE ?
            ORDER BY p.task_date DESC LIMIT 60
            """, (RowCallbackHandlerAdapter) rs -> {
            String key = rs.getString("title").toLowerCase(Locale.ROOT);
            LibraryItem prev = byTitle.get(key);
            byTitle.put(key, new LibraryItem(rs.getString("title"), rs.getString("category"), rs.getString("priority"),
                    nInt(rs, "estimate_min"), prev == null ? null : prev.templateId(), rs.getInt("times"), rs.getInt("dones"),
                    rs.getDate("task_date").toLocalDate(), rs.getString("status")));
        }, java.sql.Date.valueOf(today().minusDays(90)), "%" + needle + "%");
        return new ArrayList<>(byTitle.values());
    }

    /* ------------------------------------------------------------ insights */

    @Transactional
    public Insights insights() {
        LocalDate today = today();
        int target = settings().dailyTargetPct();
        LocalDate from = today.minusDays(BACKFILL_DAYS);
        materialize(from, today);   // missed days of repeating tasks count as not done
        List<Task> tasks = jdbc.query("SELECT * FROM planned_tasks WHERE task_date BETWEEN ? AND ? ORDER BY task_date",
                TASK, java.sql.Date.valueOf(from), java.sql.Date.valueOf(today));

        Map<LocalDate, List<Task>> byDay = tasks.stream().collect(Collectors.groupingBy(Task::taskDate, TreeMap::new, Collectors.toList()));
        NavigableMap<LocalDate, Integer> scores = new TreeMap<>();
        byDay.forEach((d, ts) -> scores.put(d, summarise(d, ts, target).score()));

        Integer avg7 = avg(scores, today.minusDays(6), today);
        Integer prev7 = avg(scores, today.minusDays(13), today.minusDays(7));
        Integer avg30 = avg(scores, today.minusDays(29), today);

        List<Task> last30 = tasks.stream().filter(t -> !t.taskDate().isBefore(today.minusDays(29))).toList();
        int planned30 = last30.size();
        int done30 = (int) last30.stream().filter(t -> t.status().equals("DONE")).count();
        int partial30 = (int) last30.stream().filter(t -> t.status().equals("PARTIAL") || t.status().equals("IN_PROGRESS")).count();
        int skipped30 = (int) last30.stream().filter(t -> t.status().equals("SKIPPED")).count();
        int plannedDays30 = scores.subMap(today.minusDays(29), true, today, true).size();
        int metDays30 = (int) scores.subMap(today.minusDays(29), true, today, true).values().stream()
                .filter(s -> s != null && s >= target).count();

        long estSum = 0, actSum = 0;
        for (Task t : last30) if (t.status().equals("DONE") && t.estimateMin() != null && t.actualMin() != null) {
            estSum += t.estimateMin(); actSum += t.actualMin();
        }
        Double accuracy = estSum == 0 ? null : Math.round(actSum * 100.0 / estSum) / 100.0;

        Map<String, List<Task>> byCat = last30.stream().collect(Collectors.groupingBy(Task::category, TreeMap::new, Collectors.toList()));
        List<CategoryStat> cats = new ArrayList<>();
        byCat.forEach((c, ts) -> cats.add(new CategoryStat(c, ts.size(),
                (int) ts.stream().filter(t -> t.status().equals("DONE")).count(),
                PlannerMath.dayScore(ts.stream().map(t -> new int[]{PlannerMath.contribution(t.status(), t.progressPct())}).toList()))));
        cats.sort(Comparator.comparingInt(CategoryStat::planned).reversed());

        List<DayPoint> series = new ArrayList<>();
        for (LocalDate d = today.minusDays(29); !d.isAfter(today); d = d.plusDays(1)) {
            List<Task> ts = byDay.getOrDefault(d, List.of());
            series.add(new DayPoint(d, ts.size(), scores.get(d)));
        }

        // Titles planned >= 2 times in 30 days that were finished less than half the time (repeating tasks included).
        Map<String, List<Task>> byTitle = last30.stream().filter(t -> t.carriedFromId() == null)
                .collect(Collectors.groupingBy(t -> t.title().toLowerCase(Locale.ROOT)));
        List<LibraryItem> missed = byTitle.values().stream().filter(ts -> ts.size() >= 2)
                .map(ts -> {
                    Task last = ts.get(ts.size() - 1);
                    int dn = (int) ts.stream().filter(t -> t.status().equals("DONE")).count();
                    return new LibraryItem(last.title(), last.category(), last.priority(), last.estimateMin(), null,
                            ts.size(), dn, last.taskDate(), last.status());
                })
                .filter(li -> li.timesDone() * 2 < li.timesPlanned())
                .sorted(Comparator.comparingInt((LibraryItem li) -> li.timesPlanned() - li.timesDone()).reversed())
                .limit(5).toList();

        int carried7 = (int) tasks.stream().filter(t -> t.carriedOver() && !t.taskDate().isBefore(today.minusDays(6))).count();
        long days7 = scores.subMap(today.minusDays(6), true, today, true).size();
        long tasks7 = tasks.stream().filter(t -> !t.taskDate().isBefore(today.minusDays(6))).count();
        double perDay = days7 == 0 ? 0 : tasks7 / (double) days7;

        return new Insights(target, summarise(today, byDay.getOrDefault(today, List.of()), target), avg7, prev7, avg30,
                PlannerMath.currentStreak(scores, today, target), PlannerMath.bestStreak(scores, today, target),
                plannedDays30, metDays30, planned30, done30, partial30, skipped30, accuracy, cats, series, missed,
                PlannerMath.verdict(avg7, prev7, target, perDay, carried7));
    }

    private static Integer avg(NavigableMap<LocalDate, Integer> scores, LocalDate from, LocalDate to) {
        List<Integer> vals = scores.subMap(from, true, to, true).values().stream().filter(Objects::nonNull).toList();
        if (vals.isEmpty()) return null;
        return (int) Math.round(vals.stream().mapToInt(Integer::intValue).average().orElse(0));
    }

    /* ------------------------------------------------------------ helpers */

    public Task get(long id) {
        List<Task> l = jdbc.query("SELECT * FROM planned_tasks WHERE id = ?", TASK, id);
        if (l.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        return withLabels(l).get(0);
    }

    private int nextSort(LocalDate date) {
        Integer next = jdbc.queryForObject("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM planned_tasks WHERE task_date = ?",
                Integer.class, java.sql.Date.valueOf(date));
        return next == null ? 1 : next;
    }

    private long insert(String title, String cat, LocalDate date, String pr, Integer est, String notes, int sort,
                        Long carriedFrom, int pct, Long recurrenceId) {
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO planned_tasks (title, category, task_date, priority, estimate_min, notes, sort_order, carried_from_id, " +
                            "progress_pct, created_at, recurrence_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title); ps.setString(2, cat); ps.setDate(3, java.sql.Date.valueOf(date)); ps.setString(4, pr);
            if (est == null) ps.setNull(5, Types.INTEGER); else ps.setInt(5, est);
            ps.setString(6, notes); ps.setInt(7, sort);
            if (carriedFrom == null) ps.setNull(8, Types.BIGINT); else ps.setLong(8, carriedFrom);
            ps.setInt(9, pct);
            ps.setTimestamp(10, Timestamp.from(Instant.now()));
            if (recurrenceId == null) ps.setNull(11, Types.BIGINT); else ps.setLong(11, recurrenceId);
            return ps;
        }, kh);
        return Objects.requireNonNull(kh.getKey()).longValue();
    }

    private static final RowMapper<Task> TASK = (rs, i) -> {
        Timestamp c = rs.getTimestamp("completed_at");
        long cf = rs.getLong("carried_from_id");
        Long carriedFrom = rs.wasNull() ? null : cf;
        long rid = rs.getLong("recurrence_id");
        Long recurrenceId = rs.wasNull() ? null : rid;
        return new Task(rs.getLong("id"), rs.getString("title"), rs.getString("category"),
                rs.getDate("task_date").toLocalDate(), rs.getString("priority"), rs.getString("status"),
                rs.getInt("progress_pct"), nInt(rs, "estimate_min"), nInt(rs, "actual_min"), rs.getString("notes"),
                rs.getInt("sort_order"), carriedFrom, rs.getBoolean("carried_over"), c == null ? null : c.toInstant(),
                recurrenceId, null);
    };

    private static Integer nInt(ResultSet rs, String col) throws SQLException {
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v;
    }

    private static String cleanTitle(String t) {
        String s = t == null ? "" : t.trim().replaceAll("\\s+", " ");
        if (s.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Task title is required");
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static String cleanCategory(String c) {
        String s = c == null ? "" : c.trim();
        if (s.isEmpty()) return "General";
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    private static String cleanPriority(String p) {
        String s = p == null ? "MEDIUM" : p.trim().toUpperCase(Locale.ROOT);
        return PlannerMath.PRIORITIES.contains(s) ? s : "MEDIUM";
    }

    private static String trimToNull(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }
}
