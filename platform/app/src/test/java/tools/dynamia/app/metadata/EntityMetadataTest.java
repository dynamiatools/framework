package tools.dynamia.app.metadata;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Clients title their forms with the same entity name ZK uses. */
class EntityMetadataTest {

    static class WarehouseType {
    }

    @Test
    void publishesTheEntityNameSplitIntoWords() {
        var json = new JsonMapper().writeValueAsString(new EntityMetadata(WarehouseType.class));

        assertTrue(json.contains("\"localizedName\":\"Warehouse Type\""), json);
    }
}
