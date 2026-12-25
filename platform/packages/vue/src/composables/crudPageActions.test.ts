// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import { DynamiaClient } from '@dynamia-tools/sdk';
import type { ActionMetadata, NavigationNode } from '@dynamia-tools/sdk';
import { registerBuiltinCrudActions } from '@dynamia-tools/ui-core';
import { useCrudPage, type UseCrudPageOptions } from './useCrudPage.js';
import Actions from '../components/Actions.vue';
import { mergePageActions } from '../actions/pageActions.js';
import { useConfirm } from './useConfirm.js';

registerBuiltinCrudActions();

const node = { id: 'books', name: 'Books', type: 'CrudPage', internalPath: 'library/books' } as NavigationNode;
const action = (id: string, extra: Partial<ActionMetadata> = {}) =>
  ({ id, name: id, type: 'CrudAction', ...extra }) as ActionMetadata;
const entityActions = [action('NewAction'), action('DeleteAction'), action('approve')];
const pageActions = [action('new'), action('approve', { name: 'Approve' })];

type Reply = [status: number, body: unknown];

/** A server with one book; `page` answers the page endpoints (list and execution). */
function server(page: (method: string, call: number) => Reply) {
  const calls: { method: string; url: string }[] = [];
  let pageCalls = 0;
  const fetch = vi.fn(async (url: string, init: RequestInit) => {
    calls.push({ method: init.method ?? 'GET', url });
    const path = new URL(url).pathname;
    let [status, body]: Reply = [200, {}];
    if (path.includes('/pages/actions')) [status, body] = page(init.method ?? 'GET', pageCalls++);
    else if (path.endsWith('/by-path')) body = { id: 'Book', name: 'Book', actions: entityActions };
    else if (path.includes('/views')) body = [{ view: 'table', beanClass: 'Book', fields: [{ name: 'title' }], params: {} }];
    else if (path.endsWith('/library/books')) body = { content: [{ id: 1, title: 'Dune' }], total: 1, page: 1, pageSize: 50, totalPages: 1 };
    return {
      ok: status < 300,
      status,
      statusText: 'x',
      headers: { get: () => 'application/json' },
      json: async () => body,
    } as unknown as Response;
  });
  return { calls, client: new DynamiaClient({ baseUrl: 'https://app.test', fetch: fetch as never }) };
}

async function open(client: DynamiaClient, extra: Partial<UseCrudPageOptions> = {}) {
  let page!: ReturnType<typeof useCrudPage>;
  mount(defineComponent({
    setup() {
      page = useCrudPage({ node, client, ...extra });
      return () => h('div');
    },
  }));
  await flushPromises();
  return page;
}

const ids = (actions?: ActionMetadata[]) => (actions ?? []).map(a => a.id);

async function run(client: DynamiaClient, page: Awaited<ReturnType<typeof open>>, id: string) {
  const view = page.view.value!;
  const toolbar = mount(Actions, {
    props: { actions: view.entityMetadata!.actions!.filter(a => a.id === id), view, client, autoExecute: true },
    global: { config: { errorHandler: () => {} } },
  });
  await toolbar.get('button').trigger('click');
  await flushPromises();
}

describe('actions of a CrudPage', () => {
  it('takes the server actions from the page, without repeating the built-in ones', async () => {
    const { client, calls } = server(() => [200, pageActions]);
    const page = await open(client);

    expect(ids(page.view.value?.entityMetadata?.actions)).toEqual(['NewAction', 'approve']);
    expect(calls.some(c => c.url.endsWith('/pages/actions?page=library%2Fbooks'))).toBe(true);
  });

  it('does not repeat a built-in action the server names differently', () => {
    const merged = mergePageActions([action('NewAction'), action('FindAction', { renderer: 'find' })],
      [action('create'), action('find'), action('DeleteAction')]);

    expect(ids(merged)).toEqual(['NewAction', 'FindAction', 'DeleteAction']);
  });

  it('keeps the entity metadata on a server without the page endpoint', async () => {
    const { client } = server(() => [404, {}]);
    const page = await open(client);

    expect(ids(page.view.value?.entityMetadata?.actions)).toEqual(['NewAction', 'DeleteAction', 'approve']);
    expect(page.view.value?.pageActions).toBeNull();
  });

  it('shows a 403 of the list', async () => {
    const { client } = server(() => [403, { message: 'Page not allowed' }]);
    const page = await open(client);

    expect(page.error.value).toContain('Page not allowed');
  });

  it('keeps both steps of a flow on the page endpoint, then reloads keeping the selection', async () => {
    const { client, calls } = server((method, call) => {
      if (method === 'GET') return [200, pageActions];
      return [200, call === 1
        ? { flow: { type: 'CONFIRM', flowId: 'f', resumeToken: 't', message: 'Sure?' } }
        : { status: 'SUCCESS', flow: { type: 'DONE' } }];
    });
    const page = await open(client);
    const table = page.view.value!.tableView!;
    table.selectRow(table.rows.value[0]);
    const { current, answer } = useConfirm();
    const before = calls.length;

    await run(client, page, 'approve');
    answer(current.value!.id, true);
    await flushPromises();

    const after = calls.slice(before);
    expect(after.filter(c => c.method === 'POST').map(c => c.url)).toEqual(
      Array(2).fill('https://app.test/apps/api/metadata/pages/actions/approve?page=library%2Fbooks'));
    expect(after.at(-1)?.method).toBe('GET');
    expect(table.selectedItem.value).toBe(table.rows.value[0]);
  });

  it('shows the message of a 403 to the user', async () => {
    const { client } = server(method => method === 'GET' ? [200, pageActions] : [403, { message: 'Not allowed' }]);
    const page = await open(client);

    await run(client, page, 'approve');

    expect(page.view.value?.errorMessage.value).toBe('Not allowed');
  });

  it('does not ask for page actions without server actions', async () => {
    const { client, calls } = server(() => [200, pageActions]);
    const page = await open(client, { useServerActions: false });

    expect(calls.some(c => c.url.includes('/pages/actions'))).toBe(false);
    expect(ids(page.view.value?.entityMetadata?.actions)).toEqual(['NewAction', 'DeleteAction']);
  });
});
