<!-- Intbox.vue: Integer number input field component. On a String property it keeps the digits as text. -->
<template>
  <input
    v-if="isText"
    :id="field.name"
    :value="modelValue ?? ''"
    type="text"
    inputmode="numeric"
    pattern="[0-9]*"
    :placeholder="params?.['placeholder'] as string ?? ''"
    :readonly="readOnly"
    :required="field.resolvedRequired"
    class="dynamia-intbox"
    @input="onText"
  />
  <input
    v-else
    :id="field.name"
    v-model.number="proxyValue"
    type="number"
    :placeholder="params?.['placeholder'] as string ?? ''"
    :readonly="readOnly"
    :required="field.resolvedRequired"
    :min="params?.['min'] as number ?? undefined"
    :max="params?.['max'] as number ?? undefined"
    step="1"
    class="dynamia-intbox"
  />
</template>

<script setup lang="ts">
import { computed } from 'vue';
import type { ResolvedField } from '@dynamia-tools/ui-core';

const props = defineProps<{
  field: ResolvedField;
  modelValue?: unknown;
  readOnly?: boolean;
  params?: Record<string, unknown>;
}>();

const emit = defineEmits<{ 'update:modelValue': [value: number | string] }>();

const isText = computed(() => ['java.lang.String', 'String'].includes(props.field.fieldClass ?? ''));

function onText(event: Event) {
  const input = event.target as HTMLInputElement;
  input.value = input.value.replace(/\D/g, '');
  emit('update:modelValue', input.value);
}

const proxyValue = computed({
  get: () => Number(props.modelValue ?? 0),
  set: (val) => emit('update:modelValue', val),
});
</script>
