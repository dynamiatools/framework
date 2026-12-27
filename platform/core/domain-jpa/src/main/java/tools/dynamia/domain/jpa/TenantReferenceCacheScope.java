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

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.stereotype.Component;
import tools.dynamia.domain.ReferenceCacheScope;
import tools.dynamia.integration.Containers;

/**
 * Scopes the entity reference cache by the tenant Hibernate filters the data with: the application's
 * {@link CurrentTenantIdentifierResolver}. Without one there is a single scope.
 */
@Component
public class TenantReferenceCacheScope implements ReferenceCacheScope {

    @Override
    public String currentScope() {
        var resolver = Containers.get().findObject(CurrentTenantIdentifierResolver.class);
        return resolver == null ? null : String.valueOf(resolver.resolveCurrentTenantIdentifier());
    }
}
