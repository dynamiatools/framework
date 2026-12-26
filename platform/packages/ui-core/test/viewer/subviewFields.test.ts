import { describe, expect, it } from 'vitest';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import { FieldResolver } from '../../src/resolvers/FieldResolver.js';
import { LayoutEngine } from '../../src/resolvers/LayoutEngine.js';

const descriptor = {
  view: 'form',
  layout: { params: { columns: 4 } },
  fields: [
    { name: 'name' },
    { name: 'secret', component: 'crudview', visible: false },
    { name: 'lines', component: 'crudview', visible: false, subview: true },
    { name: 'notes', component: 'crudview', params: { span: 2 } },
  ],
} as unknown as ViewDescriptor;

describe('subview fields', () => {
  it('shows them, keeps hidden fields hidden and gives child lists the whole row', () => {
    const fields = FieldResolver.resolveFields(descriptor, null);
    expect(fields.map(f => f.name)).toEqual(['name', 'lines', 'notes']);
    expect(fields[1]!.resolvedVisible).toBe(true);

    const spans = LayoutEngine.computeLayout(descriptor, fields).groups[0]!.rows.map(row => row.fields.map(f => f.gridSpan));
    expect(spans).toEqual([[1], [4], [2]]);
  });
});
