package tools.dynamia.crud.headless;

import tools.dynamia.commons.BeanSorter;
import tools.dynamia.commons.Callback;
import tools.dynamia.actions.replay.ReplayTransactions;
import tools.dynamia.commons.ClassMessages;
import tools.dynamia.crud.ChildRecords;
import tools.dynamia.crud.CrudControllerAPI;
import tools.dynamia.crud.CrudRuleSet;
import tools.dynamia.crud.CrudTrees;
import tools.dynamia.navigation.RemoteActionContext;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.DataPaginator;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.domain.util.DomainUtils;
import tools.dynamia.ui.MessageType;
import tools.dynamia.ui.UIMessages;
import tools.dynamia.domain.query.DataSet;

import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link CrudControllerAPI} without a user interface, for the actions a REST client runs (see
 * {@link tools.dynamia.actions.replay.ReplayExecutor}). It does what the ZK controller does around saving and
 * deleting (confirmations and messages go through {@link UIMessages}, the work through the {@link CrudService}) and
 * nothing that needs a screen: querying, example forms and paging are not available.
 * <p>
 * The save and delete flows are written here as in {@code zk.crud.CrudController}; moving that shared logic into one
 * class both controllers use is the next step, so the two cannot drift.
 *
 * @param <E> entity type
 */
public class HeadlessCrudController<E> implements CrudControllerAPI<E> {

    private final java.util.Map<String, Object> attributes = new java.util.HashMap<>();
    private static final ClassMessages MESSAGES = ClassMessages.get(HeadlessCrudController.class);

    private CrudService crudService;
    private Class<E> entityClass;
    private E entity;
    private E selected;
    private E savedEntity;
    private List<E> selection = List.of();
    private boolean saved;
    private boolean deleted;
    private boolean confirmBeforeSave;
    private boolean queryRequested;
    private Callback onSaveCallback;
    private final Map<String, Object> parameters = new HashMap<>();

    private final CrudRuleSet rules;
    /** The record whose {@code checkEdit} already ran on its stored state. */
    private Object editChecked;

    public HeadlessCrudController(Class<E> entityClass, CrudService crudService) {
        this.entityClass = entityClass;
        this.crudService = crudService;
        this.rules = CrudRuleSet.of(entityClass, RemoteActionContext.currentPage());
    }

    CrudRuleSet rules() {
        return rules;
    }

    private ChildRecords children;
    private ChildRecords.Access childAccess;

    /** Child records to write with the next save. */
    void setChildren(ChildRecords children, ChildRecords.Access access) {
        this.children = children;
        this.childAccess = access;
    }

    /** @return whether there are child records that no save has written */
    boolean hasUnsavedChildren() {
        return children != null;
    }

    /** Runs {@code checkEdit} on a record that is about to be changed. */
    void checkEdit(Object stored) {
        rules.checkEdit(stored);
        editChecked = stored;
    }

    @SuppressWarnings("unchecked")
    private E stored(E target) {
        Serializable id = DomainUtils.findEntityId(target);
        Object found = id != null ? crudService.find(entityClass, id) : null;
        return found != null ? (E) found : target;
    }

    private void checkDelete() {
        if (!rules.isEmpty()) {
            targets().forEach(target -> rules.checkDelete(stored(target)));
        }
    }

    /**
     * Records the user selected, for an action that works on several (bulk delete). The action itself still gets one
     * entity in its event, as in ZK; {@link #doDelete()} asks once and deletes all of them.
     *
     * @param selection the selected records, in order
     */
    public void setSelection(List<E> selection) {
        this.selection = selection != null ? List.copyOf(selection) : List.of();
    }

    /** @return what the last successful save returned (the persisted entity), or {@code null} */
    public E getSavedEntity() {
        return savedEntity;
    }

    private String entityName() {
        return entityClass.getSimpleName();
    }

