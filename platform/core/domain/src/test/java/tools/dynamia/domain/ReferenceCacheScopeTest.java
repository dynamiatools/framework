package tools.dynamia.domain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import tools.dynamia.commons.Identifiable;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;

import java.io.Serializable;
import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReferenceCacheScopeTest {

    public static class Product implements Identifiable<Long> {
        private final String owner;

        public Product(String owner) {
            this.owner = owner;
        }

        public Long getId() {
            return 1L;
        }

        @Override
        public void setId(Long id) {
            // fixed
        }

        @Override
        public String toString() {
            return "product of " + owner;
        }
    }

    private String tenant = "a";
    private boolean unknownTenant;
    private int loads;
    private DefaultEntityReferenceRepository<Long> repository;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        var container = new SimpleObjectContainer();
        container.addObject("cacheManager", new ConcurrentMapCacheManager());
        ReferenceCacheScope scope = () -> {
            if (unknownTenant) {
                throw new IllegalStateException("no tenant");
            }
            return tenant;
        };
        container.addObject("scope", scope);
        Containers.get().installObjectContainer(container);
        // a data source that answers each tenant with its own record
        var crud = (CrudService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{CrudService.class},
                (proxy, method, args) -> {
                    loads++;
                    return "c".equals(tenant) ? null : new Product(tenant);
                });
        repository = new DefaultEntityReferenceRepository<>(crud, Product.class, "id");
        repository.setCacheable(true);
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private String load() {
        var reference = repository.load(1L);
        return reference != null ? reference.getName() : null;
    }

    @Test
    void eachTenantReadsItsOwnReferenceOfTheSameId() {
        assertEquals("product of a", load());
        tenant = "b";
        assertEquals("product of b", load());
        tenant = "c";
        assertNull(load());
        tenant = "a";
        assertEquals("product of a", load());
        tenant = "b";
        assertEquals("product of b", load());

        assertEquals(3, loads);
    }

    @Test
    void anUpdateOrDeleteEvictsTheReferencesOfEveryTenant() {
        load();
        tenant = "b";
        load();

        repository.afterUpdate(new Product("b"));
        load();
        tenant = "a";
        load();
        assertEquals(4, loads);

        repository.afterDelete(new Product("a"));
        load();
        assertEquals(5, loads);
    }

    @Test
    void withoutAKnownTenantTheCacheIsNotUsed() {
        unknownTenant = true;
        load();
        load();

        assertEquals(2, loads);
    }
}
