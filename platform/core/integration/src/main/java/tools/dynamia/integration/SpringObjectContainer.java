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
package tools.dynamia.integration;

import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import tools.dynamia.commons.LocaleProvider;
import tools.dynamia.commons.Messages;
import tools.dynamia.commons.TimeZoneProvider;
import tools.dynamia.commons.logger.LoggingService;
import tools.dynamia.commons.logger.SLF4JLoggingService;

import java.util.*;
import java.util.function.Predicate;

/**
 * Implementation of {@link ObjectContainer} for Spring-based applications.
 * This container uses the Spring {@link ApplicationContext} to retrieve beans.
 * It automatically registers itself with the {@link Containers} facade upon instantiation.
 *
 * @author Mario A. Serrano Leones
 */
@Component
public class SpringObjectContainer implements ObjectContainer, ApplicationContextAware {

    private final LoggingService logger = new SLF4JLoggingService(SpringObjectContainer.class, "Containers");

    /**
     * The app context.
     */
    private ApplicationContext appContext;

    /**
     * Creates a new SpringObjectContainer and automatically installs it into the Containers facade.
     */
    public SpringObjectContainer() {
        Containers.get().installObjectContainer(this);
    }

    /**
     * Returns the name of this container, which is "spring".
     *
     * @return the name "spring"
     */
    @Override
    public String getName() {
        return "spring";
    }

    /**
     * Retrieves a Spring bean by its name and type from the application context.
     *
     * @param <T> the type of the bean
     * @param name the name of the bean
     * @param type the class type of the bean
     * @return the bean instance
     * @throws org.springframework.beans.factory.NoSuchBeanDefinitionException if no bean is found with the given name
     * @throws org.springframework.beans.factory.BeanNotOfRequiredTypeException if the bean is not of the required type
     */
    @Override
    public <T> T getObject(String name, Class<T> type) {
        return appContext.getBean(name, type);
    }

    /**
     * Retrieves a Spring bean by its type from the application context.
     * If multiple beans of the same type exist, returns the first one found.
     * If no bean is found, returns null and logs a debug message.
     *
     * @param <T> the type of the bean
     * @param type the class type of the bean
     * @return the bean instance, or null if not found
     */
    @Override
    public <T> T getObject(Class<T> type) {
        T bean = null;
        try {
            bean = appContext.getBean(type);
        } catch (NoUniqueBeanDefinitionException e) {
            Optional<T> b = getObjects(type).stream().findFirst();
            if (b.isPresent()) {
                bean = b.get();
            }
        } catch (NoSuchBeanDefinitionException e) {
            if (logger.isDebugEnabled()) {
                logger.debug("No spring bean found with type: " + type);
            }
        }

        return bean;

    }

    /**
     * Retrieves all Spring beans of the specified type from the application context.
     *
     * @param <T> the type of the beans
     * @param type the class type of the beans
     * @return a list of all beans of the specified type
     */
    @Override
    public <T> List<T> getObjects(Class<T> type) {
        List<T> beans = new ArrayList<>();
        Map<String, T> map = appContext.getBeansOfType(type);
        if (!map.isEmpty()) {
            beans.addAll(map.values());
        }
        return beans;
    }

    @Override
    public <T> List<T> getObjects(Class<T> type, Predicate<Class<?>> classFilter) {
        List<T> beans = new ArrayList<>();
        for (String name : appContext.getBeanNamesForType(type)) {
            Class<?> beanType = appContext.getType(name);
            if (beanType != null && classFilter.test(ClassUtils.getUserClass(beanType))) {
                beans.add(appContext.getBean(name, type));
            }
        }
        return beans;
    }

    /**
     * Retrieves a Spring bean by its name from the application context.
     *
     * @param name the name of the bean
     * @return the bean instance
     * @throws org.springframework.beans.factory.NoSuchBeanDefinitionException if no bean is found with the given name
     */
    @Override
    public Object getObject(String name) {
        return appContext.getBean(name);
    }

    /**
     * Sets the Spring ApplicationContext and configures the Messages class with suppliers for LocaleProvider and TimeZoneProvider.
     *
     * @param applicationContext the Spring ApplicationContext
     */
    @Override
    public void setApplicationContext(ApplicationContext applicationContext) {
        this.appContext = applicationContext;

        Messages.setLocaleProvidersSupplier(() -> Containers.get().findObjects(LocaleProvider.class));
        Messages.setTimeZoneProviders(() -> Containers.get().findObjects(TimeZoneProvider.class));
    }
}
