import { describe, expect, it } from 'vitest';
import { VueCrudView } from '../views/VueCrudView.js';

const descriptor = { id: 'x', beanClass: 'Book', view: 'crud', fields: [], params: {} } as never;

describe('CRUD form context', () => {
  it('starts a new record with a fresh copy of the defaults of the server', () => {
    const view = new VueCrudView(descriptor);
    view.defaults = { active: true, contact: { email: null } };

    view.startCreate();
    (view.formView.values.value['contact'] as Record<string, unknown>)['email'] = 'a@b.co';

    expect(view.formView.values.value['active']).toBe(true);
    view.startCreate();
    expect((view.formView.values.value['contact'] as Record<string, unknown>)['email']).toBeNull();
  });
});
