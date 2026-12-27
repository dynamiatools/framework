package tools.dynamia.web.navigation;

import java.time.temporal.Temporal;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.logger.LoggingService;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.CrudRuleSet;
import tools.dynamia.crud.query.QuerySpecLimits;
import tools.dynamia.viewers.JsonView;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a client needs before showing the CRUD of a page: which writes the current user may do, the values a new record
 * starts with (the field defaults of the entity), so its form shows them, the filters the list starts with and the choices
 * of the fields the rules fill.
 */
public class RestNavigationFormContextOperation {

    private static final LoggingService LOGGER = LoggingService.get(RestNavigationFormContextOperation.class);

    private final RestNavigationContext ctx;

    public RestNavigationFormContextOperation(RestNavigationContext ctx) {
        this.ctx = ctx;
    }

    public ResponseEntity<String> formContext(String path) {
        CrudPage page = ctx.findCrudPage(path);
        var mapper = JsonMapper.builder().build();
        ObjectNode result = mapper.createObjectNode();
        var operations = result.putObject("operations");
        for (var operation : RestNavigationAuthorizer.Operation.values()) {
            operations.put(operation.name().toLowerCase(), ctx.isOperationAllowed(page, operation));
        }

        var rules = CrudRuleSet.of(page.getEntityClass(), page);
        var filters = initialFilters(page, rules);
        if (!filters.isEmpty()) {
            result.set("filters", mapper.valueToTree(filters));
        }
        var options = rules.options();
        if (!options.isEmpty()) {
            result.set("options", mapper.valueToTree(options));
        }

        try {
            var descriptor = RestNavigationContext.getJsonFormDescriptor(page.getEntityClass(), true);
            var view = new JsonView<>(descriptor);
            Object blank = ObjectOperations.newInstance(page.getEntityClass());
            rules.onNew(blank);
            view.setValue(blank);
            result.set("defaults", mapper.readTree(view.renderJson()));
        } catch (Exception e) {
            // An entity that cannot be created or serialized empty has no defaults to show
            LOGGER.warn("No default values for " + page.getEntityClass().getName() + ": " + e.getMessage());
        }

        return ResponseEntity.status(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body(result.toString());
    }

    /** The initial filters the list can apply: `POST /find` only takes visible fields of the table view. */
    private static Map<String, Object> initialFilters(CrudPage page, CrudRuleSet rules) {
        var filters = rules.filters();
        if (filters.isEmpty()) {
            return filters;
        }
        var table = RestNavigationContext.getJsonTableDescriptor(page.getEntityClass());
        filters.entrySet().removeIf(filter -> {
            var field = table != null ? table.getField(filter.getKey()) : null;
            var value = filter.getValue();
            boolean usable = field != null && field.isVisible() && !QuerySpecLimits.RESERVED_FIELDS.contains(filter.getKey())
                    && (value instanceof String || value instanceof Number || value instanceof Boolean
                    || value instanceof Enum<?> || value instanceof Temporal);
            if (!usable) {
                LOGGER.warn("Ignored initial filter " + filter.getKey() + " of " + page.getEntityClass().getName()
                        + ": it needs a visible field of the table view and a simple value");
            }
            return !usable;
        });
        return filters;
    }
}
