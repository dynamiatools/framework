package tools.dynamia.app.controllers;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.DependsOn;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import tools.dynamia.actions.*;
import tools.dynamia.actions.flow.FlowScope;
import tools.dynamia.actions.flow.FlowTokenException;
import tools.dynamia.app.metadata.ActionMetadata;
import tools.dynamia.app.metadata.ApplicationMetadataLoader;
import tools.dynamia.commons.logger.LoggingService;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.headless.HeadlessCrudRemoteAction;
import tools.dynamia.crud.headless.HeadlessRecords;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.util.DomainUtils;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.navigation.NavigationNotAllowedException;
import tools.dynamia.navigation.PageNotFoundException;
import tools.dynamia.navigation.RemoteActionContext;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.util.Viewers;
import tools.dynamia.web.navigation.ErrorResult;
import tools.dynamia.web.navigation.RestChildAccess;
import tools.dynamia.web.navigation.RestNavigationAuthorizer;
import tools.dynamia.web.navigation.RestNavigationContext;

import java.util.*;

/**
 * Actions of a {@code CrudPage}, for REST clients. Unlike the entity endpoints of {@link ApplicationMetadataController},
 * the page is part of the request, so the same rules of the page apply: access to it, the permission of the action on it
 * (see {@link RemoteActionContext}) and the scope of its records.
 * <ul>
 *   <li>GET /apps/api/metadata/pages/actions?page={virtualPath} - Actions the current user may run on the page</li>
 *   <li>POST /apps/api/metadata/pages/actions/{action}?page={virtualPath} - Execute one of them</li>
 * </ul>
 * The page is always taken from the URL, and so is the entity: the body's {@code dataType} is ignored. Every record the
 * request points to ({@code dataId}, {@code data.id}, {@code data.ids}, a list body) must be in the scope of the page.
 * The built-in save and delete actions must also pass the {@link RestNavigationAuthorizer}s of the page.
 * Failures are real HTTP statuses with an {@link ErrorResult} body.
 */
@RestController
@RequestMapping(value = ApplicationMetadataController.PATH + "/pages/actions", produces = "application/json")
@Tag(name = "DynamiaApplicationMetadata")
@DependsOn({"applicationInfo"})
public class PageActionsController {

    private final static LoggingService logger = LoggingService.get(PageActionsController.class);

    private final ApplicationMetadataLoader metadataLoader;
    private final ModuleContainer moduleContainer;

    public PageActionsController(ApplicationMetadataLoader metadataLoader, ModuleContainer moduleContainer) {
        this.metadataLoader = metadataLoader;
        this.moduleContainer = moduleContainer;
    }

    /**
     * @param page virtual path of a CrudPage
     * @return the actions the current user may execute on the page
     */
    @GetMapping(value = "", produces = "application/json")
    public List<ActionMetadata> getPageActions(@RequestParam("page") String page) {
        var context = context();
        CrudPage crudPage = context.findCrudPage(page);
        return RemoteActionContext.call(crudPage, () -> executableActions(crudPage)
                .filter(action -> !isTurnedOff(crudPage, action) && ApplicationMetadataController.isAllowed(action)
                        && canWrite(context, crudPage, action))
                .map(action -> {
                    var metadata = new ActionMetadata(action);
                    metadata.setEndpoint(ApplicationMetadataController.PATH + "/pages/actions/" + action.getId()
                            + "?page=" + crudPage.getVirtualPath());
                    return metadata;
                })
                .toList());
    }

    /**
     * Executes an action of a page, with the same body and flow protocol as the entity endpoint. A resume token is only
     * valid on the page that issued it.
     *
     * @param action  the action id
     * @param page    virtual path of a CrudPage
     * @param request the execution request
     * @return {@code 200} with the response of the action
     */
    @PostMapping(value = "/{action}", produces = "application/json", consumes = "application/json")
    public ResponseEntity<Object> executePageAction(@PathVariable("action") String action, @RequestParam("page") String page,
                                                    @RequestBody ActionExecutionRequest request,
                                                    HttpServletRequest httpRequest) {
        var context = context();
        CrudPage crudPage = context.findCrudPage(page);
        return RemoteActionContext.call(crudPage, () -> FlowScope.call("page:" + crudPage.getVirtualPath(),
                () -> execute(context, crudPage, action, request, httpRequest.getRequestURI())));
    }

