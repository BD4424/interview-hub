import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, Input, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { MockApi } from '../core/mock.api';
import { MockSummary } from '../core/mock.models';
import { SessionSummary } from '../core/models';

type ActivityType = 'MOCK_TEST' | 'INTERVIEW';
interface ActivityItem {
  type: ActivityType; id: number; title: string; status: string; score: number | null;
  detail: string; at: string; link: any[];
}

/**
 * Unified history: full-length mock tests (GET /mock-tests) + practice/mock-interview sessions (GET /sessions),
 * merged newest first. Uses the existing endpoints only; if one fails, the other still shows.
 */
@Component({
  selector: 'app-recent-activity',
  standalone: true,
  imports: [RouterLink, DatePipe, DecimalPipe],
  template: `
    <section class="act">
      @if (title || showFilter) {
        <header class="act-head">
          @if (title) { <h3>{{ title }}</h3> }
          @if (showFilter) {
            <div class="act-filter" role="tablist" aria-label="Filter history">
              @for (f of filters; track f.value) {
                <button type="button" role="tab" [attr.aria-selected]="filter() === f.value"
                        [class.on]="filter() === f.value" (click)="filter.set(f.value)">{{ f.label }}</button>
              }
            </div>
          }
        </header>
      }

      @if (loading()) {
        <p class="act-muted">Loading history…</p>
      } @else {
        @if (warning()) { <p class="act-warn">{{ warning() }}</p> }
        @if (!visible().length) {
          <p class="act-muted">No mock tests or practice sessions yet.</p>
        } @else {
          <ul class="act-list">
            @for (it of visible(); track it.type + '-' + it.id) {
              <li>
                <a class="act-row" [routerLink]="it.link">
                  <span class="act-badge" [class.mt]="it.type === 'MOCK_TEST'">{{ it.type === 'MOCK_TEST' ? 'Mock test' : 'Session' }}</span>
                  <span class="act-main">
                    <span class="act-title">{{ it.title }}</span>
                    <span class="act-meta">{{ it.at | date:'MMM d, h:mm a' }} · {{ it.detail }}</span>
                  </span>
                  <span class="act-right">
                    @if (it.score !== null) {
                      <span class="act-score" [class.ok]="it.score >= 7" [class.warn]="it.score >= 5 && it.score < 7" [class.bad]="it.score < 5">{{ it.score | number:'1.0-1' }}/10</span>
                    }
                    <span class="act-status" [attr.data-s]="it.status">{{ statusLabel(it.status) }}</span>
                  </span>
                </a>
              </li>
            }
          </ul>
        }
      }
    </section>
  `,
  styles: [`
    .act-head { display:flex; justify-content:space-between; align-items:center; gap:.75rem; flex-wrap:wrap; margin-bottom:.75rem; }
    .act-head h3 { margin:0; font-size:1.05rem; color: var(--ink); }
    .act-filter { display:flex; gap:.25rem; background: var(--bg-2); padding:.2rem; border-radius:10px; }
    .act-filter button { border:none; background:transparent; color: var(--ink-2); padding:.3rem .65rem; border-radius:8px; font-size:.8rem; font-weight:600; box-shadow:none; }
    .act-filter button.on { background: var(--grad); color:#fff; }
    .act-list { list-style:none; margin:0; padding:0; display:flex; flex-direction:column; gap:.5rem; }
    .act-row { display:flex; align-items:center; gap:.75rem; padding:.65rem .8rem; border-radius: var(--radius-sm); text-decoration:none; color: var(--ink);
               border:1px solid var(--line); background: var(--card); min-width:0; transition: border-color .15s; }
    .act-row:hover, .act-row:focus-visible { border-color: var(--brand); text-decoration:none; outline:none; }
    .act-badge { flex:none; font-size:.7rem; font-weight:700; padding:.15rem .5rem; border-radius:999px; background: var(--bg-2); color: var(--ink-2); }
    .act-badge.mt { background: var(--brand-soft); color: var(--brand-ink); }
    .act-main { display:flex; flex-direction:column; min-width:0; flex:1; }
    .act-title { font-weight:600; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
    .act-meta { font-size:.78rem; color: var(--muted); }
    .act-right { display:flex; align-items:center; gap:.5rem; flex:none; }
    .act-score { font-weight:700; font-size:.85rem; }
    .act-score.ok { color: var(--ok); } .act-score.warn { color: var(--warn); } .act-score.bad { color: var(--bad-2); }
    .act-status { font-size:.72rem; font-weight:600; padding:.15rem .5rem; border-radius:999px; background: var(--bg-2); color: var(--ink-2); }
    .act-status[data-s="COMPLETED"] { background: var(--ok-soft); color: var(--ok); }
    .act-status[data-s="IN_PROGRESS"], .act-status[data-s="ACTIVE"], .act-status[data-s="AWAITING_SELF_SCORE"] { background: var(--warn-soft); color: var(--warn); }
    .act-muted { color: var(--muted); margin:0; }
    .act-warn { color: var(--warn); font-size:.8rem; margin:0 0 .5rem; }
  `]
})
export class RecentActivityComponent implements OnInit {
  @Input() limit = 5;
  @Input() title = '';
  @Input() showFilter = false;

  private api = inject(ApiService);
  private mock = inject(MockApi);
  private all = signal<ActivityItem[]>([]);
  loading = signal(true);
  warning = signal('');
  filter = signal<'ALL' | ActivityType>('ALL');
  filters = [
    { value: 'ALL' as const, label: 'All' },
    { value: 'MOCK_TEST' as const, label: 'Mock tests' },
    { value: 'INTERVIEW' as const, label: 'Practice sessions' },
  ];

  visible(): ActivityItem[] {
    const f = this.filter();
    return this.all().filter(i => f === 'ALL' || i.type === f).slice(0, this.limit);
  }

  ngOnInit(): void {
    const failed: string[] = [];
    forkJoin({
      tests: this.mock.list().pipe(catchError(() => { failed.push('mock tests'); return of([] as MockSummary[]); })),
      sessions: this.api.sessions().pipe(catchError(() => { failed.push('practice sessions'); return of([] as SessionSummary[]); })),
    }).subscribe(({ tests, sessions }) => {
      const items: ActivityItem[] = [
        ...tests.map(t => ({
          type: 'MOCK_TEST' as const, id: t.id, title: t.title, status: t.status,
          score: t.overallScore ?? null,
          detail: `${t.answeredCount}/${t.questionCount} answered`,
          at: t.completedAt ?? t.submittedAt ?? t.startedAt,
          link: ['/mock-tests', t.id],
        })),
        ...sessions.map(s => ({
          type: 'INTERVIEW' as const, id: s.id, title: s.title, status: s.status,
          score: s.overallScore ?? null,
          detail: `${s.answered} answered`,
          at: s.completedAt ?? s.startedAt,
          link: ['/practice', s.id],
        })),
      ];
      items.sort((a, b) => new Date(b.at).getTime() - new Date(a.at).getTime());
      this.all.set(items);
      this.warning.set(failed.length ? `Couldn't load ${failed.join(' and ')}.` : '');
      this.loading.set(false);
    });
  }

  statusLabel(s: string): string {
    switch (s) {
      case 'COMPLETED': return 'Completed';
      case 'IN_PROGRESS': case 'ACTIVE': return 'In progress';
      case 'EVALUATING': return 'Grading…';
      case 'AWAITING_SELF_SCORE': return 'Self-score';
      default: return s ? s.charAt(0) + s.slice(1).toLowerCase().replace(/_/g, ' ') : '';
    }
  }
}
