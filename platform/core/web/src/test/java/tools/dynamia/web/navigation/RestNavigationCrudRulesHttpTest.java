package tools.dynamia.web.navigation;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.domain.util.QueryBuilder;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.Module;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.io.Serializable;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** What the client of the REST CRUD gets when a rule refuses a write. */
class RestNavigationCrudRulesHttpTest {

    @RestController
    static class Routes {
        private final RestNavigationController rest;

        Routes(RestNavigationController rest) {
            this.rest = rest;
        }

        @PostMapping("/api/store/notes")
        ResponseEntity<String> create(@RequestBody String json, HttpServletRequest request) {
            return rest.routeCreate(json, request);
        }

        @PutMapping("/api/store/notes/{id}")
        ResponseEntity<String> update(@PathVariable Long id, @RequestBody String json, HttpServletRequest request) {
            return rest.routeUpdate(id, json, request);
        }

        @DeleteMapping("/api/store/notes/{id}")
        ResponseEntity<String> delete(@PathVariable Long id, HttpServletRequest request) {
            return rest.routeDelete(id, request);
        }
    }

    private final List<String> writes = new ArrayList<>();
    private final Note stored = new Note(1, "stored");
    private final RecordingRules rules = new RecordingRules();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        var container = new SimpleObjectContainer();
        var descriptor = new DefaultViewDescriptor(Note.class, "form", true);
        container.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor", "getDescriptor" -> "form".equals(args[args.length - 1]) ? descriptor : null;
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));
        container.addObject("rules", rules);
        Containers.get().installObjectContainer(container);

        var data = new InMemoryCrudService() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> List<T> executeQuery(QueryBuilder queryBuilder) {
                return (List<T>) List.of(stored);
            }

            @Override
            public <T> T create(T t) {
                writes.add("create");
                return t;
            }

            @Override
            public <T> T update(T t) {
                writes.add("update");
                return t;
            }

            @Override
            public void delete(Class type, Serializable id) {
                writes.add("delete");
            }
        };
        var modules = new ModuleContainer();
        var module = new Module("store", "Store");
        module.addPage(new CrudPage("notes", "Notes", Note.class));
        modules.installModule(module);
        mvc = MockMvcBuilders.standaloneSetup(new Routes(new RestNavigationController(modules, data)))
                .setControllerAdvice(new RestApiExceptionHandler()).build();
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private void assertRefused(String hook, MockHttpServletRequestBuilder request) throws Exception {
        rules.refused.clear();
        rules.refused.add(hook);
        var response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON)).andReturn().getResponse();
        assertEquals(422, response.getStatus(), response.getContentAsString());
        assertTrue(response.getContentAsString().contains(hook + " refused"), response.getContentAsString());
        assertEquals(List.of(), writes);
    }

    @Test
    void aRefusedEditDeleteOrSaveIs422AndWritesNothing() throws Exception {
        assertRefused("checkEdit", put("/api/store/notes/1").content("{\"owner\":\"new\"}"));
        assertEquals("stored", stored.getOwner());
        assertRefused("checkDelete", delete("/api/store/notes/1"));
        assertRefused("beforeSave", put("/api/store/notes/1").content("{\"owner\":\"new\"}"));
        assertRefused("beforeSave", post("/api/store/notes").content("{}"));
    }
}
