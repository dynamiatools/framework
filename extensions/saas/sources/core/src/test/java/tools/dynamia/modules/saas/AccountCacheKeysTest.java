package tools.dynamia.modules.saas;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.mockito.Mockito;
import tools.dynamia.domain.AutoEvictEntityCacheCrudListener;
import tools.dynamia.integration.CacheManagerUtils;
import tools.dynamia.modules.saas.domain.Account;
import tools.dynamia.modules.saas.domain.AccountFeature;
import tools.dynamia.modules.saas.services.impl.AccountServiceAPIImpl;
import tools.dynamia.modules.saas.services.impl.AccountServiceImpl;

import java.util.HashMap;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AccountCacheKeysTest {

    @BeforeAll
    static void register() throws ClassNotFoundException {
        Class.forName(AccountConfig.class.getName(), true, AccountConfig.class.getClassLoader());
    }

    private static void assertEvicts(Object entity, String... keys) {
        var cache = new ConcurrentMapCache(AccountConfig.CACHE_NAME);
        List.of(keys).forEach(key -> cache.put(key, "stale"));
        try (var utils = Mockito.mockStatic(CacheManagerUtils.class)) {
            utils.when(() -> CacheManagerUtils.getCache(AccountConfig.CACHE_NAME)).thenReturn(cache);
            AutoEvictEntityCacheCrudListener.clearEntityCache(entity);
        }
        List.of(keys).forEach(key -> assertNull(cache.get(key), "still cached: " + key));
    }

    @Test
    void changingAnAccountEvictsEveryKeyThatHoldsIt() {
        var account = new Account(5L);
        account.setName("Acme");
        account.setSubdomain("acme");

        assertEvicts(account, "Account-5", "AccountDTO-5", "AccountPrintingEnabled-5", "AccountByDomain-acme",
                "AccountIdByAnyDomain-acme", "AccountByName-Acme", "SystemAccount");
    }

    @Test
    void changingAFeatureEvictsItsLookups() {
        var feature = new AccountFeature();
        feature.setAccount(new Account(5L));
        feature.setProviderId("pos");

        assertEvicts(feature, "AccountFeature-5-pos", "AccountsByFeatured-pos");
    }

    @Test
    void aCacheKeyIsNeverSharedByDifferentReturnTypes() {
        var types = new HashMap<String, Class<?>>();
        Stream.of(AccountServiceImpl.class, AccountServiceAPIImpl.class)
                .flatMap(type -> Stream.of(type.getDeclaredMethods()))
                .filter(method -> method.isAnnotationPresent(Cacheable.class))
                .forEach(method -> {
                    var prefix = method.getAnnotation(Cacheable.class).key().replaceAll("^'([^']*)'.*", "$1");
                    var previous = types.putIfAbsent(prefix, method.getReturnType());
                    if (previous != null) {
                        assertEquals(previous, method.getReturnType(), "shared cache key: " + prefix);
                    }
                });
    }
}
