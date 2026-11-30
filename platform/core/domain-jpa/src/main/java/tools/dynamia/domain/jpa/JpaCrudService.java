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

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.NoTransactionException;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionCallbackWithoutResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.dynamia.commons.*;
import tools.dynamia.commons.collect.PagedList;
import tools.dynamia.commons.collect.PagedListDataSource;
import tools.dynamia.commons.logger.LoggingService;
import tools.dynamia.commons.logger.SLF4JLoggingService;
import tools.dynamia.commons.reflect.PropertyInfo;
import tools.dynamia.domain.AbstractEntity;
import tools.dynamia.domain.LoadPlan;
import tools.dynamia.domain.OrderBy;
import tools.dynamia.domain.jdbc.QueryInterruptedException;
import tools.dynamia.domain.query.*;
import tools.dynamia.domain.services.ValidatorService;
import tools.dynamia.domain.services.impl.AbstractCrudService;
import tools.dynamia.domain.util.CrudServiceListener;
import tools.dynamia.domain.util.QueryBuilder;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.sterotypes.Service;
import tools.dynamia.io.converters.Converters;

import java.io.Serializable;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static tools.dynamia.domain.jpa.JpaUtils.wrap;
import static tools.dynamia.domain.query.QueryConditions.eq;
import static tools.dynamia.domain.query.QueryParameters.with;
import static tools.dynamia.domain.util.QueryBuilder.select;

/**
 * CrudService implementation.
 *
 * @author Ing. Mario Alejandro Serrano Leones
 * @since 1.0
 */
@SuppressWarnings({"unchecked", "rawtypes"})
@Service("jpaCrudService")
public class JpaCrudService extends AbstractCrudService {

    public static final String HINT_FETCH_GRAPH = "jakarta.persistence.fetchgraph";
    public static final String HINT_LOAD_GRAPH = "jakarta.persistence.loadgraph";
    /**
     * The em.
     */
    @PersistenceContext
    private EntityManager em;

    private final ValidatorService validatorService;

    private boolean fullyLoadEntities = false;

    /**
     * Which associations are initialized when an entity leaves the persistence context. Bound to
     * {@code dynamia.crud.load-collections}: {@code none} (nothing, unless a plan is requested explicitly),
     * {@code annotated} (the default: the plan declared with {@link tools.dynamia.domain.InitializeOnLoad}) or
     * {@code all} (also every to-many association of the entity, see {@link #loadDepth}).
     */
    @Value("${dynamia.crud.load-collections:annotated}")
    private String loadCollectionsMode = "annotated";

    /**
     * Nesting level used by the {@code all} mode. Bound to {@code dynamia.crud.load-depth}.
     */
    @Value("${dynamia.crud.load-depth:1}")
    private int loadDepth = 1;

    public JpaCrudService(ValidatorService validatorService) {
        this.validatorService = validatorService;
    }

    /**
     * The logger.
     */
    private final LoggingService logger = new SLF4JLoggingService(JpaCrudService.class);

