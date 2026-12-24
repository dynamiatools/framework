import { describe, expect, it } from 'vitest';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import { VueCrudView } from '../views/VueCrudView.js';

const descriptor = { view: 'crud', beanClass: 'Book', fields: [], params: {} } as unknown as ViewDescriptor;

describe('VueCrudView save', () => {
  it('stays in the form when the server rejects the entity', async () => {
    const view = new VueCrudView(descriptor);
    await view.initialize();
    view.setSaver(async () => {
      throw new Error('rejected');
    });
    view.startCreate();

    await expect(view.save()).rejects.toThrow('rejected');

    expect(view.mode.value).toBe('create');
    expect(view.errorMessage.value).toContain('rejected');
  });

  it('returns to the list once the entity is saved', async () => {
    const view = new VueCrudView(descriptor);
    await view.initialize();
    const saved: string[] = [];
    view.setSaver(async (mode) => {
      saved.push(mode);
    });
    view.startCreate();

    await view.save();

    expect(saved).toEqual(['create']);
    expect(view.mode.value).toBe('list');
  });
});
