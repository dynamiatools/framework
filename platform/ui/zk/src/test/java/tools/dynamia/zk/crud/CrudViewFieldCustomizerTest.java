package tools.dynamia.zk.crud;

import org.junit.jupiter.api.Test;
import tools.dynamia.commons.ObjectOperations;
import tools.jackson.databind.json.JsonMapper;
import tools.dynamia.viewers.Field;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;
import tools.dynamia.viewers.util.Viewers;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ZK hides child lists from the form grid; other clients must still be able to tell them from hidden fields. */
class CrudViewFieldCustomizerTest {

    static class Parent {
        private List<String> lines;

        public List<String> getLines() {
            return lines;
        }

        public void setLines(List<String> lines) {
            this.lines = lines;
        }
    }

    private final CrudViewFieldCustomizer customizer = new CrudViewFieldCustomizer();

    private static Field lines() {
        var field = new Field("lines", List.class);
        field.setPropertyInfo(ObjectOperations.getPropertyInfo(Parent.class, "lines"));
        field.setComponent("crudview");
        return field;
    }

    private static String json(Field field) {
        new DefaultViewDescriptor(Parent.class, "form", false).addField(field);
        return new JsonMapper().writeValueAsString(field);
    }

    @Test
    void marksAFormChildListAsSubview() {
        var field = lines();

        customizer.customize("form", field);
        customizer.customize("form", field);

        assertFalse(field.isVisible());
        assertTrue(field.isSubview());
        assertTrue(field.clone().isSubview());
        assertTrue(json(field).contains("\"subview\":true"));
        assertFalse(json(lines()).contains("subview"));
    }

    @Test
    void keepsADeclaredHiddenFieldHidden() {
        var field = lines();
        field.setVisible(false);

        customizer.customize("form", field);

        assertFalse(field.isSubview());
    }

    @Test
    void hidingTheFieldLaterDropsTheMark() {
        var field = lines();
        customizer.customize("form", field);

        field.setVisible(false);

        assertFalse(field.isSubview());
    }

    @Test
    void leavesTablesAndPlainOrInplaceCollectionsAsBefore() {
        var table = lines();
        var plain = lines();
        plain.setComponent(null);
        var inplace = lines();
        inplace.addParam(Viewers.PARAM_INPLACE, true);

        customizer.customize("table", table);
        customizer.customize("form", plain);
        customizer.customize("form", inplace);

        assertFalse(table.isSubview());
        assertFalse(plain.isSubview());
        assertFalse(inplace.isSubview());
    }
}
