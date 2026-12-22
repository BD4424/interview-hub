package com.prephub.history;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One history feed for both conversational mock interviews (interview_sessions)
 * and full-length mock tests (mock_tests), newest first.
 *
 * Column-tolerant on purpose: it reads SELECT * and picks the first column that exists
 * from a list of candidates, so small naming differences between migrations do not break it.
 * If one source fails, the other is still returned (and a warning is logged).
 */
@Service
public class ActivityHistoryService {

    private static final Logger log = LoggerFactory.getLogger(ActivityHistoryService.class);

    public record ActivityItem(String type, Long id, String title, String status, Double score,
                               Integer questionCount, Instant startedAt, Instant finishedAt, Instant sortAt) {}

    private final JdbcTemplate jdbc;

    public ActivityHistoryService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<ActivityItem> recent(int limit, String type) {
        int lim = Math.max(1, Math.min(limit, 100));
        String t = type == null ? "ALL" : type.toUpperCase(Locale.ROOT);
        List<ActivityItem> all = new ArrayList<>();
        if (t.equals("ALL") || t.equals("MOCK_TEST")) all.addAll(load("mock_tests", "MOCK_TEST", lim));
        if (t.equals("ALL") || t.equals("INTERVIEW")) all.addAll(load("interview_sessions", "INTERVIEW", lim));
        all.sort(Comparator.comparing(ActivityItem::sortAt, Comparator.nullsLast(Comparator.reverseOrder()))
                           .thenComparing(ActivityItem::id, Comparator.reverseOrder()));
        return all.size() > lim ? all.subList(0, lim) : all;
    }

    private List<ActivityItem> load(String table, String kind, int limit) {
        try {
            return jdbc.query("SELECT * FROM " + table + " ORDER BY id DESC LIMIT ?", (rs, i) -> map(rs, kind), limit);
        } catch (Exception e) {
            log.warn("History: could not read {} ({}). It will be missing from the feed.", table, e.getMessage());
            return List.of();
        }
    }

    private ActivityItem map(ResultSet rs, String kind) throws SQLException {
        Set<String> cols = columns(rs);
        Instant started = ts(rs, cols, "started_at", "created_at", "start_time");
        Instant finished = ts(rs, cols, "completed_at", "submitted_at", "ended_at", "finished_at", "end_time");
        Instant updated = ts(rs, cols, "updated_at");
        Instant sortAt = latest(started, finished, updated);
        String title = str(rs, cols, "title", "name");
        if (title == null || title.isBlank()) {
            title = kind.equals("MOCK_TEST") ? prettyScope(String.valueOf(str(rs, cols, "scope")))
                                             : sessionTitle(str(rs, cols, "session_type"));
        }
        return new ActivityItem(kind, rs.getLong("id"), title,
            str(rs, cols, "status", "state"),
            dbl(rs, cols, "overall_score", "score", "total_score", "final_score", "average_score"),
            integer(rs, cols, "question_count", "question_limit", "total_questions"),
            started, finished, sortAt);
    }

    static String prettyScope(String s) {
        return switch (s) {
            case "FULL", "FULL_BANK" -> "Full-length mock test";
            case "CUMULATIVE" -> "Cumulative mock test";
            case "SINGLE_TOPIC", "TOPIC" -> "Topic mock test";
            case "CUSTOM", "RETAKE" -> "Retake / custom mock test";
            default -> "Mock test (" + s.toLowerCase(Locale.ROOT).replace('_', ' ') + ")";
        };
    }

    static String sessionTitle(String type) {
        if (type == null) return "Practice session";
        return switch (type) {
            case "MOCK" -> "Mock interview";
            case "TOPIC" -> "Topic practice";
            case "COMPANY" -> "Company practice";
            case "TAG" -> "Tag practice";
            case "RANDOM" -> "Random practice";
            case "REVISION" -> "Revision session";
            case "SINGLE" -> "Single question";
            default -> "Practice session";
        };
    }

    private static Instant latest(Instant... xs) {
        Instant best = null;
        for (Instant x : xs) if (x != null && (best == null || x.isAfter(best))) best = x;
        return best;
    }

    private static Set<String> columns(ResultSet rs) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        Set<String> s = new HashSet<>();
        for (int i = 1; i <= md.getColumnCount(); i++) s.add(md.getColumnLabel(i).toLowerCase(Locale.ROOT));
        return s;
    }

    private static String pick(Set<String> cols, String... cands) {
        for (String c : cands) if (cols.contains(c)) return c;
        return null;
    }

    private static Instant ts(ResultSet rs, Set<String> cols, String... c) throws SQLException {
        String col = pick(cols, c);
        if (col == null) return null;
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }

    private static String str(ResultSet rs, Set<String> cols, String... c) throws SQLException {
        String col = pick(cols, c);
        return col == null ? null : rs.getString(col);
    }

    private static Double dbl(ResultSet rs, Set<String> cols, String... c) throws SQLException {
        String col = pick(cols, c);
        if (col == null) return null;
        double v = rs.getDouble(col);
        return rs.wasNull() ? null : v;
    }

    private static Integer integer(ResultSet rs, Set<String> cols, String... c) throws SQLException {
        String col = pick(cols, c);
        if (col == null) return null;
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v;
    }
}
