<!-- CrudViewField.vue: the child records of a master-detail form (`component: crudview`). It edits the list in memory;
     the form sends the changes with the parent. One level only: the child form does not offer its own child lists. -->
<template>
  <div class="dynamia-crudview">
    <p v-if="loadError" class="dynamia-crudview-error" role="alert">{{ loadError }}</p>
    <template v-else>
      <table class="dynamia-table-grid dynamia-crudview-table" :class="sizing">
        <thead>
          <tr>
            <th v-for="col in columns" :key="col.name" class="dynamia-table-header" v-bind="columnAttrs(col, 'header')">{{ col.resolvedLabel }}</th>
            <th v-if="editable" class="dynamia-table-actions-header"><span class="dynamia-sr-only">{{ labels.actions }}</span></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, index) in rows" :key="index" class="dynamia-table-row">
            <td v-for="col in columns" :key="col.name" class="dynamia-table-cell" v-bind="columnAttrs(col, 'cell')">
              <Field v-if="isCellComponent(col)" :field="col" :model-value="getPath(row, col.name)" read-only />
              <template v-else>{{ cellValue(row, col, format) }}</template>
            </td>
            <td v-if="editable" class="dynamia-table-actions-cell">
              <button type="button" class="dynamia-crudview-edit" @click="open(index)">{{ labels.edit ?? 'Edit' }}</button>
              <button type="button" class="dynamia-crudview-remove" @click="remove(index)">{{ labels.remove }}</button>
            </td>
          </tr>
          <tr v-if="rows.length === 0">
            <td :colspan="columns.length + (editable ? 1 : 0) + 1" class="dynamia-table-empty">{{ labels.empty }}</td>
          </tr>
        </tbody>
      </table>
      <button v-if="editable && form" type="button" class="dynamia-crudview-add" @click="open(null)">{{ labels.newEntity }}</button>
    </template>

    <Dialog v-if="editing" :title="field.resolvedLabel" :close-label="labels.close" panel-class="dynamia-crudview-dialog" @close="editing = null">
      <Form :view="editing.view" @submit="accept">
        <template #actions>
          <button type="submit" class="dynamia-crudview-accept">{{ labels.ok }}</button>
          <button type="button" class="dynamia-crudview-cancel" @click="editing = null">{{ labels.cancel }}</button>
        </template>
      </Form>
    </Dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, inject, onMounted, ref, shallowRef } from 'vue';
import { FieldResolver, getPath, isChildCollectionField, type ResolvedField } from '@dynamia-tools/ui-core';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import { VueFormView } from '../../views/VueFormView.js';
import { useDynamiaClient } from '../../composables/useDynamiaClient.js';
import { useCrudOptions } from '../../composables/useCrudOptions.js';
import { cellValue } from '../cellValue.js';
import Dialog from '../Dialog.vue';
import { isCellComponent } from './fieldComponents.js';
import { columnAttrs, sizingClass } from '../columnAttrs.js';
import { FORM_VIEW_KEY } from './formContext.js';
import { errorMessage } from '../../utils/errorMessage.js';

// Both import this field through the component registry: loaded lazily to break the cycle
const Form = defineAsyncComponent(() => import('../Form.vue'));
const Field = defineAsyncComponent(() => import('../Field.vue'));

const props = defineProps<{
  field: ResolvedField;
  modelValue?: unknown;
  readOnly?: boolean;
  params?: Record<string, unknown>;
}>();

const emit = defineEmits<{ 'update:modelValue': [value: unknown[]] }>();

const client = useDynamiaClient();
const owner = inject(FORM_VIEW_KEY, null);
const { labels, format } = useCrudOptions();

const rows = computed(() => (Array.isArray(props.modelValue) ? props.modelValue : []) as Record<string, unknown>[]);
const editable = computed(() => !props.readOnly
  && !['readonly', 'readOnly', 'disabled'].some(name => String(props.params?.[name]) === 'true'));

const columns = shallowRef<ResolvedField[]>([]);
const form = shallowRef<ViewDescriptor | null>(null);
const sizing = ref<string>();
const loadError = ref('');
const editing = shallowRef<{ view: VueFormView; index: number | null } | null>(null);

const simpleName = (className: unknown) => String(className ?? '').split(/[.$]/).pop() ?? '';

/** The child form without the reference back to the owner (the server sets it) and without a second level of lists. */
function childForm(descriptor: ViewDescriptor): ViewDescriptor {
  const parentName = props.params?.['parentName'];
  const parentClass = simpleName(owner?.().descriptor.beanClass);
  return {
    ...descriptor,
    fields: descriptor.fields.filter(field => !isChildCollectionField(field)
      && (parentName ? field.name !== parentName : !parentClass || simpleName(field.fieldClass) !== parentClass)),
  };
}

onMounted(async () => {
  const childClass = simpleName(props.field.genericType ?? props.params?.['genericType']);
  try {
    if (!client) throw new Error('A child list needs a DynamiaClient');
    const descriptor = await client.metadata.getEntityView(childClass, 'form');
    if (!descriptor?.fields) throw new Error(`${childClass} has no form descriptor`);
    const table = await client.metadata.getEntityView(childClass, 'table').catch(() => null);
    sizing.value = sizingClass(table);
    form.value = childForm(descriptor);
    columns.value = FieldResolver.resolveFields(table?.fields ? childForm(table) : form.value, null);
  } catch (e) {
    loadError.value = errorMessage(e);
  }
});

async function open(index: number | null): Promise<void> {
  if (!form.value) return;
  const view = new VueFormView(form.value);
  await view.initialize();
  if (index !== null) view.setValue(rows.value[index]);
  editing.value = { view, index };
}

// The list is always replaced, never changed in place: the form compares it with what it loaded
function accept(values: Record<string, unknown>): void {
  const index = editing.value?.index;
  const next = [...rows.value];
  if (index == null) next.push({ ...values });
  else next[index] = { ...values };
  editing.value = null;
  emit('update:modelValue', next);
}

function remove(index: number): void {
  emit('update:modelValue', rows.value.filter((_, i) => i !== index));
}
</script>
