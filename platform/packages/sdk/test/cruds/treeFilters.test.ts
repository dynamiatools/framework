import { describe, expect, it } from 'vitest';
import { makeClient, mockFetch } from '../helpers.js';

describe('tree with the advanced search', () => {
  it('sends the filters as a QuerySpec in the query string, and nothing without them', async () => {
    const fetch = mockFetch(200, { data: [], response: 'OK' });
    const api = makeClient(fetch).crud('store/lines');

    await api.tree(undefined, { search: 'a', filters: [{ field: 'active', op: 'eq', value: true }] });
    await api.tree(undefined, { filters: [] });

    const url = new URL(String(fetch.mock.calls[0]![0]));
    expect(url.pathname).toBe('/api/store/lines/_tree');
    expect(url.searchParams.get('_q')).toBe('a');
    expect(JSON.parse(url.searchParams.get('_filters')!)).toEqual({ filters: [{ field: 'active', op: 'eq', value: true }] });
    expect(String(fetch.mock.calls[1]![0])).not.toContain('_filters');
  });
});
