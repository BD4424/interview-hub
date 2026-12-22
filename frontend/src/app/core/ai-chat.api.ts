import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

export type ChatDepth = 'STANDARD' | 'DEEP_DIVE' | 'INTERVIEW';
export interface ChatTopic { id: number; name: string; }
export interface ChatStatus { available: boolean; model: string; }
export interface ChatConversation {
  id: number; topicId: number | null; topicName: string; focus: string | null; depth: ChatDepth;
  title: string; createdAt: string; updatedAt: string; messageCount: number;
}
export interface ChatMessage { id: number; conversationId: number; role: 'user' | 'assistant'; content: string; createdAt: string; }
export interface ConversationDetail { conversation: ChatConversation; messages: ChatMessage[]; }
export interface SendResult { userMessage: ChatMessage; assistantMessage: ChatMessage; }

@Injectable({ providedIn: 'root' })
export class AiChatApi {
  private http = inject(HttpClient);
  private base = `${environment.apiBase}/ai-chat`;

  status(): Observable<ChatStatus> { return this.http.get<ChatStatus>(`${this.base}/status`); }
  topics(): Observable<ChatTopic[]> { return this.http.get<ChatTopic[]>(`${this.base}/topics`); }
  conversations(topicId?: number | null, topicName?: string | null): Observable<ChatConversation[]> {
    let params = new HttpParams();
    if (topicId != null) params = params.set('topicId', topicId);
    else if (topicName) params = params.set('topicName', topicName);
    return this.http.get<ChatConversation[]>(`${this.base}/conversations`, { params });
  }
  start(body: { topicId: number | null; topicName: string | null; focus: string | null; depth: ChatDepth }): Observable<ChatConversation> {
    return this.http.post<ChatConversation>(`${this.base}/conversations`, body);
  }
  detail(id: number): Observable<ConversationDetail> { return this.http.get<ConversationDetail>(`${this.base}/conversations/${id}`); }
  update(id: number, body: { title?: string; depth?: ChatDepth; focus?: string }): Observable<ChatConversation> {
    return this.http.patch<ChatConversation>(`${this.base}/conversations/${id}`, body);
  }
  delete(id: number): Observable<void> { return this.http.delete<void>(`${this.base}/conversations/${id}`); }
  send(id: number, content: string): Observable<SendResult> {
    return this.http.post<SendResult>(`${this.base}/conversations/${id}/messages`, { content });
  }
}
