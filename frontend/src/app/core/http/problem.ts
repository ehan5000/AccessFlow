import { HttpErrorResponse } from '@angular/common/http';

/** RFC 9457 problem document as produced by the AccessFlow API. */
export interface Problem {
  title?: string;
  status?: number;
  detail?: string;
  code?: string;
  requestId?: string;
  errors?: { field: string; message: string }[];
}

export function problemOf(error: unknown): Problem | null {
  if (error instanceof HttpErrorResponse && error.error && typeof error.error === 'object') {
    return error.error as Problem;
  }
  return null;
}

export function problemCode(error: unknown): string | null {
  return problemOf(error)?.code ?? null;
}

/** "durationDays" -> "Duration days" */
export function humanizeField(field: string): string {
  const spaced = field.replace(/([a-z0-9])([A-Z])/g, '$1 $2').replace(/[_.]/g, ' ').toLowerCase();
  return spaced.charAt(0).toUpperCase() + spaced.slice(1);
}

/** A message that is safe and useful to show to the person who triggered the error. */
export function errorMessage(error: unknown, fallback = 'Something went wrong. Please try again.'): string {
  if (!(error instanceof HttpErrorResponse)) {
    return fallback;
  }
  if (error.status === 0) {
    return 'Cannot reach the AccessFlow server. Check your connection and try again.';
  }
  const problem = problemOf(error);
  if (problem?.errors?.length) {
    return problem.errors.map((e) => `${humanizeField(e.field)} ${e.message}`).join('. ');
  }
  if (problem?.detail) {
    return problem.detail;
  }
  if (error.status >= 500) {
    return 'The server ran into a problem. Please try again shortly.';
  }
  return fallback;
}
