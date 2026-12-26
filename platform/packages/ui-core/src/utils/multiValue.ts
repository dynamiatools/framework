// Values of the fields that pick several options and keep them as comma separated text (the ZK multipickerbox contract)

/** One choice of a select or of a group of checks. */
export interface FieldOption {
  value: string;
  label: string;
  icon?: string;
}

/**
 * The selected values of a multi-value field: a comma separated string (as ZK stores them) or an array.
 *
 * @example splitValues('a, b') // ['a', 'b']
 */
export function splitValues(value: unknown): string[] {
  const list = Array.isArray(value) ? value : String(value ?? '').split(',');
  return list.map((v) => String(v).trim()).filter(Boolean);
}

/** The comma separated text the server keeps, or `null` when nothing is selected. */
export function joinValues(values: string[]): string | null {
  return values.length ? values.join(',') : null;
}

/** The choices a descriptor declares (`params.options` or `params.values`): plain values or `{ value, label }`. */
export function toFieldOptions(raw: unknown): FieldOption[] {
  if (!Array.isArray(raw)) return [];
  return raw.map((o) => {
    if (o && typeof o === 'object') {
      const option = o as { value?: unknown; label?: unknown };
      return { value: String(option.value), label: String(option.label ?? option.value) };
    }
    return { value: String(o), label: String(o) };
  });
}

/** `options` plus one entry for every selected value they lack, so an unknown value is shown and never lost. */
export function withSelected(options: FieldOption[], selected: string[]): FieldOption[] {
  const known = new Set(options.map((o) => o.value));
  return [...options, ...selected.filter((v) => !known.has(v)).map((v) => ({ value: v, label: v }))];
}
