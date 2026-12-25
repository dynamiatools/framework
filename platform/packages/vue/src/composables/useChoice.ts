// useChoice: Vue-reactive adapter over the ChoiceManager singleton

import { onUnmounted, shallowRef } from 'vue';
import type { Ref } from 'vue';
import { choiceManager } from '../actions/ChoiceManager.js';
import type { ChoiceOptions, ChoiceRequest } from '../actions/ChoiceManager.js';

/** Return type of {@link useChoice}. */
export interface UseChoiceReturn {
  /** Reactive current choice request, or `null` when none is pending. */
  current: Ref<ChoiceRequest | null>;
  /** Ask the user to pick among options. Resolves to the keys picked, or `null` if cancelled. */
  choose: (options: ChoiceOptions) => Promise<string[] | null>;
  /** Ask the user to search a big catalog and pick one record. Resolves to `[key]`, or `null` if cancelled. */
  pickEntity: (options: ChoiceOptions & { search: NonNullable<ChoiceOptions['search']> }) => Promise<string[] | null>;
  /** Answer a request by id — normally called by `<DynamiaChoiceHost>`, not app code. */
  answer: (id: string, keys: string[] | null) => void;
}

/**
 * Vue composable exposing the global choice queue as reactive state — backs the `CHOICE` flow step.
 *
 * The app should mount `<DynamiaChoiceHost />` once near the root, alongside `<DynamiaPromptHost />` and the other
 * hosts. Without it the request stays pending, like a prompt without its host.
 *
 * @returns Reactive current request plus `choose`/`pickEntity`/`answer`
 */
export function useChoice(): UseChoiceReturn {
  // shallowRef: the request carries the search function and is never mutated
  const current = shallowRef<ChoiceRequest | null>(choiceManager.current());
  const unsubscribe = choiceManager.on(request => {
    current.value = request;
  });
  onUnmounted(unsubscribe);

  return {
    current,
    choose: options => choiceManager.choose(options),
    pickEntity: options => choiceManager.choose(options),
    answer: (id, keys) => choiceManager.answer(id, keys),
  };
}
