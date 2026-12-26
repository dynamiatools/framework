<!-- Form.vue: Thin wrapper for rendering a FormView using the layout engine -->
<template>
  <!-- novalidate: the view validates, and shows each message at its field instead of the browser bubble -->
  <form ref="root" class="dynamia-form" novalidate @submit.prevent="handleSubmit">
    <div v-if="view.isLoading.value" class="dynamia-form-loading">
      <slot name="loading"><span>Loading...</span></slot>
    </div>
    <template v-else-if="view.layout.value">
      <!-- A form with child lists shown as tabs (`subview` fields) puts its own fields in the first one -->
      <div v-if="subviews.length > 0" ref="tablist" class="dynamia-form-tabs" role="tablist" @keydown="handleTabKey">
        <button
          v-for="(label, index) in tabLabels"
          :id="`${uid}-tab-${index}`"
          :key="index"
          type="button"
          class="dynamia-form-tab"
          role="tab"
          :aria-selected="activeTab === index"
          :aria-controls="`${uid}-panel-${index}`"
          :tabindex="activeTab === index ? 0 : -1"
          @click="activeTab = index"
        >
          {{ label }}
        </button>
      </div>
      <div
        v-show="activeTab === 0"
        :id="`${uid}-panel-0`"
        class="dynamia-form-panel"
        data-tab="0"
        :role="subviews.length > 0 ? 'tabpanel' : undefined"
        :aria-labelledby="subviews.length > 0 ? `${uid}-tab-0` : undefined"
      >
        <h3 v-if="title" class="dynamia-crud-title">{{ title }}</h3>
        <div
          v-for="(group, groupIdx) in groups"
          :key="groupIdx"
          class="dynamia-form-group"
          :class="{ 'dynamia-form-group--collapsed': !isOpen(group) }"
          :data-group="group.name"
        >
          <div v-if="group.label" class="dynamia-form-group-header">
            <button
              v-if="group.collapse"
              type="button"
              class="dynamia-form-group-toggle"
              :aria-expanded="isOpen(group)"
              :aria-controls="`${uid}-group-${groupIdx}`"
              @click="toggleGroup(group.name)"
            >
              <span v-if="group.icon" :class="group.icon"/>
              <span>{{ group.label }}</span>
            </button>
            <template v-else>
              <span v-if="group.icon" :class="group.icon"/>
              <span>{{ group.label }}</span>
            </template>
          </div>
          <!-- A disabled fieldset also locks the controls that have no read-only state (select, checkbox) -->
          <fieldset v-show="isOpen(group)" :id="`${uid}-group-${groupIdx}`" style="display: contents" :disabled="readOnly">
            <div
              class="dynamia-form-grid"
              :style="{ '--columns': view.layout.value.columns }"
            >
              <div
                v-for="row in group.rows"
                :key="row.fields.map(f => f.name).join('-')"
                class="dynamia-form-row"
              >
                <div
                  v-for="field in row.fields"
                  :key="field.name"
                  class="dynamia-form-cell"
                  :style="{ 'grid-column': `span ${field.gridSpan}` }"
                  :data-field="field.name"
                  :data-field-icon="field.icon"
                  :data-field-required="field.required"
                  :data-field-type="resolveViewFieldType(field)"
                  :data-field-component="field.resolvedComponent"
                >
                  <label :for="field.name" class="dynamia-form-label">
                    {{ field.resolvedLabel }}
                    <span v-if="field.resolvedRequired" class="dynamia-required">*</span>
                  </label>
                  <Field
                    :field="field"
                    :view="view"
                    :read-only="(readOnly ?? false) || boundTo(field) !== undefined"
                    :model-value="view.getFieldValue(boundTo(field) ?? field.name)"
                    @update:model-value="val => view.setFieldValue(field.name, val)"
                  />
                  <span v-if="view.errors.value[field.name]" class="dynamia-field-error">
                    {{ view.errors.value[field.name] }}
                  </span>
                </div>
              </div>
            </div>
          </fieldset>
        </div>
      </div>
      <!-- All panels stay mounted: the child lists keep their state and can be validated -->
      <div
        v-for="(field, index) in subviews"
        v-show="activeTab === index + 1"
        :id="`${uid}-panel-${index + 1}`"
        :key="field.name"
        class="dynamia-form-panel"
        role="tabpanel"
        :data-tab="index + 1"
        :aria-labelledby="`${uid}-tab-${index + 1}`"
      >
        <fieldset style="display: contents" :disabled="readOnly">
          <div class="dynamia-form-cell dynamia-form-subview" :data-field="field.name" :data-field-component="field.resolvedComponent">
            <Field
              :field="field"
              :view="view"
              :read-only="readOnly ?? false"
              :model-value="view.getFieldValue(field.name)"
              @update:model-value="val => view.setFieldValue(field.name, val)"
            />
            <span v-if="view.errors.value[field.name]" class="dynamia-field-error">
              {{ view.errors.value[field.name] }}
            </span>
          </div>
        </fieldset>
      </div>
    </template>
    <div class="dynamia-form-actions">
      <slot name="actions">
        <button type="submit" :disabled="saving || view.isLoading.value">{{ labels.save }}</button>
        <button type="button" @click="$emit('cancel')">{{ labels.cancel }}</button>
      </slot>
    </div>
  </form>
</template>

