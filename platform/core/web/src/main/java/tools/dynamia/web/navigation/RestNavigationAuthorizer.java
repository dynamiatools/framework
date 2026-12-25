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

    /**
     * Whether a record written through the page may point to `reference`, an entity the client chose by its id. An
     * application with several tenants denies the references of another tenant.
     * <p>
     * `page` is null when the request has no page, as on the action endpoints of an entity.
     */
    default boolean isReferenceAllowed(Page page, Object reference) {
        return true;
    }
}
