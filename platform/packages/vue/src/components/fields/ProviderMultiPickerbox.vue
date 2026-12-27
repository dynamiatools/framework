<!-- ProviderMultiPickerbox.vue: picks several providers of the server (ZK `providermultipickerbox`); the value is their
     ids, comma separated. Params: className (the provider type); idField and nameField are read by the server. -->
<template>
  <div class="dynamia-provider-multi" :aria-busy="loading">
    <CheckGroup
      :id="field.name"
      :label="field.resolvedLabel"
      :options="options"
      :model-value="modelValue"
      :read-only="(readOnly ?? false) || loading"
      @update:model-value="emit('update:modelValue', $event)"
    />
    <span v-if="error" class="dynamia-field-error" role="alert">{{ error }}</span>
  </div>
</template>

<script setup lang="ts">
import type { ResolvedField } from '@dynamia-tools/ui-core';
import CheckGroup from './CheckGroup.vue';
import { useProviderOptions } from './useProviderOptions.js';

const props = defineProps<{
  field: ResolvedField;
  modelValue?: unknown;
  readOnly?: boolean;
  params?: Record<string, unknown>;
}>();

const emit = defineEmits<{ 'update:modelValue': [value: string | null] }>();

const { options, loading, error } = useProviderOptions(() => props.field);
</script>
