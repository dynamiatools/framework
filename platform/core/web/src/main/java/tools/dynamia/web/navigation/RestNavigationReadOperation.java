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

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.BeanSorter;
import tools.dynamia.commons.collect.PagedList;
import tools.dynamia.commons.logger.LoggingService;
import tools.dynamia.commons.reflect.AccessMode;
import tools.dynamia.commons.reflect.PropertyInfo;
import tools.dynamia.crud.CrudTrees;
import tools.dynamia.domain.util.DomainUtils;
import tools.dynamia.viewers.util.Viewers;
import tools.dynamia.viewers.Field;
import tools.dynamia.viewers.JsonView;
import tools.dynamia.viewers.JsonViewDescriptorSerializer;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.CrudRuleSet;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.CustomQueryCondition;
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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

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

    private static final LoggingService LOGGER = LoggingService.get(RestNavigationReadOperation.class);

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

        QueryBuilder query = listQuery(page, descriptor);
        ViewDescriptor columns = queryDescriptor(entityClass, descriptor);
        RestNavigationQuerySupport.applyRequestSearch(request, query, columns, "e");
        RestNavigationQuerySupport.applyRequestSorting(request, query, columns);
        if (!RestNavigationQuerySupport.hasRequestSorting(request, columns)) {
            applyDefaultOrder(page, query);
        }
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

        ListResult result = buildListResult(content, paginator, currentPage);
        result.setTotals(totals(page, descriptor,
                q -> RestNavigationQuerySupport.applyRequestSearch(request, q, columns, "e")));
        return RestNavigationContext.buildJsonResponse(descriptor, result, "OK");
    }

    // -------------------------------------------------------------------------
    // Query of a list and its totals
    // -------------------------------------------------------------------------

    /** The records of the list of a page: its conditions and those of the list descriptor. */
    private static QueryBuilder listQuery(CrudPage page, ViewDescriptor descriptor) {
        QueryBuilder query = QueryBuilder.select().from(page.getEntityClass(), "e");
        QueryParameters pageParams = (QueryParameters) page.getAttribute("queryParameters");
        if (pageParams != null) {
            query.where(pageParams.clone());
        }
        RestNavigationQuerySupport.parseConditions(query, descriptor);
        return query;
    }

    /** The order of the table descriptor, unless the page comes with its own. */
    private static void applyDefaultOrder(CrudPage page, QueryBuilder query) {
        QueryParameters pageParams = (QueryParameters) page.getAttribute("queryParameters");
        if (pageParams == null || !pageParams.isSorted()) {
            RestNavigationQuerySupport.applyDefaultOrder(query, page.getEntityClass(), tableDescriptor(page.getEntityClass()));
        }
    }

    /**
     * The whitelist of fields a client may search, filter and sort by: the list descriptor, else the table the metadata
     * endpoint generates for an entity that declares none, which is the one the client draws.
     */
    private static ViewDescriptor queryDescriptor(Class<?> entityClass, ViewDescriptor descriptor) {
        return descriptor != null ? descriptor : Viewers.getViewDescriptor(entityClass, "table");
    }

    private static ViewDescriptor tableDescriptor(Class<?> entityClass) {
        ViewDescriptor table = Viewers.findViewDescriptor(entityClass, "table");
        return table != null ? table : RestNavigationContext.getJsonTableDescriptor(entityClass);
    }

    private static final Set<String> FOOTER_FUNCTIONS = Set.of("sum", "avg", "min", "max");

    /**
     * The numeric columns of the table descriptor with a footer function, by field name. Only what the list itself shows
     * can be totalled. `count` needs no query: it is the total of the list.
     */
    private static Map<String, String> footerFunctions(Class<?> entityClass, ViewDescriptor list) {
        var result = new LinkedHashMap<String, String>();
        ViewDescriptor table = Viewers.findViewDescriptor(entityClass, "table");
        if (table == null) {
            return result;
        }
        for (Field field : table.getFields()) {
            if (!(field.getParams().get("footer") instanceof Map<?, ?> footer) || footer.get("function") == null) {
                continue;
            }
            String function = footer.get("function").toString().trim().toLowerCase(Locale.ROOT);
            Field listed = list != null ? list.getField(field.getName()) : null;
            Class<?> type = RestNavigationQuerySupport.persistentType(entityClass, field.getName());
            if (FOOTER_FUNCTIONS.contains(function) && isShown(field) && (listed == null || isShown(listed))
                    && type != null && isNumber(type)) {
                result.put(field.getName(), function);
            }
        }
        return result;
    }

    private static boolean isShown(Field field) {
        return field.isVisible() && !JsonViewDescriptorSerializer.isWriteOnly(field);
    }

    private static boolean isNumber(Class<?> type) {
        return Number.class.isAssignableFrom(type) || type.isPrimitive() && type != boolean.class && type != char.class;
    }

    /**
     * The footer totals over every record of the list, not only the page, as the ZK table computes them: one aggregate query
     * with the same conditions, filters, search and restrictions as the list, and no order.
     *
     * @param page    the CRUD page
     * @param list    the list descriptor
     * @param filters adds what the client asked for (filters, search)
     * @return the totals by field name, or {@code null} when the table declares none or they cannot be computed
     */
    private Map<String, Object> totals(CrudPage page, ViewDescriptor list, Consumer<QueryBuilder> filters) {
        Class<?> entityClass = page.getEntityClass();
        Map<String, String> functions = footerFunctions(entityClass, list);
        if (functions.isEmpty()) {
            return null;
        }
        try {
            QueryBuilder query = listQuery(page, list);
            filters.accept(query);
            CrudRuleSet.of(entityClass, page).restrict(query.getQueryParameters());
            query.customSelect("select " + functions.entrySet().stream()
                    .map(entry -> entry.getValue() + "(e." + entry.getKey() + ")")
                    .collect(Collectors.joining(", ")));
            QueryParameters params = query.getQueryParameters();
            // an empty sorter, so no default order of the entity is added to an aggregate
            params.sort(new BeanSorter<>());
            params.paginate((DataPaginator) null);

            List<?> rows = ctx.getCrudService().executeQuery(query);
            if (rows.isEmpty()) {
                return null;
            }
            Object[] values = rows.getFirst() instanceof Object[] array ? array : new Object[]{rows.getFirst()};
            var result = new LinkedHashMap<String, Object>();
            int index = 0;
            for (String name : functions.keySet()) {
                result.put(name, values[index++]);
            }
            return result;
        } catch (RuntimeException e) {
            // the list is still of use without its footer
            LOGGER.error("Error computing the totals of " + entityClass.getName(), e);
            return null;
        }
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
        ViewDescriptor columns = queryDescriptor(entityClass, descriptor);
        var context = new QueryContext(path, entityClass, columns, QueryOperation.LIST);

        QueryBuilder query = listQuery(page, descriptor);
        spec = QuerySpecProcessor.process(context, spec, query, "e");
        if (spec.sort().isEmpty()) {
            applyDefaultOrder(page, query);
        }
        CrudRuleSet.of(entityClass, page).restrict(query.getQueryParameters());

        int currentPage = spec.page() == null ? 1 : spec.page();
        query.getQueryParameters().paginate(QuerySpecProcessor.pageSize(spec));

        List content = ctx.getCrudService().executeQuery(query);
        DataPaginator paginator = query.getQueryParameters().getPaginator();
        ListResult result = buildListResult(content, paginator, currentPage);
        QuerySpec checked = spec;
        result.setTotals(totals(page, descriptor, q -> QuerySpecProcessor.applyFilters(checked, q, columns, "e")));
        return RestNavigationContext.buildJsonResponse(descriptor, result, "OK");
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
     * @param data  values of the fields of the `tree` view, as the rows of a list; null without that view
     */
    public record TreeNodeData(String id, String label, @JsonInclude(JsonInclude.Include.NON_NULL) JsonNode data) {
    }

    /**
     * The roots of a tree CRUD, or the children of the record in the `parent` request param. The page conditions and the
     * `CrudRules` apply to every node, and the parent has to be one the user can reach.
     * <p>
     * With the `_q` request param (and no parent) it searches, as the ZK `FindAction` does: the result is every record of
     * any level that matches, as a flat list with no ancestors, and each one can be expanded with its own `parent` read.
     * The fields searched are the `searchFields` attribute of the `FindAction` of the CRUD view, else the visible ones.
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

        ViewDescriptor tree = Viewers.findViewDescriptor(entityClass, "tree");
        String parent = request.getParameter("parent");
        boolean roots = parent == null || parent.isBlank();
        String search = request.getParameter(RestNavigationQuerySupport.SEARCH_PARAM);
        // a search, by text or by fields, looks at every level
        boolean searching = roots && search != null && !search.isBlank();
        boolean filtering = roots && applyTreeFilters(path, entityClass, tree, request.getParameter(FILTERS_PARAM), query);
        if (searching && !applyTreeSearch(query, entityClass, tree, search.trim())) {
            return treeResponse(List.of());
        }
        if (roots && !searching && !filtering) {
            query.and("e." + parentName + " is null");
        } else if (!roots) {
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
        // As the ZK tree, which reads its branches with no order of its own (neither the label nor the `orderBy` of the tree
        // view): the `@OrderBy` of the entity, which the CrudService adds, else the order the records were created in
        if ((pageParams == null || !pageParams.isSorted()) && !entityClass.isAnnotationPresent(tools.dynamia.domain.OrderBy.class)) {
            query.orderBy("e.id ASC");
        }
        CrudRuleSet.of(entityClass, page).restrict(query.getQueryParameters());

        List<?> content = ctx.getCrudService().executeQuery(query);
        JsonView<Object> row = tree != null ? new JsonView<>(tree) : null;
        return treeResponse(content.stream().map(record -> {
            Object label = labelName != null ? ObjectOperations.invokeGetMethod(record, labelName) : null;
            JsonNode data = null;
            if (row != null) {
                row.setValue(record);
                data = SPEC_MAPPER.readTree(row.renderJson());
            }
            return new TreeNodeData(String.valueOf(DomainUtils.findEntityId(record)),
                    String.valueOf(label != null ? label : record), data);
        }).toList());
    }

    /** The request param of the advanced search of a tree: a {@code QuerySpec} as JSON, of which the filters are used. */
    static final String FILTERS_PARAM = "_filters";

    /**
     * Adds the field filters of the advanced search, checked as those of {@link #find}: only visible fields of the `tree`
     * view (else of the list), with bound values.
     *
     * @return whether there was any filter
     */
    private static boolean applyTreeFilters(String path, Class<?> entityClass, ViewDescriptor tree, String json, QueryBuilder query) {
        QuerySpec spec = parseSpec(json);
        if (spec.filters().isEmpty()) {
            return false;
        }
        ViewDescriptor descriptor = tree != null ? tree : RestNavigationContext.getJsonTableDescriptor(entityClass);
        var filtersOnly = new QuerySpec(spec.version(), spec.filters(), null, List.of(), null, null);
        QuerySpecProcessor.process(new QueryContext(path, entityClass, descriptor, QueryOperation.LIST), filtersOnly, query, "e");
        return true;
    }

    private static ResponseEntity<String> treeResponse(List<TreeNodeData> nodes) {
        var result = new ListResult();
        result.setData(nodes);
        result.setResponse("OK");
        return RestNavigationContext.buildJsonResponse((ViewDescriptor) null, result, "OK");
    }

    /**
     * Adds the condition of a tree search: any of the searched fields matches the text.
     *
     * @return false when no field can match it, so nothing is found
     */
    private static boolean applyTreeSearch(QueryBuilder query, Class<?> entityClass, ViewDescriptor tree, String text) {
        var conditions = new ArrayList<String>();
        var values = new LinkedHashMap<String, Object>();
        for (String name : searchFields(entityClass, tree)) {
            PropertyInfo property = ObjectOperations.getPropertyInfo(entityClass, name);
            if (property == null) {
                continue;
            }
            String param = "treeSearch" + values.size();
            if (property.getType() == String.class) {
                conditions.add("lower(e." + name + ") like :" + param);
                // as the like of the ZK search, "find this" matches "%find%this%"
                values.put(param, "%" + text.toLowerCase(Locale.ROOT).replace(' ', '%') + "%");
            } else {
                Object value = searchValue(property.getType(), text);
                if (value != null) {
                    conditions.add("e." + name + " = :" + param);
                    values.put(param, value);
                }
            }
        }
        if (conditions.isEmpty()) {
            return false;
        }
        query.getQueryParameters().add(RestNavigationQuerySupport.SEARCH_PARAM, new CustomQueryCondition(
                "(" + String.join(" or ", conditions) + ")", q -> values.forEach(q::setParameter)));
        return true;
    }

    private static List<String> searchFields(Class<?> entityClass, ViewDescriptor tree) {
        var crud = Viewers.findViewDescriptor(entityClass, "crud");
        if (crud != null && crud.getParams().get(Viewers.PARAM_ACTIONS) instanceof Map<?, ?> actions
                && actions.get("FindAction") instanceof Map<?, ?> find
                && find.get("attributes") instanceof Map<?, ?> attributes
                && attributes.get("searchFields") instanceof List<?> fields) {
            return fields.stream().map(String::valueOf).toList();
        }
        ViewDescriptor descriptor = tree != null ? tree : RestNavigationContext.getJsonTableDescriptor(entityClass);
        if (descriptor == null) {
            return List.of();
        }
        return descriptor.getFields().stream()
                .filter(field -> field.isVisible() && !JsonViewDescriptorSerializer.isWriteOnly(field) && isPersistent(field))
                .map(Field::getName)
                .toList();
    }

    /** A writable property backed by a field that is stored: any other one breaks the query. */
    private static boolean isPersistent(Field field) {
        PropertyInfo property = field.getPropertyInfo();
        if (property == null || property.getAccessMode() != AccessMode.READ_WRITE || property.isTransient()) {
            return false;
        }
        var member = property.getField();
        return member != null && Arrays.stream(member.getAnnotations())
                .noneMatch(annotation -> "Transient".equals(annotation.annotationType().getSimpleName()));
    }

    /** The text as a value of an enum or number property, or null when it is not one. */
    private static Object searchValue(Class<?> type, String text) {
        if (type.isEnum()) {
            return Arrays.stream(type.getEnumConstants())
                    .filter(constant -> ((Enum<?>) constant).name().equalsIgnoreCase(text))
                    .findFirst().orElse(null);
        }
        try {
            if (type == Long.class || type == long.class) {
                return Long.valueOf(text);
            } else if (type == Integer.class || type == int.class) {
                return Integer.valueOf(text);
            } else if (type == Short.class || type == short.class) {
                return Short.valueOf(text);
            } else if (type == Double.class || type == double.class) {
                return Double.valueOf(text);
            } else if (type == Float.class || type == float.class) {
                return Float.valueOf(text);
            } else if (type == BigDecimal.class) {
                return new BigDecimal(text);
            } else if (type == BigInteger.class) {
                return new BigInteger(text);
            }
        } catch (NumberFormatException ignored) {
            // not a number: this field cannot match
        }
        return null;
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
                // the only place that moves the page: the data source loads the records when it sees the page change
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

