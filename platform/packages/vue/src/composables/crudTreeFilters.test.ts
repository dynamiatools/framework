// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import { DynamiaClient } from '@dynamia-tools/sdk';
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
      body = { data: parent === null ? [{ id: '1', label: 'Root' }] : parent === '1' ? [{ id: '2', label: 'Child' }] : [] };
    } else body = { content: [], total: 0, page: 1, pageSize: 50, totalPages: 1 };
    return { ok: status < 300, status, statusText: 'x', headers: { get: () => 'application/json' }, json: async () => body } as unknown as Response;
  });
  return { calls, client: new DynamiaClient({ baseUrl: 'https://app.test', fetch: fetch as never }) };
}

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
