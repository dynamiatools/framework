import { h, type FunctionalComponent } from 'vue';
import { getPath, type ResolvedField } from '@dynamia-tools/ui-core';
import Field from './Field.vue';
import { cellValue } from './cellValue.js';
import { isCellComponent } from './fields/fieldComponents.js';
import { useCrudOptions } from '../composables/useCrudOptions.js';

/** What a list shows in a cell, shared by Table and Tree. */
export const ListCell: FunctionalComponent<{ row: unknown; field: ResolvedField }> = ({ row, field }) => {
  // inject() works in the render of a functional component
  const { format } = useCrudOptions();
  return isCellComponent(field)
    ? h(Field, { field, modelValue: getPath(row as Record<string, unknown>, field.name), readOnly: true })
    : String(cellValue(row, field, format) ?? '');
};
ListCell.props = ['row', 'field'];
