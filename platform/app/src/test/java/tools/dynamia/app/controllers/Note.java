package tools.dynamia.app.controllers;

import tools.dynamia.commons.Identifiable;

public class Note implements Identifiable<Long> {
    private Long id;
    private String owner;
    private String title;

    public Note() {
    }

    Note(long id, String owner) {
        this.id = id;
        this.owner = owner;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }
}
