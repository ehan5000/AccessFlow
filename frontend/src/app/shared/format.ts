import { Pipe, PipeTransform } from '@angular/core';
import { ResourceType } from '../core/models';

/** "INTERNAL_SERVICE" -> "Internal service" */
export function enumLabel(value: string | null | undefined): string {
  if (!value) {
    return '';
  }
  const text = value.replace(/_/g, ' ').toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
}

@Pipe({ name: 'label' })
export class LabelPipe implements PipeTransform {
  transform(value: string | null | undefined): string {
    return enumLabel(value);
  }
}

/** "1 day", "7 days", "No end date" */
export function durationLabel(days: number | null | undefined): string {
  if (!days) {
    return 'No end date';
  }
  return `${days} ${days === 1 ? 'day' : 'days'}`;
}

@Pipe({ name: 'duration' })
export class DurationPipe implements PipeTransform {
  transform(days: number | null | undefined): string {
    return durationLabel(days);
  }
}

const UNITS: [Intl.RelativeTimeFormatUnit, number][] = [
  ['year', 365 * 24 * 3600],
  ['month', 30 * 24 * 3600],
  ['week', 7 * 24 * 3600],
  ['day', 24 * 3600],
  ['hour', 3600],
  ['minute', 60],
];

const relativeFormat = new Intl.RelativeTimeFormat('en', { numeric: 'auto' });

/** "3 hours ago", "in 5 days", "now". */
export function relativeTime(value: string | Date | null | undefined, now: number = Date.now()): string {
  if (!value) {
    return '';
  }
  const seconds = (new Date(value).getTime() - now) / 1000;
  for (const [unit, size] of UNITS) {
    if (Math.abs(seconds) >= size) {
      return relativeFormat.format(Math.round(seconds / size), unit);
    }
  }
  return 'just now';
}

@Pipe({ name: 'relativeTime' })
export class RelativeTimePipe implements PipeTransform {
  transform(value: string | Date | null | undefined): string {
    return relativeTime(value);
  }
}

export const RESOURCE_TYPE_ICONS: Record<ResourceType, string> = {
  APPLICATION: 'web',
  DATABASE: 'database',
  REPOSITORY: 'code',
  ENVIRONMENT: 'cloud',
  INTERNAL_SERVICE: 'lan',
};

export const PERMISSION_DESCRIPTIONS: Record<string, string> = {
  READ: 'View data and configuration',
  WRITE: 'Create and modify content',
  ADMIN: 'Full control, including settings and members',
};
