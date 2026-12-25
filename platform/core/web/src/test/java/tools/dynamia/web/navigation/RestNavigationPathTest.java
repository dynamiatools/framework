package tools.dynamia.web.navigation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RestNavigationPathTest {

    private final SimpleObjectContainer container = new SimpleObjectContainer();
    private final RestNavigationContext context = new RestNavigationContext(null, null);

    @AfterEach
    void cleanUp() {
        Containers.get().removeContainer(container.getName());
    }

    @Test
    void stripsTheDefaultAndTheAdditionalBasePaths() {
        container.addObject(new RestApiBasePathProvider() {
            @Override
            public String getBaseApiPath() {
                return "/api/";
            }

            @Override
            public List<String> getAdditionalBasePaths() {
                return List.of("/apps/api/crud/");
            }
        });
        Containers.get().installObjectContainer(container);

        assertEquals("library/books", context.getPath(new MockHttpServletRequest("GET", "/api/library/books")));
        assertEquals("library/books", context.getPath(new MockHttpServletRequest("GET", "/apps/api/crud/library/books")));
    }
}
