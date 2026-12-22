package com.prephub.planner;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlannerMathTest {

    @Test void contributionByStatus() {
        assertEquals(100, PlannerMath.contribution("DONE", 0));
        assertEquals(40, PlannerMath.contribution("PARTIAL", 40));
        assertEquals(0, PlannerMath.contribution("SKIPPED", 80));
        assertEquals(0, PlannerMath.contribution("TODO", 0));
    }

    @Test void normalisePartial() {
        assertArrayEquals(new Object[]{"PARTIAL", 50}, PlannerMath.normalise("PARTIAL", null));
        assertArrayEquals(new Object[]{"DONE", 100}, PlannerMath.normalise("partial", 100));
        assertArrayEquals(new Object[]{"DONE", 100}, PlannerMath.normalise("DONE", 10));
        assertArrayEquals(new Object[]{"TODO", 0}, PlannerMath.normalise("TODO", 70));
        assertThrows(IllegalArgumentException.class, () -> PlannerMath.normalise("NOPE", 0));
    }

    @Test void dayScoreAverages() {
        assertNull(PlannerMath.dayScore(List.of()));
        assertEquals(50, PlannerMath.dayScore(List.of(new int[]{100}, new int[]{0}, new int[]{50})));
    }

    @Test void streakSkipsRestDaysAndUnfinishedToday() {
        LocalDate t = LocalDate.of(2026, 10, 15);
        TreeMap<LocalDate, Integer> s = new TreeMap<>();
        s.put(t.minusDays(5), 40);
        s.put(t.minusDays(4), 90);
        s.put(t.minusDays(3), 85);   // day -2 is a rest day
        s.put(t.minusDays(1), 100);
        s.put(t, 30);                // today still in progress
        assertEquals(3, PlannerMath.currentStreak(s, t, 80));
        assertEquals(3, PlannerMath.bestStreak(s, t, 80));
        s.put(t, 80);
        assertEquals(4, PlannerMath.currentStreak(s, t, 80));
    }

    @Test void verdictMentionsTarget() {
        assertTrue(PlannerMath.verdict(70, 50, 80, 7, 4).contains("70% vs your 80%"));
        assertTrue(PlannerMath.verdict(null, null, 80, 0, 0).startsWith("No tasks"));
    }
}
