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

- Delivery is at least once: handlers must be idempotent. The lease must cover the whole claimed batch.
- Finished items are deleted, so the table only holds pending and failed work.
- Failed attempts wait 30 s, 1 min, 2 min... up to 1 h; with no attempts left the item stays as failed until
  `retryFailed` or until the same key is enqueued again.
- Indexes: `(queue_name, status, available_at, id)` to claim, unique `(queue_name, account_id, dedup_key)` against
  duplicates.
- Items without a key are never considered duplicates.
