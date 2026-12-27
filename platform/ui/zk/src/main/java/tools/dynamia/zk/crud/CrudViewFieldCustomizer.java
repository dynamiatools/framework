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
package tools.dynamia.zk.crud;

import tools.dynamia.integration.sterotypes.Provider;
import tools.dynamia.viewers.Field;
import tools.dynamia.viewers.FieldCustomizer;
import tools.dynamia.viewers.util.Viewers;

@Provider
public class CrudViewFieldCustomizer implements FieldCustomizer {

    @Override
    public void customize(String viewTypeName, Field field) {
        // Read before hiding: a field the descriptor declares hidden stays hidden in every client
        boolean tab = isFormTab(viewTypeName, field) && (field.isVisible() || field.isSubview());

        if (field.getComponentClass() == CrudView.class) {
            field.setVisible(false);
        } else if (field.isCollection() && !field.getParams().containsKey(Viewers.PARAM_INPLACE)) {
            field.setVisible(false);

        }

        if (tab) {
            field.setSubview(true);
        }
    }

    /**
     * The form grid of ZK does not draw a child list, {@link CrudView} shows it as a tab. The descriptor is also served
     * to other clients, which need to know the field is not really hidden.
     */
    private boolean isFormTab(String viewTypeName, Field field) {
        return ("form".equals(viewTypeName) || "json-form".equals(viewTypeName))
                && (field.getComponentClass() == CrudView.class || "crudview".equalsIgnoreCase(field.getComponent()))
                && field.isCollection()
                && !field.getParams().containsKey(Viewers.PARAM_INPLACE);
    }
}
