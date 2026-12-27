// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import { DynamiaClient } from '@dynamia-tools/sdk';
import { ClientActionRegistry, registerBuiltinCrudActions } from '@dynamia-tools/ui-core';
import type { NavigationNode } from '@dynamia-tools/sdk';
import { useCrudPage } from './useCrudPage.js';
import Crud from '../components/Crud.vue';

const node = { id: 'lines', name: 'Lines', type: 'CrudPage', internalPath: 'store/lines' } as NavigationNode;

type Call = { method: string; url: URL; body?: unknown };

/** A server with the tree 1 > 2, and whatever `_context` the test sends. */
function server(views: unknown[], context: Record<string, unknown> = {}) {
  const calls: Call[] = [];
  const fetch = vi.fn(async (url: string, init: RequestInit) => {
    const call = {
      method: init.method ?? 'GET', url: new URL(url),
      ...(typeof init.body === 'string' ? { body: JSON.parse(init.body) as unknown } : {}),
    };
    calls.push(call);
    const path = call.url.pathname;
    let status = 200;
    let body: unknown = {};
    if (path.includes('/pages/actions')) status = 404;
    else if (path.endsWith('/by-path')) body = { id: 'Line', name: 'Line', actions: [] };
    else if (path.includes('/views')) body = views;
    else if (path.endsWith('/_context')) body = context;
    else if (path.endsWith('/_tree')) {
      const parent = call.url.searchParams.get('parent');
      const search = call.url.searchParams.get('_q');
      const root = { id: '1', label: 'Root', data: { id: 1, name: 'Root', active: true, tax: 1500, printer: { id: 7, name: 'Kitchen' } } };
      const child = { id: '2', label: 'Child', data: { id: 2, name: 'Child' } };
      const matches = search === 'chi' ? [child] : search === 'both' ? [root, child] : [];
      body = { data: search !== null ? matches : parent === null ? [root] : parent === '1' ? [child] : [] };
    } else body = { content: [], total: 0, page: 1, pageSize: 50, totalPages: 1 };
    return { ok: status < 300, status, statusText: 'x', headers: { get: () => 'application/json' }, json: async () => body } as unknown as Response;
  });
  return { calls, client: new DynamiaClient({ baseUrl: 'https://app.test', fetch: fetch as never }) };
}

registerBuiltinCrudActions();

async function open(client: DynamiaClient) {
  let page!: ReturnType<typeof useCrudPage>;
  mount(defineComponent({
    setup() {
      page = useCrudPage({ node, client });
      return () => h('div');
    },
  }));
  await flushPromises();
  const view = page.view.value!;
  return { view, crud: mount(Crud, { props: { view, client }, attachTo: document.body }) };
}

const treeViews = [
  { view: 'crud', beanClass: 'Line', fields: [], params: { dataSetView: 'tree', parentName: 'parentLine' } },
  { view: 'form', beanClass: 'Line', fields: [{ name: 'title' }], params: {} },
];
const items = (crud: ReturnType<typeof mount>) => crud.findAll('[role="treeitem"]');
const gridViews = [
  treeViews[0],
  {
    view: 'tree', beanClass: 'Line', params: {}, fields: [
      { name: 'name', label: 'Line', params: { header: { width: '350px' } } },
      { name: 'active', label: 'Active', fieldClass: 'java.lang.Boolean' },
      { name: 'tax', label: 'Tax', params: { converter: 'converters.CurrencySimple', header: { align: 'right' } } },
      { name: 'printer', label: 'Printer' },
      { name: 'hidden', visible: false },
    ],
  },
  treeViews[1],
];
const rows = (crud: ReturnType<typeof mount>) => crud.findAll('tbody [role="row"]');
const find = async (view: Awaited<ReturnType<typeof open>>['view'], text: string) => {
  await ClientActionRegistry.resolve({ id: 'FindAction', name: 'Find' } as never)!
    .execute({ request: { data: text }, view } as never);
  await flushPromises();
};
const press = async (crud: ReturnType<typeof mount>, index: number, key: string) => {
  await items(crud)[index]!.trigger('keydown', { key });
  await flushPromises();
};

describe('tree CrudPage', () => {
  it('reads branches on demand and keeps them open when it reloads', async () => {
    const { client, calls } = server(treeViews);
    const { view, crud } = await open(client);

    expect(items(crud).map(i => i.text())).toEqual([expect.stringContaining('Root')]);
    await press(crud, 0, 'ArrowRight');
    expect(items(crud)).toHaveLength(2);
    expect(items(crud)[1]!.attributes('aria-level')).toBe('2');

    calls.length = 0;
    await view.dataSetView.load();
    await flushPromises();
    expect(calls.map(c => c.url.searchParams.get('parent'))).toEqual([null, '1']);
    expect(items(crud)).toHaveLength(2);
    crud.unmount();
  });

  it('moves with the arrows and opens with Enter', async () => {
    const { client } = server(treeViews);
    const { view, crud } = await open(client);
    await press(crud, 0, 'ArrowRight');

    await press(crud, 0, 'ArrowDown');
    expect(view.treeView!.selectedNode.value?.id).toBe('2');
    await press(crud, 1, 'ArrowLeft');
    expect(view.treeView!.selectedNode.value?.id).toBe('1');
    await press(crud, 0, 'ArrowLeft');
    expect(items(crud)).toHaveLength(1);
    await press(crud, 0, 'Enter');
    expect(view.mode.value).toBe('edit');
    crud.unmount();
  });

  it('creates a child of the selected node', async () => {
    const { client, calls } = server(treeViews);
    const { view, crud } = await open(client);
    await items(crud)[0]!.find('.dynamia-tree-item-row').trigger('click');
    await flushPromises();

    await crud.get('.dynamia-crud-new-child').trigger('click');
    view.formView.setFieldValue('title', 'New line');
    await view.save();
    await flushPromises();

    const post = calls.find(c => c.method === 'POST')!;
    expect(post.url.pathname).toBe('/api/store/lines');
    expect(post.url.searchParams.get('parent')).toBe('1');
    expect(post.body).toMatchObject({ title: 'New line', parentLine: { id: 1 } });
    expect(view.treeView!.expandedIds.value.has('1')).toBe(true);
    crud.unmount();
  });
});

