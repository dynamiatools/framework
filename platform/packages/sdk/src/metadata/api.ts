import type {HttpClient} from '../http.js';
import type {
    ApplicationMetadata,
    ApplicationMetadataActions,
    ApplicationMetadataEntities,
    EntityMetadata,
    EntityReference,
    NavigationTree,
    ProviderOption,
    ViewDescriptor,
} from './types.js';

/**
 * Provides access to application metadata endpoints.
 * Base path: /apps/api/metadata
 *
 * View descriptors are cached in-memory because they rarely change at runtime.
 * Call {@link clearViewCache} to invalidate after a hot-reload or forced refresh.
 */
export class MetadataApi {
    private readonly http: HttpClient;

    /** Cache: `"entityId:viewType"` → single ViewDescriptor */
    private readonly _viewCache = new Map<string, ViewDescriptor>();
    /** Cache: descriptor id → ViewDescriptor fetched through {@link getView} */
    private readonly _viewByIdCache = new Map<string, ViewDescriptor>();
    /** Cache: `entityId` → full list of ViewDescriptors */
    private readonly _viewsCache = new Map<string, ViewDescriptor[]>();

    constructor(http: HttpClient) {
        this.http = http;
    }

    /** GET /apps/api/metadata — Application-level metadata */
    getApp(): Promise<ApplicationMetadata> {
        return this.http.get('/apps/api/metadata');
    }

    /** GET /apps/api/metadata/navigation — Full navigation tree */
    getNavigation(): Promise<NavigationTree> {
        return this.http.get('/apps/api/metadata/navigation');
    }

    /** GET /apps/api/metadata/actions — All global actions */
    getGlobalActions(): Promise<ApplicationMetadataActions> {
        return this.http.get('/apps/api/metadata/actions');
    }

    /** GET /apps/api/metadata/entities — All entity metadata */
    getEntities(): Promise<ApplicationMetadataEntities> {
        return this.http.get('/apps/api/metadata/entities');
    }

    /**
     * GET /apps/api/metadata/entities/{id} — Single entity metadata.
     *
     * @param id - the entity id (its simple class name, e.g. `"Invoice"` — see {@link EntityMetadata}).
     *   Not a fully-qualified Java class name.
     */
    getEntity(id: string): Promise<EntityMetadata> {
        return this.http.get(`/apps/api/metadata/entities/${encodeURIComponent(id)}`);
    }

    /**
     * GET /apps/api/metadata/entities/by-path?path={virtualPath} — Resolves the entity metadata for
     * the `CrudPage` registered at a navigation virtual path (`NavigationNode.internalPath`), without
     * needing to know the entity's id beforehand. This is how {@link https://www.npmjs.com/package/@dynamia-tools/ui-core | CrudPageResolver}
     * turns a `CrudPage` node into an entity, since `NavigationNode` carries no entity/class information.
     */
    getEntityByPath(virtualPath: string): Promise<EntityMetadata> {
        return this.http.get(`/apps/api/metadata/entities/by-path?path=${encodeURIComponent(virtualPath)}`);
    }

    /** GET /apps/api/metadata/entities/ref/{alias}/{id} — Single entity reference */
    getEntityReference(alias: string, id: string | number): Promise<EntityReference> {
        return this.http.get(`/apps/api/metadata/entities/ref/${encodeURIComponent(alias)}/${encodeURIComponent(id)}`);
    }

    /** GET /apps/api/metadata/entities/ref/{alias}/search?q={query} — Search entity references */
    findEntityReferences(alias: string, query: string): Promise<EntityReference[]> {
        return this.http.get(`/apps/api/metadata/entities/ref/${encodeURIComponent(alias)}/search?q=${encodeURIComponent(query)}`);
    }

