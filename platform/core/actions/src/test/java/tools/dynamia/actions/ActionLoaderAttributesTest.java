package tools.dynamia.actions;

import org.junit.jupiter.api.Test;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The configured attributes belong to a view descriptor shared by every request: actions must not write into them. */
class ActionLoaderAttributesTest {

    static class ConfiguredAction extends AbstractAction {
        ConfiguredAction() {
            setAttribute("showLabel", true);
        }
    }

    @Test
    void loadingAndSettingAttributesLeavesTheConfigurationUntouched() {
        var container = new SimpleObjectContainer("action-loader-attributes-test");
        container.addObject(new ConfiguredAction());
        Containers.get().installObjectContainer(container);

        var attributes = new HashMap<String, Object>(Map.of("width", "10px"));
        var params = new HashMap<String, Object>(Map.of("attributes", attributes));
        var loader = new ActionLoader<>(ConfiguredAction.class);
        loader.setActionAttributes(Map.of("ConfiguredAction", params));

        var action = loader.load().getFirst();
        action.setAttribute("COMPONENT", new Object());

        assertEquals(Map.of("width", "10px"), attributes);
        assertEquals(Map.of("attributes", attributes), params);
        assertEquals("10px", action.getAttribute("width"));
        assertEquals(true, action.getAttribute("showLabel"));
    }
}
