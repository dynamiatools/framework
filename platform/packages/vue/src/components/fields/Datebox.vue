<!-- Datebox.vue: Date input field component -->
<template>
  <input
    :id="field.name"
    :type="inputType"
    :value="formattedValue"
    :readonly="readOnly"
    :required="field.resolvedRequired"
    class="dynamia-datebox"
    @change="handleChange"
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

const emit = defineEmits<{ 'update:modelValue': [value: string] }>();

const inputType = computed(() => props.params?.['time'] || String(props.field.fieldClass ?? '').endsWith('LocalDateTime')
  ? 'datetime-local' : 'date');

const formattedValue = computed(() => {
  if (!props.modelValue) return '';
  const length = inputType.value === 'datetime-local' ? 16 : 10;
  // A local date or date-time of the server is already what the input needs: converting it would shift it to UTC
  if (typeof props.modelValue === 'string' && /^\d{4}-\d{2}-\d{2}(T\d{2}:\d{2}(:\d{2}(\.\d+)?)?)?$/.test(props.modelValue)) {
    const local = length === 16 && props.modelValue.length === 10 ? `${props.modelValue}T00:00` : props.modelValue;
    return local.slice(0, length);
  }
  const date = new Date(props.modelValue as string | number | Date);
  return isNaN(date.getTime()) ? String(props.modelValue) : date.toISOString().slice(0, length);
});

function handleChange(event: Event) {
  emit('update:modelValue', (event.target as HTMLInputElement).value);
}
</script>
