<!-- Crud.vue: CRUD component orchestrating DataSetView (Table or Tree) + Form + Actions -->
<template>
  <div class="dynamia-crud">
    <div v-if="view.showDataSet.value || (!toolbarRowActions && toolbarActions.length > 0)" class="dynamia-crud-toolbar">
      <slot name="toolbar">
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
          :view="view"
          :client="client"
          :auto-execute="autoExecuteActions"
          :entity-class-name="view.getEntityClassName() ?? undefined"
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
        <template v-if="toolbarRowActions && view.showDataSet.value && view.tableView">
          <!-- The actions of the selected row; a disabled fieldset disables its buttons -->
          <fieldset class="dynamia-crud-selection" :disabled="!selected">
            <button
              v-if="viewAndExport"
              type="button"
              class="dynamia-row-action-view"
              :title="labels.view"
              :aria-label="labels.view"
              @click="openView(selected)"
            >
              <i class="dynamia-action-icon fa fa-eye" aria-hidden="true" />
            </button>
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
              v-if="menuActions.length > 0"
              :actions="menuActions"
              :view="view"
              :client="client"
              :auto-execute="autoExecuteActions"
              :entity-class-name="view.getEntityClassName() ?? undefined"
              :request="{ data: selected }"
              @action-executed="emit('action-executed', $event)"
              @action-response="emit('action-response', $event)"
              @action-error="emit('action-error', $event)"
            />
            <!-- What the application adds for the selected record -->
            <slot name="selection-actions" :row="selected" />
          </fieldset>
          <button
            v-if="viewAndExport && view.exportRows"
            type="button"
            class="dynamia-crud-export"
            :disabled="exporting"
            @click="exportList"
          >
            {{ labels.export }}
          </button>
          <input
            type="search"
            class="dynamia-crud-search"
            :placeholder="labels.search"
            :aria-label="labels.search"
            :value="view.tableView.getSearchQuery()"
            @keydown.enter.prevent="view.tableView.search(($event.target as HTMLInputElement).value)"
            @search="view.tableView.search(($event.target as HTMLInputElement).value)"
          />
        </template>
      </slot>
    </div>

    <!-- Error banner -->
    <div v-if="view.errorMessage.value" class="dynamia-crud-error">
      {{ view.errorMessage.value }}
    </div>

    <!-- Dataset view (list mode) -->
    <template v-if="view.showDataSet.value">
      <!-- Table view (default) -->
      <Table
        v-if="view.dataSetView.isTableView()"
        :view="view.tableView!"
        :read-only="readOnly ?? false"
        @open="openRow"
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
        v-else-if="view.dataSetView.isTreeView()"
        :view="view.treeView!"
        :read-only="readOnly ?? false"
        @select="handleTreeSelect"
        @open="openRow($event.data ?? $event)"
      >
        <template #actions="{ node }">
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
    </template>

    <!-- Form view (create / edit mode) -->
    <h3 v-if="formShortcuts && view.showForm.value" class="dynamia-crud-title">{{ formTitle }}</h3>
    <Form
      v-if="view.showForm.value"
      :view="view.formView"
      :read-only="formReadOnly"
      :saving="view.isLoading.value"
      @submit="handleSave"
      @cancel="closeForm"
    >
      <template v-if="formShortcuts" #actions>
        <template v-if="!formReadOnly">
          <button type="submit" :disabled="view.isLoading.value">{{ labels.save }}</button>
          <button type="button" :disabled="view.isLoading.value" @click="saveAnd('edit')">{{ labels.saveAndEdit }}</button>
          <button v-if="canCreate" type="button" :disabled="view.isLoading.value" @click="saveAnd('new')">{{ labels.saveAndNew }}</button>
        </template>
        <button type="button" @click="closeForm">{{ labels.cancel }}</button>
      </template>
    </Form>

    <div v-if="view.isLoading.value" class="dynamia-crud-loading">
      <slot name="loading"><span>{{ labels.saving }}</span></slot>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue';
import { cellValue } from './cellValue.js';
import { downloadText, toCsv } from './csv.js';
import type { ActionMetadata, DynamiaClient } from '@dynamia-tools/sdk';
import { ClientActionRegistry, type ActionExecutionErrorEvent, type ActionExecutionEvent, type TreeNode } from '@dynamia-tools/ui-core';
import type { VueCrudView } from '../views/VueCrudView.js';
import Form from './Form.vue';
import Table from './Table.vue';
import Tree from './Tree.vue';
import Actions from './Actions.vue';
import RowActions from './RowActions.vue';
import {
  isCancelCrudAction,
  isCreateCrudAction,
  isDeleteCrudAction,
  isEditCrudAction,
  isSaveCrudAction,
} from '../actions/crudActionUtils.js';
import { useCrudOptions } from '../composables/useCrudOptions.js';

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
  const row = props.view.tableView?.selectedItem.value;
  // A row of a previous page or search is no longer selected
  return row && props.view.tableView?.rows.value.includes(row) ? row : null;
});
const formTitle = computed(() => {
  const verb = viewing.value ? labels.view : props.view.mode.value === 'create' ? labels.createTitle : labels.editTitle;
  return `${verb} ${props.view.entityMetadata?.name ?? ''}`.trim();
});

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
async function exportList() {
  const table = props.view.tableView;
  if (!table || !props.view.exportRows) return;
  exporting.value = true;
  try {
    const columns = table.getResolvedColumns().filter(column => column.resolvedVisible);
    const rows = await props.view.exportRows();
    downloadText(
      `${props.view.entityMetadata?.name ?? 'export'}.csv`,
      toCsv(columns.map(column => column.resolvedLabel), rows.map(row => columns.map(column => cellValue(row, column)))),
    );
  } catch (e) {
    props.view.errorMessage.value = String(e);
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

function handleTreeSelect(node: TreeNode) {
  emit('select', node.data ?? node);
}

function handleAction(action: ActionMetadata) {
  emit('action', action);
}
</script>
