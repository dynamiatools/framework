import { describe, it, expect } from 'vitest';
import { mockFetch, makeClient } from '../helpers.js';

describe('ActionsApi', () => {
  it('executeGlobal() calls POST /apps/api/metadata/actions/{action}', async () => {
    const fetchMock = mockFetch(200, { data: null, status: 'SUCCESS', statusCode: 200 });
    const client = makeClient(fetchMock);
    await client.actions.executeGlobal('sendEmail', { params: { to: 'a@b.com' } });
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toContain('/apps/api/metadata/actions/sendEmail');
    expect(init.method).toBe('POST');
  });

  it('listPage() sends the page as an encoded query parameter', async () => {
    const fetchMock = mockFetch(200, [{ id: 'approve', name: 'Approve' }]);
    const actions = await makeClient(fetchMock).actions.listPage('library/my books&x');
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(new URL(url).pathname).toBe('/apps/api/metadata/pages/actions');
    expect(new URL(url).searchParams.get('page')).toBe('library/my books&x');
    expect(init.method).toBe('GET');
    expect(actions).toHaveLength(1);
  });

  it('execute() with a page uses the page endpoint and keeps the page out of the body', async () => {
    const fetchMock = mockFetch(200, { status: 'SUCCESS', statusCode: 200 });
    await makeClient(fetchMock).actions.execute(
      { id: 'approve', name: 'Approve', type: 'CrudAction' },
      { dataId: '1' },
      { page: 'library/books', className: 'Book' },
    );
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('https://app.example.com/apps/api/metadata/pages/actions/approve?page=library%2Fbooks');
    expect(JSON.parse(init.body as string)).toEqual({ dataId: '1' });
  });

  it.each([403, 404, 409, 422])('a %i of the page endpoint is a DynamiaApiError with the server message', async (status) => {
    const client = makeClient(mockFetch(status, { message: 'Nope' }));
    await expect(client.actions.executePage('library/books', 'approve'))
      .rejects.toMatchObject({ name: 'DynamiaApiError', status, message: 'Nope' });
  });

  it('execute() uses the global endpoint for plain Action metadata', async () => {
    const fetchMock = mockFetch(200, { data: null, status: 'SUCCESS', statusCode: 200 });
    const client = makeClient(fetchMock);

    await client.actions.execute({
      id: 'ExportDataAction',
      name: 'Export',
      type: 'Action',
    });

    const [url] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toContain('/apps/api/metadata/actions/ExportDataAction');
  });

  it('execute() uses the entity endpoint for CrudAction metadata', async () => {
    const fetchMock = mockFetch(200, { data: null, status: 'SUCCESS', statusCode: 200 });
    const client = makeClient(fetchMock);

    await client.actions.execute(
      {
        id: 'SaveAction',
        name: 'Save',
        type: 'CrudAction',
        applicableClasses: ['mybookstore.domain.Book'],
        applicableStates: ['CREATE', 'UPDATE'],
      },
      { dataType: 'mybookstore.domain.Book', data: { id: 1, name: 'Clean Code' } },
    );

    const [url] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toContain('/apps/api/metadata/entities/mybookstore.domain.Book/action/SaveAction');
  });

  it('execute() throws when entity-scoped metadata has no resolvable class name', async () => {
    const fetchMock = mockFetch(200, { data: null, status: 'SUCCESS', statusCode: 200 });
    const client = makeClient(fetchMock);

    await expect(async () => {
      await client.actions.execute({
        id: 'DeleteAction',
        name: 'Delete',
        type: 'CrudAction',
        applicableClasses: ['mybookstore.domain.Book', 'mybookstore.domain.Author'],
        applicableStates: ['READ'],
      });
    }).rejects.toThrow(/requires an entity class name/i);
  });
});
