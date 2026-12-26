import type { HttpClient } from '../http.js';
import type { ActionExecutionRequest, ActionExecutionResponse, ActionMetadata } from './types.js';

export interface ExecuteActionOptions {
  /**
   * Explicit entity id for ClassAction / CrudAction execution — the entity's simple class name
   * (see `EntityMetadata.id`), not a fully-qualified Java class name.
   */
  className?: string | null;
  /**
   * Virtual path of the CrudPage the action runs on. When set, the action goes to the page endpoint (which applies the
   * permissions and the scope of that page) instead of the global or entity one.
   */
  page?: string | null;
}

/**
 * Execute platform actions (global or entity-scoped).
 */
export class ActionsApi {
  private readonly http: HttpClient;

  constructor(http: HttpClient) {
    this.http = http;
  }

  /**
   * POST /apps/api/metadata/actions/{action}
   * Execute a global action.
   */
  executeGlobal(action: string, request?: ActionExecutionRequest): Promise<ActionExecutionResponse> {
    return this.http.post<ActionExecutionResponse>(
      `/apps/api/metadata/actions/${encodeURIComponent(action)}`,
      request ?? {},
    );
  }

  /**
   * POST /apps/api/metadata/entities/{id}/action/{action}
   * Execute an entity-scoped action.
   *
   * @param entityId - the entity id (its simple class name, e.g. `"Invoice"`), not a
   *   fully-qualified Java class name.
   */
  executeEntity(
    entityId: string,
    action: string,
    request?: ActionExecutionRequest,
  ): Promise<ActionExecutionResponse> {
    return this.http.post<ActionExecutionResponse>(
      `/apps/api/metadata/entities/${encodeURIComponent(entityId)}/action/${encodeURIComponent(action)}`,
      request ?? {},
    );
  }

  /**
   * GET /apps/api/metadata/pages/actions?page={page}
   * The remote actions of the entity of a CrudPage that the current user may run on that page.
   *
   * @param page - virtual path of the CrudPage (`NavigationNode.internalPath`).
   * @throws DynamiaApiError 403 if the page is not allowed, 404 if it does not exist (or the server is older).
   */
  listPage(page: string): Promise<ActionMetadata[]> {
    return this.http.get<ActionMetadata[]>('/apps/api/metadata/pages/actions', { page });
  }

  /**
   * POST /apps/api/metadata/pages/actions/{action}?page={page}
   * Execute an action of a CrudPage.
   *
   * @param page - virtual path of the CrudPage. It only travels in the URL, never in the body.
   * @throws DynamiaApiError 403 page or action not allowed, 404 page, action or record not found in the page,
   *   409 not applicable to the state, 422 validation error.
   */
  executePage(page: string, action: string, request?: ActionExecutionRequest): Promise<ActionExecutionResponse> {
    return this.http.post<ActionExecutionResponse>(
      `/apps/api/metadata/pages/actions/${encodeURIComponent(action)}?page=${encodeURIComponent(page)}`,
      request ?? {},
    );
  }

  /**
   * Execute an action from metadata, automatically choosing the global or
   * entity-scoped endpoint, or the page endpoint when `options.page` is set.
   */
  execute(
    action: string | ActionMetadata,
    request?: ActionExecutionRequest,
    options?: ExecuteActionOptions,
  ): Promise<ActionExecutionResponse> {
    if (options?.page) {
      return this.executePage(options.page, typeof action === 'string' ? action : action.id, request);
    }

    if (typeof action === 'string') {
      return this.executeGlobal(action, request);
    }

    const className = this.resolveEntityClassName(action, request, options);
    if (className) {
      return this.executeEntity(className, action.id, request);
    }

    return this.executeGlobal(action.id, request);
  }

  private resolveEntityClassName(
    action: ActionMetadata,
    request?: ActionExecutionRequest,
    options?: ExecuteActionOptions,
  ): string | null {
    const explicitClassName = options?.className?.trim();
    if (explicitClassName) {
      return explicitClassName;
    }

    const requestDataType = request?.dataType?.trim();
    if (requestDataType) {
      return requestDataType;
    }

    const applicableClasses = (action.applicableClasses ?? []).filter(
      className => className && className.toLowerCase() !== 'all',
    );

    if (applicableClasses.length === 1) {
      return applicableClasses[0] ?? null;
    }

    if (this.isEntityScopedAction(action)) {
      throw new Error(
        `Action "${action.id}" requires an entity class name. `
        + 'Provide ExecuteActionOptions.className or ActionExecutionRequest.dataType.',
      );
    }

    return null;
  }

  private isEntityScopedAction(action: ActionMetadata): boolean {
    return action.type === 'ClassAction'
      || action.type === 'CrudAction'
      || (action.applicableClasses?.length ?? 0) > 0
      || (action.applicableStates?.length ?? 0) > 0;
  }
}
