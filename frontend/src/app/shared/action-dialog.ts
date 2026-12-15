import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';

export interface ActionDialogData {
  title: string;
  message: string;
  confirmText: string;
  tone?: 'primary' | 'danger';
  icon?: string;
  /** Omit for a plain confirmation without a text field. */
  field?: {
    label: string;
    placeholder?: string;
    required?: boolean;
    minLength?: number;
    maxLength?: number;
    hint?: string;
  };
}

/** Result: undefined when dismissed, otherwise the entered text ('' when there is no field). */
export type ActionDialogResult = string | undefined;

@Component({
  selector: 'af-action-dialog',
  imports: [MatDialogModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatIconModule, ReactiveFormsModule],
  template: `
    <h2 mat-dialog-title class="dialog-title">
      @if (data.icon) {
        <mat-icon [svgIcon]="data.icon" [class.danger]="data.tone === 'danger'" />
      }
      {{ data.title }}
    </h2>
    <mat-dialog-content class="dialog-form">
      <p class="message">{{ data.message }}</p>
      @if (data.field; as field) {
        <mat-form-field>
          <mat-label>{{ field.label }}</mat-label>
          <textarea
            matInput
            rows="3"
            [formControl]="text"
            [placeholder]="field.placeholder ?? ''"
            [attr.maxlength]="field.maxLength ?? 1000"
          ></textarea>
          @if (field.hint) {
            <mat-hint>{{ field.hint }}</mat-hint>
          }
          @if (text.hasError('required')) {
            <mat-error>{{ field.label }} is required.</mat-error>
          } @else if (text.hasError('minlength')) {
            <mat-error>Please enter at least {{ field.minLength }} characters.</mat-error>
          }
        </mat-form-field>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close type="button">Cancel</button>
      <button
        mat-flat-button
        type="button"
        [class.danger-button]="data.tone === 'danger'"
        (click)="confirm()"
        data-testid="dialog-confirm"
      >
        {{ data.confirmText }}
      </button>
    </mat-dialog-actions>
  `,
  styles: `
    .message {
      margin: 0;
      color: var(--af-text-muted);
    }
    mat-icon.danger {
      color: var(--af-danger);
    }
    .danger-button {
      --mat-button-filled-container-color: var(--af-danger);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ActionDialog {
  protected readonly data = inject<ActionDialogData>(MAT_DIALOG_DATA);
  private readonly ref = inject<MatDialogRef<ActionDialog, ActionDialogResult>>(MatDialogRef);

  protected readonly text = new FormControl('', {
    nonNullable: true,
    validators: [
      ...(this.data.field?.required ? [Validators.required] : []),
      ...(this.data.field?.minLength ? [Validators.minLength(this.data.field.minLength)] : []),
    ],
  });

  protected confirm(): void {
    if (this.text.invalid) {
      this.text.markAsTouched();
      return;
    }
    this.ref.close(this.data.field ? this.text.value.trim() : '');
  }
}
