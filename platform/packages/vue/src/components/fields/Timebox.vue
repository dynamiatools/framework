<!-- Timebox.vue: time of day input -->
<template>
  <input
    :id="field.name"
    type="time"
    :value="String(modelValue ?? '').slice(0, 5)"
    :readonly="readOnly"
    :required="field.resolvedRequired"
    class="dynamia-timebox"
    @change="emit('update:modelValue', ($event.target as HTMLInputElement).value || null)"
  />
</template>

<script setup lang="ts">
import type { ResolvedField } from '@dynamia-tools/ui-core';

defineProps<{
  field: ResolvedField;
  modelValue?: unknown;
  readOnly?: boolean;
  params?: Record<string, unknown>;
}>();

const emit = defineEmits<{ 'update:modelValue': [value: string | null] }>();
</script>
