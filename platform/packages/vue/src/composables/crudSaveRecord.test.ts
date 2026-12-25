// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import { DynamiaClient } from '@dynamia-tools/sdk';
import type { NavigationNode } from '@dynamia-tools/sdk';
import { registerBuiltinCrudActions } from '@dynamia-tools/ui-core';
import Crud from '../components/Crud.vue';
import { useCrudPage } from './useCrudPage.js';
import { provideCrudOptions } from './useCrudOptions.js';

registerBuiltinCrudActions();

const node = { id: 'books', name: 'Books', type: 'CrudPage', internalPath: 'library/books' } as NavigationNode;

/** A server whose `save` action answers with `result`; the bodies it received are kept. */
async function open(result: Record<string, unknown>) {
  const saved: Record<string, unknown>[] = [];
  const fetch = vi.fn(async (url: string, init: RequestInit) => {
    const path = new URL(url).pathname;
    let body: unknown = {};
    if (path.endsWith('/pages/actions')) body = [{ id: 'save', name: 'save', type: 'CrudAction' }];
    else if (path.endsWith('/pages/actions/save')) {
      saved.push(JSON.parse(String(init.body)).data);
      body = { status: 'SUCCESS', flow: { type: 'DONE', data: result }, data: result };
    } else if (path.endsWith('/by-path')) body = { id: 'Book', name: 'Book', actions: [] };
    else if (path.includes('/views')) body = [{ view: 'form', beanClass: 'Book', fields: [{ name: 'title' }], params: {} }];
    else if (path.endsWith('/library/books')) body = { content: [], total: 0, page: 1, pageSize: 50, totalPages: 0 };
    else if (path.endsWith('/library/books/9')) body = { response: 'OK', data: { id: 9, title: 'Dune' } };
    return { ok: true, status: 200, statusText: 'x', headers: { get: () => 'application/json' }, json: async () => body } as unknown as Response;
  });
  const client = new DynamiaClient({ baseUrl: 'https://app.test', fetch: fetch as never });
  let page!: ReturnType<typeof useCrudPage>;
  mount(defineComponent({
    setup() {
      page = useCrudPage({ node, client });
      return () => h('div');
    },
  }));
  await flushPromises();
  const view = page.view.value!;
  const crud = mount(defineComponent({
    setup() {
      provideCrudOptions({ formShortcuts: true });
      return () => h(Crud, { view, client });
    },
  }));
  const saveAndEdit = async () => {
    await crud.findAll('button').find(button => button.text() === 'Save and edit')!.trigger('click');
    await flushPromises();
  };
  return { view, saved, saveAndEdit };
}

describe('save and edit through the save action', () => {
  it('goes on editing the record the server created', async () => {
    const { view, saved, saveAndEdit } = await open({ saved: true, entity: { id: 9, title: 'Dune' } });
    view.startCreate();
    view.formView.setFieldValue('title', 'Dune');
    await flushPromises();

    await saveAndEdit();
    await saveAndEdit();

    expect(saved.map(data => data['id'])).toEqual([undefined, 9]);
  });

  it('closes the form when the action does not say what it stored, so it is not created twice', async () => {
    const { view, saved, saveAndEdit } = await open({ saved: true });
    view.startCreate();
    view.formView.setFieldValue('title', 'Dune');
    await flushPromises();

    await saveAndEdit();

    expect(saved).toHaveLength(1);
    expect(view.mode.value).toBe('list');
  });
});
