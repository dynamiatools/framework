// @vitest-environment happy-dom
// The desktop layout of a CRUD (`toolbarRowActions` + `formShortcuts`), which keeps the look and behaviour of the ZK one
import { afterEach, describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import { registerBuiltinCrudActions } from '@dynamia-tools/ui-core';
import type { ActionMetadata, EntityMetadata, ViewDescriptor } from '@dynamia-tools/sdk';
import Crud from './Crud.vue';
import { cellValue } from './cellValue.js';
import { VueCrudView } from '../views/VueCrudView.js';
import { provideCrudOptions } from '../composables/useCrudOptions.js';
import { DYNAMIA_CLIENT_KEY } from '../composables/useDynamiaClient.js';
import EntityRefPicker from './fields/EntityRefPicker.vue';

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

const form = {
  view: 'form',
  beanClass: 'GrupoTercero',
  params: {},
  fieldGroups: [{ name: 'taxes', label: 'Taxes', collapse: true, fields: ['code'] }],
  fields: [
    { name: 'name', label: 'Name', required: true },
    { name: 'code', label: 'Code', required: true, params: { placeholder: 'Automatic' } },
    { name: 'note', label: 'Note' },
    { name: 'lines', label: 'Lines', component: 'textbox', visible: false, subview: true, required: true },
  ],
} as unknown as ViewDescriptor;

const table = {
  view: 'table', beanClass: 'GrupoTercero', params: {}, fields: [{ name: 'name', label: 'Name' }],
} as unknown as ViewDescriptor;

async function open(crudParams: Record<string, unknown> = {}, actions: ActionMetadata[] = [], metadata: Record<string, unknown> = {}) {
  const crudDescriptor = { view: 'crud', beanClass: 'GrupoTercero', fields: [], params: crudParams } as unknown as ViewDescriptor;
  const view = new VueCrudView(crudDescriptor, { name: 'GrupoTercero', actions, ...metadata } as unknown as EntityMetadata,
    form, table);
  if (view.treeView) {
    view.treeView.setBranchLoader(async parent => parent ? [] : [{ id: '1', label: 'Drinks', data: { id: 1 } }]);
  }
  await view.initialize();
  await view.dataSetView.load();
  view.exportRows = async () => [];
  wrapper = mount(defineComponent({
    setup() {
      provideCrudOptions({ toolbarRowActions: true, formShortcuts: true, viewAndExport: true });
      return () => h(Crud, { view }, {
        'selection-actions': () => h('button', { type: 'button' }, 'Files'),
        'toolbar-end': () => h('button', { type: 'button' }, 'Comments'),
      });
    },
  }), { attachTo: document.body });
  await settle();
  return { view, crud: wrapper };
}

const toolbar = (crud: VueWrapper) => crud.findAll('.dynamia-crud-toolbar button, .dynamia-crud-toolbar input')
  .map(e => e.attributes('aria-label') ?? e.text());

describe('desktop toolbar', () => {
  it('is one row in the order of ZK, with a single search box at the end', async () => {
    const action = (id: string, extra: Partial<ActionMetadata> = {}) => ({ id, name: id, type: 'CrudAction', ...extra });
    const { view, crud } = await open({}, [
      action('Recalculate', { menuSupported: false, position: 1 }),
      action('DeleteAction', { name: 'Delete', menuSupported: true, position: 3 }),
      action('Clone', { menuSupported: true, position: 9 }),
      action('FindAction', { name: 'Find', renderer: 'find', runtime: 'FRONTEND' }),
      action('FiltersAction', { name: 'Filters', renderer: 'filters', runtime: 'FRONTEND' }),
    ] as ActionMetadata[]);

    expect(toolbar(crud)).toEqual(
      ['New', 'View', 'Clone', 'Edit', 'Delete', 'Filters', 'Files', 'Export', 'Recalculate', 'Comments', 'Search...']);
    expect(crud.findAll('input[type="search"]')).toHaveLength(1);
    expect(crud.findAll('.dynamia-action-find')).toHaveLength(0);

    const search = vi.spyOn(view.tableView!, 'search');
    await crud.get('input.dynamia-crud-search').setValue(' abc ');
    await crud.get('input.dynamia-crud-search').trigger('keydown', { key: 'Enter' });
    expect(search).toHaveBeenCalledWith('abc');
  });
});

describe('form', () => {
  it('titles as ZK: the verb and the entity name in words, or the localized one of the server', async () => {
    const { view, crud } = await open();
    view.startCreate();
    await settle();
    expect(crud.get('.dynamia-crud-title').text()).toBe('New Grupo Tercero');
    view.startEdit({ id: 3, name: 'a' });
    await settle();
    expect(crud.get('.dynamia-crud-title').text()).toBe('Edit Grupo Tercero');

    crud.unmount();
    wrapper = undefined;
    const localized = await open({}, [], { localizedName: 'Grupo de Terceros' });
    localized.view.startCreate();
    await settle();
    expect(localized.crud.get('.dynamia-crud-title').text()).toBe('New Grupo de Terceros');
  });

  it('shows the subview fields as tabs and keeps every panel mounted', async () => {
    const { view, crud } = await open();
    view.startCreate();
    await settle();

    const tabs = crud.findAll('[role="tab"]');
    expect(tabs.map(t => t.text())).toEqual(['General Information', 'Lines']);
    const panels = crud.findAll('[role="tabpanel"]');
    expect(panels).toHaveLength(2);
    expect(panels[1]!.isVisible()).toBe(false);
    expect(panels[1]!.find('input').exists()).toBe(true);
    expect(panels[0]!.find('[data-field="lines"]').exists()).toBe(false);

    await tabs[0]!.trigger('keydown', { key: 'ArrowRight' });
    await settle();
    expect(tabs[1]!.attributes('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(tabs[1]!.element);
    expect(crud.findAll('[role="tabpanel"]')[1]!.isVisible()).toBe(true);
  });

  it('has no tabs without subview fields', async () => {
    const view = new VueCrudView({ view: 'crud', beanClass: 'A', fields: [], params: {} } as unknown as ViewDescriptor, null,
      { view: 'form', beanClass: 'A', params: {}, fields: [{ name: 'name' }] } as unknown as ViewDescriptor, table);
    await view.initialize();
    view.startCreate();
    wrapper = mount(Crud, { props: { view } });
    await settle();
    expect(wrapper.find('[role="tablist"]').exists()).toBe(false);
    expect(wrapper.find('[role="tabpanel"]').exists()).toBe(false);
  });

  it('starts collapsed groups closed and opens the tab and group of a validation error', async () => {
    const { view, crud } = await open();
    view.startCreate();
    await settle();

    const toggle = crud.get('.dynamia-form-group-toggle');
    const fieldset = () => crud.get('[data-group="taxes"] fieldset');
    expect(toggle.attributes('aria-expanded')).toBe('false');
    expect(fieldset().isVisible()).toBe(false);
    await toggle.trigger('click');
    expect(fieldset().isVisible()).toBe(true);
    await toggle.trigger('click');

    view.formView.setFieldValue('name', 'a');
    view.formView.validate(); // code (collapsed group) and lines (second tab) are missing
    await settle();
    expect(toggle.attributes('aria-expanded')).toBe('true');
    expect(document.activeElement?.id).toBe('code');

    view.formView.setFieldValue('code', 'c');
    view.formView.validate();
    await settle();
    expect(crud.findAll('[role="tab"]')[1]!.attributes('aria-selected')).toBe('true');
    expect(document.activeElement?.id).toBe('lines');
  });

  it('takes the placeholder of the field, else its label, with a mark when required', async () => {
    const { view, crud } = await open();
    view.startCreate();
    await settle();
    expect(crud.get('#name').attributes('placeholder')).toBe('Name *');
    expect(crud.get('#code').attributes('placeholder')).toBe('Automatic');
    expect(crud.get('#note').attributes('placeholder')).toBe('Note');
  });
});

describe('unresolved references', () => {
  const field = (extra: Record<string, unknown>) => ({ name: 'branch', ...extra }) as never;

  it('show blank, while the numbers of other fields stay', () => {
    expect(cellValue({ branch: 1867 }, field({ reference: true }))).toBe('');
    expect(cellValue({ branch: { id: 1867 } }, field({ reference: true }))).toBe('');
    expect(cellValue({ branch: { id: 1, name: 'Main' } }, field({ reference: true }))).toBe('Main');
    expect(cellValue({ branch: 1867 }, field({}))).toBe(1867);
  });
});

describe('tree', () => {
  it('has a root row without record actions, and New goes under the selected record', async () => {
    const { view, crud } = await open({ dataSetViewType: 'tree', parentName: 'parent', rootLabel: 'All lines' });
    const items = () => crud.findAll('[role="treeitem"]');
    expect(items().map(i => i.find('.dynamia-tree-label').text())).toEqual(['All lines', 'Drinks']);
    expect(items()[0]!.attributes('aria-expanded')).toBe('true');
    expect(crud.find('.dynamia-tree-actions').exists()).toBe(false);
    expect(crud.find('.dynamia-crud-new-child').exists()).toBe(false);

    await items()[1]!.get('.dynamia-tree-item-row').trigger('click');
    await crud.get('.dynamia-crud-new-btn').trigger('click');
    expect(view.formView.getFieldValue('parent')).toEqual({ id: 1, name: 'Drinks' });
    view.cancelEdit();
    await settle();

    await items()[0]!.get('.dynamia-tree-item-row').trigger('click');
    expect(view.treeView!.selectedNode.value).toBeNull();
    expect(crud.get('.dynamia-crud-selection').attributes('disabled')).toBeDefined();
    await crud.get('.dynamia-crud-new-btn').trigger('click');
    expect(view.formView.getFieldValue('parent')).toBeUndefined();
  });

  it('opens a record with a double click', async () => {
    const { view, crud } = await open({ dataSetViewType: 'tree' });
    await crud.findAll('.dynamia-tree-item-row')[1]!.trigger('dblclick');
    await settle();
    expect(view.mode.value).toBe('edit');
  });
});

describe('list paging and reference pickers', () => {
  it('pages with first, previous, a page box, next and last, and tells the records shown', async () => {
    const { view, crud } = await open();
    const pagination = (pagesNumber: number) => {
      view.tableView!.pagination.value = { page: 1, pageSize: 30, totalSize: 46, pagesNumber, firstResult: 0 };
    };
    const load = vi.spyOn(view.tableView!, 'load').mockResolvedValue(undefined);
    pagination(2);
    await settle();
    expect(crud.get('.dynamia-table-pages').text()).toBe('/ 2');
    expect(crud.get('.dynamia-table-total').text()).toBe(`[ 1 - ${view.tableView!.rows.value.length} / 46 ]`);
    expect(crud.get('.dynamia-table-page-first').attributes('disabled')).toBeDefined();

    await crud.get('.dynamia-table-page-last').trigger('click');
    const box = crud.get('.dynamia-table-page-number');
    await box.setValue('9');
    await box.setValue('nothing');
    expect(load.mock.calls.map(call => call[0])).toEqual([{ page: 2 }, { page: 2 }]);
    expect((box.element as HTMLInputElement).value).toBe('1');
  });

  it('opens the choices with the magnifier, without typing', async () => {
    const findEntityReferences = vi.fn(async () => [{ id: 1, name: 'Main' }]);
    wrapper = mount(EntityRefPicker, {
      props: { field: { name: 'branch', resolvedLabel: 'Branch' } as never, params: { entityAlias: 'branch' } },
      global: { provide: { [DYNAMIA_CLIENT_KEY as symbol]: { metadata: { findEntityReferences } } } },
    });
    await wrapper.get('.dynamia-entity-ref-picker-open').trigger('click');
    await flushPromises();
    expect(findEntityReferences).toHaveBeenCalledWith('branch', '');
    expect(wrapper.get('[role="option"]').text()).toBe('Main');
  });
});
