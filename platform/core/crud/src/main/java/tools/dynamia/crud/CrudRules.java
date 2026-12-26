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

import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.QueryParameters;

import java.util.function.Supplier;

/**
 * Business rules of the CRUD of an entity, with no user interface. Register implementations as beans: the ZK CRUD
 * controller, the REST navigation API and the headless actions all apply them. A rule of a class also applies to its
 * subclasses.
 * <pre>{@code
 * @Component
 * public class InvoiceRules implements CrudRules<Invoice> {
 *     public Class<Invoice> getEntityClass() {
 *         return Invoice.class;
 *     }
 *
 *     public void onQuery(QueryParameters params) {
 *         params.add("branch", Branches.current());
 *     }
 *
 *     public void checkDelete(Invoice invoice) {
 *         if (invoice.isPaid()) {
 *             throw new ValidationError("A paid invoice cannot be deleted");
 *         }
 *     }
 * }
 * }</pre>
 *
 * @param <E> entity type
 */
public interface CrudRules<E> {

    /** @return the entity these rules are for */
    Class<E> getEntityClass();

    /**
     * Narrows the rules to some pages of the entity. It is only asked when the page is known: a request or screen with no
     * page gets every rule of the entity.
     */
    default boolean appliesTo(CrudPage page) {
        return true;
    }

    /** Lower runs first. */
    default int getOrder() {
        return 0;
    }

    /**
     * Conditions every record shown, or reached by id, must meet. They are added with AND around the query, so filters of
     * the client or the screen cannot widen them. Strings are compared by equality.
     *
     * @param params empty conditions to fill, shared by all the rules of the entity
     */
    default void onQuery(QueryParameters params) {
    }

    /**
     * Sets the filters the list of the page starts with (field name to value), as `beforeQuery` of a ZK controller does.
     * They are initial values the user can change or clear, not a limit: that is {@link #onQuery}. Only visible fields of
     * the table view take effect, with a text, number, boolean, enum or date value.
     */
    default void onFilters(java.util.Map<String, Object> filters) {
    }

    /**
     * Sets the choices of the fields that need them from the server (field name to options), as a ZK
     * `componentCustomizer` does for a combobox or a multipickerbox. It only fills the form: validate the chosen value in
     * {@link #beforeSave}.
     */
    default void onOptions(java.util.Map<String, java.util.List<FieldOption>> options) {
    }

    /** Sets the values a new record starts with. */
    default void onNew(E entity) {
    }

    /**
     * @param entity the record as it is stored, before the changes
     * @throws ValidationError with the message for the user when it cannot be edited
     */
    default void checkEdit(E entity) {
    }

    /**
     * @param entity the record as it is stored
     * @throws ValidationError with the message for the user when it cannot be deleted
     */
    default void checkDelete(E entity) {
    }

    /**
     * Runs in the transaction of the save, before it.
     *
     * @throws ValidationError to cancel the save
     */
    default void beforeSave(E entity) {
    }

    /**
     * Wraps the write of a create or update, between {@link #beforeSave} and {@link #afterSave} and in their transaction.
     * Rules chain by order, the first one outermost. A rule that does not call {@code next} saves through its own service.
     *
     * @param next the rest of the chain, ending in the usual write
     * @return the stored entity, never null
     */
    default E write(E entity, Supplier<E> next) {
        return next.get();
    }

    /**
     * Runs in the transaction of the save, after it: an exception rolls it back.
     */
    default void afterSave(E entity) {
    }
}
