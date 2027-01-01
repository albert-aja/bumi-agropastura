package com.bumi.agropastura.dashboard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.PriorityOrdered;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The owner dashboard reads every farm of an organization, so it must run on one connection: with a connection per
 * query, the tenant context is set and reset around each one and the page outlives the web client's 30 s timeout.
 * Read-only, against the seeded demo farm, and deliberately not transactional.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.security.db-rls-role=bumi_api",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.jobs.enabled=false"
})
@AutoConfigureMockMvc
@Import(OwnerDashboardReadPathTest.Counting.class)
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
class OwnerDashboardReadPathTest {

    private static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final AtomicInteger CONNECTIONS = new AtomicInteger();
    static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void ownerReadUsesOneConnection() throws Exception {
        UUID owner = jdbc.queryForObject("""
                select m.user_id from organization_memberships m join farms f on f.organization_id = m.organization_id
                 where f.id = ? and m.role = 'owner' order by m.user_id limit 1
                """, UUID.class, FARM);
        int farms = jdbc.queryForObject(
                "select count(*) from farms where organization_id = (select organization_id from farms where id = ?)",
                Integer.class, FARM);

        long started;
        int critical = jdbc.queryForObject("""
                select count(*) from anomaly_alerts where severity = 'CRITICAL' and status in ('OPEN', 'ACKNOWLEDGED')
                   and farm_id in (select id from farms where organization_id = (select organization_id from farms where id = ?))
                """, Integer.class, FARM);
        CONNECTIONS.set(0);
        STATEMENTS.clear();
        started = System.nanoTime();
        mvc.perform(get("/api/v1/farms/" + FARM + "/dashboards/owner")
                        .with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCriticalAlerts").value(critical));
        long ms = (System.nanoTime() - started) / 1_000_000;

        long context = STATEMENTS.stream().filter(s -> s.contains("set_config")).count();
        System.out.printf("OWNER-PROBE farms=%d ms=%d connections=%d statements=%d contextStatements=%d%n",
                farms, ms, CONNECTIONS.get(), STATEMENTS.size(), context);
        // the request's own lookups before the controller's transaction may take one more
        assertEquals(1, STATEMENTS.stream().filter(s -> s.contains("anomaly_alerts")).count(),
                "alert counts are read once for all farms");
        assertTrue(CONNECTIONS.get() <= 2, "connections checked out: " + CONNECTIONS.get());
    }

    @TestConfiguration
    static class Counting {
        @Bean
        static CountingPostProcessor countingPostProcessor() {
            return new CountingPostProcessor();
        }
    }

    /** Priority ordered, so it wraps the pool itself and also sees the tenant context statements. */
    static final class CountingPostProcessor implements BeanPostProcessor, PriorityOrdered {
        @Override
        public Object postProcessAfterInitialization(Object bean, String name) {
            if (!(bean instanceof DataSource target)) return bean;
            return new DelegatingDataSource(target) {
                @Override
                public Connection getConnection() throws SQLException {
                    CONNECTIONS.incrementAndGet();
                    return counting(super.getConnection());
                }
            };
        }

        @Override
        public int getOrder() {
            return HIGHEST_PRECEDENCE;
        }

        private static Connection counting(Connection conn) {
            return proxy(Connection.class, conn, (method, args, result) -> {
                if (result instanceof PreparedStatement ps) {
                    String sql = (String) args[0];
                    return proxy(PreparedStatement.class, ps, (m, a, r) -> record(m, sql, r));
                }
                if (result instanceof Statement st) {
                    return proxy(Statement.class, st,
                            (m, a, r) -> record(m, a == null || a.length == 0 ? "" : String.valueOf(a[0]), r));
                }
                return result;
            });
        }

        private static Object record(String method, String sql, Object result) {
            if (method.startsWith("execute")) STATEMENTS.add(sql);
            return result;
        }

        private interface After {
            Object apply(String method, Object[] args, Object result);
        }

        private static <T> T proxy(Class<T> type, T target, After after) {
            return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, method, args) -> {
                try {
                    return after.apply(method.getName(), args, method.invoke(target, args));
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }));
        }
    }
}
