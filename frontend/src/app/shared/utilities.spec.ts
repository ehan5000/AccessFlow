import { HttpErrorResponse } from '@angular/common/http';
import { diffStates } from '../features/audit/state-diff';
import { durationOptions } from '../features/catalog/request-access.dialog';
import { errorMessage, humanizeField } from '../core/http/problem';
import { PASSWORD_PATTERN } from '../features/admin/user-form.dialog';
import { durationLabel, enumLabel, relativeTime } from './format';

describe('errorMessage', () => {
  const problem = (status: number, body: unknown) => new HttpErrorResponse({ status, error: body });

  it('lists field errors from a validation problem', () => {
    const error = problem(400, {
      code: 'VALIDATION_FAILED',
      detail: 'One or more fields are invalid.',
      errors: [{ field: 'durationDays', message: 'must be less than or equal to 365' }],
    });
    expect(errorMessage(error)).toBe('Duration days must be less than or equal to 365');
  });

  it('uses the problem detail when there are no field errors', () => {
    expect(errorMessage(problem(403, { code: 'SELF_APPROVAL_FORBIDDEN', detail: 'You cannot review your own access request.' })))
      .toBe('You cannot review your own access request.');
  });

  it('never shows raw server errors for 5xx responses without a problem body', () => {
    expect(errorMessage(problem(502, '<html>Bad gateway</html>'))).toBe('The server ran into a problem. Please try again shortly.');
  });

  it('explains network failures', () => {
    expect(errorMessage(problem(0, null))).toContain('Cannot reach');
  });

  it('humanizes camelCase field names', () => {
    expect(humanizeField('maxGrantDays')).toBe('Max grant days');
  });
});

describe('diffStates', () => {
  it('classifies each field of an audit snapshot', () => {
    const rows = diffStates('{"status":"ACTIVE","level":"READ","note":"x"}', '{"status":"REVOKED","level":"READ","endedBy":"admin"}');
    expect(rows).toEqual([
      { key: 'status', before: 'ACTIVE', after: 'REVOKED', change: 'changed' },
      { key: 'level', before: 'READ', after: 'READ', change: 'same' },
      { key: 'note', before: 'x', after: '', change: 'removed' },
      { key: 'endedBy', before: '', after: 'admin', change: 'added' },
    ]);
  });

  it('handles creation events with no before state and non-JSON text', () => {
    expect(diffStates(null, '{"a":1}')).toEqual([{ key: 'a', before: '', after: '1', change: 'added' }]);
    expect(diffStates('plain text', null)[0]).toMatchObject({ key: 'value', before: 'plain text', change: 'removed' });
  });
});

describe('formatting helpers', () => {
  it('labels enum values', () => {
    expect(enumLabel('INTERNAL_SERVICE')).toBe('Internal service');
    expect(enumLabel(null)).toBe('');
  });

  it('pluralizes durations', () => {
    expect(durationLabel(1)).toBe('1 day');
    expect(durationLabel(30)).toBe('30 days');
    expect(durationLabel(null)).toBe('No end date');
  });

  it('formats relative times in both directions', () => {
    const now = Date.parse('2026-06-01T12:00:00Z');
    expect(relativeTime('2026-06-01T09:00:00Z', now)).toBe('3 hours ago');
    expect(relativeTime('2026-06-06T12:00:00Z', now)).toBe('in 5 days');
    expect(relativeTime('2026-06-01T11:59:30Z', now)).toBe('just now');
  });
});

describe('durationOptions', () => {
  it('never offers more than the resource maximum and always offers the maximum itself', () => {
    expect(durationOptions(45)).toEqual([1, 3, 7, 14, 30, 45]);
    expect(durationOptions(30)).toEqual([1, 3, 7, 14, 30]);
    expect(Math.max(...durationOptions(null))).toBe(365);
  });
});

describe('PASSWORD_PATTERN', () => {
  it('mirrors the server password policy', () => {
    expect(PASSWORD_PATTERN.test('Sufficiently-Long-9')).toBe(true);
    expect(PASSWORD_PATTERN.test('short-A1')).toBe(false);
    expect(PASSWORD_PATTERN.test('alllowercase-123')).toBe(false);
    expect(PASSWORD_PATTERN.test('NoDigitsInThisOne')).toBe(false);
  });
});
