// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import ChoiceHost from './ChoiceHost.vue';
import { useChoice } from '../composables/useChoice.js';
import { choiceManager } from '../actions/ChoiceManager.js';

const options = [{ key: 'a', label: 'Alpha' }, { key: 'b', label: 'Beta' }];
let host: VueWrapper;

const open = () => (host = mount(ChoiceHost, { attachTo: document.body }));
const find = <T extends HTMLElement = HTMLElement>(selector: string) => document.querySelector<T>(selector);
const inputs = () => [...document.querySelectorAll<HTMLInputElement>('.dynamia-choice-option input')];
const labels = () => [...document.querySelectorAll('.dynamia-choice-option')].map(e => e.textContent?.trim());
const click = async (element: HTMLElement) => {
  element.click();
  await flushPromises();
};
const type = async (text: string) => {
  const box = find<HTMLInputElement>('.dynamia-choice-search')!;
  box.value = text;
  box.dispatchEvent(new Event('input'));
  await vi.advanceTimersByTimeAsync(300);
};

afterEach(() => {
  const pending = choiceManager.current();
  if (pending) choiceManager.answer(pending.id, null);
  host.unmount();
  document.body.innerHTML = '';
  vi.useRealTimers();
});

describe('DynamiaChoiceHost', () => {
  it('answers one key, focusing a labelled dialog and giving the focus back', async () => {
    const button = document.body.appendChild(document.createElement('button'));
    button.focus();
    open();

    const answer = useChoice().choose({ title: 'Color', options });
    await flushPromises();

    expect(find('[role="dialog"]')!.getAttribute('aria-label')).toBe('Color');
    expect(find('[role="radiogroup"]')).not.toBeNull();
    expect(document.activeElement).toBe(inputs()[0]);
    expect(find<HTMLButtonElement>('.dynamia-choice-confirm')!.disabled).toBe(true);
    await click(inputs()[1]!);
    await click(find('.dynamia-choice-confirm')!);
    expect(await answer).toEqual(['b']);
    expect(document.activeElement).toBe(button);
  });

  it('answers several keys', async () => {
    open();
    const answer = useChoice().choose({ options, multiple: true });
    await flushPromises();

    await click(inputs()[0]!);
    await click(inputs()[1]!);
    await click(find('.dynamia-choice-confirm')!);

    expect(await answer).toEqual(['a', 'b']);
  });

  it('cancels with the button and with Escape', async () => {
    open();
    const first = useChoice().choose({ options });
    const second = useChoice().choose({ options });
    await flushPromises();

    await click(find('.dynamia-choice-cancel')!);
    inputs()[0]!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

    expect(await first).toBeNull();
    expect(await second).toBeNull();
  });

  it('debounces a lookup and ignores a stale answer', async () => {
    vi.useFakeTimers();
    open();
    const pending = new Map<string, (found: typeof options) => void>();
    const search = vi.fn((query: string) => new Promise<typeof options>(resolve => pending.set(query, resolve)));
    const answer = useChoice().pickEntity({ search });
    await flushPromises();

    await type('al');
    await type('be');
    pending.get('be')!([options[1]!]);
    pending.get('al')!([options[0]!]);
    pending.get('')!(options);
    await flushPromises();

    expect(search.mock.calls.map(c => c[0])).toEqual(['', 'al', 'be']);
    expect(labels()).toEqual(['Beta']);
    await click(inputs()[0]!);
    await click(find('.dynamia-choice-confirm')!);
    expect(await answer).toEqual(['b']);
  });

  it('shows the error of a lookup', async () => {
    open();
    void useChoice().pickEntity({ search: async () => { throw new Error('Lookup failed'); } });
    await flushPromises();

    expect(find('[role="alert"]')!.textContent).toBe('Lookup failed');
    expect(inputs()).toEqual([]);
  });
});