    /**
     * Inits the.
     */
    @PostConstruct
    private void init() {
        logger.info("JpaCrudService started");
        logger.info(" ValidatorService: " + validatorService);
        logger.info(" EntityManager: " + em);
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#getId(java.lang.Class,
     * QueryParameters)
     */
    @Override
    public Serializable getId(Class entityClass, QueryParameters params) {
        if (params == null) {
            throw new NullPointerException("QueryParameters are required to find entityClass id");
        }
        String queryText = select(entityClass, "e", "id").where(params).toString();
        Query query = em.createQuery(queryText);
        query.setMaxResults(1);
        params.applyTo(wrap(query));

        return (Serializable) query.getSingleResult();

    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#save(java.lang.
     * Object, java.io.Serializable)
     */
    @Override
    @Transactional
    public <T> T save(T t, Serializable id) {
        return super.save(t, id);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#save(java.lang.
     * Object)
     */
    @Override
    @Transactional
    public <T> T save(T t) {
        if (t instanceof AbstractEntity) {
            return super.save(t);
        } else {
            Serializable id = JpaUtils.getJPAIdValue(t);
            return save(t, id);
        }
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#create(java.lang.Object)
     */
    @Override
    @Transactional
    public <T> T create(T t) {
        fireListeners(t, EventType.BEFORE_CREATE);
        validate(t);
        this.em.persist(t);
        fireListeners(t, EventType.AFTER_CREATE);
        return t;
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#find(java.lang.
     * Class, java.io.Serializable)
     */
    @Override
    @Transactional
    public <T> T find(Class<T> type, final Serializable id) {
        var entity = findById(type, id);
        if (entity != null && isFullyLoadEntities()) {
            entity = JpaUtils.initializeEntity(entity);
        }

        // find keeps the "outermost call" rule: only load, reload and findSingle initialize inside a caller transaction
        return leavesPersistenceContext() ? applyLoadPlan(entity, LoadPlan.EMPTY) : entity;
    }

    private <T> T findById(Class<T> type, Serializable id) {
        if (id == null) {
            return null;
        }

        Object targetId = JpaUtils.checkIdType(type, id);
        if (targetId == null) return null;
        return em.find(type, targetId);
    }

    @Override
    @Transactional
    public <T> T load(Class<T> type, Serializable id) {
        return load(type, id, LoadPlan.EMPTY);
    }

    @Override
    @Transactional
    public <T> T load(Class<T> type, Serializable id, LoadPlan plan) {
        if (id == null || type == null) {
            return null;
        }

        var entity = JpaUtils.initializeEntity(findById(type, id));
        return applyLoadPlan(entity, plan);
    }

    // Declared here (not only as interface defaults) so the call goes through the transactional proxy.
    @Override
    @Transactional
    public <T> T load(Class<T> type, Serializable id, String... paths) {
        return load(type, id, LoadPlan.of(paths));
    }

    /**
     * Initializes the associations of the load plan: the one declared with {@code @InitializeOnLoad} plus
     * {@code extra}. It does not matter whether the call joined a transaction of the caller: that transaction may be the
     * one that hands the entity out (for example {@code executeWithinTransaction}), so the plan is always loaded while
     * the entity is still attached.
     */
    private <T> T applyLoadPlan(T entity, LoadPlan extra) {
        if (entity == null) {
            return null;
        }

        LoadPlan plan = loadPlanFor(entity.getClass()).and(extra);
        if (plan.isEmpty()) {
            return entity;
        }
        return JpaUtils.initializeEntity(entity, plan);
    }

    /**
     * {@inheritDoc}
     * <p>
     * The entity must still be attached (inside the transaction or session that loaded it); to bring a detached
     * entity back use {@link #reload(Object)}.
     */
    @Override
    public <T> T initialize(T entity, String... paths) {
        if (entity == null) {
            return null;
        }
        return JpaUtils.initializeEntity(entity, loadPlanFor(entity.getClass()).and(LoadPlan.of(paths)));
    }

    /**
     * The plan the service applies by default to an entity class: the {@code @InitializeOnLoad} declaration and, in
     * {@code all} mode, every to-many association up to the configured depth.
     */
    public LoadPlan loadPlanFor(Class<?> type) {
        if (type == null || "none".equalsIgnoreCase(loadCollectionsMode)) {
            return LoadPlan.EMPTY;
        }

        Class<?> entityClass = org.hibernate.proxy.HibernateProxy.class.isAssignableFrom(type) ? type.getSuperclass() : type;
        LoadPlan plan = LoadPlan.annotatedOf(entityClass);
        if ("all".equalsIgnoreCase(loadCollectionsMode)) {
            plan = plan.and(LoadPlan.allCollections(loadDepth));
        }
        return plan;
    }

    /**
     * Used by {@code find(type, id)}: tells whether the entity returned by the current call will be detached when it ends. It is true when no
     * transaction is active (every query runs in its own persistence context) or when the current call started the
     * transaction. It is false when the call joined a transaction opened by the caller, or when a persistence context
     * is bound to the thread (Open Persistence In View), because the entity stays managed.
     */
    private boolean leavesPersistenceContext() {
        if (noPersistenceContextOpen()) {
            return true;
        }

        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return false; // a persistence context bound to the thread (Open Persistence In View)
        }

        try {
            return TransactionAspectSupport.currentTransactionStatus().isNewTransaction();
        } catch (NoTransactionException e) {
            // a transaction opened programmatically (TransactionTemplate), not by a @Transactional method of this service
            return false;
        }
    }

