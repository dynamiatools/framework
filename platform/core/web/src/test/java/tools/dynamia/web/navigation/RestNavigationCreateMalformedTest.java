package tools.dynamia.web.navigation;

import org.junit.jupiter.api.Test;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertThrows;

class RestNavigationCreateMalformedTest {

    @Test
    void malformedJsonIsAValidationError() {
        var descriptor = new DefaultViewDescriptor(RestNavigationPatchTest.Bean.class, "json-form", true);
        var factory = Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> method.getReturnType().isInstance(descriptor) ? descriptor : null);
        var container = new SimpleObjectContainer();
        container.addObject("factory", factory);
        Containers.get().installObjectContainer(container);
        try {
            var page = new CrudPage("beans", "Beans", RestNavigationPatchTest.Bean.class);
            var context = new RestNavigationContext(null, null) {
                @Override
                public CrudPage findCrudPage(String path) {
                    return page;
                }
            };

            assertThrows(ValidationError.class,
                    () -> new RestNavigationCreateOperation(context).create("beans", "{\"name\":", null));
        } finally {
            Containers.get().removeContainer(container.getName());
        }
    }
}