    /**
     * GET /apps/api/metadata/providers?type={className}&field={field} — The providers of a `providerpickerbox` or
     * `providermultipickerbox` field. The server answers only for a type that a descriptor of an accessible page declares
     * for that field, and 404 otherwise.
     *
     * @param type - `params.className` of the field
     * @param field - name of the field in the descriptor
     */
    findProviders(type: string, field: string): Promise<ProviderOption[]> {
        return this.http.get(`/apps/api/metadata/providers?type=${encodeURIComponent(type)}&field=${encodeURIComponent(field)}`);
    }

    /**
     * GET /apps/api/metadata/entities/{id}/views — All view descriptors for an entity.
     *
     * Results are cached after the first successful fetch.
     * Individual descriptors are also stored in the per-view cache.
     *
     * @param id - the entity id (see {@link getEntity}).
     * @param device - `smartphone`, `tablet`…; without it, the `screen` descriptors.
     */
    async getEntityViews(id: string, device?: string): Promise<ViewDescriptor[]> {
        const cacheKey = device ? `${id}@${device}` : id;
        const cached = this._viewsCache.get(cacheKey);
        if (cached !== undefined) return cached;

        const descriptors = await this.http.get<ViewDescriptor[]>(
            `/apps/api/metadata/entities/${encodeURIComponent(id)}/views${device ? `?device=${encodeURIComponent(device)}` : ''}`,
        );

        this._viewsCache.set(cacheKey, descriptors);
        // Populate per-view cache from the bulk result to avoid redundant round-trips
        for (const d of descriptors) {
            if (d.view) {
                this._viewCache.set(device ? `${id}:${d.view}@${device}` : `${id}:${d.view}`, d);
            }
        }
        return descriptors;
    }

    /**
     * GET /apps/api/metadata/entities/{id}/views/{view} — Specific view descriptor.
     *
     * The result is cached after the first successful fetch.
     *
     * @param id - the entity id (see {@link getEntity}).
     */
    async getEntityView(id: string, view: string, device?: string): Promise<ViewDescriptor> {
        const key = device ? `${id}:${view}@${device}` : `${id}:${view}`;
        const cached = this._viewCache.get(key);
        if (cached !== undefined) return cached;

        const descriptor = await this.http.get<ViewDescriptor>(
            `/apps/api/metadata/entities/${encodeURIComponent(id)}/views/${encodeURIComponent(view)}${device ? `?device=${encodeURIComponent(device)}` : ''}`,
        );

        this._viewCache.set(key, descriptor);
        return descriptor;
    }

    /**
     * GET /apps/api/metadata/views/{id} — A view descriptor by its id, without going through an entity.
     *
     * Use it for descriptors that are not bound to an entity, such as `view: dashboard`.
     * The result is cached after the first successful fetch.
     *
     * @param id - the view descriptor id (e.g. `"mainDashboard"`).
     */
    async getView(id: string): Promise<ViewDescriptor> {
        const cached = this._viewByIdCache.get(id);
        if (cached !== undefined) return cached;

        const descriptor = await this.http.get<ViewDescriptor>(
            `/apps/api/metadata/views/${encodeURIComponent(id)}`,
        );

        this._viewByIdCache.set(id, descriptor);
        return descriptor;
    }

    /**
     * Clears the in-memory ViewDescriptor cache.
     *
     * @param id - When provided, only the cache entries for that entity id (or, for descriptors
     *   fetched with {@link getView}, that descriptor id) are removed. When omitted, the entire
     *   cache is cleared.
     *
     * @example
     * // invalidate a single entity after a backend hot-reload
     * client.metadata.clearViewCache('Book');
     * // invalidate everything
     * client.metadata.clearViewCache();
     */
    clearViewCache(id?: string): void {
        if (id !== undefined) {
            this._viewByIdCache.delete(id);
            this._viewsCache.delete(id);
            for (const key of this._viewsCache.keys()) {
                if (key.startsWith(`${id}@`)) this._viewsCache.delete(key);
            }
            const prefix = `${id}:`;
            for (const key of this._viewCache.keys()) {
                if (key.startsWith(prefix)) this._viewCache.delete(key);
            }
        } else {
            this._viewCache.clear();
            this._viewsCache.clear();
            this._viewByIdCache.clear();
        }
    }
}
