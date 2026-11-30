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
package tools.dynamia.domain.util;

import tools.dynamia.commons.BeanMap;
import tools.dynamia.domain.query.QueryConditions;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.services.CrudService;

import java.io.Serializable;
import java.util.*;

/**
 * Converts the rows of a CRUD list into entities. Without OSIV the rows of a table can be read-only
 * {@link BeanMap}s instead of entities; this loads all of them with a single {@code id in (...)} query
 * (chunked) and leaves rows that are already entities untouched.
 */
public final class EntityRows {

    private static final int CHUNK = 1000;

    private EntityRows() {
    }

    /**
     * @param rows entities and/or BeanMaps, may be null
     * @return the entities in the same order as the rows; rows whose entity no longer exists are dropped
     */
    @SuppressWarnings("unchecked")
    public static <T> List<T> toEntities(CrudService crudService, Class<T> type, Collection<?> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }

        List<Serializable> ids = new ArrayList<>();
        for (Object row : rows) {
            if (row instanceof BeanMap bm && bm.getId() != null) {
                ids.add((Serializable) bm.getId());
            }
        }

        Map<Serializable, T> loaded = new HashMap<>();
        for (int i = 0; i < ids.size(); i += CHUNK) {
            List<Serializable> chunk = ids.subList(i, Math.min(i + CHUNK, ids.size()));
            List<T> found = crudService.find(type, QueryParameters.with("id", QueryConditions.in(new ArrayList<Object>(chunk))));
            for (T entity : found) {
                loaded.put(DomainUtils.findEntityId(entity), entity);
            }
        }

        List<T> result = new ArrayList<>(rows.size());
        for (Object row : rows) {
            if (row instanceof BeanMap bm) {
                T entity = loaded.get((Serializable) bm.getId());
                if (entity != null) {
                    result.add(entity);
                }
            } else {
                result.add((T) row);
            }
        }
        return result;
    }

    /**
     * @return the ids of the rows, read from the BeanMap or the entity without loading anything
     */
    public static List<Long> ids(Collection<?> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream()
                .map(r -> r instanceof BeanMap bm ? (Long) bm.getId() : (Long) DomainUtils.findEntityId(r))
                .filter(Objects::nonNull)
                .toList();
    }
}
