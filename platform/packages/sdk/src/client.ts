import { HttpClient } from './http.js';
import { MetadataApi } from './metadata/api.js';
import { ActionsApi } from './metadata/actions.js';
import { CrudResourceApi } from './cruds/crud-resource.js';
import { CrudServiceApi } from './cruds/crud-service.js';
import { ConfigResourceApi } from './cruds/config-resource.js';
import { ScheduleApi } from './schedule/api.js';
import { TransfersApi } from './transfers/api.js';
import { JobsApi } from './jobs/api.js';
import { LookupsApi } from './lookups/api.js';
import type { DynamiaClientConfig } from './types.js';

/**
 * Root client for the Dynamia Platform REST API.
 *
 * Extension-specific APIs (reports, files, saas) are available as separate packages:
 *   - `@dynamia-tools/reports-sdk`  → `new ReportsApi(client.http)`
 *   - `@dynamia-tools/files-sdk`    → `new FilesApi(client.http)`
 *   - `@dynamia-tools/saas-sdk`     → `new SaasApi(client.http)`
 *
 * @example
 * ```typescript
 * const client = new DynamiaClient({ baseUrl: 'https://app.example.com', token: '...' });
 * const app = await client.metadata.getApp();
 * const books = await client.crud('store/catalog/books').findAll();
 * ```
 */
export class DynamiaClient {
  /** @internal exposed so extension SDK packages can build their own API instances */
  readonly http: HttpClient;

  /** Application metadata API */
  readonly metadata: MetadataApi;
  /** Global & entity actions API */
  readonly actions: ActionsApi;
  /** Scheduled-tasks API */
  readonly schedule: ScheduleApi;
  /** File transfers: uploads that answer an `UPLOAD` flow step and downloads of `params.downloads` */
  readonly transfers: TransfersApi;
  /** Background jobs: follow the task of a `PROGRESS` flow step */
  readonly jobs: JobsApi;
  /** Searchable catalogs: the records a `CHOICE` step with a `lookup` lets the user pick */
  readonly lookups: LookupsApi;

  private readonly restBasePath: string;

  constructor(config: DynamiaClientConfig) {
    this.restBasePath = (config.restBasePath ?? '/api').replace(/\/+$/, '');
    this.http = new HttpClient(config);
    this.metadata = new MetadataApi(this.http);
    this.actions = new ActionsApi(this.http);
    this.schedule = new ScheduleApi(this.http);
    this.transfers = new TransfersApi(this.http);
    this.jobs = new JobsApi(this.http);
    this.lookups = new LookupsApi(this.http);
  }

  /**
   * Returns a typed CRUD resource client for a CrudPage virtual path.
   *
   * @param virtualPath - The CrudPage virtual path (e.g. `'store/catalog/books'`).
   *
   * @example
   * ```typescript
   * const books = client.crud<Book>('store/catalog/books');
   * const page = await books.findAll({ page: 1, size: 20 });
   * ```
   */
  crud<T = unknown>(virtualPath: string): CrudResourceApi<T> {
    return new CrudResourceApi<T>(this.http, virtualPath, this.restBasePath);
  }

  /**
   * Returns the client of a ConfigPage: reads and saves the values of its config descriptor.
   *
   * @param virtualPath - The ConfigPage virtual path (`NavigationNode.internalPath`).
   *
   * @example
   * ```typescript
   * const config = client.config('system/config/entityFile');
   * const { descriptor, data } = await config.read();
   * await config.save({ useHttps: true });
   * ```
   */
  config(virtualPath: string): ConfigResourceApi {
    return new ConfigResourceApi(this.http, virtualPath, this.restBasePath);
  }

  /**
   * Returns a typed CRUD service client for a fully-qualified Java class name.
   *
   * @param className - Fully-qualified Java class name (e.g. `'com.example.domain.Book'`).
   *
   * @example
   * ```typescript
   * const svc = client.crudService<Book>('com.example.domain.Book');
   * const book = await svc.findById('42');
   * ```
   */
  crudService<T = unknown>(className: string): CrudServiceApi<T> {
    return new CrudServiceApi<T>(this.http, className);
  }

  /**
   * Invalidates the in-memory ViewDescriptor cache held by {@link MetadataApi}.
   *
   * Call this after a backend hot-reload or when you know a descriptor has changed,
   * so the next request fetches a fresh copy from the server.
   *
   * @param id - When provided, only entries for that entity id (see {@link MetadataApi.getEntity})
   *   are removed. When omitted, the entire cache is cleared.
   *
   * @example
   * // Invalidate just one entity
   * client.clearViewDescriptorCache('Book');
   * // Invalidate everything
   * client.clearViewDescriptorCache();
   */
  clearViewDescriptorCache(id?: string): void {
    this.metadata.clearViewCache(id);
  }
}
