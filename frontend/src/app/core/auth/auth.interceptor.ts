import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, of, switchMap, throwError } from 'rxjs';
import { AUTH_ENDPOINTS, AuthService } from './auth.service';

/**
 * Attaches the bearer token to API calls, refreshes it shortly before it expires, and on a 401
 * performs one refresh-and-retry before treating the session as over.
 */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  if (!request.url.startsWith('/api/') || AUTH_ENDPOINTS.some((path) => request.url.startsWith(path))) {
    return next(request);
  }
  const auth = inject(AuthService);
  const hadSession = auth.isAuthenticated();
  const withToken = (token: string | null): HttpRequest<unknown> =>
    token ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : request;

  const token$ = auth.tokenExpiresSoon() ? auth.refresh() : of(auth.accessToken());

  return token$.pipe(
    switchMap((token) =>
      next(withToken(token)).pipe(
        catchError((error: unknown) => {
          if (!(error instanceof HttpErrorResponse) || error.status !== 401 || !hadSession) {
            return throwError(() => error);
          }
          return auth.refresh().pipe(
            switchMap((fresh) => {
              if (!fresh) {
                auth.sessionExpired();
                return throwError(() => error);
              }
              return next(withToken(fresh));
            }),
          );
        }),
      ),
    ),
  );
};
