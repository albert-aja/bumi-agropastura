package com.bumi.agropastura.setup;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Committed fixtures so two threads actually contend on SELECT ... FOR UPDATE. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class CompanyConcurrencyTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired CompanyService companies;
    @Autowired JdbcTemplate jdbc;

    UUID user1, user2;
    String code, hash;

    @BeforeEach
    void setup() {
        user1 = UUID.randomUUID();
        user2 = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?), (?)", user1, user2);
        code = SetupCodes.generate();
        hash = SetupCodes.hash(code);
        jdbc.update("insert into setup_codes (code_hash, note, expires_at) values (?, 'race', ?)",
                hash, OffsetDateTime.now(ZoneOffset.UTC).plusDays(1));
    }

    @AfterEach
    void cleanup() {
        List<UUID> orgIds = jdbc.queryForList(
                "select organization_id from setup_codes where code_hash = ? and organization_id is not null",
                UUID.class, hash);
        jdbc.update("delete from setup_codes where code_hash = ?", hash);
        for (UUID orgId : orgIds) {
            jdbc.update("delete from org_module_configs where organization_id = ?", orgId);
            jdbc.update("delete from organization_memberships where organization_id = ?", orgId);
            // the new organization also gets an append-only config pin; only this cleanup may remove it
            jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
                try (var st = c.createStatement()) {
                    st.execute("set session_replication_role = replica");
                    st.execute("delete from calc_config_versions where organization_id = '" + orgId + "'");
                    st.execute("set session_replication_role = origin");
                }
                return null;
            });
            jdbc.update("delete from organizations where id = ?", orgId);
        }
        jdbc.update("delete from auth.users where id in (?, ?)", user1, user2);
    }

    @Test
    void redeem_twoUsersAtOnce_oneWins() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Object> task1 = () -> attempt(user1, "PT One", ready, go);
            Callable<Object> task2 = () -> attempt(user2, "PT Two", ready, go);
            Future<Object> f1 = pool.submit(task1);
            Future<Object> f2 = pool.submit(task2);
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            List<Object> results = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
            long wins = results.stream().filter(UUID.class::isInstance).count();
            long refusals = results.stream().filter(r -> r instanceof SetupException se
                    && "SETUP_CODE_INVALID".equals(se.code())).count();
            assertEquals(1, wins, "expected exactly one winner, got " + results);
            assertEquals(1, refusals, "expected exactly one refusal, got " + results);
        } finally {
            pool.shutdownNow();
        }
    }

    private Object attempt(UUID userId, String name, CountDownLatch ready, CountDownLatch go) {
        ready.countDown();
        try {
            go.await(5, TimeUnit.SECONDS);
            return companies.redeem(code, name, userId);
        } catch (SetupException e) {
            return e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
