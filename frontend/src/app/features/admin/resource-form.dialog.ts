import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSelectModule } from '@angular/material/select';
import { forkJoin } from 'rxjs';
import { ResourcesApi, UsersApi } from '../../core/api/admin.api';
import { errorMessage } from '../../core/http/problem';
import { RESOURCE_TYPES, Resource, ResourceType, SENSITIVITIES, Sensitivity, User } from '../../core/models';
import { LabelPipe } from '../../shared/format';

@Component({
  selector: 'af-resource-form',
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatIconModule,
    MatProgressSpinnerModule,
    LabelPipe,
  ],
  template: `
    <h2 mat-dialog-title>{{ existing ? 'Edit resource' : 'New resource' }}</h2>
    <form [formGroup]="form" (ngSubmit)="save()" novalidate>
      <mat-dialog-content class="dialog-form">
        <mat-form-field>
          <mat-label>Name</mat-label>
          <input matInput formControlName="name" maxlength="120" />
          @if (form.controls.name.invalid) {
            <mat-error>Name must be 3 to 120 characters.</mat-error>
          }
        </mat-form-field>
        <div class="field-row">
          <mat-form-field>
            <mat-label>Type</mat-label>
            <mat-select formControlName="type">
              @for (t of types; track t) {
                <mat-option [value]="t">{{ t | label }}</mat-option>
              }
            </mat-select>
          </mat-form-field>
          <mat-form-field>
            <mat-label>Sensitivity</mat-label>
            <mat-select formControlName="sensitivity">
              @for (s of sensitivities; track s) {
                <mat-option [value]="s">{{ s | label }}</mat-option>
              }
            </mat-select>
          </mat-form-field>
        </div>
        <mat-form-field>
          <mat-label>Description</mat-label>
          <textarea matInput rows="3" formControlName="description" maxlength="1000"></textarea>
          @if (form.controls.description.invalid) {
            <mat-error>Describe the resource in at least 10 characters.</mat-error>
          }
        </mat-form-field>
        <div class="field-row">
          <mat-form-field>
            <mat-label>Owner (approver)</mat-label>
            <mat-select formControlName="ownerId">
              @for (owner of owners(); track owner.id) {
                <mat-option [value]="owner.id">{{ owner.fullName }} · {{ owner.role | label }}</mat-option>
              }
            </mat-select>
          </mat-form-field>
          <mat-form-field>
            <mat-label>Maximum grant (days)</mat-label>
            <input matInput type="number" min="1" max="365" formControlName="maxGrantDays" />
            <mat-hint>Required for high and critical resources.</mat-hint>
            @if (form.controls.maxGrantDays.invalid) {
              <mat-error>Enter 1 to 365 days.</mat-error>
            }
          </mat-form-field>
        </div>
        @if (error(); as message) {
          <div class="callout danger" role="alert"><mat-icon svgIcon="error" />{{ message }}</div>
        }
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" mat-dialog-close>Cancel</button>
        <button mat-flat-button type="submit" [disabled]="saving()">
          {{ existing ? 'Save changes' : 'Create resource' }}
        </button>
      </mat-dialog-actions>
    </form>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResourceFormDialog implements OnInit {
  protected readonly existing = inject<Resource | null>(MAT_DIALOG_DATA);
  private readonly ref = inject<MatDialogRef<ResourceFormDialog, Resource>>(MatDialogRef);
  private readonly resourcesApi = inject(ResourcesApi);
  private readonly usersApi = inject(UsersApi);

  protected readonly types = RESOURCE_TYPES;
  protected readonly sensitivities = SENSITIVITIES;
  protected readonly owners = signal<User[]>([]);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).group({
    name: [this.existing?.name ?? '', [Validators.required, Validators.minLength(3), Validators.maxLength(120)]],
    type: [this.existing?.type ?? ('APPLICATION' as ResourceType), Validators.required],
    sensitivity: [this.existing?.sensitivity ?? ('MEDIUM' as Sensitivity), Validators.required],
    description: [this.existing?.description ?? '', [Validators.required, Validators.minLength(10)]],
    ownerId: [this.existing?.owner.id ?? '', Validators.required],
    maxGrantDays: [this.existing?.maxGrantDays ?? (null as number | null), [Validators.min(1), Validators.max(365)]],
  });

  ngOnInit(): void {
    const page = { page: 0, size: 100, sort: 'fullName,asc' };
    forkJoin([this.usersApi.search({ role: 'APPROVER' }, page), this.usersApi.search({ role: 'ADMIN' }, page)]).subscribe({
      next: ([approvers, admins]) =>
        this.owners.set([...approvers.content, ...admins.content].filter((u) => u.enabled)),
      error: (err: unknown) => this.error.set(errorMessage(err)),
    });
  }

  protected save(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    const payload = {
      name: value.name!.trim(),
      type: value.type!,
      sensitivity: value.sensitivity!,
      description: value.description!.trim(),
      ownerId: value.ownerId!,
      maxGrantDays: value.maxGrantDays || null,
      version: this.existing?.version ?? null,
    };
    this.saving.set(true);
    this.error.set(null);
    const call = this.existing
      ? this.resourcesApi.update(this.existing.id, payload)
      : this.resourcesApi.create(payload);
    call.subscribe({
      next: (resource) => this.ref.close(resource),
      error: (err: unknown) => {
        this.saving.set(false);
        this.error.set(errorMessage(err));
      },
    });
  }
}
