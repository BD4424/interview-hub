package com.prephub.planner;

import com.prephub.planner.PlannerDtos.CategoryStat;
import com.prephub.planner.PlannerDtos.DayPoint;
import com.prephub.planner.PlannerDtos.DaySummary;
import com.prephub.planner.PlannerDtos.DayView;
import com.prephub.planner.PlannerDtos.Insights;
import com.prephub.planner.PlannerDtos.LibraryItem;
import com.prephub.planner.PlannerDtos.Settings;
import com.prephub.planner.PlannerDtos.StatusRequest;
import com.prephub.planner.PlannerDtos.Task;
import com.prephub.planner.PlannerDtos.TaskRequest;
import com.prephub.planner.PlannerDtos.Template;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Service
public class PlannerService {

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

    public DayView day(LocalDate date) {
        List<Task> tasks = jdbc.query("SELECT * FROM planned_tasks WHERE task_date = ? ORDER BY sort_order, id",
            TASK, java.sql.Date.valueOf(date));
        List<Task> overdue = date.equals(today())
            ? jdbc.query("SELECT * FROM planned_tasks WHERE task_date < ? AND task_date >= ? AND carried_over = FALSE " +
                         "AND status IN ('TODO','IN_PROGRESS','PARTIAL') ORDER BY task_date DESC, id",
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
        String title = cleanTitle(r.title());
        LocalDate date = r.taskDate() == null ? today() : r.taskDate();
        String cat = cleanCategory(r.category());
        String pr = cleanPriority(r.priority());
        Integer est = r.estimateMin() == null ? null : PlannerMath.clamp(r.estimateMin(), 1, 1440);
        Integer next = jdbc.queryForObject("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM planned_tasks WHERE task_date = ?",
            Integer.class, java.sql.Date.valueOf(date));
        long id = insert(title, cat, date, pr, est, trimToNull(r.notes(), 1000), next == null ? 1 : next, null, 0);
        if (Boolean.TRUE.equals(r.saveAsTemplate())) saveTemplate(new Template(null, title, cat, pr, est));
        return get(id);
    }

    @Transactional
    public Task update(long id, TaskRequest r) {
        Task t = get(id);
        jdbc.update("UPDATE planned_tasks SET title = ?, category = ?, task_date = ?, priority = ?, estimate_min = ?, notes = ? WHERE id = ?",
            r.title() == null ? t.title() : cleanTitle(r.title()),
            r.category() == null ? t.category() : cleanCategory(r.category()),
            java.sql.Date.valueOf(r.taskDate() == null ? t.taskDate() : r.taskDate()),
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

    public void delete(long id) {
        if (jdbc.update("DELETE FROM planned_tasks WHERE id = ?", id) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
    }

    /** Re-use a past task (or re-tick a task) on another date as a fresh TODO. */
    @Transactional
    public Task copy(long id, LocalDate date) {
        Task t = get(id);
        return create(new TaskRequest(t.title(), t.category(), date == null ? today() : date, t.priority(),
            t.estimateMin(), null, false));
    }

    /** Move unfinished tasks forward; the originals stay on their day (history is honest) but are marked carried. */
    @Transactional
    public List<Task> carryOver(List<Long> ids, LocalDate to) {
        LocalDate target = to == null ? today() : to;
        List<Task> out = new ArrayList<>();
        for (Long id : ids) {
            Task t = get(id);
            if (t.carriedOver() || !PlannerMath.OPEN.contains(t.status())) continue;
            Integer next = jdbc.queryForObject("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM planned_tasks WHERE task_date = ?",
                Integer.class, java.sql.Date.valueOf(target));
            int pct = t.status().equals("TODO") ? 0 : t.progressPct();
            long newId = insert(t.title(), t.category(), target, t.priority(), t.estimateMin(), t.notes(),
                next == null ? 1 : next, t.id(), pct);
            if (pct > 0) jdbc.update("UPDATE planned_tasks SET status = 'IN_PROGRESS' WHERE id = ?", newId);
            jdbc.update("UPDATE planned_tasks SET carried_over = TRUE WHERE id = ?", t.id());
            out.add(get(newId));
        }
        return out;
    }

    @Transactional
    public List<Task> carryDay(LocalDate from, LocalDate to) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM planned_tasks WHERE task_date = ? AND carried_over = FALSE " +
            "AND status IN ('TODO','IN_PROGRESS','PARTIAL') ORDER BY sort_order, id", Long.class, java.sql.Date.valueOf(from));
        return carryOver(ids, to);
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

    /** Pinned templates first, then recently used task titles (last 90 days), with how often they got done. */
    public List<LibraryItem> library(String q) {
        String like = "%" + (q == null ? "" : q.trim().toLowerCase(Locale.ROOT)) + "%";
        Map<String, LibraryItem> byTitle = new LinkedHashMap<>();
        for (Template t : templates()) {
            if (!t.title().toLowerCase(Locale.ROOT).contains(like.replace("%", ""))) continue;
            byTitle.put(t.title().toLowerCase(Locale.ROOT),
                new LibraryItem(t.title(), t.category(), t.priority(), t.estimateMin(), t.id(), 0, 0, null, null));
        }
        jdbc.query("""
            SELECT p.title, p.category, p.priority, p.estimate_min, p.task_date, p.status, s.times, s.dones
            FROM planned_tasks p
            JOIN (SELECT LOWER(title) lt, MAX(id) max_id, COUNT(*) times,
                         SUM(CASE WHEN status = 'DONE' THEN 1 ELSE 0 END) dones
                  FROM planned_tasks WHERE task_date >= ? AND carried_from_id IS NULL GROUP BY LOWER(title)) s
              ON p.id = s.max_id
            WHERE LOWER(p.title) LIKE ?
            ORDER BY p.task_date DESC LIMIT 60
            """, rs -> {
            String key = rs.getString("title").toLowerCase(Locale.ROOT);
            LibraryItem prev = byTitle.get(key);
            byTitle.put(key, new LibraryItem(rs.getString("title"), rs.getString("category"), rs.getString("priority"),
                nInt(rs, "estimate_min"), prev == null ? null : prev.templateId(), rs.getInt("times"), rs.getInt("dones"),
                rs.getDate("task_date").toLocalDate(), rs.getString("status")));
        }, java.sql.Date.valueOf(today().minusDays(90)), like);
        return new ArrayList<>(byTitle.values());
    }

    /* ------------------------------------------------------------ insights */

    public Insights insights() {
        LocalDate today = today();
        int target = settings().dailyTargetPct();
        LocalDate from = today.minusDays(89);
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
        int plannedDays30 = (int) scores.subMap(today.minusDays(29), true, today, true).size();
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

        // Titles planned >= 2 times in 30 days that were rarely finished.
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
        return l.get(0);
    }

    private long insert(String title, String cat, LocalDate date, String pr, Integer est, String notes, int sort,
                        Long carriedFrom, int pct) {
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO planned_tasks (title, category, task_date, priority, estimate_min, notes, sort_order, carried_from_id, progress_pct, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title); ps.setString(2, cat); ps.setDate(3, java.sql.Date.valueOf(date)); ps.setString(4, pr);
            if (est == null) ps.setNull(5, Types.INTEGER); else ps.setInt(5, est);
            ps.setString(6, notes); ps.setInt(7, sort);
            if (carriedFrom == null) ps.setNull(8, Types.BIGINT); else ps.setLong(8, carriedFrom);
            ps.setInt(9, pct);
            ps.setTimestamp(10, Timestamp.from(Instant.now()));
            return ps;
        }, kh);
        return Objects.requireNonNull(kh.getKey()).longValue();
    }

    private static final RowMapper<Task> TASK = (rs, i) -> {
        Timestamp c = rs.getTimestamp("completed_at");
        long cf = rs.getLong("carried_from_id");
        Long carriedFrom = rs.wasNull() ? null : cf;
        return new Task(rs.getLong("id"), rs.getString("title"), rs.getString("category"),
            rs.getDate("task_date").toLocalDate(), rs.getString("priority"), rs.getString("status"),
            rs.getInt("progress_pct"), nInt(rs, "estimate_min"), nInt(rs, "actual_min"), rs.getString("notes"),
            rs.getInt("sort_order"), carriedFrom, rs.getBoolean("carried_over"), c == null ? null : c.toInstant());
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
