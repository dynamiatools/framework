<!-- ProviderPickerbox.vue: picks one provider of the server (ZK `providerpickerbox`); the value is its id.
     Params: className (the provider type); idField, nameField and iconField are read by the server. -->
<template>
  <div class="dynamia-provider-picker">
    <span v-if="icon" class="dynamia-provider-picker-icon" :class="icon" aria-hidden="true" />
    <select
      :id="field.name"
      :value="selected"
      :disabled="readOnly || loading"
      :required="field.resolvedRequired"
      :aria-busy="loading"
      class="dynamia-combobox"
      @change="emit('update:modelValue', ($event.target as HTMLSelectElement).value || null)"
    >
      <option value="">-- Select --</option>
      <option v-for="opt in shown" :key="opt.value" :value="opt.value" :selected="opt.value === selected">{{ opt.label }}</option>
    </select>
    <span v-if="error" class="dynamia-field-error" role="alert">{{ error }}</span>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import { withSelected, type ResolvedField } from '@dynamia-tools/ui-core';
import { useProviderOptions } from './useProviderOptions.js';

const props = defineProps<{
  field: ResolvedField;
  modelValue?: unknown;
  readOnly?: boolean;
  params?: Record<string, unknown>;
}>();

const emit = defineEmits<{ 'update:modelValue': [value: string | null] }>();

const { options, loading, error } = useProviderOptions(() => props.field);
const selected = computed(() => String(props.modelValue ?? ''));
// The stored id stays selectable while the list loads, fails or no longer has it
const shown = computed(() => withSelected(options.value, selected.value ? [selected.value] : []));
const icon = computed(() => options.value.find((o) => o.value === selected.value)?.icon);
</script>
