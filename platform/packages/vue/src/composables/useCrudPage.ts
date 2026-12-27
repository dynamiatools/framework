// useCrudPage: composable that auto-generates a full CRUD page from a NavigationNode of type "CrudPage"

import { useCrudOptions } from './useCrudOptions.js';
import { ref, shallowRef, onMounted } from 'vue';
import type { Ref } from 'vue';
import { DynamiaApiError } from '@dynamia-tools/sdk';
import type { ActionMetadata, NavigationNode, DynamiaClient, ViewDescriptor } from '@dynamia-tools/sdk';
import { ClientActionRegistry, CrudPageResolver } from '@dynamia-tools/ui-core';
import { VueCrudView } from '../views/VueCrudView.js';
import { confirmManager } from '@dynamia-tools/ui-core';
import { useConfirm } from './useConfirm.js';
import { useToast } from './useToast.js';
import { useInput } from './useInput.js';
import { useFormDialog } from './useFormDialog.js';
import { useChoice } from './useChoice.js';
import { isCreateCrudAction, isDeleteCrudAction, isEditCrudAction } from '../actions/crudActionUtils.js';
import { dispatchCrudDelete, dispatchCrudSave } from '../actions/crudActionDispatch.js';
import { mergePageActions } from '../actions/pageActions.js';
import { toQuerySpec, toRestQuery } from '../actions/crudQuery.js';
import { errorMessage } from '../utils/errorMessage.js';

// An export reads at most 20 000 records
const EXPORT_PAGE_SIZE = 200;
const EXPORT_MAX_PAGES = 100;

/** Options for the {@link useCrudPage} composable */
export interface UseCrudPageOptions {
  /** A NavigationNode whose `type` is `"CrudPage"` */
  node: NavigationNode;
  /** DynamiaClient instance used for all API calls */
  client: DynamiaClient;
  /**
   * Whether save and delete go through the server actions when there are any (default): those of the page
   * (`/apps/api/metadata/pages/actions`), or the entity's on a server without that endpoint. With `false` they always use
   * the REST CRUD resource of the page, which applies the page permissions; delete asks for confirmation here.
   */
  useServerActions?: boolean;
  /** Question asked before deleting when server actions are not used */
  confirmDeleteMessage?: string;
}

/**
 * Composable that auto-generates a fully-wired CRUD page from a `CrudPage`
 * {@link NavigationNode}.
 *
 * Given a node like:
 * ```json
 * { "type": "CrudPage", "file": "mybookstore.domain.Book", "internalPath": "library/books" }
 * ```
 * the composable will:
 * 1. Load entity metadata and the CRUD view descriptor from the backend.
 * 2. Create a {@link VueCrudView} configured with the resolved descriptor.
 * 3. Wire up the dataset loader (table or tree) using `client.crud(internalPath).findAll()`.
 * 4. Wire up save (create / update) and delete handlers through the same resource API.
 * 5. Initialize the view and load the first page of data.
 *
 * Example:
 * <pre>{@code
 * const { view, loading, error } = useCrudPage({ node, client });
 * }</pre>
 *
 * @param options - {@link UseCrudPageOptions}
 * @returns Reactive `view`, `loading`, `error` refs and a `reload` function.
 */
