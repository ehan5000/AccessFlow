import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { RouterLink } from '@angular/router';
import { ChartConfiguration } from 'chart.js';
import { forkJoin } from 'rxjs';
import { GrantsApi } from '../../core/api/access.api';
import { DashboardApi } from '../../core/api/dashboard.api';
import { AuthService } from '../../core/auth/auth.service';
import { errorMessage } from '../../core/http/problem';
import { ActivityItem, DashboardSummary, Grant, Trends, Utilization } from '../../core/models';
import { ChartView } from '../../shared/chart';
import { LabelPipe, RelativeTimePipe, enumLabel } from '../../shared/format';
import { EmptyState, KpiCard, PageHeader } from '../../shared/layout-parts';

const PALETTE = {
  indigo: '#6366f1',
  indigoSoft: 'rgba(99, 102, 241, 0.12)',
  rose: '#f43f5e',
  slate: '#94a3b8',
  types: ['#6366f1', '#06b6d4', '#f59e0b', '#10b981', '#ec4899'],
};

const SCOPE_TEXT = {
  ORGANIZATION: 'Organization-wide view',
  OWNED_RESOURCES: 'Resources you own',
  PERSONAL: 'Your access',
} as const;

@Component({
  selector: 'af-dashboard',
  imports: [
    MatButtonModule,
    MatButtonToggleModule,
    MatIconModule,
    MatProgressBarModule,
    RouterLink,
    DatePipe,
    DecimalPipe,
    KpiCard,
    PageHeader,
    EmptyState,
    ChartView,
    LabelPipe,
    RelativeTimePipe,
  ],
  templateUrl: './dashboard.page.html',
  styleUrl: './dashboard.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardPage implements OnInit {
  private readonly api = inject(DashboardApi);
  private readonly grantsApi = inject(GrantsApi);
  protected readonly auth = inject(AuthService);

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly summary = signal<DashboardSummary | null>(null);
  protected readonly trends = signal<Trends | null>(null);
  protected readonly utilization = signal<Utilization | null>(null);
  protected readonly activity = signal<ActivityItem[]>([]);
  protected readonly expiring = signal<Grant[]>([]);
  protected readonly trendDays = signal(30);

  protected readonly isReviewer = computed(() => this.auth.hasRole('APPROVER'));
  protected readonly firstName = computed(() => this.auth.user()?.fullName.split(' ')[0] ?? '');
  protected readonly scopeText = computed(() => {
    const scope = this.summary()?.scope;
    return scope ? SCOPE_TEXT[scope] : '';
  });

  protected readonly trendChart = computed<ChartConfiguration | null>(() => {
    const data = this.trends();
    if (!data) {
      return null;
    }
    const labels = data.points.map((p) =>
      new Date(`${p.date}T00:00:00`).toLocaleDateString('en', { month: 'short', day: 'numeric' }),
    );
    return {
      type: 'bar',
      data: {
        labels,
        datasets: [
          {
            type: 'line',
            label: 'Submitted',
            data: data.points.map((p) => p.submitted),
            borderColor: PALETTE.slate,
            borderDash: [4, 4],
            borderWidth: 2,
            pointRadius: 0,
            cubicInterpolationMode: 'monotone',
          },
          {
            label: 'Approved',
            data: data.points.map((p) => p.approved),
            backgroundColor: PALETTE.indigo,
            borderRadius: 4,
            stack: 'decisions',
          },
          {
            label: 'Rejected',
            data: data.points.map((p) => p.rejected),
            backgroundColor: PALETTE.rose,
            borderRadius: 4,
            stack: 'decisions',
          },
        ],
      },
      options: {
        interaction: { mode: 'index', intersect: false },
        plugins: { legend: { position: 'bottom', labels: { usePointStyle: true, boxWidth: 8 } } },
        scales: {
          x: { stacked: true, grid: { display: false }, ticks: { maxTicksLimit: 10 } },
          y: { stacked: true, beginAtZero: true, ticks: { precision: 0 }, grid: { color: '#eef0f4' } },
        },
      },
    } as ChartConfiguration;
  });

  protected readonly utilizationChart = computed<ChartConfiguration | null>(() => {
    const data = this.utilization();
    if (!data || data.topResources.length === 0) {
      return null;
    }
    return {
      type: 'bar',
      data: {
        labels: data.topResources.map((r) => r.name),
        datasets: [
          {
            label: 'Active grants',
            data: data.topResources.map((r) => r.activeGrants),
            backgroundColor: PALETTE.indigo,
            borderRadius: 4,
            barThickness: 14,
          },
          {
            label: 'Pending requests',
            data: data.topResources.map((r) => r.pendingRequests),
            backgroundColor: '#fbbf24',
            borderRadius: 4,
            barThickness: 14,
          },
        ],
      },
      options: {
        indexAxis: 'y',
        plugins: { legend: { position: 'bottom', labels: { usePointStyle: true, boxWidth: 8 } } },
        scales: {
          x: { beginAtZero: true, ticks: { precision: 0 }, grid: { color: '#eef0f4' } },
          y: { grid: { display: false } },
        },
      },
    } as ChartConfiguration;
  });

  protected readonly typeChart = computed<ChartConfiguration | null>(() => {
    const data = this.utilization();
    if (!data || data.byType.length === 0) {
      return null;
    }
    return {
      type: 'doughnut',
      data: {
        labels: data.byType.map((t) => enumLabel(t.type)),
        datasets: [
          {
            data: data.byType.map((t) => t.activeGrants),
            backgroundColor: PALETTE.types,
            borderWidth: 0,
          },
        ],
      },
      options: {
        cutout: '68%',
        plugins: { legend: { position: 'right', labels: { usePointStyle: true, boxWidth: 8 } } },
      },
    } as ChartConfiguration;
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    const reviewer = this.isReviewer();
    forkJoin({
      summary: this.api.summary(),
      trends: this.api.trends(this.trendDays()),
      activity: this.api.activity(8),
      expiring: this.grantsApi.search(
        { mine: !reviewer, status: 'ACTIVE', expiringWithinDays: 7 },
        { page: 0, size: 5, sort: 'expiresAt,asc' },
      ),
      ...(reviewer ? { utilization: this.api.utilization(8) } : {}),
    }).subscribe({
      next: (result) => {
        this.summary.set(result.summary);
        this.trends.set(result.trends);
        this.activity.set(result.activity);
        this.expiring.set(result.expiring.content);
        this.utilization.set((result as { utilization?: Utilization }).utilization ?? null);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.error.set(errorMessage(err, 'The dashboard could not be loaded.'));
        this.loading.set(false);
      },
    });
  }

  protected changeTrendWindow(days: number): void {
    this.trendDays.set(days);
    this.api.trends(days).subscribe({ next: (t) => this.trends.set(t) });
  }

  protected activityTone(item: ActivityItem): string {
    if (item.outcome === 'FAILURE') {
      return 'danger';
    }
    if (item.category === 'PERMISSION') {
      return 'success';
    }
    if (item.category === 'ACCESS_REQUEST') {
      return 'primary';
    }
    return 'neutral';
  }
}
