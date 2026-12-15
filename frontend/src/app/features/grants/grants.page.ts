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
import { debounceTime, distinctUntilChanged, filter, switchMap } from 'rxjs';
import { GrantFilters, GrantsApi } from '../../core/api/access.api';
import { saveDownload } from '../../core/api/http-utils';
import { errorMessage } from '../../core/http/problem';
import { GRANT_STATUSES, Grant, GrantStatus } from '../../core/models';
import { Notifier } from '../../core/notifier.service';
import { ActionDialog, ActionDialogData, ActionDialogResult } from '../../shared/action-dialog';
import { Avatar, LevelBadge, SensitivityBadge, StatusChip } from '../../shared/badges';
import { LabelPipe, RelativeTimePipe } from '../../shared/format';
import { EmptyState, PageHeader } from '../../shared/layout-parts';

const MINE_COLUMNS = ['resource', 'level', 'status', 'granted', 'expires', 'grantedBy'];
const MANAGED_COLUMNS = ['user', 'resource', 'level', 'status', 'granted', 'expires', 'actions'];

/** "My access" (mine = true) and the approver/admin view of grants they manage. */
@Component({
  selector: 'af-grants',
  imports: [
    ReactiveFormsModule,
    DatePipe,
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
    RelativeTimePipe,
  ],
  templateUrl: './grants.page.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GrantsPage implements OnInit {
  private readonly api = inject(GrantsApi);
  private readonly dialog = inject(MatDialog);
  private readonly notifier = inject(Notifier);
  private readonly destroyRef = inject(DestroyRef);

  /** Bound from route data. */
  readonly mine = input(true);

  protected readonly statuses = GRANT_STATUSES;
  protected readonly columns = computed(() => (this.mine() ? MINE_COLUMNS : MANAGED_COLUMNS));

  protected readonly search = new FormControl('', { nonNullable: true });
  protected readonly status = signal<GrantStatus | null>('ACTIVE');
  protected readonly expiringWithin = signal<number | null>(null);
  protected readonly sort = signal('grantedAt,desc');
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(25);

  protected readonly rows = signal<Grant[]>([]);
  protected readonly total = signal(0);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.search.valueChanges
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.reload());
    this.load();
  }

  private filters(): GrantFilters {
    return {
      mine: this.mine(),
      status: this.status(),
      expiringWithinDays: this.expiringWithin(),
      search: this.search.value.trim(),
    };
  }

  protected reload(): void {
    this.pageIndex.set(0);
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.search(this.filters(), { page: this.pageIndex(), size: this.pageSize(), sort: this.sort() }).subscribe({
      next: (page) => {
        this.rows.set(page.content);
        this.total.set(page.totalElements);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.error.set(errorMessage(err, 'Grants could not be loaded.'));
        this.loading.set(false);
      },
    });
  }

  protected setStatus(value: GrantStatus | null): void {
    this.status.set(value);
    if (value !== 'ACTIVE') {
      this.expiringWithin.set(null);
    }
    this.reload();
  }

  protected setExpiring(value: number | null): void {
    this.expiringWithin.set(value);
    if (value !== null) {
      this.status.set('ACTIVE');
    }
    this.reload();
  }

  protected sortChange(event: Sort): void {
    this.sort.set(event.direction ? `${event.active},${event.direction}` : 'grantedAt,desc');
    this.load();
  }

  protected page(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  protected revoke(grant: Grant): void {
    this.dialog
      .open<ActionDialog, ActionDialogData, ActionDialogResult>(ActionDialog, {
        width: '480px',
        data: {
          title: 'Revoke access',
          message: `${grant.user.fullName} will immediately lose ${grant.permissionLevel} access to ${grant.resource.name}.`,
          confirmText: 'Revoke access',
          tone: 'danger',
          icon: 'remove_moderator',
          field: { label: 'Reason', required: true, minLength: 5, maxLength: 500, hint: 'Recorded in the audit log.' },
        },
      })
      .afterClosed()
      .pipe(
        filter((reason): reason is string => reason !== undefined),
        switchMap((reason) => this.api.revoke(grant, reason)),
      )
      .subscribe({
        next: () => {
          this.notifier.success(`Access revoked for ${grant.user.fullName}.`);
          this.load();
        },
        error: (err: unknown) => {
          this.notifier.error(err);
          this.load();
        },
      });
  }

  protected exportCsv(): void {
    this.api.export(this.filters()).subscribe({
      next: (response) => saveDownload(response, 'access-grants.csv'),
      error: (err: unknown) => this.notifier.error(err),
    });
  }
}
