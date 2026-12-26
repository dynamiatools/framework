// @vitest-environment happy-dom
import { describe, expect, it } from 'vitest';
import { mount } from '@vue/test-utils';
import type { ResolvedField } from '@dynamia-tools/ui-core';
import Intbox from './Intbox.vue';

const field = (fieldClass: string) => ({ name: 'code', fieldClass }) as ResolvedField;

describe('Intbox', () => {
  it('keeps the digits of a String property as text', async () => {
    const wrapper = mount(Intbox, { props: { field: field('java.lang.String'), modelValue: null } });
    const input = wrapper.find('input');
    expect(input.element.value).toBe('');

    await input.setValue('00a12');

    expect(input.element.value).toBe('0012');
    expect(wrapper.emitted('update:modelValue')).toEqual([['0012']]);
  });

  it('emits a number for a numeric property and shows 0 for null', async () => {
    const wrapper = mount(Intbox, { props: { field: field('java.lang.Integer'), modelValue: null } });
    const input = wrapper.find('input');
    expect(input.element.value).toBe('0');

    await input.setValue('12');

    expect(wrapper.emitted('update:modelValue')).toEqual([[12]]);
  });
});