    @Override
    public void save() {
        Serializable id = DomainUtils.findEntityId(entity);
        if (!rules.isEmpty() && id != null && entity != editChecked) {
            rules.checkEdit(stored(entity));
        }
        verifyTree(id);
        if (children == null) {
            savedEntity = rules.save(entity, crudService, () -> crudService.save(entity, id));
            return;
        }
        Runnable write = () -> savedEntity = children.save(entity, rules, crudService,
                () -> crudService.save(entity, id), childAccess);
        // a replay pass is already one transaction; executeWithinTransaction would open a second one
        if (ReplayTransactions.current() == ReplayTransactions.NONE) {
            crudService.executeWithinTransaction(write::run);
        } else {
            write.run();
        }
        children = null; // written: a second save of this pass must not create them again
    }

    private void verifyTree(Serializable id) {
        String parentName = id != null ? CrudTrees.parentName(entityClass) : null;
        if (parentName == null) {
            return;
        }
        Runnable verify = () -> CrudTrees.verifyNoCycle(entityClass, entity, parentName, crudService);
        if (ReplayTransactions.current() == ReplayTransactions.NONE) {
            crudService.executeWithinTransaction(verify::run);
        } else {
            verify.run();
        }
    }

    @Override
    public void doSave() {
        Callback saveCallback = () -> {
            saved = false;
            try {
                save();
                UIMessages.showMessage(MESSAGES.get("savedSuccessfully", entityName()));
                saved = true;
                if (onSaveCallback != null) {
                    onSaveCallback.doSomething();
                }
            } catch (ValidationError e) {
                throw e; // the REST layer turns it into a 422
            } catch (Exception e) {
                if (children != null) {
                    throw e; // swallowing it would commit the parent and part of its children
                }
                UIMessages.showMessage(MESSAGES.get("saveErrorMessage", entityName()), MessageType.ERROR);
            }
        };

        if (isConfirmBeforeSave()) {
            UIMessages.showQuestion(MESSAGES.get("saveConfirmMessage", entityName()), saveCallback);
        } else {
            saveCallback.doSomething();
        }
    }

    @Override
    public void delete() {
        checkDelete(); // every record before the first one is deleted
        deleteTargets();
    }

    private void deleteTargets() {
        for (E target : targets()) {
            if (DomainUtils.isEntity(target)) {
                crudService.delete(target.getClass(), DomainUtils.findEntityId(target));
            } else {
                crudService.delete(target);
            }
        }
    }

    /** What a delete acts on: the whole selection when there is one, else the selected record. */
    private List<E> targets() {
        return getSelection();
    }

    /**
     * The records the request selected: all of them for a bulk request, else the single selected record.
     *
     * @return the selected records, in order
     */
    @Override
    public List<E> getSelection() {
        return selection.size() > 1 ? selection : (selected != null ? List.of(selected) : List.of());
    }

    @Override
    public void delete(E entity) {
        setSelected(entity);
        doDelete();
    }

    @Override
    public void doDelete() {
        deleted = false;
        if (selected == null) {
            UIMessages.showMessage(MESSAGES.get("deleteSelectItemMessage", entityName()), MessageType.WARNING);
            return;
        }
        checkDelete();
        UIMessages.getDisplayer().showCustomQuestion(
                targets().size() > 1
                        ? MESSAGES.get("deleteManyConfirmMessage", targets().size(), entityName())
                        : MESSAGES.get("deleteConfirmMessage", entityName(), selected),
                MESSAGES.get("deleteConfirmTitle"),
                MESSAGES.get("deleteYesLabel"), MESSAGES.get("deleteNoLabel"), MessageType.CRITICAL, () -> {
                    try {
                        deleteTargets();
                        deleted = true;
                        UIMessages.showMessage(MESSAGES.get("deletedSuccessfully", entityName()), MessageType.NORMAL);
                        selected = null;
                    } catch (ValidationError e) {
                        UIMessages.showMessage(e.getMessage(), MessageType.WARNING);
                    } catch (Exception e) {
                        if (e.getMessage() != null && e.getMessage().contains("ConstraintViolationException")) {
                            UIMessages.showMessage(MESSAGES.get("deleteErrorMessageConstraint", entityName()), MessageType.WARNING);
                        } else {
                            UIMessages.showMessage(MESSAGES.get("deleteErrorMessage", entityName()), MessageType.ERROR);
                        }
                    }
                }, Callback.DO_NOTHING);
    }

