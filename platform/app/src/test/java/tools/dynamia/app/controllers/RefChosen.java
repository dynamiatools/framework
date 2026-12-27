package tools.dynamia.app.controllers;

import tools.dynamia.domain.EntityReference;
import tools.dynamia.domain.Referenceable;

public class RefChosen extends RefPlain implements Referenceable<Long> {
    public RefChosen() {
    }

    RefChosen(long id) {
        super(id);
    }

    @Override
    public EntityReference<Long> toEntityReference() {
        var reference = new EntityReference<>(getId(), RefChosen.class.getName(), toString());
        reference.addAttribute("code", "A");
        return reference;
    }
}
