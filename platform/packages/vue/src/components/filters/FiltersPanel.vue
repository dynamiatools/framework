<!-- FiltersPanel.vue: the advanced search of a list, the panel of ZK at the left of the table -->
<template>
  <aside class="dynamia-filters" :class="{ 'dynamia-filters--collapsed': collapsed }" :aria-label="labels.filtersTitle">
    <header class="dynamia-filters-header">
      <span v-show="!collapsed" class="dynamia-filters-title">{{ labels.filtersTitle }}</span>
      <button
        type="button"
        class="dynamia-filters-toggle"
        :aria-expanded="!collapsed"
        :aria-label="collapsed ? labels.filtersExpand : labels.filtersCollapse"
        :title="collapsed ? labels.filtersExpand : labels.filtersCollapse"
        @click="collapsed = !collapsed"
      >{{ collapsed ? '»' : '«' }}</button>
    </header>
    <form v-show="!collapsed" class="dynamia-filters-form" novalidate @submit.prevent="search">
      <div class="dynamia-filters-fields">
        <div
          v-for="field in fields"
          :key="field.name"
          class="dynamia-filters-field"
          :data-filter="field.name"
          role="group"
          :aria-label="field.label"
        >
          <span class="dynamia-filters-label">{{ field.label }}<span v-if="field.required" class="dynamia-required" aria-hidden="true">*</span></span>

          <template v-if="field.kind === 'range' || field.kind === 'atLeast' || field.kind === 'atMost'">
            <template v-if="field.numeric">
              <input
                v-for="end in ends(field)"
                :key="end"
                type="number"
                step="any"
                :id="`dynamia-filter-${field.name}-${end}`"
                :placeholder="end === 'from' ? labels.from : labels.to"
                :aria-label="`${field.label} ${end === 'from' ? labels.from : labels.to}`"
                :value="values[field.name]![end] ?? ''"
                @input="values[field.name]![end] = ($event.target as HTMLInputElement).value"
              />
            </template>
            <Field
              v-for="end in field.numeric ? [] : ends(field)"
              :key="end"
              :field="field.input"
              :model-value="values[field.name]![end]"
              :id="`dynamia-filter-${field.name}-${end}`"
              :placeholder="end === 'from' ? labels.from : labels.to"
              :aria-label="`${field.label} ${end === 'from' ? labels.from : labels.to}`"
              @update:model-value="values[field.name]![end] = $event"
            />
          </template>

          <select
            v-else-if="field.kind === 'boolean' || field.kind === 'choice'"
            :id="`dynamia-filter-${field.name}`"
            :aria-label="field.label"
            :value="values[field.name]!.value ?? ''"
            @change="values[field.name]!.value = ($event.target as HTMLSelectElement).value"
          >
            <option value="">---</option>
            <template v-if="field.kind === 'boolean'">
              <option value="true">{{ labels.yes }}</option>
              <option value="false">{{ labels.no }}</option>
            </template>
            <option v-for="choice in field.choices" v-else :key="choice" :value="choice">{{ choice }}</option>
          </select>

          <div v-else-if="field.kind === 'choices'" class="dynamia-filters-choices">
            <label v-for="choice in field.choices" :key="choice" class="dynamia-filters-choice">
              <input v-model="(values[field.name]!.value as string[])" type="checkbox" :value="choice" />
              <span>{{ choice }}</span>
            </label>
          </div>

          <Field
            v-else
            :field="field.input"
            :model-value="values[field.name]!.value"
            :aria-label="field.label"
            @update:model-value="values[field.name]!.value = $event"
          />
        </div>
      </div>
      <div class="dynamia-filters-footer">
        <button type="submit" class="dynamia-filters-search">
          <i class="dynamia-action-icon fa fa-filter" aria-hidden="true" /><span>{{ labels.filtersSearch }}</span>
        </button>
      </div>
    </form>
  </aside>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watchEffect } from 'vue';
import type { VueCrudView } from '../../views/VueCrudView.js';
import { useCrudOptions } from '../../composables/useCrudOptions.js';
import { errorMessage } from '../../utils/errorMessage.js';
import Field from '../Field.vue';
import { treeColumns } from '../treeColumns.js';
import { searchFields, toFilter, toSearchValue, type SearchField, type SearchValue } from './searchFields.js';

const props = defineProps<{ view: VueCrudView }>();

const { labels } = useCrudOptions();
const collapsed = ref(false);
// A table or a tree: both take filters; a tree searches among the columns of its own view
const dataSet = computed(() => props.view.tableView ?? props.view.treeView!);
const fields = computed(() => searchFields(
  props.view.tableView ? props.view.tableView.columns.value : treeColumns(props.view.treeView!),
  props.view.filtersDescriptor,
));

const values = reactive<Record<string, SearchValue>>({});
// The columns can be resolved after the panel is created; what was typed is kept
watchEffect(() => {
  const applied = dataSet.value.getFilters();
  for (const field of fields.value) values[field.name] ??= toSearchValue(field, applied[field.name]);
});

const ends = (field: SearchField): Array<'from' | 'to'> =>
  field.kind === 'atLeast' ? ['from'] : field.kind === 'atMost' ? ['to'] : ['from', 'to'];

async function search() {
  const filters: Record<string, unknown> = {};
  for (const field of fields.value) {
    const filter = toFilter(field, values[field.name] ?? {});
    if (filter) filters[field.name] = filter;
  }
  try {
    await dataSet.value.setFilters(filters);
  } catch (e) {
    props.view.errorMessage.value = errorMessage(e);
  }
}
</script>
