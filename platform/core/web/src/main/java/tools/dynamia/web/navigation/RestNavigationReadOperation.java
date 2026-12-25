/*
 * Copyright (C) 2023 Dynamia Soluciones IT S.A.S - NIT 900302344-1
 * Colombia / South America
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package tools.dynamia.web.navigation;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.collect.PagedList;
import tools.dynamia.crud.CrudTrees;
import tools.dynamia.domain.util.DomainUtils;
import tools.dynamia.viewers.util.Viewers;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.CrudRuleSet;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.DataPaginator;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.util.QueryBuilder;
import tools.dynamia.navigation.PageNotFoundException;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.web.navigation.RestNavigationContext.ListResult;
import tools.dynamia.web.query.QueryContext;
import tools.dynamia.web.query.QueryOperation;
import tools.dynamia.crud.query.QuerySpec;
import tools.dynamia.web.query.QuerySpecProcessor;

import java.util.List;

/**
 * Handles the <em>read</em> operations for the REST navigation API.
 *
 * <p>Covers two HTTP verbs:</p>
 * <ul>
 *   <li><b>GET (collection)</b> — paginated list with static conditions, dynamic filters, and sorting.</li>
 *   <li><b>GET (single)</b> — individual entity retrieval by numeric ID.</li>
 * </ul>
 *
 * <p>Both operations honour the {@code _metadata} query parameter, which short-circuits the normal
 * response and returns the entity's {@link ViewDescriptor} as JSON instead.</p>
 *
 * @author Mario A. Serrano Leones
 * @see RestNavigationQuerySupport
 * @see RestNavigationContext
 */
public class RestNavigationReadOperation {

    /** Default page size when the client does not supply a {@code size} parameter. */
    private static final int DEFAULT_PAGINATION_SIZE = 50;

    private static final JsonMapper SPEC_MAPPER = JsonMapper.builder().enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final RestNavigationContext ctx;

    /**
     * Constructs a new {@code RestNavigationReadOperation}.
     *
     * @param ctx the shared navigation context providing infrastructure dependencies
     */
    public RestNavigationReadOperation(RestNavigationContext ctx) {
        this.ctx = ctx;
    }

    // -------------------------------------------------------------------------
    // Read all (paginated collection)
    // -------------------------------------------------------------------------

    /**
     * Returns a paginated collection of entities for the {@link CrudPage} resolved from {@code path}.
     *
     * <p>Processing pipeline:</p>
     * <ol>
     *   <li>Resolve and access-check the {@link CrudPage}.</li>
     *   <li>Short-circuit with metadata when {@code _metadata} is present.</li>
     *   <li>Apply static conditions from the {@link ViewDescriptor}.</li>
     *   <li>Apply dynamic field filters from request parameters.</li>
     *   <li>Apply dynamic ordering from {@code _sort} / {@code _order}.</li>
     *   <li>Paginate using {@code page} / {@code size}.</li>
     * </ol>
     *
     * @param path    the navigation path resolving to a {@link CrudPage}
     * @param request the current HTTP request
     * @return a paginated JSON response, or a metadata JSON response when {@code _metadata} is requested
     */
    public ResponseEntity<String> readAll(String path, HttpServletRequest request) {
        CrudPage page = ctx.findCrudPage(path);
        Class entityClass = page.getEntityClass();

        ViewDescriptor descriptor = RestNavigationContext.getJsonTableDescriptor(entityClass);
        ResponseEntity<String> metadata = RestNavigationContext.getMetadata(request, descriptor);
        if (metadata != null) {
            return metadata;
        }

        QueryBuilder query = QueryBuilder.select().from(entityClass, "e");
        QueryParameters pageParams = (QueryParameters) page.getAttribute("queryParameters");
        if (pageParams != null) {
            query.where(pageParams.clone());
        }

        RestNavigationQuerySupport.parseConditions(query, descriptor);
        RestNavigationQuerySupport.applyRequestSearch(request, query, descriptor, "e");
        RestNavigationQuerySupport.applyRequestSorting(request, query, descriptor);
        CrudRuleSet.of(entityClass, page).restrict(query.getQueryParameters());

        int pageSize = RestNavigationQuerySupport.getParameterNumber(request, "size");
        int currentPage = RestNavigationQuerySupport.getParameterNumber(request, "page");
        if (pageSize <= 0) {
            pageSize = DEFAULT_PAGINATION_SIZE;
        }
        pageSize = Math.min(pageSize, tools.dynamia.crud.query.QuerySpecLimits.MAX_SIZE);
        if (currentPage < 0) {
            currentPage = 0;
        }
        query.getQueryParameters().paginate(pageSize);

        List content = ctx.getCrudService().executeQuery(query);
        DataPaginator paginator = query.getQueryParameters().getPaginator();
        if (paginator != null) {
            paginator.setPage(currentPage);
        }

        return RestNavigationContext.buildJsonResponse(descriptor, buildListResult(content, paginator, currentPage), "OK");
    }

