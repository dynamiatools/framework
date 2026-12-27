// VueTableView: Vue-reactive extension of TableView

import { ref, computed } from 'vue';
import type { Ref, ComputedRef } from 'vue';
import { TableView, FieldResolver } from '@dynamia-tools/ui-core';
import type { ResolvedField, TableState } from '@dynamia-tools/ui-core';
import type { CrudPageable } from '@dynamia-tools/sdk';
import type { ViewDescriptor, EntityMetadata } from '@dynamia-tools/sdk';

/**
 * Vue-reactive extension of TableView.
 * Exposes reactive refs for rows, columns and pagination.
 *
 * Example:
 * <pre>{@code
 * const table = new VueTableView(descriptor, metadata);
 * await table.initialize();
 * await table.load();
 * }</pre>
 */
export class VueTableView extends TableView {
  /** Reactive table rows */
  readonly rows: Ref<unknown[]> = ref([]);
  /** Reactive pagination info */
  readonly pagination: Ref<CrudPageable | null> = ref(null);
  /** Reactive loading state */
  readonly isLoading: Ref<boolean> = ref(false);
  /** Reactive selected item */
  readonly selectedItem: Ref<unknown> = ref(null);
  /** Reactive sort field */
  readonly sortField: Ref<string | null> = ref(null);
  /** Reactive sort direction */
  readonly sortDir: Ref<'asc' | 'desc' | null> = ref(null);
  /** Reactive search query */
  readonly searchQuery: Ref<string> = ref('');
  /** Reactive initialized flag */
  readonly isInitialized: Ref<boolean> = ref(false);

  /** Footer totals of the whole query, by field name */
  readonly totals: Ref<Record<string, unknown>> = ref({});

  private readonly _columnsRef: Ref<ResolvedField[]> = ref([]);

  /** Reactive computed columns */
  readonly columns: ComputedRef<ResolvedField[]> = computed(() => this._columnsRef.value);

  constructor(descriptor: ViewDescriptor, entityMetadata: EntityMetadata | null = null) {
    super(descriptor, entityMetadata);
  }

  override async initialize(): Promise<void> {
    this._columnsRef.value = FieldResolver.resolveFields(this.descriptor, this.entityMetadata);
    // The default order of the descriptor (`id desc`, or a list) is applied by the server. Only when it is a single
    // column is it also the state of the header, so the arrow shows it and a click reverses it.
    const [orderBy, direction, ...more] = String(this.descriptor.params?.['orderBy'] ?? '').trim().split(/\s+/);
    if (orderBy && more.length === 0 && (!direction || /^(asc|desc)$/i.test(direction))
      && this._columnsRef.value.some(column => column.name === orderBy && column.resolvedVisible)) {
      this.state.sortField = orderBy;
      this.state.sortDir = direction?.toLowerCase() === 'desc' ? 'desc' : 'asc';
      this.sortField.value = this.state.sortField;
      this.sortDir.value = this.state.sortDir;
    }
    this.isInitialized.value = true;
    this.state.initialized = true;
  }

  /** The columns resolved by {@link initialize}, which keeps them in its own ref instead of the base class field. */
  override getResolvedColumns(): ResolvedField[] {
    return this._columnsRef.value;
  }

  override async load(params: Record<string, unknown> = {}): Promise<void> {
    this.isLoading.value = true;
    try {
      await super.load(params);
      this.rows.value = [...super.getRows()];
      this.pagination.value = super.getPagination();
      this.totals.value = super.getTotals();
    } finally {
      this.isLoading.value = false;
    }
  }

  override setSource(source: unknown): void {
    super.setSource(source);
    if (Array.isArray(source)) {
      this.rows.value = source;
    }
  }

  override selectRow(row: unknown): void {
    super.selectRow(row);
    this.selectedItem.value = row;
  }

  override async sort(field: string): Promise<void> {
    await super.sort(field);
    const tableState = super.getState() as TableState;
    this.sortField.value = tableState.sortField ?? null;
    this.sortDir.value = tableState.sortDir ?? null;
  }

  override async search(query: string): Promise<void> {
    this.searchQuery.value = query;
    await super.search(query);
  }
}
