import { LowerCasePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatRadioModule } from '@angular/material/radio';
import { MatSelectModule } from '@angular/material/select';
import { AccessRequestsApi } from '../../core/api/access.api';
import { errorMessage } from '../../core/http/problem';
import { AccessRequest, CatalogItem, PERMISSION_LEVELS, PermissionLevel } from '../../core/models';
import { SensitivityBadge } from '../../shared/badges';
import { LabelPipe, PERMISSION_DESCRIPTIONS, RESOURCE_TYPE_ICONS } from '../../shared/format';

const LEVEL_RANK: Record<PermissionLevel, number> = { READ: 0, WRITE: 1, ADMIN: 2 };
const DURATION_CHOICES = [1, 3, 7, 14, 30, 60, 90, 180, 365];

/** Durations a requester may pick: never above the resource's maximum. */
export function durationOptions(maxGrantDays: number | null): number[] {
  if (maxGrantDays === null) {
    return DURATION_CHOICES;
  }
  const options = DURATION_CHOICES.filter((d) => d <= maxGrantDays);
  return options.includes(maxGrantDays) ? options : [...options, maxGrantDays];
}

@Component({
  selector: 'af-request-access-dialog',
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatRadioModule,
    MatIconModule,
    MatProgressSpinnerModule,
    SensitivityBadge,
    LabelPipe,
    LowerCasePipe,
  ],
  templateUrl: './request-access.dialog.html',
  styleUrl: './request-access.dialog.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RequestAccessDialog {
  protected readonly item = inject<CatalogItem>(MAT_DIALOG_DATA);
  private readonly ref = inject<MatDialogRef<RequestAccessDialog, AccessRequest>>(MatDialogRef);
  private readonly api = inject(AccessRequestsApi);

  protected readonly resource = this.item.resource;
  protected readonly typeIcon = RESOURCE_TYPE_ICONS[this.resource.type];
  protected readonly descriptions = PERMISSION_DESCRIPTIONS;
  protected readonly timeBound = this.resource.maxGrantDays !== null;
  protected readonly durations = durationOptions(this.resource.maxGrantDays);
  protected readonly sensitive = this.resource.sensitivity === 'HIGH' || this.resource.sensitivity === 'CRITICAL';

  protected readonly submitting = signal(false);
  protected readonly error = signal<string | null>(null);

  /** Levels the person already holds (or exceeds) cannot be requested again. */
  protected readonly levels = PERMISSION_LEVELS.map((level) => ({
    level,
    covered: this.item.myGrant !== null && LEVEL_RANK[this.item.myGrant.permissionLevel] >= LEVEL_RANK[level],
  }));

  protected readonly form = inject(FormBuilder).group({
    permissionLevel: [this.levels.find((l) => !l.covered)?.level ?? null, Validators.required],
    durationDays: [
      this.timeBound ? Math.min(7, this.resource.maxGrantDays!) : (null as number | null),
      this.timeBound ? Validators.required : [],
    ],
    justification: ['', [Validators.required, Validators.minLength(20), Validators.maxLength(1000)]],
  });

  protected readonly justificationLength = signal(0);
  protected readonly isUpgrade = computed(() => this.item.myGrant !== null);

  constructor() {
    this.form.controls.justification.valueChanges.subscribe((value) =>
      this.justificationLength.set(value?.trim().length ?? 0),
    );
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    this.submitting.set(true);
    this.error.set(null);
    this.api
      .submit({
        resourceId: this.resource.id,
        permissionLevel: value.permissionLevel!,
        justification: value.justification!.trim(),
        durationDays: value.durationDays ?? null,
      })
      .subscribe({
        next: (request) => this.ref.close(request),
        error: (err: unknown) => {
          this.submitting.set(false);
          this.error.set(errorMessage(err, 'The request could not be submitted.'));
        },
      });
  }
}
