package com.bumi.agropastura.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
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

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class AuditLogApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private UUID orgA, orgB, farmA, farmB, zoneA, managerA, supervisorA, operatorA, outsiderB;

    @BeforeEach
    void fixtures() {
        orgA = UUID.randomUUID();
        orgB = UUID.randomUUID();
        farmA = UUID.randomUUID();
        farmB = UUID.randomUUID();
        zoneA = UUID.randomUUID();
        managerA = UUID.randomUUID();
        supervisorA = UUID.randomUUID();
        operatorA = UUID.randomUUID();
        outsiderB = UUID.randomUUID();

        for (UUID u : new UUID[]{managerA, supervisorA, operatorA, outsiderB}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Audit Org A'), (?, 'Audit Org B')", orgA, orgB);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'AA', 'Farm A'), (?, ?, 'AB', 'Farm B')",
                farmA, orgA, farmB, orgB);
        jdbc.update("insert into zones (id, farm_id, code, name, area_m2, soil_profile_version_id)"
                + " values (?, ?, 'ZA-1', 'Zone A1', 1000, (select id from soil_profile_versions limit 1))",
                zoneA, farmA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgA, managerA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, supervisorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgA, operatorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgB, outsiderB);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['water'])", farmA, operatorA);

        UUID alertId = UUID.randomUUID();
        jdbc.update("insert into anomaly_alerts (id, farm_id, zone_id, code, severity, status, dedup_key, message, first_seen_date, last_seen_date)"
                + " values (?, ?, ?, 'TEST_ALERT', 'WARNING', 'OPEN', ?, 'Test alert', current_date, current_date)",
                alertId, farmA, zoneA, "audit:" + alertId);
        jdbc.update("insert into alert_transitions (alert_id, from_status, to_status, actor_type, actor_user_id, reason)"
                + " values (?, null, 'OPEN', 'user', ?, 'Opened for audit test')", alertId, managerA);
        jdbc.update("insert into alert_transitions (alert_id, from_status, to_status, actor_type, actor_user_id, reason)"
                + " values (?, 'OPEN', 'ACKNOWLEDGED', 'user', ?, 'Reviewed')", alertId, managerA);
    }

    @Test
    void enforcesManagerPlusAndCrossTenantIsolation() throws Exception {
        mvc.perform(get("/api/v1/farms/" + farmA + "/audit-log")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/farms/" + farmA + "/audit-log")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/farms/" + farmA + "/audit-log")
                        .with(jwt().jwt(j -> j.subject(outsiderB.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/farms/" + farmA + "/audit-log")
                        .with(jwt().jwt(j -> j.subject(managerA.toString()))))
                .andExpect(status().isOk())
                // two alert transitions, three org members and one farm access from the fixtures
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.items.length()").value(6));
    }

    @Test
    void showsCalculationRunsIrrigationApprovalsAndModuleAndTeamChanges() throws Exception {
        jdbc.update("insert into calculation_runs (farm_id, zone_id, calc_date, module, calc_config_version_id,"
                + " idempotency_key, status) select ?, ?, current_date, 'water_balance', id, 'audit-run', 'completed'"
                + " from calc_config_versions limit 1", farmA, zoneA);
        jdbc.update("insert into irrigation_plans (farm_id, zone_id, plan_date, planned_depth_mm, status,"
                + " approved_by, approved_at) values (?, ?, current_date, 12, 'planned', ?, now())",
                farmA, zoneA, managerA);
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'aquaculture', false)"
                + " on conflict (organization_id, module_key) do update set enabled = false", orgA);
        jdbc.update("update org_module_configs set enabled = true, updated_by = ?"
                + " where organization_id = ? and module_key = 'aquaculture'", managerA, orgA);
        // the same state again is not a change
        jdbc.update("update org_module_configs set enabled = true where organization_id = ? and module_key = 'aquaculture'", orgA);
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?", farmA, operatorA);

        expectOne("calculation_run", "completed", "water_balance");
        expectOne("irrigation_approval", "approved", "ZA-1");
        expectOne("module_change", "enabled", "aquaculture");
        expectOne("team_change", "access_changed", operatorA.toString());

        // another organization sees only its own member
        mvc.perform(get("/api/v1/farms/" + farmB + "/audit-log")
                        .with(jwt().jwt(j -> j.subject(outsiderB.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].detail").value(outsiderB.toString()));
    }

    private void expectOne(String entityType, String action, String detail) throws Exception {
        mvc.perform(get("/api/v1/farms/" + farmA + "/audit-log")
                        .param("entityType", entityType)
                        .param("action", action)
                        .with(jwt().jwt(j -> j.subject(managerA.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].detail").value(detail));
    }

    @Test
    void supportsFiltersAndPagination() throws Exception {
        String today = LocalDate.now().toString();
        mvc.perform(get("/api/v1/farms/" + farmA + "/audit-log")
                        .param("entityType", "alert_transition")
                        .param("action", "ACKNOWLEDGED")
                        .param("actorId", managerA.toString())
                        .param("from", today)
                        .param("to", today)
                        .param("limit", "1")
                        .param("offset", "0")
                        .with(jwt().jwt(j -> j.subject(managerA.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].entityType").value("alert_transition"))
                .andExpect(jsonPath("$.items[0].toValue").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.limit").value(1))
                .andExpect(jsonPath("$.offset").value(0));

        // Zone diagnostics endpoint accessible to operator with water scope; outsider blocked
        mvc.perform(get("/api/v1/farms/" + farmA + "/zones/" + zoneA + "/diagnostics")
                        .with(jwt().jwt(j -> j.subject(outsiderB.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/farms/" + farmA + "/zones/" + zoneA + "/diagnostics")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines").isArray());
    }
}
