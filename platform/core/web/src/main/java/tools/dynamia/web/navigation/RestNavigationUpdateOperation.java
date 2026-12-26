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
package tools.dynamia.web.navigation;

import java.util.Objects;
import org.springframework.beans.BeansException;
import org.springframework.beans.BeanWrapperImpl;
import tools.dynamia.domain.Reference;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.util.DomainUtils;
import tools.dynamia.commons.reflect.PropertyInfo;
import java.util.stream.Stream;
import java.util.function.Consumer;
import tools.dynamia.viewers.JsonViewDescriptorSerializer;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.StringPojoParser;
import tools.dynamia.commons.logger.AbstractLoggable;
import tools.dynamia.crud.ChildRecords;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.CrudRuleSet;
import tools.dynamia.crud.CrudTrees;
import tools.dynamia.navigation.PageNotFoundException;
import tools.dynamia.viewers.Field;
import tools.dynamia.viewers.JsonViewDescriptorDeserializer;
import tools.dynamia.viewers.ViewDescriptor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;


/**
 * Handles the <em>update</em> operation for the REST navigation API.
 *
 * <p>Applies a partial JSON patch to an existing entity: only the fields present in the
 * request body are updated; all other fields retain their current persisted values.
 * The entity is first loaded from the database, patched in memory, and then saved back
 * via {@link tools.dynamia.domain.services.CrudService#update}.</p>
 *
 * @author Mario A. Serrano Leones
 * @see RestNavigationContext
 */
public class RestNavigationUpdateOperation extends AbstractLoggable {

    private final RestNavigationContext ctx;

    /**
     * Constructs a new {@code RestNavigationUpdateOperation}.
     *
     * @param ctx the shared navigation context providing infrastructure dependencies
     */
    public RestNavigationUpdateOperation(RestNavigationContext ctx) {
        this.ctx = ctx;
    }

    /**
     * Updates the entity identified by {@code id} by applying the fields present in {@code jsonData}.
     *
     * <p>Processing steps:</p>
     * <ol>
     *   <li>Load the entity from the database; throw {@link PageNotFoundException} if absent.</li>
     *   <li>Parse the JSON body into a {@link JsonNode} tree.</li>
     *   <li>For each field present in both the JSON and the entity's {@link ViewDescriptor},
     *       invoke the corresponding setter via reflection.</li>
     *   <li>Persist the patched entity and return it as JSON.</li>
     * </ol>
     *
     * @param path     the navigation path resolving to a {@link CrudPage}
     * @param id       the entity identifier
     * @param jsonData the JSON object containing the fields to update
     * @param request  the current HTTP request (reserved for future use)
     * @return a {@code 200 OK} JSON response containing the updated entity
     * @throws PageNotFoundException if no entity with the given {@code id} exists
     */
    public ResponseEntity<String> update(String path, Long id, String jsonData, HttpServletRequest request) {
        CrudPage page = ctx.findCrudPage(path);
        ctx.verifyOperation(page, RestNavigationAuthorizer.Operation.UPDATE);
        Class entityClass = page.getEntityClass();

        final Object entity = ctx.findInScope(page, id);

        var rules = CrudRuleSet.of(entityClass, page);
        rules.checkEdit(entity);

        ViewDescriptor descriptor = RestNavigationContext.getJsonFormDescriptor(entityClass, true);
        ChildRecords children;
        try {
            var json = StringPojoParser.createJsonMapper().readTree(jsonData);
            children = json instanceof ObjectNode object ? ChildRecords.take(entityClass, descriptor, object) : null;
            String patch = children != null && !children.isEmpty() ? json.toString() : jsonData;
            applyPatch(descriptor, entity, patch, value -> ctx.verifyReference(page, value));
        } catch (JacksonException e) {
            log("Error updating entity", e);
            throw new ValidationError("Invalid JSON");
        }
        var crudService = ctx.getCrudService();
        String parentName = CrudTrees.parentName(entityClass);
        if (parentName != null) {
            crudService.executeWithinTransaction(() -> CrudTrees.verifyNoCycle(entityClass, entity, parentName, crudService));
        }
        Object updated;
        if (children == null || children.isEmpty()) {
            updated = rules.save(entity, crudService, () -> crudService.update(entity));
        } else {
            var access = new RestChildAccess(value -> ctx.verifyReference(page, value));
            crudService.executeWithinTransaction(() ->
                    children.save(entity, rules, crudService, () -> crudService.update(entity), access));
            // the written instance left its transaction: the response reads the children again
            updated = crudService.find(entityClass, id);
        }
        return RestNavigationContext.buildJsonResponse(descriptor, updated, "Updated Successfully");
    }
    /**
     * Writes on `entity` the fields of the JSON object that `descriptor` lists, converted to the type of each property.
     * Fields of the tenant, and secrets sent blank, are left as they are.
     *
     * @param verifyReference receives every entity the JSON points to, and fails to deny it
     */
    public static void applyPatch(ViewDescriptor descriptor, Object entity, String jsonData, Consumer<Object> verifyReference) {
        JsonNode node = StringPojoParser.createJsonMapper().readTree(jsonData);
        node.properties().forEach(entry -> {
            if (JsonViewDescriptorDeserializer.applyEmbedded(descriptor, entity, entry.getKey(), entry.getValue())) {
                return;
            }
            Field field = descriptor.getField(entry.getKey());
            if (field != null && !JsonViewDescriptorDeserializer.isTenantField(field.getName()) && !isReadOnly(field)
                    && !keepsSecret(field, entry.getValue())) {
                var info = field.getPropertyInfo();
                if (info == null) {
                    return; // a virtual field of the form, with no property to write
                }
                if (info.isCollection()) {
                    // one left as it was holds nothing the client chose, and reading a lazy one here would fail
                    if (JsonViewDescriptorDeserializer.applyCollectionPatch(entity, info, entry.getValue())) {
                        verifyReference.accept(ObjectOperations.invokeGetMethod(entity, info));
                    }
                    return;
                }
                var format = field.getParams().get("format");
                Object fieldValue = JsonViewDescriptorDeserializer.getNodeValue(info, entry.getValue(), format != null ? format.toString() : null);
                verifyReference.accept(fieldValue);
                verifyReference.accept(referencedEntity(entity, info, fieldValue));
                write(entity, info, fieldValue);
            }
        });
    }

