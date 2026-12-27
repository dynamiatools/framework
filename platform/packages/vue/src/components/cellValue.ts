import { entityDisplayLabel, getPath, resolveConverter } from '@dynamia-tools/ui-core';
import type { ResolvedField } from '@dynamia-tools/ui-core';

/**
 * Text shown in a table cell that is not drawn with a field component. A referenced entity displays its name, and a
 * column that declares `params.converter` (e.g. `converters.Date`) formats the value with it, as `Label` does.
 */
export function cellValue(row: unknown, field: ResolvedField, format?: Record<string, unknown>): unknown {
  const value = plainValue(row, field);
  const converter = resolveConverter(field.params?.['converter'] as string | undefined);
  return converter && row && typeof row === 'object' && !isReferenceValue(row, field)
    ? converter(value, { ...format, ...field.params })
    : value;
}

/** The value of a column as stored, a referenced entity by its name: what the export writes, as that of ZK. */
export function plainValue(row: unknown, field: ResolvedField): unknown {
  if (!row || typeof row !== 'object') return '';
  const value = getPath(row, field.name);
  if (isUnresolvedReference(field, value)) return '';
  if (value && typeof value === 'object') return entityDisplayLabel(value);
  return value;
}

function isReferenceValue(row: object, field: ResolvedField): boolean {
  const value = getPath(row as Record<string, unknown>, field.name);
  return isUnresolvedReference(field, value) || (!!value && typeof value === 'object');
}

/**
 * A reference kept by id that the server could not resolve: it sends the bare id instead of `{id, name}`. Such a record no
 * longer exists (or is out of reach), so it shows as empty.
 */
export function isUnresolvedReference(field: ResolvedField, value: unknown): boolean {
  if (!(field as { reference?: boolean }).reference || value == null) return false;
  if (typeof value !== 'object') return true;
  const reference = value as Record<string, unknown>;
  return reference['name'] == null && reference['label'] == null;
}
