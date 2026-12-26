import { describe, expect, it } from 'vitest';
import { TableView } from '../../src/view/TableView.js';

describe('TableView.load', () => {
  it('goes to the page asked for, not back to the current one, and keeps the footer totals', async () => {
    const asked: unknown[] = [];
    const view = new TableView({ id: 't', beanClass: 'x', view: 'table', fields: [], params: {} });
    view.setLoader(async params => {
      asked.push(params['page']);
      return { rows: [], pagination: { page: Number(params['page'] ?? 1), pageSize: 10, totalSize: 30, pagesNumber: 3, firstResult: 0 }, totals: { total: 9 } };
    });
    await view.load({ page: 1 });
    await view.load({ page: 3 });

    expect(asked).toEqual([1, 3]);
    expect(view.getTotals()).toEqual({ total: 9 });
  });
});
