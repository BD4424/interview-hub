import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

export interface ReplaceResult { questionId: number; historyId: number | null; changed: boolean; }
export interface AnswerHistoryEntry {
  id: number; questionId: number; previousAnswer: string | null; newAnswer: string;
  source: string; context: string | null; contextRefId: number | null; createdAt: string; revertedAt: string | null;
}

@Injectable({ providedIn: 'root' })
export class AnswersApi {
  private http = inject(HttpClient);
  private API_BASE = `${environment.apiBase}`;

  replaceWithModel(questionId: number, answerText: string, context?: string, contextRefId?: number | null): Observable<ReplaceResult> {
    return this.http.put<ReplaceResult>(`${this.API_BASE}/questions/${questionId}/answer/model`,
      { answerText, context: context ?? null, contextRefId: contextRefId ?? null });
  }

  revert(questionId: number, historyId: number): Observable<void> {
    return this.http.post<void>(`${this.API_BASE}/questions/${questionId}/answer/history/${historyId}/revert`, {});
  }

  history(questionId: number): Observable<AnswerHistoryEntry[]> {
    return this.http.get<AnswerHistoryEntry[]>(`${this.API_BASE}/questions/${questionId}/answer/history`);
  }
}
