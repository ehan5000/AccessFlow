import { ChangeDetectionStrategy, Component, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { Router } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { errorMessage, problemCode } from '../../core/http/problem';

/** Synthetic accounts created by the demo data seeder. Not real people or credentials. */
export const DEMO_ACCOUNTS = [
  { role: 'Administrator', email: 'admin@accessflow.demo' },
  { role: 'Approver', email: 'approver@accessflow.demo' },
  { role: 'Employee', email: 'employee@accessflow.demo' },
] as const;
const DEMO_PASSWORD = 'AccessFlow#2026';

@Component({
  selector: 'af-login',
  imports: [
    ReactiveFormsModule,
    MatFormFieldModule,
    MatInputModule,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './login.page.html',
  styleUrl: './login.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LoginPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  readonly returnUrl = input<string>();
  readonly reason = input<string>();

  protected readonly demoAccounts = DEMO_ACCOUNTS;
  protected readonly submitting = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly locked = signal(false);
  protected readonly showPassword = signal(false);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required],
  });

  protected useDemo(email: string): void {
    this.form.setValue({ email, password: DEMO_PASSWORD });
    this.error.set(null);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    this.error.set(null);
    const { email, password } = this.form.getRawValue();
    this.auth.login(email, password).subscribe({
      next: () => {
        const target = this.returnUrl();
        // Only follow same-app paths, never an absolute URL from the query string.
        const safe = target && target.startsWith('/') && !target.startsWith('//') ? target : '/dashboard';
        void this.router.navigateByUrl(safe);
      },
      error: (err: unknown) => {
        this.submitting.set(false);
        this.locked.set(problemCode(err) === 'ACCOUNT_LOCKED');
        this.error.set(errorMessage(err, 'Sign-in failed. Please try again.'));
        this.form.controls.password.reset();
      },
    });
  }
}
