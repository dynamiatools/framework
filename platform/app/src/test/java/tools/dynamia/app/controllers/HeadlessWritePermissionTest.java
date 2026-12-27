package tools.dynamia.app.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import tools.dynamia.actions.ActionRuntime;
import tools.dynamia.actions.ActionRuntimes;
import tools.dynamia.actions.RunsOn;
import tools.dynamia.app.metadata.ApplicationMetadataLoader;
import tools.dynamia.app.replay.SpringReplayTransactions;
import tools.dynamia.commons.ApplicableClass;
import tools.dynamia.crud.*;
import tools.dynamia.crud.actions.SaveAction;
import tools.dynamia.domain.jpa.JpaCrudService;
import tools.dynamia.domain.jpa.JpaEntityUtilsProvider;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.integration.SpringObjectContainer;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.navigation.Page;
import tools.dynamia.ui.UIMessages;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;
import tools.dynamia.web.navigation.RestNavigationAuthorizer;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** What a headless action may write, with the replay transactions of the application and a real database. */
class HeadlessWritePermissionTest {

    @Configuration
    @EnableTransactionManagement
    static class Jpa {
        @Bean
        EntityManagerFactory entityManagerFactory() {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setPersistenceUnitName("headlesswrite");
            factory.setManagedTypes(PersistenceManagedTypes.of(LeakBook.class.getName(), LeakChapter.class.getName()));
            factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:headlesswrite;DB_CLOSE_DELAY=-1", "sa", "sa"));
            var vendor = new HibernateJpaVendorAdapter();
            vendor.setDatabasePlatform("org.hibernate.dialect.H2Dialect");
            factory.setJpaVendorAdapter(vendor);
            factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "create-drop");
            factory.afterPropertiesSet();
            return factory.getObject();
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

        @Bean
        CrudService crudService() {
            return new JpaCrudService(null);
        }

        @Bean
        SpringObjectContainer objectContainer() {
            return new SpringObjectContainer();
        }

        @Bean
        JpaEntityUtilsProvider entityUtilsProvider() {
            return new JpaEntityUtilsProvider();
        }
    }

    /** The titles the actions saw, and the number of chapters. */
    static final List<Object> seen = new ArrayList<>();

    abstract static class BookAction extends AbstractCrudAction {
        BookAction(CrudState... states) {
            setApplicableStates(CrudState.get(states));
            setApplicableClasses(ApplicableClass.get(LeakBook.class));
        }
    }

    /** Takes a form and does not save it. */
    @RunsOn(ActionRuntime.HEADLESS)
    public static class PreviewAction extends BookAction {
        public PreviewAction() {
            super(CrudState.CREATE, CrudState.UPDATE);
        }

        @Override
        public void actionPerformed(CrudActionEvent event) {
            seen.add(((LeakBook) event.getData()).getTitle());
        }
    }

    /** Saves when the user says yes. */
    @RunsOn(ActionRuntime.HEADLESS)
    public static class AskSaveAction extends BookAction {
        public AskSaveAction() {
            super(CrudState.CREATE, CrudState.UPDATE);
        }

        @Override
        @SuppressWarnings("unchecked")
        public void actionPerformed(CrudActionEvent event) {
            UIMessages.showQuestion("Save?", () -> {
                var controller = (CrudControllerAPI<Object>) event.getController();
                controller.setEntity(event.getData());
                controller.doSave();
            });
        }
    }

    /** Walks a lazy collection of the record. */
    @RunsOn(ActionRuntime.HEADLESS)
    public static class CountAction extends BookAction {
        public CountAction() {
            super(CrudState.READ);
            setMenuSupported(true);
        }

        @Override
        public void actionPerformed(CrudActionEvent event) {
            var book = (LeakBook) event.getData();
            seen.add(book.getTitle());
            seen.add(book.getChapters().size());
        }
    }

    /** A toolbar action: it needs no record. */
    @RunsOn(ActionRuntime.HEADLESS)
    public static class ImportAction extends BookAction {
        public ImportAction() {
            super(CrudState.READ);
        }

        @Override
        public void actionPerformed(CrudActionEvent event) {
            seen.add(event.getData() == null ? "no record" : event.getData());
        }
    }

    private static final String PREVIEW = ActionRuntimes.headlessId(PreviewAction.class);
    private static final String ASK = ActionRuntimes.headlessId(AskSaveAction.class);
    private static final String COUNT = ActionRuntimes.headlessId(CountAction.class);
    private static final String IMPORT = ActionRuntimes.headlessId(ImportAction.class);
    private static final String SAVE = ActionRuntimes.headlessId(SaveAction.class);
    private static final String PAGE = "store/books";

    private final ObjectMapper mapper = new ObjectMapper();
    private final Set<RestNavigationAuthorizer.Operation> operations = EnumSet.allOf(RestNavigationAuthorizer.Operation.class);
    private AnnotationConfigApplicationContext context;
    private SimpleObjectContainer beans;
    private CrudService crud;
    private MockMvc mvc;
    private Long id;

