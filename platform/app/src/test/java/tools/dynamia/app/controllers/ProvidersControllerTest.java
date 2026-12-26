package tools.dynamia.app.controllers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.navigation.NavigationElement;
import tools.dynamia.navigation.NavigationRestriction;
import tools.dynamia.viewers.Field;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.lang.reflect.Proxy;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProvidersControllerTest {

    public interface Gateway {
    }

    public static class Acme implements Gateway {
        public String getCode() {
            return "acme";
        }

        public String getName() {
            return "acme pay";
        }

        public String getIcon() {
            return "fa fa-bank";
        }

        public String getSecret() {
            return "s3cret";
        }
    }

    public static class Undeclared {
    }

    private boolean pageDenied;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        var container = new SimpleObjectContainer();
        container.addObject("acme", new Acme());
        container.addObject("restriction", new NavigationRestriction() {
            @Override
            public int getOrder() {
                return 0;
            }

            @Override
            public Boolean allowAccess(NavigationElement element) {
                return pageDenied ? false : null;
            }
        });
        Containers.get().installObjectContainer(container);

        var form = new DefaultViewDescriptor(PageBook.class, "form", false);
        var field = new Field("gateway");
        field.setComponent("providerpickerbox");
        field.addParam("className", Gateway.class.getName());
        field.addParam("idField", "code");
        form.addField(field);
        var plain = new Field("plain");
        plain.addParam("className", Undeclared.class.getName());
        form.addField(plain);

        var factory = (ViewDescriptorFactory) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{ViewDescriptorFactory.class}, (proxy, method, args) ->
                        "findDescriptorByClass".equals(method.getName()) && args[0] == PageBook.class
                                ? Set.<ViewDescriptor>of(form) : null);

        var modules = new ModuleContainer();
        var module = new tools.dynamia.navigation.Module("store", "Store");
        module.addPage(new CrudPage("books", "Books", PageBook.class));
        modules.installModule(module);

        mvc = MockMvcBuilders.standaloneSetup(new ProvidersController(factory, modules)).build();
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private org.springframework.test.web.servlet.ResultActions providers(Class<?> type, String field) throws Exception {
        return mvc.perform(get("/apps/api/metadata/providers").param("type", type.getName()).param("field", field));
    }

    @Test
    void returnsOnlyIdNameAndIconOfADeclaredType() throws Exception {
        providers(Gateway.class, "gateway")
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"id":"acme","name":"Acme pay","icon":"fa fa-bank"}]""", org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void aTypeNoPickerDeclaresIsNotFound() throws Exception {
        providers(Acme.class, "gateway").andExpect(status().isNotFound());
        providers(Gateway.class, "other").andExpect(status().isNotFound());
        providers(Undeclared.class, "plain").andExpect(status().isNotFound());
    }

    @Test
    void aPageWithoutAccessDeclaresNothing() throws Exception {
        pageDenied = true;

        providers(Gateway.class, "gateway").andExpect(status().isNotFound());
    }
}
