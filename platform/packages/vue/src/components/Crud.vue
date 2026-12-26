<!-- Crud.vue: CRUD component orchestrating DataSetView (Table or Tree) + Form + Actions -->
<template>
  <div class="dynamia-crud">
    <div v-if="view.showDataSet.value || (!toolbarRowActions && toolbarActions.length > 0)" class="dynamia-crud-toolbar">
      <slot name="toolbar">
        <template v-if="!desktop">
          <button
            v-if="canCreate && view.showDataSet.value && !hasCreateAction"
            type="button"
            class="dynamia-crud-new-btn"
            @click="view.startCreate()"
          >
            {{ labels.newEntity }}
          </button>
          <Actions
            :actions="toolbarActions"
            v-bind="actionProps"
            @action="handleAction"
            @action-executed="emit('action-executed', $event)"
            @action-response="emit('action-response', $event)"
            @action-error="emit('action-error', $event)"
          />
          <template v-if="view.showDataSet.value && view.treeView?.lazy">
            <button
              v-if="canCreate"
              type="button"
              class="dynamia-crud-new-child"
              :disabled="!view.treeView.selectedNode.value"
              @click="view.startCreateChild(view.treeView.selectedNode.value!)"
            >
              {{ labels.newChild }}
            </button>
            <button type="button" class="dynamia-crud-refresh" @click="refreshBranch">{{ labels.refresh }}</button>
          </template>
        </template>
        <!-- One row in the order of the ZK CRUD: new, the selected record, filters, export, page actions, search -->
        <template v-else>
          <button
            v-if="canCreate && !hasCreateAction"
            type="button"
            class="dynamia-crud-new-btn"
            @click="view.startCreate()"
          >
            {{ labels.newEntity }}
          </button>
          <Actions
            v-if="createActions.length > 0"
            :actions="createActions"
            v-bind="actionProps"
            @action="handleAction"
            @action-executed="emit('action-executed', $event)"
            @action-response="emit('action-response', $event)"
            @action-error="emit('action-error', $event)"
          />
          <!-- The actions of the selected record; a disabled fieldset disables its buttons -->
          <fieldset class="dynamia-crud-selection" :disabled="!selected">
            <button
              v-if="viewAndExport"
              type="button"
              class="dynamia-row-action-view"
              :title="labels.view"
              :aria-label="labels.view"
              @click="openView(selected)"
            >
              <i class="dynamia-action-icon fa fa-info-circle" aria-hidden="true" />
            </button>
            <Actions
              v-if="otherRowActions.length > 0"
              :actions="otherRowActions"
              v-bind="selectionProps"
              @action-executed="emit('action-executed', $event)"
              @action-response="emit('action-response', $event)"
              @action-error="emit('action-error', $event)"
            />
            <button
              v-if="!readOnly && operations.update && !hasEditAction"
              type="button"
              class="dynamia-row-action-edit"
              :title="labels.edit ?? 'Edit'"
              :aria-label="labels.edit ?? 'Edit'"
              @click="view.startEdit(selected)"
            >
              <i class="dynamia-action-icon fa fa-pencil-alt" aria-hidden="true" />
            </button>
            <Actions
              v-if="editAndDeleteActions.length > 0"
              :actions="editAndDeleteActions"
              v-bind="selectionProps"
              @action-executed="emit('action-executed', $event)"
              @action-response="emit('action-response', $event)"
              @action-error="emit('action-error', $event)"
            />
          </fieldset>
          <Actions
            v-if="filterActions.length > 0"
            :actions="filterActions"
            v-bind="actionProps"
            @action="handleAction"
            @action-executed="emit('action-executed', $event)"
            @action-response="emit('action-response', $event)"
            @action-error="emit('action-error', $event)"
          />
          <!-- What the application adds for the selected record -->
          <fieldset class="dynamia-crud-selection" :disabled="!selected">
            <slot name="selection-actions" :row="selected" />
          </fieldset>
          <button
            v-if="canExport"
            type="button"
            class="dynamia-crud-export"
            :disabled="exporting"
            @click="exportList"
          >
            <i class="dynamia-action-icon fa fa-file-export" aria-hidden="true" />
            <span>{{ labels.export }}</span>
          </button>
          <Actions
            v-if="otherToolbarActions.length > 0"
            :actions="otherToolbarActions"
            v-bind="actionProps"
            @action="handleAction"
            @action-executed="emit('action-executed', $event)"
            @action-response="emit('action-response', $event)"
            @action-error="emit('action-error', $event)"
          />
          <button
            v-if="view.treeView?.lazy"
            type="button"
            class="dynamia-crud-refresh"
            :title="labels.refresh"
            :aria-label="labels.refresh"
            @click="refreshBranch"
          >
            <i class="dynamia-action-icon fa fa-redo" aria-hidden="true" />
          </button>
          <!-- What the application adds at the end, e.g. comments of the selected record -->
          <fieldset class="dynamia-crud-selection" :disabled="!selected">
            <slot name="toolbar-end" :row="selected" />
          </fieldset>
          <input
            v-if="searchable"
            type="search"
            class="dynamia-crud-search"
            :placeholder="labels.search"
            :aria-label="labels.search"
            :value="searchable.getSearchQuery()"
            @keydown.enter.prevent="search"
            @search="search"
          />
        </template>
      </slot>
    </div>

    <!-- Error banner -->
    <div v-if="view.errorMessage.value" class="dynamia-crud-error">
      {{ view.errorMessage.value }}
    </div>

    <!-- Dataset view (list mode): the advanced search, when open, is at the left and pushes the table -->
    <div v-if="view.showDataSet.value" class="dynamia-crud-body" style="display: flex; flex: 1 1 auto; min-width: 0; min-height: 0">
      <FiltersPanel v-if="(view.tableView || view.treeView) && view.filtersOpen.value" :view="view" />
      <!-- Table view (default) -->
      <Table
        style="flex: 1 1 auto; min-width: 0"
        v-if="view.dataSetView.isTableView()"
        :class="sizingClass(view.tableView!.descriptor)"
        :view="view.tableView!"
        :read-only="readOnly ?? false"
        @open="openRow"
        @context="handleRowContext"
      >
        <template v-if="!toolbarRowActions" #actions="{ row }">
          <slot name="row-actions" :row="row">
            <RowActions
              v-if="!readOnly"
              :row="row"
              :actions="menuActions"
              :show-edit="!hasEditAction"
              :view="view"
              :client="client"
              :auto-execute="autoExecuteActions"
              :entity-class-name="view.getEntityClassName() ?? undefined"
              :edit-label="editLabel ?? labels.edit"
              :more-label="moreLabel ?? labels.more"
              @edit="view.startEdit($event)"
              @action-executed="emit('action-executed', $event)"
              @action-response="emit('action-response', $event)"
              @action-error="emit('action-error', $event)"
            />
          </slot>
        </template>
      </Table>

      <!-- Tree view -->
      <Tree
        style="flex: 1 1 auto; min-width: 0"
        v-else-if="view.dataSetView.isTreeView()"
        ref="treeRef"
        :class="sizingClass(view.treeView!.descriptor)"
        :view="view.treeView!"
        :read-only="readOnly ?? false"
        :root-label="rootLabel"
        @select="handleTreeSelect"
        @open="openRow($event.data ?? $event)"
        @context="handleNodeContext"
      >
        <template v-if="!toolbarRowActions" #actions="{ node }">
          <slot name="node-actions" :node="node">
            <RowActions
              v-if="!readOnly"
              :row="node.data ?? node"
              :actions="menuActions"
              :show-edit="!hasEditAction"
              :view="view"
              :client="client"
              :auto-execute="autoExecuteActions"
              :entity-class-name="view.getEntityClassName() ?? undefined"
              :edit-label="editLabel"
              :more-label="moreLabel"
              @edit="view.startEdit($event)"
              @action-executed="emit('action-executed', $event)"
              @action-response="emit('action-response', $event)"
              @action-error="emit('action-error', $event)"
            />
          </slot>
        </template>
      </Tree>
    </div>

    <!-- Right-click menu of the desktop layout: what the toolbar offers for the selected record -->
    <RowContextMenu v-if="toolbarRowActions" ref="contextMenu">
      <template v-for="(section, index) in menuSections()" :key="section.key">
        <div v-if="index > 0" class="dynamia-menu-separator" role="separator" />
        <slot v-if="section.slot" :name="section.slot" :row="selected" />
        <template v-for="item in section.items" :key="item.key">
          <Actions
            v-if="item.action"
            class="dynamia-row-menu-item"
            :class="{ 'dynamia-row-menu-item-danger': isDeleteCrudAction(item.action) }"
            :actions="[item.action]"
            v-bind="selectionProps"
            @action-executed="emit('action-executed', $event)"
            @action-response="emit('action-response', $event)"
            @action-error="emit('action-error', $event)"
          />
          <div v-else-if="item.key === 'view'" class="dynamia-row-menu-item">
            <button type="button" class="dynamia-action-btn dynamia-row-action-view" @click="openView(selected)">
              <i class="dynamia-action-icon fa fa-info-circle" aria-hidden="true" /><span>{{ labels.view }}</span>
            </button>
          </div>
          <div v-else class="dynamia-row-menu-item">
            <button type="button" class="dynamia-action-btn dynamia-row-action-edit" @click="view.startEdit(selected)">
              <i class="dynamia-action-icon fa fa-pencil-alt" aria-hidden="true" /><span>{{ labels.edit ?? 'Edit' }}</span>
            </button>
          </div>
        </template>
      </template>
    </RowContextMenu>

    <!-- Form view (create / edit mode) -->
    <slot v-if="view.showForm.value" name="form" :view="view" :read-only="formReadOnly" :close="closeForm">
      <Form
        :view="view.formView"
        :read-only="formReadOnly"
        :saving="view.isLoading.value"
        :title="formShortcuts ? formTitle : undefined"
        @submit="handleSave"
        @cancel="closeForm"
      >
        <template v-if="formShortcuts" #actions>
          <template v-if="!formReadOnly">
            <button type="submit" class="dynamia-form-save" :disabled="view.isLoading.value">
              <i class="dynamia-action-icon fa fa-save" aria-hidden="true" /><span>{{ labels.save }}</span>
            </button>
            <button type="button" class="dynamia-form-save-edit" :disabled="view.isLoading.value" @click="saveAnd('edit')">
              <i class="dynamia-action-icon fa fa-save" aria-hidden="true" /><span>{{ labels.saveAndEdit }}</span>
            </button>
            <button v-if="canCreate" type="button" class="dynamia-form-save-new" :disabled="view.isLoading.value" @click="saveAnd('new')">
              <i class="dynamia-action-icon fa fa-save" aria-hidden="true" /><span>{{ labels.saveAndNew }}</span>
            </button>
          </template>
          <slot v-if="!formReadOnly" name="form-actions" :view="view.formView" :mode="view.mode.value" />
          <button type="button" class="dynamia-form-cancel" @click="closeForm">
            <i class="dynamia-action-icon fa fa-ban" aria-hidden="true" /><span>{{ labels.cancel }}</span>
          </button>
        </template>
      </Form>
    </slot>

    <div v-if="view.isLoading.value" class="dynamia-crud-loading">
      <slot name="loading"><span>{{ labels.saving }}</span></slot>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useSlots, watch, watchEffect } from 'vue';
