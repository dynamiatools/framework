package tools.dynamia.domain.util;

import org.junit.jupiter.api.Test;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.domain.query.AbstractQuery;
import tools.dynamia.domain.query.BooleanOp;
import tools.dynamia.domain.query.QueryConditions;
import tools.dynamia.domain.query.QueryParameters;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QueryRestrictionTest {

    private static Map<String, Object> bound(QueryParameters params) {
        var values = new HashMap<String, Object>();
        params.applyTo(new AbstractQuery<>(values) {
            @Override
            public AbstractQuery<?> setParameter(String name, Object value) {
                values.put(name, value);
                return this;
            }

            @Override
            public void setHint(String name, Object value) {
                // no hints here
            }
        });
        return values;
    }

    @Test
    void theRestrictionWrapsEveryOtherConditionAndKeepsItsOwnParameters() {
        var params = new QueryParameters().setAutocreateSearcheableStrings(false);
        params.add("branch", "client");
        params.add("title", QueryConditions.eq("x", BooleanOp.OR));
        params.setRestriction(QueryParameters.with("branch", "mine").setAutocreateSearcheableStrings(false));

        var query = QueryBuilder.select().from(QueryRestrictionTest.class, "e").where(params);

        var text = query.toString();
        assertEquals("where (e.branch = :branch or e.title = :title) and (e.branch = :restriction_branch)",
                text.substring(text.indexOf("where")));
        assertEquals("client", bound(params).get("branch"));
        assertEquals("mine", bound(params).get("restriction_branch"));
        assertEquals(text.substring(text.indexOf("where")),
                query.createProjection("count", "id").substring(query.createProjection("count", "id").indexOf("where")));
    }

    @Test
    void aRestrictionAloneIsTheWhereClauseAndCopiesKeepIt() {
        var params = new QueryParameters();
        params.setRestriction(QueryParameters.with("branch", QueryConditions.isNotNull()));

        var copy = params.clone();

        var text = QueryBuilder.fromParameters(QueryRestrictionTest.class, "t", copy).toString();
        assertEquals("where (t.branch is not null)", text.substring(text.indexOf("where")));
        var other = new QueryParameters();
        other.putAll(params);
        assertEquals(params.getRestriction(), other.getRestriction());
    }

    public static class Row {
        private final String branch;

        public Row(String branch) {
            this.branch = branch;
        }

        public String getBranch() {
            return branch;
        }
    }

    @Test
    void theInMemoryServiceHonoursTheRestriction() {
        var crud = new InMemoryCrudService();
        var mine = new Row("mine");
        crud.getEntities(Row.class).addAll(List.of(mine, new Row("other")));
        var params = new QueryParameters();
        params.setRestriction(QueryParameters.with("branch", "mine"));

        assertEquals(List.of(mine), crud.find(Row.class, params));
    }
}
