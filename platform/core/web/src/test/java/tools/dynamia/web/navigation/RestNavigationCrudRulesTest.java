package tools.dynamia.web.navigation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.dynamia.commons.Callback;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.util.QueryBuilder;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.PageNotFoundException;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.io.Serializable;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class RestNavigationCrudRulesTest {

    /** Keeps the queries and the writes; answers one note, or nothing when `found` is false. */
    private static class Data extends InMemoryCrudService {
        final List<String> queries = new ArrayList<>();
        final List<String> writes = new ArrayList<>();
        final Note stored = new Note(1, "stored");
        Note created;
        boolean found = true;

        @Override
        @SuppressWarnings("unchecked")
        public <T> List<T> executeQuery(QueryBuilder queryBuilder) {
            queries.add(queryBuilder.toString());
            return found ? (List<T>) List.of(stored) : List.of();
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T find(Class<T> type, Serializable id) {
            return (T) stored;
        }

        @Override
        public <T> T create(T t) {
            writes.add("create");
            created = (Note) t;
            return t;
        }

        @Override
        public <T> T update(T t) {
            writes.add("update");
            return t;
        }

        /** Undoes the writes of a failed callback, as a transaction would. */
        @Override
        public void executeWithinTransaction(Callback callback) {
            var before = List.copyOf(writes);
            try {
                callback.doSomething();
            } catch (RuntimeException e) {
                writes.clear();
                writes.addAll(before);
                throw e;
            }
        }

        @Override
        public void delete(Class type, Serializable id) {
            writes.add("delete");
        }
    }

    private final Data data = new Data();
    private final RecordingRules rules = new RecordingRules();
    private final CrudPage page = new CrudPage("notes", "Notes", Note.class);
    private SimpleObjectContainer container;
    private RestNavigationContext context;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        container = new SimpleObjectContainer();
        var descriptor = new DefaultViewDescriptor(Note.class, "form", true);
        container.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor", "getDescriptor" -> "form".equals(args[args.length - 1]) ? descriptor : null;
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));
        Containers.get().installObjectContainer(container);
        context = new RestNavigationContext(null, data) {
            @Override
            public CrudPage findCrudPage(String path) {
                return page;
            }
        };
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private void register() {
        container.addObject("rules", rules);
    }

    private static final String RESTRICTED = "(e.owner = :restriction_owner)";

    @Test
    void listFindAndReadByIdAreRestricted() {
        register();
        var read = new RestNavigationReadOperation(context);

        read.readAll("notes", new MockHttpServletRequest());
        read.find("notes", "", new MockHttpServletRequest());
        read.readOne("notes", 1L, new MockHttpServletRequest());

        assertEquals(3, data.queries.size());
        assertTrue(data.queries.stream().allMatch(q -> q.contains(RESTRICTED)), data.queries.toString());
        assertEquals(List.of("onQuery", "onQuery", "onQuery"), rules.calls);
    }

    @Test
    void aRecordOutOfTheRulesIsNotReachableById() {
        register();
        data.found = false;

        assertThrows(PageNotFoundException.class,
                () -> new RestNavigationReadOperation(context).readOne("notes", 1L, new MockHttpServletRequest()));
        assertThrows(PageNotFoundException.class,
                () -> new RestNavigationUpdateOperation(context).update("notes", 1L, "{}", null));
        assertThrows(PageNotFoundException.class,
                () -> new RestNavigationDeleteOperation(context).delete("notes", 1L, null));
        assertEquals(List.of(), data.writes);
    }

    @Test
    void defaultsAndCreateStartFromOnNewAndKeepWhatTheClientSent() {
        register();

        var defaults = new RestNavigationFormContextOperation(context).formContext("notes").getBody();
        assertTrue(defaults.contains("\"owner\":\"mine\""), defaults);
        rules.calls.clear();

        new RestNavigationCreateOperation(context).create("notes", "{\"title\":\"a\"}", null);
        assertEquals("mine", data.created.getOwner());
        assertEquals("a", data.created.getTitle());
        assertEquals(List.of("onNew", "beforeSave:mine", "afterSave"), rules.calls);

        new RestNavigationCreateOperation(context).create("notes", "{\"owner\":\"theirs\"}", null);
        assertEquals("theirs", data.created.getOwner());
    }

    @Test
    void updateChecksTheStoredRecordBeforePatchingIt() {
        register();

        new RestNavigationUpdateOperation(context).update("notes", 1L, "{\"owner\":\"new\"}", null);

        assertEquals(List.of("onQuery", "checkEdit:stored", "beforeSave:new", "afterSave"), rules.calls);
        assertEquals(List.of("update"), data.writes);
    }

    @Test
    void aRefusalWritesNothing() {
        register();
        rules.refused.addAll(List.of("checkEdit", "checkDelete", "beforeSave"));

        assertThrows(ValidationError.class,
                () -> new RestNavigationUpdateOperation(context).update("notes", 1L, "{\"owner\":\"new\"}", null));
        assertEquals("stored", data.stored.getOwner());
        assertThrows(ValidationError.class, () -> new RestNavigationCreateOperation(context).create("notes", "{}", null));
        assertThrows(ValidationError.class, () -> new RestNavigationDeleteOperation(context).delete("notes", 1L, null));
        assertEquals(List.of(), data.writes);
    }

    @Test
    void deleteAsksOnce() {
        register();

        new RestNavigationDeleteOperation(context).delete("notes", 1L, null);

        assertEquals(List.of("onQuery", "checkDelete:1"), rules.calls);
        assertEquals(List.of("delete"), data.writes);
    }

    private static RecordingRules writing(String name, int order, List<String> trace, boolean replace) {
        return new RecordingRules(name, order) {
            @Override
            public Note write(Note note, Supplier<Note> next) {
                trace.add(name + "in");
                var stored = replace ? new Note(7, "own service") : next.get();
                trace.add(name + "out");
                return stored;
            }
        };
    }

    @Test
    void aRuleCanReplaceTheWrite() {
        container.addObject("own", writing("own.", 0, new ArrayList<>(), true));

        var created = new RestNavigationCreateOperation(context).create("notes", "{}", null).getBody();
        var updated = new RestNavigationUpdateOperation(context).update("notes", 1L, "{}", null).getBody();

        assertEquals(List.of(), data.writes);
        assertTrue(created.contains("own service") && updated.contains("own service"), created + updated);
    }

    @Test
    void writeRulesChainByOrder() {
        var trace = new ArrayList<String>();
        container.addObject("inner", writing("b.", 2, trace, false));
        container.addObject("outer", writing("a.", 1, trace, false));

        new RestNavigationCreateOperation(context).create("notes", "{}", null);

        assertEquals(List.of("a.in", "b.in", "b.out", "a.out"), trace);
        assertEquals(List.of("create"), data.writes);
    }

    @Test
    void aFailureInTheChainRollsTheWriteBackAndNullIsRefused() {
        var failing = new RecordingRules() {
            boolean returnNull;

            @Override
            public Note write(Note note, Supplier<Note> next) {
                next.get();
                if (returnNull) {
                    return null;
                }
                throw new ValidationError("after the write");
            }
        };
        container.addObject("failing", failing);

        assertThrows(ValidationError.class, () -> new RestNavigationCreateOperation(context).create("notes", "{}", null));
        failing.returnNull = true;
        var error = assertThrows(IllegalStateException.class,
                () -> new RestNavigationUpdateOperation(context).update("notes", 1L, "{}", null));

        assertTrue(error.getMessage().contains("write returned null"), error.getMessage());
        assertEquals(List.of(), data.writes);
    }

    @Test
    void rulesRunInOrder() {
        var second = new RecordingRules("b.", 2);
        var first = new RecordingRules("a.", 1);
        var calls = new ArrayList<String>();
        container.addObject("second", second);
        container.addObject("first", first);
        first.refused.add("checkDelete");

        assertThrows(ValidationError.class, () -> new RestNavigationDeleteOperation(context).delete("notes", 1L, null));
        assertEquals(List.of("a.onQuery", "a.checkDelete:1"), first.calls);
        assertEquals(List.of("b.onQuery"), second.calls);
        assertEquals(calls, data.writes);
    }

    @Test
    void rulesThatDoNotApplyToThePageAndNoRulesChangeNothing() {
        container.addObject("elsewhere", new RecordingRules() {
            @Override
            public boolean appliesTo(CrudPage crudPage) {
                return false;
            }
        });

        new RestNavigationReadOperation(context).readAll("notes", new MockHttpServletRequest());
        new RestNavigationReadOperation(context).readOne("notes", 1L, new MockHttpServletRequest());
        new RestNavigationCreateOperation(context).create("notes", "{}", null);
        new RestNavigationUpdateOperation(context).update("notes", 1L, "{}", null);
        new RestNavigationDeleteOperation(context).delete("notes", 1L, null);

        assertEquals(1, data.queries.size()); // reading by id stays a plain find
        assertFalse(data.queries.getFirst().contains("where"), data.queries.getFirst());
        assertNull(data.created.getOwner());
        assertEquals(List.of("create", "update", "delete"), data.writes);
    }
}