    private ResponseEntity<Object> execute(RestNavigationContext context, CrudPage page, String actionId,
                                           ActionExecutionRequest request, String path) {
        RemoteAction action = executableActions(page).filter(a -> a.getId().equals(actionId)).findFirst()
                .orElseThrow(() -> new PageNotFoundException("Action " + actionId + " not found"));
        if (action instanceof HeadlessCrudRemoteAction headless) {
            action = new HeadlessCrudRemoteAction(headless.getDelegate(), records(context, page));
        }
        if (isTurnedOff(page, action) || !ApplicationMetadataController.isAllowed(action)) {
            return error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Action " + actionId + " not allowed", path);
        }

        request.setDataType(page.getEntityClass().getName());
        var inspection = RemoteActionRecords.inspect(action, request);
        var writes = RemoteActionRecords.writes(action);
        if (!writes.isEmpty()) {
            var operation = writes.size() == 1 ? writes.getFirst()
                    : ApplicationMetadataController.hasEntityId(inspection.original())
                    ? RestNavigationAuthorizer.Operation.UPDATE : RestNavigationAuthorizer.Operation.CREATE;
            if (!context.isOperationAllowed(page, operation)) {
                return error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", operation + " not allowed on this page", path);
            }
        }
        inspection.ids().forEach(id -> findInScope(context, page, id));
        RemoteActionRecords.verifyReferences(page.getEntityClass(), records(context, page), inspection.data());

        if (!ApplicationMetadataController.isApplicableState(action, request)) {
            return error(HttpStatus.CONFLICT, "CONFLICT", "Action " + actionId + " is not applicable to the current state", path);
        }
        logger.info("Executing action " + actionId + " on page " + page.getVirtualPath());
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(Actions.execute(action, request));
    }

    private RestNavigationContext context() {
        return new RestNavigationContext(moduleContainer, DomainUtils.lookupCrudService());
    }

    private java.util.stream.Stream<RemoteAction> executableActions(CrudPage page) {
        return metadataLoader.loadEntityActions(page.getEntityClass(), true).stream()
                .filter(a -> a instanceof RemoteAction && new ActionMetadata(a).isExecutable())
                .map(a -> (RemoteAction) a);
    }

    /** {@code actions.<ActionId>.enabled: false} in the crud descriptor of the entity. */
    private static boolean isTurnedOff(CrudPage page, RemoteAction action) {
        ViewDescriptor descriptor = Viewers.findViewDescriptor(page.getEntityClass(), "crud");
        if (descriptor == null || !(descriptor.getParams().get(Viewers.PARAM_ACTIONS) instanceof Map<?, ?> actions)) {
            return false;
        }
        var ids = new HashSet<String>();
        ids.add(action.getId());
        if (action instanceof HeadlessCrudRemoteAction headless) {
            ids.add(headless.getDelegate().getId());
        }
        return ids.stream().anyMatch(id -> actions.get(id) instanceof Map<?, ?> params
                && "false".equals(String.valueOf(params.get("enabled"))));
    }

    /** A built-in write is listed when the page allows at least one of its operations. */
    private static boolean canWrite(RestNavigationContext context, CrudPage page, RemoteAction action) {
        var writes = RemoteActionRecords.writes(action);
        return writes.isEmpty() || writes.stream().anyMatch(operation -> context.isOperationAllowed(page, operation));
    }

    private static HeadlessRecords records(RestNavigationContext context, CrudPage page) {
        return RemoteActionRecords.records((entityClass, id) -> findInScope(context, page, id),
                value -> context.verifyReference(page, value),
                new RestChildAccess(value -> context.verifyReference(page, value)),
                newRecord -> context.isOperationAllowed(page, newRecord
                        ? RestNavigationAuthorizer.Operation.CREATE : RestNavigationAuthorizer.Operation.UPDATE));
    }

    private static Object findInScope(RestNavigationContext context, CrudPage page, Object id) {
        Long number = null;
        if (id instanceof Long || id instanceof Integer || id instanceof String) {
            try {
                number = Long.valueOf(id.toString());
            } catch (NumberFormatException e) {
                // not an id of this page: reported as not found
            }
        }
        if (number == null) {
            throw new PageNotFoundException(page.getEntityClass().getSimpleName() + " with id " + id + " not found");
        }
        return context.findInScope(page, number);
    }

    @ExceptionHandler(PageNotFoundException.class)
    ResponseEntity<Object> notFound(PageNotFoundException e, HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage(), request);
    }

    @ExceptionHandler(NavigationNotAllowedException.class)
    ResponseEntity<Object> notAllowed(NavigationNotAllowedException e, HttpServletRequest request) {
        return error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", e.getMessage(), request);
    }

    @ExceptionHandler(FlowTokenException.class)
    ResponseEntity<Object> invalidToken(FlowTokenException e, HttpServletRequest request) {
        return error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", e.getMessage(), request);
    }

    @ExceptionHandler(ValidationError.class)
    ResponseEntity<Object> invalid(ValidationError e, HttpServletRequest request) {
        logger.warn("Validation error on: " + request.getRequestURI() + " - " + e.getMessage());
        return ApplicationMetadataController.validationErrorResponse(e, request);
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class})
    ResponseEntity<Object> badRequest(Exception e, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "BAD_REQUEST", e.getMessage(), request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> failed(Exception e, HttpServletRequest request) {
        logger.error("Unexpected error on: " + request.getRequestURI(), e);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred", request);
    }

    private static ResponseEntity<Object> error(HttpStatus status, String code, String message, HttpServletRequest request) {
        return error(status, code, message, request.getRequestURI());
    }

    private static ResponseEntity<Object> error(HttpStatus status, String code, String message, String path) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResult(status.value(), code, message, path));
    }
}
