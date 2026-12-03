# DynamiaQueue

Basic persistent work queue. Contract in `tools.dynamia.integration.queue` (module `integration`), JDBC storage in
`tools.dynamia.domain.queue` (module `domain`).

```java
@Bean
DynamiaQueue dynamiaQueue(DataSource dataSource) {
    var queue = new JdbcDynamiaQueue(dataSource);
    queue.initializeSchema(); // or run schema-mysql.sql / schema-postgresql.sql with your migration tool
    return queue;
}

// producer, inside the business transaction
queue.enqueue(QueueMessage.of("einvoice", accountId, saleId.toString(), null));

// consumer, called by a scheduled task; run each item as item.accountId()
queue.process("einvoice", 20, Duration.ofMinutes(10), item -> send(item));
```

Shorter forms for messages without account or key:

```java
QueueMessage.of("cleanup");                      // just a signal
QueueMessage.of("mail", payload);                // no account, no key
QueueMessage.of("mail", "welcome-15", payload);  // no account, with key
QueueMessage.of("einvoice", accountId, payload); // account, no key
QueueMessage.of("mail").withKey("k").withDelay(Duration.ofMinutes(5));

// or everything step by step; without withQueue it goes to the "default" queue
QueueMessage.of()
        .withQueue("einvoice")
        .withAccount(accountId)
        .withKey(saleId)
        .withPayload(json)
        .withMaxAttempts(10);
```

To make work crash safe, enqueue it with a delay before doing it and `remove(queue, accountId, key)` it on success.

`clearQueue(queue)` removes everything in a queue, for every account; it cannot be undone.

- Delivery is at least once: handlers must be idempotent. The lease must cover the whole claimed batch.
- Finished items are deleted, so the table only holds pending and failed work.
- Failed attempts wait 30 s, 1 min, 2 min... up to 1 h; with no attempts left the item stays as failed until
  `retryFailed` or until the same key is enqueued again.
- Indexes: `(queue_name, status, available_at, id)` to claim, unique `(queue_name, account_id, dedup_key)` against
  duplicates.
- Items without a key are never considered duplicates.
