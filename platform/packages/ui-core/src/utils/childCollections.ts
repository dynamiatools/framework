// childCollections.ts — the child records of a master-detail form: fields with `component: crudview`

import type { ViewField } from '@dynamia-tools/sdk';

/** What the server writes for a child collection: the records it does not name are left untouched. */
export interface ChildChanges {
  save: Record<string, unknown>[];
  delete: unknown[];
}

/** Whether the field holds the child records of a master-detail form. */
export function isChildCollectionField(field: Pick<ViewField, 'component'>): boolean {
  return field.component?.toLowerCase() === 'crudview';
}

/** What changed between the loaded records and the edited ones, or `null` when nothing did. */
export function childChanges(original: unknown, current: unknown): ChildChanges | null {
  const before = new Map(asRows(original).filter(row => row['id'] != null).map(row => [row['id'], row]));
  const rows = asRows(current);
  const save = rows.filter(row => row['id'] == null || JSON.stringify(row) !== JSON.stringify(before.get(row['id'])));
  const kept = new Set(rows.map(row => row['id']));
  const removed = [...before.keys()].filter(id => !kept.has(id));
  return save.length || removed.length ? { save, delete: removed } : null;
}

function asRows(value: unknown): Record<string, unknown>[] {
  return Array.isArray(value) ? value as Record<string, unknown>[] : [];
}
