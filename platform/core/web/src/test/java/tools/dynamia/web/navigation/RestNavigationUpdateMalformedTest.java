package tools.dynamia.web.navigation;

import org.junit.jupiter.api.Test;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RestNavigationUpdateMalformedTest {

    @Test
    void malformedJsonFailsAndSavesNothing() {
        var calls = new ArrayList<String>();
        var crudService = (CrudService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{CrudService.class},
                (proxy, method, args) -> {
                    calls.add(method.getName());
                    return new RestNavigationPatchTest.Bean();
                });
        var descriptor = new DefaultViewDescriptor(RestNavigationPatchTest.Bean.class, "json-form", true);
        var factory = Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> method.getReturnType().isInstance(descriptor) ? descriptor : null);
        var container = new SimpleObjectContainer();
        container.addObject("factory", factory);
        Containers.get().installObjectContainer(container);
        try {
            var page = new CrudPage("beans", "Beans", RestNavigationPatchTest.Bean.class);
            var context = new RestNavigationContext(null, crudService) {
                @Override
                public CrudPage findCrudPage(String path) {
                    return page;
                }

                @Override
                public Object findInScope(CrudPage crudPage, Long id) {
                    return new RestNavigationPatchTest.Bean();
                }
            };

            assertThrows(ValidationError.class,
                    () -> new RestNavigationUpdateOperation(context).update("beans", 1L, "{\"name\":", null));
            assertEquals(List.of(), calls);
        } finally {
            Containers.get().removeContainer(container.getName());
        }
    }
}
