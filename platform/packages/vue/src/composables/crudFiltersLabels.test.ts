// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { defineComponent, h, nextTick } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import { VueFiltersActionRenderer } from '../action-renderers/VueFiltersActionRenderer.js';
import FiltersPanel from '../components/filters/FiltersPanel.vue';
import { VueCrudView } from '../views/VueCrudView.js';
import { provideCrudOptions } from './useCrudOptions.js';

const column = (name: string, fieldClass: string, more: Record<string, unknown> = {}) => ({ name, label: name, fieldClass, ...more });

const table = {
  view: 'table', beanClass: 'Payment', params: { orderBy: 'id desc' },
  fields: [
    column('number', 'java.lang.String'),
    column('total', 'java.math.BigDecimal'),
    column('date', 'java.time.LocalDate'),
    column('paid', 'boolean'),
    column('status', 'demo.Status', { enum: true, params: { ENUM_CONSTANTS: ['OPEN', 'PAID'] } }),
    column('bank', 'demo.Bank', { entity: true, params: { entityAlias: 'bank' } }),
    column('secret', 'java.lang.String', { visible: false }),
  ],
} as unknown as ViewDescriptor;

async function open(filters: ViewDescriptor | null = null) {
  const view = new VueCrudView({ view: 'crud', beanClass: 'Payment', fields: [], params: {} } as unknown as ViewDescriptor,
    null, table, table);
  view.filtersDescriptor = filters;
  await view.initialize();
  const tableView = view.tableView!;
  const applied = vi.spyOn(tableView, 'setFilters').mockResolvedValue(undefined);
  const Host = defineComponent({
    setup() {
      provideCrudOptions({ labels: { filtersSearch: 'Buscar', filtersTitle: 'Busqueda', yes: 'Si' } });
      return () => h('div', [
        h(VueFiltersActionRenderer, { action: { id: 'FiltersAction', name: 'Filters' }, view }),
        view.filtersOpen.value ? h(FiltersPanel, { view }) : null,
      ]);
    },
  });
  const wrapper = mount(Host);
  await wrapper.get('button').trigger('click');
  // the inputs of the fields are components loaded lazily
  await vi.waitFor(async () => {
    await flushPromises();
    for (const field of wrapper.findAll('[data-filter]')) expect(field.find('input, select').exists()).toBe(true);
  });
  return { view, tableView, wrapper, applied };
}

describe('advanced search panel', () => {
  it('offers only the visible columns and sends each filter with its operator', async () => {
    const { wrapper, applied } = await open();
    expect(wrapper.findAll('[data-filter]').map(f => f.attributes('data-filter')))
      .toEqual(['number', 'total', 'date', 'paid', 'status', 'bank']);
    expect(wrapper.get('button[type="submit"]').text()).toBe('Buscar');

    await wrapper.get('[data-filter="number"] input').setValue('A-1');
    await wrapper.get('#dynamia-filter-total-from').setValue('10');
    await wrapper.get('[data-filter="paid"] select').setValue('true');
    await wrapper.get('[data-filter="status"] input[value="PAID"]').setValue(true);
    await wrapper.get('form').trigger('submit');
    await nextTick();

    expect(applied).toHaveBeenCalledWith({
      number: { op: 'like', value: 'A-1' },
      total: { op: 'between', value: ['10', null] },
      paid: { op: 'eq', value: 'true' },
      status: { op: 'in', value: ['PAID'] },
    });
  });

  it('follows the entityfilters descriptor, never beyond the columns of the table', async () => {
    const { wrapper } = await open({
      view: 'entityfilters', beanClass: 'Payment', params: {},
      fields: [{ name: 'status' }, { name: 'secret' }, { name: 'createdBy' }],
    } as unknown as ViewDescriptor);

    expect(wrapper.findAll('[data-filter]').map(f => f.attributes('data-filter'))).toEqual(['status']);
  });

  it('sends the default order only when it is a column', async () => {
    const { tableView } = await open();
    expect(tableView.sortField.value).toBeNull();
  });
});
