package tools.dynamia.app.controllers;

import tools.dynamia.domain.jpa.SimpleEntity;

/** Top level: entity classes are resolved by name, and nested ones are not. */
public class PageBook extends SimpleEntity {
    private String title;
    private PageAuthor author;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public PageAuthor getAuthor() {
        return author;
    }

    public void setAuthor(PageAuthor author) {
        this.author = author;
    }
}
