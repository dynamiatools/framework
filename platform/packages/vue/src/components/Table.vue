<!-- Table.vue: Thin wrapper for rendering a TableView with columns, rows, and pagination -->
<template>
  <div class="dynamia-table">
    <div v-if="view.isLoading.value" class="dynamia-table-loading">
      <slot name="loading"><span>{{ labels.loading }}</span></slot>
    </div>
    <table v-else class="dynamia-table-grid">
      <thead>
        <tr>
          <th
            v-for="col in view.columns.value"
            :key="col.name"
            class="dynamia-table-header"
            @click="view.sort(col.name)"
          >
            {{ col.resolvedLabel }}
            <span v-if="view.sortField.value === col.name" class="dynamia-table-sort">
              {{ view.sortDir.value === 'asc' ? '↑' : '↓' }}
            </span>
          </th>
          <th v-if="$slots['actions']" class="dynamia-table-actions-header"><span class="dynamia-sr-only">{{ labels.actions }}</span></th>
        </tr>
      </thead>
      <tbody>
        <tr
          v-for="(row, index) in view.rows.value"
          :key="index"
          class="dynamia-table-row"
          :class="{ 'dynamia-table-row-selected': view.selectedItem.value === row }"
          @click="view.selectRow(row)"
          @dblclick="emit('open', row)"
        >
          <td
            v-for="col in view.columns.value"
            :key="col.name"
            class="dynamia-table-cell"
          >
            <slot :name="`cell-${col.name}`" :row="row" :col="col">
              <Field
                v-if="isCellComponent(col)"
                :field="col"
                :model-value="getPath(row, col.name)"
                read-only
              />
              <template v-else>{{ cellValue(row, col) }}</template>
            </slot>
          </td>
          <td v-if="$slots['actions']" class="dynamia-table-actions-cell">
            <slot name="actions" :row="row" />
          </td>
        </tr>
        <tr v-if="view.rows.value.length === 0">
          <td :colspan="view.columns.value.length + ($slots['actions'] ? 1 : 0)" class="dynamia-table-empty">
            <slot name="empty"><span>{{ labels.empty }}</span></slot>
          </td>
        </tr>
      </tbody>
    </table>
    <!-- Pagination -->
    <div v-if="view.pagination.value" class="dynamia-table-pagination">
      <button type="button" :aria-label="labels.previousPage" :disabled="view.pagination.value.page <= 1" @click="view.prevPage()">←</button>
      <span>{{ view.pagination.value.page }} / {{ Math.max(view.pagination.value.pagesNumber, 1) }}</span>
      <button type="button" :aria-label="labels.nextPage" :disabled="view.pagination.value.page >= view.pagination.value.pagesNumber" @click="view.nextPage()">→</button>
      <select
        v-if="sizeOptions.length > 0"
        class="dynamia-table-page-size"
        :aria-label="labels.pageSize"
        :value="view.pagination.value.pageSize"
        @change="view.setPageSize(Number(($event.target as HTMLSelectElement).value))"
      >
        <option v-for="size in sizeOptions" :key="size" :value="size">{{ size }}</option>
      </select>
    </div>
  </div>
</template>

<script setup lang="ts">
import type { VueTableView } from '../views/VueTableView.js';
import { computed } from 'vue';
import Field from './Field.vue';
import { getPath } from '@dynamia-tools/ui-core';
import { cellValue } from './cellValue.js';
import { isCellComponent } from './fields/fieldComponents.js';
import { useCrudOptions } from '../composables/useCrudOptions.js';

const emit = defineEmits<{ open: [row: unknown] }>();

const props = defineProps<{
  /** The VueTableView instance to render */
  view: VueTableView;
  /** Whether the table is in read-only mode */
  readOnly?: boolean;
}>();

const { labels, pageSizes } = useCrudOptions();
// The size in use is one of the choices even when the server default is another one
const sizeOptions = computed(() => {
  const current = props.view.pagination.value?.pageSize;
  if (pageSizes.length === 0 || !current) return pageSizes;
  return [...new Set([...pageSizes, current])].sort((a, b) => a - b);
});
</script>
