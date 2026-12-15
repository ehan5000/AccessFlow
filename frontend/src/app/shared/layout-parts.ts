import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';

@Component({
  selector: 'af-page-header',
  imports: [MatIconModule],
  template: `
    <header class="page-header">
      <div class="titles">
        <h1>{{ heading() }}</h1>
        @if (subheading()) {
          <p>{{ subheading() }}</p>
        }
      </div>
      <div class="actions"><ng-content /></div>
    </header>
  `,
  styles: `
    .page-header {
      display: flex;
      align-items: flex-end;
      justify-content: space-between;
      gap: 16px;
      flex-wrap: wrap;
    }
    h1 {
      font-size: 24px;
      font-weight: 700;
    }
    p {
      margin: 4px 0 0;
      color: var(--af-text-muted);
    }
    .actions {
      display: flex;
      gap: 8px;
      flex-wrap: wrap;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PageHeader {
  readonly heading = input.required<string>();
  readonly subheading = input<string>('');
}

@Component({
  selector: 'af-empty-state',
  imports: [MatIconModule],
  template: `
    <div class="empty" role="status">
      <span class="icon"><mat-icon [svgIcon]="icon()" /></span>
      <h3>{{ heading() }}</h3>
      @if (message()) {
        <p>{{ message() }}</p>
      }
      <ng-content />
    </div>
  `,
  styles: `
    .empty {
      display: flex;
      flex-direction: column;
      align-items: center;
      text-align: center;
      gap: 6px;
      padding: 48px 24px;
    }
    .icon {
      display: grid;
      place-items: center;
      width: 48px;
      height: 48px;
      border-radius: 12px;
      background: var(--af-primary-soft);
      color: var(--af-primary);
      margin-bottom: 8px;
    }
    h3 {
      font-size: 15px;
      font-weight: 600;
    }
    p {
      margin: 0;
      max-width: 420px;
      color: var(--af-text-muted);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EmptyState {
  readonly icon = input('search');
  readonly heading = input.required<string>();
  readonly message = input('');
}

@Component({
  selector: 'af-kpi',
  imports: [MatIconModule],
  template: `
    <div class="kpi card">
      <div class="top">
        <span class="label">{{ label() }}</span>
        <span class="icon" [class]="tone()"><mat-icon [svgIcon]="icon()" /></span>
      </div>
      <div class="value" data-testid="kpi-value">{{ value() ?? "—" }}</div>
      <div class="hint">{{ hint() }}</div>
    </div>
  `,
  styles: `
    .kpi {
      padding: 18px 20px;
      display: flex;
      flex-direction: column;
      gap: 4px;
      min-width: 0;
    }
    .top {
      display: flex;
      justify-content: space-between;
      align-items: center;
    }
    .label {
      color: var(--af-text-muted);
      font-weight: 500;
    }
    .icon {
      display: grid;
      place-items: center;
      width: 34px;
      height: 34px;
      border-radius: 9px;
      mat-icon {
        width: 20px;
        height: 20px;
      }
      &.primary { background: var(--af-primary-soft); color: var(--af-primary); }
      &.warning { background: var(--af-warning-soft); color: var(--af-warning); }
      &.success { background: var(--af-success-soft); color: var(--af-success); }
      &.danger { background: var(--af-danger-soft); color: var(--af-danger); }
    }
    .value {
      font-size: 30px;
      font-weight: 700;
      letter-spacing: -0.02em;
      line-height: 1.2;
      font-variant-numeric: tabular-nums;
    }
    .hint {
      color: var(--af-text-muted);
      font-size: 13px;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class KpiCard {
  readonly label = input.required<string>();
  readonly value = input.required<string | number | null>();
  readonly hint = input('');
  readonly icon = input('bolt');
  readonly tone = input<'primary' | 'warning' | 'success' | 'danger'>('primary');
}
