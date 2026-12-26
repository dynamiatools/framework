// @dynamia-tools/vue — Vue 3 adapter for Dynamia Platform UI

// ── Vue-reactive View classes ──────────────────────────────────────────────
export { VueView } from './views/VueView.js';
export { VueViewer } from './views/VueViewer.js';
export { VueFormView } from './views/VueFormView.js';
export { VueTableView } from './views/VueTableView.js';
export { VueCrudView } from './views/VueCrudView.js';
export { VueTreeView } from './views/VueTreeView.js';
export { VueConfigView } from './views/VueConfigView.js';
export { VueEntityPickerView } from './views/VueEntityPickerView.js';
export { VueDataSetViewRegistry, vueDataSetViewRegistry } from './views/VueDataSetViewRegistry.js';

// ── Renderers ──────────────────────────────────────────────────────────────
export { VueFormRenderer } from './renderers/VueFormRenderer.js';
export { VueTableRenderer } from './renderers/VueTableRenderer.js';
export { VueCrudRenderer } from './renderers/VueCrudRenderer.js';
export { VueFieldRenderer } from './renderers/VueFieldRenderer.js';
export { VueButtonActionRenderer } from './action-renderers/VueButtonActionRenderer.js';
export { VueControlActionRenderer } from './action-renderers/VueControlActionRenderer.js';
export { controlFilter, resolvePreset } from './actions/controlFilter.js';
export type { ControlValue } from './actions/controlFilter.js';

// ── Actions ────────────────────────────────────────────────────────────────
export {
  isCancelCrudAction,
  isCreateCrudAction,
  isDeleteCrudAction,
  isEditCrudAction,
  isSaveCrudAction,
  matchesActionIdentity,
} from './actions/crudActionUtils.js';

// Drives a FlowRemoteAction to completion (see docs/design/SERVER_DRIVEN_ACTION_FLOWS.md §6).
export { runActionFlow } from './actions/runActionFlow.js';
export type { FlowStepHandlers } from './actions/runActionFlow.js';

// Action-aware save/delete dispatch shared by useCrudPage — reuse it if you're driving a
// standalone <Crud> (i.e. without useCrudPage) and want the same "use the entity's registered
// CrudRemoteAction/FlowRemoteAction when present, else plain REST" behavior.
export { dispatchCrudSave, dispatchCrudDelete } from './actions/crudActionDispatch.js';
export type { CrudActionDispatchContext } from './actions/crudActionDispatch.js';

// ── Client actions (re-exported from ui-core for convenience) ──────────────
export { ClientActionRegistry, registerClientAction, isClientActionApplicable } from '@dynamia-tools/ui-core';
export type { ClientAction, ClientActionContext } from '@dynamia-tools/ui-core';

// ── Flow step renderers (re-exported from ui-core for convenience) ─────────
// Register a handler for a FlowRemoteAction's CUSTOM step — see docs/design/SERVER_DRIVEN_ACTION_FLOWS.md §6.
export { FlowStepRendererRegistry, registerFlowStepRenderer } from '@dynamia-tools/ui-core';
export type { FlowStepRenderer } from '@dynamia-tools/ui-core';

// ── Composables ────────────────────────────────────────────────────────────
export { useViewer } from './composables/useViewer.js';
export { useView } from './composables/useView.js';
export { useForm } from './composables/useForm.js';
export type { UseFormOptions } from './composables/useForm.js';
export { useTable } from './composables/useTable.js';
export type { UseTableOptions } from './composables/useTable.js';
export { provideCrudOptions, useCrudOptions } from './composables/useCrudOptions.js';
export type { CrudFormat, CrudLabels, CrudOptions } from './composables/useCrudOptions.js';
export { useCrud } from './composables/useCrud.js';
export type { UseCrudOptions } from './composables/useCrud.js';
export { useCrudPage } from './composables/useCrudPage.js';
export type { UseCrudPageOptions } from './composables/useCrudPage.js';
export { useConfigPage } from './composables/useConfigPage.js';
export type { UseConfigPageOptions } from './composables/useConfigPage.js';
export { useEntityPicker } from './composables/useEntityPicker.js';
export type { UseEntityPickerOptions } from './composables/useEntityPicker.js';
export { useNavigation } from './composables/useNavigation.js';
export type { UseNavigationOptions } from './composables/useNavigation.js';
export { useDynamiaClient, DYNAMIA_CLIENT_KEY } from './composables/useDynamiaClient.js';
export { useToast } from './composables/useToast.js';
export type { UseToastReturn } from './composables/useToast.js';
export { useConfirm } from './composables/useConfirm.js';
export type { UseConfirmReturn } from './composables/useConfirm.js';
export { useInput } from './composables/useInput.js';
export type { UseInputReturn } from './composables/useInput.js';
export { useFormDialog } from './composables/useFormDialog.js';
export type { UseFormDialogReturn } from './composables/useFormDialog.js';
export { useChoice } from './composables/useChoice.js';
export type { UseChoiceReturn } from './composables/useChoice.js';
export type { ChoiceOptions, ChoiceRequest } from './actions/ChoiceManager.js';

// ── Plugin ─────────────────────────────────────────────────────────────────
export { DynamiaVue, registerDynamiaRenderers } from './plugin.js';
export type { DynamiaVueOptions } from './plugin.js';

// ── Global component type augmentation (Volar / vue-tsc) ──────────────────
// Augments vue's GlobalComponents so TypeScript recognises the components
// registered by the DynamiaVue plugin without explicit local imports.
export * from './global-components.js';

// ── Vue Components (named exports for direct use) ──────────────────────────
export { default as DynamiaViewer } from './components/Viewer.vue';
export { default as FormComponent } from './components/Form.vue';
export { default as TableComponent } from './components/Table.vue';
export { default as TreeComponent } from './components/Tree.vue';
export { default as CrudComponent } from './components/Crud.vue';
export { default as DynamiaCrudPage } from './components/CrudPage.vue';
export { default as DynamiaConfigPage } from './components/ConfigPage.vue';
export { default as FieldComponent } from './components/Field.vue';
export { default as ActionsComponent } from './components/Actions.vue';
export { default as RowActionsComponent } from './components/RowActions.vue';
export { default as NavMenuComponent } from './components/NavMenu.vue';
export { default as NavBreadcrumbComponent } from './components/NavBreadcrumb.vue';
export { default as DynamiaDialog } from './components/Dialog.vue';
export { default as DynamiaZkEmbed } from './components/ZkEmbed.vue';
export { default as DynamiaConfirmHost } from './components/ConfirmHost.vue';
export { default as DynamiaToastHost } from './components/ToastHost.vue';
export { default as DynamiaPromptHost } from './components/PromptHost.vue';
export { default as DynamiaFormDialogHost } from './components/FormDialogHost.vue';
export { default as DynamiaChoiceHost } from './components/ChoiceHost.vue';
