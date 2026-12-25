// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import type { DynamiaClient, ViewDescriptor } from '@dynamia-tools/sdk';
import { ViewRendererRegistry, ViewTypes, type ResolvedField } from '@dynamia-tools/ui-core';
import { DYNAMIA_CLIENT_KEY } from '../../composables/useDynamiaClient.js';
import { VueTableView } from '../../views/VueTableView.js';
import { isCellComponent, resolveFieldComponent } from './fieldComponents.js';
import EmbeddedViewer from './EmbeddedViewer.vue';
import Multipickerbox from './Multipickerbox.vue';
import ProviderMultiPickerbox from './ProviderMultiPickerbox.vue';
import ProviderPickerbox from './ProviderPickerbox.vue';
import Timebox from './Timebox.vue';

function field(params: Record<string, unknown> = {}, over: Partial<ResolvedField> = {}): ResolvedField {
  return { name: 'provider', resolvedLabel: 'Provider', resolvedRequired: false, params, ...over } as ResolvedField;
}

const findProviders = vi.fn();
const client = { metadata: { findProviders } } as unknown as DynamiaClient;
const global = { provide: { [DYNAMIA_CLIENT_KEY as symbol]: client } };

beforeEach(() => {
  findProviders.mockReset().mockResolvedValue([{ id: 'a', name: 'Alpha', icon: 'fa fa-a' }, { id: 'b', name: 'Beta' }]);
});

describe('new field components', () => {
  it('are built in and never drawn in a table cell', () => {
    for (const name of ['providerpickerbox', 'providermultipickerbox', 'multipickerbox', 'viewer', 'timebox']) {
      expect(resolveFieldComponent(field({}, { resolvedComponent: name }))).not.toBeNull();
      expect(isCellComponent(field({}, { component: name, resolvedComponent: name }))).toBe(false);
    }
  });
});

describe('ProviderPickerbox', () => {
  const props = { field: field({ className: 'x.Gateway' }) };

  it('asks for the declared type and field, and emits the chosen id', async () => {
    const wrapper = mount(ProviderPickerbox, { props: { ...props, modelValue: 'a' }, global });
    await flushPromises();
    expect(findProviders).toHaveBeenCalledWith('x.Gateway', 'provider');
    const select = wrapper.get('select');
    expect(select.attributes('id')).toBe('provider');
    expect((select.element as HTMLSelectElement).value).toBe('a');
    expect(wrapper.get('.dynamia-provider-picker-icon').classes()).toContain('fa-a');
    await select.setValue('b');
    await select.setValue('');
    expect(wrapper.emitted('update:modelValue')).toEqual([['b'], [null]]);
  });

  it('keeps the stored id and reports the error when the server refuses', async () => {
    findProviders.mockRejectedValue(new Error('Not Found'));
    const wrapper = mount(ProviderPickerbox, { props: { ...props, modelValue: 'old' }, global });
    await flushPromises();
    expect(wrapper.get('[role="alert"]').text()).toBe('Not Found');
    expect((wrapper.get('select').element as HTMLSelectElement).value).toBe('old');
  });

  it('is disabled when read only', async () => {
    const wrapper = mount(ProviderPickerbox, { props: { ...props, readOnly: true }, global });
    await flushPromises();
    expect(wrapper.get('select').attributes('disabled')).toBeDefined();
  });
});

describe('ProviderMultiPickerbox', () => {
  it('checks the stored ids and emits them comma separated', async () => {
    const wrapper = mount(ProviderMultiPickerbox, {
      props: { field: field({ className: 'x.Gateway' }), modelValue: 'b' }, global,
    });
    await flushPromises();
    expect(wrapper.get('[role="group"]').attributes('aria-label')).toBe('Provider');
    const [a, b] = wrapper.findAll('input');
    expect((b!.element as HTMLInputElement).checked).toBe(true);
    await a!.setValue(true);
    expect(wrapper.emitted('update:modelValue')).toEqual([['a,b']]);
  });
});

describe('Multipickerbox', () => {
  it('offers the declared options and keeps unknown selected values', async () => {
    const wrapper = mount(Multipickerbox, { props: { field: field({ options: ['x', 'y'] }), modelValue: 'z' } });
    const boxes = wrapper.findAll('input');
    expect(boxes).toHaveLength(3);
    await boxes[2]!.setValue(false);
    expect(wrapper.emitted('update:modelValue')).toEqual([[null]]);
  });

  it('edits the text itself without declared options', async () => {
    const wrapper = mount(Multipickerbox, { props: { field: field(), modelValue: 'a,b' } });
    const input = wrapper.get('input');
    expect((input.element as HTMLInputElement).value).toBe('a,b');
    await input.setValue('a');
    expect(wrapper.emitted('update:modelValue')).toEqual([['a']]);
  });
});

describe('Timebox', () => {
  it('shows hours and minutes of a time and emits the new one', async () => {
    const wrapper = mount(Timebox, { props: { field: field(), modelValue: '14:30:15' } });
    const input = wrapper.get('input');
    expect((input.element as HTMLInputElement).value).toBe('14:30');
    await input.setValue('08:05');
    expect(wrapper.emitted('update:modelValue')).toEqual([['08:05']]);
  });
});

describe('EmbeddedViewer', () => {
  const descriptor: ViewDescriptor = { id: 'LineTable', beanClass: 'Line', view: 'table', params: {}, fields: [] };
  const getView = vi.fn().mockResolvedValue(descriptor);
  const getEntityView = vi.fn().mockResolvedValue(descriptor);
  const provide = { [DYNAMIA_CLIENT_KEY as symbol]: { metadata: { getView, getEntityView, getEntities: vi.fn().mockResolvedValue({ entities: [] }) } } };
  const Rows = defineComponent({
    props: { view: { type: Object, required: true } },
    setup: (props) => () => h('div', { 'data-testid': 'rows' }, String((props.view as VueTableView).rows.value.length)),
  });

  beforeEach(() => {
    ViewRendererRegistry.registerViewFactory(ViewTypes.Table, (d, m) => new VueTableView(d, m));
    ViewRendererRegistry.register(ViewTypes.Table, { render: () => Rows } as never);
  });
  afterEach(() => ViewRendererRegistry.clear());

  it('shows the rows of the value with the declared descriptor and never emits', async () => {
    const wrapper = mount(EmbeddedViewer, {
      props: { field: field({ descriptorId: 'LineTable' }), modelValue: [{}, {}] }, global: { provide },
    });
    await vi.waitFor(() => expect(wrapper.find('[data-testid="rows"]').text()).toBe('2'));
    expect(getView).toHaveBeenCalledWith('LineTable');
    expect(wrapper.emitted('update:modelValue')).toBeUndefined();
  });

  it('asks for the entity by its simple name', async () => {
    mount(EmbeddedViewer, { props: { field: field({ beanClass: 'com.acme.Line' }) }, global: { provide } });
    await vi.waitFor(() => expect(getEntityView).toHaveBeenCalledWith('Line', 'table'));
  });

  it('lists the names when the field declares no view', () => {
    const wrapper = mount(EmbeddedViewer, { props: { field: field({ auto: true }), modelValue: [{ name: 'One' }] } });
    expect(wrapper.text()).toBe('One');
  });
});
