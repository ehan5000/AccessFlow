import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AccessRequest,
  CatalogItem,
  Grant,
  GrantStatus,
  Page,
  PermissionLevel,
  RequestStatus,
  ResourceType,
  Sensitivity,
} from '../models';
import { PageRequest, toParams } from './http-utils';

export interface SubmitAccessRequest {
  resourceId: string;
  permissionLevel: PermissionLevel;
  justification: string;
  durationDays: number | null;
}

export interface RequestFilters {
  scope: 'MINE' | 'REVIEW';
  status?: RequestStatus | null;
  permissionLevel?: PermissionLevel | null;
  search?: string | null;
}

export interface GrantFilters {
  mine: boolean;
  status?: GrantStatus | null;
  permissionLevel?: PermissionLevel | null;
  expiringWithinDays?: number | null;
  resourceId?: string | null;
  search?: string | null;
}

export interface CatalogFilters {
  search?: string | null;
  type?: ResourceType | null;
  sensitivity?: Sensitivity | null;
}

@Injectable({ providedIn: 'root' })
export class AccessRequestsApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/v1/access-requests';

  submit(body: SubmitAccessRequest): Observable<AccessRequest> {
    return this.http.post<AccessRequest>(this.base, body);
  }

  search(filters: RequestFilters, page: PageRequest): Observable<Page<AccessRequest>> {
    return this.http.get<Page<AccessRequest>>(this.base, { params: toParams({ ...filters, ...page }) });
  }

  approve(request: AccessRequest, comment: string | null): Observable<AccessRequest> {
    return this.http.post<AccessRequest>(`${this.base}/${request.id}/approve`, {
      comment,
      version: request.version,
    });
  }

  reject(request: AccessRequest, comment: string): Observable<AccessRequest> {
    return this.http.post<AccessRequest>(`${this.base}/${request.id}/reject`, {
      comment,
      version: request.version,
    });
  }

  cancel(request: AccessRequest): Observable<AccessRequest> {
    return this.http.post<AccessRequest>(`${this.base}/${request.id}/cancel`, null, {
      params: toParams({ version: request.version }),
    });
  }

  export(filters: RequestFilters): Observable<HttpResponse<Blob>> {
    return this.http.get(`${this.base}/export`, {
      params: toParams({ ...filters }),
      observe: 'response',
      responseType: 'blob',
    });
  }
}

@Injectable({ providedIn: 'root' })
export class GrantsApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/v1/grants';

  search(filters: GrantFilters, page: PageRequest): Observable<Page<Grant>> {
    return this.http.get<Page<Grant>>(this.base, { params: toParams({ ...filters, ...page }) });
  }

  revoke(grant: Grant, reason: string): Observable<Grant> {
    return this.http.post<Grant>(`${this.base}/${grant.id}/revoke`, { reason, version: grant.version });
  }

  export(filters: GrantFilters): Observable<HttpResponse<Blob>> {
    return this.http.get(`${this.base}/export`, {
      params: toParams({ ...filters }),
      observe: 'response',
      responseType: 'blob',
    });
  }
}

@Injectable({ providedIn: 'root' })
export class CatalogApi {
  private readonly http = inject(HttpClient);

  browse(filters: CatalogFilters, page: PageRequest): Observable<Page<CatalogItem>> {
    return this.http.get<Page<CatalogItem>>('/api/v1/catalog', {
      params: toParams({ ...filters, ...page }),
    });
  }
}
