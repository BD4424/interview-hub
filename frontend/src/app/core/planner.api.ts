import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  DayCode, DayView, LibraryItem, PlannedTask, PlannerInsights, PlannerSettings, Recurrence, StatusRequest, TaskRequest, TaskTemplate
} from './planner.models';

@Injectable({ providedIn: 'root' })
export class PlannerApi {
  private http = inject(HttpClient);
  private base = `${environment.apiBase}/planner`;

  day(date?: string): Observable<DayView> {
    const params = date ? new HttpParams().set('date', date) : undefined;
    return this.http.get<DayView>(`${this.base}/day`, { params });
  }
  create(r: TaskRequest): Observable<PlannedTask> { return this.http.post<PlannedTask>(`${this.base}/tasks`, r); }
  update(id: number, r: TaskRequest): Observable<PlannedTask> { return this.http.put<PlannedTask>(`${this.base}/tasks/${id}`, r); }
  setStatus(id: number, r: StatusRequest): Observable<PlannedTask> { return this.http.patch<PlannedTask>(`${this.base}/tasks/${id}/status`, r); }
  delete(id: number): Observable<void> { return this.http.delete<void>(`${this.base}/tasks/${id}`); }
  copy(id: number, taskDate: string): Observable<PlannedTask> { return this.http.post<PlannedTask>(`${this.base}/tasks/${id}/copy`, { taskDate }); }
  carry(ids: number[], toDate: string): Observable<PlannedTask[]> { return this.http.post<PlannedTask[]>(`${this.base}/tasks/carry`, { ids, toDate }); }
  carryDay(fromDate: string, toDate: string): Observable<PlannedTask[]> { return this.http.post<PlannedTask[]>(`${this.base}/carry-day`, { fromDate, toDate }); }

  makeRepeating(taskId: number, days: DayCode[]): Observable<PlannedTask> {
    return this.http.post<PlannedTask>(`${this.base}/tasks/${taskId}/repeat`, { days });
  }
  recurrences(): Observable<Recurrence[]> { return this.http.get<Recurrence[]>(`${this.base}/recurrences`); }
  updateRecurrence(id: number, body: { days?: DayCode[]; title?: string; category?: string }): Observable<Recurrence> {
    return this.http.put<Recurrence>(`${this.base}/recurrences/${id}`, body);
  }
  stopRecurrence(id: number): Observable<void> { return this.http.delete<void>(`${this.base}/recurrences/${id}`); }

  library(q = ''): Observable<LibraryItem[]> { return this.http.get<LibraryItem[]>(`${this.base}/library`, { params: new HttpParams().set('q', q) }); }
  saveTemplate(t: TaskTemplate): Observable<TaskTemplate> { return this.http.post<TaskTemplate>(`${this.base}/templates`, t); }
  deleteTemplate(id: number): Observable<void> { return this.http.delete<void>(`${this.base}/templates/${id}`); }
  insights(): Observable<PlannerInsights> { return this.http.get<PlannerInsights>(`${this.base}/insights`); }
  settings(): Observable<PlannerSettings> { return this.http.get<PlannerSettings>(`${this.base}/settings`); }
  saveSettings(s: PlannerSettings): Observable<PlannerSettings> { return this.http.put<PlannerSettings>(`${this.base}/settings`, s); }
}
