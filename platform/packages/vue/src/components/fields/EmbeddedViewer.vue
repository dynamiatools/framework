<!-- EmbeddedViewer.vue: a view inside a field (ZK `viewer`), read-only: it shows the rows or the object of the value and
     never changes it (`inplace` editing is not supported).
     Params: viewType (default table), descriptorId or beanClass. -->
<template>
  <div :id="field.name" class="dynamia-embedded-viewer" role="group" :aria-label="field.resolvedLabel">
    <Viewer
      v-if="descriptorId || beanClass"
      v-bind="viewerProps"
      read-only
      @ready="disableSorting"
    />
    <span v-else>{{ summary }}</span>
  </div>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent } from 'vue';
import { entityDisplayLabel, type ResolvedField, type View } from '@dynamia-tools/ui-core';

// Loaded on demand: Viewer draws views that draw fields, this one included
const Viewer = defineAsyncComponent(() => import('../Viewer.vue'));

const props = defineProps<{
  field: ResolvedField;
  modelValue?: unknown;
  readOnly?: boolean;
  params?: Record<string, unknown>;
}>();

const merged = computed<Record<string, unknown>>(() => ({ ...props.params, ...props.field.params }));
const viewType = computed(() => String(merged.value['viewType'] ?? 'table'));
const descriptorId = computed(() => merged.value['descriptorId'] as string | undefined);
// The metadata API knows entities by their simple name
const beanClass = computed(() => (merged.value['beanClass'] as string | undefined)?.split('.').pop());
const rows = computed(() => (viewType.value === 'table' ? (Array.isArray(props.modelValue) ? props.modelValue : []) : undefined));
const viewerProps = computed(() => ({
  viewType: viewType.value,
  ...(descriptorId.value ? { descriptorId: descriptorId.value } : {}),
  ...(beanClass.value ? { beanClass: beanClass.value } : {}),
  ...(rows.value ? { source: rows.value } : { value: props.modelValue }),
}));
const summary = computed(() => [props.modelValue ?? []].flat().map((v) => entityDisplayLabel(v)).join(', '));

/** The rows are the value of the form: there is no loader to sort them, so the headers do nothing. */
function disableSorting(view: View) {
  if ('sort' in view) Object.assign(view, { sort: async () => {} });
}
</script>
