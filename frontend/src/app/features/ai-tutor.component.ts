import { DatePipe } from '@angular/common';
import { Component, ElementRef, OnInit, ViewChild, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { AiChatApi, ChatConversation, ChatDepth, ChatMessage, ChatTopic } from '../core/ai-chat.api';
import { renderChatMarkdown } from '../shared/chat-markdown';

interface SelectedTopic { id: number | null; name: string; }

@Component({
  selector: 'app-ai-tutor',
  standalone: true,
  imports: [FormsModule, DatePipe],
  template: `
  <div class="tu">
    @if (status() && !status()!.available) {
      <div class="banner" role="alert">AI is turned off. Set <code>AI_ENABLED=true</code> and <code>OPENAI_API_KEY</code> on the backend, then restart it. You can still read past conversations.</div>
    }

    <!-- ================= STEP 1: pick a topic ================= -->
    @if (!topic()) {
      <header>
        <h1>AI topic tutor</h1>
        <p class="muted">Pick a topic first. The tutor stays focused on it and answers like a senior engineer — mental model, internals, code, trade-offs, and interview angles.</p>
      </header>

      <div class="box setup">
        <div class="setup-row">
          <label class="grow">Find a topic
            <input [(ngModel)]="topicQuery" placeholder="Search your topics…" aria-label="Search topics">
          </label>
          <label class="style">Answer style
            <select [(ngModel)]="startDepth" aria-label="Answer style">
              <option value="DEEP_DIVE">Deep dive (expert, detailed)</option>
              <option value="STANDARD">Standard (focused)</option>
              <option value="INTERVIEW">Interview drill (it asks you)</option>
            </select>
          </label>
        </div>
        <label>Optional focus within the topic
          <input [(ngModel)]="startFocus" maxlength="300" placeholder="e.g. consumer group rebalancing, exactly-once semantics">
        </label>

        <div class="topics" role="list">
          @for (t of visibleTopics(); track t.id) {
            <button type="button" role="listitem" class="topic" (click)="pick({ id: t.id, name: t.name })">{{ t.name }}</button>
          }
          @if (topicsLoaded() && !visibleTopics().length) { <span class="muted small">No matching topics in your bank.</span> }
        </div>

        <form class="custom" (ngSubmit)="pickCustom()">
          <label class="grow">Or any other topic
            <input name="custom" [(ngModel)]="customTopic" maxlength="120" placeholder="e.g. Java Memory Model, Redis, CAP theorem">
          </label>
          <button type="submit" class="btn primary" [disabled]="!customTopic.trim()">Start</button>
        </form>
      </div>

      @if (recent().length) {
        <section class="box">
          <h3>Continue a conversation</h3>
          <ul class="convs">
            @for (c of recent(); track c.id) {
              <li><button type="button" class="conv" (click)="resume(c)">
                <span class="pill">{{ c.topicName }}</span><span class="ell grow">{{ c.title }}</span>
                <span class="muted small">{{ c.updatedAt | date:'d MMM' }}</span>
              </button></li>
            }
          </ul>
        </section>
      }
    }

    <!-- ================= STEP 2: chat ================= -->
    @if (topic(); as tp) {
      <div class="chat-shell">
        <aside class="side" [class.open]="sideOpen()">
          <button type="button" class="btn back" (click)="leaveTopic()">← Change topic</button>
          <div class="side-topic"><span class="muted small">Topic</span><strong>{{ tp.name }}</strong></div>
          <button type="button" class="btn primary full" (click)="newChat()">+ New chat</button>
          <ul class="convs">
            @for (c of conversations(); track c.id) {
              <li class="conv-item" [class.on]="c.id === activeId()">
                <button type="button" class="conv" (click)="open(c.id)">
                  <span class="ell grow">{{ c.title }}</span><span class="muted small">{{ c.messageCount }}</span>
                </button>
                <button type="button" class="icon" (click)="remove(c)" [attr.aria-label]="'Delete ' + c.title">×</button>
              </li>
            }
          </ul>
        </aside>

        <section class="main">
          <header class="chat-head">
            <button type="button" class="icon only-mobile" (click)="sideOpen.set(!sideOpen())" aria-label="Show conversations">☰</button>
            <div class="grow ell"><strong>{{ tp.name }}</strong>
              @if (focus()) { <span class="muted"> · {{ focus() }}</span> }
            </div>
            <label class="small inline">Style
              <select [ngModel]="depth()" (ngModelChange)="changeDepth($event)" aria-label="Answer style">
                <option value="DEEP_DIVE">Deep dive</option><option value="STANDARD">Standard</option><option value="INTERVIEW">Interview drill</option>
              </select>
            </label>
          </header>

          <div class="msgs" #scroller aria-live="polite" (click)="onMsgClick($event)">
            @if (!messages().length && !sending()) {
              <div class="welcome">
                <h2>What do you want to master in {{ tp.name }}?</h2>
                <p class="muted">Ask anything — the tutor explains the why, shows code, and points out interview traps.</p>
                <div class="starters">
                  @for (s of starters(); track s) { <button type="button" class="starter" (click)="sendText(s)">{{ s }}</button> }
                </div>
              </div>
            }
            @for (m of messages(); track m.id) {
              <article class="msg" [class.me]="m.role === 'user'">
                <div class="avatar" aria-hidden="true">{{ m.role === 'user' ? 'You' : 'AI' }}</div>
                <div class="bubble">
                  @if (m.role === 'user') { <div class="plain">{{ m.content }}</div> }
                  @else {
                    <div class="md" [innerHTML]="html(m)"></div>
                    <div class="msg-actions"><button type="button" class="link small" (click)="copy(m.content)">Copy answer</button></div>
                  }
                </div>
              </article>
            }
            @if (sending()) {
              <article class="msg"><div class="avatar">AI</div><div class="bubble typing" aria-label="Thinking"><span></span><span></span><span></span></div></article>
            }
            @if (sendError()) {
              <div class="err" role="alert">{{ sendError() }} <button type="button" class="link" (click)="retry()">Retry</button></div>
            }
          </div>

          <form class="composer" (ngSubmit)="send()">
            <textarea name="draft" [(ngModel)]="draft" rows="2" maxlength="8000" [disabled]="sending()"
                      placeholder="Ask about {{ tp.name }}…  (Enter to send, Shift+Enter for a new line)"
                      (keydown)="onKey($event)" aria-label="Message"></textarea>
            <button type="submit" class="btn primary" [disabled]="!draft.trim() || sending() || (status() && !status()!.available)">Send</button>
          </form>
          @if (copied()) { <div class="toast" role="status">Copied</div> }
        </section>
      </div>
    }
  </div>
  `,
  styles: [`
    /* Uses the app's theme variables (styles.css), so it follows the Light/Dark toggle. */
    :host { display:block; color: var(--ink); }
    .tu { display:flex; flex-direction:column; gap:1rem; }
    h1 { margin:0 0 .3rem; } h3 { margin:0 0 .6rem; font-size:1rem; color: var(--ink); }
    .muted { color: var(--muted); } .small { font-size:.8rem; } .grow { flex:1; min-width:0; }
    .ell { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
    .box { background: var(--card); border:1px solid var(--line); border-radius: var(--radius); padding:1rem 1.1rem; box-shadow: var(--shadow); color: var(--ink); }
    .banner { padding:.7rem 1rem; border-radius:12px; background: var(--warn-soft); color: var(--warn); }
    input, select, textarea { background: var(--bg-2); color: var(--ink); border:1px solid var(--line); border-radius:9px; padding:.5rem .65rem; font:inherit; font-size:.92rem; width:100%; box-sizing:border-box; }
    input::placeholder, textarea::placeholder { color: var(--muted); }
    select option { background: var(--card); color: var(--ink); }
    input:focus-visible, select:focus-visible, textarea:focus-visible, button:focus-visible { outline:2px solid var(--brand); outline-offset:2px; }
    label { display:flex; flex-direction:column; gap:.25rem; font-size:.8rem; font-weight:600; color: var(--muted); }
    label.inline { flex-direction:row; align-items:center; gap:.4rem; } label.inline select { width:auto; }
    .btn { background: var(--card); color: var(--ink); border:1px solid var(--line); padding:.5rem .95rem; border-radius:9px; box-shadow:none; font-weight:600; }
    .btn:hover:not(:disabled) { border-color: var(--brand); color: var(--brand); box-shadow:none; }
    .btn.primary { background: var(--grad); color:#fff; border-color:transparent; }
    .btn.primary:hover:not(:disabled) { color:#fff; box-shadow: var(--shadow-lg); }
    .btn:disabled { opacity:.5; cursor:not-allowed; } .btn.full { width:100%; }
    .icon { background:transparent; color: var(--muted); border:none; padding:.25rem .45rem; border-radius:6px; font-size:1rem; box-shadow:none; }
    .icon:hover:not(:disabled) { background: var(--bg-2); color: var(--ink); box-shadow:none; }
    .link { background:none; border:none; color: var(--brand); text-decoration:underline; padding:0; box-shadow:none; font-weight:500; }
    .link:hover:not(:disabled) { box-shadow:none; }
    .setup { display:flex; flex-direction:column; gap:.85rem; }
    .setup-row, .custom { display:flex; gap:.75rem; align-items:flex-end; flex-wrap:wrap; }
    .style { width:15rem; }
    .topics { display:flex; flex-wrap:wrap; gap:.5rem; }
    .topic { background: var(--bg-2); color: var(--ink); border:1px solid var(--line); border-radius:999px; padding:.4rem .9rem; font-weight:600; box-shadow:none; }
    .topic:hover:not(:disabled) { border-color: var(--brand); background: var(--brand-soft); color: var(--brand-ink); box-shadow:none; }
    .convs { list-style:none; margin:0; padding:0; display:flex; flex-direction:column; gap:.3rem; }
    .conv { display:flex; align-items:center; gap:.6rem; width:100%; text-align:left; justify-content:flex-start; border:1px solid transparent; background:transparent;
            color: var(--ink); padding:.5rem .6rem; border-radius:9px; font-weight:500; min-width:0; box-shadow:none; }
    .conv:hover:not(:disabled) { border-color: var(--line); background: var(--bg-2); box-shadow:none; }
    .pill { font-size:.72rem; font-weight:700; padding:.15rem .55rem; border-radius:999px; background: var(--brand-soft); color: var(--brand-ink); flex:none; }
    .chat-shell { display:grid; grid-template-columns: 260px minmax(0,1fr); gap:1rem; height: calc(100vh - 7rem); min-height: 480px; }
    .side { display:flex; flex-direction:column; gap:.6rem; overflow:auto; border-right:1px solid var(--line); padding-right:.75rem; }
    .side-topic { display:flex; flex-direction:column; }
    .conv-item { display:flex; align-items:center; border-radius:9px; }
    .conv-item.on { background: var(--brand-soft); }
    .conv-item.on .conv { color: var(--brand-ink); font-weight:700; }
    .main { display:flex; flex-direction:column; min-width:0; min-height:0; position:relative; }
    .chat-head { display:flex; align-items:center; gap:.75rem; padding-bottom:.6rem; border-bottom:1px solid var(--line); }
    .only-mobile { display:none; }
    .msgs { flex:1; overflow:auto; padding:1rem .25rem; display:flex; flex-direction:column; gap:1rem; }
    .welcome { text-align:center; margin:auto; max-width:640px; }
    .welcome h2 { margin:0 0 .4rem; color: var(--ink); }
    .starters { display:grid; grid-template-columns: repeat(auto-fit, minmax(220px,1fr)); gap:.5rem; margin-top:1rem; }
    .starter { text-align:left; justify-content:flex-start; background: var(--card); color: var(--ink); border:1px solid var(--line); border-radius:12px;
               padding:.7rem .85rem; font-weight:500; font-size:.88rem; box-shadow: var(--shadow); }
    .starter:hover:not(:disabled) { border-color: var(--brand); box-shadow: var(--shadow-lg); }
    .msg { display:flex; gap:.7rem; align-items:flex-start; max-width: 920px; }
    .msg.me { flex-direction:row-reverse; margin-left:auto; }
    .avatar { flex:none; width:2.1rem; height:2.1rem; border-radius:50%; display:grid; place-items:center; font-size:.7rem; font-weight:700;
              background: var(--grad); color:#fff; }
    .msg.me .avatar { background: var(--bg-2); color: var(--ink-2); }
    .bubble { min-width:0; padding:.8rem 1rem; border-radius:14px; background: var(--card); border:1px solid var(--line); line-height:1.6; color: var(--ink); box-shadow: var(--shadow); }
    .msg.me .bubble { background: var(--brand-soft); border-color: color-mix(in srgb, var(--brand) 35%, var(--line)); }
    .plain { white-space:pre-wrap; overflow-wrap:anywhere; }
    .msg-actions { margin-top:.4rem; text-align:right; }
    .typing { display:flex; gap:.3rem; align-items:center; }
    .typing span { width:.45rem; height:.45rem; border-radius:50%; background: var(--muted); opacity:.4; animation: blink 1.2s infinite; }
    .typing span:nth-child(2) { animation-delay:.2s; } .typing span:nth-child(3) { animation-delay:.4s; }
    @keyframes blink { 0%,80%,100% { opacity:.2; } 40% { opacity:.9; } }
    @media (prefers-reduced-motion: reduce) { .typing span { animation:none; } }
    .err { color: var(--bad-2); }
    .composer { display:flex; gap:.6rem; align-items:flex-end; padding-top:.6rem; border-top:1px solid var(--line); }
    .composer textarea { resize:vertical; min-height:3rem; max-height:40vh; }
    .toast { position:absolute; bottom:4.5rem; right:1rem; background: var(--ink); color: var(--card); padding:.35rem .7rem; border-radius:8px; font-size:.8rem; }
    @media (max-width: 860px) {
      .chat-shell { grid-template-columns: 1fr; }
      .side { display:none; border-right:none; padding:0; }
      .side.open { display:flex; }
      .only-mobile { display:inline-flex; }
    }
    /* rendered markdown */
    :host ::ng-deep .md h2, :host ::ng-deep .md h3, :host ::ng-deep .md h4 { margin:1rem 0 .4rem; line-height:1.3; color: var(--ink); }
    :host ::ng-deep .md h2 { font-size:1.15rem; } :host ::ng-deep .md h3 { font-size:1.05rem; } :host ::ng-deep .md h4 { font-size:.98rem; }
    :host ::ng-deep .md p { margin:.45rem 0; }
    :host ::ng-deep .md ul, :host ::ng-deep .md ol { margin:.4rem 0; padding-left:1.3rem; }
    :host ::ng-deep .md li { margin:.2rem 0; } :host ::ng-deep .md li.md-nested { margin-left:1.1rem; }
    :host ::ng-deep .md code { font-family: ui-monospace, SFMono-Regular, Consolas, monospace; font-size:.86em; background: var(--bg-2); color: var(--brand-ink); padding:.1rem .3rem; border-radius:5px; }
    :host ::ng-deep .md .md-code { margin:.6rem 0; border-radius:10px; overflow:hidden; border:1px solid var(--line); background:#0b1020; color:#e2e8f0; }
    :host ::ng-deep .md .md-code-bar { display:flex; justify-content:space-between; align-items:center; padding:.3rem .7rem; font-size:.72rem; background: rgba(148,163,184,.14); color:#cbd5e1; }
    :host ::ng-deep .md .md-copy { border:1px solid rgba(148,163,184,.4); color:#e2e8f0; border-radius:6px; padding:.1rem .5rem; cursor:pointer; font-size:.72rem; }
    :host ::ng-deep .md pre { margin:0; padding:.8rem; overflow:auto; }
    :host ::ng-deep .md pre code { background:none; color:inherit; padding:0; font-size:.83rem; line-height:1.5; }
    :host ::ng-deep .md blockquote { margin:.5rem 0; padding:.4rem .8rem; border-left:3px solid var(--brand); color: var(--ink-2); background: var(--bg-2); border-radius:0 8px 8px 0; }
    :host ::ng-deep .md .md-table { overflow:auto; margin:.6rem 0; }
    :host ::ng-deep .md table { border-collapse:collapse; font-size:.88rem; min-width:100%; }
    :host ::ng-deep .md th, :host ::ng-deep .md td { border:1px solid var(--line); padding:.4rem .6rem; text-align:left; vertical-align:top; }
    :host ::ng-deep .md th { background: var(--bg-2); }
    :host ::ng-deep .md a { color: var(--brand); }
    :host ::ng-deep .md hr { border:none; border-top:1px solid var(--line); margin:.8rem 0; }
  `]
})
export class AiTutorComponent implements OnInit {
  @ViewChild('scroller') scroller?: ElementRef<HTMLElement>;

  private api = inject(AiChatApi);
  private route = inject(ActivatedRoute);

  status = signal<{ available: boolean; model: string } | null>(null);
  topics = signal<ChatTopic[]>([]);
  topicsLoaded = signal(false);
  recent = signal<ChatConversation[]>([]);
  topicQuery = '';
  customTopic = '';
  startFocus = '';
  startDepth: ChatDepth = 'DEEP_DIVE';

  topic = signal<SelectedTopic | null>(null);
  conversations = signal<ChatConversation[]>([]);
  activeId = signal<number | null>(null);
  messages = signal<ChatMessage[]>([]);
  depth = signal<ChatDepth>('DEEP_DIVE');
  focus = signal<string | null>(null);
  draft = '';
  sending = signal(false);
  sendError = signal('');
  sideOpen = signal(false);
  copied = signal(false);
  private lastFailed = '';
  private htmlCache = new Map<number, string>();

  starters = computed(() => {
    const t = this.topic()?.name ?? 'this topic';
    if (this.depth() === 'INTERVIEW') return [`Start interviewing me on ${t}`, `Ask me a hard scenario question on ${t}`];
    return [
      `Give me a mental model of ${t} from first principles`,
      `How does ${t} work internally? Go deep.`,
      `What are the most common production pitfalls with ${t}?`,
      `What do senior interviewers ask about ${t}, and what makes a great answer?`,
    ];
  });

  ngOnInit(): void {
    this.api.status().subscribe({ next: s => this.status.set(s), error: () => this.status.set({ available: false, model: '' }) });
    this.api.topics().subscribe({
      next: t => {
        this.topics.set(t);
        this.topicsLoaded.set(true);
        const id = Number(this.route.snapshot.queryParamMap.get('topicId'));
        const hit = id ? t.find(x => x.id === id) : undefined;
        if (hit) this.pick({ id: hit.id, name: hit.name });
      },
      error: () => this.topicsLoaded.set(true)
    });
    this.api.conversations().subscribe({ next: c => this.recent.set(c.slice(0, 8)), error: () => {} });
  }

  /* ---------- topic gate ---------- */
  visibleTopics(): ChatTopic[] {
    const q = this.topicQuery.trim().toLowerCase();
    return q ? this.topics().filter(t => t.name.toLowerCase().includes(q)) : this.topics();
  }

  pick(t: SelectedTopic): void {
    this.topic.set(t);
    this.depth.set(this.startDepth);
    this.focus.set(this.startFocus.trim() || null);
    this.resetChat();
    this.loadConversations(true);
  }

  pickCustom(): void {
    const name = this.customTopic.trim();
    if (!name) return;
    const match = this.topics().find(t => t.name.toLowerCase() === name.toLowerCase());
    this.pick(match ? { id: match.id, name: match.name } : { id: null, name });
  }

  resume(c: ChatConversation): void {
    this.topic.set({ id: c.topicId, name: c.topicName });
    this.loadConversations(false);
    this.open(c.id);
  }

  leaveTopic(): void {
    this.topic.set(null);
    this.resetChat();
    this.api.conversations().subscribe({ next: c => this.recent.set(c.slice(0, 8)), error: () => {} });
  }

  /* ---------- conversations ---------- */
  private loadConversations(openLatest: boolean): void {
    const t = this.topic();
    if (!t) return;
    this.api.conversations(t.id, t.id == null ? t.name : null).subscribe({
      next: list => {
        this.conversations.set(list);
        if (openLatest && list.length && !this.focus()) this.open(list[0].id);
      }
    });
  }

  newChat(): void { this.resetChat(); this.sideOpen.set(false); }

  open(id: number): void {
    this.sideOpen.set(false);
    this.sendError.set('');
    this.api.detail(id).subscribe({
      next: d => {
        this.activeId.set(id);
        this.messages.set(d.messages);
        this.depth.set(d.conversation.depth);
        this.focus.set(d.conversation.focus);
        this.scrollDown();
      }
    });
  }

  remove(c: ChatConversation): void {
    if (!confirm(`Delete "${c.title}"?`)) return;
    this.api.delete(c.id).subscribe({ next: () => { if (this.activeId() === c.id) this.resetChat(); this.loadConversations(false); } });
  }

  changeDepth(d: ChatDepth): void {
    this.depth.set(d);
    const id = this.activeId();
    if (id) this.api.update(id, { depth: d }).subscribe();
  }

  /* ---------- sending ---------- */
  onKey(e: KeyboardEvent): void {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); this.send(); }
  }

  send(): void { this.sendText(this.draft); }

  sendText(raw: string): void {
    const text = raw.trim();
    const t = this.topic();
    if (!text || this.sending() || !t) return;
    this.sending.set(true);
    this.sendError.set('');
    this.draft = '';
    const temp: ChatMessage = { id: -Date.now(), conversationId: this.activeId() ?? 0, role: 'user', content: text, createdAt: new Date().toISOString() };
    this.messages.update(m => [...m, temp]);
    this.scrollDown();

    const go = (convId: number) => this.api.send(convId, text).subscribe({
      next: r => {
        this.messages.update(m => [...m.filter(x => x.id !== temp.id), r.userMessage, r.assistantMessage]);
        this.sending.set(false);
        this.loadConversations(false);
        this.scrollDown();
      },
      error: e => this.failSend(temp, text, e)
    });

    const id = this.activeId();
    if (id) { go(id); return; }
    this.api.start({ topicId: t.id, topicName: t.name, focus: this.focus(), depth: this.depth() }).subscribe({
      next: c => { this.activeId.set(c.id); go(c.id); },
      error: e => this.failSend(temp, text, e)
    });
  }

  retry(): void { if (this.lastFailed) this.sendText(this.lastFailed); }

  private failSend(temp: ChatMessage, text: string, e: any): void {
    this.messages.update(m => m.filter(x => x.id !== temp.id));
    this.lastFailed = text;
    this.draft = text;
    this.sending.set(false);
    this.sendError.set(e?.error?.message ?? 'The tutor could not answer. Check the backend/AI settings and try again.');
  }

  /* ---------- rendering ---------- */
  html(m: ChatMessage): string {
    let h = this.htmlCache.get(m.id);
    if (h === undefined) { h = renderChatMarkdown(m.content); this.htmlCache.set(m.id, h); }
    return h;
  }

  onMsgClick(e: MouseEvent): void {
    const btn = (e.target as HTMLElement).closest('.md-copy');
    if (!btn) return;
    const code = btn.closest('.md-code')?.querySelector('pre code')?.textContent ?? '';
    this.copy(code);
  }

  copy(text: string): void {
    navigator.clipboard?.writeText(text).then(() => { this.copied.set(true); setTimeout(() => this.copied.set(false), 1200); }).catch(() => {});
  }

  private resetChat(): void { this.activeId.set(null); this.messages.set([]); this.sendError.set(''); this.draft = ''; }

  private scrollDown(): void {
    setTimeout(() => { const el = this.scroller?.nativeElement; if (el) el.scrollTop = el.scrollHeight; }, 0);
  }
}
