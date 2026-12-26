import { describe, expect, it } from 'vitest';
import { toQuerySpec } from './crudQuery.js';

describe('filters of the advanced search', () => {
  it('keeps their operator, together with the page and the free text of the list', () => {
    const spec = toQuerySpec({ page: 2, size: 15, q: 'ana', total: { op: 'between', value: ['10', null] } }, () => undefined);

    expect(spec?.filters).toEqual([{ field: 'total', op: 'between', value: ['10', null] }]);
    expect(spec).toMatchObject({ search: 'ana', page: 2, size: 15 });
  });
});
