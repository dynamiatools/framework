package tools.dynamia.web.navigation;

import tools.dynamia.commons.Identifiable;

/** A record of a tree: it has a parent of its own type. */
public class Category implements Identifiable<Long> {
    private Long id;
    private String name;
    private Category parent;

    public Category() {
    }

    Category(Long id, String name, Category parent) {
        this.id = id;
        this.name = name;
        this.parent = parent;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Category getParent() {
        return parent;
    }

    public void setParent(Category parent) {
        this.parent = parent;
    }
}
