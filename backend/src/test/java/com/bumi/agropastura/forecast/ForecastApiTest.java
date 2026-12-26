package com.bumi.agropastura.forecast;

import org.junit.jupiter.api.BeforeEach;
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

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Integration tests for H3 Slice 10: range forecasts and unusual-value risk flags. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ForecastApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private UUID orgA, orgB, farmA, farmB, supervisorA, sensorsOnlyA, operatorA, outsiderB;

    @BeforeEach
    void fixtures() {
        orgA = UUID.randomUUID();
        orgB = UUID.randomUUID();
        farmA = UUID.randomUUID();
        farmB = UUID.randomUUID();
        supervisorA = UUID.randomUUID();
        sensorsOnlyA = UUID.randomUUID();
        operatorA = UUID.randomUUID();
        outsiderB = UUID.randomUUID();

        for (UUID u : new UUID[]{supervisorA, sensorsOnlyA, operatorA, outsiderB}) {
            jdbc.update("insert into auth.users (id, email) values (?, ?)", u, u + "@test.local");
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')", orgA, orgB);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'FA', 'Farm A'), (?, ?, 'FB', 'Farm B')",
                farmA, orgA, farmB, orgB);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, supervisorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, sensorsOnlyA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgA, operatorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgB, outsiderB);

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop'])", farmA, supervisorA);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['sensors'])", farmA, sensorsOnlyA);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['crop'])", farmA, operatorA);
    }

    @Test
    void returnsInsufficientHistoryAndFlagsHighRejectRate() throws Exception {
        LocalDate today = LocalDate.now();
        jdbc.update("""
                insert into trace_lots (organization_id, farm_id, lot_code, lot_kind, origin_domain,
                    quantity, uom_code, rejected_quantity, weight_kg, harvested_on, status, created_by)
                values (?, ?, 'LOT-BAD', 'harvest', 'crop', 60, 'kg', 40, 60, ?, 'active', ?)
                """, orgA, farmA, today.minusDays(2), supervisorA);

        mvc.perform(get("/api/v1/farms/" + farmA + "/forecasts/summary")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString())))
                        .param("lookbackDays", "180").param("horizonDays", "30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.forecasts[0].sufficientData").value(false))
                .andExpect(jsonPath("$.criticalFlagCount").value(1))
                .andExpect(jsonPath("$.flags[0].code").value("HIGH_REJECT_RATE"));
    }

    @Test
    void enforcesRoleScopeAndCrossFarmAccess() throws Exception {
        mvc.perform(get("/api/v1/farms/" + farmA + "/forecasts/summary")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmA + "/forecasts/summary")
                        .with(jwt().jwt(j -> j.subject(sensorsOnlyA.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmA + "/forecasts/summary")
                        .with(jwt().jwt(j -> j.subject(outsiderB.toString()))))
                .andExpect(status().isForbidden());
    }
}
