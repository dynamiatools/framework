package tools.dynamia.domain;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.dynamia.domain.queue.JdbcDynamiaQueue;
import tools.dynamia.integration.queue.QueueItem;
import tools.dynamia.integration.queue.QueueMessage;
import tools.dynamia.integration.queue.QueueStats;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcDynamiaQueueTest {

    private static final Duration LEASE = Duration.ofMinutes(5);

    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private JdbcDataSource dataSource;
    private JdbcDynamiaQueue queue;

    @BeforeEach
    void setUp() {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        queue = new JdbcDynamiaQueue(dataSource, new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        });
        queue.initializeSchema();
        queue.initializeSchema();
    }

    @Test
    void claimedItemsAreHiddenAndCompletedOnesRemoved() {
        assertTrue(queue.enqueue(QueueMessage.of("invoices", 7, "1", "payload")));
        assertFalse(queue.enqueue(QueueMessage.of("invoices", 7, "1", "again")));
        assertTrue(queue.enqueue(QueueMessage.of("invoices", 8, "1", "other account")));

        var items = queue.claim("invoices", 10, LEASE);

        assertEquals(2, items.size());
        assertEquals("payload", items.get(0).payload());
        assertTrue(queue.claim("invoices", 10, LEASE).isEmpty());
        items.forEach(queue::complete);
        assertEquals(new QueueStats(0, 0), queue.stats("invoices"));
    }

    @Test
    void failuresAreRetriedLaterUntilNoAttemptsAreLeft() {
        queue.enqueue(QueueMessage.of("invoices", 7, "1", null).withMaxAttempts(2));

        queue.process("invoices", 1, LEASE, item -> {
            throw new IllegalStateException("boom");
        });
        assertTrue(queue.claim("invoices", 1, LEASE).isEmpty());

        now = now.plusSeconds(31);
        queue.fail(queue.claim("invoices", 1, LEASE).get(0), "boom");

        assertEquals(new QueueStats(0, 1), queue.stats("invoices"));
        assertTrue(queue.enqueue(QueueMessage.of("invoices", 7, "1", null)));
        assertEquals(new QueueStats(1, 0), queue.stats("invoices"));
    }

    @Test
    void expiredLeasesAreDeliveredAgainAndTheOldWorkerCannotRemoveThem() {
        queue.enqueue(QueueMessage.of("invoices", 7, "1", null));
        QueueItem slow = queue.claim("invoices", 1, LEASE).get(0);

        now = now.plus(LEASE).plusSeconds(1);
        assertEquals(1, queue.claim("invoices", 1, LEASE).size());
        queue.complete(slow);

        assertEquals(new QueueStats(1, 0), queue.stats("invoices"));
    }

    @Test
    void shortFactoriesPutEachValueInItsPlace() {
        var base = QueueMessage.of("q", 7, "k", "p");

        assertEquals(QueueMessage.of("q", 0, null, null), QueueMessage.of("q"));
        assertEquals(QueueMessage.of("q", 0, null, "p"), QueueMessage.of("q", "p"));
        assertEquals(QueueMessage.of("q", 0, "k", "p"), QueueMessage.of("q", "k", "p"));
        assertEquals(QueueMessage.of("q", 7, null, "p"), QueueMessage.of("q", 7, "p"));
        assertEquals(base, QueueMessage.of("q").withAccount(7).withKey("k").withPayload("p"));
        assertEquals(base, QueueMessage.of().withQueue("q").withAccount(7).withKey("k").withPayload("p"));
        assertEquals(QueueMessage.DEFAULT_QUEUE, QueueMessage.of().queue());
    }

    @Test
    void removeTakesOutOnlyTheItemOfThatAccountAndKey() {
        queue.enqueue(QueueMessage.of("invoices", 7, "1", null));
        queue.enqueue(QueueMessage.of("invoices", 8, "1", null));

        assertTrue(queue.remove("invoices", 7, "1"));
        assertFalse(queue.remove("invoices", 7, "1"));
        assertEquals(new QueueStats(1, 0), queue.stats("invoices"));
    }

    @Test
    void clearQueueEmptiesOnlyThatQueue() {
        queue.enqueue(QueueMessage.of("invoices", 7, "1", null));
        queue.enqueue(QueueMessage.of("invoices", 8, "2", null));
        queue.enqueue(QueueMessage.of("mail", 7, "1", null));
        queue.claim("invoices", 1, LEASE);

        assertEquals(2, queue.clearQueue("invoices"));
        assertEquals(new QueueStats(0, 0), queue.stats("invoices"));
        assertEquals(new QueueStats(1, 0), queue.stats("mail"));
    }

    @Test
    void duplicatesDoNotBreakTheCallerTransaction() {
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        transaction.executeWithoutResult(status -> {
            queue.enqueue(QueueMessage.of("invoices", 7, "1", null));
            queue.enqueue(QueueMessage.of("invoices", 7, "1", null));
            queue.enqueue(QueueMessage.of("invoices", 7, "2", null));
        });

        assertEquals(new QueueStats(2, 0), queue.stats("invoices"));
    }
}
