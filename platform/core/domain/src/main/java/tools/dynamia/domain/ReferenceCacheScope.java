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
package tools.dynamia.domain;

/**
 * Separates what {@link DefaultEntityReferenceRepository} caches by whoever is allowed to see it. An application where the
 * same entity id reads differently depending on who asks (several tenants) registers an implementation as a bean, and a
 * reference cached in one scope is never served in another. With several beans every one of them counts.
 * <p>
 * Applications with Hibernate multi tenancy need none: the JPA module already scopes by the current tenant identifier.
 */
public interface ReferenceCacheScope {

    /**
     * @return the scope of the code running now, {@code null} or empty when it has none. A failure here means the scope
     * is unknown, and the cache is not used
     */
    String currentScope();
}
