package tools.dynamia.domain.jpa;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.junit.jupiter.api.Test;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TenantReferenceCacheScopeTest {

    @Test
    void theScopeIsTheTenantHibernateFiltersWith() {
        var scope = new TenantReferenceCacheScope();
        assertNull(scope.currentScope());

        var container = new SimpleObjectContainer();
        container.addObject("resolver", new CurrentTenantIdentifierResolver<Long>() {
            @Override
            public Long resolveCurrentTenantIdentifier() {
                return 7L;
            }

            @Override
            public boolean validateExistingCurrentSessions() {
                return false;
            }
        });
        Containers.get().installObjectContainer(container);
        try {
            assertEquals("7", scope.currentScope());
        } finally {
            Containers.get().removeContainer(container.getName()); // other tests of the module keep theirs
        }
    }
}