    private boolean noPersistenceContextOpen() {
        return !TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.getResourceMap().values().stream()
                .noneMatch(r -> r instanceof org.springframework.orm.jpa.EntityManagerHolder);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#findSingle(java.lang.Class,
     * java.lang.String, java.lang.Object)
     */
    @Override
    public <T> T findSingle(Class<T> type, String property, Object value) {
        QueryParameters qp = with(property, value).setAutocreateSearcheableStrings(false);
        return findSingle(type, qp);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#findSingle(java.lang.Class,
     * QueryParameters)
     */
    @Override
    public <T> T findSingle(Class<T> type, QueryParameters parameters) {
        parameters.setType(type);
        fireListeners(parameters, EventType.BEFORE_QUERY);

        QueryBuilder qb = QueryBuilder.fromParameters(type, "t", parameters);

        String queryText = qb.toString();

        Query query = em.createQuery(queryText, type);
        query.setMaxResults(1);
        parameters.applyTo(wrap(query));

        T result = null;
        List<T> resultList = query.getResultList();
        if (!resultList.isEmpty()) {
            result = resultList.getFirst();
        }

        fireListeners(resultList, EventType.AFTER_QUERY);
        return initializeDetachedResult(result);
    }

    /**
     * {@code findSingle} is not transactional. When a transaction (or a bound persistence context) is open the result
     * is attached, so the load plan is initialized right away. Otherwise the result is detached: if the entity
     * declares a load plan, it is loaded again inside a short transaction to initialize it.
     */
    private <T> T initializeDetachedResult(T result) {
        if (result == null) {
            return result;
        }

        LoadPlan plan = loadPlanFor(result.getClass());
        if (plan.isEmpty()) {
            return result;
        }

        if (!noPersistenceContextOpen()) {
            return JpaUtils.initializeEntity(result, plan);
        }

        PlatformTransactionManager txManager = Containers.get().findObject(PlatformTransactionManager.class);
        if (txManager == null) {
            return result;
        }

        try {
            Serializable id = JpaUtils.getJPAIdValue(result);
            if (id == null) {
                return result;
            }
            Class<T> type = (Class<T>) result.getClass();
            T loaded = new TransactionTemplate(txManager).execute(status -> {
                T entity = em.find(type, id);
                return entity != null ? JpaUtils.initializeEntity(entity, plan) : null;
            });
            return loaded != null ? loaded : result;
        } catch (Exception e) {
            logger.warn("Cannot initialize the load plan of " + result.getClass().getSimpleName() + ": " + e.getMessage());
            return result;
        }
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#delete(java.lang.Object)
     */
    @Override
    @Transactional
    public void delete(Object t) {
        fireListeners(t, EventType.BEFORE_DELETE);
        this.em.remove(t);
        fireListeners(t, EventType.AFTER_DELETE);
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#delete(java.lang.Class,
     * java.io.Serializable)
     */
    @Override
    @Transactional
    public void delete(Class type, Serializable id) {
        Object entity = this.em.getReference(type, id);
        delete(entity);
    }

    @Override
    public void deleteAll(Class type) {
        execute("delete from " + type.getSimpleName() + " e", new QueryParameters());
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#update(java.lang.Object)
     */
    @Override
    @Transactional
    public <T> T update(T t) {
        fireListeners(t, EventType.BEFORE_UPDATE);
        validate(t);
        t = em.merge(t);
        fireListeners(t, EventType.AFTER_UPDATE);
        return t;
    }


    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#updateField(java.lang.Object,
     * java.lang.String, java.lang.Object)
     */
    @Override
    public void updateField(Object entity, String field, Object value) {
        String queryText = "update " + entity.getClass().getName() + " t set t." + field + "=:value where t=:entity";
        Query query = this.em.createQuery(queryText);
        query.setParameter("entity", entity);
        query.setParameter("value", value);
        query.executeUpdate();
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#increaseCounter(
     * java.lang.Object, java.lang.String)
     */
    @Override
    @Transactional
    public void increaseCounter(Object entity, String counterName) {
        String queryText = "update " + entity.getClass().getName() + " t set t." + counterName + "=" + counterName
                + "+1 where t=:entity";
        this.em.createQuery(queryText).setParameter("entity", entity).executeUpdate();
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#deacreaseCounter(
     * java.lang.Object, java.lang.String)
     */
    @Override
    @Transactional
    public void deacreaseCounter(Object entity, String counterName) {
        String queryText = "update " + entity.getClass().getName() + " t set t." + counterName + "=" + counterName
                + "-1 where t=:entity";
        this.em.createQuery(queryText).setParameter("entity", entity).executeUpdate();
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#findAll(java.lang.Class)
     */
    @Override
    public <T> List<T> findAll(Class<T> type) {
        QueryParameters qp = new QueryParameters();
        return find(type, qp);
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#findAll(java.lang.Class,
     * java.lang.String)
     */
    @Override
    public <T> List<T> findAll(Class<T> type, String orderBy) {
        QueryParameters qp = new QueryParameters();
        qp.orderBy(orderBy, true);
        return find(type, qp);
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#find(java.lang.Class,
     * QueryParameters)
     */
    @Override
    @Transactional
    public <T> List<T> find(Class<T> type, QueryParameters parameters) {
        parameters.setType(type);
        return executeQuery((QueryBuilder) null, parameters);
    }

    @Transactional(readOnly = true)
    @Override
    public <T> List<T> findReadOnly(Class<T> type, QueryParameters parameters) {
        parameters.setReadOnly(true);
        return find(type, parameters);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#executeQuery(tools.dynamia.
     * domain.util.QueryBuilder, QueryParameters)
     */
    @Override
    @Transactional
    public <T> List<T> executeQuery(QueryBuilder queryBuilder, QueryParameters parameters) {
        try {
            if (queryBuilder != null && parameters.getType() == null) {
                parameters.setType(queryBuilder.getType());
            }

            if (parameters.getType().isAnnotationPresent(OrderBy.class) && parameters.getSorter() == null) {
                OrderBy orderBy = parameters.getType().getAnnotation(OrderBy.class);
                if (orderBy != null) {
                    parameters.orderBy(orderBy.value());
                }
            }

            fireListeners(parameters, EventType.BEFORE_QUERY);

            if (queryBuilder == null && parameters != null && parameters.getType() != null) {
                queryBuilder = QueryBuilder.fromParameters(parameters.getType(), "t", parameters);
            } else if (queryBuilder == null) {
                throw new NullPointerException("Cannot execute query, QueryBuilder is null");
            }

            String queryText = queryBuilder.toString();

            logger.debug("Executing Query: " + queryText);

            Query query = queryBuilder.getResultType() == BeanMap.class ? em.createQuery(queryText, Tuple.class) : this.em.createQuery(queryText);

            if (parameters.getMaxResults() > 0 && parameters.getPaginator() == null) {
                query.setMaxResults(parameters.getMaxResults());
            }

            parameters.applyTo(wrap(query));
            JpaUtils.configurePaginator(em, query, queryBuilder, parameters);


            List result = mapResultsToBeanMaps(queryBuilder, query.getResultList());
            result = applyMapper(queryBuilder, parameters, result);

            if (parameters.getPaginator() != null) {
                PagedListDataSource<T> dataSource = new JpaPagedListDataSource<>(
                        new QueryMetadata(queryText, queryBuilder, parameters), result);
                result = new PagedList<>(dataSource);
            }

            fireListeners(result, EventType.AFTER_QUERY);
            return result;
        } catch (Throwable ex) {
            if (ex.getCause() != null && ex.getCause().getCause() instanceof SQLException) {
                if (ex.getCause().getCause().getMessage().toLowerCase().contains("interrupted")) {
                    throw new QueryInterruptedException(ex.getCause().getCause().getMessage(), ex);
                }
            }
            throw ex;

        }
    }

    /**
     * Applies the {@link EntityMapper} carried by the parameters (if any) to every result while the persistence
     * context is still open. Results already projected to {@link BeanMap} are left untouched.
     */
    static List applyMapper(QueryBuilder queryBuilder, QueryParameters parameters, List result) {
        EntityMapper mapper = parameters != null ? parameters.getMapper() : null;
        // A PagedList loads (and maps, through find(QueryMetadata)) its pages on demand: never iterate it here, that
        // would load every page and flatten the auto pagination.
        if (mapper == null || result == null || result instanceof PagedList || result.isEmpty()
                || (queryBuilder != null && queryBuilder.getResultType() == BeanMap.class)) {
            return result;
        }
        Class<?> entityType = queryBuilder != null && queryBuilder.getType() != null ? queryBuilder.getType()
                : parameters.getType();
        List mapped = new ArrayList<>(result.size());
        for (Object entity : result) {
            mapped.add(entity != null && shouldMap(mapper, entityType, entity) ? mapper.map(entity) : entity);
        }
        return mapped;
    }

    /**
     * The automatic {@link BeanMapEntityMapper} only maps rows of the queried entity type. Rows of a projection or of a
     * DTO built by the query itself (for example {@code select new Dto(...)}) are left as the query returned them.
     */
    private static boolean shouldMap(EntityMapper mapper, Class<?> entityType, Object row) {
        return !(mapper instanceof BeanMapEntityMapper) || entityType == null || entityType.isInstance(row);
    }

    private List mapResultsToBeanMaps(QueryBuilder queryBuilder, List result) {
        if (queryBuilder != null && queryBuilder.getResultType() == BeanMap.class && result != null && !result.isEmpty()) {
            List beanMapResult = new ArrayList<>();
            for (Object o : result) {
                Tuple t = (Tuple) o;
                String[] fields = queryBuilder.getFields();
                BeanMap element = new BeanMap();
                element.setBeanClass(queryBuilder.getType());
                element.setFields(fields);


                for (int i = 0; i < fields.length; i++) {
                    try {
                        String field = fields[i];
                        Object value = t.get(i);
                        var as = " as ";
                        if (field.contains(as)) {
                            field = field.substring(field.lastIndexOf(as) + as.length()).trim();
                            field = field.replace("_", ".");
                        }

                        element.set(field, value);
                        if (field.equalsIgnoreCase("id")) {
                            element.setId(value);
                        }
                    } catch (Exception e) {
                        logger.warn("Error mapping tuple to BeanMap: " + e.getMessage());
                    }

                }
                beanMapResult.add(element);
            }
            result = beanMapResult;
        }
        return result;
    }

    @Override
    @Transactional
    public <T> List<T> executeQuery(QueryBuilder queryBuilder) {
        return executeQuery(queryBuilder, queryBuilder.getQueryParameters());
    }

    @Override
    @Transactional
    public <T> List<T> executeQuery(String queryText) {
        return executeQuery(queryText, null);
    }

    @Override
    @Transactional
    public <T> List<T> executeQuery(String queryText, QueryParameters parameters) {

        Query query = em.createQuery(queryText);
        if (parameters != null) {
            parameters.applyTo(wrap(query));

            if (parameters.getMaxResults() > 0) {
                query.setMaxResults(parameters.getMaxResults());
            }
            if (parameters.getHints() != null) {
                parameters.getHints().forEach(query::setHint);
            }
        }

        return query.getResultList();
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#executeProjection(java.lang.
     * Class, java.lang.String, QueryParameters)
     */
    @Override
    @Transactional
    public <T> T executeProjection(Class<T> resultClass, String projectionQueryText, QueryParameters parameters) {
        Query query = this.em.createQuery(projectionQueryText);
        parameters.applyTo(wrap(query));
        return (T) query.getSingleResult();
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#execute(java.lang.String,
     * QueryParameters)
     */
    @Override
    @Transactional
    public int execute(String queryText, QueryParameters parameters) {
        Query query = em.createQuery(queryText);
        if (parameters != null) {
            parameters.applyTo(wrap(query));
        }
        return query.executeUpdate();
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#find(tools.dynamia
     * .domain.query.QueryMetadata)
     */
    @Override
    @Transactional
    public List find(QueryMetadata queryMetada) {
        Query query = null;
        if (queryMetada.getQueryBuilder() != null && queryMetada.getQueryBuilder().getResultType() == BeanMap.class) {
            query = em.createQuery(queryMetada.getText(), Tuple.class);
        } else {
            query = em.createQuery(queryMetada.getText());
        }
        queryMetada.getParameters().applyTo(wrap(query));
        JpaUtils.configurePaginator(em, query, null, queryMetada.getParameters());

        List result = mapResultsToBeanMaps(queryMetada.getQueryBuilder(), query.getResultList());
        return applyMapper(queryMetada.getQueryBuilder(), queryMetada.getParameters(), result);
    }

    @Transactional(readOnly = true)
    @Override
    public List findReadOnly(QueryMetadata queryMetadata) {
        queryMetadata.getParameters().setReadOnly(true);
        return find(queryMetadata);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#findByFields(java.lang.Class,
     * java.lang.String, java.lang.String[])
     */
    @Override
    @Transactional
    public <T> List<T> findByFields(Class<T> type, String param, String... fields) {
        return findByFields(type, param, null, fields);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#findByFields(java.lang.Class,
     * java.lang.String, QueryParameters,
     * java.lang.String[])
     */
    @Override
    @Transactional
    public <T> List<T> findByFields(Class<T> entityClass, String param, QueryParameters defaultParams,
                                    String... fields) {
        List<T> result = null;


        QueryParameters params = new QueryParameters();
        if (defaultParams != null) {
            params.sort(defaultParams.getSorter());
            params.paginate(defaultParams.getPaginator());
            params.setMaxResults(defaultParams.getMaxResults());
            params.mapWith(defaultParams.getMapper());
            params.putAll(defaultParams);
        }

        QueryParameters fieldsParams = new QueryParameters();

        if (param == null || param.isEmpty()) {
            result = find(entityClass, params);
        } else if (fields.length > 0) {
            for (String fieldName : fields) {
                QueryCondition qc = createQueryCondition(entityClass, fieldName, param);
                if (qc != null) {
                    fieldsParams.add(fieldName, qc);
                }
            }

            if (!fieldsParams.isEmpty()) {
                params.addGroup(fieldsParams, BooleanOp.AND);
                result = find(entityClass, params);
            } else {
                result = Collections.emptyList();
            }

        }

        return result;
    }

    /**
     * Creates the query condition.
     *
     * @param <T>         the generic type
     * @param entityClass the entity class
     * @param fieldName   the field name
     * @param value       the value
     * @return the query condition
     */
    private <T> QueryCondition createQueryCondition(Class<T> entityClass, String fieldName, String value) {
        QueryCondition qc = null;
        PropertyInfo pinfo = ObjectOperations.getPropertyInfo(entityClass, fieldName);
        if (pinfo != null) {
            if (pinfo.getType().isEnum()) {
                try {
                    Class<? extends Enum> enumType = (Class<? extends Enum>) pinfo.getType();
                    Object obj = Enum.valueOf(enumType, value.toUpperCase());
                    qc = eq(obj, BooleanOp.OR);
                } catch (Exception ignored) {
                }
            } else if (pinfo.getType() == Boolean.class || pinfo.getType() == boolean.class) {
                qc = null;
            } else {
                try {
                    Object realValue = Converters.convert(pinfo.getType(), value);
                    if (realValue instanceof String) {
                        qc = QueryConditions.like(realValue, true, BooleanOp.OR);
                    } else {
                        qc = eq(realValue, BooleanOp.OR);
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return qc;

    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findByExample(java
     * .lang.Object, DataPaginator,
     * tools.dynamia.commons.BeanSorter)
     */
    @Override
    public <T> List<T> findByExample(T example, DataPaginator paginator, BeanSorter sorter) {
        QueryParameters params = new QueryParameters();
        params.paginate(paginator);
        params.sort(sorter);

        return findByExample(example, params);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findByExample(java
     * .lang.Object, QueryParameters)
     */
    @Override
    public <T> List<T> findByExample(T example, QueryParameters params) {
        if (example == null) {
            return null;
        }
        Class clazz = example.getClass();
        QueryParameters qp = new QueryExample(example).build();
        qp.putAll(params);
        qp.sort(params.getSorter());
        qp.paginate(params.getPaginator());
        return find(clazz, qp);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findByExample(java
     * .lang.Object)
     */
    @Override
    public <T> List<T> findByExample(T example) {
        return findByExample(example, null, null);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findWithNamedQuery
     * (java.lang.String)
     */
    @Override
    public List findWithNamedQuery(String queryName) {
        return findWithNamedQuery(queryName, 0);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findWithNamedQuery
     * (java.lang.String, int)
     */
    @Override
    public List findWithNamedQuery(String queryName, int resultLimit) {
        return findWithNamedQuery(queryName, null, resultLimit);
    }

    /* (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findWithNamedQuery
     * (java.lang.String, QueryParameters)
     */
    @Override
    public List findWithNamedQuery(String namedQueryName, QueryParameters parameters) {
        return findWithNamedQuery(namedQueryName, parameters, 0);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findWithNamedQuery
     * (java.lang.String, QueryParameters, int)
     */
    @Override
    public List findWithNamedQuery(String namedQueryName, QueryParameters parameters, int resultLimit) {
        Query query = em.createNamedQuery(namedQueryName);
        if (resultLimit > 0) {
            query.setFirstResult(resultLimit);
        }
        if (parameters != null && !parameters.isEmpty()) {
            parameters.applyTo(wrap(query));
        }
        return query.getResultList();
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findByNativeQuery(
     * java.lang.String, java.lang.Class)
     */
    @Override
    public List findByNativeQuery(String sql, Class type) {
        return em.createNativeQuery(sql, type).getResultList();
    }

    /*
     * (non-Javadoc)
     *
     * @see AbstractCrudService#
     * findSingleWithNameQuery(java.lang.String,
     * QueryParameters)
     */
    @Override
    public Object findSingleWithNameQuery(String namedQueryName, QueryParameters parameters) {
        List list = findWithNamedQuery(namedQueryName, parameters, 1);
        if (list != null && list.size() == 1) {
            return list.getFirst();
        }
        return null;
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#find(java.lang.
     * Class, java.lang.String, java.lang.Object)
     */
    @Override
    public <T> List<T> find(Class<T> type, String property, Object value) {
        return find(type, with(property, value));
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#findIfNull(java.
     * lang.Class, java.lang.String)
     */
    @Override
    public <T> List<T> findIfNull(Class<T> type, String property) {
        String queryText = select(type, "e").where("e." + property + " is null ").toString();
        return em.createQuery(queryText).getResultList();
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#count(java.lang.
     * Class)
     */
    @Override
    public long count(Class type) {
        String queryText = select(type, "e").createProjection("count", "id");
        return (Long) em.createQuery(queryText).getSingleResult();
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#count(java.lang.
     * Class, QueryParameters)
     */
    @Override
    public long count(Class type, QueryParameters parameters) {

        QueryBuilder qb = QueryBuilder.fromParameters(type, "t", parameters);

        String queryText = qb.createProjection("count", "id");
        Query query = em.createQuery(queryText);
        parameters.applyTo(wrap(query));
        return (Long) query.getSingleResult();

    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#getReference(java.
     * lang.Class, java.io.Serializable)
     */
    @Override
    public <T> T getReference(Class<T> type, Serializable id) {
        return em.getReference(type, id);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#getPropertyValues(java.lang.
     * Class, java.lang.String)
     */
    @Override
    public List getPropertyValues(Class entityClass, String property) {
        return getPropertyValues(entityClass, property, new QueryParameters().orderBy(property));
    }


    @Override
    public List getPropertyValues(Class entityClass, String property, QueryParameters params) {
        return executeQuery(select(property).from(entityClass, "p").where(params).groupBy(property), params);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#batchUpdate(java.lang.Class,
     * java.lang.String, java.lang.Object,
     * QueryParameters)
     */
    @Override
    @Transactional
    public int batchUpdate(Class type, String field, Object value, QueryParameters params) {
        return batchUpdate(type, MapBuilder.put(field, value), params);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * CrudService#batchUpdate(java.lang.Class,
     * java.util.Map, QueryParameters)
     */
    @Override
    @Transactional
    public int batchUpdate(Class type, Map<String, Object> fieldvalues, QueryParameters params) {
        QueryBuilder qb;
        if (params != null) {
            qb = QueryBuilder.fromParameters(type, "e", params);
        } else {
            qb = select(type, "e");
        }

        StringBuilder sb = new StringBuilder();

        QueryParameters values = new QueryParameters();
        values.setAutocreateSearcheableStrings(false);

        sb.append("update ").append(type.getName()).append(" e set ");
        for (Map.Entry<String, Object> fv : fieldvalues.entrySet()) {
            String valuelabel = fv.getKey() + "newvalue";
            sb.append("e.").append(fv.getKey()).append("=").append(":").append(valuelabel).append(", ");
            values.add(valuelabel, fv.getValue());
        }

        String custom = sb.toString();

        qb.customSelect(custom.substring(0, custom.lastIndexOf(",")));
        qb.customFrom("");

        String fullUpdateQueryText = qb.toString();
        Query query = em.createQuery(fullUpdateQueryText);
        values.applyTo(wrap(query));
        if (params != null) {
            params.applyTo(wrap(query));
        }

        return query.executeUpdate();
    }

    /*
     * (non-Javadoc)
     *
     * @see CrudService#reload(java.lang.Object)
     */
    @Override
    @Transactional
    public <T> T reload(T entity) {
        return reload(entity, LoadPlan.EMPTY);
    }

    @Override
    @Transactional
    public <T> T reload(T entity, LoadPlan plan) {
        if (entity instanceof BeanMap row) {
            // a read-only row (Open Persistence In View disabled) is reloaded as the entity it stands for
            if (row.isLoadable()) {
                entity = (T) load(row.getBeanClass(), (Serializable) row.getId(), plan);
            }
        } else if (entity instanceof AbstractEntity) {
            entity = (T) load(entity.getClass(), ((AbstractEntity) entity).getId(), plan);
        } else {
            try {
                Serializable id = JpaUtils.getJPAIdValue(entity);
                if (id != null) {
                    entity = (T) load(entity.getClass(), id, plan);
                }
            } catch (Exception ignored) {
            }
        }

        return entity;
    }

    // Declared here (not only as interface defaults) so the call goes through the transactional proxy.
    @Override
    @Transactional
    public <T> T reload(T entity, String... paths) {
        return reload(entity, LoadPlan.of(paths));
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * AbstractCrudService#getListeners()
     */
    @Override
    protected List<CrudServiceListener> getListeners() {
        return new ArrayList<>(Containers.get().findObjects(CrudServiceListener.class));
    }


    @Override
    public void executeWithinTransaction(Callback callback) {
        PlatformTransactionManager txManager = Containers.get().findObject(PlatformTransactionManager.class);
        if (txManager != null) {
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            tx.execute(new TransactionCallbackWithoutResult() {
                @Override
                protected void doInTransactionWithoutResult(TransactionStatus status) {
                    callback.doSomething();
                }
            });
        } else {
            logger.warn("No TransactionManager found. Callback will be executed without transaction");
            callback.doSomething();
        }

    }

    @Override
    public Object getDelgate() {
        return em;
    }

    @Override
    public <T> T getFieldValue(Object entity, String fieldName, Class<T> fieldClass) {
        var query = select(fieldName).from(entity.getClass(), "e").where("e = :entity");
        return (T) em.createQuery(query.toString())
                .setParameter("entity", entity)
                .getSingleResult();

    }

    public String getLoadCollectionsMode() {
        return loadCollectionsMode;
    }

    /**
     * Sets which associations are initialized when an entity leaves the persistence context:
     * {@code none}, {@code annotated} or {@code all} (see {@code dynamia.crud.load-collections}).
     */
    public void setLoadCollectionsMode(String loadCollectionsMode) {
        this.loadCollectionsMode = loadCollectionsMode;
    }

    public int getLoadDepth() {
        return loadDepth;
    }

    public void setLoadDepth(int loadDepth) {
        this.loadDepth = loadDepth;
    }

    public boolean isFullyLoadEntities() {
        return fullyLoadEntities;
    }


    public void setFullyLoadEntities(boolean fullyLoadEntities) {
        this.fullyLoadEntities = fullyLoadEntities;
    }

    private <T> void validate(T t) {
        if (validatorService != null) {
            validatorService.validate(t);
        }
    }
}
