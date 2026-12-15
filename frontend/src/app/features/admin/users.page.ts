import { LowerCasePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule } from '@angular/material/menu';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSortModule, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { Observable, debounceTime, distinctUntilChanged, filter, switchMap } from 'rxjs';
import { UsersApi } from '../../core/api/admin.api';
import { AuthService } from '../../core/auth/auth.service';
import { errorMessage } from '../../core/http/problem';
import { ROLES, Role, User } from '../../core/models';
import { Notifier } from '../../core/notifier.service';
import { ActionDialog, ActionDialogData, ActionDialogResult } from '../../shared/action-dialog';
import { Avatar, StatusChip } from '../../shared/badges';
import { LabelPipe, RelativeTimePipe } from '../../shared/format';
import { EmptyState, PageHeader } from '../../shared/layout-parts';
import { UserFormDialog } from './user-form.dialog';

@Component({
  selector: 'af-users',
  imports: [
    ReactiveFormsModule,
    MatTableModule,
    MatSortModule,
    MatPaginatorModule,
    MatButtonModule,
    MatButtonToggleModule,
    MatFormFieldModule,
    MatInputModule,
    MatMenuModule,
    MatIconModule,
    MatProgressBarModule,
    PageHeader,
    EmptyState,
    StatusChip,
    Avatar,
    LabelPipe,
    LowerCasePipe,
    RelativeTimePipe,
  ],
  template: `
    <div class="page">
      <af-page-header heading="Users" subheading="People, their roles and account status.">
        <button mat-flat-button (click)="add()"><mat-icon svgIcon="add" /> Add user</button>
      </af-page-header>
      <div class="card">
        <div class="toolbar">
          <mat-form-field class="search-field">
            <mat-icon matPrefix svgIcon="search" />
            <mat-label>Search name, email or department</mat-label>
            <input matInput [formControl]="search" />
          </mat-form-field>
          <mat-button-toggle-group hideSingleSelectionIndicator [value]="role()" (change)="role.set($event.value); reload()" aria-label="Filter by role">
            <mat-button-toggle [value]="null">All roles</mat-button-toggle>
            @for (r of roles; track r) {
              <mat-button-toggle [value]="r">{{ r | label }}</mat-button-toggle>
            }
          </mat-button-toggle-group>
        </div>
        <div class="loading-bar">
          @if (loading()) {
            <mat-progress-bar mode="indeterminate" aria-label="Loading users" />
          }
        </div>
        @if (error(); as message) {
          <div class="card-body"><div class="callout danger" role="alert"><mat-icon svgIcon="error" />{{ message }}</div></div>
        }
        <div class="table-scroll">
          <table mat-table [dataSource]="rows()" matSort (matSortChange)="sortChange($event)">
            <caption class="sr-only">Users</caption>
            <ng-container matColumnDef="name">
              <th mat-header-cell *matHeaderCellDef mat-sort-header="fullName">Name</th>
              <td mat-cell *matCellDef="let u">
                <div class="row">
                  <af-avatar [name]="u.fullName" />
                  <div class="stack">
                    <span class="primary-text truncate">{{ u.fullName }}</span>
                    <span class="subtle truncate">{{ u.email }}</span>
                  </div>
                </div>
              </td>
            </ng-container>
            <ng-container matColumnDef="role">
              <th mat-header-cell *matHeaderCellDef mat-sort-header="role">Role</th>
              <td mat-cell *matCellDef="let u">
                <span class="pill no-dot" [class.primary]="u.role === 'ADMIN'" [class.info]="u.role === 'APPROVER'" [class.neutral]="u.role === 'EMPLOYEE'">
                  {{ u.role | label }}
                </span>
              </td>
            </ng-container>
            <ng-container matColumnDef="department">
              <th mat-header-cell *matHeaderCellDef mat-sort-header="department">Department</th>
              <td mat-cell *matCellDef="let u">
                <div class="stack">
                  <span>{{ u.department }}</span>
                  <span class="subtle">{{ u.jobTitle }}</span>
                </div>
              </td>
            </ng-container>
            <ng-container matColumnDef="status">
              <th mat-header-cell *matHeaderCellDef>Status</th>
              <td mat-cell *matCellDef="let u">
                <af-status [status]="!u.enabled ? 'DISABLED' : u.locked ? 'LOCKED' : 'ACTIVE'" />
              </td>
            </ng-container>
            <ng-container matColumnDef="lastLogin">
              <th mat-header-cell *matHeaderCellDef mat-sort-header="lastLoginAt">Last sign-in</th>
              <td mat-cell *matCellDef="let u">{{ u.lastLoginAt ? (u.lastLoginAt | relativeTime) : 'Never' }}</td>
            </ng-container>
            <ng-container matColumnDef="actions">
              <th mat-header-cell *matHeaderCellDef><span class="sr-only">Actions</span></th>
              <td mat-cell *matCellDef="let u" class="actions-cell">
                @if (u.id !== auth.user()?.id) {
                  <button mat-icon-button [matMenuTriggerFor]="menu" [attr.aria-label]="'Actions for ' + u.fullName">
                    <mat-icon svgIcon="more_vert" />
                  </button>
                  <mat-menu #menu="matMenu" xPosition="before">
                    @for (r of roles; track r) {
                      @if (r !== u.role) {
                        <button mat-menu-item (click)="changeRole(u, r)">
                          <mat-icon svgIcon="manage_accounts" /> Make {{ r | label | lowercase }}
                        </button>
                      }
                    }
                    <button mat-menu-item (click)="toggleEnabled(u)">
                      <mat-icon [svgIcon]="u.enabled ? 'person_off' : 'how_to_reg'" />
                      {{ u.enabled ? 'Disable account' : 'Enable account' }}
                    </button>
                  </mat-menu>
                } @else {
                  <span class="subtle">You</span>
                }
              </td>
            </ng-container>
            <tr mat-header-row *matHeaderRowDef="columns"></tr>
            <tr mat-row *matRowDef="let u; columns: columns"></tr>
          </table>
        </div>
        @if (!loading() && rows().length === 0 && !error()) {
          <af-empty-state icon="group" heading="No users found" />
        }
        <mat-paginator
          [length]="total()"
          [pageIndex]="pageIndex()"
          [pageSize]="pageSize()"
          [pageSizeOptions]="[10, 25, 50]"
          (page)="page($event)"
          aria-label="User pages"
        />
      </div>
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UsersPage implements OnInit {
  private readonly api = inject(UsersApi);
  private readonly dialog = inject(MatDialog);
  private readonly notifier = inject(Notifier);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly auth = inject(AuthService);

  protected readonly roles = ROLES;
  protected readonly columns = ['name', 'role', 'department', 'status', 'lastLogin', 'actions'];
  protected readonly search = new FormControl('', { nonNullable: true });
  protected readonly role = signal<Role | null>(null);
  protected readonly sort = signal('fullName,asc');
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(25);
  protected readonly rows = signal<User[]>([]);
  protected readonly total = signal(0);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.search.valueChanges
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.reload());
    this.load();
  }

  protected reload(): void {
    this.pageIndex.set(0);
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api
      .search({ search: this.search.value.trim(), role: this.role() }, { page: this.pageIndex(), size: this.pageSize(), sort: this.sort() })
      .subscribe({
        next: (page) => {
          this.rows.set(page.content);
          this.total.set(page.totalElements);
          this.loading.set(false);
        },
        error: (err: unknown) => {
          this.error.set(errorMessage(err, 'Users could not be loaded.'));
          this.loading.set(false);
        },
      });
  }

  protected sortChange(event: Sort): void {
    this.sort.set(event.direction ? `${event.active},${event.direction}` : 'fullName,asc');
    this.load();
  }

  protected page(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  protected add(): void {
    this.dialog
      .open<UserFormDialog, void, User>(UserFormDialog, { width: '620px' })
      .afterClosed()
      .subscribe((user) => {
        if (user) {
          this.notifier.success(`${user.fullName} added.`);
          this.load();
        }
      });
  }

  protected changeRole(user: User, role: Role): void {
    this.confirmThen(
      {
        title: 'Change role',
        message: `${user.fullName} will become ${role.toLowerCase()}. Their current sessions end and they must sign in again.`,
        confirmText: 'Change role',
        icon: 'manage_accounts',
      },
      () => this.api.changeRole(user, role),
      `${user.fullName} is now ${role.toLowerCase()}.`,
    );
  }

  protected toggleEnabled(user: User): void {
    const enabling = !user.enabled;
    this.confirmThen(
      {
        title: enabling ? 'Enable account' : 'Disable account',
        message: enabling
          ? `${user.fullName} will be able to sign in again.`
          : `${user.fullName} is signed out everywhere and cannot sign in. Existing grants are kept for review.`,
        confirmText: enabling ? 'Enable' : 'Disable',
        tone: enabling ? 'primary' : 'danger',
        icon: enabling ? 'how_to_reg' : 'person_off',
      },
      () => this.api.changeStatus(user, enabling),
      `${user.fullName} ${enabling ? 'enabled' : 'disabled'}.`,
    );
  }

  private confirmThen(data: ActionDialogData, action: () => Observable<User>, success: string): void {
    this.dialog
      .open<ActionDialog, ActionDialogData, ActionDialogResult>(ActionDialog, { data, width: '480px' })
      .afterClosed()
      .pipe(
        filter((result) => result !== undefined),
        switchMap(action),
      )
      .subscribe({
        next: () => {
          this.notifier.success(success);
          this.load();
        },
        error: (err: unknown) => {
          this.notifier.error(err);
          this.load();
        },
      });
  }
}
