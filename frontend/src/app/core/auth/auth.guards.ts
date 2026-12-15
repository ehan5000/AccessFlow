import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Role } from '../models';
import { Notifier } from '../notifier.service';
import { AuthService } from './auth.service';

/** Pages behind sign-in. The session is restored before the first navigation, so this is synchronous. */
export const authGuard: CanActivateFn = (_route, state) => {
  if (inject(AuthService).isAuthenticated()) {
    return true;
  }
  return inject(Router).createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
};

/** The sign-in page is pointless with an active session. */
export const guestGuard: CanActivateFn = () =>
  inject(AuthService).isAuthenticated() ? inject(Router).createUrlTree(['/dashboard']) : true;

/**
 * Hides pages from roles that cannot use them. This is a usability measure only: every
 * endpoint behind these pages enforces the same rule on the server.
 */
export function roleGuard(required: Role): CanActivateFn {
  return () => {
    if (inject(AuthService).hasRole(required)) {
      return true;
    }
    inject(Notifier).error('You do not have access to that page.');
    return inject(Router).createUrlTree(['/dashboard']);
  };
}
