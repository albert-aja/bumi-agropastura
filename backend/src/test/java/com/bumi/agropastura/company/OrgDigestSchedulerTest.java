package com.bumi.agropastura.company;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Multi-instance advisory lock checks for {@link OrgDigestScheduler}. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class OrgDigestSchedulerTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    @Test
    void skipsCleanlyWhenAnotherInstanceHoldsLock_thenRunsOnceReleased() throws SQLException {
        DataSource dataSource = jdbc.getDataSource();
        AtomicInteger runs = new AtomicInteger();
        OrgDigestService service = mock(OrgDigestService.class);
        when(service.runDueSchedules()).thenAnswer(inv -> runs.incrementAndGet());

        OrgDigestScheduler scheduler = new OrgDigestScheduler(service, dataSource);

        try (Connection holder = dataSource.getConnection()) {
            assertTrue(tryLock(holder, OrgDigestScheduler.DIGEST_LOCK_KEY));
            try {
                assertFalse(scheduler.tryRunDueSchedules());
                assertEquals(0, runs.get());
                scheduler.checkDueDigests();
                assertEquals(0, runs.get());
            } finally {
                unlock(holder, OrgDigestScheduler.DIGEST_LOCK_KEY);
            }
        }

        assertTrue(scheduler.tryRunDueSchedules());
        assertEquals(1, runs.get());
    }

    private static boolean tryLock(Connection conn, long key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("select pg_try_advisory_lock(?)")) {
            ps.setLong(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    private static void unlock(Connection conn, long key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("select pg_advisory_unlock(?)")) {
            ps.setLong(1, key);
            ps.executeQuery();
        }
    }
}

