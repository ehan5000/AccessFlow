import { HttpParams, HttpResponse } from '@angular/common/http';

export type QueryValue = string | number | boolean | null | undefined;

/** Builds query parameters, leaving out empty filters. */
export function toParams(values: Record<string, QueryValue>): HttpParams {
  let params = new HttpParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== null && value !== undefined && value !== '') {
      params = params.set(key, String(value));
    }
  }
  return params;
}

export interface PageRequest {
  page: number;
  size: number;
  /** "field,asc" or "field,desc"; must be one of the endpoint's sortable fields. */
  sort?: string | null;
}

/** Saves a CSV (or any blob) response using the server-provided file name. */
export function saveDownload(response: HttpResponse<Blob>, fallbackName: string): void {
  const disposition = response.headers.get('Content-Disposition') ?? '';
  const match = /filename="?([^";]+)"?/i.exec(disposition);
  const name = match?.[1] ?? fallbackName;
  const url = URL.createObjectURL(response.body ?? new Blob());
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 0);
}
