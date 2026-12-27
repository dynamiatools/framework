package tools.dynamia.viewers;

import org.junit.jupiter.api.Test;
import tools.dynamia.domain.DefaultEntityReferenceRepository;
import tools.dynamia.domain.EntityReference;
import tools.dynamia.domain.Reference;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;

import java.time.LocalDate;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static tools.dynamia.viewers.ViewDescriptorBuilder.field;
import static tools.dynamia.viewers.ViewDescriptorBuilder.viewDescriptor;

class JsonViewWriteTest {

    public enum Contract {
        FIXED, OPEN;

        // A label different from the name, as many enums of an application have
        @Override
        public String toString() {
            return "Contract " + name().toLowerCase();
        }
    }

    public static class Employee {
        private LocalDate birthDate;
        private Date entryDate;
        private Contract contract;
        private Long accountId;
        private String secret;

        public LocalDate getBirthDate() { return birthDate; }
        public void setBirthDate(LocalDate birthDate) { this.birthDate = birthDate; }
        public Date getEntryDate() { return entryDate; }
        public void setEntryDate(Date entryDate) { this.entryDate = entryDate; }
        public Contract getContract() { return contract; }
        public void setContract(Contract contract) { this.contract = contract; }
        public Long getAccountId() { return accountId; }
        public void setAccountId(Long accountId) { this.accountId = accountId; }
        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
    }

    public static class Order {
        @Reference("users")
        private Long sellerId = 5L;

        public Long getSellerId() { return sellerId; }
        public void setSellerId(Long sellerId) { this.sellerId = sellerId; }
    }

    @Test
    void aReferenceIsWrittenAsAnObjectAndReadBack() {
        var container = new SimpleObjectContainer();
        container.addObject("users", new UserReferences());
        Containers.get().installObjectContainer(container);
        try {
            var orders = viewDescriptor("form", Order.class).autofields(false).fields(field("sellerId")).build();
            var json = new JsonView<>(new Order(), orders).renderJson();

            assertTrue(json.contains("Ana"), json);
            var view = new JsonView<Order>(orders);
            view.parse(json);
            assertEquals(5L, view.getValue().getSellerId());
        } finally {
            Containers.get().removeAllContainers();
        }
    }

    private static class UserReferences extends DefaultEntityReferenceRepository<Long> {
        UserReferences() {
            super(Object.class);
        }

        @Override
        public String getAlias() {
            return "users";
        }

        @Override
        public EntityReference<Long> load(Long id) {
            return new EntityReference<>(id, "User", "Ana");
        }
    }

    private static ViewDescriptor descriptor() {
        return viewDescriptor("form", Employee.class)
                .autofields(false)
                .fields(field("birthDate"), field("entryDate"), field("contract"), field("accountId"),
                        field("secret").params("writeOnly", true))
                .build();
    }

    private static Employee parse(String json) {
        var view = new JsonView<Employee>(descriptor());
        view.parse(json);
        return view.getValue();
    }

    public static class Line extends tools.dynamia.domain.AbstractEntity<Long> {
        private Long id;

        @Override
        public Long getId() { return id; }
        @Override
        public void setId(Long id) { this.id = id; }
    }

    public static class Catalog {
        private Long id;
        private boolean active = true;
        private java.util.List<Line> lines; // no initial value

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public boolean isActive() { return active; }
        public void setActive(boolean active) { this.active = active; }
        public java.util.List<Line> getLines() { return lines; }
        public void setLines(java.util.List<Line> lines) { this.lines = lines; }
    }

    @Test
    void aNewRecordWithAnUnsetEntityCollectionKeepsItsDefaultsAndAnExplicitFalse() {
        var container = new SimpleObjectContainer();
        // Line is an entity: an unreadable collection of them is looked up in the database
        container.addObject("entities", java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{tools.dynamia.domain.EntityUtilsProvider.class},
                (proxy, method, args) -> method.getName().equals("isEntity") ? (Object) (args[0] == Line.class)
                        : method.getReturnType() == boolean.class ? false : null));
        Containers.get().installObjectContainer(container);
        String json;
        var catalog = viewDescriptor("form", Catalog.class).autofields(false).fields(field("active"), field("lines")).build();
        try {
            json = new JsonView<>(new Catalog(), catalog).renderJson();
        } finally {
            Containers.get().removeAllContainers();
        }

        assertTrue(json.replace(" ", "").contains("\"active\":true"), json);
        assertFalse(json.contains("lines"), json);
        var view = new JsonView<Catalog>(catalog);
        view.parse("{\"active\":false}");
        assertFalse(view.getValue().isActive());
    }

    public static class Bank extends tools.dynamia.domain.AbstractEntity<Long> {
        @Override
        public Long getId() { return 7L; }
        @Override
        public void setId(Long id) { }
        public String getCity() { return "Cali"; }
        @Override
        public String toString() { return "First Bank"; }
    }

    public static class Account {
        public Bank getBank() { return new Bank(); }
        public String getNumber() { return "123"; }
    }

    public static class Payment {
        private Account account = new Account();
        public Account getAccount() { return account; }
        public void setAccount(Account account) { this.account = account; }
    }

    @Test
    void aReferenceAndADeepValueReachedByPathAreWritten() {
        var container = new SimpleObjectContainer();
        container.addObject("entities", java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{tools.dynamia.domain.EntityUtilsProvider.class},
                (proxy, method, args) -> method.getName().equals("isEntity") ? (Object) (args[0] instanceof Bank || args[0] == Bank.class)
                        : method.getReturnType() == boolean.class ? false : null));
        Containers.get().installObjectContainer(container);
        try {
            var payments = viewDescriptor("table", Payment.class).autofields(false)
                    .fields(field("account.bank"), field("account.number")).build();
            var json = new JsonView<>(new Payment(), payments).renderJson();
            assertTrue(json.contains("First Bank"), json);
            assertTrue(json.contains("123"), json);

            var cities = viewDescriptor("table", Payment.class).autofields(false).fields(field("account.bank.city")).build();
            json = new JsonView<>(new Payment(), cities).renderJson();
            assertTrue(json.contains("Cali"), json);
            var empty = new Payment();
            empty.setAccount(null);
            assertFalse(new JsonView<>(empty, cities).renderJson().contains("Cali"));
        } finally {
            Containers.get().removeAllContainers();
        }
    }

    @Test
    void datesAndEnumsSurviveARoundTrip() {
        var original = parse("{\"birthDate\":\"1990-05-17\",\"entryDate\":\"2024-02-01T08:30:00\",\"contract\":\"OPEN\"}");
        var copy = parse(new JsonView<>(original, descriptor()).renderJson());

        assertEquals(LocalDate.of(1990, 5, 17), copy.getBirthDate());
        assertEquals(original.getEntryDate(), copy.getEntryDate());
        assertEquals(Contract.OPEN, copy.getContract());
    }

    @Test
    void anUnreadableValueFailsInsteadOfClearingTheProperty() {
        assertThrows(ValidationError.class, () -> parse("{\"contract\":\"NOPE\"}"));
        assertThrows(ValidationError.class, () -> parse("{\"birthDate\":\"17/05/1990\"}"));
    }

    @Test
    void secretsAreNeverSerializedAndTheAccountIsNeverRead() {
        var employee = parse("{\"secret\":\"1234\",\"accountId\":99}");

        assertEquals("1234", employee.getSecret());
        assertEquals(null, employee.getAccountId());
        assertFalse(new JsonView<>(employee, descriptor()).renderJson().contains("1234"));
    }
}
