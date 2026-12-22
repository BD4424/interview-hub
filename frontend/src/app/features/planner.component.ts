import { DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { PlannerApi } from '../core/planner.api';
import {
  DayView, LibraryItem, PlannedTask, PlannerInsights, TaskPriority, TaskStatus, addDays, isoDate
} from '../core/planner.models';

@Component({
  selector: 'app-planner',
  standalone: true,
  imports: [FormsModule, DatePipe],
  template: `
  <div class="pl">
    <header class="pl-top">
      <div>
        <h1>My planner</h1>
        <p class="muted">Plan the day, mark what you actually did, and see if you're keeping up with your own expectations.</p>
      </div>
      <div class="tabs" role="tablist">
        <button type="button" role="tab" [class.on]="tab() === 'plan'" [attr.aria-selected]="tab() === 'plan'" (click)="tab.set('plan')">Plan</button>
        <button type="button" role="tab" [class.on]="tab() === 'insights'" [attr.aria-selected]="tab() === 'insights'" (click)="openInsights()">How am I doing?</button>
      </div>
    </header>

    @if (error()) { <div class="banner err" role="alert">{{ error() }} <button type="button" class="link" (click)="error.set('')">Dismiss</button></div> }

    @if (tab() === 'plan') {
    <div class="grid">
      <!-- ============== LEFT: day ============== -->
      <section class="col-main">
        <div class="card daybar">
          <div class="daynav">
            <button type="button" class="icon" (click)="go(-1)" aria-label="Previous day">‹</button>
            <input type="date" [ngModel]="date()" (ngModelChange)="setDate($event)" aria-label="Pick a date">
            <button type="button" class="icon" (click)="go(1)" aria-label="Next day">›</button>
            @if (date() !== today) { <button type="button" class="chip" (click)="setDate(today)">Today</button> }
          </div>
          <div class="daytitle">
            <strong>{{ dayLabel() }}</strong>
            @if (view(); as v) {
              <span class="muted">{{ v.summary.done }}/{{ v.summary.planned }} done
                @if (v.summary.partial + v.summary.inProgress) { · {{ v.summary.partial + v.summary.inProgress }} partial }
                @if (v.summary.plannedMinutes) { · ~{{ hours(v.summary.plannedMinutes) }} planned }
              </span>
            }
          </div>
          @if (view(); as v) {
            <div class="meter" [attr.aria-label]="'Day score ' + (v.summary.score ?? 0) + ' percent, target ' + v.summary.targetPct">
              <div class="meter-track">
                <div class="meter-fill" [class.met]="v.summary.targetMet" [style.width.%]="v.summary.score ?? 0"></div>
                <div class="meter-target" [style.left.%]="v.summary.targetPct" title="Your daily target"></div>
              </div>
              <span class="meter-num">{{ v.summary.score ?? 0 }}% <small class="muted">/ {{ v.summary.targetPct }}% target</small></span>
            </div>
          }
        </div>

        <!-- quick add -->
        <form class="card add" (ngSubmit)="add()" autocomplete="off">
          <label class="sr" for="pl-title">Task</label>
          <input id="pl-title" name="title" class="grow" placeholder="Add a task for {{ shortLabel() }}… e.g. Revise Kafka consumer groups"
                 [(ngModel)]="draft.title" maxlength="200" required>
          <div class="add-row">
            <label>Category
              <input name="category" list="pl-cats" [(ngModel)]="draft.category" maxlength="60" placeholder="General">
              <datalist id="pl-cats">@for (c of categories(); track c) { <option [value]="c"></option> }</datalist>
            </label>
            <label>Priority
              <select name="priority" [(ngModel)]="draft.priority">
                <option value="HIGH">High</option><option value="MEDIUM">Medium</option><option value="LOW">Low</option>
              </select>
            </label>
            <label>Est. min
              <input name="est" type="number" min="1" max="1440" [(ngModel)]="draft.estimateMin" placeholder="30">
            </label>
            <label class="check"><input type="checkbox" name="tpl" [(ngModel)]="draft.saveAsTemplate"> Save to library</label>
            <button type="submit" class="btn primary" [disabled]="!draft.title.trim() || busy()">Add</button>
          </div>
        </form>

        <!-- overdue -->
        @if (view()?.overdue?.length) {
          <div class="card overdue">
            <div class="row-between">
              <strong>Unfinished from earlier days ({{ view()!.overdue.length }})</strong>
              <button type="button" class="btn small" (click)="carryAll()">Move all to today</button>
            </div>
            <ul class="mini">
              @for (t of view()!.overdue; track t.id) {
                <li>
                  <span class="dot" [attr.data-p]="t.priority"></span>
                  <span class="grow ell">{{ t.title }}</span>
                  <span class="muted small">{{ t.taskDate | date:'d MMM' }} · {{ statusText(t) }}</span>
                  <button type="button" class="btn small" (click)="carry([t.id])">Move to today</button>
                </li>
              }
            </ul>
          </div>
        }

        <!-- tasks -->
        @if (loading()) {
          <p class="muted">Loading…</p>
        } @else if (!view()?.tasks?.length) {
          <div class="card empty">
            <p><strong>Nothing planned for {{ shortLabel() }}.</strong></p>
            <p class="muted">Add a task above, or pick one from your library on the right.</p>
            @if (date() === today) { <button type="button" class="btn small" (click)="carryFromYesterday()">Bring over yesterday's unfinished tasks</button> }
          </div>
        } @else {
          <ul class="tasks">
            @for (t of view()!.tasks; track t.id) {
              <li class="task card" [attr.data-s]="t.status" [class.carried]="t.carriedOver">
                <div class="task-top">
                  <button type="button" class="tick" [class.on]="t.status === 'DONE'" (click)="toggleDone(t)"
                          [attr.aria-label]="t.status === 'DONE' ? 'Mark as not done' : 'Mark as done'">
                    @if (t.status === 'DONE') { ✓ } @else if (t.status === 'PARTIAL' || t.status === 'IN_PROGRESS') { ◐ } @else if (t.status === 'SKIPPED') { – }
                  </button>
                  <div class="task-body">
                    @if (editingId() === t.id) {
                      <input class="edit" [(ngModel)]="editTitle" (keydown.enter)="saveTitle(t)" (keydown.escape)="editingId.set(null)" maxlength="200" aria-label="Edit task title">
                    } @else {
                      <span class="task-title" (dblclick)="startEdit(t)">{{ t.title }}</span>
                    }
                    <span class="task-meta">
                      <span class="dot" [attr.data-p]="t.priority"></span>{{ t.category }}
                      @if (t.estimateMin) { · {{ t.estimateMin }}m est }
                      @if (t.actualMin) { · {{ t.actualMin }}m spent }
                      @if (t.carriedFromId) { · <span class="tag">carried</span> }
                      @if (t.carriedOver) { · <span class="tag">moved forward</span> }
                    </span>
                  </div>
                  <select class="status" [ngModel]="t.status" (ngModelChange)="setStatus(t, $event)" aria-label="Status">
                    <option value="TODO">To do</option>
                    <option value="IN_PROGRESS">In progress</option>
                    <option value="PARTIAL">Partially done</option>
                    <option value="DONE">Done</option>
                    <option value="SKIPPED">Skipped</option>
                  </select>
                  <button type="button" class="icon" (click)="toggleOpen(t.id)" [attr.aria-expanded]="openId() === t.id" aria-label="More options">⋯</button>
                </div>

                @if (t.status === 'PARTIAL' || t.status === 'IN_PROGRESS') {
                  <div class="progress-row">
                    <input type="range" min="0" max="100" step="5" [ngModel]="t.progressPct"
                           (change)="setProgress(t, $any($event.target).value)" aria-label="Progress percent">
                    <span class="small">{{ t.progressPct }}%</span>
                  </div>
                }

                @if (openId() === t.id) {
                  <div class="more">
                    <label>Time spent (min) <input type="number" min="0" max="1440" [ngModel]="t.actualMin" #am (change)="setActual(t, am.value)"></label>
                    <label class="grow">Notes <input [ngModel]="t.notes" #nt (change)="setNotes(t, nt.value)" maxlength="1000" placeholder="What blocked you / what's left"></label>
                    <div class="more-actions">
                      <button type="button" class="btn small" (click)="startEdit(t)">Rename</button>
                      <button type="button" class="btn small" (click)="copyTo(t, addDaysTo(date(), 1))">Copy to next day</button>
                      @if (isOpen(t) && !t.carriedOver) { <button type="button" class="btn small" (click)="carry([t.id], addDaysTo(date(), 1))">Move to next day</button> }
                      <button type="button" class="btn small" (click)="pin(t)">Save to library</button>
                      <button type="button" class="btn small danger" (click)="remove(t)">Delete</button>
                    </div>
                  </div>
                }
              </li>
            }
          </ul>
        }
      </section>

      <!-- ============== RIGHT: library ============== -->
      <aside class="col-side">
        <div class="card">
          <h3>Task library</h3>
          <p class="muted small">Saved and recently used tasks. Click + to add to {{ shortLabel() }}.</p>
          <input class="search" placeholder="Search tasks…" [ngModel]="libQuery()" (ngModelChange)="searchLib($event)" aria-label="Search task library">
          @if (!library().length) { <p class="muted small">Tasks you add will appear here for re-use.</p> }
          <ul class="lib">
            @for (l of library(); track l.title) {
              <li>
                <button type="button" class="icon add-btn" (click)="addFromLibrary(l)" [attr.aria-label]="'Add ' + l.title">+</button>
                <div class="grow lib-body">
                  <span class="ell">@if (l.templateId) { <span title="Saved in library">★ </span> }{{ l.title }}</span>
                  <span class="muted small">{{ l.category }}
                    @if (l.timesPlanned) { · done {{ l.timesDone }}/{{ l.timesPlanned }} }
                    @if (l.lastPlanned) { · last {{ l.lastPlanned | date:'d MMM' }} }
                  </span>
                </div>
                @if (l.templateId) {
                  <button type="button" class="icon" (click)="unpin(l)" [attr.aria-label]="'Remove ' + l.title + ' from library'">×</button>
                }
              </li>
            }
          </ul>
        </div>
      </aside>
    </div>
    }

    <!-- ============== INSIGHTS ============== -->
    @if (tab() === 'insights') {
      @if (insights(); as ins) {
        <div class="card verdict"><span aria-hidden="true">🧭</span> {{ ins.verdict }}</div>
        <div class="stats">
          <div class="card stat"><span class="muted">Today</span><strong>{{ ins.today.score ?? '—' }}@if (ins.today.score !== null) {%}</strong>
            <small class="muted">{{ ins.today.done }}/{{ ins.today.planned }} done</small></div>
          <div class="card stat"><span class="muted">Last 7 days</span><strong>{{ ins.avg7 ?? '—' }}@if (ins.avg7 !== null) {%}</strong>
            <small [class.up]="delta(ins) > 0" [class.down]="delta(ins) < 0">
              @if (ins.prev7 !== null && ins.avg7 !== null) { {{ delta(ins) > 0 ? '▲' : delta(ins) < 0 ? '▼' : '•' }} {{ abs(delta(ins)) }} pts vs prior week } @else { <span class="muted">no prior week</span> }
            </small></div>
          <div class="card stat"><span class="muted">Last 30 days</span><strong>{{ ins.avg30 ?? '—' }}@if (ins.avg30 !== null) {%}</strong>
            <small class="muted">target hit {{ ins.daysTargetMet30 }}/{{ ins.plannedDays30 }} days</small></div>
          <div class="card stat"><span class="muted">Streak</span><strong>{{ ins.currentStreak }} 🔥</strong>
            <small class="muted">best {{ ins.bestStreak }} · rest days don't break it</small></div>
          <div class="card stat"><span class="muted">30-day tasks</span><strong>{{ ins.totalDone30 }}/{{ ins.totalPlanned30 }}</strong>
            <small class="muted">{{ ins.totalPartial30 }} partial · {{ ins.totalSkipped30 }} skipped</small></div>
          <div class="card stat"><span class="muted">Time estimates</span>
            <strong>@if (ins.estimateAccuracy !== null) { {{ ins.estimateAccuracy }}× } @else { — }</strong>
            <small class="muted">@if (ins.estimateAccuracy !== null) { actual ÷ estimated (done tasks) } @else { log time spent to see this }</small></div>
        </div>

        <div class="card">
          <div class="row-between">
            <h3>Daily score vs target (30 days)</h3>
            <label class="small target-set">Daily target
              <input type="number" min="10" max="100" step="5" [ngModel]="ins.targetPct" #tg (change)="saveTarget(tg.value)">%
            </label>
          </div>
          <div class="chart" role="img" [attr.aria-label]="'Daily completion for the last 30 days, target ' + ins.targetPct + ' percent'">
            <div class="chart-target" [style.bottom.%]="ins.targetPct"><span>{{ ins.targetPct }}%</span></div>
            @for (p of ins.series; track p.date) {
              <div class="bar-wrap" [title]="(p.date | date:'EEE d MMM') + ': ' + (p.score === null ? 'nothing planned' : p.score + '% of ' + p.planned + ' tasks')">
                <div class="bar" [class.none]="p.score === null" [class.met]="p.score !== null && p.score >= ins.targetPct"
                     [style.height.%]="p.score === null ? 2 : (p.score < 3 ? 3 : p.score)"></div>
              </div>
            }
          </div>
          <div class="chart-axis small muted"><span>{{ ins.series[0].date | date:'d MMM' }}</span><span>Today</span></div>
        </div>

        <div class="two">
          <div class="card">
            <h3>By category (30 days)</h3>
            @if (!ins.byCategory.length) { <p class="muted small">No tasks yet.</p> }
            @for (c of ins.byCategory; track c.category) {
              <div class="cat">
                <span class="ell">{{ c.category }}</span>
                <div class="cat-bar"><div [style.width.%]="c.avgScore ?? 0"></div></div>
                <span class="small">{{ c.avgScore ?? 0 }}% · {{ c.done }}/{{ c.planned }}</span>
              </div>
            }
          </div>
          <div class="card">
            <h3>Keeps slipping</h3>
            <p class="muted small">Planned at least twice in 30 days, finished less than half the time.</p>
            @if (!ins.oftenMissed.length) { <p class="small">Nothing chronic. 👍</p> }
            <ul class="mini">
              @for (m of ins.oftenMissed; track m.title) {
                <li><span class="grow ell">{{ m.title }}</span><span class="small muted">{{ m.timesDone }}/{{ m.timesPlanned }}</span>
                  <button type="button" class="btn small" (click)="addFromLibrary(m, today); tab.set('plan')">Plan today</button></li>
              }
            </ul>
          </div>
        </div>
      } @else { <p class="muted">Loading insights…</p> }
    }
  </div>
  `,
  styles: [`
    :host { display:block; --pl-border: var(--border, rgba(148,163,184,.22)); --pl-surface: var(--surface, rgba(30,41,59,.55)); --pl-primary: var(--primary, #7c5cff); }
    @media (prefers-color-scheme: light) { :host { --pl-surface: var(--surface, #fff); } }
    .pl { display:flex; flex-direction:column; gap:1rem; }
    .pl-top { display:flex; justify-content:space-between; align-items:flex-end; gap:1rem; flex-wrap:wrap; }
    h1 { margin:0; font-size:1.7rem; } h3 { margin:0 0 .5rem; font-size:1rem; }
    .muted { opacity:.7; } .small { font-size:.8rem; } .grow { flex:1; min-width:0; }
    .ell { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; min-width:0; }
    .sr { position:absolute; width:1px; height:1px; overflow:hidden; clip:rect(0 0 0 0); }
    .card { background: var(--pl-surface); border:1px solid var(--pl-border); border-radius:.9rem; padding:1rem; }
    .tabs { display:flex; gap:.25rem; padding:.25rem; border-radius:.7rem; border:1px solid var(--pl-border); }
    .tabs button { border:none; background:transparent; color:inherit; padding:.45rem .9rem; border-radius:.5rem; cursor:pointer; font:inherit; }
    .tabs button.on { background: var(--pl-primary); color:#fff; }
    .grid { display:grid; grid-template-columns: minmax(0,1fr) 320px; gap:1rem; align-items:start; }
    @media (max-width: 980px) { .grid { grid-template-columns: 1fr; } }
    .col-main { display:flex; flex-direction:column; gap:.85rem; min-width:0; }
    input, select { background: transparent; color: inherit; border:1px solid var(--pl-border); border-radius:.5rem; padding:.45rem .6rem; font:inherit; min-width:0; }
    select option { color:#111; }
    input:focus-visible, select:focus-visible, button:focus-visible { outline:2px solid var(--pl-primary); outline-offset:2px; }
    .btn { border:1px solid var(--pl-border); background:transparent; color:inherit; padding:.45rem .9rem; border-radius:.55rem; cursor:pointer; font:inherit; }
    .btn.primary { background: var(--pl-primary); color:#fff; border-color:transparent; }
    .btn.small { padding:.25rem .6rem; font-size:.8rem; } .btn.danger { color: var(--danger, #ef4444); }
    .btn:disabled { opacity:.5; cursor:not-allowed; }
    .icon { border:1px solid var(--pl-border); background:transparent; color:inherit; width:2rem; height:2rem; border-radius:.5rem; cursor:pointer; flex:none; font-size:1rem; }
    .chip { border:1px solid var(--pl-primary); background:transparent; color: var(--pl-primary); border-radius:999px; padding:.2rem .7rem; cursor:pointer; font:inherit; font-size:.8rem; }
    .link { background:none; border:none; color:inherit; text-decoration:underline; cursor:pointer; font:inherit; }
    .banner.err { padding:.7rem 1rem; border-radius:.7rem; background: rgba(239,68,68,.12); color: var(--danger, #ef4444); }
    .row-between { display:flex; justify-content:space-between; align-items:center; gap:.5rem; flex-wrap:wrap; }
    .daybar { display:flex; flex-direction:column; gap:.6rem; }
    .daynav { display:flex; gap:.4rem; align-items:center; flex-wrap:wrap; }
    .daytitle { display:flex; gap:.6rem; align-items:baseline; flex-wrap:wrap; }
    .meter { display:flex; align-items:center; gap:.75rem; }
    .meter-track { position:relative; flex:1; height:.65rem; border-radius:999px; background: rgba(148,163,184,.2); }
    .meter-fill { height:100%; border-radius:999px; background: linear-gradient(90deg, #7c5cff, #c026d3); transition: width .3s; }
    .meter-fill.met { background: linear-gradient(90deg, #16a34a, #22c55e); }
    .meter-target { position:absolute; top:-.25rem; width:2px; height:1.15rem; background: currentColor; opacity:.6; }
    .meter-num { font-weight:700; white-space:nowrap; }
    .add { display:flex; flex-direction:column; gap:.6rem; }
    .add .grow { width:100%; }
    .add-row { display:flex; gap:.6rem; flex-wrap:wrap; align-items:flex-end; }
    .add-row label { display:flex; flex-direction:column; gap:.2rem; font-size:.75rem; opacity:.9; }
    .add-row label input, .add-row label select { width:8.5rem; }
    .add-row .check { flex-direction:row; align-items:center; gap:.35rem; }
    .add-row .check input { width:auto; }
    .overdue { border-color: rgba(245,158,11,.45); }
    .mini { list-style:none; margin:.5rem 0 0; padding:0; display:flex; flex-direction:column; gap:.4rem; }
    .mini li { display:flex; align-items:center; gap:.5rem; }
    .tasks { list-style:none; margin:0; padding:0; display:flex; flex-direction:column; gap:.55rem; }
    .task { padding:.7rem .85rem; }
    .task[data-s="DONE"] .task-title { text-decoration: line-through; opacity:.65; }
    .task.carried { opacity:.7; }
    .task-top { display:flex; align-items:center; gap:.65rem; }
    .tick { width:1.6rem; height:1.6rem; border-radius:50%; border:2px solid var(--pl-border); background:transparent; color:inherit; cursor:pointer; flex:none; font-weight:700; line-height:1; }
    .tick.on { background:#22c55e; border-color:#22c55e; color:#fff; }
    .task[data-s="PARTIAL"] .tick, .task[data-s="IN_PROGRESS"] .tick { border-color:#f59e0b; color:#f59e0b; }
    .task-body { flex:1; min-width:0; display:flex; flex-direction:column; }
    .task-title { font-weight:600; overflow-wrap:anywhere; cursor:text; }
    .task-meta { font-size:.75rem; opacity:.75; display:flex; align-items:center; gap:.3rem; flex-wrap:wrap; }
    .tag { font-size:.68rem; padding:.05rem .4rem; border-radius:999px; background: rgba(148,163,184,.2); }
    .dot { width:.5rem; height:.5rem; border-radius:50%; display:inline-block; background:#94a3b8; flex:none; }
    .dot[data-p="HIGH"] { background:#ef4444; } .dot[data-p="MEDIUM"] { background:#f59e0b; } .dot[data-p="LOW"] { background:#38bdf8; }
    .status { width:9.2rem; flex:none; font-size:.82rem; }
    .edit { width:100%; }
    .progress-row { display:flex; align-items:center; gap:.6rem; margin:.5rem 0 0 2.25rem; }
    .progress-row input { flex:1; accent-color:#f59e0b; border:none; padding:0; }
    .more { display:flex; gap:.6rem; flex-wrap:wrap; align-items:flex-end; margin:.65rem 0 0 2.25rem; }
    .more label { display:flex; flex-direction:column; gap:.2rem; font-size:.75rem; }
    .more label input[type=number] { width:7rem; }
    .more-actions { display:flex; gap:.35rem; flex-wrap:wrap; width:100%; }
    .empty { text-align:center; }
    .search { width:100%; margin:.4rem 0 .6rem; }
    .lib { list-style:none; margin:0; padding:0; display:flex; flex-direction:column; gap:.4rem; max-height:60vh; overflow:auto; }
    .lib li { display:flex; align-items:center; gap:.5rem; }
    .lib-body { display:flex; flex-direction:column; }
    .add-btn { color: var(--pl-primary); font-weight:700; }
    .verdict { font-size:.95rem; }
    .stats { display:grid; grid-template-columns: repeat(auto-fit, minmax(170px, 1fr)); gap:.75rem; }
    .stat { display:flex; flex-direction:column; gap:.2rem; }
    .stat strong { font-size:1.6rem; }
    .up { color:#22c55e; } .down { color:#ef4444; }
    .target-set { display:flex; align-items:center; gap:.35rem; } .target-set input { width:4.5rem; }
    .chart { position:relative; display:flex; align-items:flex-end; gap:3px; height:180px; margin-top:.75rem; border-bottom:1px solid var(--pl-border); }
    .chart-target { position:absolute; left:0; right:0; border-top:1px dashed currentColor; opacity:.55; pointer-events:none; }
    .chart-target span { position:absolute; right:0; top:-1.1rem; font-size:.7rem; }
    .bar-wrap { flex:1; height:100%; display:flex; align-items:flex-end; min-width:0; }
    .bar { width:100%; border-radius:3px 3px 0 0; background: linear-gradient(180deg, #a78bfa, #7c5cff); }
    .bar.met { background: linear-gradient(180deg, #4ade80, #16a34a); }
    .bar.none { background: rgba(148,163,184,.25); }
    .chart-axis { display:flex; justify-content:space-between; margin-top:.3rem; }
    .two { display:grid; grid-template-columns: repeat(auto-fit, minmax(280px, 1fr)); gap:.75rem; }
    .cat { display:grid; grid-template-columns: minmax(0, 8rem) 1fr auto; align-items:center; gap:.6rem; margin:.35rem 0; }
    .cat-bar { height:.5rem; border-radius:999px; background: rgba(148,163,184,.2); overflow:hidden; }
    .cat-bar div { height:100%; background: var(--pl-primary); }
  `]
})
export class PlannerComponent implements OnInit {
  private api = inject(PlannerApi);

  readonly today = isoDate();
  tab = signal<'plan' | 'insights'>('plan');
  date = signal(this.today);
  view = signal<DayView | null>(null);
  loading = signal(true);
  busy = signal(false);
  error = signal('');
  library = signal<LibraryItem[]>([]);
  libQuery = signal('');
  insights = signal<PlannerInsights | null>(null);
  openId = signal<number | null>(null);
  editingId = signal<number | null>(null);
  editTitle = '';

  draft: { title: string; category: string; priority: TaskPriority; estimateMin: number | null; saveAsTemplate: boolean } =
    { title: '', category: '', priority: 'MEDIUM', estimateMin: null, saveAsTemplate: false };

  categories = computed(() => {
    const set = new Set<string>(['DSA', 'Java', 'Spring Boot', 'System Design', 'Revision', 'Mock test', 'General']);
    this.library().forEach(l => set.add(l.category));
    this.view()?.tasks.forEach(t => set.add(t.category));
    return [...set].sort();
  });

  dayLabel = computed(() => {
    const d = this.date();
    if (d === this.today) return 'Today';
    if (d === addDays(this.today, 1)) return 'Tomorrow';
    if (d === addDays(this.today, -1)) return 'Yesterday';
    const [y, m, dd] = d.split('-').map(Number);
    return new Date(y, m - 1, dd).toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'short' });
  });
  shortLabel = computed(() => { const l = this.dayLabel(); return ['Today', 'Tomorrow', 'Yesterday'].includes(l) ? l.toLowerCase() : 'this day'; });

  ngOnInit(): void { this.loadDay(); this.loadLibrary(); }

  /* ---------- loading ---------- */
  loadDay(): void {
    this.loading.set(true);
    this.api.day(this.date()).subscribe({
      next: v => { this.view.set(v); this.loading.set(false); },
      error: e => { this.fail(e, 'Could not load tasks.'); this.loading.set(false); }
    });
  }
  loadLibrary(): void { this.api.library(this.libQuery()).subscribe({ next: l => this.library.set(l), error: () => {} }); }
  openInsights(): void {
    this.tab.set('insights');
    this.insights.set(null);
    this.api.insights().subscribe({ next: i => this.insights.set(i), error: e => this.fail(e, 'Could not load insights.') });
  }

  /* ---------- navigation ---------- */
  setDate(d: string): void { if (!d) return; this.date.set(d); this.openId.set(null); this.loadDay(); }
  go(days: number): void { this.setDate(addDays(this.date(), days)); }
  addDaysTo(d: string, n: number): string { return addDays(d, n); }

  /* ---------- create ---------- */
  add(): void {
    const title = this.draft.title.trim();
    if (!title) return;
    this.busy.set(true);
    const est = this.draft.estimateMin && this.draft.estimateMin > 0 ? Math.min(1440, Math.round(this.draft.estimateMin)) : null;
    this.api.create({ title, category: this.draft.category.trim() || 'General', priority: this.draft.priority,
                      estimateMin: est, taskDate: this.date(), saveAsTemplate: this.draft.saveAsTemplate }).subscribe({
      next: () => { this.draft.title = ''; this.draft.estimateMin = null; this.draft.saveAsTemplate = false; this.busy.set(false); this.refresh(); },
      error: e => { this.busy.set(false); this.fail(e, 'Could not add the task.'); }
    });
  }

  addFromLibrary(l: LibraryItem, date: string = this.date()): void {
    this.api.create({ title: l.title, category: l.category, priority: l.priority, estimateMin: l.estimateMin, taskDate: date }).subscribe({
      next: () => { if (date === this.date()) this.refresh(); else this.loadLibrary(); },
      error: e => this.fail(e, 'Could not add the task.')
    });
  }

  /* ---------- status ---------- */
  toggleDone(t: PlannedTask): void { this.setStatus(t, t.status === 'DONE' ? 'TODO' : 'DONE'); }

  setStatus(t: PlannedTask, status: TaskStatus): void {
    const pct = status === 'PARTIAL' ? (t.progressPct > 0 && t.progressPct < 100 ? t.progressPct : 50)
              : status === 'IN_PROGRESS' ? Math.min(t.progressPct, 99) : null;
    this.patch(t, { status, progressPct: pct });
  }

  setProgress(t: PlannedTask, raw: string): void {
    const v = Math.max(0, Math.min(100, Number(raw) || 0));
    if (v >= 100) this.patch(t, { status: 'DONE' });
    else if (v <= 0) this.patch(t, { status: 'TODO' });
    else this.patch(t, { status: t.status, progressPct: v });
  }

  setActual(t: PlannedTask, raw: string): void {
    const v = Number(raw);
    if (!Number.isFinite(v) || v < 0) return;
    this.patch(t, { status: t.status, progressPct: t.progressPct, actualMin: Math.min(1440, Math.round(v)) });
  }

  setNotes(t: PlannedTask, notes: string): void {
    this.patch(t, { status: t.status, progressPct: t.progressPct, notes: notes.trim() || null });
  }

  private patch(t: PlannedTask, body: { status: TaskStatus; progressPct?: number | null; actualMin?: number | null; notes?: string | null }): void {
    this.api.setStatus(t.id, body).subscribe({ next: () => this.refresh(false), error: e => this.fail(e, 'Could not update the task.') });
  }

  /* ---------- edit / copy / move / delete ---------- */
  startEdit(t: PlannedTask): void { this.editingId.set(t.id); this.editTitle = t.title; }
  saveTitle(t: PlannedTask): void {
    const title = this.editTitle.trim();
    this.editingId.set(null);
    if (!title || title === t.title) return;
    this.api.update(t.id, { title }).subscribe({ next: () => this.refresh(), error: e => this.fail(e, 'Could not rename.') });
  }
  copyTo(t: PlannedTask, date: string): void {
    this.api.copy(t.id, date).subscribe({ next: () => { this.openId.set(null); this.loadLibrary(); }, error: e => this.fail(e, 'Could not copy.') });
  }
  carry(ids: number[], to: string = this.today): void {
    this.api.carry(ids, to).subscribe({ next: () => this.refresh(), error: e => this.fail(e, 'Could not move the task.') });
  }
  carryAll(): void { const ids = this.view()?.overdue.map(t => t.id) ?? []; if (ids.length) this.carry(ids); }
  carryFromYesterday(): void {
    this.api.carryDay(addDays(this.today, -1), this.today).subscribe({ next: () => this.refresh(), error: e => this.fail(e, 'Could not carry tasks.') });
  }
  remove(t: PlannedTask): void {
    if (!confirm(`Delete "${t.title}"?`)) return;
    this.api.delete(t.id).subscribe({ next: () => this.refresh(), error: e => this.fail(e, 'Could not delete.') });
  }
  toggleOpen(id: number): void { this.openId.set(this.openId() === id ? null : id); }

  /* ---------- library ---------- */
  searchLib(q: string): void { this.libQuery.set(q); this.loadLibrary(); }
  pin(t: PlannedTask): void {
    this.api.saveTemplate({ id: null, title: t.title, category: t.category, priority: t.priority, estimateMin: t.estimateMin })
      .subscribe({ next: () => this.loadLibrary(), error: e => this.fail(e, 'Could not save to library.') });
  }
  unpin(l: LibraryItem): void {
    if (l.templateId) this.api.deleteTemplate(l.templateId).subscribe({ next: () => this.loadLibrary() });
  }

  /* ---------- insights ---------- */
  saveTarget(raw: string): void {
    const v = Math.max(10, Math.min(100, Math.round(Number(raw) || 80)));
    this.api.saveSettings({ dailyTargetPct: v }).subscribe({ next: () => { this.openInsights(); this.loadDay(); } });
  }
  delta(i: PlannerInsights): number { return i.avg7 !== null && i.prev7 !== null ? i.avg7 - i.prev7 : 0; }
  abs(n: number): number { return Math.abs(n); }

  /* ---------- helpers ---------- */
  isOpen(t: PlannedTask): boolean { return t.status === 'TODO' || t.status === 'IN_PROGRESS' || t.status === 'PARTIAL'; }
  statusText(t: PlannedTask): string {
    return t.status === 'PARTIAL' || t.status === 'IN_PROGRESS' ? `${t.progressPct}% done` : t.status === 'TODO' ? 'not started' : t.status.toLowerCase();
  }
  hours(min: number): string { return min >= 60 ? `${Math.floor(min / 60)}h ${min % 60 ? (min % 60) + 'm' : ''}`.trim() : `${min}m`; }
  private refresh(withLibrary = true): void { this.loadDay(); if (withLibrary) this.loadLibrary(); }
  private fail(e: any, fallback: string): void { this.error.set(e?.error?.message ?? fallback); }
}
