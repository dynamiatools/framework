<!-- Form.vue: Thin wrapper for rendering a FormView using the layout engine -->
<template>
  <!-- novalidate: the view validates, and shows each message at its field instead of the browser bubble -->
  <form ref="root" class="dynamia-form" novalidate @submit.prevent="handleSubmit">
    <div v-if="view.isLoading.value" class="dynamia-form-loading">
      <slot name="loading"><span>Loading...</span></slot>
    </div>
    <!-- A disabled fieldset also locks the controls that have no read-only state (select, checkbox) -->
    <fieldset v-else-if="view.layout.value" style="display: contents" :disabled="readOnly">
      <div
          v-for="(group, groupIdx) in view.layout.value.groups"
          :key="groupIdx"
          class="dynamia-form-group"
      >
        <div v-if="group.label" class="dynamia-form-group-header">
          <span v-if="group.icon" :class="group.icon"/>
          <span>{{ group.label }}</span>
        </div>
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
                  :read-only="readOnly ?? false"
                  :model-value="view.getFieldValue(field.name)"
                  @update:model-value="val => view.setFieldValue(field.name, val)"
              />
              <span v-if="view.errors.value[field.name]" class="dynamia-field-error">
                {{ view.errors.value[field.name] }}
              </span>
            </div>
          </div>
        </div>
      </div>
    </fieldset>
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
import { useCrudOptions } from '../composables/useCrudOptions.js';
import { nextTick, provide, ref, watch } from 'vue';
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
}>();

const emit = defineEmits<{
  submit: [values: Record<string, unknown>];
  cancel: [];
}>();

const root = ref<HTMLFormElement>();

// whoever validated (this form, the CRUD buttons, the server), the focus goes to the first field with an error
watch(() => props.view.errors.value, async errors => {
  if (Object.keys(errors).length === 0) return;
  await nextTick();
  const invalid = [...root.value?.querySelectorAll<HTMLElement>('.dynamia-form-cell') ?? []]
    .find(cell => errors[cell.dataset['field'] ?? '']);
  invalid?.querySelector<HTMLElement>('input, select, textarea, button, [tabindex]')?.focus();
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
  .dynamia-form-group         — wrapper for each field group
  .dynamia-form-group-header  — group title bar  (contains icon + label)
  .dynamia-form-grid          — outer grid container (sets --columns CSS var)
  .dynamia-form-row           — one logical row inside a group
  .dynamia-form-cell          — single field cell  (has inline grid-column:span N)
  .dynamia-form-label         — <label> for a field
  .dynamia-required           — asterisk appended to required field labels
  .dynamia-field-error        — validation error message beneath a field
  .dynamia-form-actions       — actions / button bar at the bottom
-->

