package com.bumi.agropastura;

import com.bumi.agropastura.service.TelemetryRetentionWorker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class TechnicalRowRetentionTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID USER = UUID.fromString("b0000000-0000-0000-0000-000000000002");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txManager;
    @Autowired TelemetryRetentionWorker worker;

    final Timestamp old = Timestamp.from(Instant.now().minus(400, ChronoUnit.DAYS));
    final Timestamp recent = Timestamp.from(Instant.now().minus(10, ChronoUnit.DAYS));

    @Test
    void removesOldFinishedRows_andKeepsWhatIsStillNeeded() {
        long oldDone = job("zone", "done", old);
        long oldFailed = job("zone", "failed", old);
        long oldPending = job("zone", "pending", old);
        long recentDone = job("zone", "done", recent);
        long onlyDeviceRead = job("device", "done", old);

        String oldKey = idempotencyKey(old);
        String recentKey = idempotencyKey(recent);

        UUID published = event("published", old);
        UUID failed = event("failed", old);
        UUID recentlyPublished = event("published", recent);
        jdbc.update("insert into domain_event_consumptions (event_id, consumer_key) values (?, 't')", published);

        UUID sent = delivery("sent", old);
        UUID waiting = delivery("pending", old);
        UUID recentSent = delivery("sent", recent);

        worker.purgeTechnicalRows();

        assertThat(exists("calc_jobs", "id", oldDone)).isFalse();
        assertThat(exists("calc_jobs", "id", oldFailed)).isFalse();
        assertThat(exists("calc_jobs", "id", oldPending)).isTrue();
        assertThat(exists("calc_jobs", "id", recentDone)).isTrue();
        assertThat(exists("calc_jobs", "id", onlyDeviceRead)).isTrue();
        assertThat(exists("api_idempotency_keys", "idempotency_key", oldKey)).isFalse();
        assertThat(exists("api_idempotency_keys", "idempotency_key", recentKey)).isTrue();
        assertThat(exists("domain_events_outbox", "id", published)).isFalse();
        assertThat(exists("domain_event_consumptions", "event_id", published)).isFalse();
        assertThat(exists("domain_events_outbox", "id", failed)).isTrue();
        assertThat(exists("domain_events_outbox", "id", recentlyPublished)).isTrue();
        assertThat(exists("notification_deliveries", "id", sent)).isFalse();
        assertThat(exists("notification_deliveries", "id", waiting)).isTrue();
        assertThat(exists("notification_deliveries", "id", recentSent)).isTrue();

        jdbc.update("delete from calc_jobs where id in (?, ?)", oldPending, onlyDeviceRead);
        jdbc.update("delete from notification_deliveries where id = ?", waiting);
    }

    @Test
    void saysSoWhenOneNightIsNotEnough(CapturedOutput output) {
        idempotencyKey(old);
        idempotencyKey(old);
        var oneRowANight = new TelemetryRetentionWorker(jdbc, txManager, Clock.systemUTC(), 180, 180, 1, 1);

        oneRowANight.purgeTechnicalRows();

        assertThat(output).contains("api_idempotency_keys").contains("older rows remain");
        worker.purgeTechnicalRows();
    }

    private long job(String subjectType, String status, Timestamp at) {
        return jdbc.queryForObject("insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date,"
                        + " origin_date, reason, status, created_at) values (?, 'retention_test', ?, ?, current_date,"
                        + " current_date, 'manual', ?, ?) returning id", Long.class,
                FARM, subjectType, UUID.randomUUID(), status, at);
    }

    private String idempotencyKey(Timestamp at) {
        String key = UUID.randomUUID().toString();
        jdbc.update("insert into api_idempotency_keys (farm_id, user_id, endpoint, idempotency_key, request_hash,"
                + " response_status, response_body, created_at) values (?, ?, 'retention', ?, 'h', 200, '{}'::jsonb, ?)",
                FARM, USER, key, at);
        return key;
    }

    private UUID event(String status, Timestamp at) {
        return jdbc.queryForObject("insert into domain_events_outbox (organization_id, farm_id, event_type,"
                        + " aggregate_type, aggregate_id, payload, status, created_at, published_at, next_attempt_at)"
                        + " values (?, ?, 'RETENTION_TEST', 't', gen_random_uuid(), '{}'::jsonb, ?, ?, ?, 'infinity')"
                        + " returning id", UUID.class,
                ORG, FARM, status, at, status.equals("published") ? at : null);
    }

    private UUID delivery(String status, Timestamp at) {
        return jdbc.queryForObject("insert into notification_deliveries (event_id, farm_id, user_id, channel, address,"
                        + " title, body, route, status, expires_at, created_at, next_attempt_at)"
                        + " values (gen_random_uuid(), ?, ?, 'push', 'a', 't', 'b', 'r', ?, ?, ?, 'infinity')"
                        + " returning id", UUID.class, FARM, USER, status, at, at);
    }

    private boolean exists(String table, String column, Object value) {
        return jdbc.queryForObject("select exists (select 1 from " + table + " where " + column + " = ?)",
                Boolean.class, value);
    }
}
