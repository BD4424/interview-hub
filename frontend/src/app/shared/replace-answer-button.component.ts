import { Component, Input, inject, signal } from '@angular/core';
import { AnswersApi } from '../core/answers.api';

/**
 * Drop next to any AI model answer:
 *   <app-replace-answer-button [questionId]="q.questionId" [modelAnswer]="q.modelAnswer" context="MOCK_TEST" [contextRefId]="testId" />
 * Asks for confirmation, overwrites the bank answer, keeps the old one in history, and offers Undo.
 */
@Component({
  selector: 'app-replace-answer-button',
  standalone: true,
  template: `
    @if (questionId && modelAnswer?.trim()) {
      <div class="ra">
        @switch (state()) {
          @case ('idle') {
            <button type="button" class="ra-btn" (click)="state.set('confirm')" title="Use this AI model answer as the saved answer for this question">
              <span aria-hidden="true">⇄</span> Use as my saved answer
            </button>
          }
          @case ('confirm') {
            <div class="ra-confirm" role="alertdialog" aria-label="Confirm answer replacement">
              <p><strong>Replace the answer in your question bank?</strong></p>
              <p class="ra-muted">Your current saved answer is kept in history, so you can undo this.</p>
              <div class="ra-actions">
                <button type="button" class="ra-btn ra-primary" (click)="replace()">Yes, replace</button>
                <button type="button" class="ra-btn" (click)="state.set('idle')">Cancel</button>
              </div>
            </div>
          }
          @case ('saving') { <span class="ra-muted">Saving…</span> }
          @case ('done') {
            <span class="ra-ok">✓ Saved as your answer</span>
            @if (historyId()) { <button type="button" class="ra-link" (click)="undo()">Undo</button> }
          }
          @case ('same') { <span class="ra-muted">Your saved answer is already identical.</span> }
          @case ('undone') { <span class="ra-muted">Restored your previous answer.</span> }
          @case ('error') {
            <span class="ra-err">{{ error() }}</span>
            <button type="button" class="ra-link" (click)="state.set('idle')">Try again</button>
          }
        }
      </div>
    }
  `,
  styles: [`
    .ra { display:flex; flex-wrap:wrap; align-items:center; gap:.5rem; margin-top:.6rem; font-size:.875rem; }
    .ra-btn { border:1px solid var(--border, rgba(148,163,184,.35)); background:transparent; color:inherit;
              padding:.4rem .75rem; border-radius:.5rem; cursor:pointer; font:inherit; }
    .ra-btn:hover { border-color: var(--primary, #7c5cff); }
    .ra-btn:focus-visible, .ra-link:focus-visible { outline:2px solid var(--primary, #7c5cff); outline-offset:2px; }
    .ra-primary { background: var(--primary, #7c5cff); border-color: transparent; color:#fff; }
    .ra-confirm { width:100%; padding:.75rem; border-radius:.6rem; border:1px solid var(--primary, #7c5cff);
                  background: color-mix(in srgb, var(--primary, #7c5cff) 8%, transparent); }
    .ra-confirm p { margin:0 0 .35rem; }
    .ra-actions { display:flex; gap:.5rem; margin-top:.5rem; }
    .ra-muted { opacity:.75; }
    .ra-ok { color: var(--success, #22c55e); font-weight:600; }
    .ra-err { color: var(--danger, #ef4444); }
    .ra-link { background:none; border:none; color: var(--primary, #7c5cff); cursor:pointer; text-decoration:underline; font:inherit; padding:0; }
  `]
})
export class ReplaceAnswerButtonComponent {
  @Input() questionId: number | null | undefined;
  @Input() modelAnswer: string | null | undefined;
  @Input() context: 'MOCK_TEST' | 'INTERVIEW_SESSION' | 'PRACTICE' | string = 'PRACTICE';
  @Input() contextRefId: number | null | undefined;

  private api = inject(AnswersApi);
  state = signal<'idle' | 'confirm' | 'saving' | 'done' | 'same' | 'undone' | 'error'>('idle');
  historyId = signal<number | null>(null);
  error = signal('');

  replace(): void {
    if (!this.questionId || !this.modelAnswer?.trim()) return;
    this.state.set('saving');
    this.api.replaceWithModel(this.questionId, this.modelAnswer.trim(), this.context, this.contextRefId ?? null).subscribe({
      next: r => { this.historyId.set(r.historyId); this.state.set(r.changed ? 'done' : 'same'); },
      error: e => { this.error.set(e?.error?.message ?? 'Could not replace the answer.'); this.state.set('error'); }
    });
  }

  undo(): void {
    const h = this.historyId();
    if (!this.questionId || !h) return;
    this.state.set('saving');
    this.api.revert(this.questionId, h).subscribe({
      next: () => { this.historyId.set(null); this.state.set('undone'); },
      error: e => { this.error.set(e?.error?.message ?? 'Could not undo.'); this.state.set('error'); }
    });
  }
}
