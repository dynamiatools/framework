/*
 * Copyright (C) 2023 Dynamia Soluciones IT S.A.S - NIT 900302344-1
 * Colombia / South America
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package tools.dynamia.domain.jpa;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.dynamia.domain.query.BeanMapEntityMapper;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.domain.util.EntityRows;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = JpaTestConfig.class)
public class EntityRowsTest {

    @Autowired
    private CrudService crudService;
    @Autowired
    private PlatformTransactionManager txManager;
    private TransactionTemplate tx;

    @BeforeEach
    public void setUp() {
        tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(s -> {
            crudService.save(new MapperItem("alpha", null));
            crudService.save(new MapperItem("beta", null));
        });
    }

    @AfterEach
    public void tearDown() {
        tx.executeWithoutResult(s -> crudService.executeQuery("select i from MapperItem i").forEach(i -> crudService.delete(i)));
    }

    private List<?> mappedRows() {
        return crudService.find(MapperItem.class,
                new QueryParameters().orderBy("name").mapWith(new BeanMapEntityMapper("name")));
    }

    @Test
    public void loadsBeanMapRowsAsEntitiesKeepingOrder() {
        List<MapperItem> items = EntityRows.toEntities(crudService, MapperItem.class, mappedRows());

        assertEquals(List.of("alpha", "beta"), items.stream().map(MapperItem::getName).toList());
    }

    @Test
    public void entityRowsPassThrough() {
        List<MapperItem> entities = crudService.find(MapperItem.class, new QueryParameters().orderBy("name"));

        assertEquals(entities, EntityRows.toEntities(crudService, MapperItem.class, entities));
    }

    @Test
    public void nullAndEmptyGiveEmptyList() {
        assertTrue(EntityRows.toEntities(crudService, MapperItem.class, null).isEmpty());
        assertTrue(EntityRows.toEntities(crudService, MapperItem.class, List.of()).isEmpty());
        assertTrue(EntityRows.ids(null).isEmpty());
    }

    @Test
    public void idsReadBeanMapsAndEntities() {
        List<Long> fromMaps = EntityRows.ids(mappedRows());
        List<Long> fromEntities = EntityRows.ids(crudService.find(MapperItem.class, new QueryParameters().orderBy("name")));

        assertEquals(2, fromMaps.size());
        assertEquals(fromEntities, fromMaps);
    }
}
