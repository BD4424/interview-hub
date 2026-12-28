import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

/** Protects every page except /login. */
export const authGuard: CanActivateFn = (_route, state) =>
  inject(AuthService).loggedIn() ? true : inject(Router).createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });

/** Keeps a logged-in user away from the login page. */
export const loginPageGuard: CanActivateFn = () =>
  inject(AuthService).loggedIn() ? inject(Router).createUrlTree(['/dashboard']) : true;
