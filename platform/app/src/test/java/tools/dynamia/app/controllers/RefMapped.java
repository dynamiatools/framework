package tools.dynamia.app.controllers;

import tools.dynamia.commons.Mappable;

import java.util.Map;

public class RefMapped extends RefPlain implements Mappable {
    public RefMapped() {
    }

    RefMapped(long id) {
        super(id);
    }

    @Override
    public Map<String, Object> toMap() {
        return Map.of("code", "B");
    }
}
