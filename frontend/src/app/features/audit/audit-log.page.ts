import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { debounceTime, distinctUntilChanged } from 'rxjs';
import { AuditApi, AuditFilters } from '../../core/api/admin.api';
import { saveDownload } from '../../core/api/http-utils';
import { errorMessage } from '../../core/http/problem';
import { AUDIT_CATEGORIES, AuditCategory, AuditEvent, AuditOutcome } from '../../core/models';
import { Notifier } from '../../core/notifier.service';
import { StatusChip } from '../../shared/badges';
import { LabelPipe } from '../../shared/format';
import { EmptyState, PageHeader } from '../../shared/layout-parts';
import { DiffRow, diffStates } from './state-diff';

@Component({
  selector: 'af-audit-log',
  imports: [
    ReactiveFormsModule,
    DatePipe,
    MatTableModule,
    MatPaginatorModule,
    MatButtonModule,
    MatButtonToggleModule,
    MatDatepickerModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatIconModule,
    MatProgressBarModule,
    PageHeader,
    EmptyState,
    StatusChip,
    LabelPipe,
  ],
  templateUrl: './audit-log.page.html',
  styleUrl: './audit-log.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditLogPage implements OnInit {
  private readonly api = inject(AuditApi);
  private readonly notifier = inject(Notifier);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly categories = AUDIT_CATEGORIES;
  protected readonly columns = ['expand', 'time', 'actor', 'action', 'summary', 'outcome'];

  protected readonly search = new FormControl('', { nonNullable: true });
  protected readonly range = new FormGroup({
    start: new FormControl<Date | null>(null),
    end: new FormControl<Date | null>(null),
  });
  protected readonly category = signal<AuditCategory | null>(null);
  protected readonly outcome = signal<AuditOutcome | null>(null);
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(25);

  protected readonly rows = signal<AuditEvent[]>([]);
  protected readonly total = signal(0);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly expanded = signal<number | null>(null);

  ngOnInit(): void {
    this.search.valueChanges
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.reload());
    this.range.valueChanges.pipe(debounceTime(50), takeUntilDestroyed(this.destroyRef)).subscribe(({ start, end }) => {
      if ((start && end) || (!start && !end)) {
        this.reload();
      }
    });
    this.load();
  }

  private filters(): AuditFilters {
    const { start, end } = this.range.getRawValue();
    const endOfDay = end ? new Date(end.getFullYear(), end.getMonth(), end.getDate() + 1) : null;
    return {
      search: this.search.value.trim(),
      category: this.category(),
      outcome: this.outcome(),
      from: start?.toISOString() ?? null,
      to: endOfDay?.toISOString() ?? null,
    };
  }

  protected reload(): void {
    this.pageIndex.set(0);
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.search(this.filters(), { page: this.pageIndex(), size: this.pageSize() }).subscribe({
      next: (page) => {
        this.rows.set(page.content);
        this.total.set(page.totalElements);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.error.set(errorMessage(err, 'The audit log could not be loaded.'));
        this.loading.set(false);
      },
    });
  }

  protected setCategory(value: AuditCategory | null): void {
    this.category.set(value);
    this.reload();
  }

  protected setOutcome(value: AuditOutcome | null): void {
    this.outcome.set(value);
    this.reload();
  }

  protected page(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  protected toggle(event: AuditEvent): void {
    this.expanded.set(this.expanded() === event.id ? null : event.id);
  }

  protected diff(event: AuditEvent): DiffRow[] {
    return diffStates(event.beforeState, event.afterState);
  }

  protected exportCsv(): void {
    this.api.export(this.filters()).subscribe({
      next: (response) => {
        saveDownload(response, 'audit-log.csv');
        this.notifier.success('Export started. The export itself is recorded in the audit log.');
      },
      error: (err: unknown) => this.notifier.error(err),
    });
  }
}
