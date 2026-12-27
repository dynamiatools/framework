// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import { DynamiaClient } from '@dynamia-tools/sdk';
import type { ActionMetadata, NavigationNode } from '@dynamia-tools/sdk';
import { registerBuiltinCrudActions, toastManager } from '@dynamia-tools/ui-core';
import { useCrudPage, type UseCrudPageOptions } from './useCrudPage.js';
import Actions from '../components/Actions.vue';
import { mergePageActions } from '../actions/pageActions.js';
import { useConfirm } from './useConfirm.js';
import { useChoice } from './useChoice.js';

registerBuiltinCrudActions();

const node = { id: 'books', name: 'Books', type: 'CrudPage', internalPath: 'library/books' } as NavigationNode;
const action = (id: string, extra: Partial<ActionMetadata> = {}) =>
  ({ id, name: id, type: 'CrudAction', ...extra }) as ActionMetadata;
const entityActions = [action('NewAction'), action('DeleteAction'), action('approve')];
const pageActions = [action('new'), action('approve', { name: 'Approve' })];

type Reply = [status: number, body: unknown];

/** A server with one book; `page` answers the page endpoints (list and execution). */
function server(page: (method: string, call: number) => Reply) {
  const calls: { method: string; url: string; body?: string }[] = [];
  let pageCalls = 0;
  const fetch = vi.fn(async (url: string, init: RequestInit) => {
    calls.push({ method: init.method ?? 'GET', url, ...(typeof init.body === 'string' ? { body: init.body } : {}) });
    const path = new URL(url).pathname;
    let [status, body]: Reply = [200, {}];
    if (path.includes('/pages/actions')) [status, body] = page(init.method ?? 'GET', pageCalls++);
    else if (path.endsWith('/by-path')) body = { id: 'Book', name: 'Book', actions: entityActions };
    else if (path.includes('/jobs/')) body = { id: 'j1', title: 'Importing', state: 'DONE', current: 1, max: 1 };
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

  it('resumes a CHOICE step on the page endpoint with the keys chosen and reloads once', async () => {
    const { client, calls } = server((method, call) => {
      if (method === 'GET') return [200, pageActions];
      return [200, call === 1
        ? { flow: { type: 'CHOICE', flowId: 'f', resumeToken: 't', data: { options: [{ key: 'a', label: 'A' }], multiple: false } } }
        : { status: 'SUCCESS', params: { refresh: true }, flow: { type: 'DONE' } }];
    });
    const page = await open(client);
    const before = calls.length;
    const { current, answer } = useChoice();

    await run(client, page, 'approve');
    answer(current.value!.id, ['a']);
    await flushPromises();

    const after = calls.slice(before);
    const posts = after.filter(c => c.method === 'POST');
    expect(posts.map(c => c.url)).toEqual(
      Array(2).fill('https://app.test/apps/api/metadata/pages/actions/approve?page=library%2Fbooks'));
    expect(JSON.parse(posts[1]!.body!)).toMatchObject({ flowId: 'f', resumeToken: 't', data: ['a'] });
    expect(after.filter(c => c.method === 'GET')).toHaveLength(1);
  });

  it('reloads once when an action that is not of the page asks for it', async () => {
    const { client, calls } = server(() => [404, {}]);
    const page = await open(client);
    const before = calls.length;
    const { client: flow } = server(() => [200, {}]);
    const execute = vi.spyOn(flow.actions, 'execute').mockResolvedValue({ params: { refresh: true } } as never);

    await run(flow, page, 'approve');
    await flushPromises();

    expect(execute).toHaveBeenCalledOnce();
    expect(calls.slice(before).filter(c => c.method === 'GET')).toHaveLength(1);
  });

  it('shows the progress of a task in a toast and removes it at the end', async () => {
    const { client } = server((method, call) => {
      if (method === 'GET') return [200, pageActions];
      return [200, call === 1
        ? { flow: { type: 'PROGRESS', flowId: 'f', data: { jobId: 'j1' } } }
        : { status: 'SUCCESS', flow: { type: 'DONE' } }];
    });
    const running = { id: 'j1', title: 'Importing', state: 'RUNNING' as const, current: 1, max: 4 };
    vi.spyOn(client.jobs, 'status').mockResolvedValueOnce(running).mockResolvedValue({ ...running, state: 'DONE' });
    const page = await open(client);
    const show = vi.spyOn(toastManager, 'show');
    vi.useFakeTimers();

    await run(client, page, 'approve');
    await vi.advanceTimersByTimeAsync(1000);
    vi.useRealTimers();
    await flushPromises();

    expect(show).toHaveBeenCalledWith({ message: 'Importing 25%', title: 'Importing', duration: 0 });
    expect(toastManager.list()).toEqual([]);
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