    @Override
    public void setCrudService(CrudService crudService) {
        this.crudService = crudService;
    }

    @Override
    public CrudService getCrudService() {
        return crudService;
    }

    @Override
    public E getEntity() {
        return entity;
    }

    @Override
    public void setEntity(E entity) {
        this.entity = entity;
    }

    @Override
    public E getSelected() {
        return selected;
    }

    @Override
    public void setSelected(E selected) {
        this.selected = selected;
    }

    @Override
    public boolean isSaved() {
        return saved;
    }

    @Override
    public boolean isDeleted() {
        return deleted;
    }

    @Override
    public Class<E> getEntityClass() {
        return entityClass;
    }

    @Override
    public void setEntityClass(Class<E> entityClass) {
        this.entityClass = entityClass;
    }

    @Override
    public boolean isConfirmBeforeSave() {
        return confirmBeforeSave;
    }

    @Override
    public void setConfirmBeforeSave(boolean confirm) {
        this.confirmBeforeSave = confirm;
    }

    @Override
    public void onSave(Callback onSave) {
        this.onSaveCallback = onSave;
    }

    @Override
    public Object getParameter(String param) {
        return parameters.get(param);
    }

    @Override
    public void setParemeter(String key, Object value) {
        parameters.put(key, value);
    }

    @Override
    public void newEntity() {
        // the REST client keeps its own form: nothing to reset
    }

    @Override
    public void reloadEntity() {
        if (entity != null && DomainUtils.findEntityId(entity) != null) {
            entity = crudService.reload(entity);
        }
    }

    @Override
    public void clear() {
        entity = null;
        selected = null;
    }

    // -- screen oriented operations: not available without a view ---------------------------------------

    private static UnsupportedOperationException notHeadless(String operation) {
        return new UnsupportedOperationException(operation + " needs a user interface and is not available when the action runs headless");
    }

    /**
     * There is no list to refresh headless: the client re-queries when the action ends. The request is remembered so a
     * caller (a test, the REST layer) can tell the action asked for it.
     */
    @Override
    public void query() {
        queryRequested = true;
    }

    /**
     * Same as {@link #query()}: asking for the list to be reloaded is harmless headless, where the client reloads it.
     */
    @Override
    public void doQuery() {
        queryRequested = true;
    }

    /**
     * @return whether an action asked for the list to be queried again
     */
    public boolean isQueryRequested() {
        return queryRequested;
    }

    @Override
    public void edit(E entity) {
        throw notHeadless("edit");
    }

    @Override
    public void doEdit() {
        throw notHeadless("doEdit");
    }

    @Override
    public void doCreate() {
        throw notHeadless("doCreate");
    }

    @Override
    public void doSaveAndEdit() {
        throw notHeadless("doSaveAndEdit");
    }

    @Override
    public void newExample() {
        throw notHeadless("newExample");
    }

    @Override
    public E getExample() {
        throw notHeadless("getExample");
    }

    @Override
    public QueryParameters getParams() {
        throw notHeadless("getParams");
    }

    @Override
    public void setParams(QueryParameters params) {
        throw notHeadless("setParams");
    }

    @Override
    public DataSet getQueryResult() {
        throw notHeadless("getQueryResult");
    }

    @Override
    public void setQueryResult(DataSet queryResult) {
        throw notHeadless("setQueryResult");
    }

    @Override
    public boolean isQueryResultEmpty() {
        throw notHeadless("isQueryResultEmpty");
    }

    @Override
    public DataPaginator getDataPaginator() {
        throw notHeadless("getDataPaginator");
    }

    @Override
    public BeanSorter getSorter() {
        throw notHeadless("getSorter");
    }

    @Override
    public Map<String, Object> getDefaultEntityValues() {
        return Map.of();
    }

    @Override
    public java.util.Map<String, Object> getAttributes() {
        return attributes;
    }
}
