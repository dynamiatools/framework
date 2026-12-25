// ChoiceManager.ts — single-flight queue of "let the user pick" requests, backing the `CHOICE` flow step, with or
// without a server side lookup. Same style as PromptManager/DialogFormManager.

import type { FlowChoiceOption } from '@dynamia-tools/ui-core';

/** Options of {@link ChoiceManager.choose}. */
export interface ChoiceOptions {
  /** Optional heading shown in the dialog header. */
  title?: string;
  /** Why the question is shown (again). */
  message?: string;
  /** The options to pick from. Ignored when `search` is given. */
  options?: FlowChoiceOption[];
  /** Whether several can be picked. */
  multiple?: boolean;
  /** Server side search of a big catalog: the host asks it as the user types, and one record is picked. */
  search?: (query: string) => Promise<FlowChoiceOption[]>;
  /** Label of the confirm button. The host shows `labels.ok` without it. */
  confirmLabel?: string;
  /** Label of the cancel button. The host shows `labels.cancel` without it. */
  cancelLabel?: string;
  /** Label of the search box. The host shows `labels.search` without it. */
  searchLabel?: string;
  /** Text shown when a search finds nothing. The host shows `labels.noResults` without it. */
  emptyLabel?: string;
}

/** A queued/current choice request, as tracked internally by {@link ChoiceManager}. */
export interface ChoiceRequest extends ChoiceOptions {
  /** Unique id, generated when the request is queued. */
  id: string;
  options: FlowChoiceOption[];
  multiple: boolean;
}

/** Handler invoked whenever the current choice request changes. */
export type ChoiceChangeHandler = (current: ChoiceRequest | null) => void;

interface PendingChoice {
  request: ChoiceRequest;
  resolve: (keys: string[] | null) => void;
}

/**
 * Queue of choice requests. Only one is "current" at a time; `<DynamiaChoiceHost>` renders it and calls {@link answer}
 * with the keys picked, or `null` on cancel.
 */
export class ChoiceManager {
  private readonly _queue: PendingChoice[] = [];
  private readonly _handlers = new Set<ChoiceChangeHandler>();

  /** Queue a choice and resolve with the keys picked, or `null` if cancelled. */
  choose(options: ChoiceOptions): Promise<string[] | null> {
    return new Promise(resolve => {
      const request: ChoiceRequest = {
        ...options,
        id: crypto.randomUUID(),
        options: options.options ?? [],
        multiple: options.multiple === true,
      };
      const wasEmpty = this._queue.length === 0;
      this._queue.push({ request, resolve });
      if (wasEmpty) this._emit();
    });
  }

  /** Answer the current request and advance. No-op if `id` is not the current one. */
  answer(id: string, keys: string[] | null): void {
    const pending = this._queue[0];
    if (!pending || pending.request.id !== id) return;
    this._queue.shift();
    pending.resolve(keys);
    this._emit();
  }

  /** The request awaiting an answer, or `null`. */
  current(): ChoiceRequest | null {
    return this._queue[0]?.request ?? null;
  }

  /** Subscribe to changes. Returns an unsubscribe function. */
  on(handler: ChoiceChangeHandler): () => void {
    this._handlers.add(handler);
    return () => this._handlers.delete(handler);
  }

  private _emit(): void {
    const current = this.current();
    this._handlers.forEach(h => h(current));
  }
}

/** Global singleton {@link ChoiceManager}; use it through `useChoice()`. */
export const choiceManager = new ChoiceManager();
