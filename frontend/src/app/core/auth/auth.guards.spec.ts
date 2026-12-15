import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { Role } from '../models';
import { Notifier } from '../notifier.service';
import { authGuard, roleGuard } from './auth.guards';
import { AuthService } from './auth.service';

describe('route guards', () => {
  let notifier: { error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    notifier = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Notifier, useValue: notifier },
      ],
    });
  });

  async function signInAs(role: Role): Promise<void> {
    const auth = TestBed.inject(AuthService);
    const done = firstValueFrom(auth.login('x@accessflow.demo', 'pw'));
    TestBed.inject(HttpTestingController)
      .expectOne('/api/v1/auth/login')
      .flush({
        accessToken: 't',
        tokenType: 'Bearer',
        expiresAt: '',
        expiresIn: 900,
        user: { id: '1', email: 'x@accessflow.demo', fullName: 'X', role, department: 'D', jobTitle: null, enabled: true, locked: false, lastLoginAt: null, createdAt: '', version: 0 },
      });
    await done;
  }

  const run = (guard: typeof authGuard, url = '/approvals') =>
    TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
    );

  it('sends anonymous visitors to sign-in and remembers where they were going', () => {
    const result = run(authGuard, '/grants?status=ACTIVE') as UrlTree;
    expect(result.toString()).toBe('/login?returnUrl=%2Fgrants%3Fstatus%3DACTIVE');
  });

  it('keeps employees out of approver pages', async () => {
    await signInAs('EMPLOYEE');
    const result = run(roleGuard('APPROVER')) as UrlTree;
    expect(result.toString()).toBe('/dashboard');
    expect(notifier.error).toHaveBeenCalled();
  });

  it('applies the role hierarchy: administrators may use approver pages', async () => {
    await signInAs('ADMIN');
    expect(run(roleGuard('APPROVER'))).toBe(true);
  });

  it('approvers cannot reach administration', async () => {
    await signInAs('APPROVER');
    expect(run(roleGuard('ADMIN'))).toBeInstanceOf(UrlTree);
    expect(run(roleGuard('APPROVER'))).toBe(true);
  });
});
