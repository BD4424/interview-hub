import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, Input, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ActivityItem, ActivityType, HistoryApi } from '../core/history.api';

/**
 * Unified history: full-length mock tests + conversational mock interviews, newest first.
 * Use this in place of the old history list on the Dashboard and on "Practice & mock interviews":
 *   <app-recent-activity [limit]="5" />
 *   <app-recent-activity [limit]="20" [showFilter]="true" title="History" />
 */
// Adjust these two lines if your routes differ.
const LINKS: Record<ActivityType, (id: number) => any[]> = {
  MOCK_TEST: id => ['/mock-tests', id],
  INTERVIEW: id => ['/practice', id],
};

@Component({
  selector: 'app-recent-activity',
  standalone: true,
  imports: [RouterLink, DatePipe, DecimalPipe],
  template: `
    <section class="act">
      <header class="act-head">
        @if (title) { <h3>{{ title }}</h3> }
        @if (showFilter) {
          <div class="act-filter" role="tablist" aria-label="Filter history">
            @for (f of filters; track f.value) {
              <button type="button" role="tab" [attr.aria-selected]="filter() === f.value"
                      [class.on]="filter() === f.value" (click)="setFilter(f.value)">{{ f.label }}</button>
            }
          </div>
        }
      </header>

      @if (loading()) {
        <p class="act-muted">Loading history…</p>
      } @else if (error()) {
        <p class="act-err">{{ error() }} <button type="button" class="act-link" (click)="load()">Retry</button></p>
      } @else if (!items().length) {
        <p class="act-muted">No mock tests or practice sessions yet.</p>
      } @else {
        <ul class="act-list">
          @for (it of items(); track it.type + '-' + it.id) {
            <li>
              <a class="act-row" [routerLink]="link(it)">
                <span class="act-badge" [class.mt]="it.type === 'MOCK_TEST'">{{ it.type === 'MOCK_TEST' ? 'Mock test' : 'Session' }}</span>
                <span class="act-main">
                  <span class="act-title">{{ it.title }}</span>
                  <span class="act-meta">
                    {{ (it.finishedAt ?? it.startedAt) | date:'d MMM y, h:mm a' }}
                    @if (it.questionCount) { · {{ it.questionCount }} questions }
                  </span>
                </span>
                <span class="act-right">
                  @if (it.score !== null) { <span class="act-score" [class.ok]="it.score >= 7" [class.warn]="it.score >= 5 && it.score < 7" [class.bad]="it.score < 5">{{ it.score | number:'1.0-1' }}/10</span> }
                  <span class="act-status" [attr.data-s]="it.status">{{ statusLabel(it) }}</span>
                </span>
              </a>
            </li>
          }
        </ul>
      }
    </section>
  `,
  styles: [`
    .act-head { display:flex; justify-content:space-between; align-items:center; gap:.75rem; flex-wrap:wrap; margin-bottom:.75rem; }
    .act-head h3 { margin:0; font-size:1.05rem; }
    .act-filter { display:flex; gap:.25rem; background: var(--surface-2, rgba(148,163,184,.08)); padding:.2rem; border-radius:.6rem; }
    .act-filter button { border:none; background:transparent; color:inherit; padding:.3rem .65rem; border-radius:.45rem; cursor:pointer; font:inherit; font-size:.8rem; }
    .act-filter button.on { background: var(--primary, #7c5cff); color:#fff; }
    .act-list { list-style:none; margin:0; padding:0; display:flex; flex-direction:column; gap:.5rem; }
    .act-row { display:flex; align-items:center; gap:.75rem; padding:.7rem .85rem; border-radius:.7rem; text-decoration:none; color:inherit;
               border:1px solid var(--border, rgba(148,163,184,.2)); background: var(--surface, transparent); min-width:0; }
    .act-row:hover, .act-row:focus-visible { border-color: var(--primary, #7c5cff); outline:none; }
    .act-badge { flex:none; font-size:.7rem; font-weight:600; padding:.2rem .5rem; border-radius:999px;
                 background: rgba(56,189,248,.15); color:#38bdf8; }
    .act-badge.mt { background: rgba(124,92,255,.18); color: var(--primary, #a78bfa); }
    .act-main { display:flex; flex-direction:column; min-width:0; flex:1; }
    .act-title { font-weight:600; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
    .act-meta { font-size:.78rem; opacity:.7; }
    .act-right { display:flex; align-items:center; gap:.5rem; flex:none; }
    .act-score { font-weight:700; } .act-score.ok { color:#22c55e; } .act-score.warn { color:#f59e0b; } .act-score.bad { color:#ef4444; }
    .act-status { font-size:.72rem; padding:.15rem .5rem; border-radius:999px; background: rgba(148,163,184,.15); }
    .act-status[data-s="COMPLETED"] { background: rgba(34,197,94,.15); color:#22c55e; }
    .act-status[data-s="IN_PROGRESS"], .act-status[data-s="ACTIVE"], .act-status[data-s="AWAITING_SELF_SCORE"] { background: rgba(245,158,11,.15); color:#f59e0b; }
    .act-muted { opacity:.7; } .act-err { color: var(--danger, #ef4444); }
    .act-link { background:none; border:none; color: var(--primary, #7c5cff); cursor:pointer; text-decoration:underline; font:inherit; }
  `]
})
export class RecentActivityComponent implements OnInit {
  @Input() limit = 5;
  @Input() title = 'Recent mock tests & interviews';
  @Input() showFilter = false;

  private api = inject(HistoryApi);
  items = signal<ActivityItem[]>([]);
  loading = signal(true);
  error = signal('');
  filter = signal<'ALL' | ActivityType>('ALL');
  filters = [
    { value: 'ALL' as const, label: 'All' },
    { value: 'MOCK_TEST' as const, label: 'Mock tests' },
    { value: 'INTERVIEW' as const, label: 'Practice sessions' },
  ];

  ngOnInit(): void { this.load(); }

  setFilter(f: 'ALL' | ActivityType): void { this.filter.set(f); this.load(); }

  load(): void {
    this.loading.set(true);
    this.error.set('');
    this.api.recent(this.limit, this.filter()).subscribe({
      next: r => { this.items.set(r); this.loading.set(false); },
      error: () => { this.error.set('Could not load history.'); this.loading.set(false); }
    });
  }

  link(it: ActivityItem): any[] { return LINKS[it.type](it.id); }

  statusLabel(it: ActivityItem): string {
    switch (it.status) {
      case 'COMPLETED': return 'Completed';
      case 'IN_PROGRESS': case 'ACTIVE': return 'Resume';
      case 'EVALUATING': return 'Grading…';
      case 'AWAITING_SELF_SCORE': return 'Self-score';
      case null: case undefined: return '';
      default: return it.status.charAt(0) + it.status.slice(1).toLowerCase().replace(/_/g, ' ');
    }
  }
}
