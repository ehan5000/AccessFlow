import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, input, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { DashboardSummary, Role } from '../../core/models';
import { ChartView } from '../../shared/chart';
import { DashboardPage } from './dashboard.page';

/** Stands in for the Chart.js wrapper: jsdom has no canvas. */
@Component({ selector: 'af-chart', template: '' })
class ChartStub {
  readonly config = input<unknown>();
  readonly label = input('');
  readonly height = input(0);
}

const SUMMARY: DashboardSummary = {
  scope: 'OWNED_RESOURCES',
  activeGrants: 16,
  pendingRequests: 8,
  expiringSoon: 3,
  resources: 5,
  approvedLast30Days: 13,
  rejectedLast30Days: 2,
  approvalRate: 86.7,
  medianDecisionHours: 20.25,
};

describe('DashboardPage', () => {
  function render(role: Role) {
    const ranks: Record<Role, number> = { EMPLOYEE: 0, APPROVER: 1, ADMIN: 2 };
    TestBed.configureTestingModule({
      imports: [DashboardPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: {
            user: signal({ fullName: 'Olivia Bennett', role }),
            hasRole: (required: Role) => ranks[role] >= ranks[required],
          },
        },
      ],
    });
    TestBed.overrideComponent(DashboardPage, { remove: { imports: [ChartView] }, add: { imports: [ChartStub] } });
    const fixture = TestBed.createComponent(DashboardPage);
    fixture.detectChanges();
    return { fixture, http: TestBed.inject(HttpTestingController) };
  }

  function respond(http: HttpTestingController, utilization: boolean) {
    http.expectOne('/api/v1/dashboard/summary').flush(SUMMARY);
    http.expectOne((r) => r.url === '/api/v1/dashboard/trends').flush({ scope: 'OWNED_RESOURCES', days: 30, points: [] });
    http.expectOne((r) => r.url === '/api/v1/dashboard/activity').flush([]);
    http.expectOne((r) => r.url === '/api/v1/grants').flush({ content: [], page: 0, size: 5, totalElements: 0, totalPages: 0 });
    if (utilization) {
      http.expectOne((r) => r.url === '/api/v1/dashboard/utilization').flush({ scope: 'OWNED_RESOURCES', topResources: [], byType: [] });
    }
  }

  it('shows KPIs computed by the backend', async () => {
    const { fixture, http } = render('APPROVER');
    respond(http, true);
    await fixture.whenStable();
    fixture.detectChanges();

    const values = [...fixture.nativeElement.querySelectorAll('[data-testid="kpi-value"]')].map((e: Element) => e.textContent!.trim());
    expect(values).toEqual(['16', '8', '3', '86.7%']);
    expect(fixture.nativeElement.textContent).toContain('Median decision in 20.3 h');
    expect(fixture.nativeElement.textContent).toContain('Resources you own');
  });

  it('asks for scoped grants and utilization only for reviewers', () => {
    const { http } = render('APPROVER');
    const grants = http.expectOne((r) => r.url === '/api/v1/grants');
    expect(grants.request.params.get('mine')).toBe('false');
    expect(grants.request.params.get('expiringWithinDays')).toBe('7');
    http.expectOne((r) => r.url === '/api/v1/dashboard/utilization');
  });

  it('employees see their own access and never call the reviewer-only endpoint', () => {
    const { http } = render('EMPLOYEE');
    const grants = http.expectOne((r) => r.url === '/api/v1/grants');
    expect(grants.request.params.get('mine')).toBe('true');
    http.expectNone((r) => r.url === '/api/v1/dashboard/utilization');
  });

  it('offers a retry when loading fails', async () => {
    const { fixture, http } = render('EMPLOYEE');
    http.expectOne('/api/v1/dashboard/summary').flush({ detail: 'Database unavailable' }, { status: 503, statusText: 'Unavailable' });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[role="alert"]').textContent).toContain('Database unavailable');
  });
});
