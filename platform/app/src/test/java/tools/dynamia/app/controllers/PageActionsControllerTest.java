package tools.dynamia.app.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.dynamia.actions.*;
import tools.dynamia.app.metadata.ApplicationMetadataLoader;
import tools.dynamia.commons.ApplicableClass;
import tools.dynamia.crud.*;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.jpa.SimpleEntity;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.domain.util.QueryBuilder;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.*;
import tools.dynamia.ui.UIMessages;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;
import tools.dynamia.web.navigation.RestNavigationAuthorizer;

import java.lang.reflect.Proxy;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class PageActionsControllerTest {

    /** What the actions received, by the last execution. */
    static final List<Object> received = new ArrayList<>();

    @RunsOn(ActionRuntime.HEADLESS)
    public static class TouchAction extends AbstractCrudAction {
        public TouchAction() {
            setApplicableStates(CrudState.get(CrudState.READ, CrudState.CREATE, CrudState.UPDATE));
            setApplicableClasses(ApplicableClass.get(PageBook.class));
        }

        @Override
        public void actionPerformed(CrudActionEvent evt) {
            received.add(evt.getData());
        }
    }

    @RunsOn(ActionRuntime.HEADLESS)
    public static class AskAction extends AbstractCrudAction {
        public AskAction() {
            setApplicableStates(CrudState.get(CrudState.READ));
            setApplicableClasses(ApplicableClass.get(PageBook.class));
        }

        @Override
        public void actionPerformed(CrudActionEvent evt) {
            UIMessages.showQuestion("Sure?", () -> received.add(evt.getData()));
        }
    }

    @RunsOn(ActionRuntime.HEADLESS)
    public static class OffAction extends TouchAction {
    }

    @RunsOn(ActionRuntime.HEADLESS)
    public static class AuthorOnlyAction extends AbstractCrudAction {
        public AuthorOnlyAction() {
            setApplicableClasses(ApplicableClass.get(PageAuthor.class));
        }

        @Override
        public void actionPerformed(CrudActionEvent evt) {
        }
    }

    public static class PlainRemoteAction extends AbstractCrudRemoteAction {
        public PlainRemoteAction() {
            setId("plain");
            setApplicableStates(CrudState.get(CrudState.READ, CrudState.CREATE));
            setApplicableClasses(ApplicableClass.get(PageBook.class));
        }

        @Override
        public ActionExecutionResponse execute(ActionExecutionRequest request) {
            received.add(request.getData());
            return new ActionExecutionResponse("ok");
        }
    }

    private final ObjectMapper mapper = new ObjectMapper();
    private final Set<String> denied = new HashSet<>();
    private final List<Object> restrictionSaw = new ArrayList<>();
    private boolean pageDenied;
    private CrudService crudService;
    private Page pageA;
    private Page pageB;
    private MockMvc mvc;

    private static PageBook book(long id) {
        var book = new PageBook();
        book.setId(id);
        return book;
    }

    @BeforeEach
    void setUp() {
        received.clear();
        Containers.get().removeAllContainers();
        var container = new SimpleObjectContainer();

        crudService = mock(CrudService.class);
        when(crudService.find(any(), any(java.io.Serializable.class))).thenAnswer(call ->
                call.getArgument(0) == PageBook.class ? book(((Number) call.getArgument(1)).longValue()) : null);
        // only book 1 is in the scope of the scoped page
        when(crudService.executeQuery(any(QueryBuilder.class))).thenAnswer(call ->
                call.getArgument(0).toString().contains("e.id = 1") ? List.of(book(1)) : List.of());
        container.addObject("crudService", crudService);

        var crudDescriptor = new DefaultViewDescriptor(PageBook.class, "crud");
        crudDescriptor.addParam("actions", Map.of(ActionRuntimes.headlessId(OffAction.class), Map.of("enabled", false)));
        var form = new DefaultViewDescriptor(PageBook.class, "form", true);
        container.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor", "getDescriptor" -> "crud".equals(args[args.length - 1]) ? crudDescriptor
                            : "form".equals(args[args.length - 1]) ? form : (ViewDescriptor) null;
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));

        var actionRestriction = new ActionRestriction() {
            @Override
            public int getOrder() {
                return 0;
            }

            @Override
            public Boolean actionAllowed(Action action) {
                restrictionSaw.add(List.of(action.getClass(), RemoteActionContext.isRemote(),
                        Optional.ofNullable(RemoteActionContext.currentPage())));
                return denied.contains(action.getClass().getSimpleName()) ? false : null;
            }
        };
        container.addObject("actionRestriction", actionRestriction);
        var navigationRestriction = new NavigationRestriction() {
            @Override
            public int getOrder() {
                return 0;
            }

            @Override
            public Boolean allowAccess(NavigationElement element) {
                return pageDenied ? false : null;
            }
        };
        container.addObject("navigationRestriction", navigationRestriction);
        RestNavigationAuthorizer authorizer = new RestNavigationAuthorizer() {
            @Override
            public boolean isAllowed(Page page, Operation operation) {
                return true;
            }

            @Override
            public boolean isReferenceAllowed(Page page, Object reference) {
                return !Long.valueOf(99).equals(((SimpleEntity) reference).getId());
            }
        };
        container.addObject("authorizer", authorizer);

        container.addObject("touch", new TouchAction());
        container.addObject("ask", new AskAction());
        container.addObject("off", new OffAction());
        container.addObject("authorOnly", new AuthorOnlyAction());
        container.addObject("plain", new PlainRemoteAction());
        Containers.get().installObjectContainer(container);

        var modules = new ModuleContainer();
        var module = new tools.dynamia.navigation.Module("store", "Store");
        pageA = new CrudPage("books", "Books", PageBook.class);
        pageB = new CrudPage("scoped", "Scoped", PageBook.class);
        pageB.addAttribute("queryParameters", QueryParameters.with("title", "x"));
        module.addPage(pageA);
        module.addPage(pageB);
        modules.installModule(module);
        container.addObject("modules", modules);

        var loader = new ApplicationMetadataLoader(null, null);
        mvc = MockMvcBuilders.standaloneSetup(new PageActionsController(loader, modules),
                new ApplicationMetadataController(loader, null)).build();
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private static final String PAGE_A = "store/books";
    private static final String PAGE_B = "store/scoped";
    private static final String TOUCH = ActionRuntimes.headlessId(TouchAction.class);
    private static final String ASK = ActionRuntimes.headlessId(AskAction.class);

    private record Result(int status, JsonNode body) {
    }

    @Test
    void metadataByPathAsksItsRestrictionsWithThePageOnlyWhenTheUserMayOpenIt() {
        var modules = Containers.get().findObject(ModuleContainer.class);
        var factory = mock(ViewDescriptorFactory.class);
        when(factory.getDescriptor(eq(PageBook.class), anyString()))
                .thenReturn(new DefaultViewDescriptor(PageBook.class, "form"));
        var controller = new ApplicationMetadataController(new ApplicationMetadataLoader(null, factory), factory);

        restrictionSaw.clear();
        var metadata = controller.getEntityMetadataByPath(modules.findPage(PAGE_A).getVirtualPath());

        assertEquals("PageBook", metadata.getId());
        assertFalse(restrictionSaw.isEmpty());
        assertTrue(restrictionSaw.stream().allMatch(seen -> ((List<?>) seen).get(2).equals(Optional.of(pageA))),
                restrictionSaw.toString());

        // the endpoint of the entity has no page, and must not borrow one
        restrictionSaw.clear();
        controller.getEntityMetadata("PageBook");
        assertTrue(restrictionSaw.stream().allMatch(seen -> ((List<?>) seen).get(2).equals(Optional.empty())),
                restrictionSaw.toString());

        pageDenied = true;
        restrictionSaw.clear();
        controller.getEntityMetadataByPath(PAGE_A);
        assertTrue(restrictionSaw.stream().allMatch(seen -> ((List<?>) seen).get(2).equals(Optional.empty())),
                restrictionSaw.toString());
    }

    private Result execute(String action, String page, String body) throws Exception {
        var response = mvc.perform(post(ApplicationMetadataController.PATH + "/pages/actions/" + action)
                .param("page", page).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        return new Result(response.getStatus(), mapper.readTree(response.getContentAsString()));
    }

    private void assertStatus(int status, String action, String page, String body) throws Exception {
        var result = execute(action, page, body);
        assertEquals(status, result.status(), result.body().toString());
    }

    @Test
    void listsTheExecutableActionsTheUserMayRunOnThePage() throws Exception {
        denied.add("AskAction");
        var response = mvc.perform(get(ApplicationMetadataController.PATH + "/pages/actions").param("page", PAGE_A))
                .andReturn().getResponse();

        assertEquals(200, response.getStatus());
        var ids = new HashSet<String>();
        mapper.readTree(response.getContentAsString()).forEach(a -> ids.add(a.get("id").asText()));
        assertEquals(Set.of(TOUCH, "plain"), ids);
    }

    @Test
    void anAllowedActionRunsAndTheRestrictionSeesTheDelegateAndThePage() throws Exception {
        assertStatus(200, TOUCH, PAGE_A, "{\"dataId\":\"1\"}");

        assertEquals(1L, ((PageBook) received.get(0)).getId());
        assertTrue(restrictionSaw.contains(List.of(TouchAction.class, true, Optional.of(pageA))));
        assertFalse(RemoteActionContext.isRemote());
    }

    @Test
    void theEntityEndpointIsRemoteWithoutPageAndAsksAboutTheDelegate() {
        var headless = new tools.dynamia.crud.headless.HeadlessCrudRemoteAction(new TouchAction());
        RemoteActionContext.call(null, () -> ApplicationMetadataController.isAllowed(headless));

        assertEquals(List.of(List.of(TouchAction.class, true, Optional.empty())), restrictionSaw);
    }

    @Test
    void deniedPageAndDeniedActionAreForbidden() throws Exception {
        denied.add("TouchAction");
        assertStatus(403, TOUCH, PAGE_A, "{\"dataId\":\"1\"}");

        denied.clear();
        pageDenied = true;
        assertStatus(403, TOUCH, PAGE_A, "{\"dataId\":\"1\"}");
        assertTrue(received.isEmpty());
    }

    @Test
    void anActionOffInTheDescriptorIsForbidden() throws Exception {
        assertStatus(403, ActionRuntimes.headlessId(OffAction.class), PAGE_A, "{\"dataId\":\"1\"}");
    }

    @Test
    void unknownPageActionAndActionOfAnotherEntityAreNotFound() throws Exception {
        assertStatus(404, TOUCH, "store/nothing", "{}");
        assertStatus(404, "nothing", PAGE_A, "{}");
        assertStatus(404, ActionRuntimes.headlessId(AuthorOnlyAction.class), PAGE_A, "{}");
    }

    @Test
    void aStateTheActionDoesNotApplyToIsAConflict() throws Exception {
        // an action of a row (menuSupported) is not one of the toolbar: it needs its record
        Containers.get().findObject(AskAction.class).setMenuSupported(true);
        assertStatus(409, ASK, PAGE_A, "{}");
    }

    @Test
    void recordsOutOfTheScopeOfThePageAreNotFound() throws Exception {
        for (String action : List.of(TOUCH, "plain")) {
            assertStatus(200, action, PAGE_B, "{\"dataId\":\"1\"}");
            received.clear();
            assertStatus(404, action, PAGE_B, "{\"dataId\":\"2\"}");
            assertStatus(404, action, PAGE_B, "{\"data\":{\"id\":2}}");
            assertStatus(404, action, PAGE_B, "{\"data\":{\"ids\":[1,\"2\"]}}");
            assertStatus(404, action, PAGE_B, "{\"data\":[1,2]}");
            assertStatus(404, action, PAGE_B, "{\"data\":{\"ids\":[\"1 or 1=1\"]}}");
            assertStatus(404, action, PAGE_B, "{\"dataId\":\"1\",\"resumeToken\":null,\"data\":{\"dataId\":2}}");
            assertTrue(received.isEmpty());
        }
    }

    @Test
    void aForeignReferenceInTheDataIsAValidationError() throws Exception {
        for (String action : List.of(TOUCH, "plain")) {
            var result = execute(action, PAGE_A, "{\"data\":{\"title\":\"a\",\"author\":{\"id\":99}}}");
            assertEquals(422, result.status(), result.body().toString());
            assertEquals("VALIDATION_ERROR", result.body().get("error").asText());
        }
        assertTrue(received.isEmpty());
    }

    @Test
    void aTwoStepFlowRunsOnItsPageOnly() throws Exception {
        var first = execute(ASK, PAGE_A, "{\"dataId\":\"1\"}");
        assertEquals("PENDING", first.body().get("status").asText(), first.body().toString());
        var token = first.body().get("flow").get("resumeToken").asText();
        var answer = "{\"resumeToken\":\"" + token + "\",\"data\":true}";

        assertStatus(403, ASK, PAGE_B, answer);
        // the entity endpoint runs the action outside any flow scope
        var request = new ActionExecutionRequest(true);
        request.setResumeToken(token);
        var onEntity = RemoteActionContext.call(null, () -> ApplicationMetadataController.executeAction(ASK, request,
                new tools.dynamia.app.metadata.ActionMetadata(new tools.dynamia.crud.headless.HeadlessCrudRemoteAction(new AskAction())),
                new org.springframework.mock.web.MockHttpServletRequest()));
        assertEquals(401, ((ActionExecutionResponse) onEntity.getBody()).getStatusCode());
        assertTrue(received.isEmpty());

        var second = execute(ASK, PAGE_A, answer);
        assertEquals("SUCCESS", second.body().get("status").asText(), second.body().toString());
        assertEquals(1, received.size());
    }

    @Test
    void everyPassChecksPermissionAndScope() throws Exception {
        var token = execute(ASK, PAGE_B, "{\"dataId\":\"1\"}").body().get("flow").get("resumeToken").asText();
        var answer = "{\"resumeToken\":\"" + token + "\",\"data\":true}";

        denied.add("AskAction");
        assertStatus(403, ASK, PAGE_B, answer);
        denied.clear();

        when(crudService.executeQuery(any(QueryBuilder.class))).thenReturn(List.of());
        assertStatus(404, ASK, PAGE_B, answer);
        assertTrue(received.isEmpty());
    }

    @Test
    void aForgedTokenDoesNotSkipTheChecks() throws Exception {
        assertStatus(403, "plain", PAGE_A, "{\"resumeToken\":\"junk\",\"data\":{\"id\":1}}");
        assertTrue(received.isEmpty());
    }

    @Test
    void theContextIsCleanAfterAFailure() {
        assertThrows(ValidationError.class, () -> RemoteActionContext.call(pageA, () -> {
            throw new ValidationError("no");
        }));
        assertFalse(RemoteActionContext.isRemote());
        assertNull(RemoteActionContext.currentPage());
    }
}