import { plainValue } from './cellValue.js';
import FiltersPanel from './filters/FiltersPanel.vue';
import { downloadText, toCsv } from './csv.js';
import { treeColumns } from './treeColumns.js';
import type { ActionMetadata, DynamiaClient } from '@dynamia-tools/sdk';
import { ClientActionRegistry, recordName, type ActionExecutionErrorEvent, type ActionExecutionEvent, type TreeNode } from '@dynamia-tools/ui-core';
import type { VueCrudView } from '../views/VueCrudView.js';
import Form from './Form.vue';
import Table from './Table.vue';
import { sizingClass } from './columnAttrs.js';
import Tree from './Tree.vue';
import Actions from './Actions.vue';
import RowActions from './RowActions.vue';
import RowContextMenu from './RowContextMenu.vue';
import {
  isCancelCrudAction,
  isCreateCrudAction,
  isDeleteCrudAction,
  isEditCrudAction,
  isSaveCrudAction,
  matchesActionIdentity,
} from '../actions/crudActionUtils.js';
import { useCrudOptions } from '../composables/useCrudOptions.js';
import { errorMessage } from '../utils/errorMessage.js';

const props = withDefaults(defineProps<{
  /** The VueCrudView instance to render */
  view: VueCrudView;
  /** Whether in read-only mode */
  readOnly?: boolean;
  /** Actions to show in the toolbar */
  actions?: ActionMetadata[];
  /** DynamiaClient used for automatic action execution */
  client?: DynamiaClient;
  /** Enables automatic SDK execution for non-local actions */
  autoExecuteActions?: boolean;
  /** Accessible label of the row edit button (defaults to the built-in English text) */
  editLabel?: string | undefined;
  /** Accessible label of the row "more actions" menu button (defaults to the built-in English text) */
  moreLabel?: string | undefined;
}>(), { readOnly: false, autoExecuteActions: false });

