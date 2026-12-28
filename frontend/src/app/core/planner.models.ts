export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'PARTIAL' | 'DONE' | 'SKIPPED';
export type TaskPriority = 'HIGH' | 'MEDIUM' | 'LOW';
export type DayCode = 'MON' | 'TUE' | 'WED' | 'THU' | 'FRI' | 'SAT' | 'SUN';
export type RepeatPreset = 'NONE' | 'DAILY' | 'WEEKDAYS' | 'WEEKENDS' | 'CUSTOM';

export const DAY_CODES: DayCode[] = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'];
export const DAY_SHORT: Record<DayCode, string> = { MON: 'M', TUE: 'T', WED: 'W', THU: 'T', FRI: 'F', SAT: 'S', SUN: 'S' };
export const DAY_NAME: Record<DayCode, string> = { MON: 'Monday', TUE: 'Tuesday', WED: 'Wednesday', THU: 'Thursday', FRI: 'Friday', SAT: 'Saturday', SUN: 'Sunday' };

export function presetDays(p: RepeatPreset, custom: DayCode[] = []): DayCode[] {
  switch (p) {
    case 'DAILY': return [...DAY_CODES];
    case 'WEEKDAYS': return ['MON', 'TUE', 'WED', 'THU', 'FRI'];
    case 'WEEKENDS': return ['SAT', 'SUN'];
    case 'CUSTOM': return DAY_CODES.filter(d => custom.includes(d));
    default: return [];
  }
}

export interface PlannedTask {
  id: number; title: string; category: string; taskDate: string; priority: TaskPriority; status: TaskStatus;
  progressPct: number; estimateMin: number | null; actualMin: number | null; notes: string | null;
  sortOrder: number; carriedFromId: number | null; carriedOver: boolean; completedAt: string | null;
  recurrenceId: number | null; repeatLabel: string | null;
}

export interface TaskRequest {
  title?: string; category?: string; taskDate?: string; priority?: TaskPriority;
  estimateMin?: number | null; notes?: string | null; saveAsTemplate?: boolean; repeatDays?: DayCode[] | null;
}

export interface StatusRequest { status: TaskStatus; progressPct?: number | null; actualMin?: number | null; notes?: string | null; }

export interface Recurrence {
  id: number; title: string; category: string; priority: TaskPriority; estimateMin: number | null;
  days: DayCode[]; label: string; startDate: string; endDate: string | null; active: boolean;
}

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
