package tools.dynamia.domain.queue;

import org.springframework.jdbc.datasource.DataSourceUtils;
import tools.dynamia.domain.jdbc.JdbcException;
import tools.dynamia.integration.queue.DynamiaQueue;
import tools.dynamia.integration.queue.QueueItem;
import tools.dynamia.integration.queue.QueueMessage;
import tools.dynamia.integration.queue.QueueStats;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link DynamiaQueue} stored in the {@code dyn_queue} table, with plain JDBC. Meant for MySQL 8, MariaDB 10.6,
 * PostgreSQL and H2 (it needs {@code FOR UPDATE SKIP LOCKED}). The scripts are in
 * {@code tools/dynamia/domain/queue/schema-*.sql}; {@link #initializeSchema()} runs the right one if the table is
 * missing.
 * <p>
 * Taking, completing and failing items use their own short transaction; enqueuing joins the current one.
 */
public class JdbcDynamiaQueue implements DynamiaQueue {

    private static final int PENDING = 0;
    private static final int FAILED = 1;
    private static final long BASE_RETRY_MILLIS = Duration.ofSeconds(30).toMillis();
    private static final long MAX_RETRY_MILLIS = Duration.ofHours(1).toMillis();

    private final DataSource dataSource;
    private final Clock clock;

    /**
     * @param dataSource the application data source
     */
    public JdbcDynamiaQueue(DataSource dataSource) {
        this(dataSource, Clock.systemUTC());
    }

    /**
     * @param dataSource the application data source
     * @param clock      source of the current time
     */
    public JdbcDynamiaQueue(DataSource dataSource, Clock clock) {
        this.dataSource = Objects.requireNonNull(dataSource);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Creates the table and its indexes if the table does not exist.
     */
    public void initializeSchema() {
        inTransaction(connection -> {
            var metadata = connection.getMetaData();
            for (String name : List.of("dyn_queue", "DYN_QUEUE")) {
                try (ResultSet tables = metadata.getTables(connection.getCatalog(), connection.getSchema(), name, null)) {
                    if (tables.next()) {
                        return null;
                    }
                }
            }
            String product = metadata.getDatabaseProductName().toLowerCase();
            String script = product.contains("mysql") || product.contains("maria") ? "schema-mysql.sql" : "schema-postgresql.sql";
            try (var input = JdbcDynamiaQueue.class.getResourceAsStream(script);
                 Statement statement = connection.createStatement()) {
                String content = new String(Objects.requireNonNull(input, script).readAllBytes(), StandardCharsets.UTF_8);
                for (String sql : content.split(";")) {
                    statement.execute(sql);
                }
            } catch (IOException e) {
                throw new JdbcException("Cannot read " + script, e);
            }
            return null;
        });
    }

    @Override
    public boolean enqueue(QueueMessage message) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            long now = clock.millis();
            long availableAt = now + message.delay().toMillis();
            // a savepoint keeps the caller transaction usable after a duplicate key (PostgreSQL aborts it otherwise)
            Savepoint savepoint = connection.getAutoCommit() ? null : connection.setSavepoint();
            try {
                update(connection, "INSERT INTO dyn_queue"
                                + " (queue_name, account_id, dedup_key, payload, max_attempts, available_at, created_at)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?)",
                        message.queue(), message.accountId(), message.key(), message.payload(), message.maxAttempts(),
                        availableAt, now);
                return true;
            } catch (SQLException e) {
                if (e.getSQLState() == null || !e.getSQLState().startsWith("23") || message.key() == null) {
                    throw e;
                }
                if (savepoint != null) {
                    connection.rollback(savepoint);
                }
                // a failed item with the same key starts over; a waiting one is left alone
                return update(connection, "UPDATE dyn_queue SET status = ?, attempts = 0, payload = ?, max_attempts = ?,"
                                + " available_at = ?, last_error = NULL"
                                + " WHERE queue_name = ? AND account_id = ? AND dedup_key = ? AND status = ?",
                        PENDING, message.payload(), message.maxAttempts(), availableAt,
                        message.queue(), message.accountId(), message.key(), FAILED) == 1;
            }
        } catch (SQLException e) {
            throw new JdbcException("Cannot enqueue in " + message.queue(), e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    @Override
    public int clearQueue(String queue) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            return update(connection, "DELETE FROM dyn_queue WHERE queue_name = ?", queue);
        } catch (SQLException e) {
            throw new JdbcException("Cannot clear " + queue, e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    @Override
    public boolean remove(String queue, long accountId, String key) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            return update(connection, "DELETE FROM dyn_queue WHERE queue_name = ? AND account_id = ? AND dedup_key = ?",
                    queue, accountId, key) > 0;
        } catch (SQLException e) {
            throw new JdbcException("Cannot remove from " + queue, e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    @Override
    public List<QueueItem> claim(String queue, int limit, Duration lease) {
        if (limit < 1) {
            return List.of();
        }
        return inTransaction(connection -> {
            long now = clock.millis();
            List<QueueItem> candidates = new ArrayList<>();
            try (PreparedStatement select = prepare(connection,
                    "SELECT id, account_id, dedup_key, payload, attempts, max_attempts FROM dyn_queue"
                            + " WHERE queue_name = ? AND status = ? AND available_at <= ?"
                            + " ORDER BY available_at, id LIMIT ? FOR UPDATE SKIP LOCKED",
                    queue, PENDING, now, limit);
                 ResultSet rows = select.executeQuery()) {
                while (rows.next()) {
                    candidates.add(new QueueItem(rows.getLong(1), queue, rows.getLong(2), rows.getString(3),
                            rows.getString(4), rows.getInt(5), rows.getInt(6)));
                }
            }

            List<QueueItem> claimed = new ArrayList<>(candidates.size());
            for (QueueItem item : candidates) {
                if (item.attempts() >= item.maxAttempts()) {
                    // its last worker never reported back
                    update(connection, "UPDATE dyn_queue SET status = ?, last_error = ? WHERE id = ?",
                            FAILED, "Lease expired on the last attempt", item.id());
                } else {
                    update(connection, "UPDATE dyn_queue SET attempts = ?, available_at = ? WHERE id = ?",
                            item.attempts() + 1, now + lease.toMillis(), item.id());
                    claimed.add(new QueueItem(item.id(), queue, item.accountId(), item.key(), item.payload(),
                            item.attempts() + 1, item.maxAttempts()));
                }
            }
            return claimed;
        });
    }

    // "attempts" in the conditions: a worker whose lease expired cannot touch an item claimed again by another one

    @Override
    public void complete(QueueItem item) {
        inTransaction(connection -> update(connection, "DELETE FROM dyn_queue WHERE id = ? AND attempts = ?",
                item.id(), item.attempts()));
    }

    @Override
    public void fail(QueueItem item, String error) {
        int status = item.attempts() >= item.maxAttempts() ? FAILED : PENDING;
        long delay = Math.min(MAX_RETRY_MILLIS, BASE_RETRY_MILLIS << Math.min(item.attempts() - 1, 20));
        String message = error != null && error.length() > 1000 ? error.substring(0, 1000) : error;
        inTransaction(connection -> update(connection,
                "UPDATE dyn_queue SET status = ?, available_at = ?, last_error = ? WHERE id = ? AND attempts = ?",
                status, clock.millis() + delay, message, item.id(), item.attempts()));
    }

    @Override
    public int retryFailed(String queue) {
        return inTransaction(connection -> update(connection,
                "UPDATE dyn_queue SET status = ?, attempts = 0, available_at = ? WHERE queue_name = ? AND status = ?",
                PENDING, clock.millis(), queue, FAILED));
    }

    @Override
    public QueueStats stats(String queue) {
        return inTransaction(connection -> {
            long pending = 0;
            long failed = 0;
            try (PreparedStatement select = prepare(connection,
                    "SELECT status, COUNT(*) FROM dyn_queue WHERE queue_name = ? GROUP BY status", queue);
                 ResultSet rows = select.executeQuery()) {
                while (rows.next()) {
                    if (rows.getInt(1) == FAILED) {
                        failed = rows.getLong(2);
                    } else {
                        pending = rows.getLong(2);
                    }
                }
            }
            return new QueueStats(pending, failed);
        });
    }

    private interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    private <T> T inTransaction(Work<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            int isolation = connection.getTransactionIsolation();
            // READ COMMITTED avoids MySQL gap locks that would make producers wait while items are claimed
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                T result = work.run(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(autoCommit);
                connection.setTransactionIsolation(isolation);
            }
        } catch (SQLException e) {
            throw new JdbcException("Queue operation failed", e);
        }
    }

    private static PreparedStatement prepare(Connection connection, String sql, Object... params) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        for (int i = 0; i < params.length; i++) {
            statement.setObject(i + 1, params[i]);
        }
        return statement;
    }

    private static int update(Connection connection, String sql, Object... params) throws SQLException {
        try (PreparedStatement statement = prepare(connection, sql, params)) {
            return statement.executeUpdate();
        }
    }
}
