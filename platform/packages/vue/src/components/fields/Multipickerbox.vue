<!-- Multipickerbox.vue: picks several of the declared choices (ZK `multipickerbox`); the value is comma separated text.
     Params: options (or values), plain values or { value, label }. ZK fills the list with a Java component customizer;
     here the server publishes them (CrudRules.onOptions). Without choices the text itself is edited, so nothing is lost. -->
<template>
  <CheckGroup
    v-if="options.length"
    :id="field.name"
    :label="field.resolvedLabel"
    :options="options"
    :model-value="modelValue"
    :read-only="readOnly ?? false"
    @update:model-value="emit('update:modelValue', $event)"
  />
  <input
    v-else
    :id="field.name"
    type="text"
    :value="String(modelValue ?? '')"
    :readonly="readOnly"
    :required="field.resolvedRequired"
    class="dynamia-textbox"
    @input="emit('update:modelValue', ($event.target as HTMLInputElement).value || null)"
  />
</template>

<script setup lang="ts">
import { computed } from 'vue';
import { toFieldOptions, type ResolvedField } from '@dynamia-tools/ui-core';
import CheckGroup from './CheckGroup.vue';

const props = defineProps<{
  field: ResolvedField;
  modelValue?: unknown;
  readOnly?: boolean;
  params?: Record<string, unknown>;
}>();

const emit = defineEmits<{ 'update:modelValue': [value: string | null] }>();

const options = computed(() => {
  const params = { ...props.params, ...props.field.params };
  return toFieldOptions(params['options'] ?? params['values']);
});
</script>
