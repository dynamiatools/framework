// VueCrudView: Vue-reactive extension of CrudView

import { ref, computed, watch } from 'vue';
import type { Ref, ComputedRef } from 'vue';
import { dataSetViewTypeOf, CrudView } from '@dynamia-tools/ui-core';
import type { TreeNode } from '@dynamia-tools/ui-core';
import type { CrudMode } from '@dynamia-tools/ui-core';
import type { ViewDescriptor, EntityMetadata } from '@dynamia-tools/sdk';
import { VueFormView } from './VueFormView.js';
import { VueTableView } from './VueTableView.js';
import { VueTreeView } from './VueTreeView.js';
import { vueDataSetViewRegistry } from './VueDataSetViewRegistry.js';
import { errorMessage } from '../utils/errorMessage.js';

/**
 * Vue-reactive extension of {@link CrudView}.
 * The concrete DataSetView is resolved from the descriptor param
 * `dataSetViewType` (default `'table'`) via {@link vueDataSetViewRegistry},
 * ensuring the dataset view is always a Vue-reactive instance.
 *
 * Use {@link tableView} / {@link treeView} to narrow `dataSetView` to its
 * concrete reactive type.
 *
 * Example:
 * <pre>{@code
 * const crud = new VueCrudView(descriptor, metadata);
 * await crud.initialize();
 * crud.startCreate();
 * }</pre>
 */
export class VueCrudView extends CrudView {
  /** Reactive CRUD mode */
  readonly mode: Ref<CrudMode> = ref('list');
  /** Reactive loading state */
  readonly isLoading: Ref<boolean> = ref(false);
  /** Reactive error message */
  readonly errorMessage: Ref<string | null> = ref(null);

  // Override with Vue-reactive subtypes.
  // Field initializers run after super(), so this.descriptor and
  // this.entityMetadata are already set by View's constructor.
  override readonly formView: VueFormView = new VueFormView(this.descriptor, this.entityMetadata);

  /** Vue-reactive DataSetView (VueTableView or VueTreeView depending on descriptor) */
  override readonly dataSetView: VueTableView | VueTreeView = (() => {
    const type = dataSetViewTypeOf(this.descriptor);
    return vueDataSetViewRegistry.resolve(type, this.descriptor, this.entityMetadata) as VueTableView | VueTreeView;
  })();

  // ── Narrowing getters ─────────────────────────────────────────────────────

  /** Returns `dataSetView` as {@link VueTableView}, or `null` if it is a tree */
  get tableView(): VueTableView | null {
    return this.dataSetView instanceof VueTableView ? this.dataSetView : null;
  }

  /** Returns `dataSetView` as {@link VueTreeView}, or `null` if it is a table */
  get treeView(): VueTreeView | null {
    return this.dataSetView instanceof VueTreeView ? this.dataSetView : null;
  }

  // ── Computed reactive state ───────────────────────────────────────────────

  /** Whether the form should be shown (create / edit mode) */
  readonly showForm: ComputedRef<boolean> = computed(() =>
    this.mode.value === 'create' || this.mode.value === 'edit',
  );

  /** Whether the dataset view should be shown (list mode) */
  readonly showDataSet: ComputedRef<boolean> = computed(() =>
    this.mode.value === 'list',
  );

  constructor(
    descriptor: ViewDescriptor,
    entityMetadata: EntityMetadata | null = null,
    formDescriptor?: ViewDescriptor,
    dataSetDescriptor?: ViewDescriptor,
  ) {
    super(descriptor, entityMetadata);
    // If a dedicated form descriptor is supplied (e.g. BookForm.yml, view: "form"),
    // replace the formView that the field initializer already created using the crud
    // descriptor. The crud descriptor has no fields / layout / fieldGroups.
    if (formDescriptor && formDescriptor !== descriptor) {
      (this as { formView: VueFormView }).formView = new VueFormView(formDescriptor, entityMetadata);
    }

    // Allow CRUD descriptor (actions/params) and dataset descriptor (table fields)
    // to be resolved independently.
    if (dataSetDescriptor) {
      const declared = dataSetViewTypeOf(descriptor);
      const dataSetViewType = declared === 'table' ? dataSetViewTypeOf(dataSetDescriptor) : declared;
      (this as { dataSetView: VueTableView | VueTreeView }).dataSetView =
        vueDataSetViewRegistry.resolve(dataSetViewType, dataSetDescriptor, entityMetadata) as VueTableView | VueTreeView;
    }

    // Loading the data again (search, paging, sorting, reload) leaves the error of an earlier operation behind.
    // `sync`, so that an error set right after a load is not cleared by it.
    watch(() => this.dataSetView.isLoading?.value, (loading) => {
      if (loading) this.errorMessage.value = null;
    }, { flush: 'sync' });
  }

