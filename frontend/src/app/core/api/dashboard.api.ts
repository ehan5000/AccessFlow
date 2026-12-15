import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { ActivityItem, DashboardSummary, Trends, Utilization } from '../models';
import { toParams } from './http-utils';

@Injectable({ providedIn: 'root' })
export class DashboardApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/v1/dashboard';

  summary(): Observable<DashboardSummary> {
    return this.http.get<DashboardSummary>(`${this.base}/summary`);
  }

  trends(days: number): Observable<Trends> {
    return this.http.get<Trends>(`${this.base}/trends`, { params: toParams({ days }) });
  }

  utilization(limit = 8): Observable<Utilization> {
    return this.http.get<Utilization>(`${this.base}/utilization`, { params: toParams({ limit }) });
  }

  activity(limit = 8): Observable<ActivityItem[]> {
    return this.http.get<ActivityItem[]>(`${this.base}/activity`, { params: toParams({ limit }) });
  }
}
