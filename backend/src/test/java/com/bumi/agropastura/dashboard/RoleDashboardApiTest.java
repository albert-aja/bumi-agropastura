package com.bumi.agropastura.dashboard;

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

/** Integration tests for H3 Slice 9: Owner, Manager, and Supervisor dashboards. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class RoleDashboardApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private UUID orgA, orgB, farm1, farm2, ownerA, managerA, supervisorA, sensorsOnlyA, operatorA, outsiderB;

    @BeforeEach
    void fixtures() {
        orgA = UUID.randomUUID();
        orgB = UUID.randomUUID();
        farm1 = UUID.randomUUID();
        farm2 = UUID.randomUUID();
        ownerA = UUID.randomUUID();
        managerA = UUID.randomUUID();
        supervisorA = UUID.randomUUID();
        sensorsOnlyA = UUID.randomUUID();
        operatorA = UUID.randomUUID();
        outsiderB = UUID.randomUUID();

        for (UUID u : new UUID[]{ownerA, managerA, supervisorA, sensorsOnlyA, operatorA, outsiderB}) {
            jdbc.update("insert into auth.users (id, email) values (?, ?)", u, u + "@test.local");
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')", orgA, orgB);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'F1', 'Farm 1'), (?, ?, 'F2', 'Farm 2')",
                farm1, orgA, farm2, orgA);

        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgA, ownerA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgA, managerA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, supervisorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, sensorsOnlyA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgA, operatorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgB, outsiderB);

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['field_ops'])", farm1, supervisorA);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['sensors'])", farm1, sensorsOnlyA);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['field_ops'])", farm1, operatorA);
    }

    @Test
    void ownerAggregatesFarmsAndPropagatesIncompleteCost() throws Exception {
        LocalDate today = LocalDate.now();
        UUID eqId = UUID.randomUUID();
        jdbc.update("insert into equipment (id, farm_id, code, name, category) values (?, ?, 'TR-9', 'Tractor', 'tractor')",
                eqId, farm2);
        jdbc.update("insert into equipment_logs (id, farm_id, equipment_id, log_type, fuel_litres, observed_at, recorded_by)"
                + " values (?, ?, ?, 'fuel', 10.0, now(), ?)", UUID.randomUUID(), farm2, eqId, ownerA);

        mvc.perform(get("/api/v1/farms/" + farm1 + "/dashboards/owner")
                        .with(jwt().jwt(j -> j.subject(ownerA.toString())))
                        .param("from", today.minusDays(2).toString())
                        .param("to", today.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.farmCount").value(2))
                .andExpect(jsonPath("$.incomplete").value(true))
                .andExpect(jsonPath("$.totalCostIdr").doesNotExist())
                .andExpect(jsonPath("$.marginIdr").doesNotExist());
    }

    @Test
    void enforcesRoleAndScopeHierarchy() throws Exception {
        LocalDate today = LocalDate.now();

        // Manager can read manager + supervisor, denied owner
        mvc.perform(get("/api/v1/farms/" + farm1 + "/dashboards/manager")
                        .with(jwt().jwt(j -> j.subject(managerA.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finance.enabled").value(true));
        mvc.perform(get("/api/v1/farms/" + farm1 + "/dashboards/owner")
                        .with(jwt().jwt(j -> j.subject(managerA.toString()))))
                .andExpect(status().isForbidden());

        // Supervisor can read supervisor (no money fields), denied manager & owner
        mvc.perform(get("/api/v1/farms/" + farm1 + "/dashboards/supervisor")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString())))
                        .param("date", today.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finance").doesNotExist())
                .andExpect(jsonPath("$.totalCostIdr").doesNotExist());
        mvc.perform(get("/api/v1/farms/" + farm1 + "/dashboards/manager")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString()))))
                .andExpect(status().isForbidden());

        // Sensors-only supervisor denied supervisor dashboard
        mvc.perform(get("/api/v1/farms/" + farm1 + "/dashboards/supervisor")
                        .with(jwt().jwt(j -> j.subject(sensorsOnlyA.toString()))))
                .andExpect(status().isForbidden());

        // Field operator denied all
        mvc.perform(get("/api/v1/farms/" + farm1 + "/dashboards/supervisor")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString()))))
                .andExpect(status().isForbidden());

        // Cross-org outsider denied
        mvc.perform(get("/api/v1/farms/" + farm1 + "/dashboards/owner")
                        .with(jwt().jwt(j -> j.subject(outsiderB.toString()))))
                .andExpect(status().isForbidden());
    }
}
