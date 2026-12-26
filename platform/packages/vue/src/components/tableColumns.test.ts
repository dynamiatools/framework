// @vitest-environment happy-dom
import { describe, expect, it } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import Table from './Table.vue';
import { VueTableView } from '../views/VueTableView.js';
import { provideCrudOptions } from '../composables/useCrudOptions.js';

const descriptor = {
  view: 'table', beanClass: 'Payment', params: {},
  fields: [
    { name: 'name', label: 'Name', params: { header: { width: '300px;' } } },
    {
      name: 'amount', label: 'Amount',
      params: { converter: 'converters.Currency', header: { align: 'right;' }, cell: { sclass: 'green' }, footer: { function: 'sum' } },
    },
  ],
} as unknown as ViewDescriptor;

describe('table columns', () => {
  it('aligns as the descriptor says and totals the whole query in the footer', async () => {
    const view = new VueTableView(descriptor);
    await view.initialize();
    view.setLoader(async () => ({
      rows: [{ name: 'A', amount: 1 }],
      pagination: { page: 1, pageSize: 1, totalSize: 3, pagesNumber: 3, firstResult: 0 },
      totals: { amount: 59400 },
    }));
    await view.load();
    const wrapper = mount(defineComponent({
      setup() {
        provideCrudOptions({ format: { locale: 'es-CO', currency: 'COP' } });
        return () => h(Table, { view });
      },
    }));
    await flushPromises();

    const headers = wrapper.findAll('th.dynamia-table-header');
    expect(headers[0]!.attributes('style')).toContain('width: 300px');
    expect(headers[1]!.attributes('style')).toContain('text-align: right');
    const cell = wrapper.findAll('td.dynamia-table-cell')[1]!;
    expect(cell.attributes('style')).toContain('text-align: right');
    expect(cell.classes()).toContain('green');
    const footer = wrapper.findAll('tfoot td')[1]!;
    expect(footer.text().replace(/\s/g, ' ')).toBe('$ 59.400,00');
    expect(footer.attributes('style')).toContain('text-align: right');
    expect(wrapper.get('.dynamia-table-total').text()).toBe('[ 1 - 1 / 3 ]');
  });
});
