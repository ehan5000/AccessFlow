import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, finalize, firstValueFrom, map, of, shareReplay } from 'rxjs';
import { Role, TokenResponse, User } from '../models';

interface Session {
  accessToken: string;
  expiresAt: number;
  user: User;
}

const ROLE_RANK: Record<Role, number> = { EMPLOYEE: 0, APPROVER: 1, ADMIN: 2 };

export const AUTH_ENDPOINTS = ['/api/v1/auth/login', '/api/v1/auth/refresh', '/api/v1/auth/logout'];

/**
 * Holds the session. The short-lived access token lives only in memory (never in
 * localStorage, where any injected script could read it). The refresh token is an HttpOnly,
 * SameSite=Strict cookie scoped to /api/v1/auth, so a page reload restores the session by
 * calling {@link refresh} without the token ever being visible to JavaScript.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  private readonly session = signal<Session | null>(null);
  private refreshInFlight: Observable<string | null> | null = null;

  readonly user = computed(() => this.session()?.user ?? null);
  readonly isAuthenticated = computed(() => this.session() !== null);
  readonly role = computed(() => this.user()?.role ?? null);

  accessToken(): string | null {
    return this.session()?.accessToken ?? null;
  }

  /** True when the access token is missing or will expire within the skew window. */
  tokenExpiresSoon(skewMs = 30_000): boolean {
    const current = this.session();
    return current !== null && current.expiresAt - Date.now() < skewMs;
  }

  /** Role hierarchy: ADMIN includes APPROVER, which includes EMPLOYEE (mirrors the backend). */
  hasRole(required: Role): boolean {
    const role = this.role();
    return role !== null && ROLE_RANK[role] >= ROLE_RANK[required];
  }

  login(email: string, password: string): Observable<User> {
    return this.http
      .post<TokenResponse>('/api/v1/auth/login', { email, password })
      .pipe(map((response) => this.accept(response)));
  }

  /**
   * Exchanges the refresh cookie for a new access token. Concurrent callers share a single
   * request: the backend rotates refresh tokens and treats a replayed one as theft, so two
   * parallel refreshes from the same tab would log the user out.
   */
  refresh(): Observable<string | null> {
    if (!this.refreshInFlight) {
      this.refreshInFlight = this.http.post<TokenResponse>('/api/v1/auth/refresh', null).pipe(
        map((response) => {
          this.accept(response);
          return response.accessToken;
        }),
        catchError(() => {
          this.session.set(null);
          return of(null);
        }),
        finalize(() => (this.refreshInFlight = null)),
        shareReplay(1),
      );
    }
    return this.refreshInFlight;
  }

  /** Called once at startup: resumes an existing session if the refresh cookie is still valid. */
  restoreSession(): Promise<void> {
    return firstValueFrom(this.refresh()).then(() => undefined);
  }

  logout(): void {
    this.http
      .post('/api/v1/auth/logout', null)
      .pipe(catchError(() => of(null)))
      .subscribe(() => {
        this.session.set(null);
        void this.router.navigate(['/login']);
      });
  }

  /** The server no longer accepts this session (expired, revoked, role changed...). */
  sessionExpired(): void {
    if (this.session() === null && this.router.url.startsWith('/login')) {
      return;
    }
    this.session.set(null);
    void this.router.navigate(['/login'], {
      queryParams: { reason: 'expired', returnUrl: this.router.url },
    });
  }

  private accept(response: TokenResponse): User {
    this.session.set({
      accessToken: response.accessToken,
      expiresAt: Date.now() + response.expiresIn * 1000,
      user: response.user,
    });
    return response.user;
  }
}
