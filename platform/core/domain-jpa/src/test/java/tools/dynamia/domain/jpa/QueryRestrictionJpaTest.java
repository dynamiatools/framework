package tools.dynamia.domain.jpa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.annotation.Transactional;
import tools.dynamia.domain.query.BooleanOp;
import tools.dynamia.domain.query.DataPaginator;
import tools.dynamia.domain.query.QueryConditions;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.services.CrudService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The restriction of the query parameters, run by Hibernate. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = JpaTestConfig.class)
public class QueryRestrictionJpaTest {

    @Autowired
    private CrudService crudService;

    @Test
    @Transactional
    public void restrictedQueriesAndCountsOnlySeeTheirRecords() {
        for (String name : List.of("restricted-a", "restricted-b", "restricted-c")) {
            crudService.save(new DummyEntity(name));
        }

        var params = new QueryParameters().setAutocreateSearcheableStrings(false);
        params.add("name", "restricted-a");
        params.add("type", QueryConditions.isNull(BooleanOp.OR));
        params.setRestriction(QueryParameters.with("name", "restricted-b").setAutocreateSearcheableStrings(false));
        params.paginate(new DataPaginator());

        List<DummyEntity> found = crudService.find(DummyEntity.class, params);

        assertEquals(1, found.size());
        assertEquals("restricted-b", found.getFirst().getName());
        assertEquals(1, params.getPaginator().getTotalSize());
    }
}
