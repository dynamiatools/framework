package tools.dynamia.web.navigation;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.logger.LoggingService;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.CrudRuleSet;
import tools.dynamia.viewers.JsonView;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a client needs before showing the CRUD of a page: which writes the current user may do, and the values a new record
 * starts with (the field defaults of the entity), so its form shows them.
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

        try {
            var descriptor = RestNavigationContext.getJsonFormDescriptor(page.getEntityClass(), true);
            var view = new JsonView<>(descriptor);
            Object blank = ObjectOperations.newInstance(page.getEntityClass());
            CrudRuleSet.of(page.getEntityClass(), page).onNew(blank);
            view.setValue(blank);
            result.set("defaults", mapper.readTree(view.renderJson()));
        } catch (Exception e) {
            // An entity that cannot be created or serialized empty has no defaults to show
            LOGGER.warn("No default values for " + page.getEntityClass().getName() + ": " + e.getMessage());
        }

        return ResponseEntity.status(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body(result.toString());
    }
}
