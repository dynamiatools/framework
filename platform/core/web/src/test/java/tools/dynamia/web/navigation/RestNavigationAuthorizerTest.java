package tools.dynamia.web.navigation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.NavigationNotAllowedException;
import tools.dynamia.navigation.Page;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RestNavigationAuthorizerTest {

    private final RestNavigationContext ctx = new RestNavigationContext(null, null);
    private final Page page = new Page("books", "Books", "/books");
    private SimpleObjectContainer container;

    @AfterEach
    void cleanup() {
        if (container != null) {
            Containers.get().removeContainer(container.getName());
        }
    }

    @Test
    void everyWriteIsAllowedWithoutAuthorizers() {
        assertDoesNotThrow(() -> ctx.verifyOperation(page, RestNavigationAuthorizer.Operation.DELETE));
    }

    @Test
    void aDeniedOperationFails() {
        container = new SimpleObjectContainer();
        RestNavigationAuthorizer readAndCreate = (p, operation) -> operation == RestNavigationAuthorizer.Operation.CREATE;
        container.addObject("authorizer", readAndCreate);
        Containers.get().installObjectContainer(container);

        assertDoesNotThrow(() -> ctx.verifyOperation(page, RestNavigationAuthorizer.Operation.CREATE));
        assertThrows(NavigationNotAllowedException.class, () -> ctx.verifyOperation(page, RestNavigationAuthorizer.Operation.UPDATE));
    }
}
