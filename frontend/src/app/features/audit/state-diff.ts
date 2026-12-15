export interface DiffRow {
  key: string;
  before: string;
  after: string;
  change: 'added' | 'removed' | 'changed' | 'same';
}

function parse(state: string | null): Record<string, unknown> {
  if (!state) {
    return {};
  }
  try {
    const value: unknown = JSON.parse(state);
    return value && typeof value === 'object' && !Array.isArray(value) ? (value as Record<string, unknown>) : { value };
  } catch {
    return { value: state };
  }
}

function display(value: unknown): string {
  if (value === undefined) {
    return '';
  }
  if (value === null) {
    return 'null';
  }
  return typeof value === 'object' ? JSON.stringify(value) : String(value);
}

/** Compares the before/after JSON snapshots of an audit event, field by field. */
export function diffStates(before: string | null, after: string | null): DiffRow[] {
  const left = parse(before);
  const right = parse(after);
  const keys = [...new Set([...Object.keys(left), ...Object.keys(right)])];
  return keys.map((key) => {
    const inLeft = key in left;
    const inRight = key in right;
    const a = display(left[key]);
    const b = display(right[key]);
    const change = !inLeft ? 'added' : !inRight ? 'removed' : a === b ? 'same' : 'changed';
    return { key, before: inLeft ? a : '', after: inRight ? b : '', change };
  });
}
