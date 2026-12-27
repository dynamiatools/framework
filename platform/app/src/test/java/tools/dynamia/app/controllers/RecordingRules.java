package tools.dynamia.app.controllers;

import tools.dynamia.crud.CrudRules;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.query.QueryParameters;

import java.util.ArrayList;
import java.util.List;

/** Records every hook it runs; refuses the ones named in {@code refused}. */
class RecordingRules implements CrudRules<Note> {

    final List<String> calls = new ArrayList<>();
    final List<String> refused = new ArrayList<>();
    private final String name;
    private final int order;

    RecordingRules() {
        this("", 0);
    }

    RecordingRules(String name, int order) {
        this.name = name;
        this.order = order;
    }

    @Override
    public Class<Note> getEntityClass() {
        return Note.class;
    }

    @Override
    public int getOrder() {
        return order;
    }

    private void record(String hook, Object detail) {
        calls.add(name + hook + (detail != null ? ":" + detail : ""));
        if (refused.contains(hook)) {
            throw new ValidationError(hook + " refused");
        }
    }

    @Override
    public void onQuery(QueryParameters params) {
        record("onQuery", null);
        params.add("owner", "mine");
    }

    @Override
    public void onNew(Note entity) {
        record("onNew", null);
        entity.setOwner("mine");
    }

    @Override
    public void checkEdit(Note entity) {
        record("checkEdit", entity.getOwner());
    }

    @Override
    public void checkDelete(Note entity) {
        record("checkDelete", entity.getId());
    }

    @Override
    public void beforeSave(Note entity) {
        record("beforeSave", entity.getOwner());
    }

    @Override
    public void afterSave(Note entity) {
        record("afterSave", null);
    }
}
