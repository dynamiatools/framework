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
package tools.dynamia.crud;

import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.reflect.AccessMode;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.integration.Containers;
import tools.dynamia.navigation.Page;

import java.io.Serializable;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The {@link CrudRules} of an entity on a page, in order: the single place every CRUD entry point applies them from. With no
 * rules every method does nothing but what was asked.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public final class CrudRuleSet {

    private final Class<?> entityClass;
    private final List<CrudRules> rules;

    private CrudRuleSet(Class<?> entityClass, List<CrudRules> rules) {
        this.entityClass = entityClass;
        this.rules = rules;
    }

    /**
     * @param page the page in use, or null when unknown; a page of another entity counts as unknown
     */
    public static CrudRuleSet of(Class<?> entityClass, Page page) {
        var beans = entityClass != null ? Containers.get().findObjects(CrudRules.class) : null;
        CrudPage crudPage = page instanceof CrudPage crud && crud.getEntityClass() == entityClass ? crud : null;
        List<CrudRules> found = beans == null ? List.of() : beans.stream()
                .map(bean -> (CrudRules) bean)
                .filter(r -> r.getEntityClass().isAssignableFrom(entityClass))
                .filter(r -> crudPage == null || r.appliesTo(crudPage))
                .sorted(Comparator.comparingInt(CrudRules::getOrder))
                .toList();
        return new CrudRuleSet(entityClass, found);
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    /**
     * @return the conditions of {@link CrudRules#onQuery}, or null when there are none
     */
    public QueryParameters restriction() {
        if (rules.isEmpty()) {
            return null;
        }
        var params = new QueryParameters().setAutocreateSearcheableStrings(false);
        params.setType(entityClass);
        rules.forEach(r -> r.onQuery(params));
        return params.isEmpty() && params.getGroups().isEmpty() ? null : params;
    }

    /** Restricts a query, replacing the restriction it had. Does nothing without rules. */
    public void restrict(QueryParameters params) {
        if (!rules.isEmpty()) {
            params.setRestriction(restriction());
        }
    }

    /**
     * @return whether the record of the id meets the {@link CrudRules#onQuery} conditions
     */
    public boolean isInScope(Serializable id, CrudService crudService) {
        var restriction = restriction();
        if (restriction == null) {
            return true;
        }
        var params = QueryParameters.with("id", id).setAutocreateSearcheableStrings(false);
        params.setRestriction(restriction);
        return !crudService.find(entityClass, params).isEmpty();
    }

    /** @return the filters of {@link CrudRules#onFilters} */
    public Map<String, Object> filters() {
        var filters = new LinkedHashMap<String, Object>();
        rules.forEach(r -> r.onFilters(filters));
        return filters;
    }

    /** @return the choices of {@link CrudRules#onOptions} */
    public Map<String, List<FieldOption>> options() {
        var options = new LinkedHashMap<String, List<FieldOption>>();
        rules.forEach(r -> r.onOptions(options));
        return options;
    }

    public void onNew(Object entity) {
        rules.forEach(r -> r.onNew(entity));
    }

    /**
     * {@link #onNew} for a record a client already filled: only the values the rules set on properties the client did not
     * send are copied to it.
     *
     * @param sent whether the client sent the property
     */
    public void applyNew(Object value, Predicate<String> sent) {
        if (rules.isEmpty()) {
            return;
        }
        Object untouched = ObjectOperations.newInstance(value.getClass());
        Object defaults = ObjectOperations.newInstance(value.getClass());
        onNew(defaults);
        for (var property : ObjectOperations.getPropertiesInfo(value.getClass())) {
            if (sent.test(property.getName()) || property.getAccessMode() != AccessMode.READ_WRITE) {
                continue;
            }
            Object initial = ObjectOperations.invokeGetMethod(untouched, property);
            Object chosen = ObjectOperations.invokeGetMethod(defaults, property);
            if (!java.util.Objects.equals(initial, chosen)) {
                ObjectOperations.invokeSetMethod(value, property, chosen);
            }
        }
    }

    public void checkEdit(Object entity) {
        rules.forEach(r -> r.checkEdit(entity));
    }

    public void checkDelete(Object entity) {
        rules.forEach(r -> r.checkDelete(entity));
    }

    public void beforeSave(Object entity) {
        rules.forEach(r -> r.beforeSave(entity));
    }

    public void afterSave(Object entity) {
        rules.forEach(r -> r.afterSave(entity));
    }

    /**
     * The write alone: {@code writer} wrapped by {@link CrudRules#write}, in the transaction of the caller.
     *
     * @return the stored entity
     * @throws IllegalStateException when a rule returns null
     */
    public <T> T write(Object entity, Supplier<T> writer) {
        if (rules.isEmpty()) {
            return writer.get();
        }
        Supplier<Object> chain = () -> {
            Object stored = writer.get();
            return stored != null ? stored : entity;
        };
        for (int i = rules.size() - 1; i >= 0; i--) {
            var rule = rules.get(i);
            var next = chain;
            chain = () -> {
                Object stored = rule.write(entity, next);
                if (stored == null) {
                    throw new IllegalStateException(rule.getClass().getName() + ".write returned null: it must return the stored entity");
                }
                return stored;
            };
        }
        return (T) chain.get();
    }

    /**
     * Saves: {@link #beforeSave}, {@link #write} and {@link #afterSave} in one transaction.
     *
     * @return the stored entity
     */
    public <T> T save(Object entity, CrudService crudService, Supplier<T> writer) {
        if (rules.isEmpty()) {
            return writer.get();
        }
        var saved = new AtomicReference<T>();
        crudService.executeWithinTransaction(() -> {
            beforeSave(entity);
            saved.set(write(entity, writer));
            afterSave(saved.get());
        });
        return saved.get();
    }
}
