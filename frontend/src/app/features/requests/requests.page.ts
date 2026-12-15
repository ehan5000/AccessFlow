import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSortModule, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';
import { debounceTime, distinctUntilChanged } from 'rxjs';
import { AccessRequestsApi, RequestFilters } from '../../core/api/access.api';
import { saveDownload } from '../../core/api/http-utils';
import { errorMessage } from '../../core/http/problem';
import { AccessRequest, REQUEST_STATUSES, RequestStatus } from '../../core/models';
import { Notifier } from '../../core/notifier.service';
import { Avatar, LevelBadge, SensitivityBadge, StatusChip } from '../../shared/badges';
import { DurationPipe, LabelPipe, RelativeTimePipe } from '../../shared/format';
import { EmptyState, PageHeader } from '../../shared/layout-parts';
import { RequestAction, RequestActions } from './request-actions';
import { RequestDetailDialog } from './request-detail.dialog';

const MINE_COLUMNS = ['resource', 'level', 'status', 'submitted', 'decision', 'actions'];
const REVIEW_COLUMNS = ['requester', 'resource', 'level', 'justification', 'submitted', 'status', 'actions'];

/** "My requests" (scope MINE) and the approver review queue (scope REVIEW). */
@Component({
  selector: 'af-requests',
  imports: [
    ReactiveFormsModule,
    DatePipe,
    RouterLink,
    MatTableModule,
    MatSortModule,
    MatPaginatorModule,
    MatButtonModule,
    MatButtonToggleModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatIconModule,
    MatProgressBarModule,
    MatTooltipModule,
    PageHeader,
    EmptyState,
    StatusChip,
    LevelBadge,
    SensitivityBadge,
    Avatar,
    LabelPipe,
    DurationPipe,
    RelativeTimePipe,
  ],
  templateUrl: './requests.page.html',
  styles: `
    .level-cell {
      align-items: flex-start;
      gap: 2px;
    }
    .approve {
      color: var(--af-success);
    }
    .reject {
      color: var(--af-danger);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RequestsPage implements OnInit {
  private readonly api = inject(AccessRequestsApi);
  private readonly actions = inject(RequestActions);
  private readonly dialog = inject(MatDialog);
  private readonly notifier = inject(Notifier);
  private readonly destroyRef = inject(DestroyRef);

  /** Bound from route data. */
  readonly scope = input<'MINE' | 'REVIEW'>('MINE');

  protected readonly statuses = REQUEST_STATUSES;
  protected readonly review = computed(() => this.scope() === 'REVIEW');
  protected readonly columns = computed(() => {
    if (!this.review()) {
      return MINE_COLUMNS;
    }
    // Every row in the pending queue has the same status, so the column adds nothing there.
    return this.status() === 'PENDING' ? REVIEW_COLUMNS.filter((c) => c !== 'status') : REVIEW_COLUMNS;
  });

  protected readonly search = new FormControl('', { nonNullable: true });
  protected readonly status = signal<RequestStatus | null>(null);
  protected readonly sort = signal<string>('createdAt,desc');
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(25);

  protected readonly rows = signal<AccessRequest[]>([]);
  protected readonly total = signal(0);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    if (this.review()) {
      // Reviewers start on the queue, oldest first so nothing waits forever.
      this.status.set('PENDING');
      this.sort.set('createdAt,asc');
    }
    this.search.valueChanges
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.reload());
    this.load();
  }

  private filters(): RequestFilters {
    return { scope: this.scope(), status: this.status(), search: this.search.value.trim() };
  }

  protected reload(): void {
    this.pageIndex.set(0);
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api
      .search(this.filters(), { page: this.pageIndex(), size: this.pageSize(), sort: this.sort() })
      .subscribe({
        next: (page) => {
          this.rows.set(page.content);
          this.total.set(page.totalElements);
          this.loading.set(false);
        },
        error: (err: unknown) => {
          this.error.set(errorMessage(err, 'Requests could not be loaded.'));
          this.loading.set(false);
        },
      });
  }

  protected setStatus(value: RequestStatus | null): void {
    this.status.set(value);
    this.reload();
  }

  protected sortChange(event: Sort): void {
    this.sort.set(event.direction ? `${event.active},${event.direction}` : 'createdAt,desc');
    this.load();
  }

  protected page(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  protected open(request: AccessRequest): void {
    this.dialog
      .open<RequestDetailDialog, AccessRequest, RequestAction>(RequestDetailDialog, { data: request, width: '620px' })
      .afterClosed()
      .subscribe((action) => action && this.act(action, request));
  }

  protected act(action: RequestAction, request: AccessRequest, event?: Event): void {
    event?.stopPropagation();
    // Reload on success and on failure (e.g. someone else decided first), but not on dismiss.
    this.actions.perform(action, request).subscribe(() => this.load());
  }

  protected exportCsv(): void {
    this.api.export(this.filters()).subscribe({
      next: (response) => saveDownload(response, 'access-requests.csv'),
      error: (err: unknown) => this.notifier.error(err),
    });
  }

  protected waitingTooLong(request: AccessRequest): boolean {
    return request.status === 'PENDING' && Date.now() - new Date(request.createdAt).getTime() > 3 * 86_400_000;
  }
}
