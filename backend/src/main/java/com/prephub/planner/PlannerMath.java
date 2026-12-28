package com.prephub.planner;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

/** Pure scoring and repeat-rule logic for the planner (no Spring, easy to unit test). */
public final class PlannerMath {

    private PlannerMath() {}

    public static final Set<String> STATUSES = Set.of("TODO", "IN_PROGRESS", "PARTIAL", "DONE", "SKIPPED");
    public static final Set<String> OPEN = Set.of("TODO", "IN_PROGRESS", "PARTIAL");
    public static final Set<String> PRIORITIES = Set.of("HIGH", "MEDIUM", "LOW");

    public static final int EVERY_DAY = 0b1111111;
    public static final int WEEKDAYS = 0b0011111;
    public static final int WEEKENDS = 0b1100000;
    private static final String[] CODES = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};
    private static final String[] SHORT = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};

    /** How much one task contributes to the day, 0..100. DONE=100, PARTIAL/IN_PROGRESS=their %, TODO/SKIPPED=0. */
    public static int contribution(String status, int progressPct) {
        return switch (status) {
            case "DONE" -> 100;
            case "PARTIAL", "IN_PROGRESS" -> clamp(progressPct, 0, 100);
            default -> 0;
        };
    }

    /** Normalises a status/progress pair coming from the UI. Returns {status, pct}. */
    public static Object[] normalise(String status, Integer pct) {
        String s = status == null ? "TODO" : status.toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(s)) throw new IllegalArgumentException("Unknown status " + status);
        int p = pct == null ? -1 : clamp(pct, 0, 100);
        return switch (s) {
            case "DONE" -> new Object[]{"DONE", 100};
            case "TODO", "SKIPPED" -> new Object[]{s, 0};
            case "PARTIAL" -> {
                int v = p < 0 ? 50 : p;
                if (v >= 100) yield new Object[]{"DONE", 100};
                yield new Object[]{"PARTIAL", Math.max(v, 1)};
            }
            default -> new Object[]{"IN_PROGRESS", p < 0 ? 0 : Math.min(p, 99)};
        };
    }

    /** Day score = average contribution of the tasks planned that day; null when nothing was planned. */
    public static Integer dayScore(List<int[]> statusContribs) {
        if (statusContribs.isEmpty()) return null;
        long sum = 0;
        for (int[] c : statusContribs) sum += c[0];
        return (int) Math.round(sum / (double) statusContribs.size());
    }

    /**
     * Consecutive planned days (most recent first) whose score >= target.
     * Days with no tasks are rest days: they neither break nor extend the streak.
     * Today only counts if it already meets the target; otherwise counting starts from yesterday.
     */
    public static int currentStreak(NavigableMap<LocalDate, Integer> scores, LocalDate today, int target) {
        int streak = 0;
        for (Map.Entry<LocalDate, Integer> e : scores.descendingMap().entrySet()) {
            if (e.getKey().isAfter(today)) continue;
            Integer s = e.getValue();
            if (s == null) continue;
            if (e.getKey().equals(today) && s < target) continue;
            if (s >= target) streak++; else break;
        }
        return streak;
    }

    public static int bestStreak(NavigableMap<LocalDate, Integer> scores, LocalDate today, int target) {
        int best = 0, run = 0;
        for (Map.Entry<LocalDate, Integer> e : scores.entrySet()) {
            if (e.getKey().isAfter(today)) break;
            Integer s = e.getValue();
            if (s == null) continue;
            if (e.getKey().equals(today) && s < target) continue;
            if (s >= target) { run++; best = Math.max(best, run); } else run = 0;
        }
        return best;
    }

    /** Short, honest coaching line built from the numbers. */
    public static String verdict(Integer avg7, Integer prev7, int target, double avgTasksPerDay, int carriedCount) {
        if (avg7 == null) return "No tasks planned in the last 7 days. Add 2-3 realistic tasks for today to get going.";
        StringBuilder sb = new StringBuilder();
        if (avg7 >= target) sb.append("You're meeting your ").append(target).append("% target (")
                .append(avg7).append("% over 7 days).");
        else sb.append("You're at ").append(avg7).append("% vs your ").append(target)
                .append("% target over the last 7 days.");
        if (prev7 != null) {
            int d = avg7 - prev7;
            if (d >= 5) sb.append(" Up ").append(d).append(" pts from the week before.");
            else if (d <= -5) sb.append(" Down ").append(-d).append(" pts from the week before.");
            else sb.append(" Roughly steady vs the week before.");
        }
        if (avg7 < target && avgTasksPerDay > 5) sb.append(" You plan ~").append(Math.round(avgTasksPerDay))
                .append(" tasks/day; planning fewer may raise follow-through.");
        if (carriedCount >= 3) sb.append(" ").append(carriedCount).append(" tasks were carried forward this week; consider splitting big tasks.");
        return sb.toString();
    }

    /* ------------------------------------------------------------------ repeat rules */

    /** ["MON","WED"] -> bitmask. Throws if empty or unknown. */
    public static int mask(Collection<String> days) {
        if (days == null || days.isEmpty()) throw new IllegalArgumentException("Choose at least one day to repeat on");
        int m = 0;
        for (String d : days) {
            int i = Arrays.asList(CODES).indexOf(d == null ? "" : d.trim().toUpperCase(Locale.ROOT));
            if (i < 0) throw new IllegalArgumentException("Unknown day " + d);
            m |= 1 << i;
        }
        return m;
    }

    public static List<String> days(int mask) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 7; i++) if ((mask & (1 << i)) != 0) out.add(CODES[i]);
        return out;
    }

    public static boolean matches(int mask, LocalDate date) {
        return (mask & (1 << (date.getDayOfWeek().getValue() - 1))) != 0;
    }

    public static boolean applies(int mask, LocalDate start, LocalDate end, LocalDate date) {
        return !date.isBefore(start) && (end == null || !date.isAfter(end)) && matches(mask, date);
    }

    public static String label(int mask) {
        if (mask == EVERY_DAY) return "Every day";
        if (mask == WEEKDAYS) return "Weekdays";
        if (mask == WEEKENDS) return "Weekends";
        StringJoiner j = new StringJoiner(", ");
        for (int i = 0; i < 7; i++) if ((mask & (1 << i)) != 0) j.add(SHORT[i]);
        return j.toString();
    }

    static int bit(DayOfWeek d) { return 1 << (d.getValue() - 1); }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
