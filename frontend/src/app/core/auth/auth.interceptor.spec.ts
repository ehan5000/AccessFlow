import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { TokenResponse } from '../models';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

function tokenResponse(token: string, expiresIn = 900): TokenResponse {
  return {
    accessToken: token,
    tokenType: 'Bearer',
    expiresAt: new Date(Date.now() + expiresIn * 1000).toISOString(),
    expiresIn,
    user: {
      id: 'u1',
      email: 'employee@accessflow.demo',
      fullName: 'Alex Morgan',
      role: 'EMPLOYEE',
      department: 'Platform',
      jobTitle: null,
      enabled: true,
      locked: false,
      lastLoginAt: null,
      createdAt: '2026-01-01T00:00:00Z',
      version: 0,
    },
  };
}

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
  });

  afterEach(() => backend.verify());

  async function signIn(token = 'token-1', expiresIn = 900): Promise<void> {
    const done = firstValueFrom(auth.login('employee@accessflow.demo', 'pw'));
    backend.expectOne('/api/v1/auth/login').flush(tokenResponse(token, expiresIn));
    await done;
  }

  it('attaches the access token to API calls but not to the auth endpoints', async () => {
    await signIn();

    http.get('/api/v1/grants').subscribe();
    expect(backend.expectOne('/api/v1/grants').request.headers.get('Authorization')).toBe('Bearer token-1');

    http.post('/api/v1/auth/logout', null).subscribe();
    expect(backend.expectOne('/api/v1/auth/logout').request.headers.has('Authorization')).toBe(false);
  });

  it('never sends the token to other origins', async () => {
    await signIn();
    http.get('https://example.com/data').subscribe();
    expect(backend.expectOne('https://example.com/data').request.headers.has('Authorization')).toBe(false);
  });

  it('refreshes once on 401 and retries the request with the new token', async () => {
    await signIn('stale');
    const result = firstValueFrom(http.get<{ ok: boolean }>('/api/v1/grants'));

    backend.expectOne('/api/v1/grants').flush(null, { status: 401, statusText: 'Unauthorized' });
    backend.expectOne('/api/v1/auth/refresh').flush(tokenResponse('fresh'));
    const retry = backend.expectOne('/api/v1/grants');
    expect(retry.request.headers.get('Authorization')).toBe('Bearer fresh');
    retry.flush({ ok: true });

    await expect(result).resolves.toEqual({ ok: true });
  });

  it('shares a single refresh between concurrent 401s (rotation would otherwise flag reuse)', async () => {
    await signIn('stale');
    const first = firstValueFrom(http.get('/api/v1/grants'));
    const second = firstValueFrom(http.get('/api/v1/catalog'));

    backend.expectOne('/api/v1/grants').flush(null, { status: 401, statusText: 'Unauthorized' });
    backend.expectOne('/api/v1/catalog').flush(null, { status: 401, statusText: 'Unauthorized' });
    const refreshes = backend.match('/api/v1/auth/refresh');
    expect(refreshes.length).toBe(1);
    refreshes[0].flush(tokenResponse('fresh'));

    backend.expectOne('/api/v1/grants').flush([]);
    backend.expectOne('/api/v1/catalog').flush([]);
    await Promise.all([first, second]);
  });

  it('ends the session when the refresh token is rejected', async () => {
    await signIn('stale');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const result = firstValueFrom(http.get('/api/v1/grants'));

    backend.expectOne('/api/v1/grants').flush(null, { status: 401, statusText: 'Unauthorized' });
    backend.expectOne('/api/v1/auth/refresh').flush(null, { status: 401, statusText: 'Unauthorized' });

    await expect(result).rejects.toMatchObject({ status: 401 });
    expect(auth.isAuthenticated()).toBe(false);
    expect(navigate).toHaveBeenCalledWith(['/login'], expect.objectContaining({ queryParams: expect.objectContaining({ reason: 'expired' }) }));
  });

  it('does not retry authorization failures (403 is a decision, not an expired session)', async () => {
    await signIn();
    const result = firstValueFrom(http.get('/api/v1/audit-events'));
    backend.expectOne('/api/v1/audit-events').flush({ code: 'ACCESS_DENIED' }, { status: 403, statusText: 'Forbidden' });

    await expect(result).rejects.toMatchObject({ status: 403 });
    backend.expectNone('/api/v1/auth/refresh');
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('refreshes proactively when the token is about to expire', async () => {
    await signIn('nearly-expired', 10);
    http.get('/api/v1/grants').subscribe();

    backend.expectOne('/api/v1/auth/refresh').flush(tokenResponse('fresh'));
    expect(backend.expectOne('/api/v1/grants').request.headers.get('Authorization')).toBe('Bearer fresh');
  });
});
