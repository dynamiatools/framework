package tools.dynamia.integration.queue;

/**
 * @param pending items waiting or being processed
 * @param failed  items that used all their attempts
 */
public record QueueStats(long pending, long failed) {
}
