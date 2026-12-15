import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { AccessRequest } from '../../core/models';
import { Notifier } from '../../core/notifier.service';
import { RequestsPage } from './requests.page';

function pending(overrides: Partial<AccessRequest> = {}): AccessRequest {
  return {
    id: 'req-1',
    requester: { id: 'u1', fullName: 'Noah Patel', email: 'noah@accessflow.demo', department: 'Platform' },
    resource: {
      id: 'r1',
      name: 'Payments API',
      type: 'INTERNAL_SERVICE',
      sensitivity: 'HIGH',
      maxGrantDays: 30,
      owner: { id: 'o1', fullName: 'Olivia Bennett', email: 'olivia@accessflow.demo', department: 'Platform' },
    },
    permissionLevel: 'WRITE',
    justification: 'On-call for payments this sprint.',
    durationDays: 14,
    status: 'PENDING',
    reviewer: null,
    reviewComment: null,
    decidedAt: null,
    createdAt: new Date().toISOString(),
    updatedAt: new Date().toISOString(),
    version: 3,
    allowedActions: { approve: true, reject: true, cancel: false },
    ...overrides,
  };
}

const page = (content: AccessRequest[]) => ({ content, page: 0, size: 25, totalElements: content.length, totalPages: 1 });

describe('RequestsPage (review queue)', () => {
  let dialogResult: string | undefined;
  let notifier: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

  function render(scope: 'MINE' | 'REVIEW') {
    notifier = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [RequestsPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Notifier, useValue: notifier },
        { provide: MatDialog, useValue: { open: () => ({ afterClosed: () => of(dialogResult) }) } },
      ],
    });
    const fixture = TestBed.createComponent(RequestsPage);
    fixture.componentRef.setInput('scope', scope);
    fixture.detectChanges();
    return { fixture, http: TestBed.inject(HttpTestingController) };
  }

  const list = (http: HttpTestingController): TestRequest =>
    http.expectOne((r) => r.url === '/api/v1/access-requests' && r.method === 'GET');

  it('opens on pending requests, oldest first, without the redundant status column', async () => {
    const { fixture, http } = render('REVIEW');
    const request = list(http);
    expect(request.request.params.get('scope')).toBe('REVIEW');
    expect(request.request.params.get('status')).toBe('PENDING');
    expect(request.request.params.get('sort')).toBe('createdAt,asc');
    request.flush(page([pending()]));
    await fixture.whenStable();
    fixture.detectChanges();

    const headers = [...fixture.nativeElement.querySelectorAll('th')].map((th: Element) => th.textContent!.trim());
    expect(headers).not.toContain('Status');
    expect(fixture.nativeElement.querySelector('[aria-label="Approve request from Noah Patel"]')).not.toBeNull();
  });

  it('approves with the version the reviewer saw, then refreshes the queue', async () => {
    dialogResult = 'Approved for the sprint';
    const { fixture, http } = render('REVIEW');
    list(http).flush(page([pending()]));
    await fixture.whenStable();
    fixture.detectChanges();

    fixture.nativeElement.querySelector('[aria-label="Approve request from Noah Patel"]').click();
    const approve = http.expectOne('/api/v1/access-requests/req-1/approve');
    expect(approve.request.body).toEqual({ comment: 'Approved for the sprint', version: 3 });
    approve.flush(pending({ status: 'APPROVED' }));

    expect(notifier.success).toHaveBeenCalledWith('Request approved.');
    list(http).flush(page([]));
  });

  it('explains a lost race and reloads instead of acting on stale data', async () => {
    dialogResult = 'Not needed';
    const { fixture, http } = render('REVIEW');
    list(http).flush(page([pending()]));
    await fixture.whenStable();
    fixture.detectChanges();

    fixture.nativeElement.querySelector('[aria-label="Reject request from Noah Patel"]').click();
    http.expectOne('/api/v1/access-requests/req-1/reject').flush(
      { code: 'CONCURRENT_MODIFICATION', detail: 'This record was changed by someone else.' },
      { status: 409, statusText: 'Conflict' },
    );

    expect(notifier.error).toHaveBeenCalledWith(expect.stringContaining('changed by someone else'));
    list(http).flush(page([]));
  });

  it('does nothing when the reviewer dismisses the dialog', async () => {
    dialogResult = undefined;
    const { fixture, http } = render('REVIEW');
    list(http).flush(page([pending()]));
    await fixture.whenStable();
    fixture.detectChanges();

    fixture.nativeElement.querySelector('[aria-label="Approve request from Noah Patel"]').click();
    http.expectNone('/api/v1/access-requests/req-1/approve');
    http.expectNone((r) => r.url === '/api/v1/access-requests' && r.method === 'GET');
  });

  it('shows requesters their own requests with a cancel action', async () => {
    const { fixture, http } = render('MINE');
    const request = list(http);
    expect(request.request.params.get('scope')).toBe('MINE');
    expect(request.request.params.has('status')).toBe(false);
    request.flush(page([pending({ allowedActions: { approve: false, reject: false, cancel: true } })]));
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('Cancel');
    expect(fixture.nativeElement.querySelector('[aria-label^="Approve"]')).toBeNull();
  });
});
