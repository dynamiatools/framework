package tools.dynamia.web.navigation;

import org.junit.jupiter.api.Test;
import tools.dynamia.domain.Reference;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RestNavigationPatchTest {

    public static class Bean {
        @Reference("Customer")
        private Long customerId;
        private int copies = 2;
        private String code = "A";
        private String name;
        private String normalized;


        public Long getCustomerId() {
            return customerId;
        }

        public void setCustomerId(Long customerId) {
            this.customerId = customerId;
        }

        public int getCopies() {
            return copies;
        }

        public void setCopies(int copies) {
            this.copies = copies;
        }

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
            this.normalized = name.toUpperCase();
        }
    }

    private static DefaultViewDescriptor descriptor() {
        var descriptor = new DefaultViewDescriptor(Bean.class, "json-form", true);
        descriptor.getField("code").addParam("readonly", true);
        return descriptor;
    }

    @Test
    void writesThroughSettersAndKeepsReadOnlyFields() {
        var bean = new Bean();

        RestNavigationUpdateOperation.applyPatch(descriptor(), bean, "{\"name\":\"ana\",\"code\":\"B\"}", value -> {
        });

        assertEquals("ANA", bean.normalized);
        assertEquals("A", bean.getCode());
    }

    @Test
    void nullOnAPrimitiveFails() {
        var bean = new Bean();

        assertThrows(ValidationError.class,
                () -> RestNavigationUpdateOperation.applyPatch(descriptor(), bean, "{\"copies\":null}", value -> {
                }));
        assertEquals(2, bean.getCopies());
    }

    @Test
    void findsTheReferenceAliasOfAPlainId() {
        assertEquals("Customer", RestNavigationUpdateOperation.referenceAlias(Bean.class, "customerId"));
        assertNull(RestNavigationUpdateOperation.referenceAlias(Bean.class, "name"));
    }
}
