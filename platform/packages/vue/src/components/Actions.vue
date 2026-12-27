<!-- Actions.vue: Toolbar rendering resolved actions as buttons or custom registered renderers -->
<template>
  <div class="dynamia-actions">
    <component
      :is="resolveRenderer(action)"
      v-for="action in actions"
      :key="action.id"
      :action="action"
      :view="view"
      :executing="Boolean(executing[action.id])"
      @trigger="handleTrigger(action, $event)"
    />
    <slot />
  </div>
</template>

<script setup lang="ts">
import { nextTick, reactive } from 'vue';
import type { Component } from 'vue';
import type {
  ActionExecutionRequest,
  ActionMetadata,
  DynamiaClient,
} from '@dynamia-tools/sdk';
import {
  ActionRendererRegistry,
  ClientActionRegistry,
  CrudView,
  type ActionExecutionErrorEvent,
  type ActionExecutionEvent,
  type ActionTriggerPayload,
  type View,
} from '@dynamia-tools/ui-core';
import { VueButtonActionRenderer } from '../action-renderers/VueButtonActionRenderer.js';
import { useConfirm } from '../composables/useConfirm.js';
import { useToast } from '../composables/useToast.js';
import { useInput } from '../composables/useInput.js';
import { useFormDialog } from '../composables/useFormDialog.js';
import { useChoice } from '../composables/useChoice.js';
import { runActionFlow } from '../actions/runActionFlow.js';
import { reloadAfterPageAction } from '../actions/pageActions.js';
import { VueCrudView } from '../views/VueCrudView.js';
import { isDeleteCrudAction, isSaveCrudAction } from '../actions/crudActionUtils.js';
import { errorMessage } from '../utils/errorMessage.js';

const props = withDefaults(defineProps<{
  /** List of resolved actions to display */
  actions: ActionMetadata[];
  /** The view this actions toolbar belongs to */
  view?: View | undefined;
  /** DynamiaClient used for optional automatic action execution */
  client?: DynamiaClient | undefined;
  /** Automatically execute non-local actions using the client */
  autoExecute?: boolean | undefined;
  /** Explicit entity class name used for entity-scoped execution */
  entityClassName?: string | undefined;
  /** Request values to merge into the generated action request */
  request?: Partial<ActionExecutionRequest>;
}>(), {
  autoExecute: false,
  request: () => ({}),
});

const emit = defineEmits<{
  /** Emitted when an action button is clicked */
  action: [action: ActionMetadata];
  /** Emitted after a local or remote action finishes successfully */
  'action-executed': [action: ActionMetadata];
  /** Emitted with the full execution payload */
  'action-response': [event: ActionExecutionEvent];
  /** Emitted when automatic execution fails */
  'action-error': [event: ActionExecutionErrorEvent];
}>();

const executing = reactive<Record<string, boolean>>({});
const { confirm } = useConfirm();
const { show: showToast } = useToast();
const { prompt } = useInput();
const { showForm: showFormDialog } = useFormDialog();
const { choose, pickEntity } = useChoice();

function resolveRenderer(action: ActionMetadata): Component {
  // A client action names its own renderer: the server one is a Java class name that tells nothing (DelegateActionRender).
  const rendererName = ClientActionRegistry.resolve(action)?.renderer ?? action.renderer;
  return ActionRendererRegistry.get<Component>(rendererName) ?? VueButtonActionRenderer;
}

