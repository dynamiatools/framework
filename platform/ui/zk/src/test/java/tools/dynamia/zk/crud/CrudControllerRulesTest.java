package tools.dynamia.zk.crud;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.dynamia.commons.Callback;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.domain.LoadPlan;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.ui.MessageDisplayer;
import tools.dynamia.ui.UIMessages;

import java.io.Serializable;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CrudControllerRulesTest {

    private static class Data extends InMemoryCrudService {
        final List<String> writes = new ArrayList<>();
        final List<QueryParameters> queries = new ArrayList<>();
        final Note stored = new Note(1, "stored");

        @Override
        @SuppressWarnings("unchecked")
        public <T> T find(Class<T> type, Serializable id) {
            return (T) stored;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T load(Class<T> type, Serializable id, LoadPlan plan) {
            return (T) stored;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> List<T> find(Class<T> type, QueryParameters parameters) {
            queries.add(parameters);
            return (List<T>) List.of(stored);
        }

        @Override
        public <T> T save(T t, Serializable id) {
            writes.add("save");
            return t;
        }

        @Override
        public void delete(Class type, Serializable id) {
            writes.add("delete");
        }
    }

    /** Records the hooks of the controller in the same list as the rules. */
    private static class Controller extends CrudController<Note> {
        private final List<String> calls;

        Controller(Data data, List<String> calls) {
            super(Note.class, data);
            this.calls = calls;
            setFormLoadPlan(LoadPlan.EMPTY);
        }

        private void record(String hook) {
            if (calls != null) {
                calls.add(hook);
            }
        }

        @Override
        protected void beforeQuery() {
            record("hook.beforeQuery");
        }

        @Override
        protected void beforeSave() {
            record("hook.beforeSave");
        }

        @Override
        protected void afterSave() {
            record("hook.afterSave");
        }

        @Override
        protected void beforeEdit() {
            record("hook.beforeEdit");
        }

        @Override
        protected void beforeDelete() {
            record("hook.beforeDelete");
        }

        @Override
        protected void afterCreate() {
            record("hook.afterCreate");
        }
    }

    private final Data data = new Data();
    private final RecordingRules rules = new RecordingRules();
    private SimpleObjectContainer container;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        container = new SimpleObjectContainer();
        Containers.get().installObjectContainer(container);
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private Controller controller() {
        var controller = new Controller(data, rules.calls);
        rules.calls.clear();
        return controller;
    }

    private void confirmingEverything(Runnable work) {
        var displayer = (MessageDisplayer) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{MessageDisplayer.class},
                (proxy, method, args) -> {
                    if (method.getName().contains("Question")) {
                        Arrays.stream(args).filter(Callback.class::isInstance).map(Callback.class::cast)
                                .findFirst().ifPresent(Callback::doSomething);
                    }
                    return null;
                });
        UIMessages.withDisplayer(displayer, () -> {
            work.run();
            return null;
        });
    }

    @Test
    void eachHookRunsOnceWithTheOneOfTheController() {
        container.addObject("rules", rules);
        var controller = controller();

        confirmingEverything(controller::doCreate);
        assertEquals(List.of("onNew", "hook.afterCreate"), rules.calls);
        assertEquals("mine", controller.getEntity().getOwner());

        rules.calls.clear();
        confirmingEverything(controller::doQuery);
        assertEquals(List.of("hook.beforeQuery", "onQuery"), rules.calls);
        assertEquals("mine", data.queries.getLast().getRestriction().get("owner"));
        assertNull(controller.getParams().get("owner"));

        rules.calls.clear();
        controller.setSelected(data.stored);
        confirmingEverything(controller::doEdit);
        assertEquals(List.of("hook.beforeEdit", "checkEdit:stored"), rules.calls);

        rules.calls.clear();
        confirmingEverything(controller::doSave);
        assertEquals(List.of("hook.beforeSave", "beforeSave:stored", "afterSave", "hook.afterSave", "onNew"), rules.calls);
        assertEquals(List.of("save"), data.writes);

        rules.calls.clear();
        controller.setSelected(data.stored);
        confirmingEverything(controller::doDelete);
        assertEquals(List.of("hook.beforeDelete", "checkDelete:1", "hook.beforeQuery", "onQuery"), rules.calls);
    }

    @Test
    void aRefusalWritesNothing() {
        container.addObject("rules", rules);
        rules.refused.addAll(List.of("checkEdit", "checkDelete", "beforeSave"));
        var controller = controller();
        controller.setSelected(data.stored);

        assertThrows(ValidationError.class, () -> confirmingEverything(controller::doEdit));
        assertThrows(ValidationError.class, () -> confirmingEverything(controller::doDelete));
        controller.setEntity(new Note());
        assertThrows(ValidationError.class, () -> confirmingEverything(controller::doSave));
        controller.setEntity(data.stored); // not opened with doEdit: checked when saving
        assertThrows(ValidationError.class, () -> confirmingEverything(controller::doSave));

        assertEquals(List.of(), data.writes);
        assertTrue(controller.isSaveWithNewTransaction());
    }

    @Test
    void controllersWithoutRulesDoWhatTheyDid() {
        var controller = controller();

        confirmingEverything(controller::doCreate);
        confirmingEverything(controller::doQuery);
        controller.setSelected(data.stored);
        confirmingEverything(controller::doEdit);
        confirmingEverything(controller::doSave);

        assertNull(data.queries.getFirst().getRestriction());
        assertSame(controller.getParams(), data.queries.getFirst());
        assertEquals(List.of("hook.afterCreate", "hook.beforeQuery", "hook.beforeEdit", "hook.beforeSave", "hook.afterSave"),
                rules.calls);
        assertEquals(List.of("save"), data.writes);
    }
}
