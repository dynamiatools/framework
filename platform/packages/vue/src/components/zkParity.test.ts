// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import { registerBuiltinCrudActions } from '@dynamia-tools/ui-core';
import type { EntityMetadata, ViewDescriptor } from '@dynamia-tools/sdk';
import Crud from './Crud.vue';
import Form from './Form.vue';
import Table from './Table.vue';
import { VueCrudView } from '../views/VueCrudView.js';
import { VueFormView } from '../views/VueFormView.js';
import { VueTableView } from '../views/VueTableView.js';
import { provideCrudOptions } from '../composables/useCrudOptions.js';
import Colorbox from './fields/Colorbox.vue';
import EntityRefPicker from './fields/EntityRefPicker.vue';
import { COLORS } from './fields/colors.js';

registerBuiltinCrudActions();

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

const tree = { view: 'tree', beanClass: 'Line', params: {}, fields: [{ name: 'name', label: 'Lines' }, { name: 'code', label: 'Code' }] };
const form = { view: 'form', beanClass: 'Line', params: {}, fields: [{ name: 'name', label: 'Name' }] };

async function openTree(crudParams: Record<string, unknown> = {}, nodes = [{ id: '1', label: 'Drinks', data: { id: 1, name: 'Drinks' } }]) {
  const view = new VueCrudView(
    { view: 'crud', beanClass: 'Line', fields: [], params: { dataSetViewType: 'tree', rootLabel: 'All', ...crudParams } } as unknown as ViewDescriptor,
    { name: 'Line', actions: [] } as unknown as EntityMetadata, form as unknown as ViewDescriptor, tree as unknown as ViewDescriptor);
  view.treeView!.setBranchLoader(async parent => parent ? [] : nodes);
  await view.initialize();
  await view.dataSetView.load();
  view.exportRows = vi.fn(async () => []);
  wrapper = mount(defineComponent({
    setup() {
      provideCrudOptions({ toolbarRowActions: true, viewAndExport: true, formShortcuts: true, labels: { required: '{label} es requerido' } });
      return () => h(Crud, { view });
    },
  }), { attachTo: document.body });
  await settle();
  return { view, crud: wrapper };
}

describe('tree list', () => {
  it('exports with the columns of the tree, unless the CRUD turns the export actions off', async () => {
    const { view, crud } = await openTree();
    await crud.get('.dynamia-crud-export').trigger('click');
    await flushPromises();
    expect(view.exportRows).toHaveBeenCalled();

    crud.unmount();
    wrapper = undefined;
    const off = await openTree({ actions: { ExportExcelAction: { enabled: false }, ExportCSVAction: { enabled: false } } });
    expect(off.crud.find('.dynamia-crud-export').exists()).toBe(false);
  });

  it('says there are no records under the root row', async () => {
    const { crud } = await openTree({}, []);
    expect(crud.get('.dynamia-tree-empty-row').text()).toBe('No records found');
  });

  it('titles the view of a record with its name', async () => {
    const { view, crud } = await openTree();
    await crud.findAll('.dynamia-tree-item')[1]!.trigger('click');
    await crud.get('.dynamia-row-action-view').trigger('click');
    view.formView.values.value = { id: 1, name: 'Drinks' };
    await settle();
    expect(crud.get('.dynamia-crud-title').text()).toBe('Drinks');
  });
});

describe('table', () => {
  it('has the # column of showRowNumber, counted across pages', async () => {
    const view = new VueTableView({ view: 'table', beanClass: 'A', params: { showRowNumber: true }, fields: [{ name: 'name' }] } as unknown as ViewDescriptor);
    await view.initialize();
    view.rows.value = [{ name: 'a' }, { name: 'b' }];
    view.pagination.value = { page: 2, pageSize: 30, totalSize: 32, pagesNumber: 2, firstResult: 30 };
    wrapper = mount(Table, { props: { view } });
    await settle();
    expect(wrapper.get('thead th').text()).toBe('#');
    expect(wrapper.findAll('tbody .dynamia-table-row-number').map(c => c.text())).toEqual(['31', '32']);
  });
});

describe('fields', () => {
  const field = { name: 'color', resolvedLabel: 'Color' } as never;

  it('offers the ZK colors, keeps an unknown value and allows none', async () => {
    wrapper = mount(Colorbox, { props: { field, modelValue: 'teal' } });
    const values = wrapper.findAll('option').map(o => o.element.value);
    expect(values).toEqual(['', 'teal', ...COLORS]);
    expect(wrapper.get('.dynamia-colorbox-swatch').attributes('style')).toContain('teal');
    await wrapper.get('select').setValue('#B71C1C');
    await wrapper.get('select').setValue('');
    expect(wrapper.emitted('update:modelValue')).toEqual([['#B71C1C'], ['']]);
  });

  it('gives the arrow to entity relations only', () => {
    const picker = (extra: Record<string, unknown>) => mount(EntityRefPicker, {
      props: { field: { name: 'x', resolvedLabel: 'X', ...extra } as never, params: { entityAlias: 'x' } },
    }).find('.dynamia-entity-ref-picker-arrow').exists();
    expect(picker({ entity: true })).toBe(true);
    expect(picker({ reference: true })).toBe(false);
    expect(picker({ entity: true, component: 'entityrefpicker' })).toBe(false);
  });

  it('shows the required message of the host', async () => {
    const view = new VueFormView({ view: 'form', beanClass: 'A', params: {}, fields: [{ name: 'name', label: 'Nombre', required: true }] } as unknown as ViewDescriptor);
    await view.initialize();
    wrapper = mount(defineComponent({
      setup() {
        provideCrudOptions({ labels: { required: '{label} es requerido' } });
        return () => h(Form, { view });
      },
    }));
    await wrapper.get('form').trigger('submit');
    await settle();
    expect(wrapper.get('.dynamia-field-error').text()).toBe('Nombre es requerido');
  });
});

describe('form slots of the host', () => {
  async function openForm(slots: Record<string, (props: any) => unknown> = {}) {
    const view = new VueCrudView({ view: 'crud', beanClass: 'Line', fields: [], params: {} } as unknown as ViewDescriptor,
      { name: 'Line', actions: [] } as unknown as EntityMetadata, form as unknown as ViewDescriptor, tree as unknown as ViewDescriptor);
    await view.initialize();
    view.startCreate();
    wrapper = mount(defineComponent({
      setup() {
        provideCrudOptions({ formShortcuts: true });
        return () => h(Crud, { view }, slots);
      },
    }));
    await settle();
    return { view, crud: wrapper };
  }

  it('keeps the form and its buttons without them', async () => {
    const { crud } = await openForm();
    expect(crud.find('.dynamia-form #name').exists()).toBe(true);
    expect(crud.findAll('.dynamia-form-actions button').map(b => b.text()))
      .toEqual(['Save', 'Save and edit', 'Save and new', 'Cancel']);
  });

  it('adds what `form-actions` gives before Cancel', async () => {
    const { crud } = await openForm({
      'form-actions': ({ mode }) => h('button', { type: 'button' }, `Extra ${mode}`),
    });
    expect(crud.findAll('.dynamia-form-actions button').map(b => b.text()).slice(-2)).toEqual(['Extra create', 'Cancel']);
  });

  it('lets `form` wrap the form, with the view and a way to close it', async () => {
    const { view, crud } = await openForm({
      form: ({ close }) => h('section', { class: 'own-form' }, [h('button', { type: 'button', onClick: close }, 'Back')]),
    });
    expect(crud.find('.dynamia-form').exists()).toBe(false);
    await crud.get('.own-form button').trigger('click');
    expect(view.mode.value).toBe('list');
  });
});
