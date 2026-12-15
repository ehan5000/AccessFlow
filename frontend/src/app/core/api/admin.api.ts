import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AuditCategory,
  AuditEvent,
  AuditOutcome,
  Page,
  Resource,
  ResourceType,
  Role,
  Sensitivity,
  User,
} from '../models';
import { PageRequest, toParams } from './http-utils';

export interface ResourcePayload {
  name: string;
  type: ResourceType;
  description: string;
  sensitivity: Sensitivity;
  ownerId: string;
  maxGrantDays: number | null;
  version: number | null;
}

export interface NewUserPayload {
  email: string;
  fullName: string;
  role: Role;
  department: string;
  jobTitle: string | null;
  password: string;
}

export interface AuditFilters {
  search?: string | null;
  category?: AuditCategory | null;
  outcome?: AuditOutcome | null;
  from?: string | null;
  to?: string | null;
}

@Injectable({ providedIn: 'root' })
export class ResourcesApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/v1/resources';

  search(
    filters: { search?: string | null; type?: ResourceType | null; includeArchived?: boolean },
    page: PageRequest,
  ): Observable<Page<Resource>> {
    return this.http.get<Page<Resource>>(this.base, { params: toParams({ ...filters, ...page }) });
  }

  create(payload: ResourcePayload): Observable<Resource> {
    return this.http.post<Resource>(this.base, payload);
  }

  update(id: string, payload: ResourcePayload): Observable<Resource> {
    return this.http.put<Resource>(`${this.base}/${id}`, payload);
  }

  archive(resource: Resource): Observable<Resource> {
    return this.http.post<Resource>(`${this.base}/${resource.id}/archive`, null, {
      params: toParams({ version: resource.version }),
    });
  }
}

@Injectable({ providedIn: 'root' })
export class UsersApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/v1/users';

  search(filters: { search?: string | null; role?: Role | null }, page: PageRequest): Observable<Page<User>> {
    return this.http.get<Page<User>>(this.base, { params: toParams({ ...filters, ...page }) });
  }

  create(payload: NewUserPayload): Observable<User> {
    return this.http.post<User>(this.base, payload);
  }

  changeRole(user: User, role: Role): Observable<User> {
    return this.http.patch<User>(`${this.base}/${user.id}/role`, { role, version: user.version });
  }

  changeStatus(user: User, enabled: boolean): Observable<User> {
    return this.http.patch<User>(`${this.base}/${user.id}/status`, { enabled, version: user.version });
  }
}

@Injectable({ providedIn: 'root' })
export class AuditApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/v1/audit-events';

  search(filters: AuditFilters, page: PageRequest): Observable<Page<AuditEvent>> {
    return this.http.get<Page<AuditEvent>>(this.base, { params: toParams({ ...filters, ...page }) });
  }

  export(filters: AuditFilters): Observable<HttpResponse<Blob>> {
    return this.http.get(`${this.base}/export`, {
      params: toParams({ ...filters }),
      observe: 'response',
      responseType: 'blob',
    });
  }
}
