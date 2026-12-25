package tools.dynamia.actions.flow;

/**
 * Where the flow running on the current thread was started, for example a page. The server binds it, never the client:
 * resume tokens signed inside a scope are only valid inside the same scope, and tokens signed outside any scope are only
 * valid outside.
 */
public final class FlowScope {

    private static final ScopedValue<String> CURRENT = ScopedValue.newInstance();

    private FlowScope() {
    }

    /** @return the scope of the current thread, or null */
    public static String current() {
        return CURRENT.isBound() ? CURRENT.get() : null;
    }

    /** Runs an operation inside a scope. */
    public static <R, X extends Throwable> R call(String scope, ScopedValue.CallableOp<R, X> operation) throws X {
        return ScopedValue.where(CURRENT, scope).call(operation);
    }
}
