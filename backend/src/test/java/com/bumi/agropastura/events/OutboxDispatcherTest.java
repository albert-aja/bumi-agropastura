package com.bumi.agropastura.events;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Commits real rows (the dispatcher's locking needs real transactions) and deletes them afterwards. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Import(OutboxDispatcherTest.Handlers.class)
class OutboxDispatcherTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final String TYPE = "OUTBOX_TEST_EVENT";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    static final class Recorder implements DomainEventHandler {
        final List<UUID> handled = new ArrayList<>();
        final Set<UUID> failing = new HashSet<>();

        @Override
        public String consumerKey() {
            return "test.recorder";
        }

        @Override
        public boolean handles(String eventType) {
            return TYPE.equals(eventType);
        }

        @Override
        public void handle(DomainEvent event) {
            if (failing.contains(event.aggregateId())) throw new IllegalStateException("boom");
            handled.add(event.aggregateId());
        }
    }

    @TestConfiguration
    static class Handlers {
        @Bean
        Recorder recorder() {
            return new Recorder();
        }
    }

    @Autowired DomainEventPublisher publisher;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired Recorder recorder;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager txm;

    private final List<UUID> published = new ArrayList<>();

    @BeforeEach
    void reset() {
        recorder.handled.clear();
        recorder.failing.clear();
    }

    @AfterEach
    void cleanUp() {
        for (UUID a : published) {
            jdbc.update("delete from domain_event_consumptions where event_id in "
                    + "(select id from domain_events_outbox where aggregate_id = ?)", a);
            jdbc.update("delete from domain_events_outbox where aggregate_id = ?", a);
        }
    }

    private UUID publish() {
        UUID aggregate = UUID.randomUUID();
        published.add(aggregate);
        new TransactionTemplate(txm).executeWithoutResult(s ->
                publisher.publish(FARM, TYPE, "test", aggregate, Map.of("n", 1)));
        return aggregate;
    }

    private Map<String, Object> row(UUID aggregate) {
        return jdbc.queryForMap("select * from domain_events_outbox where aggregate_id = ?", aggregate);
    }

    private long count(UUID aggregate) {
        return jdbc.queryForObject("select count(*) from domain_events_outbox where aggregate_id = ?", Long.class,
                aggregate);
    }

    @Test
    void aRolledBackTransactionLeavesNoEvent() {
        UUID aggregate = UUID.randomUUID();
        published.add(aggregate);
        new TransactionTemplate(txm).executeWithoutResult(s -> {
            publisher.publish(FARM, TYPE, "test", aggregate, Map.of());
            s.setRollbackOnly();
        });
        assertEquals(0, count(aggregate));
    }

    @Test
    void publishingNeedsATransaction_andTheSameFactIsStoredOnce() {
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,
                () -> publisher.publish(FARM, TYPE, "test", UUID.randomUUID(), Map.of()));
        UUID aggregate = publish();
        new TransactionTemplate(txm).executeWithoutResult(s ->
                publisher.publish(FARM, TYPE, "test", aggregate, Map.of()));
        assertEquals(1, count(aggregate));
        assertNotNull(row(aggregate).get("organization_id"), "taken from the farm");
    }

    @Test
    void aPendingEventIsHandledAndMarkedPublished() {
        UUID aggregate = publish();
        dispatcher.dispatchOnce(100);
        assertEquals(List.of(aggregate), recorder.handled);
        assertEquals("published", row(aggregate).get("status"));
        assertNotNull(row(aggregate).get("published_at"));
    }

    @Test
    void aRowLockedByAnotherDispatcherIsSkipped() throws Exception {
        UUID locked = publish(), free = publish();
        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (PreparedStatement p = other.prepareStatement(
                    "select id from domain_events_outbox where aggregate_id = ? for update")) {
                p.setObject(1, locked);
                p.executeQuery().close();
                dispatcher.dispatchOnce(100);
            } finally {
                other.rollback();
            }
        }
        assertEquals(List.of(free), recorder.handled);
        assertEquals("pending", row(locked).get("status"));
    }

    @Test
    void redeliveryDoesNotRunAConsumerTwice() {
        UUID aggregate = publish();
        dispatcher.dispatchOnce(100);
        jdbc.update("update domain_events_outbox set status = 'pending', published_at = null where aggregate_id = ?",
                aggregate);
        dispatcher.dispatchOnce(100);
        assertEquals(List.of(aggregate), recorder.handled);
        assertEquals("published", row(aggregate).get("status"));
    }

    @Test
    void aFailingHandlerBacksOffThenFails_withoutHoldingBackOtherEvents() {
        UUID bad = publish(), good = publish();
        recorder.failing.add(bad);
        dispatcher.dispatchOnce(100);

        assertEquals(List.of(good), recorder.handled);
        assertEquals("published", row(good).get("status"));
        Map<String, Object> r = row(bad);
        assertEquals("pending", r.get("status"));
        assertEquals(1, r.get("attempt_count"));
        assertEquals("boom", r.get("last_error"));
        assertTrue(jdbc.queryForObject("select next_attempt_at > now() from domain_events_outbox "
                + "where aggregate_id = ?", Boolean.class, bad));
        assertEquals(0, jdbc.queryForObject("select count(*) from domain_event_consumptions c join "
                + "domain_events_outbox o on o.id = c.event_id where o.aggregate_id = ?", Long.class, bad));

        for (int i = 1; i < OutboxDispatcher.MAX_ATTEMPTS; i++) {
            jdbc.update("update domain_events_outbox set next_attempt_at = now() - interval '1 second' "
                    + "where aggregate_id = ?", bad);
            dispatcher.dispatchOnce(100);
        }
        assertEquals("failed", row(bad).get("status"));
        assertEquals(OutboxDispatcher.MAX_ATTEMPTS, row(bad).get("attempt_count"));
    }

    @Test
    void anAuthenticatedUserSeesNothingOfEitherTable() {
        publish();
        dispatcher.dispatchOnce(100);
        new TransactionTemplate(txm).executeWithoutResult(s -> {
            jdbc.execute("grant select on domain_events_outbox, domain_event_consumptions to authenticated");
            jdbc.execute("set local role authenticated");
            assertEquals(0, jdbc.queryForObject("select count(*) from domain_events_outbox", Long.class));
            assertEquals(0, jdbc.queryForObject("select count(*) from domain_event_consumptions", Long.class));
            s.setRollbackOnly();
        });
    }
}
