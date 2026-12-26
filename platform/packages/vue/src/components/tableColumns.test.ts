// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import Crud from './Crud.vue';
import Table from './Table.vue';
import { columnAttrs } from './columnAttrs.js';
import { VueCrudView } from '../views/VueCrudView.js';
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

  it('sizes the columns by content unless the table descriptor declares otherwise', async () => {
    const classes = async (params: Record<string, unknown>) => {
      const table = { ...descriptor, params } as unknown as ViewDescriptor;
      const crud = { view: 'crud', beanClass: 'Payment', fields: [], params: {} } as unknown as ViewDescriptor;
      const view = new VueCrudView(crud, null, table, table);
      await view.initialize();
      return mount(Crud, { props: { view } }).get('.dynamia-table').classes();
    };
    expect(await classes({})).toContain('dynamia-sized-by-content');
    expect(await classes({ sizedByContent: false })).not.toContain('dynamia-sized-by-content');
  });

  it('keeps a width in pixels fixed and lets a percentage grow', () => {
    const style = (width: string) => columnAttrs({ name: 'f', params: { header: { width } } } as never, 'cell').style;
    expect(style('100px')).toContain('max-width: 100px');
    expect(style('100')).toContain('max-width: 100px');
    expect(style('30%')).toBeUndefined();
  });

  it('lets the clicks on a read-only checkbox reach its row', async () => {
    const view = new VueTableView({ ...descriptor, fields: [{ name: 'active', label: 'Active', component: 'checkbox' }] } as unknown as ViewDescriptor);
    await view.initialize();
    view.setLoader(async () => ({ rows: [{ active: true }], pagination: null }));
    await view.load();
    const wrapper = mount(Table, { props: { view } });
    await flushPromises();
    // The field components load lazily
    await vi.waitFor(() => wrapper.get('td input[type=checkbox]'));
    expect(wrapper.get('td input[type=checkbox]').attributes('style')).toContain('pointer-events: none');
  });
});
