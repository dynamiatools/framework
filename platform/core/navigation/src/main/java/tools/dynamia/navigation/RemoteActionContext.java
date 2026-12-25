package tools.dynamia.navigation;

/**
 * Tells code running on the current thread that it serves a remote action call, and from which page.
 * <p>
 * A client of the REST API has no current page in its session, so restrictions (for example an
 * {@code ActionRestriction}) that decide by page must ask here instead of the {@link NavigationManager}. There are three
 * cases:
 * <pre>{@code
 * if (!RemoteActionContext.isRemote()) {
 *     page = NavigationManager.getCurrent().getCurrentPage();   // a screen of the application
 * } else {
 *     page = RemoteActionContext.currentPage();                 // null: remote call without page
 * }
 * }</pre>
 * The binding is scoped to the call: it is gone when it returns or throws, and it is not inherited by threads started
 * inside it (background jobs).
 */
public final class RemoteActionContext {

    private static final ScopedValue<RemoteActionContext> CURRENT = ScopedValue.newInstance();

    private final Page page;

    private RemoteActionContext(Page page) {
        this.page = page;
    }

    /** @return whether the current thread serves a remote action call */
    public static boolean isRemote() {
        return CURRENT.isBound();
    }

    /** @return the page of the remote action call; null when the call has no page, or when it is not a remote call */
    public static Page currentPage() {
        return CURRENT.isBound() ? CURRENT.get().page : null;
    }

    /**
     * Runs an operation as a remote action call.
     *
     * @param page the page the call comes from, resolved by the server; may be null
     */
    public static <R, X extends Throwable> R call(Page page, ScopedValue.CallableOp<R, X> operation) throws X {
        return ScopedValue.where(CURRENT, new RemoteActionContext(page)).call(operation);
    }
}
