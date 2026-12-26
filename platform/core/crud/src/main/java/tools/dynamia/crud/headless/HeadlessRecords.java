package tools.dynamia.crud.headless;

import tools.dynamia.crud.ChildRecords;
import tools.dynamia.crud.CrudRuleSet;
import tools.dynamia.crud.actions.remote.SaveSupport;
import tools.dynamia.navigation.RemoteActionContext;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.viewers.ViewDescriptor;

import java.io.Serializable;
import java.util.Map;

/**
 * How {@link HeadlessCrudRemoteAction} reaches the records a request points to. The defaults load by id and apply every
 * field of the form; a web layer replaces them to keep the request inside what its caller can see and reference.
 */
public interface HeadlessRecords {

    /** Loads any record and writes any field of the form. */
    HeadlessRecords UNRESTRICTED = new HeadlessRecords() {
    };

    /**
     * @param id the id as it came in the request
     * @return the record, or null when there is none or it is out of the {@code CrudRules.onQuery} conditions
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    default Object find(Class<?> entityClass, Object id, CrudService crudService) {
        Object record = crudService.find((Class) entityClass, (Serializable) id);
        var rules = CrudRuleSet.of(entityClass, RemoteActionContext.currentPage());
        return record != null && rules.isInScope((Serializable) id, crudService) ? record : null;
    }

    /**
     * @return how the child records of a master-detail form are written, or null when they cannot be written through
     * these records: a request that changes children is then refused
     */
    default ChildRecords.Access childAccess() {
        return null;
    }

    /**
     * Whether the user may write on a record of these the values the client typed, apart from being allowed to run the
     * action. When not, the action receives the record as it is stored, or a blank new one.
     *
     * @param newRecord whether the values are for a record that does not exist yet
     */
    default boolean canWrite(boolean newRecord) {
        return true;
    }

    /** Writes on `entity` the values of the request. */
    default void patch(Object entity, ViewDescriptor descriptor, Map<String, Object> data) {
        SaveSupport.applyPatch(entity, descriptor, data);
    }
}
