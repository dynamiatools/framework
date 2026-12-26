// @dynamia-tools/ui-core — Framework-agnostic view/viewer/renderer core for Dynamia Platform

// ── Registry base ─────────────────────────────────────────────────────────────
export { Registry } from './registry/Registry.js';
export type { KeyNormalizer } from './registry/Registry.js';
export { FieldComponentRegistry } from './registry/FieldComponentRegistry.js';

// ── Types ─────────────────────────────────────────────────────────────────────
export type { FieldComponent, ResolvedField } from './types/field.js';
export { FieldComponent as FieldComponents } from './types/field.js';
export type { ResolvedLayout, ResolvedGroup, ResolvedRow } from './types/layout.js';
export type {
  ViewState, DataSetViewState,
  FormState, TableState, CrudState, CrudMode, SortDirection,
  TreeState, TreeNode, EntityPickerState, ConfigState, ConfigParameter,
} from './types/state.js';
export type { Converter, ConverterRegistry } from './types/converters.js';
export type { Validator, ValidatorRegistry } from './types/validators.js';

// ── ViewType ──────────────────────────────────────────────────────────────────
export type { ViewType } from './view/ViewType.js';
export { ViewTypes } from './view/ViewType.js';

// ── View base + concrete views ────────────────────────────────────────────────
export type { EventHandler } from './view/View.js';
export { View } from './view/View.js';
export { DataSetView } from './view/DataSetView.js';
export { DataSetViewRegistry, dataSetViewRegistry, dataSetViewTypeOf, registerDataSetView, resolveDataSetView } from './view/DataSetViewRegistry.js';
export type { DataSetViewFactory } from './view/DataSetViewRegistry.js';
export { FormView } from './view/FormView.js';
export { TableView } from './view/TableView.js';
export type { TableLoadResult } from './view/TableView.js';
export { CrudView } from './view/CrudView.js';
export { TreeView } from './view/TreeView.js';
export type { TreeLoader } from './view/TreeView.js';
export { ConfigView } from './view/ConfigView.js';
export { EntityPickerView } from './view/EntityPickerView.js';

// ── Viewer + Registry ─────────────────────────────────────────────────────────
export { Viewer } from './viewer/Viewer.js';
export type { ViewerConfig } from './viewer/Viewer.js';
export { ViewRendererRegistry } from './viewer/ViewRendererRegistry.js';

// ── Renderer interfaces ───────────────────────────────────────────────────────
export type {
  ViewRenderer, FormRenderer, TableRenderer, CrudRenderer, TreeRenderer, FieldRenderer,
} from './renderer/ViewRenderer.js';

// ── Resolvers ─────────────────────────────────────────────────────────────────
export { FieldResolver } from './resolvers/FieldResolver.js';
export { LayoutEngine } from './resolvers/LayoutEngine.js';
export { ActionResolver } from './resolvers/ActionResolver.js';
export type { ActionResolutionContext } from './resolvers/ActionResolver.js';

// ── Actions ───────────────────────────────────────────────────────────────────
export { ActionRendererRegistry, getActionRendererKeyCandidates } from './actions/ActionRendererRegistry.js';
export type { ActionExecutionEvent, ActionExecutionErrorEvent, ActionTriggerPayload } from './actions/types.js';
export type { CrudActionState, CrudActionStateAlias } from './actions/crudActionState.js';
export {
  crudModeToActionState,
  normalizeCrudActionState,
  isCrudActionStateApplicable,
} from './actions/crudActionState.js';

// ── Client actions ────────────────────────────────────────────────────────────
export { ClientActionRegistry, registerClientAction, isClientActionApplicable } from './actions/ClientAction.js';
export type { ClientAction, ClientActionContext, ClientActionRegistryClass } from './actions/ClientAction.js';
export { registerBuiltinCrudActions } from './actions/builtinCrudActions.js';
export { FlowStepRendererRegistry, registerFlowStepRenderer } from './actions/FlowStepRenderer.js';
export type { FlowStepRenderer, FlowStepRendererRegistryClass } from './actions/FlowStepRenderer.js';

// ── Utils ─────────────────────────────────────────────────────────────────────
export {
  currencyConverter, currencySimpleConverter, decimalConverter, integerConverter, doubleConverter, percentConverter,
  dateConverter, longDateConverter, dateTimeConverter, timeConverter, time12Converter,
  entityDisplayLabel, recordName, resolveConverter, builtinConverters,
} from './utils/converters.js';
export { normalizeViewDescriptor, defineViewDescriptor, descriptorsForDevice } from './utils/descriptors.js';
export type { ViewDescriptorInput, ViewFieldInput } from './utils/descriptors.js';
export { resolveIconClass } from './utils/icons.js';
export { getPath, setPath } from './utils/paths.js';
export { childChanges, isChildCollectionField } from './utils/childCollections.js';
export type { ChildChanges } from './utils/childCollections.js';
export { splitValues, joinValues, toFieldOptions, withSelected } from './utils/multiValue.js';
export type { FieldOption } from './utils/multiValue.js';
export { requiredValidator, constraintValidator, builtinValidators } from './utils/validators.js';

// ── Page resolvers ────────────────────────────────────────────────────────────
export { CrudPageResolver, NavigationPageTypes } from './page/CrudPageResolver.js';
export type { CrudPageContext, NavigationPageType } from './page/CrudPageResolver.js';

// ── Navigation resolvers ──────────────────────────────────────────────────────
export {
  containsPath,
  findNodeByPath,
  findFirstPage,
  resolveActivePath,
} from './navigation/NavigationResolver.js';
export type { ActiveNavigationPath } from './navigation/NavigationResolver.js';

// ── Feedback (toast / confirm) ────────────────────────────────────────────────
export type { FeedbackVariant, ToastOptions, ToastItem, ConfirmOptions, ConfirmRequest, PromptOptions, PromptRequest } from './feedback/types.js';
export { ToastManager, toastManager } from './feedback/ToastManager.js';
export type { ToastChangeHandler } from './feedback/ToastManager.js';
export { ConfirmManager, confirmManager } from './feedback/ConfirmManager.js';
export type { ConfirmChangeHandler } from './feedback/ConfirmManager.js';
export { PromptManager, promptManager } from './feedback/PromptManager.js';
export type { PromptChangeHandler } from './feedback/PromptManager.js';


// Flow runner (framework free): drives a server side flow with handlers a front end provides
export { runActionFlow, browserPickFiles, browserSaveFile } from './flow/runActionFlow.js';
export type { FlowHandlers, FlowFormRequest, FlowChoiceOption } from './flow/runActionFlow.js';