export function useCrudPage(options: UseCrudPageOptions) {
  // Use a mutable reference so reload() always operates on the current node,
  // even when the component re-uses the same instance across navigation changes.
  let activeNode = options.node;
  const { client } = options;

  // Called at composable-setup time (required for onUnmounted inside these composables to
  // work) — the returned functions are used later, inside the save/delete handlers registered
  // below, as runActionFlow's FlowStepHandlers.
  const { confirm } = useConfirm();
  const { show: showToast } = useToast();
  const { prompt } = useInput();
  const { showForm: showFormDialog } = useFormDialog();
  const { choose, pickEntity } = useChoice();

  const { labels } = useCrudOptions();
  const loading: Ref<boolean> = ref(false);
  const error: Ref<string | null> = ref(null);
  // shallowRef is required here: using plain ref() would make Vue deeply proxy the
  // VueCrudView instance and auto-unwrap its nested Refs (errorMessage, showTable, …),
  // turning them into their raw values and breaking all ".value" accesses in templates.
  const view = shallowRef<VueCrudView | null>(null);

  async function initialize(): Promise<void> {
    // Guard: skip if the current node is not a CrudPage (e.g. called just before unmount)
    if (!CrudPageResolver.isCrudPage(activeNode)) return;
    loading.value = true;
    error.value = null;
    view.value = null;
    try {
      // 1. Resolve entity metadata + view descriptor
      const context = await CrudPageResolver.resolve(activeNode, client);

      // 2. Create Vue-reactive CRUD view, wiring the dedicated form descriptor
      // (e.g. BookForm.yml with layout.columns + fieldGroups) so the FormView
      // renders columns and groups correctly.
      const dataSetDescriptor =
        (context as { dataSetDescriptor?: typeof context.descriptor }).dataSetDescriptor
        ?? context.descriptor;
      // Without server actions only the actions this client runs itself are offered. With them, the ones of the page
      // replace the entity's; a server without that endpoint (404) keeps the entity metadata.
      const pageActions = options.useServerActions === false
        ? null
        : await loadPageActions(client, context.virtualPath);
      const viewMetadata = options.useServerActions === false
        ? { ...context.entityMetadata, actions: (context.entityMetadata.actions ?? []).filter(isLocalCrudAction) }
        : pageActions
          ? { ...context.entityMetadata, actions: mergePageActions(context.entityMetadata.actions ?? [], pageActions) }
          : context.entityMetadata;
      // 3. CRUD resource API bound to the node's virtual path
      const api = client.crud(context.virtualPath);

      // Without it (an older server) everything is offered and the server still rejects what is not allowed.
      const formContext = await Promise.resolve()
        .then(() => api.context())
        .catch(() => null);

      const crudView = new VueCrudView(
        context.descriptor,
        viewMetadata,
        withOptions(context.formDescriptor, formContext?.options),
        dataSetDescriptor,
      );
      if (pageActions) {
        crudView.pageActions = { page: context.virtualPath, ids: new Set(pageActions.map(action => action.id)) };
      }

      if (formContext?.operations) crudView.operations.value = formContext.operations;
      crudView.defaults = (formContext?.defaults ?? {}) as Record<string, unknown>;
      crudView.filtersDescriptor = context.filtersDescriptor ?? null;

      // The list rows carry only the table columns: load the complete entity when editing starts.
      crudView.setEntityLoader(async (row) => {
        const id = (row as Record<string, unknown>)['id'] as string | number | undefined;
        return id == null ? row : api.findById(id);
      });

      // 4. Wire loader according to the resolved dataset view type.
      // A query with field filters goes to POST /find; without them the plain GET is enough.
      const fieldClassOf = (name: string) => dataSetDescriptor.fields?.find(field => field.name === name)?.fieldClass;
      const loadList = (params: Record<string, unknown>) => {
        const spec = toQuerySpec(params, fieldClassOf);
        return spec ? api.find(spec) : api.findAll(toRestQuery(params));
      };

      // Every record of the list endpoint, with the page restrictions of the server
      const listAll = async (params: Record<string, unknown>) => {
        const rows: unknown[] = [];
        for (let page = 1; page <= EXPORT_MAX_PAGES; page++) {
          const result = await loadList({ ...params, page, size: EXPORT_PAGE_SIZE });
          rows.push(...result.content);
          if (page >= result.totalPages) break;
        }
        return rows;
      };

      if (crudView.tableView) {
        let lastParams: Record<string, unknown> = {};
        crudView.exportRows = () => listAll(lastParams);
        crudView.tableView.setLoader(async (params) => {
          lastParams = params;
          const result = await loadList(params);
          return {
            rows: result.content,
            totals: result.totals,
            pagination: {
              page: result.page,
              pageSize: result.pageSize,
              totalSize: result.total,
              pagesNumber: result.totalPages,
              firstResult: (result.page - 1) * result.pageSize,
            },
          };
        });
      } else if (crudView.treeView) {
        const tree = crudView.treeView;
        // A tree lists every record in pages of the list, not node by node; a search is what the tree already answers,
        // flat and in one request
        const matches = (search: string | undefined, filters: Record<string, unknown> = {}) => ({
          ...(search ? { search } : {}),
          ...(Object.keys(filters).length > 0 ? { filters: toQuerySpec(filters, fieldClassOf)?.filters } : {}),
        });
        crudView.exportRows = async () => {
          const search = tree.searchQuery.value;
          if (!search && Object.keys(tree.getFilters()).length === 0) return listAll({});
          return (await api.tree(undefined, matches(search, tree.getFilters())))
            .slice(0, EXPORT_PAGE_SIZE * EXPORT_MAX_PAGES)
            .map(node => node.data ?? {});
        };
        tree.setBranchLoader(async (parentId, search, filters) =>
          (await api.tree(parentId, matches(search, filters))).map(({ id, label, data }) => ({
            id,
            label,
            // numeric like the id of the full record, which replaces it in the form
            data: { id: /^\d+$/.test(id) ? Number(id) : id, ...data },
          })));
      }

      // 5. Wire save handler (create or update) — action-aware: if the entity has a registered
      // "save" CrudRemoteAction (see docs/design/SERVER_DRIVEN_ACTION_FLOWS.md §7), drive it
      // through the Actions framework (ActionFilter hooks, optional confirm flow) instead of
      // calling the plain REST verb directly. An entity with no such action behaves exactly as
      // before — this is fully opt-in per entity. Dispatch logic lives in crudActionDispatch.ts
      // so other CRUD-invocation surfaces (e.g. a standalone <Crud>) can reuse it.
      const dispatchCtx = {
        client,
        api,
        entityMetadata: options.useServerActions === false ? null : viewMetadata,
        ...(pageActions ? { page: context.virtualPath } : {}),
        entityClass: context.entityClass,
        handlers: { confirm, showToast, prompt, showFormDialog, choose, pickEntity },
      };
      crudView.setSaver(async (mode, data) => {
        crudView.errorMessage.value = null;
        const parent = mode === 'create' ? crudView.newParent.value : null;
        // unless the user chose another parent in the form, or none
        const chosen = data[crudView.parentName];
        const underParent = parent && (chosen === undefined
          || String((chosen as { id?: unknown } | null)?.id ?? chosen) === parent.id);
        try {
          crudView.lastSaved = await dispatchCrudSave(
            dispatchCtx, mode === 'create' ? 'create' : 'edit', data, underParent ? parent.id : undefined);
        } catch (e) {
          showServerFieldError(crudView, e);
          throw e;
        }
        // The entity is already saved: a failed reload must not look like a failed save.
        if (underParent) crudView.treeView?.keepExpanded(parent);
        try {
          await crudView.dataSetView.load();
        } catch (e) {
          crudView.errorMessage.value = errorMessage(e);
        }
      });

      // 6. Wire delete handler — same action-aware pattern as save (resolves to the server's `delete`
      // action, the same DeleteAction ZK runs, which asks for confirmation through the flow protocol).
      crudView.on('delete', (entity) => {
        const rec = entity as Record<string, unknown>;
        const id = rec['id'] as string | number | undefined;
        const remove = async () => {
          if (options.useServerActions === false
            && !(await confirmManager.confirm({
              message: options.confirmDeleteMessage ?? 'Delete this record?', confirmLabel: labels.yes, cancelLabel: labels.no,
            }))) return;
          crudView.errorMessage.value = null;
          crudView.isLoading.value = true;
          try {
            if (id == null) throw new Error(`Cannot delete entity: "id" field is missing`);
            await dispatchCrudDelete(dispatchCtx, id);
            await crudView.dataSetView.load();
          } catch (e) {
            crudView.errorMessage.value = errorMessage(e);
          } finally {
            crudView.isLoading.value = false;
          }
        };
        void remove();
      });

      // 7. Initialize and load first page, with the filters the page starts with
      await crudView.initialize();
      if (crudView.tableView && formContext?.filters) {
        await crudView.tableView.setFilters(formContext.filters);
      } else {
        await crudView.dataSetView.load();
      }

      view.value = crudView;
    } catch (e) {
      error.value = errorMessage(e);
    } finally {
      loading.value = false;
    }
  }

  /**
   * Re-run full initialization, optionally with a new node.
   * Pass `newNode` when the navigation node has changed (e.g. user navigated
   * to a different CrudPage while this composable instance is still alive).
   */
  function reload(newNode?: NavigationNode): Promise<void> {
    if (newNode !== undefined) activeNode = newNode;
    return initialize();
  }

  onMounted(initialize);

  return {
    /** Reactive VueCrudView — null until initialization completes */
    view,
    /** True while loading metadata or data */
    loading,
    /** Error message if initialization or a CRUD operation failed */
    error,
    /** Re-run full initialization (re-fetches metadata and first page) */
    reload,
  };
}

