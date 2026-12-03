package tools.dynamia.integration.queue;

/**
 * An item taken from a {@link DynamiaQueue}. {@code attempts} counts this one.
 */
public record QueueItem(long id, String queue, long accountId, String key, String payload, int attempts, int maxAttempts) {
}