    private static boolean isReadOnly(Field field) {
        var params = field.getParams();
        return Stream.of("readonly", "readOnly", "disabled").anyMatch(name -> "true".equals(String.valueOf(params.get(name))));
    }

    /**
     * The entity a plain id property annotated with {@link Reference} points to, so it can be verified like any other reference.
     * Returns null when there is nothing new to verify; an id that resolves to no entity fails.
     */
    private static Object referencedEntity(Object entity, PropertyInfo info, Object value) {
        var alias = referenceAlias(entity.getClass(), info.getName());
        if (alias == null || !(value instanceof Number id) || value.equals(ObjectOperations.invokeGetMethod(entity, info))) {
            return null;
        }
        var repository = DomainUtils.getEntityReferenceRepositoryByAlias(alias);
        if (repository == null) {
            return null;
        }
        try {
            Class<?> type = Class.forName(repository.getEntityClassName(), false, entity.getClass().getClassLoader());
            if (!DomainUtils.isEntity(type)) {
                return null;
            }
            Object found = DomainUtils.lookupCrudService().find(type, id.longValue());
            if (found == null) {
                throw new ValidationError("Invalid reference");
            }
            return found;
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Verifies the plain id references of an entity built from scratch. */
    static void verifyIdReferences(ViewDescriptor descriptor, Object entity, Consumer<Object> verifyReference) {
        var blank = ObjectOperations.newInstance(entity.getClass());
        descriptor.getFields().forEach(field -> {
            var info = field.getPropertyInfo();
            if (info != null && !info.isCollection() && referenceAlias(entity.getClass(), info.getName()) != null) {
                Object value = ObjectOperations.invokeGetMethod(entity, info);
                if (!Objects.equals(value, ObjectOperations.invokeGetMethod(blank, info))) {
                    verifyReference.accept(referencedEntity(blank, info, value));
                }
            }
        });
    }

    static String referenceAlias(Class<?> type, String property) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                var reference = current.getDeclaredField(property).getAnnotation(Reference.class);
                return reference != null ? reference.value() : null;
            } catch (NoSuchFieldException e) {
                // declared in a superclass
            }
        }
        return null;
    }

    /** Writes through the setter, as the screens do, so its side effects apply; a value it rejects is an error. */
    private static void write(Object entity, PropertyInfo info, Object value) {
        if (value == null && info.getType().isPrimitive()) {
            throw new ValidationError(info.getName() + " is required");
        }
        var wrapper = new BeanWrapperImpl(entity);
        if (!wrapper.isWritableProperty(info.getName())) {
            return;
        }
        try {
            wrapper.setPropertyValue(info.getName(), value);
        } catch (BeansException e) {
            var cause = e.getMostSpecificCause();
            throw new ValidationError(cause instanceof ValidationError ? cause.getMessage() : "Invalid value for " + info.getName());
        }
    }

    /**
     * A write-only field is never sent to the client, so a blank value in the patch means "not changed".
     */
    private static boolean keepsSecret(Field field, JsonNode value) {
        return JsonViewDescriptorSerializer.isWriteOnly(field) && (value.isNull() || "".equals(value.asString("")));
    }
}
