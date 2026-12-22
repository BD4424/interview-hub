import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';


export type ActivityType = 'MOCK_TEST' | 'INTERVIEW';
export interface ActivityItem {
  type: ActivityType; id: number; title: string; status: string | null; score: number | null;
  questionCount: number | null; startedAt: string | null; finishedAt: string | null; sortAt: string | null;
}

@Injectable({ providedIn: 'root' })
export class HistoryApi {
  private http = inject(HttpClient);

  private API_BASE = `${environment.apiBase}/mock-tests`;
  
  recent(limit = 10, type: 'ALL' | ActivityType = 'ALL'): Observable<ActivityItem[]> {
    const params = new HttpParams().set('limit', limit).set('type', type);
    return this.http.get<ActivityItem[]>(`${this.API_BASE}/history/recent`, { params });
  }
}
