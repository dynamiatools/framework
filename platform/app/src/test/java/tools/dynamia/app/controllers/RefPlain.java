package tools.dynamia.app.controllers;

import tools.dynamia.commons.Identifiable;

public class RefPlain implements Identifiable<Long> {
    private Long id;
    private String internalNote = "internal";

    public RefPlain() {
    }

    RefPlain(long id) {
        this.id = id;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    public String getInternalNote() {
        return internalNote;
    }

    @Override
    public String toString() {
        return "Record " + id;
    }
}
