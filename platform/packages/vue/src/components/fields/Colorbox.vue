<!-- Colorbox.vue: a colour chosen from a list, the choices and stored values of the ZK `Colorbox` -->
<template>
  <span class="dynamia-colorbox">
    <span class="dynamia-colorbox-swatch" :style="{ backgroundColor: value || 'transparent' }" aria-hidden="true" />
    <select :id="field.name" v-model="proxyValue" class="dynamia-colorbox-select" :disabled="readOnly" :style="readOnly ? 'pointer-events: none' : undefined">
      <option value="">{{ params?.['placeholder'] as string ?? '' }}</option>
      <option v-for="color in choices" :key="color" :value="color" :style="optionStyle(color)">{{ color }}</option>
    </select>
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import type { ResolvedField } from '@dynamia-tools/ui-core';
import { COLORS, optionStyle } from './colors.js';

const props = defineProps<{
  field: ResolvedField;
  modelValue?: unknown;
  readOnly?: boolean;
  params?: Record<string, unknown>;
}>();

const emit = defineEmits<{ 'update:modelValue': [value: string] }>();

const value = computed(() => String(props.modelValue ?? ''));
const proxyValue = computed({ get: () => value.value, set: val => emit('update:modelValue', val) });

/** `params.availableColors` (comma separated, as in ZK) or the ZK list; a stored value outside it stays selectable */
const choices = computed(() => {
  const own = props.params?.['availableColors'];
  const list = typeof own === 'string' ? own.split(',').map(c => c.trim()).filter(Boolean) : COLORS;
  return value.value && !list.includes(value.value) ? [value.value, ...list] : list;
});
</script>
