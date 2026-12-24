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
}

export interface CrudOptions {
  labels?: Partial<CrudLabels>;
  /** Page sizes to choose from; the selector is shown only when this has values. */
  pageSizes?: number[];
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
};

const CRUD_OPTIONS: InjectionKey<CrudOptions> = Symbol('dynamia-crud-options');

/** Sets the texts and table options of every CRUD component below the caller. */
export function provideCrudOptions(options: CrudOptions): void {
  provide(CRUD_OPTIONS, options);
}

export function useCrudOptions(): { labels: CrudLabels; pageSizes: number[] } {
  const options = inject(CRUD_OPTIONS, {});
  return { labels: { ...DEFAULT_LABELS, ...options.labels }, pageSizes: options.pageSizes ?? [] };
}
