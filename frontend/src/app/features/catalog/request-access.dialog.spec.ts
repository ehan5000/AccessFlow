import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { CatalogItem } from '../../core/models';
import { RequestAccessDialog } from './request-access.dialog';

function item(overrides: Partial<CatalogItem> = {}, maxGrantDays: number | null = 30): CatalogItem {
  return {
    resource: {
      id: 'r1',
      name: 'Billing Database',
      type: 'DATABASE',
      description: 'Invoices and subscriptions',
      sensitivity: 'HIGH',
      owner: { id: 'o1', fullName: 'Sofia Alvarez', email: 'sofia@accessflow.demo' },
      maxGrantDays,
      archived: false,
      createdAt: '',
      updatedAt: '',
      version: 0,
    },
    myGrant: null,
    myPendingRequest: null,
    ...overrides,
  };
}

describe('RequestAccessDialog', () => {
  let close: ReturnType<typeof vi.fn>;

  function open(data: CatalogItem) {
    close = vi.fn();
    TestBed.configureTestingModule({
      imports: [RequestAccessDialog],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: MAT_DIALOG_DATA, useValue: data },
        { provide: MatDialogRef, useValue: { close } },
      ],
    });
    const fixture = TestBed.createComponent(RequestAccessDialog);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement, http: TestBed.inject(HttpTestingController) };
  }

  const radio = (el: HTMLElement, label: string) =>
    [...el.querySelectorAll<HTMLElement>('.level')].find((l) => l.textContent!.includes(label))!.querySelector('input')!;

  it('disables levels already covered by the current grant and preselects the next one', () => {
    const { el } = open(item({ myGrant: { id: 'g1', permissionLevel: 'WRITE', expiresAt: null } }));

    expect(radio(el, 'Read').disabled).toBe(true);
    expect(radio(el, 'Write').disabled).toBe(true);
    expect(radio(el, 'Admin').disabled).toBe(false);
    expect(radio(el, 'Admin').checked).toBe(true);
    expect(el.querySelector('h2')!.textContent).toContain('Request more access');
  });

  it('does not submit without a meaningful justification', async () => {
    const { fixture, el, http } = open(item());
    const textarea = el.querySelector('textarea')!;
    textarea.value = 'too short';
    textarea.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('[data-testid="submit-request"]')!.click();
    await fixture.whenStable();

    http.expectNone('/api/v1/access-requests');
    expect(el.textContent).toContain('at least 20 characters');
  });

  it('submits the chosen level, duration and trimmed justification', async () => {
    const { fixture, el, http } = open(item());
    const textarea = el.querySelector('textarea')!;
    textarea.value = '  Investigating INC-4411 in the billing pipeline.  ';
    textarea.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('[data-testid="submit-request"]')!.click();
    await fixture.whenStable();

    const request = http.expectOne('/api/v1/access-requests');
    expect(request.request.body).toEqual({
      resourceId: 'r1',
      permissionLevel: 'READ',
      justification: 'Investigating INC-4411 in the billing pipeline.',
      durationDays: 7,
    });
    request.flush({ id: 'req-1' });
    expect(close).toHaveBeenCalledWith({ id: 'req-1' });
  });

  it('shows the server explanation when the request is refused', async () => {
    const { fixture, el, http } = open(item());
    const textarea = el.querySelector('textarea')!;
    textarea.value = 'Investigating INC-4411 in the billing pipeline.';
    textarea.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('[data-testid="submit-request"]')!.click();

    http.expectOne('/api/v1/access-requests').flush(
      { code: 'DUPLICATE_PENDING_REQUEST', detail: 'You already have a pending request for Billing Database.' },
      { status: 409, statusText: 'Conflict' },
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect(el.querySelector('[role="alert"]')!.textContent).toContain('already have a pending request');
    expect(close).not.toHaveBeenCalled();
  });

  it('offers an open-ended grant only when the resource allows it', () => {
    const bounded = open(item({}, 30));
    expect(bounded.el.textContent).toContain('Maximum 30 days');
    TestBed.resetTestingModule();

    const open_ = open(item({}, null));
    expect(open_.el.textContent).not.toContain('Maximum');
  });
});
