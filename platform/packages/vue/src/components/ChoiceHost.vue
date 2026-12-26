<!-- ChoiceHost.vue: renders the current ChoiceManager request (if any) as a Dialog with radios (one), checkboxes
     (several) or a search box plus radios (server side lookup). Mount exactly once near the app root — every
     useChoice() call anywhere else in the app shares this same instance. -->
<template>
  <Dialog
      v-if="current"
      :title="current.title ?? ''"
      :aria-label="current.title || current.message || searchLabel"
      :closable="false"
      panel-class="dynamia-choice"
  >
    <div ref="bodyRef" @keydown.esc.stop="cancel" @keydown.enter.prevent="confirm">
      <p v-if="current.message" class="dynamia-choice-message">{{ current.message }}</p>
      <input
          v-if="current.search"
          v-model="query"
          class="dynamia-choice-search"
          type="search"
          :aria-label="searchLabel"
          :placeholder="searchLabel"
      />
      <p v-if="error" class="dynamia-choice-error" role="alert">{{ error }}</p>
      <p v-else-if="current.search && !loading && !options.length" class="dynamia-choice-empty" role="status">
        {{ current.emptyLabel ?? labels.noResults }}
      </p>
      <div
          class="dynamia-choice-options"
          :role="current.multiple ? 'group' : 'radiogroup'"
          :aria-label="current.title || current.message || searchLabel"
          :aria-busy="loading"
      >
        <label v-for="option in options" :key="option.key" class="dynamia-choice-option">
          <input
              type="checkbox"
              v-if="current.multiple"
              v-model="selected"
              :value="option.key"
          />
          <input
              v-else
              type="radio"
              :name="current.id"
              :value="option.key"
              :checked="selected[0] === option.key"
              @change="selected = [option.key]"
          />
          <span>{{ option.label }}</span>
        </label>
      </div>
    </div>
    <template #footer>
      <span @keydown.esc.stop="cancel">
        <button ref="cancelRef" type="button" class="dynamia-choice-cancel" @click="cancel">
          {{ current.cancelLabel ?? labels.cancel }}
        </button>
        <button type="button" class="dynamia-choice-confirm" :disabled="!selected.length" @click="confirm">
          {{ current.confirmLabel ?? labels.ok }}
        </button>
      </span>
    </template>
  </Dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, shallowRef, watch } from 'vue';
import { useCrudOptions } from '../composables/useCrudOptions.js';
import type { FlowChoiceOption } from '@dynamia-tools/ui-core';
import { useChoice } from '../composables/useChoice.js';
import Dialog from './Dialog.vue';

/** Milliseconds without typing before a lookup is asked. */
const SEARCH_DELAY = 250;

const { current, answer } = useChoice();
const { labels } = useCrudOptions();
const searchLabel = computed(() => current.value?.searchLabel ?? labels.search);
const query = ref('');
const options = shallowRef<FlowChoiceOption[]>([]);
const selected = ref<string[]>([]);
const loading = ref(false);
const error = ref('');
const bodyRef = ref<HTMLElement | null>(null);
const cancelRef = ref<HTMLButtonElement | null>(null);

let timer: ReturnType<typeof setTimeout> | undefined;
/** Number of the last search asked: an answer with an older number is stale and ignored. */
let latest = 0;
let previousFocus: HTMLElement | null = null;

async function search(): Promise<void> {
  const request = current.value;
  if (!request?.search) return;
  const number = ++latest;
  loading.value = true;
  try {
    const found = await request.search(query.value);
    if (number !== latest) return;
    options.value = found;
    selected.value = selected.value.filter(key => found.some(option => option.key === key));
    error.value = '';
  } catch (e) {
    if (number !== latest) return;
    options.value = [];
    selected.value = [];
    error.value = e instanceof Error ? e.message : String(e);
  }
  loading.value = false;
}

watch(current, (request, previous) => {
  query.value = '';
  clearTimeout(timer);
  latest++;
  selected.value = [];
  error.value = '';
  loading.value = false;
  options.value = request?.options ?? [];
  if (!request) {
    if (previous && previousFocus?.isConnected) previousFocus.focus();
    previousFocus = null;
    return;
  }
  previousFocus ??= document.activeElement as HTMLElement | null;
  if (request.search) void search();
  void nextTick(() => (bodyRef.value?.querySelector('input') ?? cancelRef.value)?.focus());
}, { immediate: true });

watch(query, () => {
  if (!current.value?.search) return;
  clearTimeout(timer);
  // whatever is still in flight answers an older text
  latest++;
  loading.value = true;
  timer = setTimeout(() => void search(), SEARCH_DELAY);
}, { flush: 'sync' });

onUnmounted(() => clearTimeout(timer));

function cancel(): void {
  if (current.value) answer(current.value.id, null);
}

function confirm(): void {
  if (current.value && selected.value.length) answer(current.value.id, [...selected.value]);
}
</script>

<!--
  ChoiceHost.vue is intentionally headless (see Dialog.vue/Form.vue) — style these class names:

  .dynamia-choice          — panel class applied to the underlying <DynamiaDialog>
  .dynamia-choice-message  — the question/message text
  .dynamia-choice-search   — the search <input> of a lookup
  .dynamia-choice-error    — a lookup that failed
  .dynamia-choice-empty    — a lookup that found nothing
  .dynamia-choice-options  — the list of options
  .dynamia-choice-option   — one <label> with its radio or checkbox
  .dynamia-choice-cancel   — cancel button
  .dynamia-choice-confirm  — confirm/OK button
-->
