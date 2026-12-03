package tools.dynamia.integration.queue;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/**
 * Basic persistent work queue.
 * <p>
 * Delivery is <b>at least once</b>: if a worker dies or takes longer than its lease, the item is delivered again, so
 * handlers must tolerate repetitions. Finished items are removed. Handlers receive the account of each item and are
 * responsible for running as that account.
 */
public interface DynamiaQueue {

    /**
     * Adds an item. It takes part in the current transaction, if any.
     *
     * @return false if an item with the same key is already waiting
     */
    boolean enqueue(QueueMessage message);

    /**
     * Takes up to {@code limit} available items, hidden from other workers while the lease lasts.
     */
    List<QueueItem> claim(String queue, int limit, Duration lease);

    /**
     * Removes a finished item.
     */
    void complete(QueueItem item);

    /**
     * Schedules a new attempt with an increasing delay, or marks the item as failed if it has none left.
     */
    void fail(QueueItem item, String error);

    /**
     * Removes the item with the given key, waiting or failed, for work that no longer needs to be done. It takes part
     * in the current transaction, if any.
     *
     * @return false if there was no such item
     */
    boolean remove(String queue, long accountId, String key);

    /**
     * Removes every item of a queue, waiting, being processed or failed. It cannot be undone. It takes part in the
     * current transaction, if any.
     *
     * @return the number of items removed
     */
    int clearQueue(String queue);

    /**
     * Makes the failed items of a queue available again.
     *
     * @return the number of items
     */
    int retryFailed(String queue);

    /**
     * @return the number of waiting and failed items of a queue
     */
    QueueStats stats(String queue);

    /**
     * Claims a batch and runs the handler for each item, completing it or recording its failure.
     * The lease must cover the whole batch.
     *
     * @return the number of items completed
     */
    default int process(String queue, int limit, Duration lease, Consumer<QueueItem> handler) {
        int completed = 0;
        for (QueueItem item : claim(queue, limit, lease)) {
            try {
                handler.accept(item);
            } catch (Exception e) {
                fail(item, e.toString());
                continue;
            }
            complete(item);
            completed++;
        }
        return completed;
    }
}
