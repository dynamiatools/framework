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

package tools.dynamia.viewers;


import tools.dynamia.domain.ValidationError;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

@SuppressWarnings("unchecked")
public class JsonView<T> implements View<T> {


    private T value;
    private View parentView;
    private ViewDescriptor viewDescriptor;
    private JsonMapper mapper;

    public JsonView() {

    }


    public JsonView(T value, ViewDescriptor viewDescriptor) {
        this.value = value;
        this.viewDescriptor = viewDescriptor;
    }

    public JsonView(ViewDescriptor viewDescriptor) {
        this(null, viewDescriptor);
    }

    @Override
    public T getValue() {
        return value;
    }

    @Override
    public void setValue(T value) {
        this.value = value;
    }

    @Override
    public View getParentView() {
        return parentView;
    }

    @Override
    public void setParentView(View parentView) {
        this.parentView = parentView;
    }

    @Override
    public ViewDescriptor getViewDescriptor() {
        return viewDescriptor;
    }

    @Override
    public void setViewDescriptor(ViewDescriptor viewDescriptor) {
        this.viewDescriptor = viewDescriptor;
    }

    public String renderJson() {

        try {
            var mapper = getJsonMapper();
            return mapper.writeValueAsString(value);
        } catch (JacksonException e) {
            throw new ViewRendererException("Exception rendering json view of " + value + " with descriptor " + viewDescriptor, e);
        }
    }

    @SuppressWarnings("unchecked")
    public void parse(String json) {
        if (viewDescriptor.getBeanClass() == null) {
            throw new ViewRendererException("Cannot parse json to object. Bean class is null in view descriptor");
        }
        try {
            //noinspection unchecked
            value = (T) getJsonMapper().readValue(json, viewDescriptor.getBeanClass());
        } catch (JacksonException e) {
            for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
                if (cause instanceof ValidationError validationError) {
                    throw validationError;
                }
            }
            throw new ViewRendererException("Error parsing json to object", e);
        }

    }

    private JsonMapper getJsonMapper() {
        if (mapper == null) {
            SimpleModule module = new SimpleModule();
            module.addSerializer(viewDescriptor.getBeanClass(), new JsonViewDescriptorSerializer(viewDescriptor));
            module.addDeserializer((Class) viewDescriptor.getBeanClass(), new JsonViewDescriptorDeserializer(viewDescriptor));

            mapper = JsonMapper.builder()
                    .enable(SerializationFeature.INDENT_OUTPUT)
                    .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                    .addModule(module)
                    .build();


        }
        return mapper;
    }
}
