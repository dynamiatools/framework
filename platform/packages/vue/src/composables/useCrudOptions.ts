// useCrudOptions: texts and table options of the CRUD components, overridable by the host with provide()

import { inject, provide } from 'vue';
import type { InjectionKey } from 'vue';

/** The texts the CRUD components show. */
export interface CrudLabels {
  newEntity: string;
  save: string;
  cancel: string;
  saving: string;
  loading: string;
  empty: string;
  actions: string;
  previousPage: string;
  nextPage: string;
  pageSize: string;
  edit?: string | undefined;
  more?: string | undefined;
  search: string;
  /** Buttons of the delete confirmation */
  /** See a record without editing it, and export the list */
  view: string;
  export: string;
  yes: string;
  no: string;
  /** Titles of the form, followed by the entity name */
  createTitle: string;
  editTitle: string;
  saveAndEdit: string;
  saveAndNew: string;
  /** Remove a record of a child list */
  remove: string;
  /** Dialogs: close what is only shown, accept a choice, and a search that finds nothing */
  close: string;
  ok: string;
  noResults: string;
  /** Tree lists: create under the selected record, and read its branch again */
  newChild: string;
  refresh: string;
}

export interface CrudOptions {
  labels?: Partial<CrudLabels>;
  /** Page sizes to choose from; the selector is shown only when this has values. */
  pageSizes?: number[];
  /**
   * The layout of a desktop CRUD: the row actions are toolbar buttons that work on the selected row (double click
   * edits) and the toolbar has a search box. Without it each row has its own actions.
   */
  toolbarRowActions?: boolean;
  /** Titles the form and adds "Save and edit" and "Save and new" to it */
  formShortcuts?: boolean;
  /** Offer to see a record without editing it, and to export the list as CSV */
  viewAndExport?: boolean;
}

const DEFAULT_LABELS: CrudLabels = {
  newEntity: 'New',
  save: 'Save',
  cancel: 'Cancel',
  saving: 'Saving…',
  loading: 'Loading...',
  empty: 'No records found',
  actions: 'Actions',
  previousPage: 'Previous page',
  nextPage: 'Next page',
  pageSize: 'Rows per page',
  search: 'Search...',
  view: 'View',
  export: 'Export',
  yes: 'Yes',
  no: 'No',
  createTitle: 'New',
  editTitle: 'Edit',
  saveAndEdit: 'Save and edit',
  saveAndNew: 'Save and new',
  remove: 'Remove',
  close: 'Close',
  ok: 'OK',
  noResults: 'No results',
  newChild: 'New child',
  refresh: 'Refresh',
};

const CRUD_OPTIONS: InjectionKey<CrudOptions> = Symbol('dynamia-crud-options');

/** Sets the texts and table options of every CRUD component below the caller. */
export function provideCrudOptions(options: CrudOptions): void {
  provide(CRUD_OPTIONS, options);
}

export function useCrudOptions(): { labels: CrudLabels; pageSizes: number[]; toolbarRowActions: boolean; formShortcuts: boolean; viewAndExport: boolean } {
  const options = inject(CRUD_OPTIONS, {});
  return {
    labels: { ...DEFAULT_LABELS, ...options.labels },
    pageSizes: options.pageSizes ?? [],
    toolbarRowActions: options.toolbarRowActions ?? false,
    formShortcuts: options.formShortcuts ?? false,
    viewAndExport: options.viewAndExport ?? false,
  };
}
