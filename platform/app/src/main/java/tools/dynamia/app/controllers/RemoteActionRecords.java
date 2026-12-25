package tools.dynamia.app.controllers;

import tools.dynamia.actions.ActionExecutionRequest;
import tools.dynamia.actions.ActionFlows;
import tools.dynamia.actions.RemoteAction;
import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.StringPojoParser;
import tools.dynamia.crud.ChildRecords;
import tools.dynamia.crud.actions.DeleteAction;
import tools.dynamia.crud.actions.SaveAction;
import tools.dynamia.crud.headless.HeadlessCrudRemoteAction;
import tools.dynamia.crud.headless.HeadlessRecords;
import tools.dynamia.domain.services.CrudService;
import tools.dynamia.integration.Containers;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.web.navigation.RestNavigationAuthorizer;
import tools.dynamia.web.navigation.RestNavigationContext;
import tools.dynamia.web.navigation.RestNavigationUpdateOperation;

import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * What an action request points to and writes, shared by the endpoints that check it.
 */
final class RemoteActionRecords {

    private RemoteActionRecords() {
    }

    /**
     * @param ids      every record the request, or the token it resumes, points to
     * @param original the request the flow started with: the one received, or the one the token carries
     * @param data     fields an action that is not headless will read by itself, whose references must be checked; or null
     */
    record Inspection(List<Object> ids, ActionExecutionRequest original, Map<String, Object> data) {
    }

    /**
     * Reads a request before it runs. The `dataType` of a data object of an action that is not headless is removed from
     * the request, so it cannot replace the entity resolved by the server.
     *
     * @throws tools.dynamia.actions.flow.FlowTokenException when the resume token is not valid here
     * @throws IllegalArgumentException                      when it points to too many records
     */
    static Inspection inspect(RemoteAction action, ActionExecutionRequest request) {
        boolean headless = action instanceof HeadlessCrudRemoteAction;
        boolean resuming = request.getResumeToken() != null && !request.getResumeToken().isBlank();
        var ids = new ArrayList<>();
        addId(ids, request.getDataId());
        ActionExecutionRequest original = request;
        if (resuming) {
            // verified here: an action that ignores the token must not receive the data unchecked
            Map<String, Object> carried = ActionFlows.verifyToken(request.getResumeToken(), action.getId()).data();
            addIds(ids, carried);
            original = new ActionExecutionRequest();
            if (carried.get("request") instanceof Map<?, ?> first) {
                original.setData(first.get("data"));
                original.setDataId(first.get("dataId") instanceof String id ? id : null);
                addId(ids, original.getDataId());
                addIds(ids, original.getData());
            }
        }
        // the answers of a headless flow are not records: its adapter reads only the original request
        Object data = resuming && (headless || !(request.getData() instanceof Map)) ? null : request.getData();
        addIds(ids, data);
        if (ids.size() > HeadlessCrudRemoteAction.MAX_BULK_IDS) {
            throw new IllegalArgumentException("An action accepts at most " + HeadlessCrudRemoteAction.MAX_BULK_IDS + " records");
        }
        Map<String, Object> fields = null;
        if (!headless && data instanceof Map<?, ?> map) {
            var clean = new LinkedHashMap<String, Object>();
            map.forEach((key, value) -> clean.put(String.valueOf(key), value));
            clean.remove("dataType");
            request.setData(clean);
            fields = clean;
        }
        return new Inspection(ids, original, fields);
    }

    /**
     * Records loaded by `find` and written like a REST `PATCH`, with every reference passed to `verifyReference`.
     */
    static HeadlessRecords records(BiFunction<Class<?>, Object, Object> find, Consumer<Object> verifyReference,
                                   ChildRecords.Access childAccess, Predicate<Boolean> canWrite) {
        return new HeadlessRecords() {
            @Override
            public boolean canWrite(boolean newRecord) {
                return canWrite.test(newRecord);
            }

            @Override
            public ChildRecords.Access childAccess() {
                return childAccess;
            }

            @Override
            public Object find(Class<?> entityClass, Object id, CrudService crudService) {
                return find.apply(entityClass, id);
            }

            @Override
            public void patch(Object entity, ViewDescriptor descriptor, Map<String, Object> data) {
                RestNavigationUpdateOperation.applyPatch(descriptor, entity, StringPojoParser.convertMapToJson(data), verifyReference);
            }
        };
    }

    /** Checks the references of the fields of `data` by writing them on a throwaway record. */
    static void verifyReferences(Class<?> entityClass, HeadlessRecords records, Map<String, Object> data) {
        if (data == null || Set.of("id", "ids", "dataId").containsAll(data.keySet())) {
            return;
        }
        Object blank = ObjectOperations.newInstance(entityClass);
        records.patch(blank, RestNavigationContext.getJsonFormDescriptor(entityClass, true), data);
    }

    /**
     * @return the write operations a built-in CRUD action performs, by the class of the action it serves; empty for any
     * other action
     */
    static List<RestNavigationAuthorizer.Operation> writes(RemoteAction action) {
        if (action instanceof HeadlessCrudRemoteAction headless) {
            if (headless.getDelegate() instanceof SaveAction) {
                return List.of(RestNavigationAuthorizer.Operation.CREATE, RestNavigationAuthorizer.Operation.UPDATE);
            }
            if (headless.getDelegate() instanceof DeleteAction) {
                return List.of(RestNavigationAuthorizer.Operation.DELETE);
            }
        }
        return List.of();
    }

    static Collection<RestNavigationAuthorizer> authorizers() {
        var authorizers = Containers.get().findObjects(RestNavigationAuthorizer.class);
        return authorizers != null ? authorizers : List.of();
    }

    private static void addIds(List<Object> ids, Object data) {
        if (data instanceof Map<?, ?> map) {
            addId(ids, map.get("id"));
            addId(ids, map.get("dataId"));
            if (map.get("ids") instanceof Collection<?> many) {
                ids.addAll(many);
            } else {
                addId(ids, map.get("ids"));
            }
            if (map.get("data") instanceof Collection<?> list) {
                ids.addAll(list);
            }
        } else if (data instanceof Collection<?> list) {
            ids.addAll(list);
        }
    }

    private static void addId(List<Object> ids, Object id) {
        if (id != null && !(id instanceof String text && text.isBlank())) {
            ids.add(id);
        }
    }
}
