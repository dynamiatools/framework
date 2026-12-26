package tools.dynamia.app.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.dynamia.actions.ActionRuntime;
import tools.dynamia.actions.ActionRuntimes;
import tools.dynamia.actions.RunsOn;
import tools.dynamia.app.metadata.ApplicationMetadataLoader;
import tools.dynamia.commons.ApplicableClass;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.actions.DeleteAction;
import tools.dynamia.crud.actions.SaveAction;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.util.QueryBuilder;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.io.Serializable;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The CRUD rules on the built-in writes of a page. */
class CrudRulesEndpointTest {

    @RunsOn(ActionRuntime.HEADLESS)
    public static class NoteSaveAction extends SaveAction {
        public NoteSaveAction() {
            setApplicableClasses(ApplicableClass.get(Note.class));
        }
    }

    @RunsOn(ActionRuntime.HEADLESS)
    public static class NoteDeleteAction extends DeleteAction {
        public NoteDeleteAction() {
            setApplicableClasses(ApplicableClass.get(Note.class));
        }
    }

    private static class Data extends InMemoryCrudService {
        final List<String> writes = new ArrayList<>();
        final List<Note> notes = List.of(new Note(1, "stored"), new Note(2, "stored"));

        @Override
        @SuppressWarnings("unchecked")
        public <T> T find(Class<T> type, Serializable id) {
            return (T) notes.stream().filter(n -> n.getId().equals(Long.valueOf(id.toString()))).findFirst().orElse(null);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> List<T> executeQuery(QueryBuilder queryBuilder) {
            var query = queryBuilder.toString();
            return (List<T>) notes.stream().filter(n -> query.contains("e.id = " + n.getId())).toList();
        }

        @Override
        public <T> T save(T t, Serializable id) {
            writes.add("save");
            return t;
        }

        @Override
        public void delete(Class type, Serializable id) {
            writes.add("delete:" + id);
        }
    }

    private final Data data = new Data();
    private final RecordingRules rules = new RecordingRules() {
        @Override
        public void checkDelete(Note note) {
            if (note.getId() == 2) {
                throw new ValidationError("Note 2 is locked");
            }
            super.checkDelete(note);
        }
    };
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        var container = new SimpleObjectContainer();
        var form = new DefaultViewDescriptor(Note.class, "form", true);
        container.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor", "getDescriptor" -> "form".equals(args[args.length - 1]) ? form : null;
                    case "findDescriptorByClass" -> Set.of(form);
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));
        container.addObject("crudService", data);
        container.addObject("rules", rules);
        container.addObject("save", new NoteSaveAction());
        container.addObject("delete", new NoteDeleteAction());
        Containers.get().installObjectContainer(container);

        var modules = new ModuleContainer();
        var module = new tools.dynamia.navigation.Module("store", "Store");
        module.addPage(new CrudPage("notes", "Notes", Note.class));
        modules.installModule(module);
        mvc = MockMvcBuilders.standaloneSetup(new PageActionsController(new ApplicationMetadataLoader(null, null), modules)).build();
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private JsonNode execute(int status, Class<?> action, String body) throws Exception {
        var response = mvc.perform(post(ApplicationMetadataController.PATH + "/pages/actions/"
                + ActionRuntimes.headlessId(action.asSubclass(tools.dynamia.actions.Action.class)))
                .param("page", "store/notes").contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertEquals(status, response.getStatus(), response.getContentAsString());
        return new ObjectMapper().readTree(response.getContentAsString());
    }

    @Test
    void savingRunsTheHooksWithTheStoredAndThenTheNewRecord() throws Exception {
        execute(200, NoteSaveAction.class, "{\"data\":{\"id\":1,\"owner\":\"new\"}}");

        assertEquals(List.of("save"), data.writes);
        assertEquals(List.of("checkEdit:stored", "beforeSave:new", "afterSave"),
                rules.calls.stream().filter(c -> !c.equals("onQuery")).toList());
    }

    @Test
    void aNewRecordStartsFromOnNew() throws Exception {
        execute(200, NoteSaveAction.class, "{\"data\":{\"title\":\"a\"}}");

        assertEquals(List.of("onNew", "beforeSave:mine", "afterSave"), rules.calls);
    }

    @Test
    void aRefusedSaveIs422AndWritesNothing() throws Exception {
        rules.refused.add("beforeSave");

        execute(422, NoteSaveAction.class, "{\"data\":{\"id\":1,\"owner\":\"new\"}}");

        assertEquals(List.of(), data.writes);
    }

    @Test
    void aBulkDeleteWithOneRefusedRecordIs422AndDeletesNone() throws Exception {
        var response = execute(422, NoteDeleteAction.class, "{\"data\":{\"ids\":[1,2]}}");

        assertEquals("Note 2 is locked", response.get("message").asText());
        assertEquals(List.of(), data.writes);
    }
}
