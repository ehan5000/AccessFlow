import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule } from '@angular/material/menu';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatSortModule, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { debounceTime, distinctUntilChanged, filter, switchMap } from 'rxjs';
import { ResourcesApi } from '../../core/api/admin.api';
import { errorMessage } from '../../core/http/problem';
import { RESOURCE_TYPES, Resource, ResourceType } from '../../core/models';
import { Notifier } from '../../core/notifier.service';
import { ActionDialog, ActionDialogData, ActionDialogResult } from '../../shared/action-dialog';
import { SensitivityBadge, StatusChip } from '../../shared/badges';
import { LabelPipe, RESOURCE_TYPE_ICONS } from '../../shared/format';
import { EmptyState, PageHeader } from '../../shared/layout-parts';
import { ResourceFormDialog } from './resource-form.dialog';

@Component({
  selector: 'af-resources',
  imports: [
    ReactiveFormsModule,
    DatePipe,
    MatTableModule,
    MatSortModule,
    MatPaginatorModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatSlideToggleModule,
    MatMenuModule,
    MatIconModule,
    MatProgressBarModule,
    PageHeader,
    EmptyState,
    SensitivityBadge,
    StatusChip,
    LabelPipe,
  ],
  template: `
    <div class="page">
      <af-page-header heading="Resources" subheading="Systems that access can be requested for, and who approves it.">
        <button mat-flat-button (click)="edit(null)"><mat-icon svgIcon="add" /> New resource</button>
      </af-page-header>

      <div class="card">
        <div class="toolbar">
          <mat-form-field class="search-field">
            <mat-icon matPrefix svgIcon="search" />
            <mat-label>Search resources</mat-label>
            <input matInput [formControl]="search" />
          </mat-form-field>
          <mat-form-field>
            <mat-label>Type</mat-label>
            <mat-select [value]="type()" (selectionChange)="type.set($event.value); reload()">
              <mat-option [value]="null">All types</mat-option>
              @for (t of types; track t) {
                <mat-option [value]="t">{{ t | label }}</mat-option>
              }
            </mat-select>
          </mat-form-field>
          <mat-slide-toggle [checked]="includeArchived()" (change)="includeArchived.set($event.checked); reload()">
            Show archived
          </mat-slide-toggle>
        </div>
        <div class="loading-bar">
          @if (loading()) {
            <mat-progress-bar mode="indeterminate" aria-label="Loading resources" />
          }
        </div>
        @if (error(); as message) {
          <div class="card-body"><div class="callout danger" role="alert"><mat-icon svgIcon="error" />{{ message }}</div></div>
        }
        <div class="table-scroll">
          <table mat-table [dataSource]="rows()" matSort (matSortChange)="sortChange($event)">
            <caption class="sr-only">Protected resources</caption>
            <ng-container matColumnDef="name">
              <th mat-header-cell *matHeaderCellDef mat-sort-header="name">Resource</th>
              <td mat-cell *matCellDef="let r">
                <div class="row">
                  <mat-icon class="type-icon" [svgIcon]="typeIcons[r.type]" />
                  <div class="stack">
                    <span class="primary-text truncate">{{ r.name }}</span>
                    <span class="subtle">{{ r.type | label }}</span>
                  </div>
                </div>
              </td>
            </ng-container>
            <ng-container matColumnDef="sensitivity">
              <th mat-header-cell *matHeaderCellDef mat-sort-header="sensitivity">Sensitivity</th>
              <td mat-cell *matCellDef="let r"><af-sensitivity [value]="r.sensitivity" /></td>
            </ng-container>
            <ng-container matColumnDef="owner">
              <th mat-header-cell *matHeaderCellDef>Owner</th>
              <td mat-cell *matCellDef="let r">
                <div class="stack">
                  <span>{{ r.owner.fullName }}</span>
                  <span class="subtle">{{ r.owner.email }}</span>
                </div>
              </td>
            </ng-container>
            <ng-container matColumnDef="maxDays">
              <th mat-header-cell *matHeaderCellDef>Max grant</th>
              <td mat-cell *matCellDef="let r">{{ r.maxGrantDays ? r.maxGrantDays + ' days' : 'No limit' }}</td>
            </ng-container>
            <ng-container matColumnDef="status">
              <th mat-header-cell *matHeaderCellDef>Status</th>
              <td mat-cell *matCellDef="let r"><af-status [status]="r.archived ? 'ARCHIVED' : 'ACTIVE'" /></td>
            </ng-container>
            <ng-container matColumnDef="updated">
              <th mat-header-cell *matHeaderCellDef mat-sort-header="updatedAt">Updated</th>
              <td mat-cell *matCellDef="let r">{{ r.updatedAt | date: 'mediumDate' }}</td>
            </ng-container>
            <ng-container matColumnDef="actions">
              <th mat-header-cell *matHeaderCellDef><span class="sr-only">Actions</span></th>
              <td mat-cell *matCellDef="let r" class="actions-cell">
                @if (!r.archived) {
                  <button mat-icon-button [matMenuTriggerFor]="menu" [attr.aria-label]="'Actions for ' + r.name">
                    <mat-icon svgIcon="more_vert" />
                  </button>
                  <mat-menu #menu="matMenu" xPosition="before">
                    <button mat-menu-item (click)="edit(r)"><mat-icon svgIcon="edit" /> Edit</button>
                    <button mat-menu-item (click)="archive(r)"><mat-icon svgIcon="archive" /> Archive</button>
                  </mat-menu>
                }
              </td>
            </ng-container>
            <tr mat-header-row *matHeaderRowDef="columns"></tr>
            <tr mat-row *matRowDef="let r; columns: columns"></tr>
          </table>
        </div>
        @if (!loading() && rows().length === 0 && !error()) {
          <af-empty-state icon="inventory_2" heading="No resources found" />
        }
        <mat-paginator
          [length]="total()"
          [pageIndex]="pageIndex()"
          [pageSize]="pageSize()"
          [pageSizeOptions]="[10, 25, 50]"
          (page)="page($event)"
          aria-label="Resource pages"
        />
      </div>
    </div>
  `,
  styles: `
    .type-icon {
      color: var(--af-primary);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResourcesPage implements OnInit {
  private readonly api = inject(ResourcesApi);
  private readonly dialog = inject(MatDialog);
  private readonly notifier = inject(Notifier);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly types = RESOURCE_TYPES;
  protected readonly typeIcons: Record<string, string> = RESOURCE_TYPE_ICONS;
  protected readonly columns = ['name', 'sensitivity', 'owner', 'maxDays', 'status', 'updated', 'actions'];

  protected readonly search = new FormControl('', { nonNullable: true });
  protected readonly type = signal<ResourceType | null>(null);
  protected readonly includeArchived = signal(false);
  protected readonly sort = signal('name,asc');
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(25);
  protected readonly rows = signal<Resource[]>([]);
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
      .search(
        { search: this.search.value.trim(), type: this.type(), includeArchived: this.includeArchived() },
        { page: this.pageIndex(), size: this.pageSize(), sort: this.sort() },
      )
      .subscribe({
        next: (page) => {
          this.rows.set(page.content);
          this.total.set(page.totalElements);
          this.loading.set(false);
        },
        error: (err: unknown) => {
          this.error.set(errorMessage(err, 'Resources could not be loaded.'));
          this.loading.set(false);
        },
      });
  }

  protected sortChange(event: Sort): void {
    this.sort.set(event.direction ? `${event.active},${event.direction}` : 'name,asc');
    this.load();
  }

  protected page(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  protected edit(resource: Resource | null): void {
    this.dialog
      .open<ResourceFormDialog, Resource | null, Resource>(ResourceFormDialog, { data: resource, width: '620px' })
      .afterClosed()
      .subscribe((saved) => {
        if (saved) {
          this.notifier.success(resource ? `${saved.name} updated.` : `${saved.name} created.`);
          this.load();
        }
      });
  }

  protected archive(resource: Resource): void {
    this.dialog
      .open<ActionDialog, ActionDialogData, ActionDialogResult>(ActionDialog, {
        width: '480px',
        data: {
          title: `Archive ${resource.name}?`,
          message:
            'Every active grant on this resource is revoked and pending requests are cancelled. This cannot be undone.',
          confirmText: 'Archive resource',
          tone: 'danger',
          icon: 'archive',
        },
      })
      .afterClosed()
      .pipe(
        filter((result) => result !== undefined),
        switchMap(() => this.api.archive(resource)),
      )
      .subscribe({
        next: () => {
          this.notifier.success(`${resource.name} archived.`);
          this.load();
        },
        error: (err: unknown) => this.notifier.error(err),
      });
  }
}
