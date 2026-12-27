// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest';
import { defineComponent, h } from 'vue';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import ChoiceHost from './ChoiceHost.vue';
import FormDialogHost from './FormDialogHost.vue';
import { useChoice } from '../composables/useChoice.js';
import { useFormDialog } from '../composables/useFormDialog.js';
import { provideCrudOptions } from '../composables/useCrudOptions.js';
import { choiceManager } from '../actions/ChoiceManager.js';
import { VueFormView } from '../views/VueFormView.js';

let wrapper: VueWrapper;
const text = (selector: string) => document.querySelector(selector)?.textContent?.trim();

function open(host: typeof ChoiceHost) {
  wrapper = mount(defineComponent({
    setup() {
      provideCrudOptions({ labels: { ok: 'Accept', cancel: 'Dismiss', close: 'Exit', noResults: 'Nothing found', search: 'Find' } });
      return () => h(host);
    },
  }), { attachTo: document.body });
}

afterEach(() => {
  const pending = choiceManager.current();
  if (pending) choiceManager.answer(pending.id, null);
  wrapper.unmount();
  document.body.innerHTML = '';
});

describe('labels of the dialog hosts', () => {
  it('takes the texts of the choice dialog from the application, unless the question brings its own', async () => {
    open(ChoiceHost);
    void useChoice().pickEntity({ search: async () => [] });
    await flushPromises();

    expect([text('.dynamia-choice-confirm'), text('.dynamia-choice-cancel'), text('.dynamia-choice-empty')])
      .toEqual(['Accept', 'Dismiss', 'Nothing found']);
    expect(document.querySelector('.dynamia-choice-search')!.getAttribute('placeholder')).toBe('Find');

    choiceManager.answer(choiceManager.current()!.id, null);
    void useChoice().choose({ options: [], confirmLabel: 'Ya' });
    await flushPromises();
    expect(text('.dynamia-choice-confirm')).toBe('Ya');
  });

  it('takes the close button of a read only form from the application', async () => {
    open(FormDialogHost);
    const view = new VueFormView({ view: 'form', beanClass: 'Book', fields: [], params: {} } as unknown as ViewDescriptor);
    await view.initialize();

    const answer = useFormDialog().showForm({ view, readonly: true });
    await flushPromises();

    expect(text('.dynamia-form-actions button')).toBe('Exit');
    expect(document.querySelector('.dynamia-dialog-close')!.getAttribute('aria-label')).toBe('Exit');
    document.querySelector<HTMLElement>('.dynamia-form-actions button')!.click();
    await answer;
  });
});
