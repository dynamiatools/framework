package tools.dynamia.web.navigation;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import tools.dynamia.actions.ActionExecutionRequest;
import tools.dynamia.actions.ActionExecutionResponse;
import tools.dynamia.actions.ActionRuntime;
import tools.dynamia.actions.RunsOn;
import tools.dynamia.crud.AbstractCrudAction;
import tools.dynamia.crud.CrudAction;
import tools.dynamia.crud.CrudActionEvent;
import tools.dynamia.crud.CrudState;
import tools.dynamia.ui.UIMessages;
import tools.dynamia.actions.replay.ReplayTransactions;
import tools.dynamia.commons.StringPojoParser;
import tools.dynamia.crud.ChildRecords;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.CrudRules;
import tools.dynamia.crud.actions.SaveAction;
import tools.dynamia.crud.headless.HeadlessCrudRemoteAction;
import tools.dynamia.crud.headless.HeadlessRecords;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.jpa.JpaCrudService;
import tools.dynamia.domain.jpa.JpaEntityUtilsProvider;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.integration.SpringObjectContainer;
import tools.dynamia.navigation.Module;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.navigation.Page;
import tools.dynamia.viewers.Field;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** Parent and children saved by one REST request, against a real database. */
class RestNavigationMasterDetailTest {

    @Configuration
    @EnableTransactionManagement
    static class Jpa {
        @Bean
        EntityManagerFactory entityManagerFactory() {
            var dataSource = new DriverManagerDataSource("jdbc:h2:mem:masterdetail;DB_CLOSE_DELAY=-1", "sa", "sa");
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setPersistenceUnitName("masterdetail");
            factory.setManagedTypes(org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes
                    .of(Invoice.class.getName(), InvoiceLine.class.getName(), Product.class.getName()));
            factory.setDataSource(dataSource);
            var vendor = new HibernateJpaVendorAdapter();
            vendor.setGenerateDdl(true);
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

    /** Refuses lines of another tenant, as the authorizer of a multi tenant application does. */
    static class Tenant implements RestNavigationAuthorizer {
        @Override
        public boolean isAllowed(Page page, Operation operation) {
            return true;
        }

        @Override
        public boolean isReferenceAllowed(Page page, Object reference) {
            if (reference instanceof java.util.Collection<?> items) {
                return items.stream().allMatch(item -> isReferenceAllowed(page, item));
            }
            if (reference instanceof Product product) {
                return "mine".equals(product.getTenant());
            }
            return !(reference instanceof InvoiceLine line) || "mine".equals(line.getTenant());
        }
    }

    static class LineRules implements CrudRules<InvoiceLine> {
        @Override
        public Class<InvoiceLine> getEntityClass() {
            return InvoiceLine.class;
        }

        @Override
        public void checkDelete(InvoiceLine line) {
            if ("locked".equals(line.getDescription())) {
                throw new ValidationError("A locked line cannot be deleted");
            }
        }

        @Override
        public void beforeSave(InvoiceLine line) {
            if (line.getQuantity() < 0) {
                throw new ValidationError("Negative quantity");
            }
        }
    }

    /** Stores the invoice through its own persistence and never calls `next`: what it returns is another instance. */
    static class OwnPersistence implements CrudRules<Invoice> {
        private final jakarta.persistence.EntityManager entities;
        boolean enabled;

        OwnPersistence(jakarta.persistence.EntityManager entities) {
            this.entities = entities;
        }

        @Override
        public Class<Invoice> getEntityClass() {
            return Invoice.class;
        }

        @Override
        public Invoice write(Invoice invoice, Supplier<Invoice> next) {
            return enabled ? entities.merge(invoice) : next.get();
        }
    }

    /** Writes the invoice by itself, without the controller. */
    @RunsOn(ActionRuntime.HEADLESS)
    public static class OwnSaveAction extends AbstractCrudAction {
        @Override
        public CrudState[] getApplicableStates() {
            return CrudState.get(CrudState.CREATE, CrudState.UPDATE);
        }

        @Override
        public void actionPerformed(CrudActionEvent event) {
            event.getController().getCrudService().update(event.getData());
        }
    }

    /** Saves only when the user says yes. */
    @RunsOn(ActionRuntime.HEADLESS)
    public static class AskingSaveAction extends OwnSaveAction {
        @Override
        public void actionPerformed(CrudActionEvent event) {
            UIMessages.showQuestion("Save?", () -> {
                var controller = (tools.dynamia.crud.CrudControllerAPI<Object>) event.getController();
                controller.setEntity(event.getData());
                controller.doSave();
            });
        }
    }

    /** Only reads. */
    @RunsOn(ActionRuntime.HEADLESS)
    public static class PrintAction extends OwnSaveAction {
        @Override
        public CrudState[] getApplicableStates() {
            return CrudState.get(CrudState.READ);
        }

        @Override
        public void actionPerformed(CrudActionEvent event) {
        }
    }

    private OwnPersistence ownPersistence;
    private Long product;
    private Long foreignProduct;
    private AnnotationConfigApplicationContext context;
    private CrudService crud;
    private RestNavigationContext navigation;
    private Long invoice;
    private Long first;
    private Long second;
    private Long foreign;
    private Long otherTenant;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        context = new AnnotationConfigApplicationContext(Jpa.class);
        Containers.get().installObjectContainer(context.getBean(SpringObjectContainer.class));

        var form = new DefaultViewDescriptor(Invoice.class, "form", true);
        form.getField("lines").setComponent("crudview");
        var lineForm = new DefaultViewDescriptor(InvoiceLine.class, "form", true);
        var lineTable = new DefaultViewDescriptor(InvoiceLine.class, "table", false);
        lineTable.addField(new Field("description", String.class));
        var beans = new SimpleObjectContainer("beans");
        beans.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor", "getDescriptor" -> {
                        boolean line = List.of(args).contains(InvoiceLine.class);
                        yield "form".equals(args[args.length - 1]) ? (line ? lineForm : form)
                                : "table".equals(args[args.length - 1]) && line ? lineTable : null;
                    }
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));
        beans.addObject("tenant", new Tenant());
        beans.addObject("lineRules", new LineRules());
        ownPersistence = new OwnPersistence(org.springframework.orm.jpa.SharedEntityManagerCreator
                .createSharedEntityManager(context.getBean(EntityManagerFactory.class)));
        beans.addObject("invoiceRules", ownPersistence);
        Containers.get().installObjectContainer(beans);

        crud = context.getBean(CrudService.class);
        new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(status -> {
            var item = new Product("Widget", "mine");
            crud.create(item);
            var theirs = new Product("Theirs", "other");
            crud.create(theirs);
            product = item.getId();
            foreignProduct = theirs.getId();
            var mine = new Invoice("A-1");
            mine.getLines().add(new InvoiceLine(mine, "first", "mine"));
            mine.getLines().add(new InvoiceLine(mine, "second", "mine"));
            mine.getLines().add(new InvoiceLine(mine, "hidden", "other"));
            crud.create(mine);
            var other = new Invoice("B-1");
            other.getLines().add(new InvoiceLine(other, "foreign", "mine"));
            crud.create(other);
            invoice = mine.getId();
            first = mine.getLines().get(0).getId();
            second = mine.getLines().get(1).getId();
            otherTenant = mine.getLines().get(2).getId();
            foreign = other.getLines().get(0).getId();
        });

        var modules = new ModuleContainer();
        var module = new Module("sales", "Sales");
        module.addPage(new CrudPage("invoices", "Invoices", Invoice.class));
        modules.installModule(module);
        navigation = new RestNavigationContext(modules, crud);
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
        context.close();
    }

    private String update(String json) {
        return new RestNavigationUpdateOperation(navigation).update("sales/invoices", invoice, json, null).getBody();
    }

    private void assertRefused(String json) {
        assertThrows(ValidationError.class, () -> update(json));
        assertUntouched();
    }

    private void assertUntouched() {
        assertEquals("A-1", crud.find(Invoice.class, invoice).getNumber());
        assertEquals("first", line(first).getDescription());
        assertEquals("second", line(second).getDescription());
        assertEquals("foreign", line(foreign).getDescription());
        assertEquals("hidden", line(otherTenant).getDescription());
        assertEquals(4, lines());
    }

    private InvoiceLine line(Long id) {
        return crud.find(InvoiceLine.class, id);
    }

    private int lines() {
        return crud.findAll(InvoiceLine.class).size();
    }

    @Test
    void createsUpdatesAndDeletesChildrenWithTheParent() {
        var response = update("""
                {"number": "A-2", "lines": {"save": [{"id": %d, "quantity": 7}, {"description": "new", "quantity": 1}],
                 "delete": [%d]}}""".formatted(first, second));

        assertEquals("A-2", crud.find(Invoice.class, invoice).getNumber());
        assertEquals(7, line(first).getQuantity());
        assertEquals("first", line(first).getDescription());
        assertNull(line(second));
        assertEquals(4, lines());
        assertTrue(response.contains("\"new\""), response);
        // what the client needs to edit a line again, not only its list columns
        assertTrue(response.contains("\"quantity\":7") || response.contains("\"quantity\" : 7"), response);
        assertFalse(response.contains("\"second\""), response);
    }

    @Test
    void theFormDescriptorTellsTheClientWhatTheCollectionHolds() {
        var json = StringPojoParser.createJsonMapper().writeValueAsString(RestNavigationContext.getJsonFormDescriptor(Invoice.class));

        assertTrue(json.contains("InvoiceLine"), json);
        assertTrue(json.contains("\"crudview\""), json);
    }

    @Test
    void childrenNotSentAreLeftUntouched() {
        update("{\"number\": \"A-2\"}");
        assertEquals("A-2", crud.find(Invoice.class, invoice).getNumber());
        assertEquals(4, lines());

        // an array is what a client that only sends back what it read does: not a change
        update("{\"lines\": []}");
        update("{\"lines\": [{\"id\": %d, \"description\": \"changed\"}]}".formatted(first));
        assertEquals(4, lines());
        assertEquals("first", line(first).getDescription());
    }

    @Test
    void aChildOfAnotherParentOrTenantIsRefusedAndNothingIsWritten() {
        for (Long id : new Long[]{foreign, otherTenant, 999_999L}) {
            assertRefused("""
                    {"number": "A-2", "lines": {"save": [{"description": "new"}, {"id": %d, "description": "taken"}]}}"""
                    .formatted(id));
            assertRefused("{\"number\": \"A-2\", \"lines\": {\"delete\": [%d, %d]}}".formatted(first, id));
        }
    }

    @Test
    void theParentOfAChildCannotBeChosenByTheClient() {
        update("{\"lines\": {\"save\": [{\"id\": %d, \"invoice\": {\"id\": 999}, \"quantity\": 2}]}}".formatted(first));
        assertEquals(2, line(first).getQuantity());
        new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(status ->
                assertEquals(invoice, line(first).getInvoice().getId()));
    }

    @Test
    void aRuleOfTheChildRollsEverythingBack() {
        assertRefused("""
                {"number": "A-2", "lines": {"delete": [%d], "save": [{"description": "new"}, {"description": "bad", "quantity": -1}]}}"""
                .formatted(second));
        update("{\"lines\": {\"save\": [{\"id\": %d, \"description\": \"locked\"}]}}".formatted(first));
        assertThrows(ValidationError.class, () -> update("{\"lines\": {\"delete\": [%d]}}".formatted(first)));
        assertEquals(4, lines());
    }

    @Test
    void createsTheParentWithItsChildrenOrNothing() {
        var create = new RestNavigationCreateOperation(navigation);
        assertThrows(ValidationError.class, () -> create.create("sales/invoices",
                "{\"number\": \"C-1\", \"lines\": {\"save\": [{\"description\": \"ok\"}, {\"quantity\": -1}]}}", null));
        assertThrows(ValidationError.class, () -> create.create("sales/invoices",
                "{\"number\": \"C-1\", \"lines\": {\"save\": [{\"id\": %d}]}}".formatted(foreign), null));
        assertEquals(2, crud.findAll(Invoice.class).size());
        assertEquals(4, lines());

        var response = create.create("sales/invoices",
                "{\"number\": \"C-1\", \"lines\": {\"save\": [{\"description\": \"one\"}]}}", null).getBody();

        assertEquals(3, crud.findAll(Invoice.class).size());
        assertEquals(5, lines());
        assertTrue(response.contains("\"one\""), response);
    }

    private ActionExecutionResponse saveAction(HeadlessRecords records, Map<String, Object> data) {
        var request = new ActionExecutionRequest();
        request.setData(data);
        request.setDataType(Invoice.class.getName());
        return new HeadlessCrudRemoteAction(new SaveAction(), records).execute(request);
    }

    /** The records of a page: every record is found and written like a REST patch. */
    private HeadlessRecords pageRecords() {
        var access = new RestChildAccess(value -> navigation.verifyReference(null, value));
        return new HeadlessRecords() {
            @Override
            public ChildRecords.Access childAccess() {
                return access;
            }

            @Override
            public void patch(Object entity, ViewDescriptor descriptor, Map<String, Object> data) {
                RestNavigationUpdateOperation.applyPatch(descriptor, entity, StringPojoParser.convertMapToJson(data), access.verifyReference());
            }
        };
    }

    /** One transaction for the whole pass, as the application does. */
    private void replayTransactions() {
        var template = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        var beans = new SimpleObjectContainer("replay");
        beans.addObject(new ReplayTransactions() {
            @Override
            public <T> T run(Supplier<T> work, BooleanSupplier commit) {
                return template.execute(status -> {
                    T result = work.get();
                    if (!commit.getAsBoolean()) {
                        status.setRollbackOnly();
                    }
                    return result;
                });
            }
        });
        Containers.get().installObjectContainer(beans);
    }

    @Test
    void theSaveActionOfAPageWritesTheChildrenToo() {
        replayTransactions();
        var response = saveAction(pageRecords(), Map.of("id", invoice, "number", "A-2", "lines",
                Map.of("save", List.of(Map.of("id", first, "quantity", 3), Map.of("description", "new")),
                        "delete", List.of(second))));

        assertEquals("A-2", crud.find(Invoice.class, invoice).getNumber());
        assertEquals(3, line(first).getQuantity());
        assertNull(line(second));
        assertEquals(4, lines());
        assertTrue(String.valueOf(response.getData()).contains("new"), String.valueOf(response.getData()));
    }

    @Test
    void theSaveActionWritesNothingWhenAChildIsRefused() {
        replayTransactions();
        var data = Map.<String, Object>of("id", invoice, "number", "A-2", "lines",
                Map.of("save", List.of(Map.of("description", "new"), Map.of("id", foreign, "description", "taken"))));

        assertThrows(ValidationError.class, () -> saveAction(pageRecords(), data));

        assertUntouched();
    }

    @Test
    void anActionWithoutAPageDoesNotWriteChildren() {
        var data = Map.<String, Object>of("id", invoice, "number", "A-2", "lines", Map.of("delete", List.of(first)));

        assertThrows(ValidationError.class, () -> saveAction(HeadlessRecords.UNRESTRICTED, data));

        assertUntouched();
    }

    @Test
    void childrenPointToWhatTheWriteRuleStoredEvenWhenItNeverCallsNext() {
        ownPersistence.enabled = true;

        new RestNavigationCreateOperation(navigation).create("sales/invoices",
                "{\"number\": \"C-1\", \"lines\": {\"save\": [{\"description\": \"one\"}]}}", null);
        update("{\"number\": \"A-2\", \"lines\": {\"save\": [{\"description\": \"two\"}]}}");

        assertEquals(3, crud.findAll(Invoice.class).size());
        assertEquals(6, lines());
        new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(status -> {
            var numbers = crud.findAll(InvoiceLine.class).stream()
                    .filter(line -> "one".equals(line.getDescription()) || "two".equals(line.getDescription()))
                    .map(line -> line.getInvoice().getNumber()).sorted().toList();
            assertEquals(List.of("A-2", "C-1"), numbers);
        });
    }

    @Test
    void aReferenceIsVerifiedWhenTheSetterCopiesIntoTheSameCollection() {
        assertRefused("{\"number\": \"A-2\", \"products\": [{\"id\": %d}]}".formatted(foreignProduct));
        update("{\"products\": [{\"id\": %d}]}".formatted(product));
        assertEquals(1, crud.find(Invoice.class, invoice).getProducts().size());
    }

    @Test
    void theParentIsReadWhenItsChildrenHaveALazyRelation() {
        update("{\"lines\": {\"save\": [{\"id\": %d, \"product\": {\"id\": %d}}]}}".formatted(first, product));

        var response = new RestNavigationReadOperation(navigation)
                .readOne("sales/invoices", invoice, new org.springframework.mock.web.MockHttpServletRequest()).getBody();

        assertTrue(response.contains("Widget"), response);
        assertTrue(response.contains("\"first\""), response);
    }

    private ActionExecutionResponse run(CrudAction action, ActionExecutionRequest request) {
        return new HeadlessCrudRemoteAction(action, pageRecords()).execute(request);
    }

    private ActionExecutionRequest changes() {
        var request = new ActionExecutionRequest();
        request.setData(Map.of("id", invoice, "number", "A-2", "lines", Map.of("delete", List.of(first))));
        request.setDataType(Invoice.class.getName());
        return request;
    }

    @Test
    void anActionThatWritesWithoutTheChildrenFailsAndWritesNothing() {
        replayTransactions();

        var error = assertThrows(ValidationError.class, () -> run(new OwnSaveAction(), changes()));

        assertTrue(error.getMessage().contains("child records"), error.getMessage());
        assertUntouched();
    }

    @Test
    void aSuspendedCancelledOrReadOnlyActionDoesNotFailForItsChildren() {
        replayTransactions();

        var asked = run(new AskingSaveAction(), changes());
        assertNotNull(asked.getFlow().getResumeToken());
        assertUntouched();

        var cancel = new ActionExecutionRequest();
        cancel.setResumeToken(asked.getFlow().getResumeToken());
        cancel.setData(false);
        assertEquals(200, run(new AskingSaveAction(), cancel).getStatusCode());
        // only the children: the record of the pass is managed, so its patched fields are flushed with or without a save
        assertEquals(4, lines());

        assertEquals(200, run(new PrintAction(), changes()).getStatusCode());
        assertEquals(4, lines());

        var accept = new ActionExecutionRequest();
        accept.setResumeToken(run(new AskingSaveAction(), changes()).getFlow().getResumeToken());
        accept.setData(true);
        run(new AskingSaveAction(), accept);
        assertNull(line(first));
        assertEquals("A-2", crud.find(Invoice.class, invoice).getNumber());
    }

    @Test
    void aSecondLevelAndAReadOnlyCollectionAreRefused() {
        assertRefused("{\"lines\": {\"delete\": \"all\"}}");
        var form = RestNavigationContext.getJsonFormDescriptor(Invoice.class);
        form.getField("lines").addParam("readonly", true);
        assertRefused("{\"lines\": {\"delete\": [%d]}}".formatted(first));
    }
}
