package tools.dynamia.web.navigation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.dynamia.commons.collect.PagedList;
import tools.dynamia.domain.query.DataPaginatorPagedListDataSource;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.util.QueryBuilder;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.Module;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The default order and the footer totals of a list: what the table descriptor declares, within what the list allows. */
class RestNavigationListTest {

    public static class Payment {
        private Long id;
        private String status;
        private BigDecimal total;
        private BigDecimal cost;
        private BigDecimal secret;
        private String reference;
        private transient BigDecimal balance;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public BigDecimal getTotal() { return total; }
        public void setTotal(BigDecimal total) { this.total = total; }
        public BigDecimal getCost() { return cost; }
        public void setCost(BigDecimal cost) { this.cost = cost; }
        public BigDecimal getSecret() { return secret; }
        public void setSecret(BigDecimal secret) { this.secret = secret; }
        public String getReference() { return reference; }
        public void setReference(String reference) { this.reference = reference; }
        public BigDecimal getBalance() { return balance; }
        public void setBalance(BigDecimal balance) { this.balance = balance; }
    }

    private final List<String> queries = new ArrayList<>();
    private boolean paged;
    private boolean declared = true;
    private DefaultViewDescriptor table;
    private RestNavigationContext context;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        var container = new SimpleObjectContainer();
        table = new DefaultViewDescriptor(Payment.class, "table", true);
        table.addParam("orderBy", "id desc, status");
        for (String name : List.of("total", "cost", "secret", "balance", "reference")) {
            table.getField(name).addParam("footer", Map.of("function", "sum"));
        }
        table.getField("cost").setVisible(false);
        table.getField("secret").addParam("writeOnly", true);
        container.addObject("factory", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ViewDescriptorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDescriptor" -> declared && "table".equals(args[args.length - 1]) ? table : null;
                    case "getDescriptor" -> "table".equals(args[args.length - 1]) ? table : null;
                    case "hashCode" -> 1;
                    case "equals" -> proxy == args[0];
                    default -> null;
                }));
        var data = new InMemoryCrudService() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> List<T> executeQuery(QueryBuilder queryBuilder) {
                String jpql = queryBuilder.toString();
                queries.add(jpql);
                var paginator = queryBuilder.getQueryParameters().getPaginator();
                if (paged && paginator != null) {
                    paginator.setTotalSize(3);
                    return (List<T>) new PagedList<>(new DataPaginatorPagedListDataSource<>(paginator, null, List.of(payment(1))) {
                        @Override
                        public List<Payment> loadActivePageData() {
                            return List.of(payment(paginator.getPage()));
                        }
                    });
                }
                return jpql.startsWith("select sum") ? (List<T>) List.of(new BigDecimal("1500")) : (List<T>) List.of(new Payment());
            }
        };
        container.addObject("crudService", data);
        Containers.get().installObjectContainer(container);

        var page = new CrudPage("payments", "Payments", Payment.class);
        var conditions = new QueryParameters();
        conditions.add("status", "open");
        page.addAttribute("queryParameters", conditions);
        var modules = new ModuleContainer();
        var module = new Module("store", "Store");
        module.addPage(page);
        modules.installModule(module);
        context = new RestNavigationContext(modules, data);
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private String read(String sort) {
        var request = new MockHttpServletRequest("GET", "/api/store/payments");
        if (sort != null) {
            request.setParameter("_sort", sort);
        }
        return new RestNavigationReadOperation(context).readAll("store/payments", request).getBody();
    }

    private static Payment payment(long id) {
        var payment = new Payment();
        payment.setId(id);
        return payment;
    }

    @Test
    void aPageOfAListLoadsItsOwnRecords() {
        paged = true;
        var request = new MockHttpServletRequest("GET", "/api/store/payments");
        request.setParameter("size", "1");
        request.setParameter("page", "2");
        var operation = new RestNavigationReadOperation(context);

        var listed = operation.readAll("store/payments", request).getBody().replaceAll("\\s", "");
        assertTrue(listed.contains("\"id\":2"), listed);
        assertTrue(listed.contains("\"page\":2"), listed);

        var found = operation.find("store/payments", "{\"page\":3,\"size\":1}", new MockHttpServletRequest()).getBody().replaceAll("\\s", "");
        assertTrue(found.contains("\"id\":3"), found);
        assertTrue(found.contains("\"page\":3"), found);
    }

    @Test
    void ordersByTheTableDescriptorUntilTheClientSorts() {
        read(null);
        assertTrue(queries.getFirst().toLowerCase().endsWith("order by e.id desc, e.status asc"), queries.getFirst());

        queries.clear();
        read("total");
        assertTrue(queries.getFirst().toLowerCase().endsWith("order by e.total asc"), queries.getFirst());

        // a field the list does not show is not a sort key, so the default order stays
        queries.clear();
        read("secret");
        assertTrue(queries.getFirst().toLowerCase().endsWith("order by e.id desc, e.status asc"), queries.getFirst());
    }

    @Test
    void withoutADeclaredOrderTheRecordsComeByTheirId() {
        table.getParams().remove("orderBy");
        read(null);
        assertTrue(queries.getFirst().toLowerCase().endsWith("order by e.id asc"), queries.getFirst());
    }

    @Test
    void anEntityWithoutDescriptorsIsFilteredAndSortedByItsGeneratedTable() {
        declared = false;
        new RestNavigationReadOperation(context).find("store/payments",
                "{\"filters\":[{\"field\":\"reference\",\"op\":\"like\",\"value\":\"x\"}]}", new MockHttpServletRequest());
        assertTrue(queries.getFirst().contains("e.reference like"), queries.getFirst());

        // a hidden column is not a sort key, declared or generated
        queries.clear();
        read("cost");
        assertFalse(queries.getFirst().contains("cost"), queries.getFirst());
    }

    @Test
    void totalsOnlyTheShownStoredNumbersOverTheSameRecordsAsTheList() {
        var body = read(null).replaceAll("\\s", "");

        var totals = queries.getLast();
        assertTrue(totals.startsWith("select sum(e.total) from"), totals);
        assertTrue(totals.contains("e.status like :status"), "the conditions of the page: " + totals);
        assertFalse(totals.contains("order by"), totals);
        assertEquals(2, queries.size());
        assertTrue(body.contains("\"totals\":{\"total\":1500}"), body);
    }

    @Test
    void aFilterOnTheFieldOfAPageConditionNarrowsItInsteadOfReplacingIt() {
        new RestNavigationReadOperation(context).find("store/payments",
                "{\"filters\":[{\"field\":\"status\",\"op\":\"eq\",\"value\":\"closed\"}]}", new MockHttpServletRequest());

        for (String jpql : queries) {
            assertTrue(jpql.contains("e.status like :status"), jpql);
            assertTrue(jpql.contains("e.status = :estatus"), jpql);
        }
        assertEquals(2, queries.size());
    }
}
