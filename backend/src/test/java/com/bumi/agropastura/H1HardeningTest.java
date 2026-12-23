package com.bumi.agropastura;

import com.bumi.agropastura.security.TenantContext;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verification tests for Flyway baseline discovery and DB-level SET LOCAL tenant context / RLS. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class H1HardeningTest {

    static final UUID USER_OWNER = UUID.fromString("b0000000-0000-0000-0000-000000000001");
    static final UUID USER_OP_ALPHA = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @Test
    void flyway_discoversAllNineMigrationsWithBaseline009() {
        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .baselineOnMigrate(true)
                .baselineVersion("009")
                .sqlMigrationPrefix("")
                .sqlMigrationSeparator("_")
                .locations("filesystem:../supabase/migrations")
                .table("flyway_schema_history_verify")
                .load();

        List<String> versions = Arrays.stream(flyway.info().all())
                .map(MigrationInfo::getVersion)
                .map(Object::toString)
                .toList();

        assertTrue(versions.size() >= 9, "Expected 001..009 migrations, got " + versions);
        assertTrue(versions.contains("001"), "Missing 001");
        assertTrue(versions.contains("009"), "Missing 009");
    }

    @Test
    void tenantContext_propagatesUserIdToPostgresAuthUidAndCleansUp() throws Exception {
        try {
            TenantContext.setUserId(USER_OP_ALPHA);
            try (var conn = dataSource.getConnection();
                 var st = conn.createStatement();
                 var rs = st.executeQuery("select auth.uid()")) {
                assertTrue(rs.next());
                assertEquals(USER_OP_ALPHA, rs.getObject(1, UUID.class));
            }
        } finally {
            TenantContext.clear();
        }
        assertNull(TenantContext.currentUserId());
    }

    @Test
    void dbRlsUnderAuthenticatedRole_isolatesAlphaOperatorFromBravo() {
        // Scratch DB creates bare `authenticated` role without Supabase's default table grants; grant inside rolled-back tx.
        jdbc.execute("grant select on farms, organizations, organization_memberships, farm_memberships to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("select set_config('request.jwt.claim.sub', '" + USER_OP_ALPHA + "', true)");
        assertEquals(1, jdbc.queryForObject("select count(*) from farms", Integer.class));

        jdbc.execute("select set_config('request.jwt.claim.sub', '" + USER_OWNER + "', true)");
        assertEquals(2, jdbc.queryForObject("select count(*) from farms", Integer.class));
    }

    @Test
    void mockMvcFilter_clearsTenantContextAfterRequest() throws Exception {
        mvc.perform(get("/api/v1/farms")
                        .with(jwt().jwt(j -> j.subject(USER_OP_ALPHA.toString()))))
                .andExpect(status().isOk());
        assertNull(TenantContext.currentUserId());
    }
}
