import { describe, expect, it } from 'vitest';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import { childChanges } from '../../src/utils/childCollections.js';
import { CrudView } from '../../src/view/CrudView.js';

const descriptor = {
  view: 'form', beanClass: 'Invoice', params: {},
  fields: [{ name: 'number' }, { name: 'lines', component: 'crudview' }],
} as unknown as ViewDescriptor;

const loaded = { id: 1, number: 'A', lines: [{ id: 5, quantity: 1 }, { id: 6, quantity: 1 }] };

describe('child collections', () => {
  it('names only the records that are new, changed or removed', () => {
    expect(childChanges(loaded.lines, [{ id: 5, quantity: 2 }, { quantity: 3 }]))
      .toEqual({ save: [{ id: 5, quantity: 2 }, { quantity: 3 }], delete: [6] });
    expect(childChanges(loaded.lines, [...loaded.lines])).toBeNull();
    expect(childChanges(undefined, [])).toBeNull();
  });

  it('leaves an unchanged collection out of what is saved', async () => {
    const view = new CrudView(descriptor);
    await view.initialize();
    const saved: Record<string, unknown>[] = [];
    view.setSaver(async (_mode, data) => { saved.push(data); });

    view.startEdit(loaded);
    view.formView.setFieldValue('number', 'B');
    await view.save();
    view.startEdit(loaded);
    view.formView.setFieldValue('lines', [loaded.lines[0]]);
    await view.save();
    view.startCreate();
    view.formView.setFieldValue('lines', [{ quantity: 4 }]);
    await view.save();

    expect(saved).toEqual([
      { id: 1, number: 'B' },
      { id: 1, number: 'A', lines: { save: [], delete: [6] } },
      { lines: { save: [{ quantity: 4 }], delete: [] } },
    ]);
  });
});
