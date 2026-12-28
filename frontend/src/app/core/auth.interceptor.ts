import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { environment } from '../../environments/environment';
import { AuthService } from './auth.service';

/** Adds "Authorization: Bearer <token>" to API calls; on 401 it logs out and sends you to /login. */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  const isApi = req.url.startsWith(environment.apiBase) || req.url.startsWith('/api/');
  const token = auth.token();
  const request = isApi && token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;
  return next(request).pipe(
    catchError((e: unknown) => {
      if (isApi && e instanceof HttpErrorResponse && e.status === 401) auth.logout(router.url);
      return throwError(() => e);
    })
  );
};