const emit = defineEmits<{
  save: [data: Record<string, unknown>];
  delete: [entity: unknown];
  select: [entity: unknown];
  action: [action: ActionMetadata];
  'action-executed': [action: ActionMetadata];
  'action-response': [event: ActionExecutionEvent];
  'action-error': [event: ActionExecutionErrorEvent];
}>();

const resolvedActions = computed(() => {
  const mergedActions = new Map<string, ActionMetadata>();

  for (const action of props.view.entityMetadata?.actions ?? []) {
    mergedActions.set(action.id, action);
  }

  for (const action of props.actions ?? []) {
    mergedActions.set(action.id, action);
  }

  // Stable sort: actions with the same position keep the order the server (or the caller) gave them.
  const sorted = Array.from(mergedActions.values()).sort((a, b) => (a.position ?? 0) - (b.position ?? 0));
  return props.view.resolveActions(sorted);
});

/**
 * A crud action of the server with no renderer of its own (`Delete`, `View`, the ones of the extensions) works on one
 * row, so it goes to the row menu. The rest stay in the toolbar: the ones that need no row (`New`, the search box and
 * the filters, which draw themselves with a renderer) and the ones that are not crud actions.
 */
const { labels, toolbarRowActions, formShortcuts, viewAndExport } = useCrudOptions();
const selected = computed(() => {
  const tree = props.view.treeView;
  if (tree) return tree.selectedNode.value ? tree.selectedNode.value.data ?? tree.selectedNode.value : null;
  const row = props.view.tableView?.selectedItem.value;
  // A row of a previous page or search is no longer selected
  return row && props.view.tableView?.rows.value.includes(row) ? row : null;
});
/** The entity as ZK names it: the localized name of the server, else the class name split into words */
const entityName = computed(() => {
  const metadata = props.view.entityMetadata as { name?: string; localizedName?: string } | null;
  return metadata?.localizedName ?? (metadata?.name ?? '').replace(/([\p{Ll}\d])(\p{Lu})/gu, '$1 $2');
});
/** The record as ZK titles it when seeing it: its name, when the loaded values carry one */
const viewedName = computed(() => recordName(props.view.formView.values.value as Record<string, unknown>));
const formTitle = computed(() => {
  if (viewing.value && viewedName.value) return viewedName.value;
  const verb = viewing.value ? labels.view : props.view.mode.value === 'create' ? labels.createTitle : labels.editTitle;
  return `${verb} ${entityName.value}`.trim();
});

