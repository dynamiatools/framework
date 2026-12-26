<!-- CheckGroup.vue: a group of native checkboxes over a comma separated value (shared by the multi pickers) -->
<template>
  <div :id="id" class="dynamia-check-group" role="group" :aria-label="label">
    <label v-for="opt in shown" :key="opt.value" class="dynamia-check-group-item">
      <input
        type="checkbox"
        :value="opt.value"
        :checked="selected.includes(opt.value)"
        :disabled="readOnly"
        @change="toggle(opt.value, ($event.target as HTMLInputElement).checked)"
      />
      <span v-if="opt.icon" :class="opt.icon" aria-hidden="true" />
      <span>{{ opt.label }}</span>
    </label>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import { joinValues, splitValues, withSelected, type FieldOption } from '@dynamia-tools/ui-core';

const props = defineProps<{
  id: string;
  label: string;
  options: FieldOption[];
  modelValue?: unknown;
  readOnly?: boolean;
}>();

const emit = defineEmits<{ 'update:modelValue': [value: string | null] }>();

const selected = computed(() => splitValues(props.modelValue));
const shown = computed(() => withSelected(props.options, selected.value));

function toggle(value: string, checked: boolean) {
  const next = new Set(selected.value);
  if (checked) next.add(value);
  else next.delete(value);
  // the order of the list, as ZK stores it
  emit('update:modelValue', joinValues(shown.value.map((o) => o.value).filter((v) => next.has(v))));
}
</script>
