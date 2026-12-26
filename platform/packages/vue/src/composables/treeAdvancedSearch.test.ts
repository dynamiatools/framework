// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import FiltersPanel from '../components/filters/FiltersPanel.vue';
import Tree from '../components/Tree.vue';
import { columnAttrs } from '../components/columnAttrs.js';
import { VueCrudView } from '../views/VueCrudView.js';

const descriptor = {
  view: 'tree', beanClass: 'Line', params: {},
  fields: [
    { name: 'name', label: 'Name', fieldClass: 'java.lang.String' },
    { name: 'active', label: 'Active', fieldClass: 'boolean' },
  ],
} as unknown as ViewDescriptor;

async function open() {
  const view = new VueCrudView({ view: 'crud', beanClass: 'Line', fields: [], params: { dataSetView: 'tree' } } as unknown as ViewDescriptor,
    null, descriptor, descriptor);
  await view.initialize();
  const tree = view.treeView!;
  const loader = vi.fn(async (parent?: string) => parent
    ? [{ id: '2', label: 'Child', data: { name: 'Child', active: false } }]
    : [{ id: '1', label: 'Root', data: { name: 'Root', active: true } }]);
  tree.setBranchLoader(loader);
  await tree.load();
  return { view, tree, loader };
}

describe('advanced search of a tree', () => {
  it('shows the matches closed, combined with the text, and goes back to the tree when cleared', async () => {
    const { tree, loader } = await open();
    tree.expand(tree.nodes.value[0]!);
    await flushPromises();

    await tree.search('ro');
    await tree.setFilters({ active: { op: 'eq', value: 'true' }, name: '' });
    expect(loader).toHaveBeenLastCalledWith(undefined, 'ro', { active: { op: 'eq', value: 'true' } });
    expect(tree.expandedIds.value.size).toBe(0);

    await tree.search('');
    expect(loader).toHaveBeenLastCalledWith(undefined, '', { active: { op: 'eq', value: 'true' } });

    loader.mockClear();
    await tree.setFilters({});
    expect(loader.mock.calls[0]).toEqual([]);
    expect([...tree.expandedIds.value]).toEqual(['1']);
  });

  it('draws the panel with the columns of the tree and searches with them', async () => {
    const { view, tree } = await open();
    const applied = vi.spyOn(tree, 'setFilters').mockResolvedValue(undefined);
    const wrapper = mount(defineComponent({ setup: () => () => h(FiltersPanel, { view }) }));
    await vi.waitFor(async () => {
      await flushPromises();
      expect(wrapper.find('[data-filter="name"] input').exists()).toBe(true);
    });

    expect(wrapper.findAll('[data-filter]').map(f => f.attributes('data-filter'))).toEqual(['name', 'active']);
    await wrapper.get('[data-filter="active"] select').setValue('false');
    await wrapper.get('form').trigger('submit');

    expect(applied).toHaveBeenCalledWith({ active: { op: 'eq', value: 'false' } });
  });

  it('centres booleans and pictures unless the column declares otherwise, not their headers', async () => {
    const field = (more: Record<string, unknown>) => ({ name: 'f', ...more }) as never;
    expect(columnAttrs(field({ fieldClass: 'boolean' }), 'cell').style).toBe('text-align: center');
    expect(columnAttrs(field({ component: 'entityfileImage' }), 'cell').style).toBe('text-align: center');
    expect(columnAttrs(field({ fieldClass: 'boolean' }), 'header').style).toBeUndefined();
    expect(columnAttrs(field({ fieldClass: 'boolean', params: { header: { align: 'right' } } }), 'cell').style).toBe('text-align: right');
    expect(columnAttrs(field({ fieldClass: 'java.lang.String' }), 'cell').style).toBeUndefined();

    const { tree } = await open();
    const wrapper = mount(Tree, { props: { view: tree } });
    await flushPromises();
    expect(wrapper.findAll('tbody tr')[0]!.findAll('td')[1]!.attributes('style')).toContain('text-align: center');
  });
});
