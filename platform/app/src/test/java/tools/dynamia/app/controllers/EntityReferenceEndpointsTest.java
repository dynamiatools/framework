package tools.dynamia.app.controllers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.dynamia.domain.DefaultEntityReferenceRepository;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.Page;
import tools.dynamia.web.navigation.RestNavigationAuthorizer;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EntityReferenceEndpointsTest {

    private static final long REFUSED = 2;

    private final ApplicationMetadataController controller = new ApplicationMetadataController(null, null);
    private SimpleObjectContainer container;
    private DefaultEntityReferenceRepository<Long> plain;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        container = new SimpleObjectContainer();
        var crud = new InMemoryCrudService() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T find(Class<T> type, Serializable id) {
                return (T) getEntities(type).stream()
                        .filter(e -> ((RefPlain) e).getId().toString().equals(id.toString())).findFirst().orElse(null);
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> List<T> findByFields(Class<T> type, String param,
                                            tools.dynamia.domain.query.QueryParameters defaultParams, String... fields) {
                return (List<T>) getEntities(type);
            }
        };
        crud.getEntities(RefPlain.class).addAll(List.of(new RefPlain(1), new RefPlain(REFUSED)));
        crud.getEntities(RefChosen.class).add(new RefChosen(1));
        crud.getEntities(RefMapped.class).add(new RefMapped(1));
        container.addObject("crudService", crud);
        plain = new DefaultEntityReferenceRepository<>(crud, RefPlain.class, "id");
        container.addObject("plain", plain);
        container.addObject("chosen", new DefaultEntityReferenceRepository<Long>(crud, RefChosen.class, "id"));
        container.addObject("mapped", new DefaultEntityReferenceRepository<Long>(crud, RefMapped.class, "id"));
        Containers.get().installObjectContainer(container);
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private void installAuthorizer() {
        container.addObject("authorizer", new RestNavigationAuthorizer() {
            @Override
            public boolean isAllowed(Page page, Operation operation) {
                return true;
            }

            @Override
            public boolean isReferenceAllowed(Page page, Object reference) {
                return ((RefPlain) reference).getId() != REFUSED;
            }
        });
    }

    @Test
    void aRefusedReferenceIsAnsweredLikeAMissingOne() {
        installAuthorizer();

        assertEquals("Record 1", controller.getEntityReference("RefPlain", "1").getName());
        assertNull(controller.getEntityReference("RefPlain", String.valueOf(REFUSED)));
        assertNull(controller.getEntityReference("RefPlain", "404"));
        assertNull(controller.getEntityReference("RefPlain", "not-an-id"));
        assertEquals(List.of(1L), controller.findEntityReferences("RefPlain", "").stream().map(r -> r.getId()).toList());
    }

    @Test
    void withoutAuthorizersEveryReferenceIsAnswered() {
        assertNotNull(controller.getEntityReference("RefPlain", "2"));
        assertEquals(2, controller.findEntityReferences("RefPlain", "").size());
    }

    @Test
    void attributesAreOnlyTheOnesTheEntityChooses() {
        assertTrue(controller.getEntityReference("RefPlain", "1").getAttributes().isEmpty());
        assertTrue(controller.findEntityReferences("RefPlain", "").stream().allMatch(r -> r.getAttributes().isEmpty()));
        assertEquals(Map.of("code", "A"), controller.getEntityReference("RefChosen", "1").getAttributes());
        assertEquals(Map.of("code", "B"), controller.getEntityReference("RefMapped", "1").getAttributes());
        // code in the application keeps what the repository gives
        assertEquals("internal", plain.load(1L).getAttribute("internalNote"));
    }
}
