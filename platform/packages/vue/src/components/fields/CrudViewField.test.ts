// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import type { DynamiaClient, ViewDescriptor } from '@dynamia-tools/sdk';
import Form from '../Form.vue';
import { VueFormView } from '../../views/VueFormView.js';
import { DYNAMIA_CLIENT_KEY } from '../../composables/useDynamiaClient.js';

const parent = {
  view: 'form', beanClass: 'Invoice', params: {},
  fields: [{ name: 'lines', component: 'crudview', collection: true, genericType: 'shop.InvoiceLine' }],
} as unknown as ViewDescriptor;

const views: Record<string, unknown> = {
  form: {
    view: 'form', beanClass: 'InvoiceLine', params: {},
    fields: [
      { name: 'description', fieldClass: 'java.lang.String' },
      { name: 'invoice', fieldClass: 'shop.Invoice' },
      { name: 'taxes', component: 'crudview' },
    ],
  },
  table: { view: 'table', beanClass: 'InvoiceLine', params: {}, fields: [{ name: 'description' }] },
};

let wrapper: VueWrapper;
const asked: string[] = [];
const client = {
  metadata: { getEntityView: async (id: string, view: string) => { asked.push(`${id}/${view}`); return views[view]; } },
} as unknown as DynamiaClient;

async function open(readOnly = false) {
  const view = new VueFormView(parent);
  await view.initialize();
  view.setValue({ id: 1, lines: [{ id: 5, description: 'first' }, { id: 6, description: 'second' }] });
  wrapper = mount(Form, { props: { view, readOnly }, attachTo: document.body, global: { provide: { [DYNAMIA_CLIENT_KEY as symbol]: client } } });
  await settle();
  return view;
}

// the field and the child form are loaded lazily
async function settle() {
  for (let i = 0; i < 5; i++) {
    await vi.dynamicImportSettled();
    await flushPromises();
  }
}

const all = (selector: string) => [...document.querySelectorAll<HTMLElement>(selector)];
const click = async (element: HTMLElement) => { element.click(); await settle(); };
const type = (input: HTMLInputElement, text: string) => {
  input.value = text;
  input.dispatchEvent(new Event('input'));
};

afterEach(() => {
  wrapper.unmount();
  document.body.innerHTML = '';
});

describe('crudview field', () => {
  it('adds, edits and removes records, and submits only what changed', async () => {
    const view = await open();
    expect(all('.dynamia-crudview-table tbody tr').map(row => row.querySelector('td')!.textContent?.trim()))
      .toEqual(['first', 'second']);
    expect(asked.slice(0, 2)).toEqual(['InvoiceLine/form', 'InvoiceLine/table']);

    await click(all('.dynamia-crudview-remove')[1]!);
    await click(all('.dynamia-crudview-edit')[0]!);
    // neither the way back to the parent nor a second level of lists
    expect(all('.dynamia-crudview-dialog [data-field]').map(e => e.dataset['field'])).toEqual(['description']);
    type(document.querySelector('.dynamia-crudview-dialog input')!, 'changed');
    await click(all('.dynamia-crudview-accept')[0]!);
    await click(all('.dynamia-crudview-add')[0]!);
    type(document.querySelector('.dynamia-crudview-dialog input')!, 'new');
    await click(all('.dynamia-crudview-accept')[0]!);

    expect(view.getSubmitValue()).toEqual({
      id: 1,
      lines: { save: [{ id: 5, description: 'changed' }, { description: 'new' }], delete: [6] },
    });
  });

  it('only lists in read only mode', async () => {
    const view = await open(true);

    expect(all('.dynamia-crudview-table tbody tr')).toHaveLength(2);
    expect(all('.dynamia-crudview button')).toEqual([]);
    expect(view.getSubmitValue()).toEqual({ id: 1 });
  });
});
