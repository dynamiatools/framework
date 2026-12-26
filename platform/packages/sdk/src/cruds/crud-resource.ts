import type { HttpClient } from '../http.js';
import type { CrudFilter, CrudListResult, CrudQueryParams, CrudRawResponse, QuerySpec } from './types.js';

/**
 * CRUD operations for a single CrudPage resource (navigation-based endpoints).
 * Base path: /api/{virtualPath}
 *
 * The server returns:
 *   { data: T[], pageable: { page, pageSize, totalSize, pagesNumber, ... }, response: "OK" }
 * The SDK normalises this into CrudListResult<T>.
 */
export interface CrudOperations {
  create: boolean;
  update: boolean;
  delete: boolean;
}

export interface CrudContext<T = unknown> {
  operations: CrudOperations;
  defaults?: Partial<T>;
  /** Filters the list starts with (field to value); the user may change or clear them */
  filters?: Record<string, string | number | boolean>;
  /** Choices of the fields the server fills (field to options) */
  options?: Record<string, Array<{ value: unknown; label: string }>>;
}

/** A record of a tree CRUD, as `GET /_tree` sends it. */
export interface CrudTreeNode {
  id: string;
  label: string;
  /** Values of the fields of the `tree` view, as the rows of a list; absent without that view */
  data?: Record<string, unknown>;
}

export class CrudResourceApi<T = unknown> {
  private readonly http: HttpClient;
  private readonly basePath: string;

  constructor(http: HttpClient, virtualPath: string, restBasePath = '/api') {
    this.http = http;
    // Normalise: strip leading slash so we can always prepend the base path
    const clean = virtualPath.replace(/^\/+/, '');
    this.basePath = `${restBasePath}/${clean}`;
  }

  /**
   * POST /api/{path}/find — a page of records for a {@link QuerySpec}: filters with operators, search, sort and paging.
   *
   * <pre>{@code
   * const result = await client.crud('library/books').find({
   *   filters: [{ field: 'publishDate', op: 'between', value: ['2026-01-01', '2026-01-31'] }],
   *   sort: [{ field: 'title' }],
   *   size: 20,
   * });
   * }</pre>
   */
  async find(spec: QuerySpec = {}): Promise<CrudListResult<T>> {
    const raw = await this.http.post<CrudRawResponse<T>>(`${this.basePath}/find`, spec);
    return normaliseCrudResponse(raw);
  }

  /**
   * GET /api/{path} — List all. Only `page`, `size`, the text search `_q` and the order (`_sort`, `_order`) are read; any other
   * parameter is ignored, use {@link find} to filter by field.
   */
  async findAll(params?: CrudQueryParams): Promise<CrudListResult<T>> {
    const raw = await this.http.get<CrudRawResponse<T>>(
      this.basePath,
      params as Record<string, string | number | boolean | undefined | null>,
    );
    return normaliseCrudResponse(raw);
  }

  /** GET /api/{path}/{id} — Get by ID */
  async findById(id: string | number): Promise<T> {
    // The server wraps a single entity as { response: "OK", data: {...} }, like the list endpoints do.
    const result = await this.http.get<T | { response?: string; data?: T }>(`${this.basePath}/${id}`);
    if (result && typeof result === 'object' && 'response' in result && 'data' in result && result.data !== undefined) {
      return result.data;
    }
    return result as T;
  }

  /** GET /api/{path}/_context — what the user may do on this page and the values a new record starts with */
  context(): Promise<CrudContext<T>> {
    return this.http.get<CrudContext<T>>(`${this.basePath}/_context`);
  }

  /**
   * GET /api/{path}/_tree — the roots of a tree CRUD, or the children of the record of `parent`. With `search` (and no
   * parent) every record of any level that matches, as a flat list; `filters` (the advanced search) do the same, and both
   * combine.
   */
  async tree(parent?: string | number, options: { search?: string; filters?: CrudFilter[] | undefined } = {}): Promise<CrudTreeNode[]> {
    const params = {
      ...(parent === undefined ? {} : { parent }),
      ...(options.search ? { _q: options.search } : {}),
      ...(options.filters?.length ? { _filters: JSON.stringify({ filters: options.filters }) } : {}),
    };
    const raw = await this.http.get<{ data?: CrudTreeNode[] }>(
      `${this.basePath}/_tree`,
      Object.keys(params).length > 0 ? params : undefined,
    );
    return raw.data ?? [];
  }

  /** POST /api/{path} — Create. In a tree CRUD `parent` is the id of the record the new one goes under. */
  create(entity: Partial<T>, options: { parent?: string | number } = {}): Promise<T> {
    const query = options.parent === undefined ? '' : `?parent=${encodeURIComponent(options.parent)}`;
    return this.http.post<T>(`${this.basePath}${query}`, entity);
  }

  /** PUT /api/{path}/{id} — Full update */
  update(id: string | number, entity: Partial<T>): Promise<T> {
    return this.http.put<T>(`${this.basePath}/${id}`, entity);
  }

  /** DELETE /api/{path}/{id} — Delete */
  delete(id: string | number): Promise<void> {
    return this.http.delete<void>(`${this.basePath}/${id}`);
  }
}

// ── helpers ──────────────────────────────────────────────────────────────────

/**
 * Map the raw `RestNavigationContext.ListResult` envelope to the normalised `CrudListResult`.
 *
 * - `pageable` may be `null` (annotated `@JsonInclude(NON_NULL)` in Java) when the
 *   endpoint returns a flat, non-paginated list.
 * - Defensive: also handles the already-normalised flat format (e.g. test mocks).
 */
function normaliseCrudResponse<T>(raw: CrudRawResponse<T> | CrudListResult<T>): CrudListResult<T> {
  // Already normalised (e.g. mocked in tests with flat format)
  if ('content' in raw && Array.isArray((raw as CrudListResult<T>).content)) {
    return raw as CrudListResult<T>;
  }

  const r = raw as CrudRawResponse<T>;
  const p = r.pageable; // may be null — @JsonInclude(NON_NULL)

  return {
    content: r.data ?? [],
    total: p?.totalSize ?? (r.data?.length ?? 0),
    page: p?.page ?? 1,
    pageSize: p?.pageSize ?? (r.data?.length ?? 0),
    totalPages: p?.pagesNumber ?? 1,
    ...(r.totals ? { totals: r.totals } : {}),
  };
}
