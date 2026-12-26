package tools.dynamia.web.navigation;

import tools.dynamia.crud.ChildRecords;
import tools.dynamia.viewers.ViewDescriptor;

import java.util.function.Consumer;

/**
 * Child records of a master-detail form written like a REST `PATCH`: only the fields of their form descriptor, and every
 * record they point to (and every stored child) passed to `verifyReference`.
 *
 * @param verifyReference fails to deny a record, see {@link RestNavigationContext#verifyReference}
 */
public record RestChildAccess(Consumer<Object> verifyReference) implements ChildRecords.Access {

    @Override
    public ViewDescriptor descriptor(Class<?> childClass) {
        return RestNavigationContext.getJsonFormDescriptor(childClass, true);
    }

    @Override
    public void patch(Object child, ViewDescriptor descriptor, String json) {
        RestNavigationUpdateOperation.applyPatch(descriptor, child, json, verifyReference);
    }

    @Override
    public void verify(Object stored) {
        verifyReference.accept(stored);
    }
}