<script setup lang="ts">
import type {VueFormView} from '../views/VueFormView.js';
import Field from './Field.vue';
import {resolveViewFieldType} from "@dynamia-tools/sdk";
import type { ResolvedField, ResolvedGroup } from '@dynamia-tools/ui-core';
import { useCrudOptions } from '../composables/useCrudOptions.js';
import { computed, getCurrentInstance, nextTick, provide, ref, watch, watchEffect } from 'vue';
import { FORM_VIEW_KEY } from './fields/formContext.js';

const { labels } = useCrudOptions();
provide(FORM_VIEW_KEY, () => props.view);

const props = defineProps<{
  /** The VueFormView instance to render */
  view: VueFormView;
  /** Whether the form is in read-only mode */
  readOnly?: boolean;
  /** A save is running: the save button is disabled */
  saving?: boolean;
  /** Heading of the form, inside its first tab */
  title?: string | undefined;
}>();

const emit = defineEmits<{
  submit: [values: Record<string, unknown>];
  cancel: [];
}>();

const root = ref<HTMLFormElement>();
const uid = `dynamia-form-${getCurrentInstance()!.uid}`;

watchEffect(() => { props.view.requiredMessage = labels.required; });

const isSubview = (field: ResolvedField) => (field as { subview?: boolean }).subview === true;

/** The layout of the first panel: everything but the `subview` fields, with the placeholders */
const groups = computed<ResolvedGroup[]>(() => (props.view.layout.value?.groups ?? [])
  .map(group => ({
    ...group,
    rows: group.rows
      .map(row => ({ fields: row.fields.filter(field => !isSubview(field)).map(withPlaceholder) }))
      .filter(row => row.fields.length > 0),
  }))
  .filter(group => group.rows.length > 0));

const subviews = computed<ResolvedField[]>(() => (props.view.layout.value?.groups ?? [])
  .flatMap(group => group.rows.flatMap(row => row.fields))
  .filter(isSubview));

const tabLabels = computed(() => [labels.generalInfo, ...subviews.value.map(field => field.resolvedLabel)]);

/** As ZK: the param `placeholder`, else the label (with `*` when required) */
function withPlaceholder(field: ResolvedField): ResolvedField {
  if (field.params?.['placeholder'] !== undefined) return field;
  const placeholder = field.resolvedRequired ? `${field.resolvedLabel} *` : field.resolvedLabel;
  return { ...field, params: { ...field.params, placeholder } };
}

/** An image preview shows the value of another property (`params.bind`) */
function boundTo(field: ResolvedField): string | undefined {
  const bind = field.params?.['bind'];
  return typeof bind === 'string' && field.resolvedComponent.toLowerCase() === 'entityfileimage' ? bind : undefined;
}

// ── Tabs and collapsed groups ────────────────────────────────────────────────

const activeTab = ref(0);
const tablist = ref<HTMLElement>();
const expanded = ref(new Set<string>());

const isOpen = (group: ResolvedGroup) => !group.collapse || expanded.value.has(group.name);

function toggleGroup(name: string): void {
  const next = new Set(expanded.value);
  if (!next.delete(name)) next.add(name);
  expanded.value = next;
}

function handleTabKey(event: KeyboardEvent): void {
  const count = tabLabels.value.length;
  const target: Record<string, number> = {
    ArrowRight: (activeTab.value + 1) % count,
    ArrowLeft: (activeTab.value + count - 1) % count,
    Home: 0,
    End: count - 1,
  };
  const next = target[event.key];
  if (next === undefined) return;
  event.preventDefault();
  activeTab.value = next;
  void nextTick(() => tablist.value?.querySelectorAll<HTMLElement>('[role="tab"]')[next]?.focus());
}

// whoever validated (this form, the CRUD buttons, the server), the focus goes to the first field with an error,
// opening the tab and the group that hide it
watch(() => props.view.errors.value, async errors => {
  if (Object.keys(errors).length === 0) return;
  await nextTick();
  const invalid = [...root.value?.querySelectorAll<HTMLElement>('.dynamia-form-cell') ?? []]
    .find(cell => errors[cell.dataset['field'] ?? '']);
  if (!invalid) return;
  activeTab.value = Number(invalid.closest<HTMLElement>('[data-tab]')?.dataset['tab'] ?? 0);
  const group = invalid.closest<HTMLElement>('[data-group]')?.dataset['group'];
  if (group) expanded.value = new Set([...expanded.value, group]);
  await nextTick();
  invalid.querySelector<HTMLElement>('input, select, textarea, button, [tabindex]')?.focus();
});

async function handleSubmit() {
  if (props.view.validate()) {
    emit('submit', props.view.values.value);
  }
}
</script>

<!--
  Form.vue is intentionally headless — no built-in styles are injected.
  Style the following BEM-like class names in your own stylesheet:

  .dynamia-form               — <form> root element
  .dynamia-form-loading       — shown while view is initializing
  .dynamia-form-tabs/-tab     — tab list of a form with child lists (`subview` fields); -tab[aria-selected]
  .dynamia-form-panel         — one panel per tab (a single one without tabs)
  .dynamia-form-group         — wrapper for each field group (--collapsed while closed)
  .dynamia-form-group-toggle  — header button of a group with `collapse`
  .dynamia-form-group-header  — group title bar  (contains icon + label)
  .dynamia-form-grid          — outer grid container (sets --columns CSS var)
  .dynamia-form-row           — one logical row inside a group
  .dynamia-form-cell          — single field cell  (has inline grid-column:span N)
  .dynamia-form-label         — <label> for a field
  .dynamia-required           — asterisk appended to required field labels
  .dynamia-field-error        — validation error message beneath a field
  .dynamia-form-actions       — actions / button bar at the bottom
-->

