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
  firstPage: string;
  lastPage: string;
  /** The box with the number of the page shown */
  pageNumber: string;
  pageSize: string;
  /** Advanced search panel: title, search button, collapse toggle and the two ends of a range */
  filtersTitle: string;
  filtersSearch: string;
  filtersCollapse: string;
  filtersExpand: string;
  from: string;
  to: string;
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
  /** First tab of a form that shows its child lists as tabs */
  generalInfo: string;
  /** Remove a record of a child list */
  remove: string;
  /** Dialogs: close what is only shown, accept a choice, and a search that finds nothing */
  close: string;
  ok: string;
  noResults: string;
  /** Message of an empty required field; `{label}` is replaced by the label of the field */
  required: string;
  /** The arrow of a reference picker, which lists the first choices */
  showOptions: string;
  /** Tree lists: create under the selected record, and read its branch again */
  newChild: string;
  refresh: string;
  /** Toggle of a tree node */
  expand: string;
  collapse: string;
}

/** How values are shown by the converters of the descriptors (`converters.Currency`, `converters.Date`...). */
export interface CrudFormat {
  /** BCP 47, e.g. `es-CO`; default: the `<html lang>` of the page, else the runtime */
  locale?: string | undefined;
  /** ISO 4217, e.g. `COP`; without it amounts have no symbol */
  currency?: string | undefined;
  /** IANA zone for values that carry an offset */
  timeZone?: string | undefined;
}

export interface CrudOptions {
  labels?: Partial<CrudLabels>;
  format?: CrudFormat;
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
  firstPage: 'First page',
  lastPage: 'Last page',
  pageNumber: 'Page',
  pageSize: 'Rows per page',
  filtersTitle: 'Advanced search',
  filtersSearch: 'Search',
  filtersCollapse: 'Hide filters',
  filtersExpand: 'Show filters',
  from: 'From',
  to: 'To',
  search: 'Search...',
  view: 'View',
  export: 'Export',
  yes: 'Yes',
  no: 'No',
  createTitle: 'New',
  editTitle: 'Edit',
  saveAndEdit: 'Save and edit',
  saveAndNew: 'Save and new',
  generalInfo: 'General Information',
  remove: 'Remove',
  close: 'Close',
  ok: 'OK',
  noResults: 'No results',
  required: '{label} is required',
  showOptions: 'Show options',
  newChild: 'New child',
  refresh: 'Refresh',
  expand: 'Expand',
  collapse: 'Collapse',
};

const CRUD_OPTIONS: InjectionKey<CrudOptions> = Symbol('dynamia-crud-options');

/** Sets the texts and table options of every CRUD component below the caller. */
export function provideCrudOptions(options: CrudOptions): void {
  provide(CRUD_OPTIONS, options);
}

export function useCrudOptions(): { labels: CrudLabels; format: Record<string, unknown>; pageSizes: number[]; toolbarRowActions: boolean; formShortcuts: boolean; viewAndExport: boolean } {
  const options = inject(CRUD_OPTIONS, {});
  return {
    labels: { ...DEFAULT_LABELS, ...options.labels },
    format: { ...options.format },
    pageSizes: options.pageSizes ?? [],
    toolbarRowActions: options.toolbarRowActions ?? false,
    formShortcuts: options.formShortcuts ?? false,
    viewAndExport: options.viewAndExport ?? false,
  };
}
