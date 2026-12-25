// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import type { DynamiaClient, ViewDescriptor } from '@dynamia-tools/sdk';
import Form from './Form.vue';
import FormDialogHost from './FormDialogHost.vue';
import { VueFormView } from '../views/VueFormView.js';
import { useFormDialog } from '../composables/useFormDialog.js';
import { DYNAMIA_CLIENT_KEY } from '../composables/useDynamiaClient.js';

const text = (name: string, extra: Record<string, unknown> = {}) =>
  ({ name, label: name, fieldClass: 'java.lang.String', ...extra });
const descriptor = (fields: unknown[]) => ({ view: 'form', beanClass: 'Customer', params: {}, fields }) as unknown as ViewDescriptor;

async function form(fields: unknown[], value?: Record<string, unknown>) {
  const view = new VueFormView(descriptor(fields));
  await view.initialize();
  if (value) view.setValue(value);
  return view;
}

let wrapper: VueWrapper | undefined;
afterEach(() => {
  wrapper?.unmount();
  wrapper = undefined;
  document.body.innerHTML = '';
});

async function settle() {
  for (let i = 0; i < 5; i++) {
    await vi.dynamicImportSettled();
    await flushPromises();
  }
}

const errors = () => [...document.querySelectorAll('.dynamia-field-error')].map(e => e.textContent?.trim());

describe('required fields', () => {
  it('are enforced', async () => {
    const view = await form([text('name', { required: true })]);

    expect(view.validate()).toBe(false);
    view.setFieldValue('name', 'Ann');
    expect(view.validate()).toBe(true);
  });

  it('never block on what the server does not require or the user cannot fill', async () => {
    const view = await form([
      text('hidden', { required: true, visible: false }),
      text('locked', { required: true, params: { readonly: true } }),
      text('secret', { required: true, params: { writeOnly: true } }),
      text('notLoaded', { required: true }),
      { name: 'count', fieldClass: 'int', required: true },
      { name: 'active', fieldClass: 'java.lang.Boolean', required: true },
      { name: 'owner', fieldClass: 'shop.User', entity: true, required: true },
    ], { id: 1 });

    expect(view.validate()).toBe(true);

    view.setFieldValue('notLoaded', '');
    expect(view.validate()).toBe(false);
  });

  it('show the message at the field and take the focus to the first invalid one', async () => {
    const view = await form([text('name'), text('code', { required: true }), text('city', { required: true })]);
    wrapper = mount(Form, { props: { view }, attachTo: document.body });
    await settle(); // the field components are loaded lazily

    document.querySelector('form')!.dispatchEvent(new Event('submit'));
    await settle();

    expect(wrapper.emitted('submit')).toBeUndefined();
    expect(errors()).toEqual(['code is required', 'city is required']);
    expect(document.activeElement?.id).toBe('code');
  });

  it('keep a child record out of the list until they are filled', async () => {
    const client = {
      metadata: { getEntityView: async () => descriptor([text('description', { required: true })]) },
    } as unknown as DynamiaClient;
    const view = await form([{ name: 'lines', component: 'crudview', collection: true, genericType: 'shop.Line' }], { id: 1, lines: [] });
    wrapper = mount(Form, { props: { view }, attachTo: document.body, global: { provide: { [DYNAMIA_CLIENT_KEY as symbol]: client } } });
    await settle();
    document.querySelector<HTMLElement>('.dynamia-crudview-add')!.click();
    await settle();

    document.querySelector<HTMLElement>('.dynamia-crudview-accept')!.click();
    await settle();

    expect(errors()).toEqual(['description is required']);
    expect(document.activeElement?.id).toBe('description');
    expect(view.getSubmitValue()).toEqual({ id: 1 });
  });

  it('keep an action dialog open until they are filled', async () => {
    const view = await form([text('reason', { required: true })]);
    wrapper = mount(FormDialogHost, { attachTo: document.body });
    let answered = false;
    void useFormDialog().showForm({ view, title: 'Cancel' }).then(() => { answered = true; });
    await settle();

    document.querySelector('form')!.dispatchEvent(new Event('submit'));
    await settle();

    expect(answered).toBe(false);
    expect(errors()).toEqual(['reason is required']);
    expect(document.activeElement?.id).toBe('reason');
  });
});
