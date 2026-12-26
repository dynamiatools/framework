import type { ResolvedField } from '@dynamia-tools/ui-core';

/**
 * Which pickers have the dropdown arrow besides the magnifier, as in ZK: an entity relation (`EntityPickerBox`) or a
 * declared `entitypicker`. A reference kept by id, or a declared reference picker, has only the magnifier.
 */
export function hasDropdownArrow(field: ResolvedField): boolean {
  const component = String(field.component ?? '').trim().toLowerCase();
  if (component) return component.startsWith('entitypicker');
  const { entity, collection } = field as { entity?: boolean; collection?: boolean };
  return entity === true && !collection;
}
