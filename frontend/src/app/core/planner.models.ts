export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'PARTIAL' | 'DONE' | 'SKIPPED';
export type TaskPriority = 'HIGH' | 'MEDIUM' | 'LOW';

export interface PlannedTask {
  id: number; title: string; category: string; taskDate: string; priority: TaskPriority; status: TaskStatus;
  progressPct: number; estimateMin: number | null; actualMin: number | null; notes: string | null;
  sortOrder: number; carriedFromId: number | null; carriedOver: boolean; completedAt: string | null;
}

export interface TaskRequest {
  title?: string; category?: string; taskDate?: string; priority?: TaskPriority;
  estimateMin?: number | null; notes?: string | null; saveAsTemplate?: boolean;
}

export interface StatusRequest { status: TaskStatus; progressPct?: number | null; actualMin?: number | null; notes?: string | null; }

export interface DaySummary {
  date: string; planned: number; done: number; partial: number; inProgress: number; todo: number; skipped: number;
  score: number | null; targetPct: number; targetMet: boolean; plannedMinutes: number; actualMinutes: number;
}

export interface DayView { date: string; tasks: PlannedTask[]; summary: DaySummary; overdue: PlannedTask[]; }

export interface TaskTemplate { id: number | null; title: string; category: string; priority: TaskPriority; estimateMin: number | null; }

export interface LibraryItem {
  title: string; category: string; priority: TaskPriority; estimateMin: number | null; templateId: number | null;
  timesPlanned: number; timesDone: number; lastPlanned: string | null; lastStatus: TaskStatus | null;
}

export interface DayPoint { date: string; planned: number; score: number | null; }
export interface CategoryStat { category: string; planned: number; done: number; avgScore: number | null; }

export interface PlannerInsights {
  targetPct: number; today: DaySummary; avg7: number | null; prev7: number | null; avg30: number | null;
  currentStreak: number; bestStreak: number; plannedDays30: number; daysTargetMet30: number;
  totalPlanned30: number; totalDone30: number; totalPartial30: number; totalSkipped30: number;
  estimateAccuracy: number | null; byCategory: CategoryStat[]; series: DayPoint[]; oftenMissed: LibraryItem[]; verdict: string;
}

export interface PlannerSettings { dailyTargetPct: number; }

/** yyyy-mm-dd in the browser's local time zone. */
export function isoDate(d: Date = new Date()): string {
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${d.getFullYear()}-${m}-${day}`;
}

export function addDays(iso: string, days: number): string {
  const [y, m, d] = iso.split('-').map(Number);
  const dt = new Date(y, m - 1, d);
  dt.setDate(dt.getDate() + days);
  return isoDate(dt);
}
