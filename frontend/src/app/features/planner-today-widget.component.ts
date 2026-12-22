import { Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { PlannerApi } from '../core/planner.api';
import { DayView } from '../core/planner.models';

/** Small "Today's plan" card for the Dashboard: <app-planner-today-widget /> */
@Component({
  selector: 'app-planner-today-widget',
  standalone: true,
  imports: [RouterLink],
  template: `
    <a class="ptw" routerLink="/planner">
      <div class="ptw-head"><strong>Today's plan</strong><span class="ptw-go">Open planner →</span></div>
      @if (view(); as v) {
        @if (!v.summary.planned) {
          <p class="ptw-muted">Nothing planned yet. Set 2–3 goals for today.</p>
        } @else {
          <div class="ptw-row">
            <span class="ptw-big">{{ v.summary.score ?? 0 }}%</span>
            <span class="ptw-muted">{{ v.summary.done }}/{{ v.summary.planned }} done · target {{ v.summary.targetPct }}%</span>
          </div>
          <div class="ptw-track"><div [class.met]="v.summary.targetMet" [style.width.%]="v.summary.score ?? 0"></div></div>
          <ul>
            @for (t of v.tasks.slice(0, 4); track t.id) {
              <li [class.done]="t.status === 'DONE'">{{ t.status === 'DONE' ? '✓' : (t.status === 'PARTIAL' || t.status === 'IN_PROGRESS') ? '◐' : '○' }} {{ t.title }}</li>
            }
          </ul>
        }
        @if (v.overdue.length) { <p class="ptw-warn">{{ v.overdue.length }} unfinished from earlier days</p> }
      } @else { <p class="ptw-muted">Loading…</p> }
    </a>
  `,
  styles: [`
    .ptw { display:block; padding:1rem; border-radius:.9rem; border:1px solid var(--border, rgba(148,163,184,.22));
           background: var(--surface, transparent); color:inherit; text-decoration:none; }
    .ptw:hover, .ptw:focus-visible { border-color: var(--primary, #7c5cff); outline:none; }
    .ptw-head { display:flex; justify-content:space-between; gap:.5rem; margin-bottom:.5rem; }
    .ptw-go { font-size:.8rem; color: var(--primary, #a78bfa); }
    .ptw-row { display:flex; align-items:baseline; gap:.6rem; flex-wrap:wrap; }
    .ptw-big { font-size:1.6rem; font-weight:700; }
    .ptw-muted { opacity:.7; font-size:.85rem; margin:0; }
    .ptw-warn { color:#f59e0b; font-size:.8rem; margin:.4rem 0 0; }
    .ptw-track { height:.45rem; border-radius:999px; background: rgba(148,163,184,.2); margin:.4rem 0 .6rem; overflow:hidden; }
    .ptw-track div { height:100%; background: linear-gradient(90deg,#7c5cff,#c026d3); }
    .ptw-track div.met { background:#22c55e; }
    ul { list-style:none; margin:0; padding:0; font-size:.85rem; display:flex; flex-direction:column; gap:.2rem; }
    li { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
    li.done { opacity:.6; text-decoration: line-through; }
  `]
})
export class PlannerTodayWidgetComponent implements OnInit {
  private api = inject(PlannerApi);
  view = signal<DayView | null>(null);
  ngOnInit(): void { this.api.day().subscribe({ next: v => this.view.set(v), error: () => {} }); }
}