    // -------------------------------------------------------------------------
    // Find (POST with a QuerySpec)
    // -------------------------------------------------------------------------

    /**
     * Reads a page of entities for a {@link QuerySpec}: filters, search, sort and paging in one JSON message. The spec goes
     * through the {@link tools.dynamia.web.query.QuerySpecFilter} chain and the view descriptor whitelist before it becomes a
     * query. An empty body is the first page with no filters.
     *
     * @param path    the CRUD page path
     * @param json    the {@code QuerySpec} as JSON, may be blank
     * @param request the current HTTP request
     * @return the same list response as {@link #readAll}
     * @throws tools.dynamia.domain.ValidationError (422) when the message is malformed, over a limit, or uses a field the
     *                                              descriptor does not have
     */
    public ResponseEntity<String> find(String path, String json, HttpServletRequest request) {
        CrudPage page = ctx.findCrudPage(path);
        Class entityClass = page.getEntityClass();
        ViewDescriptor descriptor = RestNavigationContext.getJsonTableDescriptor(entityClass);

        QuerySpec spec = parseSpec(json);
        var context = new QueryContext(path, entityClass, descriptor, QueryOperation.LIST);

        QueryBuilder query = QueryBuilder.select().from(entityClass, "e");
        QueryParameters pageParams = (QueryParameters) page.getAttribute("queryParameters");
        if (pageParams != null) {
            query.where(pageParams.clone());
        }
        RestNavigationQuerySupport.parseConditions(query, descriptor);
        spec = QuerySpecProcessor.process(context, spec, query, "e");
        CrudRuleSet.of(entityClass, page).restrict(query.getQueryParameters());

        int currentPage = spec.page() == null ? 1 : spec.page();
        query.getQueryParameters().paginate(QuerySpecProcessor.pageSize(spec));

        List content = ctx.getCrudService().executeQuery(query);
        DataPaginator paginator = query.getQueryParameters().getPaginator();
        if (paginator != null) {
            paginator.setPage(currentPage);
        }
        return RestNavigationContext.buildJsonResponse(descriptor, buildListResult(content, paginator, currentPage), "OK");
    }

