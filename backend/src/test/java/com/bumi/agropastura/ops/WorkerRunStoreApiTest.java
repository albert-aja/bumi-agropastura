package com.bumi.agropastura.ops;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class WorkerRunStoreApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired WorkerRunStore store;
    @Autowired JdbcTemplate jdbc;

    private static final Instant FIRST = Instant.parse("2026-12-31T01:00:00Z");
    private static final Instant LATER = Instant.parse("2026-12-31T02:00:00Z");

    private WorkerRunStore.Row row() {
        return store.all().stream().filter(r -> r.worker().equals("Test.run")).findFirst().orElseThrow();
    }

    @Test
    void failureKeepsTheLastSuccess() {
        store.save("Test.run", FIRST, FIRST, true, null, "job-1", 0);
        store.save("Test.run", LATER, LATER, false, "IllegalStateException", "job-2", 3);
        assertEquals(FIRST, row().lastSuccessAt());
        assertEquals(LATER, row().lastFailureAt());
        assertEquals("IllegalStateException", row().lastError());
        assertEquals(3, row().failedItems());
    }

    /** With the restricted role on, a health call reads as bumi_api; no rows there would look like "all fine". */
    @Test
    void theRestrictedApiRoleCanRead() {
        store.save("Test.run", FIRST, FIRST, true, null, "job-1", 0);
        jdbc.execute("set local role bumi_api");
        assertEquals(FIRST, row().lastSuccessAt());
    }

    @Test
    void successClearsFailedItems() {
        store.save("Test.run", FIRST, FIRST, false, "IllegalStateException", "job-1", 3);
        store.save("Test.run", LATER, LATER, true, null, "job-2", 0);
        assertEquals(0, row().failedItems());
        assertEquals(LATER, row().lastSuccessAt());
        assertEquals(FIRST, row().lastFailureAt());
    }
}
