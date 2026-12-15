import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { UsersApi } from '../../core/api/admin.api';
import { errorMessage } from '../../core/http/problem';
import { ROLES, Role, User } from '../../core/models';
import { LabelPipe } from '../../shared/format';

/** Mirrors the server-side password policy so people see problems before submitting. */
export const PASSWORD_PATTERN = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{12,128}$/;

@Component({
  selector: 'af-user-form',
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatIconModule,
    LabelPipe,
  ],
  template: `
    <h2 mat-dialog-title>Add user</h2>
    <form [formGroup]="form" (ngSubmit)="save()" novalidate>
      <mat-dialog-content class="dialog-form">
        <div class="field-row">
          <mat-form-field>
            <mat-label>Full name</mat-label>
            <input matInput formControlName="fullName" autocomplete="off" />
          </mat-form-field>
          <mat-form-field>
            <mat-label>Work email</mat-label>
            <input matInput type="email" formControlName="email" autocomplete="off" />
            @if (form.controls.email.hasError('email')) {
              <mat-error>Enter a valid email address.</mat-error>
            }
          </mat-form-field>
        </div>
        <div class="field-row">
          <mat-form-field>
            <mat-label>Department</mat-label>
            <input matInput formControlName="department" />
          </mat-form-field>
          <mat-form-field>
            <mat-label>Job title</mat-label>
            <input matInput formControlName="jobTitle" />
          </mat-form-field>
        </div>
        <mat-form-field>
          <mat-label>Role</mat-label>
          <mat-select formControlName="role">
            @for (r of roles; track r) {
              <mat-option [value]="r">{{ r | label }}</mat-option>
            }
          </mat-select>
        </mat-form-field>
        <mat-form-field>
          <mat-label>Temporary password</mat-label>
          <input matInput type="password" formControlName="password" autocomplete="new-password" />
          <mat-hint>At least 12 characters with upper- and lower-case letters and a digit.</mat-hint>
          @if (form.controls.password.hasError('pattern')) {
            <mat-error>At least 12 characters with upper- and lower-case letters and a digit.</mat-error>
          }
        </mat-form-field>
        @if (error(); as message) {
          <div class="callout danger" role="alert"><mat-icon svgIcon="error" />{{ message }}</div>
        }
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" mat-dialog-close>Cancel</button>
        <button mat-flat-button type="submit" [disabled]="saving()">Add user</button>
      </mat-dialog-actions>
    </form>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UserFormDialog {
  private readonly ref = inject<MatDialogRef<UserFormDialog, User>>(MatDialogRef);
  private readonly api = inject(UsersApi);

  protected readonly roles = ROLES;
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    fullName: ['', [Validators.required, Validators.minLength(2)]],
    email: ['', [Validators.required, Validators.email]],
    department: ['', Validators.required],
    jobTitle: [''],
    role: ['EMPLOYEE' as Role, Validators.required],
    password: ['', [Validators.required, Validators.pattern(PASSWORD_PATTERN)]],
  });

  protected save(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    this.saving.set(true);
    this.error.set(null);
    this.api
      .create({ ...value, email: value.email.trim(), fullName: value.fullName.trim(), jobTitle: value.jobTitle || null })
      .subscribe({
        next: (user) => this.ref.close(user),
        error: (err: unknown) => {
          this.saving.set(false);
          this.error.set(errorMessage(err));
        },
      });
  }
}
