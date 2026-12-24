package tools.dynamia.web.navigation;

import tools.dynamia.navigation.Page;

/**
 * Decides whether the current user may write through the REST navigation API. Access to the page is checked before by
 * {@link tools.dynamia.navigation.NavigationRestrictions}; implementations add the per operation rule (the equivalent of the
 * New, Edit and Delete action permissions). Register implementations as beans: every one must allow the operation.
 * With no implementation every write is allowed, as before.
 */
public interface RestNavigationAuthorizer {

    enum Operation {CREATE, UPDATE, DELETE}

    boolean isAllowed(Page page, Operation operation);
}
