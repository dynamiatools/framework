<!-- Table.vue: Thin wrapper for rendering a TableView with columns, rows, and pagination -->
<template>
  <div class="dynamia-table">
    <div v-if="view.isLoading.value" class="dynamia-table-loading">
      <slot name="loading"><span>{{ labels.loading }}</span></slot>
    </div>
    <div v-else class="dynamia-table-scroll">
    <table class="dynamia-table-grid">
      <thead>
        <tr>
          <th v-if="rowNumbers" class="dynamia-table-header dynamia-table-row-number">#</th>
          <th
            v-for="col in view.columns.value"
            :key="col.name"
            class="dynamia-table-header"
            v-bind="columnAttrs(col, 'header')"
            @click="sort(col)"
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
          @contextmenu="emit('context', row, $event)"
        >
          <td v-if="rowNumbers" class="dynamia-table-cell dynamia-table-row-number">{{ firstNumber + index }}</td>
          <td
            v-for="col in view.columns.value"
            :key="col.name"
            class="dynamia-table-cell"
            v-bind="columnAttrs(col, 'cell')"
          >
            <slot :name="`cell-${col.name}`" :row="row" :col="col">
              <ListCell :row="row" :field="col" />
            </slot>
          </td>
          <td v-if="$slots['actions']" class="dynamia-table-actions-cell">
            <slot name="actions" :row="row" />
          </td>
        </tr>
        <tr v-if="view.rows.value.length === 0">
          <td :colspan="view.columns.value.length + ($slots['actions'] ? 1 : 0) + (rowNumbers ? 1 : 0) + 1" class="dynamia-table-empty">
            <slot name="empty"><span>{{ labels.empty }}</span></slot>
          </td>
        </tr>
      </tbody>
      <tfoot v-if="hasFooter">
        <tr class="dynamia-table-footer">
          <td v-if="rowNumbers" class="dynamia-table-footer-cell dynamia-table-row-number" />
          <td
            v-for="col in view.columns.value"
            :key="col.name"
            class="dynamia-table-footer-cell"
            v-bind="columnAttrs(col, 'footer')"
          >{{ footerText(col) }}</td>
          <td v-if="$slots['actions']" class="dynamia-table-footer-cell" />
        </tr>
      </tfoot>
    </table>
    </div>
    <!-- Pagination -->
    <div v-if="view.pagination.value" class="dynamia-table-pagination">
      <!-- As the ZK paging: first, previous, the page of how many, next and last; the records shown at the right -->
      <template v-if="view.pagination.value.totalSize > 0">
        <button type="button" class="dynamia-table-page-first" :aria-label="labels.firstPage" :title="labels.firstPage" :disabled="view.pagination.value.page <= 1" @click="goTo(1)">«</button>
        <button type="button" class="dynamia-table-page-previous" :aria-label="labels.previousPage" :title="labels.previousPage" :disabled="view.pagination.value.page <= 1" @click="goTo(view.pagination.value.page - 1)">‹</button>
        <input
          type="text"
          inputmode="numeric"
          class="dynamia-table-page-number"
          :aria-label="labels.pageNumber"
          :size="String(view.pagination.value.pagesNumber).length + 1"
          :value="view.pagination.value.page"
          @change="typePage"
          @keydown.enter.prevent="typePage"
        />
        <span class="dynamia-table-pages">/ {{ view.pagination.value.pagesNumber }}</span>
        <button type="button" class="dynamia-table-page-next" :aria-label="labels.nextPage" :title="labels.nextPage" :disabled="view.pagination.value.page >= view.pagination.value.pagesNumber" @click="goTo(view.pagination.value.page + 1)">›</button>
        <button type="button" class="dynamia-table-page-last" :aria-label="labels.lastPage" :title="labels.lastPage" :disabled="view.pagination.value.page >= view.pagination.value.pagesNumber" @click="goTo(view.pagination.value.pagesNumber)">»</button>
        <span class="dynamia-table-total">[ {{ view.pagination.value.firstResult + 1 }} - {{ view.pagination.value.firstResult + view.rows.value.length }} / {{ view.pagination.value.totalSize }} ]</span>
      </template>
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
import { ListCell } from './ListCell.js';
import { columnAttrs } from './columnAttrs.js';
import { resolveConverter, type ResolvedField } from '@dynamia-tools/ui-core';
import { useCrudOptions } from '../composables/useCrudOptions.js';

const emit = defineEmits<{
  open: [row: unknown];
  /** Context menu asked on a row; the browser menu stays unless the listener prevents it */
  context: [row: unknown, event: MouseEvent];
}>();

const props = defineProps<{
  /** The VueTableView instance to render */
  view: VueTableView;
  /** Whether the table is in read-only mode */
  readOnly?: boolean;
}>();

const { labels, pageSizes, format } = useCrudOptions();

function sort(column: ResolvedField) {
  if (String(column.params?.['sortable']) !== 'false') void props.view.sort(column.name);
}

type Footer = { function?: string; functionConverter?: string; label?: string };
const footerOf = (column: ResolvedField) => column.params?.['footer'] as Footer | undefined;
const hasFooter = computed(() => props.view.columns.value.some(column => footerOf(column)));
/** The label of the footer and the total of its function, over every record of the search and not only the page */
function footerText(column: ResolvedField): string {
  const footer = footerOf(column);
  if (!footer) return '';
  const value = footer.function === 'count' ? props.view.pagination.value?.totalSize : props.view.totals.value[column.name];
  if (value === undefined || value === null) return footer.label ?? '';
  const converter = resolveConverter(footer.functionConverter ?? (column.params?.['converter'] as string | undefined));
  const text = converter && footer.function !== 'count' ? converter(value, { ...format, ...column.params }) : String(value);
  return [footer.label, text].filter(Boolean).join(' ');
}

function goTo(page: number) {
  void props.view.load({ page });
}
function typePage(event: Event) {
  const box = event.target as HTMLInputElement;
  const { page, pagesNumber } = props.view.pagination.value!;
  const typed = Math.round(Number(box.value));
  const target = Number.isFinite(typed) && box.value.trim() !== '' ? Math.min(Math.max(typed, 1), pagesNumber) : page;
  box.value = String(target);
  if (target !== page) goTo(target);
}
/** `params.showRowNumber` of the table descriptor: the `#` column of ZK, counted across pages */
const rowNumbers = computed(() => String(props.view.descriptor.params?.['showRowNumber']) === 'true');
const firstNumber = computed(() => (props.view.pagination.value?.firstResult ?? 0) + 1);
// The size in use is one of the choices even when the server default is another one
const sizeOptions = computed(() => {
  const current = props.view.pagination.value?.pageSize;
  if (pageSizes.length === 0 || !current) return pageSizes;
  return [...new Set([...pageSizes, current])].sort((a, b) => a - b);
});
</script>
