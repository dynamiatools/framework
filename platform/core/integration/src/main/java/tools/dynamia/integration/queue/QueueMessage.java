package tools.dynamia.integration.queue;

import java.time.Duration;
import java.util.Objects;

/**
 * Something to put in a {@link DynamiaQueue}.
 *
 * @param queue       queue name, up to 60 characters
 * @param accountId   owner account, 0 if it belongs to none
 * @param key         optional; while an item with the same queue, account and key waits, enqueuing it again does nothing
 * @param payload     optional free text (an id, JSON...)
 * @param delay       time to wait before the first attempt
 * @param maxAttempts attempts before the item is marked as failed
 */
public record QueueMessage(String queue, long accountId, String key, String payload, Duration delay, int maxAttempts) {

    public static final int DEFAULT_MAX_ATTEMPTS = 5;

    public QueueMessage {
        Objects.requireNonNull(queue, "queue");
        if (queue.isBlank() || queue.length() > 60) {
            throw new IllegalArgumentException("queue name must have 1 to 60 characters");
        }
        if (key != null && key.length() > 120) {
            throw new IllegalArgumentException("key must have up to 120 characters");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
        delay = delay != null ? delay : Duration.ZERO;
    }

    /**
     * @return a message without delay and with {@link #DEFAULT_MAX_ATTEMPTS}
     */
    public static QueueMessage of(String queue, long accountId, String key, String payload) {
        return new QueueMessage(queue, accountId, key, payload, Duration.ZERO, DEFAULT_MAX_ATTEMPTS);
    }

    /**
     * @return a copy that waits the given time before the first attempt
     */
    public QueueMessage withDelay(Duration delay) {
        return new QueueMessage(queue, accountId, key, payload, delay, maxAttempts);
    }

    /**
     * @return a copy with the given number of attempts
     */
    public QueueMessage withMaxAttempts(int maxAttempts) {
        return new QueueMessage(queue, accountId, key, payload, delay, maxAttempts);
    }
}