  // ── Lifecycle ─────────────────────────────────────────────────────────────

  override async initialize(): Promise<void> {
    this.errorMessage.value = null;
    this.isLoading.value = true;
    try {
      await Promise.all([this.formView.initialize(), this.dataSetView.initialize()]);
      this.state.initialized = true;
    } catch (e) {
      this.errorMessage.value = errorMessage(e);
      throw e;
    } finally {
      this.isLoading.value = false;
    }
  }

  /** Reads the reactive mode (the parent reads a plain field), so computeds depending on the CRUD state re-run on a mode change. */
  override getMode(): CrudMode {
    return this.mode.value;
  }

  // ── Mode transitions ──────────────────────────────────────────────────────

  /** In a tree CRUD, whether {@link startCreate} creates under the selected node */
  newUnderSelection = false;

  override startCreate(): void {
    this.openCreate();
    const node = this.newUnderSelection ? this.treeView?.selectedNode.value : null;
    if (node) this.setNewParent(node);
  }

  private openCreate(): void {
    this.errorMessage.value = null;
    this.newParent.value = null;
    super.startCreate();
    this.formView.values.value = JSON.parse(JSON.stringify(this.defaults)) as Record<string, unknown>;
    this.mode.value = 'create';
  }

  /** In a tree CRUD, the node the record being created goes under; null for a root */
  readonly newParent: Ref<TreeNode | null> = ref(null);

  /** The property of a tree entity pointing to its parent */
  get parentName(): string {
    return String(this.descriptor.params['parentName'] ?? 'parent');
  }

  /** Starts creating a child of `node`: the form opens with it as the parent. */
  startCreateChild(node: TreeNode): void {
    this.openCreate();
    this.setNewParent(node);
  }

  private setNewParent(node: TreeNode): void {
    this.newParent.value = node;
    const id = /^\d+$/.test(node.id) ? Number(node.id) : node.id;
    this.formView.values.value = { ...this.formView.values.value, [this.parentName]: { id, name: node.label } };
  }

  override startEdit(entity: unknown): void {
    this.errorMessage.value = null;
    this.newParent.value = null;
    super.startEdit(entity);
    this.mode.value = 'edit';
  }

  override cancelEdit(): void {
    super.cancelEdit();
    this.mode.value = 'list';
  }

  /** Writes the current user may do on this page; all until the server says otherwise */
  readonly operations: Ref<{ create: boolean; update: boolean; delete: boolean }> = ref({ create: true, update: true, delete: true });
  /** Values a new record starts with */
  defaults: Record<string, unknown> = {};

  /** Every record of the current search and filters, to export them; set by whoever loads the data */
  exportRows: (() => Promise<unknown[]>) | null = null;

  /**
   * Set when the server publishes the actions of this page: its virtual path and the ids of those actions, which run
   * against the page endpoint.
   */
  pageActions: { page: string; ids: Set<string> } | null = null;

  /** Whether the advanced search panel is open, at the left of the table */
  readonly filtersOpen: Ref<boolean> = ref(false);

  /** `view: entityfilters` of the entity; without it the advanced search uses the columns of the table */
  filtersDescriptor: ViewDescriptor | null = null;

  /** What the server answered to the last save */
  lastSaved: unknown = null;

  override async save(): Promise<void> {
    if (this.isLoading.value) return; // a second click while the first save is still running
    this.errorMessage.value = null;
    this.isLoading.value = true;
    try {
      await super.save();
      this.mode.value = 'list';
    } catch (e) {
      this.errorMessage.value = errorMessage(e);
      throw e;
    } finally {
      this.isLoading.value = false;
    }
  }

  override async delete(entity: unknown): Promise<void> {
    this.errorMessage.value = null;
    this.isLoading.value = true;
    try {
      await super.delete(entity);
    } catch (e) {
      this.errorMessage.value = errorMessage(e);
      throw e;
    } finally {
      this.isLoading.value = false;
    }
  }
}
