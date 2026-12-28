package com.prephub.planner;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class PlannerDtos {
    private PlannerDtos() {}

    public record Task(Long id, String title, String category, LocalDate taskDate, String priority, String status,
                       int progressPct, Integer estimateMin, Integer actualMin, String notes, int sortOrder,
                       Long carriedFromId, boolean carriedOver, Instant completedAt,
                       Long recurrenceId, String repeatLabel) {
        Task withRepeatLabel(String label) {
            return new Task(id, title, category, taskDate, priority, status, progressPct, estimateMin, actualMin, notes,
                    sortOrder, carriedFromId, carriedOver, completedAt, recurrenceId, label);
        }
    }

    /** repeatDays: null/empty = one-off task; otherwise e.g. ["MON","TUE",...] (all 7 = every day). */
    public record TaskRequest(String title, String category, LocalDate taskDate, String priority,
                              Integer estimateMin, String notes, Boolean saveAsTemplate, List<String> repeatDays) {}

    public record StatusRequest(String status, Integer progressPct, Integer actualMin, String notes) {}

    public record CopyRequest(LocalDate taskDate) {}

    public record CarryRequest(LocalDate fromDate, LocalDate toDate) {}

    public record RepeatRequest(List<String> days) {}

    public record Recurrence(Long id, String title, String category, String priority, Integer estimateMin,
                             List<String> days, String label, LocalDate startDate, LocalDate endDate, boolean active) {}

    public record RecurrenceRequest(String title, String category, String priority, Integer estimateMin, List<String> days) {}

    public record DaySummary(LocalDate date, int planned, int done, int partial, int inProgress, int todo,
                             int skipped, Integer score, int targetPct, boolean targetMet,
                             int plannedMinutes, int actualMinutes) {}

    public record DayView(LocalDate date, List<Task> tasks, DaySummary summary, List<Task> overdue) {}

    public record Template(Long id, String title, String category, String priority, Integer estimateMin) {}

    public record LibraryItem(String title, String category, String priority, Integer estimateMin,
                              Long templateId, int timesPlanned, int timesDone, LocalDate lastPlanned,
                              String lastStatus) {}

    public record DayPoint(LocalDate date, int planned, Integer score) {}

    public record CategoryStat(String category, int planned, int done, Integer avgScore) {}

    public record Insights(int targetPct, DaySummary today, Integer avg7, Integer prev7, Integer avg30,
                           int currentStreak, int bestStreak, int plannedDays30, int daysTargetMet30,
                           int totalPlanned30, int totalDone30, int totalPartial30, int totalSkipped30,
                           Double estimateAccuracy, List<CategoryStat> byCategory, List<DayPoint> series,
                           List<LibraryItem> oftenMissed, String verdict) {}

    public record Settings(int dailyTargetPct) {}
}