    private static QuerySpec parseSpec(String json) {
        if (json == null || json.isBlank()) {
            return QuerySpec.empty();
        }
        try {
            return SPEC_MAPPER.readValue(json, QuerySpec.class);
        } catch (JacksonException e) {
            throw new ValidationError("The query is not valid JSON of a QuerySpec: " + e.getOriginalMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Branch of a tree
    // -------------------------------------------------------------------------

    /**
     * A record of a tree as its list shows it.
     *
     * @param id    the record id
     * @param label text of the node
     */
    public record TreeNodeData(String id, String label) {
    }

    /**
     * The roots of a tree CRUD, or the children of the record in the `parent` request param. The page conditions and the
     * `CrudRules` apply to every node, and the parent has to be one the user can reach.
     *
     * @param path    the CRUD page path
     * @param request the current HTTP request
     * @return the nodes, not paginated, as ZK loads a branch
     * @throws PageNotFoundException when the CRUD is not a tree or the parent cannot be reached
     */
    public ResponseEntity<String> tree(String path, HttpServletRequest request) {
        CrudPage page = ctx.findCrudPage(path);
        Class entityClass = page.getEntityClass();
        String parentName = CrudTrees.parentName(entityClass);
        if (parentName == null) {
            throw new PageNotFoundException("Not a tree: " + path);
        }

        QueryBuilder query = QueryBuilder.select().from(entityClass, "e");
        QueryParameters pageParams = (QueryParameters) page.getAttribute("queryParameters");
        if (pageParams != null) {
            query.where(pageParams.clone());
        }
        RestNavigationQuerySupport.parseConditions(query, RestNavigationContext.getJsonTableDescriptor(entityClass));

        String parent = request.getParameter("parent");
        if (parent == null || parent.isBlank()) {
            query.and("e." + parentName + " is null");
        } else {
            long id;
            try {
                id = Long.parseLong(parent);
            } catch (NumberFormatException e) {
                throw new ValidationError("Invalid parent");
            }
            ctx.findInScope(page, id);
            query.and("e." + parentName + ".id = " + id);
        }

        String labelName = treeLabel(entityClass);
        ViewDescriptor tree = Viewers.findViewDescriptor(entityClass, "tree");
        Object orderBy = tree != null ? tree.getParams().get("orderBy") : null;
        String order = orderBy != null ? orderBy.toString() : labelName;
        // only a property of the entity reaches the query
        if (order != null && ObjectOperations.getPropertyInfo(entityClass, order.split(" ")[0]) != null) {
            query.orderBy(order);
        }
        CrudRuleSet.of(entityClass, page).restrict(query.getQueryParameters());

        List<?> content = ctx.getCrudService().executeQuery(query);
        var nodes = content.stream().map(record -> {
            Object label = labelName != null ? ObjectOperations.invokeGetMethod(record, labelName) : null;
            return new TreeNodeData(String.valueOf(DomainUtils.findEntityId(record)),
                    String.valueOf(label != null ? label : record));
        }).toList();

        var result = new ListResult();
        result.setData(nodes);
        result.setResponse("OK");
        return RestNavigationContext.buildJsonResponse((ViewDescriptor) null, result, "OK");
    }

    /** The property a node shows: `labelName` or `rootLabelField` of the CRUD view, else `name`; null to use toString. */
    private static String treeLabel(Class<?> entityClass) {
        var params = Viewers.findViewDescriptor(entityClass, "crud").getParams();
        for (Object name : new Object[]{params.get("labelName"), params.get(Viewers.PARAM_ROOT_LABEL_FIELD), "name"}) {
            if (name != null && ObjectOperations.getPropertyInfo(entityClass, name.toString()) != null) {
                return name.toString();
            }
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Read one (single entity)
    // -------------------------------------------------------------------------

    /**
     * Returns a single entity identified by {@code id} from the {@link CrudPage} resolved by {@code path}.
     *
     * @param path    the navigation path resolving to a {@link CrudPage}
     * @param id      the entity identifier
     * @param request the current HTTP request
     * @return a JSON response with the entity data
     * @throws PageNotFoundException if no entity with the given {@code id} exists
     */
    public ResponseEntity<String> readOne(String path, Long id, HttpServletRequest request) {
        CrudPage page = ctx.findCrudPage(path);
        Class entityClass = page.getEntityClass();

        ViewDescriptor descriptor = RestNavigationContext.getJsonFormDescriptor(entityClass);
        ResponseEntity<String> metadata = RestNavigationContext.getMetadata(request, descriptor);
        if (metadata != null) {
            return metadata;
        }

        Object result = ctx.findInScope(page, id);

        return RestNavigationContext.buildJsonResponse(descriptor, result, "OK");
    }

    // -------------------------------------------------------------------------
    // ListResult builder (also used by other callers)
    // -------------------------------------------------------------------------

    /**
     * Builds a {@link ListResult} from a raw content list, handling paged data sources
     * when the content is a {@link PagedList}.
     *
     * @param content    the raw list returned by the query
     * @param paginator  the {@link DataPaginator} associated with the query; may be {@code null}
     * @param currentPage the requested page number (1-based); ignored when {@code <= 0}
     * @return a populated {@link ListResult} ready for serialization
     */
    public static ListResult buildListResult(List content, DataPaginator paginator, int currentPage) {
        ListResult result = new ListResult();
        if (content instanceof PagedList pagedList && paginator != null) {
            if (currentPage > 0) {
                pagedList.getDataSource().setActivePage(currentPage);
            }
            result.setData(pagedList.getDataSource().getPageData());
            result.setPageable(paginator);
        } else {
            result.setData(content);
        }
        result.setResponse("OK");
        return result;
    }
}

