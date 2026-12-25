package tools.dynamia.web.navigation;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.dynamia.actions.ActionExecutionRequest;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.CrudRules;
import tools.dynamia.crud.FieldOption;
import tools.dynamia.crud.actions.SaveAction;
import tools.dynamia.crud.headless.HeadlessCrudRemoteAction;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.domain.util.QueryBuilder;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.Module;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.navigation.PageNotFoundException;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.io.Serializable;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RestNavigationTreeTest {

    private final Map<Long, Category> records = new LinkedHashMap<>();
    private final List<String> queries = new ArrayList<>();
    private final List<Category> written = new ArrayList<>();
    private List<Category> found = new ArrayList<>();
    private RestNavigationContext context;
    private SimpleObjectContainer container;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        container = new SimpleObjectContainer();

        var crud = new DefaultViewDescriptor(Category.class, "crud", false);
        crud.addParam("dataSetView", "tree");
        var form = new DefaultViewDescriptor(Category.class, "form", true);
        var table = new DefaultViewDescriptor(Category.class, "table", true);
        container.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor", "getDescriptor" -> switch (String.valueOf(args[args.length - 1])) {
                        case "crud" -> crud;
                        case "form" -> form;
                        case "table" -> table;
                        default -> null;
                    };
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));

        var data = new InMemoryCrudService() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> List<T> executeQuery(QueryBuilder queryBuilder) {
                queries.add(queryBuilder.toString());
                return (List<T>) found;
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> T find(Class<T> type, Serializable id) {
                return (T) records.get((Long) id);
            }

            @Override
            public <T> T create(T t) {
                written.add((Category) t);
                return t;
            }

            @Override
            public <T> T update(T t) {
                written.add((Category) t);
                return t;
            }
        };
        container.addObject("crudService", data);
        Containers.get().installObjectContainer(container);

        var root = add(1, "root", null);
        var child = add(2, "child", root);
        add(3, "grandchild", child);
        add(4, "other", null);

        var modules = new ModuleContainer();
        var module = new Module("store", "Store");
        module.addPage(new CrudPage("categories", "Categories", Category.class));
        modules.installModule(module);
        context = new RestNavigationContext(modules, data);
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private Category add(long id, String name, Category parent) {
        var category = new Category(id, name, parent);
        records.put(id, category);
        return category;
    }

    private static HttpServletRequest request(String parent) {
        return (HttpServletRequest) Proxy.newProxyInstance(RestNavigationTreeTest.class.getClassLoader(),
                new Class[]{HttpServletRequest.class},
                (proxy, method, args) -> "getParameter".equals(method.getName()) && "parent".equals(args[0]) ? parent : null);
    }

    private String tree(String parent) {
        return new RestNavigationReadOperation(context).tree("store/categories", request(parent)).getBody();
    }

    private void create(String parent, String json) {
        new RestNavigationCreateOperation(context).create("store/categories", json, request(parent));
    }

    private void update(long id, String json) {
        found = List.of(records.get(id));
        new RestNavigationUpdateOperation(context).update("store/categories", id, json, null);
    }

    @Test
    void readsTheRootsAndTheChildrenOfARecord() {
        found = List.of(records.get(1L));
        var roots = tree(null);
        assertTrue(roots.contains("\"root\""), roots);
        assertTrue(queries.getLast().contains("e.parent is null"), queries.getLast());

        tree("1");
        assertTrue(queries.getLast().contains("e.parent.id = 1"), queries.getLast());
    }

    @Test
    void aParentTheUserCannotReachIsNotFound() {
        container.addObject("scope", new CrudRules<Category>() {
            @Override
            public Class<Category> getEntityClass() {
                return Category.class;
            }

            @Override
            public void onQuery(QueryParameters params) {
                params.add("name", "mine");
            }
        });
        found = List.of();
        assertThrows(PageNotFoundException.class, () -> tree("1"));
        assertThrows(PageNotFoundException.class, () -> create("1", "{\"name\": \"new\"}"));
        assertThrows(ValidationError.class, () -> tree("1 or 1=1"));
        assertEquals(List.of(), written);
    }

    @Test
    void createsUnderTheParentOfTheRequestWhateverTheBodySays() {
        found = List.of(records.get(2L));
        create("2", "{\"name\": \"new\"}");

        assertSame(records.get(2L), written.getFirst().getParent());
    }

    @Test
    void aParentThatMakesACycleIsRefused() {
        for (long parent : new long[]{1, 3}) {
            var moved = records.get(1L);
            found = List.of(moved);
            assertThrows(ValidationError.class, () -> {
                moved.setParent(records.get(parent));
                update(1, "{\"name\": \"moved\"}");
            });
            moved.setParent(null);
        }
        assertEquals(List.of(), written);

        records.get(2L).setParent(records.get(4L));
        update(2, "{\"name\": \"moved\"}");
        assertEquals(1, written.size());
    }

    private Object save(Map<String, Object> data, Map<String, Object> params) {
        var request = new ActionExecutionRequest();
        request.setData(data);
        request.setParams(params);
        request.setDataType(Category.class.getName());
        return new HeadlessCrudRemoteAction(new SaveAction()).execute(request);
    }

    @Test
    void theSaveActionPutsANewRecordUnderTheParentParam() {
        found = List.of(records.get(2L));
        save(Map.of("name", "new"), Map.of("parent", 2));

        assertSame(records.get(2L), written.getFirst().getParent());
    }

    @Test
    void theSaveActionRefusesACycle() {
        records.get(1L).setParent(records.get(3L));

        assertThrows(ValidationError.class, () -> save(Map.of("id", 1L, "name", "moved"), Map.of()));
        assertEquals(List.of(), written);
    }

    @Test
    void theContextPublishesTheFiltersAndOptionsOfTheRules() {
        container.addObject("rules", new CrudRules<Category>() {
            @Override
            public Class<Category> getEntityClass() {
                return Category.class;
            }

            @Override
            public void onFilters(Map<String, Object> filters) {
                filters.put("name", "child");
                filters.put("accountId", 1);
                filters.put("unknown", true);
            }

            @Override
            public void onOptions(Map<String, List<FieldOption>> options) {
                options.put("name", List.of(new FieldOption("a", "Letter A")));
            }
        });

        var body = new RestNavigationFormContextOperation(context).formContext("store/categories").getBody();

        assertTrue(body.contains("\"filters\":{\"name\":\"child\"}"), body);
        assertTrue(body.contains("\"options\":{\"name\":[{\"value\":\"a\",\"label\":\"Letter A\"}]}"), body);
    }
}