describe('tree grid', () => {
  it('draws the columns of the tree view, indented by level, with the actions in the row', async () => {
    const { client } = server(gridViews);
    const { crud } = await open(client);

    expect(crud.find('[role="treegrid"]').exists()).toBe(true);
    expect(crud.findAll('[role="columnheader"]').map(h => h.text()).slice(0, 4)).toEqual(['Line', 'Active', 'Tax', 'Printer']);
    expect(crud.findAll('[role="columnheader"]')[0]!.attributes('style')).toContain('width: 350px');
    const cells = rows(crud)[0]!.findAll('[role="gridcell"]');
    expect(cells[0]!.text()).toContain('Root');
    await vi.waitFor(() => expect(cells[1]!.find('input[type="checkbox"]').exists()).toBe(true));
    expect(cells[2]!.text()).toBe(new Intl.NumberFormat().format(1500));
    expect(cells[2]!.attributes('style')).toContain('text-align: right');
    expect(cells[3]!.text()).toBe('Kitchen');
    expect(cells.at(-1)!.find('.dynamia-tree-actions button').exists()).toBe(true);

    await rows(crud)[0]!.trigger('keydown', { key: 'ArrowRight' });
    await flushPromises();
    expect(rows(crud)[1]!.attributes('aria-level')).toBe('2');
    const indent = rows(crud)[1]!.findAll('.dynamia-tree-indent');
    expect(indent).toHaveLength(1);
    expect(indent[0]!.attributes('style')).toContain('--dynamia-tree-indent');
    crud.unmount();
  });

  it('shows the matches and brings the expanded tree back when the search is cleared', async () => {
    const { client, calls } = server(gridViews);
    const { view, crud } = await open(client);
    await rows(crud)[0]!.trigger('keydown', { key: 'ArrowRight' });
    await flushPromises();

    calls.length = 0;
    await find(view, 'chi');
    expect(calls.map(c => c.url.searchParams.get('_q'))).toEqual(['chi']);
    expect(rows(crud)).toHaveLength(1);
    expect(rows(crud)[0]!.text()).toContain('Child');
    expect(rows(crud)[0]!.attributes('aria-level')).toBe('1');

    await find(view, 'nothing');
    expect(rows(crud)).toHaveLength(0);
    expect(crud.find('.dynamia-tree-empty').text()).toBe('No records found');

    calls.length = 0;
    await find(view, '');
    expect(calls.map(c => c.url.searchParams.get('parent'))).toEqual([null, '1']);
    expect(rows(crud)).toHaveLength(2);
    crud.unmount();
  });

  it('moves a match under its parent when the parent is expanded', async () => {
    const { client } = server(gridViews);
    const { view, crud } = await open(client);

    await find(view, 'both');
    expect(rows(crud)).toHaveLength(2);
    await rows(crud)[0]!.trigger('keydown', { key: 'ArrowRight' });
    await flushPromises();
    expect(rows(crud).map(r => r.attributes('aria-level'))).toEqual(['1', '2']);
    crud.unmount();
  });
});

describe('filters and options of the page', () => {
  it('starts the list with the filters and fills the fields with the options', async () => {
    const { client, calls } = server([
      { view: 'table', beanClass: 'Line', fields: [{ name: 'active', fieldClass: 'java.lang.Boolean' }], params: {} },
      { view: 'form', beanClass: 'Line', fields: [{ name: 'kind', component: 'combobox' }], params: {} },
    ], { filters: { active: true }, options: { kind: [{ value: 'a', label: 'Letter A' }] } });
    const { view, crud } = await open(client);

    const lists = calls.filter(c => c.url.pathname.startsWith('/api/store/lines') && !c.url.pathname.endsWith('/_context'));
    expect(lists).toHaveLength(1);
    expect(lists[0]!.body).toMatchObject({ filters: [{ field: 'active', op: 'eq', value: true }] });
    expect(view.formView.descriptor.fields[0]!.params?.['options']).toEqual([{ value: 'a', label: 'Letter A' }]);
    view.startCreate();
    await vi.waitFor(() => expect(crud.text()).toContain('Letter A'));

    await view.tableView!.setFilters({});
    expect(calls.at(-1)!.method).toBe('GET');
    crud.unmount();
  });
});
