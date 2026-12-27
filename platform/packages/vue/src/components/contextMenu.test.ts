// @vitest-environment happy-dom
// The right-click menu of the desktop layout (`toolbarRowActions`), as the context menu of the ZK CRUD
import { afterEach, describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import { registerBuiltinCrudActions } from '@dynamia-tools/ui-core';
import type { ActionMetadata, EntityMetadata, ViewDescriptor } from '@dynamia-tools/sdk';
import Crud from './Crud.vue';
import { VueCrudView } from '../views/VueCrudView.js';
import { provideCrudOptions } from '../composables/useCrudOptions.js';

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

const form = { view: 'form', beanClass: 'A', params: {}, fields: [{ name: 'name', label: 'Name' }] } as unknown as ViewDescriptor;
const table = { view: 'table', beanClass: 'A', params: {}, fields: [{ name: 'name', label: 'Name' }] } as unknown as ViewDescriptor;

const action = (id: string, extra: Partial<ActionMetadata> = {}) =>
  ({ id, name: id, type: 'CrudAction', menuSupported: true, group: 'CRUD', ...extra }) as ActionMetadata;

interface Options {
  crudParams?: Record<string, unknown>;
  actions?: ActionMetadata[];
  desktop?: boolean;
  viewAndExport?: boolean;
  readOnly?: boolean;
  operations?: { create: boolean; update: boolean; delete: boolean };
  slots?: boolean;
}

async function open(options: Options = {}) {
  const crudDescriptor = { view: 'crud', beanClass: 'A', fields: [], params: options.crudParams ?? {} } as unknown as ViewDescriptor;
  const view = new VueCrudView(crudDescriptor, { name: 'A', actions: options.actions ?? [] } as unknown as EntityMetadata,
    form, table);
  view.tableView?.setLoader(async () => ({
    rows: [{ id: 1, name: 'one' }, { id: 2, name: 'two' }],
    pagination: { page: 1, pageSize: 30, totalSize: 2, pagesNumber: 1, firstResult: 0 },
  }));
  view.treeView?.setBranchLoader(async parent => parent ? [] : [{ id: '1', label: 'Drinks', data: { id: 1 } }]);
  await view.initialize();
  await view.dataSetView.load();
  if (options.operations) view.operations.value = options.operations;
  wrapper = mount(defineComponent({
    setup() {
      provideCrudOptions({ toolbarRowActions: options.desktop ?? true, viewAndExport: options.viewAndExport ?? true });
      return () => h(Crud, { view, readOnly: options.readOnly ?? false }, options.slots ? {
        'menu-start': ({ row }: { row: { name: string } }) => h('button', { type: 'button' }, `Start ${row?.name}`),
        'menu-end': () => h('button', { type: 'button' }, 'End'),
      } : {});
    },
  }), { attachTo: document.body });
  await settle();
  return { view, crud: wrapper };
}

async function rightClick(element: Element) {
  const event = new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 20, clientY: 20 });
  element.dispatchEvent(event);
  await settle();
  return event;
}

const rows = () => document.querySelectorAll('.dynamia-table-row');
const menu = () => document.querySelector<HTMLElement>('.dynamia-context-menu');
const shown = () => !!menu() && menu()!.style.display !== 'none';
/** The labels and separators (`-`) of the menu, in order */
const items = () => Array.from(menu()!.querySelectorAll('button, [role="separator"]'))
  .map(e => e.tagName === 'BUTTON' ? e.textContent!.trim() : '-');
const button = (label: string) => Array.from(menu()!.querySelectorAll('button')).find(b => b.textContent!.trim() === label)!;
const press = (key: string) => (document.activeElement ?? document.body)
  .dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));