/** The actions of the page, or `null` when the server does not publish them (404). */
async function loadPageActions(client: DynamiaClient, page: string): Promise<ActionMetadata[] | null> {
  try {
    return await client.actions.listPage(page);
  } catch (e) {
    if (e instanceof DynamiaApiError && e.status === 404) return null;
    throw e;
  }
}

function isLocalCrudAction(action: ActionMetadata): boolean {
  return isCreateCrudAction(action) || isEditCrudAction(action) || isDeleteCrudAction(action)
    || action.renderer === 'find' || action.renderer === 'filters'
    || ClientActionRegistry.resolve(action)?.renderer === 'filters';
}

/** A validation error of the server (422) names the property: show its message under that field. */
function showServerFieldError(view: VueCrudView, error: unknown): void {
  const body = (error as { body?: unknown }).body;
  if (!body || typeof body !== 'object') return;
  const { message, details } = body as { message?: string; details?: { invalidProperty?: string } };
  if (details?.invalidProperty && message) {
    view.formView.errors.value = { [details.invalidProperty]: message };
  }
}

/** The form descriptor with the choices the server publishes for its fields. */
function withOptions(descriptor: ViewDescriptor, options: Record<string, unknown> | undefined): ViewDescriptor {
  if (!options) return descriptor;
  return {
    ...descriptor,
    fields: descriptor.fields.map(field =>
      options[field.name] ? { ...field, params: { ...field.params, options: options[field.name] } } : field),
  };
}
