// pageActions.ts — how the actions of a CrudPage (the page endpoint) combine with the ones the client runs itself

import type { ActionMetadata } from '@dynamia-tools/sdk';
import { ClientActionRegistry } from '@dynamia-tools/ui-core';
import type { VueCrudView } from '../views/VueCrudView.js';
import { errorMessage } from '../utils/errorMessage.js';
import {
  isCancelCrudAction,
  isCreateCrudAction,
  isDeleteCrudAction,
  isEditCrudAction,
  isSaveCrudAction,
  matchesActionIdentity,
} from './crudActionUtils.js';

/** The built-in CRUD operation an action stands for, so two metadata of the same one are not offered twice. */
function builtinKind(action: ActionMetadata): string | null {
  if (isCreateCrudAction(action)) return 'create';
  if (isEditCrudAction(action)) return 'edit';
  if (isCancelCrudAction(action)) return 'cancel';
  if (isSaveCrudAction(action)) return 'save';
  if (isDeleteCrudAction(action)) return 'delete';
  if (matchesActionIdentity(action, 'findaction', 'find') || action.renderer === 'find') return 'find';
  if (matchesActionIdentity(action, 'filtersaction', 'filters') || action.renderer === 'filters') return 'filters';
  return null;
}

/**
 * The actions of a CRUD page: the ones of the entity that the client runs itself (New, Edit, Find, filters, toolbar
 * controls, registered client actions) plus those of the page. Everything that runs on the server, Save and Delete
 * included, comes only from the page.
 */
export function mergePageActions(entityActions: ActionMetadata[], pageActions: ActionMetadata[]): ActionMetadata[] {
  const local = entityActions.filter(action => !isSaveCrudAction(action) && !isDeleteCrudAction(action)
    && (action.runtime === 'FRONTEND' || action.control !== undefined || builtinKind(action) !== null
      || ClientActionRegistry.resolve(action) !== null));
  const ids = new Set(local.map(action => action.id));
  const kinds = new Set(local.map(builtinKind).filter(kind => kind !== null));
  return [...local, ...pageActions.filter(action => !ids.has(action.id) && !kinds.has(builtinKind(action) ?? ''))];
}

/** Loads the list again after a page action and keeps the selection on the fresh row, or drops it if the row is gone. */
export async function reloadAfterPageAction(view: VueCrudView): Promise<void> {
  try {
    await view.dataSetView.load();
    const table = view.tableView;
    const selected = table?.selectedItem.value as { id?: unknown } | null | undefined;
    if (table && selected) {
      table.selectRow(table.rows.value.find(row => (row as { id?: unknown }).id === selected.id) ?? null);
    }
  } catch (e) {
    // The action already ran: a failed reload must not look like a failed action.
    view.errorMessage.value = errorMessage(e);
  }
}