    @BeforeEach
    void setUp() {
        seen.clear();
        Containers.get().removeAllContainers();
        context = new AnnotationConfigApplicationContext(Jpa.class);
        Containers.get().installObjectContainer(context.getBean(SpringObjectContainer.class));

        var form = new DefaultViewDescriptor(LeakBook.class, "form", true);
        beans = new SimpleObjectContainer("beans");
        beans.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor", "getDescriptor" -> "form".equals(args[args.length - 1]) ? form : (ViewDescriptor) null;
                    case "findDescriptorByClass" -> Set.of(form);
                    case "findDescriptorsByType" -> Set.of();
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));
        beans.addObject("replay", new SpringReplayTransactions(context.getBeanProvider(PlatformTransactionManager.class)));
        beans.addObject("preview", new PreviewAction());
        beans.addObject("ask", new AskSaveAction());
        beans.addObject("count", new CountAction());
        beans.addObject("import", new ImportAction());
        beans.addObject("save", new SaveAction());
        Containers.get().installObjectContainer(beans);

        crud = context.getBean(CrudService.class);
        new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(status -> {
            var book = new LeakBook();
            book.setTitle("stored");
            book.getChapters().add(new LeakChapter(book));
            crud.create(book);
            id = book.getId();
        });

        var modules = new ModuleContainer();
        var module = new tools.dynamia.navigation.Module("store", "Store");
        module.addPage(new CrudPage("books", "Books", LeakBook.class));
        modules.installModule(module);
        beans.addObject("modules", modules);

        var factory = Containers.get().findObject(ViewDescriptorFactory.class);
        var loader = new ApplicationMetadataLoader(null, factory);
        mvc = MockMvcBuilders.standaloneSetup(new PageActionsController(loader, modules),
                new ApplicationMetadataController(loader, factory)).build();
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
        context.close();
    }

    /** The user has every action, and of the page only what is listed. */
    private void allow(RestNavigationAuthorizer.Operation... allowed) {
        operations.clear();
        operations.addAll(List.of(allowed));
        beans.addObject("authorizer", new RestNavigationAuthorizer() {
            @Override
            public boolean isAllowed(Page page, Operation operation) {
                return operations.contains(operation);
            }
        });
    }

    private JsonNode send(int status, String url, String body) throws Exception {
        var request = post(ApplicationMetadataController.PATH + url).contentType(MediaType.APPLICATION_JSON).content(body);
        if (url.startsWith("/pages/")) {
            request.param("page", PAGE);
        }
        var response = mvc.perform(request).andReturn().getResponse();
        assertEquals(status, response.getStatus(), response.getContentAsString());
        return mapper.readTree(response.getContentAsString());
    }

    private JsonNode page(int status, String action, String body) throws Exception {
        return send(status, "/pages/actions/" + action, body);
    }

    private JsonNode entity(String action, String body) throws Exception {
        return send(200, "/entities/LeakBook/action/" + action, body);
    }

    private String typed() {
        return "{\"data\":{\"id\":" + id + ",\"title\":\"typed\"}}";
    }

    private String title() {
        return crud.find(LeakBook.class, id).getTitle();
    }

    private String resume(JsonNode asked, boolean answer) {
        var token = asked.get("flow").get("resumeToken").asText();
        return "{\"resumeToken\":\"" + token + "\",\"data\":" + answer + "}";
    }

    @Test
    void anActionThatDoesNotSaveWritesNothing() throws Exception {
        page(200, PREVIEW, typed());

        assertEquals(List.of("typed"), seen);
        assertEquals("stored", title());

        entity(PREVIEW, typed());
        assertEquals("stored", title());
    }

    @Test
    void theValuesAreOnlyWrittenByAnExplicitSave() throws Exception {
        var asked = page(200, ASK, typed());
        assertEquals("stored", title());

        page(200, ASK, resume(asked, false));
        assertEquals("stored", title());

        page(200, ASK, resume(page(200, ASK, typed()), true));
        assertEquals("typed", title());
    }

    @Test
    void theSaveActionStillWrites() throws Exception {
        page(200, SAVE, typed());

        assertEquals("typed", title());
    }

    @Test
    void anActionThatOnlyReadsGetsTheStoredRecordWithItsCollections() throws Exception {
        page(200, COUNT, typed());
        page(200, COUNT, "{\"dataId\":\"" + id + "\"}");

        assertEquals(List.of("stored", 1, "stored", 1), seen);
        assertEquals("stored", title());
    }

    @Test
    void writingWhatTheClientTypedNeedsTheOperationOfThePage() throws Exception {
        allow(RestNavigationAuthorizer.Operation.DELETE);

        page(200, PREVIEW, typed());
        page(200, ASK, resume(page(200, ASK, typed()), true));
        page(200, PREVIEW, "{\"data\":{\"title\":\"new\"}}");
        page(200, ASK, resume(page(200, ASK, "{\"data\":{\"title\":\"new\"}}"), true));

        assertEquals("stored", seen.getFirst());
        assertNull(seen.get(1));
        assertEquals("stored", title());
        assertTrue(crud.findAll(LeakBook.class).stream().noneMatch(book -> "new".equals(book.getTitle())));
    }

    @Test
    void theEntityEndpointHasNoPageToGrantTheOperation() throws Exception {
        allow(RestNavigationAuthorizer.Operation.DELETE);

        entity(ASK, resume(entity(ASK, typed()), true));
        entity(PREVIEW, typed());

        assertEquals("stored", title());
        assertEquals("stored", seen.getLast());
    }

    @Test
    void aToolbarActionRunsWithoutARecord() throws Exception {
        page(200, IMPORT, "{\"data\":null}"); // what the Vue client sends with nothing selected
        page(200, IMPORT, "{\"data\":{}}");
        entity(IMPORT, "{}");

        assertEquals(List.of("no record", "no record", "no record"), seen);
    }

    @Test
    void anActionThatNeedsARecordIsStillRefusedWithoutOne() throws Exception {
        page(409, COUNT, "{}");

        assertTrue(seen.isEmpty());
    }
}
