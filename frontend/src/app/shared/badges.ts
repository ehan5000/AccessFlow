import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { enumLabel } from './format';

export type Tone = 'success' | 'warning' | 'danger' | 'info' | 'neutral' | 'primary';

const STATUS_TONES: Record<string, Tone> = {
  ACTIVE: 'success',
  APPROVED: 'success',
  SUCCESS: 'success',
  ENABLED: 'success',
  PENDING: 'warning',
  LOCKED: 'warning',
  REJECTED: 'danger',
  REVOKED: 'danger',
  FAILURE: 'danger',
  DISABLED: 'danger',
  EXPIRED: 'neutral',
  CANCELLED: 'neutral',
  SUPERSEDED: 'neutral',
  ARCHIVED: 'neutral',
};

/** Lifecycle status pill: PENDING, APPROVED, ACTIVE, REVOKED... */
@Component({
  selector: 'af-status',
  template: `<span class="pill" [class]="tone()">{{ text() }}</span>`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StatusChip {
  readonly status = input.required<string>();
  readonly label = input<string | null>(null);
  protected readonly tone = computed(() => STATUS_TONES[this.status()] ?? 'neutral');
  protected readonly text = computed(() => this.label() ?? enumLabel(this.status()));
}

const SENSITIVITY_TONES: Record<string, Tone> = {
  LOW: 'neutral',
  MEDIUM: 'info',
  HIGH: 'warning',
  CRITICAL: 'danger',
};

@Component({
  selector: 'af-sensitivity',
  template: `<span class="pill" [class]="tone()" [attr.title]="'Sensitivity: ' + text()">{{ text() }}</span>`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SensitivityBadge {
  readonly value = input.required<string>();
  protected readonly tone = computed(() => SENSITIVITY_TONES[this.value()] ?? 'neutral');
  protected readonly text = computed(() => enumLabel(this.value()));
}

const LEVEL_TONES: Record<string, Tone> = { READ: 'neutral', WRITE: 'info', ADMIN: 'primary' };

@Component({
  selector: 'af-level',
  template: `<span class="pill no-dot" [class]="tone()">{{ value() }}</span>`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LevelBadge {
  readonly value = input.required<string>();
  protected readonly tone = computed(() => LEVEL_TONES[this.value()] ?? 'neutral');
}

/** Initials avatar with a stable colour per person. */
@Component({
  selector: 'af-avatar',
  template: `<span class="avatar" [style.background]="color()" [style.width.px]="size()"
    [style.height.px]="size()" [style.font-size.px]="size() * 0.38" aria-hidden="true">{{ initials() }}</span>`,
  styles: `
    .avatar {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      border-radius: 50%;
      color: #fff;
      font-weight: 600;
      flex-shrink: 0;
      letter-spacing: 0.02em;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Avatar {
  readonly name = input.required<string>();
  readonly size = input(32);

  protected readonly initials = computed(() =>
    this.name()
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((part) => part[0]!.toUpperCase())
      .join(''),
  );

  protected readonly color = computed(() => {
    let hash = 0;
    for (const char of this.name()) {
      hash = (hash * 31 + char.charCodeAt(0)) | 0;
    }
    return `hsl(${Math.abs(hash) % 360} 55% 45%)`;
  });
}
