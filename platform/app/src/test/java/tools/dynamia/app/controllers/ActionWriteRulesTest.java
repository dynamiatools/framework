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
import tools.dynamia.app.metadata.ApplicationMetadataEntities;
import tools.dynamia.app.metadata.ApplicationMetadataLoader;
import tools.dynamia.app.metadata.EntityMetadata;
import tools.dynamia.commons.ApplicableClass;
import tools.dynamia.crud.*;
import tools.dynamia.crud.actions.DeleteAction;
import tools.dynamia.crud.actions.SaveAction;
import tools.dynamia.crud.headless.HeadlessCrudRemoteAction;
import tools.dynamia.domain.jpa.SimpleEntity;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.navigation.Page;
import tools.dynamia.ui.UIMessages;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;
import tools.dynamia.web.navigation.RestNavigationAuthorizer;

import java.io.Serializable;
import java.lang.reflect.Proxy;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Built-in writes, record checks without page, and metadata shared between users. */
class ActionWriteRulesTest {

    static final List<Object> received = new ArrayList<>();

    @RunsOn(ActionRuntime.HEADLESS)
    public static class BookSaveAction extends SaveAction {
        public BookSaveAction() {
            setApplicableClasses(ApplicableClass.get(PageBook.class));
        }

        @Override
        public void actionPerformed(CrudActionEvent evt) {
            received.add(evt.getData());
        }
    }

    @RunsOn(ActionRuntime.HEADLESS)
    public static class BookDeleteAction extends DeleteAction {
        public BookDeleteAction() {
            setApplicableClasses(ApplicableClass.get(PageBook.class));
        }

        @Override
        public void actionPerformed(CrudActionEvent evt) {
            UIMessages.showQuestion("Sure?", () -> received.add(evt.getData()));
        }
    }

    @RunsOn(ActionRuntime.HEADLESS)
    public static class LookAction extends AbstractCrudAction {
        public LookAction() {
            setApplicableStates(CrudState.get(CrudState.READ, CrudState.CREATE, CrudState.UPDATE));
            setApplicableClasses(ApplicableClass.get(PageBook.class));
        }

        @Override
        public void actionPerformed(CrudActionEvent evt) {
            UIMessages.showQuestion("Sure?", () -> received.add(evt.getData()));
        }
    }

    public static class RemoteLookAction extends AbstractCrudRemoteAction {
        public RemoteLookAction() {
            setId("remoteLook");
            setApplicableClasses(ApplicableClass.get(PageBook.class));
        }

        @Override
        public ActionExecutionResponse execute(ActionExecutionRequest request) {
            received.add(request.getData());
            return new ActionExecutionResponse("ok");
        }
    }

    private static final String SAVE = ActionRuntimes.headlessId(BookSaveAction.class);
    private static final String DELETE = ActionRuntimes.headlessId(BookDeleteAction.class);
    private static final String LOOK = ActionRuntimes.headlessId(LookAction.class);
    private static final String PAGE = "store/books";
    private static final long REFUSED = 99;

    private final ObjectMapper mapper = new ObjectMapper();
    private final Set<RestNavigationAuthorizer.Operation> operations = EnumSet.allOf(RestNavigationAuthorizer.Operation.class);
    private final Set<String> denied = new HashSet<>();
    private SimpleObjectContainer container;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        received.clear();
        Containers.get().removeAllContainers();
        container = new SimpleObjectContainer();

        var crudService = mock(CrudService.class);
        when(crudService.find(any(), any(Serializable.class))).thenAnswer(call -> {
            long id = Long.parseLong(String.valueOf((Object) call.getArgument(1)));
            if (id == 404) {
                return null;
            }
            var record = call.getArgument(0) == PageBook.class ? new PageBook() : new PageAuthor();
            record.setId(id);
            return record;
        });
        container.addObject("crudService", crudService);

