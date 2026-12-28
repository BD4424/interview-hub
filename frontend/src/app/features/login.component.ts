import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthService } from '../core/auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [FormsModule],
  template: `
  <div class="wrap">
    <form class="card-login" (ngSubmit)="submit()" autocomplete="on" aria-labelledby="login-title">
      <div class="brand">
        <span class="logo" aria-hidden="true">✦</span>
        <div><h1 id="login-title">Interview Prep Hub</h1><p>Sign in to continue</p></div>
      </div>

      @if (error()) { <div class="err" role="alert">{{ error() }}</div> }

      <label for="lg-user">Username</label>
      <input id="lg-user" name="username" [(ngModel)]="username" autocomplete="username" required autofocus [disabled]="busy()">

      <label for="lg-pass">Password</label>
      <div class="pw">
        <input id="lg-pass" name="password" [type]="show() ? 'text' : 'password'" [(ngModel)]="password"
               autocomplete="current-password" required [disabled]="busy()">
        <button type="button" class="eye" (click)="show.set(!show())" [attr.aria-label]="show() ? 'Hide password' : 'Show password'">
          {{ show() ? 'Hide' : 'Show' }}
        </button>
      </div>

      <button type="submit" class="go" [disabled]="busy() || !username.trim() || !password">
        {{ busy() ? 'Signing in…' : 'Sign in' }}
      </button>
    </form>
  </div>
  `,
  styles: [`
    :host { display:block; }
    .wrap { min-height: calc(100vh - 6rem); display:grid; place-items:center; padding:1rem; }
    .card-login { width:100%; max-width:380px; background: var(--card); border:1px solid var(--line); border-radius: var(--radius);
                  box-shadow: var(--shadow-lg); padding:1.75rem 1.6rem; display:flex; flex-direction:column; gap:.45rem; color: var(--ink); }
    .brand { display:flex; gap:.8rem; align-items:center; margin-bottom:.8rem; }
    .logo { width:42px; height:42px; border-radius:12px; background: var(--grad); color:#fff; display:grid; place-items:center; font-size:1.2rem; flex:none; }
    h1 { margin:0; font-size:1.25rem; }
    .brand p { margin:0; color: var(--muted); font-size:.88rem; }
    label { font-size:.8rem; font-weight:700; color: var(--muted); margin-top:.35rem; }
    input { width:100%; background: var(--bg-2); color: var(--ink); border:1px solid var(--line); border-radius:10px; padding:.65rem .75rem; font:inherit; }
    input:focus-visible, button:focus-visible { outline:2px solid var(--brand); outline-offset:2px; }
    .pw { position:relative; }
    .pw input { padding-right:4.2rem; }
    .eye { position:absolute; right:.35rem; top:50%; transform:translateY(-50%); background:transparent; color: var(--brand); border:none;
           padding:.3rem .5rem; font-size:.8rem; box-shadow:none; }
    .eye:hover:not(:disabled) { box-shadow:none; background: var(--bg-2); }
    .go { margin-top:1rem; width:100%; padding:.7rem; font-size:.95rem; }
    .go:disabled { opacity:.6; cursor:not-allowed; }
    .err { background: var(--bad-soft); color: var(--bad-2); border-radius:10px; padding:.6rem .8rem; font-size:.88rem; }
  `]
})
export class LoginComponent {
  private auth = inject(AuthService);
  private router = inject(Router);
  private route = inject(ActivatedRoute);

  username = '';
  password = '';
  busy = signal(false);
  error = signal('');
  show = signal(false);

  submit(): void {
    if (this.busy() || !this.username.trim() || !this.password) return;
    this.busy.set(true);
    this.error.set('');
    this.auth.login(this.username.trim(), this.password).subscribe({
      next: () => {
        this.password = '';
        this.router.navigateByUrl(this.safeReturnUrl());
      },
      error: (e: unknown) => {
        this.busy.set(false);
        this.password = '';
        if (e instanceof HttpErrorResponse) {
          this.error.set(e.status === 0 ? 'Cannot reach the server. Is the backend running on :8080?'
                        : (e.error?.message ?? 'Sign-in failed.'));
        } else this.error.set('Sign-in failed.');
      }
    });
  }

  /** Only allow in-app paths (prevents redirecting to another site via ?returnUrl=). */
  private safeReturnUrl(): string {
    const u = this.route.snapshot.queryParamMap.get('returnUrl') ?? '';
    return u.startsWith('/') && !u.startsWith('//') && !u.startsWith('/login') ? u : '/dashboard';
  }
}
