package tools.dynamia.crud;

import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.reflect.PropertyInfo;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.QueryParameters;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.domain.util.DomainUtils;
import tools.dynamia.viewers.Field;
import tools.dynamia.viewers.ViewDescriptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The changes a client makes to the child records of a master-detail form: the fields of the parent descriptor with
 * `component: crudview`, sent as
 * <pre>{@code
 * "details": {"save": [{"quantity": 2}, {"id": 5, "quantity": 3}], "delete": [7]}
 * }</pre>
 * Children the request does not name are not touched. Any other shape of the property (an array, or no property at all)
 * is not a change. One level only: the children of a child are not writable.
 * <p>
 * The caller opens one transaction around {@link #save}, so the parent and its children are written or nothing is.
 */
public final class ChildRecords {

    /** Most child records one request may change. */
    public static final int MAX_CHANGES = 1000;

    /** How the web layer reads and writes a child. */
    public interface Access {
        /** @return the form descriptor of the child entity */
        ViewDescriptor descriptor(Class<?> childClass);

        /** Writes on `child` the properties of the JSON object that the descriptor lists. */
        void patch(Object child, ViewDescriptor descriptor, String json);

        /** Fails when the caller may not reach a stored child, for example one of another tenant. */
        default void verify(Object stored) {
        }
    }

    private record Change(String field, Class<?> childClass, String parentName, List<ObjectNode> save, List<Long> delete) {
    }

    private final List<Change> changes = new ArrayList<>();
    private final List<String> fields = new ArrayList<>();

    private ChildRecords() {
    }

    /**
     * Removes from `data` the child changes it carries and returns them.
     *
     * @param parentClass the parent entity
     * @param descriptor  its form descriptor
     * @param data        the body of the request; the change properties are removed from it
     * @throws ValidationError when the changes are malformed or the field is not an editable child collection
     */
    public static ChildRecords take(Class<?> parentClass, ViewDescriptor descriptor, ObjectNode data) {
        var result = new ChildRecords();
        int total = 0;
        for (String name : List.copyOf(data.propertyNames())) {
            JsonNode node = data.get(name);
            if (!isChanges(node)) {
                continue;
            }
            Field field = descriptor.getField(name);
            PropertyInfo info = ObjectOperations.getPropertyInfo(parentClass, name);
            if (info == null || !info.isCollection()) {
                continue;
            }
            if (field == null || !"crudview".equalsIgnoreCase(field.getComponent()) || isReadOnly(field)) {
                throw new ValidationError("The collection " + name + " cannot be written");
            }
            Class<?> childClass = childClass(field, info);
            String parentName = parentName(parentClass, childClass, field);
            var save = new ArrayList<ObjectNode>();
            for (JsonNode child : array(node, "save", name)) {
                if (!(child instanceof ObjectNode object)) {
                    throw new ValidationError("Invalid record in " + name);
                }
                save.add(object);
            }
            var delete = new LinkedHashSet<Long>();
            array(node, "delete", name).forEach(id -> delete.add(id(id, name)));
            total += save.size() + delete.size();
            if (total > MAX_CHANGES) {
                throw new ValidationError("A request can change at most " + MAX_CHANGES + " child records");
            }
            result.changes.add(new Change(name, childClass, parentName, save, List.copyOf(delete)));
            result.fields.add(name);
            data.remove(name);
        }
        return result;
    }

    /** @return whether the request changes no children */
    public boolean isEmpty() {
        return changes.isEmpty();
    }

    /** @return the properties taken from the request */
    public List<String> fields() {
        return List.copyOf(fields);
    }

    /**
     * Saves the parent with its rules and then its children, each with the rules of the child entity: deletes first, then
     * updates and creates. `afterSave` of the parent sees the children. Must run inside one transaction.
     *
     * @param parent      the parent about to be saved
     * @param parentRules the rules of the parent
     * @param writer      stores the parent and returns the stored instance
     * @return the stored parent
     * @throws ValidationError when a child does not belong to the parent, is out of reach or is refused by a rule
     */
    public <T> T save(Object parent, CrudRuleSet parentRules, CrudService crudService, Supplier<T> writer, Access access) {
        parentRules.beforeSave(parent);
        T stored = parentRules.write(parent, writer);
        // after the write rules, not inside them: a rule may store the parent itself and never call next
        Object target = stored != null ? stored : parent;
        changes.forEach(change -> apply(change, target, crudService, access));
        parentRules.afterSave(stored);
        return stored;
    }

    private static void apply(Change change, Object parent, CrudService crudService, Access access) {
        var rules = CrudRuleSet.of(change.childClass(), null);
        var descriptor = access.descriptor(change.childClass());
        Set<Long> deleted = new LinkedHashSet<>(change.delete());

        for (Long id : deleted) {
            Object child = find(change, parent, id, rules, crudService, access);
            rules.checkDelete(child);
            var collection = collection(parent, change);
            if (collection != null) {
                collection.remove(child);
            }
            crudService.delete(child);
        }

        for (ObjectNode data : change.save()) {
            JsonNode idNode = data.get("id");
            Long id = idNode == null || idNode.isNull() ? null : id(idNode, change.field());
            ObjectNode values = data.deepCopy();
            values.remove("id");
            values.remove(change.parentName());
            rejectNested(change.childClass(), values);

            Object child;
            if (id == null) {
                child = ObjectOperations.newInstance(change.childClass());
                rules.onNew(child);
            } else {
                if (deleted.contains(id)) {
                    throw new ValidationError("A record of " + change.field() + " is both saved and deleted");
                }
                child = find(change, parent, id, rules, crudService, access);
                rules.checkEdit(child);
            }
            access.patch(child, descriptor, values.toString());
            ObjectOperations.invokeSetMethod(child, change.parentName(), parent);

            Object target = child;
            rules.beforeSave(target);
            Object saved = rules.write(target, () -> id == null ? crudService.create(target) : crudService.update(target));
            rules.afterSave(saved);

            var collection = collection(parent, change);
            if (collection != null && id == null) {
                collection.add(saved);
            }
        }
    }

    /** The stored child of that id, only when it is a child of `parent` and the rules of the child let it be seen. */
    private static Object find(Change change, Object parent, Long id, CrudRuleSet rules, CrudService crudService, Access access) {
        var params = QueryParameters.with("id", id).setAutocreateSearcheableStrings(false);
        params.add(change.parentName(), parent);
        var restriction = rules.restriction();
        if (restriction != null) {
            params.setRestriction(restriction);
        }
        var found = crudService.find(change.childClass(), params);
        if (found.isEmpty()) {
            throw new ValidationError("Invalid record in " + change.field() + ": " + id);
        }
        Object child = found.getFirst();
        access.verify(child);
        return child;
    }

    /** Keeps the loaded collection of the parent in step, so cascades and the response see what was written. */
    @SuppressWarnings("unchecked")
    private static Collection<Object> collection(Object parent, Change change) {
        return (Collection<Object>) ObjectOperations.invokeGetMethod(parent, change.field());
    }

    private static void rejectNested(Class<?> childClass, ObjectNode values) {
        for (String name : values.propertyNames()) {
            if (isChanges(values.get(name))) {
                PropertyInfo info = ObjectOperations.getPropertyInfo(childClass, name);
                if (info != null && info.isCollection()) {
                    throw new ValidationError("Only one level of child records can be saved: " + name);
                }
            }
        }
    }

    private static boolean isChanges(JsonNode node) {
        return node != null && node.isObject() && !node.isEmpty()
                && node.propertyNames().stream().allMatch(key -> key.equals("save") || key.equals("delete"));
    }

    private static Iterable<JsonNode> array(JsonNode node, String key, String field) {
        JsonNode value = node.get(key);
        if (value == null || value.isNull()) {
            return List.of();
        }
        if (!value.isArray()) {
            throw new ValidationError("Invalid " + key + " of " + field);
        }
        return value;
    }

    private static Long id(JsonNode node, String field) {
        if (node.isIntegralNumber()) {
            return node.longValue();
        }
        if (node.isString()) {
            try {
                return Long.valueOf(node.stringValue());
            } catch (NumberFormatException e) {
                // reported below
            }
        }
        throw new ValidationError("Invalid id in " + field);
    }

    private static boolean isReadOnly(Field field) {
        var params = field.getParams();
        return List.of("readonly", "readOnly", "disabled").stream().anyMatch(name -> "true".equals(String.valueOf(params.get(name))));
    }

    private static Class<?> childClass(Field field, PropertyInfo info) {
        Class<?> type = info.getGenericType();
        Object declared = field.getParams().get("genericType");
        if (type == null && declared != null) {
            type = ObjectOperations.findClass(declared.toString());
        }
        if (type == null || !DomainUtils.isEntity(type)) {
            throw new ValidationError("The collection " + field.getName() + " cannot be written");
        }
        return type;
    }

    private static String parentName(Class<?> parentClass, Class<?> childClass, Field field) {
        Object declared = field.getParams().get("parentName");
        String name = declared != null ? declared.toString() : ObjectOperations.findParentPropertyName(parentClass, childClass);
        PropertyInfo info = ObjectOperations.getPropertyInfo(childClass, name);
        if (info == null || !info.getType().isAssignableFrom(parentClass)) {
            throw new ValidationError("The collection " + field.getName() + " cannot be written");
        }
        return name;
    }
}
