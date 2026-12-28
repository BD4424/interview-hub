import { HttpBackend, HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, tap } from 'rxjs';
import { environment } from '../../environments/environment';

export interface AuthSession { token: string; username: string; expiresAt: string; }

const STORAGE_KEY = 'iph.auth';

@Injectable({ providedIn: 'root' })
export class AuthService {
  // HttpBackend bypasses interceptors: the login call must not carry (or react to) an old token.
  private http = new HttpClient(inject(HttpBackend));
  private router = inject(Router);
  private session = signal<AuthSession | null>(this.read());

  user = computed(() => this.session()?.username ?? null);

  loggedIn(): boolean {
    const s = this.session();
    return !!s && new Date(s.expiresAt).getTime() > Date.now();
  }

  token(): string | null { return this.loggedIn() ? this.session()!.token : null; }

  login(username: string, password: string): Observable<AuthSession> {
    return this.http.post<AuthSession>(`${environment.apiBase}/auth/login`, { username, password }).pipe(
      tap(s => { localStorage.setItem(STORAGE_KEY, JSON.stringify(s)); this.session.set(s); })
    );
  }

  logout(returnUrl?: string): void {
    localStorage.removeItem(STORAGE_KEY);
    this.session.set(null);
    const keep = returnUrl && returnUrl !== '/login' && !returnUrl.startsWith('/login?');
    this.router.navigate(['/login'], keep ? { queryParams: { returnUrl } } : {});
  }

  private read(): AuthSession | null {
    try {
      const s = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null') as AuthSession | null;
      return s && s.token && s.expiresAt ? s : null;
    } catch { return null; }
  }
}