        var form = new DefaultViewDescriptor(PageBook.class, "form", true);
        container.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor", "getDescriptor" -> "form".equals(args[args.length - 1]) ? form : (ViewDescriptor) null;
                    case "findDescriptorByClass" -> Set.of(form);
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));
        container.addObject("restriction", new ActionRestriction() {
            @Override
            public int getOrder() {
                return 0;
            }

            @Override
            public Boolean actionAllowed(Action action) {
                return denied.contains(action.getClass().getSimpleName()) ? false : null;
            }
        });
        container.addObject("save", new BookSaveAction());
        container.addObject("delete", new BookDeleteAction());
        container.addObject("look", new LookAction());
        container.addObject("remoteLook", new RemoteLookAction());
        Containers.get().installObjectContainer(container);

        var modules = new ModuleContainer();
        var module = new tools.dynamia.navigation.Module("store", "Store");
        module.addPage(new CrudPage("books", "Books", PageBook.class));
        modules.installModule(module);

        var loader = new ApplicationMetadataLoader(null, null);
        mvc = MockMvcBuilders.standaloneSetup(new PageActionsController(loader, modules)).build();
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private void installAuthorizer() {
        container.addObject("authorizer", new RestNavigationAuthorizer() {
            @Override
            public boolean isAllowed(Page page, Operation operation) {
                return operations.contains(operation);
            }

            @Override
            public boolean isReferenceAllowed(Page page, Object reference) {
                return ((SimpleEntity) reference).getId() != REFUSED;
            }
        });
    }

    private JsonNode page(int status, String action, String body) throws Exception {
        var response = mvc.perform(post(ApplicationMetadataController.PATH + "/pages/actions/" + action)
                .param("page", PAGE).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertEquals(status, response.getStatus(), response.getContentAsString());
        return mapper.readTree(response.getContentAsString());
    }

    private Set<String> listed() throws Exception {
        var body = mvc.perform(get(ApplicationMetadataController.PATH + "/pages/actions").param("page", PAGE))
                .andReturn().getResponse().getContentAsString();
        var ids = new HashSet<String>();
        mapper.readTree(body).forEach(a -> ids.add(a.get("id").asText()));
        return ids;
    }

    private void allow(RestNavigationAuthorizer.Operation... allowed) {
        operations.clear();
        operations.addAll(List.of(allowed));
    }

    @Test
    void savingNeedsTheOperationThatMatchesTheRequest() throws Exception {
        installAuthorizer();
        allow(RestNavigationAuthorizer.Operation.UPDATE);
        page(403, SAVE, "{\"data\":{}}");
        page(200, SAVE, "{\"data\":{\"id\":1}}");
        page(200, SAVE, "{\"dataId\":\"1\"}");

        allow(RestNavigationAuthorizer.Operation.CREATE);
        page(200, SAVE, "{\"data\":{}}");
        page(403, SAVE, "{\"data\":{\"id\":1}}");
        page(403, SAVE, "{\"data\":{\"ids\":[1]}}");

        allow();
        page(403, SAVE, "{\"data\":{}}");
        page(403, SAVE, "{\"data\":{\"id\":1}}");
        page(403, DELETE, "{\"dataId\":\"1\"}");
    }

    @Test
    void theListFollowsTheOperationsOfThePage() throws Exception {
        installAuthorizer();
        var others = Set.of(LOOK, "remoteLook");
        allow(RestNavigationAuthorizer.Operation.UPDATE);
        assertEquals(union(others, SAVE), listed());
        allow(RestNavigationAuthorizer.Operation.CREATE);
        assertEquals(union(others, SAVE), listed());
        allow(RestNavigationAuthorizer.Operation.DELETE);
        assertEquals(union(others, DELETE), listed());
        allow();
        assertEquals(others, listed());
    }

    private static Set<String> union(Set<String> ids, String id) {
        var result = new HashSet<>(ids);
        result.add(id);
        return result;
    }

    @Test
    void aResumedFlowIsJudgedByTheRequestItStartedWith() throws Exception {
        installAuthorizer();
        var token = page(200, DELETE, "{\"dataId\":\"1\"}").get("flow").get("resumeToken").asText();
        var answer = "{\"resumeToken\":\"" + token + "\",\"data\":true,\"dataId\":\"2\"}";

        allow(RestNavigationAuthorizer.Operation.UPDATE, RestNavigationAuthorizer.Operation.CREATE);
        page(403, DELETE, answer);
        allow(RestNavigationAuthorizer.Operation.DELETE);
        page(200, DELETE, answer);
        assertEquals(1L, ((PageBook) received.get(0)).getId());
    }

    // -- entity endpoint --------------------------------------------------------------------------------

    private ApplicationMetadataController controller() {
        var factory = Containers.get().findObject(ViewDescriptorFactory.class);
        return new ApplicationMetadataController(new ApplicationMetadataLoader(null, factory) {
            @Override
            public ApplicationMetadataEntities loadEntities() {
                return new ApplicationMetadataEntities(new ArrayList<>(List.of(loadEntityMetadata(PageBook.class))));
            }
        }, factory);
    }

    private ActionExecutionResponse entity(String action, ActionExecutionRequest request) {
        return (ActionExecutionResponse) controller().executeEntityAction("PageBook", action, request,
                new org.springframework.mock.web.MockHttpServletRequest()).getBody();
    }

    private static ActionExecutionRequest request(Object data, String dataId) {
        var request = new ActionExecutionRequest(data);
        request.setDataId(dataId);
        return request;
    }

    @Test
    void withoutAuthorizersTheEntityEndpointRunsBuiltInWrites() {
        assertEquals(200, entity(SAVE, request(Map.of("id", 1), null)).getStatusCode());
        assertEquals("PENDING", entity(DELETE, request(null, "1")).getStatus());
    }

    @Test
    void withAuthorizersTheEntityEndpointRefusesBuiltInWrites() {
        installAuthorizer();

        assertEquals(403, entity(SAVE, request(Map.of("id", 1), null)).getStatusCode());
        assertEquals(403, entity(DELETE, request(null, "1")).getStatusCode());
        assertTrue(received.isEmpty());
    }

    @Test
    void aRefusedRecordIsAnsweredLikeAMissingOne() {
        installAuthorizer();
        for (String action : List.of(LOOK, "remoteLook")) {
            for (long id : new long[]{REFUSED, 404}) {
                var expected = "PageBook with id " + id + " not found";
                for (var request : List.of(request(null, String.valueOf(id)), request(Map.of("id", id), null),
                        request(Map.of("ids", List.of(1, id)), null), request(List.of(id), null))) {
                    var response = entity(action, request);
                    assertEquals(500, response.getStatusCode());
                    assertEquals(expected, response.getData());
                }
            }
        }
        assertTrue(received.isEmpty());
    }

    @Test
    void aRefusedReferenceFailsValidation() {
        installAuthorizer();
        for (String action : List.of(LOOK, "remoteLook")) {
            var response = controller().executeEntityAction("PageBook", action,
                    request(Map.of("title", "a", "author", Map.of("id", REFUSED)), null),
                    new org.springframework.mock.web.MockHttpServletRequest());
            assertEquals(422, response.getStatusCode().value(), String.valueOf(response.getBody()));
        }
        assertTrue(received.isEmpty());
    }

    @Test
    void theRecordsOfATokenAreCheckedOnEveryPass() {
        var first = entity(LOOK, request(null, String.valueOf(REFUSED)));
        var resume = request(true, null);
        resume.setResumeToken(first.getFlow().getResumeToken());

        installAuthorizer();
        assertEquals(500, entity(LOOK, resume).getStatusCode());
        assertTrue(received.isEmpty());
    }

    // -- metadata ---------------------------------------------------------------------------------------

    @Test
    void cachedMetadataListsForEachUserTheirActions() {
        var controller = controller();

        denied.add("LookAction");
        assertFalse(ids(controller.getEntityMetadata("PageBook")).contains(LOOK));
        denied.clear();
        denied.add("BookSaveAction");
        var second = ids(controller.getEntities().getEntityMetadata("PageBook"));
        assertTrue(second.contains(LOOK));
        assertFalse(second.contains(SAVE));
        denied.clear();
        assertTrue(ids(controller.getEntityMetadata("PageBook")).containsAll(List.of(LOOK, SAVE, DELETE)));
    }

    private static List<String> ids(EntityMetadata metadata) {
        return metadata.getActions().stream().map(a -> a.getId()).toList();
    }

    @Test
    void anActionNoRestrictionDecidesAboutIsAllowed() {
        assertTrue(ApplicationMetadataController.isAllowed(new HeadlessCrudRemoteAction(new LookAction())));
    }
}
