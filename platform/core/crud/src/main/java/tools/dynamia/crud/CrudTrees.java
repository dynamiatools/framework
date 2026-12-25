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
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.domain.util.DomainUtils;
import tools.dynamia.integration.Containers;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.ViewDescriptorFactory;
import tools.dynamia.viewers.util.Viewers;

import java.io.Serializable;
import java.util.HashSet;
import java.util.Objects;

/**
 * Entities whose CRUD list is a tree ({@code dataSetView: tree} in their `crud` view descriptor), with no user interface.
 */
public final class CrudTrees {

    private CrudTrees() {
    }

    /** @return the property pointing to the parent record ({@code parentName}), or null when the CRUD is not a tree */
    public static String parentName(Class<?> entityClass) {
        var factory = Containers.get().findObject(ViewDescriptorFactory.class);
        ViewDescriptor descriptor = factory != null ? factory.findDescriptor(entityClass, "crud") : null;
        if (descriptor == null) {
            return null;
        }
        var params = descriptor.getParams();
        Object view = params.get("dataSetView") != null ? params.get("dataSetView") : params.get("dataSetViewType");
        if (view == null || !"tree".equalsIgnoreCase(view.toString())) {
            return null;
        }
        Object name = params.get(Viewers.PARAM_PARENT_NAME);
        return name == null || name.toString().isBlank() ? "parent" : name.toString();
    }

    /**
     * Refuses a parent that is the record itself or one of its descendants. Call it inside a transaction: it walks up the
     * stored ancestors.
     *
     * @param entity the record with its new parent already set
     * @throws ValidationError when the parent would make a cycle
     */
    public static void verifyNoCycle(Class<?> entityClass, Object entity, String parentName, CrudService crudService) {
        Serializable id = DomainUtils.findEntityId(entity);
        if (id == null) {
            return;
        }
        var seen = new HashSet<Serializable>();
        Object parent = ObjectOperations.invokeGetMethod(entity, parentName);
        while (parent != null) {
            Serializable parentId = DomainUtils.findEntityId(parent);
            if (Objects.equals(parentId, id)) {
                throw new ValidationError("A record cannot be placed under itself or under one of its children",
                        null, parentName, null);
            }
            if (parentId == null || !seen.add(parentId)) {
                return;
            }
            Object stored = crudService.find(entityClass, parentId);
            parent = stored != null ? ObjectOperations.invokeGetMethod(stored, parentName) : null;
        }
    }
}
