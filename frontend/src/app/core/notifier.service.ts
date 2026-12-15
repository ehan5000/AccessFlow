import { Injectable, inject } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';
import { errorMessage } from './http/problem';

@Injectable({ providedIn: 'root' })
export class Notifier {
  private readonly snackBar = inject(MatSnackBar);

  success(message: string): void {
    this.snackBar.open(message, 'Dismiss', { panelClass: 'af-snack-success' });
  }

  error(errorOrMessage: unknown): void {
    const message =
      typeof errorOrMessage === 'string' ? errorOrMessage : errorMessage(errorOrMessage);
    this.snackBar.open(message, 'Dismiss', { panelClass: 'af-snack-error', duration: 7000 });
  }
}
