package tools.dynamia.viewers;

import org.junit.jupiter.api.Test;
import tools.dynamia.domain.ValidationError;

import java.time.LocalDate;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static tools.dynamia.viewers.ViewDescriptorBuilder.field;
import static tools.dynamia.viewers.ViewDescriptorBuilder.viewDescriptor;

class JsonViewWriteTest {

    public enum Contract {FIXED, OPEN}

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