// With the row actions in the toolbar, "New" on a tree creates under the selected record, as ZK does
watchEffect(() => { props.view.newUnderSelection = toolbarRowActions; });

// ── Toolbar of the desktop layout ───────────────────────────────────────────

const desktop = computed(() => toolbarRowActions && props.view.showDataSet.value);
const actionProps = computed(() => ({
  view: props.view,
  client: props.client,
  autoExecute: props.autoExecuteActions,
  entityClassName: props.view.getEntityClassName() ?? undefined,
}));
const selectionProps = computed(() => ({ ...actionProps.value, request: { data: selected.value } }));

const rendererOf = (action: ActionMetadata) => ClientActionRegistry.resolve(action)?.renderer ?? action.renderer;
const createActions = computed(() => toolbarActions.value.filter(isCreateCrudAction));
const filterActions = computed(() => toolbarActions.value.filter(action => rendererOf(action) === 'filters'));
// The find action is the search box at the end of the row, so it is not drawn twice
const otherToolbarActions = computed(() => toolbarActions.value.filter(
  action => !isCreateCrudAction(action) && !['filters', 'find'].includes(rendererOf(action) ?? '')));
const editAndDeleteActions = computed(() => [
  ...menuActions.value.filter(isEditCrudAction),
  ...menuActions.value.filter(isDeleteCrudAction),
]);
const otherRowActions = computed(() => menuActions.value.filter(action => !isEditCrudAction(action) && !isDeleteCrudAction(action)
  // the View button of this component stands for the one of the server
  && !(viewAndExport && matchesActionIdentity(action, 'viewdataaction', 'viewdata', 'view'))));