async function handleTrigger(action: ActionMetadata, payload?: ActionTriggerPayload): Promise<void> {
  emit('action', action);

  const crudView = props.view instanceof VueCrudView ? props.view : null;
  // An action of the page runs against the page endpoint; one the application added keeps its own.
  const page = crudView?.pageActions?.ids.has(action.id) ? crudView.pageActions.page : undefined;
  const request = buildRequest(action, payload?.request);
  // The button is disabled while the action runs, so the browser drops its focus.
  const trigger = document.activeElement as HTMLElement | null;
  let refresh = false;

  try {
    // 1. Registered client actions (highest priority — can override any action)
    const clientHandled = await tryHandleClientAction(action, request);
    if (clientHandled) {
      emit('action-executed', action);
      emit('action-response', { action, request, local: true });
      return;
    }

    // 2. Built-in CRUD local actions (new / edit / save / cancel / delete)
    const handledLocally = await tryHandleCrudActionLocally(action, request);
    if (handledLocally) {
      emit('action-executed', action);
      emit('action-response', { action, request, local: true });
      return;
    }

    if (!props.autoExecute || !props.client) {
      return;
    }

    executing[action.id] = true;
    if (page && crudView) crudView.errorMessage.value = null;
    const response = await runActionFlow(
      props.client,
      action,
      request,
      { confirm, showToast, prompt, showFormDialog, choose, pickEntity, refresh: () => { refresh = true; } },
      resolveEntityClassName(request),
      page,
    );
    // One reload, whether the page asks for it, the action does (`params.refresh`) or both.
    if (crudView && (page || refresh)) await reloadAfterPageAction(crudView);
    emit('action-executed', action);
    emit('action-response', { action, request, response, local: false });
  } catch (error) {
    // Show what the server answered (403, 404, 409, 422). Save and Delete report their own errors.
    if (page && crudView) crudView.errorMessage.value = errorMessage(error);
    emit('action-error', { action, request, error });
    throw error;
  } finally {
    executing[action.id] = false;
    await nextTick();
    if (document.activeElement === document.body && trigger?.isConnected) trigger.focus();
  }
}

function buildRequest(
  action: ActionMetadata,
  overrides: Partial<ActionExecutionRequest> = {},
): ActionExecutionRequest {
  const crudView = props.view instanceof CrudView ? props.view : null;
  const crudRequest = crudView?.buildActionExecutionRequest(
    {
      ...props.request,
      ...overrides,
      params: {
        ...(props.request?.params ?? {}),
        ...(overrides.params ?? {}),
      },
    },
    isDeleteCrudAction(action) ? 'DELETE' : crudView?.getCrudActionState(),
  );

  return {
    ...(crudRequest ?? {}),
    ...props.request,
    ...overrides,
    params: {
      ...(crudRequest?.params ?? {}),
      ...(props.request?.params ?? {}),
      ...(overrides.params ?? {}),
    },
  };
}

function resolveEntityClassName(request: ActionExecutionRequest): string | null {
  if (props.entityClassName) {
    return props.entityClassName;
  }

  if (props.view instanceof CrudView) {
    return props.view.getEntityClassName();
  }

  return request.dataType ?? null;
}

async function tryHandleClientAction(
  action: ActionMetadata,
  request: ActionExecutionRequest,
): Promise<boolean> {
  const clientAction = ClientActionRegistry.resolve(action);
  if (!clientAction) return false;
  await clientAction.execute({
    action,
    request,
    ...(props.view !== undefined ? { view: props.view } : {}),
  });
  return true;
}

// New/Edit/Cancel used to be hardcoded here too — they're now registered as real ClientActions
// (see ui-core's registerBuiltinCrudActions, wired by the DynamiaVue plugin) and resolved by
// tryHandleClientAction above, one step earlier in handleTrigger, so they never reach this
// function anymore. Save/Delete stay here: they're not ClientActions on purpose — they have real
// server-side CrudRemoteAction/FlowRemoteAction counterparts and must keep going through
// props.view.save()/delete(), which route to useCrudPage's action-aware handlers.
async function tryHandleCrudActionLocally(
  action: ActionMetadata,
  request: ActionExecutionRequest,
): Promise<boolean> {
  if (!(props.view instanceof CrudView)) {
    return false;
  }

  if (isDeleteCrudAction(action)) {
    const entity = request.data ?? props.view.getActionData('DELETE');
    if (entity == null) return false;
    await props.view.delete(entity);
    return true;
  }

  if (isSaveCrudAction(action)) {
    await props.view.save();
    return true;
  }

  return false;
}
</script>