describe('context menu', () => {
  const actions = [
    action('Print', { group: 'DOCS', position: 1 }),
    action('DeleteAction', { name: 'Delete', position: 2 }),
    action('Hidden', { menuSupported: false, position: 3 }),
    action('Mail', { group: 'SEND', position: 4 }),
    action('Clone', { position: 5, icon: 'copy' }),
    action('Export', { group: 'DOCS', position: 6 }),
  ];

  it('lists the menu actions by group, CRUD first, with separators between groups only', async () => {
    await open({ actions });
    expect(menu()).toBeNull();
    const event = await rightClick(rows()[0]!);

    expect(event.defaultPrevented).toBe(true);
    expect(menu()!.getAttribute('role')).toBe('menu');
    expect(menu()!.style.position).toBe('fixed');
    expect(items()).toEqual(['View', 'Clone', 'Edit', 'Delete', '-', 'Print', 'Export', '-', 'Mail']);
    expect(menu()!.querySelectorAll('.dynamia-row-menu-item-danger')).toHaveLength(1);
    expect(button('Clone').querySelector('.dynamia-action-icon')).not.toBeNull();
  });

  it('shows the slots of the application around the actions', async () => {
    await open({ actions: [action('Print', { group: 'DOCS' })], slots: true });
    await rightClick(rows()[1]!);
    expect(items()).toEqual(['Start two', '-', 'View', 'Edit', '-', 'Print', '-', 'End']);
  });

  it('selects the right-clicked row and gives it to the action', async () => {
    const { view } = await open({ actions: [action('DeleteAction', { name: 'Delete' })] });
    const remove = vi.spyOn(view, 'delete').mockResolvedValue(undefined);
    await rightClick(rows()[1]!);

    expect(rows()[1]!.classList.contains('dynamia-table-row-selected')).toBe(true);
    button('Delete').click();
    await settle();
    expect(remove).toHaveBeenCalledWith(expect.objectContaining({ id: 2 }));
    expect(shown()).toBe(false);
  });

  it('opens the record to see or to edit it', async () => {
    const { view } = await open();
    await rightClick(rows()[1]!);
    button('Edit').click();
    await settle();
    expect(view.formView.getFieldValue('name')).toBe('two');
  });

  it('keeps the server view action first without the built-in one', async () => {
    await open({ viewAndExport: false, actions: [action('Clone'), action('ViewDataAction', { name: 'See' })] });
    await rightClick(rows()[0]!);
    expect(items()).toEqual(['See', 'Clone', 'Edit']);
  });

  it('hides edit and delete when read only or forbidden', async () => {
    const crud = [action('EditAction', { name: 'Edit' }), action('DeleteAction', { name: 'Delete' })];
    await open({ actions: crud, readOnly: true });
    await rightClick(rows()[0]!);
    expect(items()).toEqual(['View']);

    wrapper!.unmount();
    document.body.innerHTML = '';
    await open({ actions: crud, operations: { create: true, update: false, delete: false } });
    await rightClick(rows()[0]!);
    expect(items()).toEqual(['View']);
  });

  it('leaves the browser menu when there is nothing to show', async () => {
    await open({ viewAndExport: false, readOnly: true });
    const event = await rightClick(rows()[0]!);
    expect(event.defaultPrevented).toBe(false);
    expect(menu()).toBeNull();
  });

  it('does nothing without the desktop layout', async () => {
    await open({ desktop: false, actions });
    const event = await rightClick(rows()[0]!);
    expect(event.defaultPrevented).toBe(false);
    expect(menu()).toBeNull();
  });

  it('moves with the arrows and closes with Escape or a click outside', async () => {
    await open({ actions: [action('Clone')] });
    await rightClick(rows()[0]!);
    const focused = () => document.activeElement!.textContent!.trim();
    expect(focused()).toBe('View');
    press('ArrowDown');
    expect(focused()).toBe('Clone');
    press('End');
    expect(focused()).toBe('Edit');
    press('ArrowDown');
    expect(focused()).toBe('View');
    press('ArrowUp');
    expect(focused()).toBe('Edit');
    press('Home');
    expect(focused()).toBe('View');

    press('Escape');
    await settle();
    expect(shown()).toBe(false);

    await rightClick(rows()[0]!);
    expect(shown()).toBe(true);
    menu()!.dispatchEvent(new Event('scroll')); // a menu taller than the viewport scrolls
    await settle();
    expect(shown()).toBe(true);
    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
    await settle();
    expect(shown()).toBe(false);
  });

  it('selects a tree node without expanding it, and leaves the root row to the browser', async () => {
    const { view, crud } = await open({ crudParams: { dataSetViewType: 'tree', parentName: 'parent', rootLabel: 'All' } });
    const nodes = () => document.querySelectorAll('[role="treeitem"]');

    const onRoot = await rightClick(nodes()[0]!);
    expect(onRoot.defaultPrevented).toBe(false);
    expect(menu()).toBeNull();

    (nodes()[0] as HTMLElement).focus();
    const event = await rightClick(nodes()[1]!);
    expect(event.defaultPrevented).toBe(true);
    expect(view.treeView!.selectedNode.value?.id).toBe('1');
    expect(view.treeView!.expandedIds.value.has('1')).toBe(false);
    expect(nodes()[1]!.getAttribute('aria-expanded')).toBe('false');
    expect(crud.findComponent(Crud).emitted('select')).toEqual([[{ id: 1 }]]);
    expect(shown()).toBe(true);
    press('Escape');
    expect(document.activeElement).toBe(nodes()[0]);
  });
});