/** What the search box searches: a table always, a tree when the page has a find action */
const searchable = computed(() => props.view.tableView
  ?? (toolbarActions.value.some(action => rendererOf(action) === 'find') ? props.view.treeView : null));
function search(event: Event) {
  void searchable.value?.search((event.target as HTMLInputElement).value.trim());
}

/** The root row of a tree, as ZK: `rootLabel` of the CRUD view, else the entity */
const rootLabel = computed(() => toolbarRowActions
  ? String(props.view.descriptor.params?.['rootLabel'] ?? entityName.value)
  : undefined);

async function saveAnd(next: 'edit' | 'new') {
  if (!props.view.formView.validate()) return;
  const values = { ...props.view.formView.values.value };
  const parent = props.view.newParent.value;
  try {
    await props.view.save();
  } catch {
    return;
  }
  emit('save', values);
  if (next === 'new') {
    if (parent) props.view.startCreateChild(parent); // another child of the same record
    else props.view.startCreate();
    return;
  }
  const saved = (props.view.lastSaved as { data?: unknown } | null)?.data ?? props.view.lastSaved ?? values;
  // a save that did not say what it stored: editing values with no id would create the record again
  if ((saved as { id?: unknown }).id != null) props.view.startEdit(saved);
}

function isRowAction(action: ActionMetadata): boolean {
  if (action.type !== 'CrudAction' || action.runtime === 'FRONTEND' || action.renderer) return false;
  if (ClientActionRegistry.resolve(action)?.renderer) return false;
  return !isCreateCrudAction(action) && !isSaveCrudAction(action) && !isCancelCrudAction(action);
}

const rowActions = computed(() => resolvedActions.value.filter(isRowAction));
// Only the actions that declare `menuSupported` go to the row menu (a server that does not send the flag lists all).
const menuActions = computed(() => rowActions.value.filter(action => action.menuSupported !== false
  && (operations.value.delete || !isDeleteCrudAction(action))
  && (operations.value.update || !isEditCrudAction(action))));
// Save and Cancel are the form's own buttons, so they are not repeated in the toolbar.
const toolbarActions = computed(() => resolvedActions.value.filter(
  // one the server does not offer in the menu of a row is not of a row: without the toolbar it could not be reached
  action => (!isRowAction(action) || action.menuSupported === false) && !isSaveCrudAction(action) && !isCancelCrudAction(action)
    && (canCreate.value || !isCreateCrudAction(action)),
));
// What the page forbids is not offered. A record that cannot be updated still opens, to be seen.
const operations = computed(() => props.view.operations?.value ?? { create: true, update: true, delete: true });
const canCreate = computed(() => !props.readOnly && operations.value.create);
const viewing = ref(false);
const formReadOnly = computed(() => props.readOnly || viewing.value
  || (props.view.mode.value === 'create' ? !operations.value.create : !operations.value.update));
const hasCreateAction = computed(() => resolvedActions.value.some(action => isCreateCrudAction(action)));
const hasEditAction = computed(() => rowActions.value.some(action => isEditCrudAction(action)));

// A list with nothing to show of one record (a history without form) does not open an empty one.
function openRow(row: unknown) {
  viewing.value = false;
  if (!props.readOnly && (operations.value.update || props.view.formView.descriptor.fields.length > 0)) {
    props.view.startEdit(row);
  }
}

function openView(row: unknown) {
  viewing.value = true;
  props.view.startEdit(row);
}

function closeForm() {
  viewing.value = false;
  props.view.cancelEdit();
}

function refreshBranch() {
  const tree = props.view.treeView;
  if (!tree) return;
  const selected = tree.selectedNode.value;
  if (selected) {
    tree.keepExpanded(selected);
    void tree.reloadBranch(selected);
  } else {
    void tree.load().catch(() => {}); // the tree shows the error
  }
}

const exporting = ref(false);
/** `actions: { ExportCSVAction: { enabled: false } }` of the CRUD descriptor: the page exports its own way */
const exportDisabled = computed(() => {
  const actions = props.view.descriptor.params?.['actions'] as Record<string, { enabled?: unknown } | null> | undefined;
  return ['ExportCSVAction', 'ExportExcelAction'].some(id => String(actions?.[id]?.enabled) === 'false');
});
const exportColumns = computed(() => {
  const tree = props.view.treeView;
  if (tree) return treeColumns(tree);
  return props.view.tableView?.getResolvedColumns().filter(column => column.resolvedVisible) ?? [];
});
const canExport = computed(() => viewAndExport && !exportDisabled.value && !!props.view.exportRows
  && (!!props.view.tableView || exportColumns.value.length > 0));
