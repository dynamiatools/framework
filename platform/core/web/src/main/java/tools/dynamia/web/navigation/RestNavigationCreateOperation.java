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

import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.StringPojoParser;
import tools.dynamia.crud.ChildRecords;
import tools.dynamia.domain.ValidationError;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.concurrent.atomic.AtomicReference;
import tools.dynamia.domain.util.DomainUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.crud.CrudRuleSet;
import tools.dynamia.crud.CrudTrees;
import tools.dynamia.viewers.JsonView;
import tools.dynamia.viewers.ViewDescriptor;

/**
 * Handles the <em>create</em> operation for the REST navigation API.
 *
 * <p>Accepts a JSON body, parses it into a new entity instance using the entity's
 * registered {@link ViewDescriptor}, persists it via {@link tools.dynamia.domain.services.CrudService},
 * and returns the persisted entity as a JSON response.</p>
 *
 * @author Mario A. Serrano Leones
 * @see RestNavigationContext
 */
public class RestNavigationCreateOperation {

    private final RestNavigationContext ctx;

    /**
     * Constructs a new {@code RestNavigationCreateOperation}.
     *
     * @param ctx the shared navigation context providing infrastructure dependencies
     */
    public RestNavigationCreateOperation(RestNavigationContext ctx) {
        this.ctx = ctx;
    }

    /**
     * Creates a new entity by parsing the supplied JSON payload and persisting it.
     *
     * <p>The entity class and its {@link ViewDescriptor} are resolved from the {@link CrudPage}
     * associated with {@code path}. If no descriptor exists, one is auto-generated from the
     * entity's {@code form} view definition.</p>
     *
     * @param path     the navigation path resolving to a {@link CrudPage}
     * @param jsonData the JSON representation of the new entity
     * @param request  the current HTTP request (reserved for future use)
     * @return a {@code 200 OK} JSON response containing the newly persisted entity
     */
    public ResponseEntity<String> create(String path, String jsonData, HttpServletRequest request) {
        CrudPage page = ctx.findCrudPage(path);
        ctx.verifyOperation(page, RestNavigationAuthorizer.Operation.CREATE);
        Class entityClass = page.getEntityClass();

        ViewDescriptor descriptor = RestNavigationContext.getJsonFormDescriptor(entityClass, true);
        JsonView jsonView = new JsonView(descriptor);
        JsonNode json;
        try {
            json = StringPojoParser.createJsonMapper().readTree(jsonData);
        } catch (JacksonException e) {
            throw new ValidationError("Invalid JSON");
        }
        var children = json instanceof ObjectNode object ? ChildRecords.take(entityClass, descriptor, object) : null;
        boolean withChildren = children != null && !children.isEmpty();
        jsonView.parse(withChildren ? json.toString() : jsonData);
        Object value = jsonView.getValue();
        RestNavigationUpdateOperation.verifyIdReferences(descriptor, value, reference -> ctx.verifyReference(page, reference));
        descriptor.getFields().forEach(field -> {
            var info = field.getPropertyInfo();
            if (info != null && (info.isCollection() || DomainUtils.isEntity(info.getType()))) {
                ctx.verifyReference(page, ObjectOperations.invokeGetMethod(value, info));
            }
        });
        var rules = CrudRuleSet.of(entityClass, page);
        rules.applyNew(value, name -> json.has(name) || json.propertyNames().stream().anyMatch(key -> key.startsWith(name + ".")));
        String parentId = request != null ? request.getParameter("parent") : null;
        if (parentId != null && !parentId.isBlank()) {
            setParent(page, value, parentId);
        }
        var crudService = ctx.getCrudService();
        Object newEntity;
        if (!withChildren) {
            newEntity = rules.save(value, crudService, () -> crudService.create(value));
        } else {
            var access = new RestChildAccess(reference -> ctx.verifyReference(page, reference));
            var stored = new AtomicReference<Object>();
            crudService.executeWithinTransaction(() ->
                    stored.set(children.save(value, rules, crudService, () -> crudService.create(value), access)));
            // the written instance left its transaction: the response reads the children again
            var id = DomainUtils.findEntityId(stored.get());
            newEntity = id != null ? crudService.find(entityClass, id) : stored.get();
        }

        return RestNavigationContext.buildJsonResponse(descriptor, newEntity, "Created Successfully");
    }

    /** A new record of a tree goes under a record the user can reach, whatever parent the body says. */
    private void setParent(CrudPage page, Object value, String parentId) {
        String parentName = CrudTrees.parentName(page.getEntityClass());
        if (parentName == null) {
            throw new ValidationError("This list is not a tree");
        }
        long id;
        try {
            id = Long.parseLong(parentId);
        } catch (NumberFormatException e) {
            throw new ValidationError("Invalid parent");
        }
        Object parent = ctx.findInScope(page, id);
        ctx.verifyReference(page, parent);
        ObjectOperations.invokeSetMethod(value, parentName, parent);
    }
}

