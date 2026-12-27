package tools.dynamia.viewers;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Clients start a group collapsed from the {@code collapse} property of the descriptor. */
class FieldGroupJsonTest {

    @Test
    void publishesCollapse() {
        var group = new FieldGroup("taxes");
        group.setCollapse(true);

        var json = new JsonMapper().writeValueAsString(group);

        assertTrue(json.contains("\"collapse\":true"), json);
    }
}
