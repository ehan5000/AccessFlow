import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { debounceTime, distinctUntilChanged } from 'rxjs';
import { CatalogApi } from '../../core/api/access.api';
import { errorMessage } from '../../core/http/problem';
import {
  AccessRequest,
  CatalogItem,
  RESOURCE_TYPES,
  ResourceType,
  SENSITIVITIES,
  Sensitivity,
} from '../../core/models';
import { Notifier } from '../../core/notifier.service';
import { LevelBadge, SensitivityBadge } from '../../shared/badges';
import { LabelPipe, RESOURCE_TYPE_ICONS, RelativeTimePipe } from '../../shared/format';
import { EmptyState, PageHeader } from '../../shared/layout-parts';
import { RequestAccessDialog } from './request-access.dialog';

@Component({
  selector: 'af-catalog',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatIconModule,
    MatPaginatorModule,
    MatProgressBarModule,
    RouterLink,
    PageHeader,
    EmptyState,
    SensitivityBadge,
    LevelBadge,
    LabelPipe,
    RelativeTimePipe,
  ],
  templateUrl: './catalog.page.html',
  styleUrl: './catalog.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CatalogPage implements OnInit {
  private readonly api = inject(CatalogApi);
  private readonly dialog = inject(MatDialog);
  private readonly notifier = inject(Notifier);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly types = RESOURCE_TYPES;
  protected readonly sensitivities = SENSITIVITIES;
  protected readonly typeIcons = RESOURCE_TYPE_ICONS;

  protected readonly search = new FormControl('', { nonNullable: true });
  protected readonly type = signal<ResourceType | null>(null);
  protected readonly sensitivity = signal<Sensitivity | null>(null);
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(12);

  protected readonly items = signal<CatalogItem[]>([]);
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
      .browse(
        { search: this.search.value.trim(), type: this.type(), sensitivity: this.sensitivity() },
        { page: this.pageIndex(), size: this.pageSize(), sort: 'name,asc' },
      )
      .subscribe({
        next: (page) => {
          this.items.set(page.content);
          this.total.set(page.totalElements);
          this.loading.set(false);
        },
        error: (err: unknown) => {
          this.error.set(errorMessage(err, 'The catalog could not be loaded.'));
          this.loading.set(false);
        },
      });
  }

  protected setType(value: ResourceType | null): void {
    this.type.set(value);
    this.reload();
  }

  protected setSensitivity(value: Sensitivity | null): void {
    this.sensitivity.set(value);
    this.reload();
  }

  protected page(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  protected requestAccess(item: CatalogItem): void {
    this.dialog
      .open<RequestAccessDialog, CatalogItem, AccessRequest>(RequestAccessDialog, { data: item, width: '560px' })
      .afterClosed()
      .subscribe((request) => {
        if (request) {
          this.notifier.success(`Request sent to ${request.resource.owner.fullName} for review.`);
          this.load();
        }
      });
  }

  protected canRequestMore(item: CatalogItem): boolean {
    return item.myPendingRequest === null && item.myGrant?.permissionLevel !== 'ADMIN';
  }
}