async function exportList() {
  if (!props.view.exportRows) return;
  exporting.value = true;
  try {
    const columns = exportColumns.value;
    const rows = await props.view.exportRows();
    downloadText(
      `${props.view.entityMetadata?.name ?? 'export'}.csv`,
      toCsv(columns.map(column => column.resolvedLabel), rows.map(row => columns.map(column => plainValue(row, column)))),
    );
  } catch (e) {
    props.view.errorMessage.value = errorMessage(e);
  } finally {
    exporting.value = false;
  }
}

async function handleSave(values: Record<string, unknown>) {
  try {
    await props.view.save();
  } catch {
    return; // the view keeps the form open and shows the error
  }
  emit('save', values);
}

// ── Context menu of the desktop layout ──────────────────────────────────────

/** One block of the menu, between separators: a slot of the application or actions */
interface MenuSection {
  key: string;
  slot?: 'menu-start' | 'menu-end';
  /** An item without action is a button of this component: `view` or `edit` */
  items: { key: string; action?: ActionMetadata }[];
}

const slots = useSlots();
const contextMenu = ref<InstanceType<typeof RowContextMenu> | null>(null);
const treeRef = ref<InstanceType<typeof Tree> | null>(null);

const actionItem = (action: ActionMetadata) => ({ key: `action:${action.id}`, action });

// a function, not a computed: the slots are not reactive
function menuSections(): MenuSection[] {
  const isView = (action: ActionMetadata) => matchesActionIdentity(action, 'viewdataaction', 'viewdata', 'view');
  const isCrudGroup = (action: ActionMetadata) => action.group === 'CRUD';
  const writable = props.readOnly ? [] : editAndDeleteActions.value;

  const crud: MenuSection['items'] = [
    ...(viewAndExport ? [{ key: 'view' }] : otherRowActions.value.filter(isView).map(actionItem)),
    ...otherRowActions.value.filter(action => isCrudGroup(action) && !isView(action)).map(actionItem),
    ...(!props.readOnly && operations.value.update && !hasEditAction.value ? [{ key: 'edit' }] : []),
    ...writable.map(actionItem),
  ];

  const groups = new Map<string, MenuSection['items']>();
  for (const action of otherRowActions.value) {
    if (isCrudGroup(action) || isView(action)) continue;
    const key = `group:${action.group ?? 'NONE'}`;
    groups.set(key, [...(groups.get(key) ?? []), actionItem(action)]);
  }

  const slotSection = (slot: 'menu-start' | 'menu-end'): MenuSection[] => slots[slot] ? [{ key: slot, slot, items: [] }] : [];
  return [
    ...slotSection('menu-start'),
    ...(crud.length > 0 ? [{ key: 'crud', items: crud }] : []),
    ...Array.from(groups, ([key, items]) => ({ key, items })),
    ...slotSection('menu-end'),
  ];
}

/** Takes the event from the browser, selects the record and opens the menu, when the menu applies */
function openContextMenu(event: MouseEvent, select: () => void): void {
  if (!toolbarRowActions || !props.view.showDataSet.value || menuSections().length === 0) return;
  event.preventDefault();
  // the menu key of the keyboard may give no point: then below the row
  const box = event.clientX || event.clientY ? null : (event.currentTarget as HTMLElement).getBoundingClientRect();
  select();
  void contextMenu.value?.open(box ? box.left : event.clientX, box ? box.bottom : event.clientY);
}

function handleRowContext(row: unknown, event: MouseEvent) {
  openContextMenu(event, () => props.view.tableView!.selectRow(row));
}

function handleNodeContext(node: TreeNode, event: MouseEvent) {
  openContextMenu(event, () => treeRef.value?.select(node));
}

watch(() => props.view.showDataSet.value, shown => { if (!shown) contextMenu.value?.close(); });

function handleTreeSelect(node: TreeNode) {
  emit('select', node.data ?? node);
}

function handleAction(action: ActionMetadata) {
  emit('action', action);
}
</script>
