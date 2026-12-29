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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** GET /farms/{farmId}/overview: one answer for Today, isolated per farm, unknown never shown as 0. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class FarmOverviewApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private UUID org, farm1, farm2, zone1, zone2, owner, mapOnly, farm2Operator, outsider;

    @BeforeEach
    void fixtures() {
        org = UUID.randomUUID();
        UUID otherOrg = UUID.randomUUID();
        farm1 = UUID.randomUUID();
        farm2 = UUID.randomUUID();
        zone1 = UUID.randomUUID();
        zone2 = UUID.randomUUID();
        owner = UUID.randomUUID();
        mapOnly = UUID.randomUUID();
        farm2Operator = UUID.randomUUID();
        outsider = UUID.randomUUID();
        for (UUID u : new UUID[]{owner, mapOnly, farm2Operator, outsider}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')", org, otherOrg);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'F1', 'Farm 1'), (?, ?, 'F2', 'Farm 2')",
                farm1, org, farm2, org);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", org, owner);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", org, mapOnly);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", org, farm2Operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrg, outsider);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['map'])", farm1, mapOnly);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['all'])", farm2, farm2Operator);
        UUID soil = UUID.randomUUID();
        UUID soilVersion = UUID.randomUUID();
        jdbc.update("insert into soil_profiles (id, code, name) values (?, ?, 'Test soil')", soil, "T-" + soil);
        jdbc.update("insert into soil_profile_versions (id, soil_profile_id, version, field_capacity_mm, wilting_point_mm,"
                + " max_daily_drainage_rate_mm, readily_available_fraction, runoff_factor)"
                + " values (?, ?, 1, 200, 80, 10, 0.5, 0.2)", soilVersion, soil);
        String zone = "insert into zones (id, farm_id, code, name, area_m2, soil_profile_version_id) values (?, ?, ?, ?, ?, ?)";
        jdbc.update(zone, zone1, farm1, "A", "Block A", 100, soilVersion);
        jdbc.update(zone, zone2, farm1, "B", "Block B", 50, soilVersion);
        jdbc.update(zone, UUID.randomUUID(), farm2, "X", "Other farm", 10, soilVersion);
    }

    private ResultActions overview(UUID farm, UUID user) throws Exception {
        return mvc.perform(get("/api/v1/farms/" + farm + "/overview")
                .with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    private void alert(UUID zone, String code, String status) {
        jdbc.update("insert into anomaly_alerts (farm_id, zone_id, code, dedup_key, severity, status, message,"
                        + " first_seen_date, last_seen_date) values (?, ?, ?, ?, 'WARNING', ?, 'm', current_date, current_date)",
                farm1, zone, code, zone + ":" + code, status);
    }

    @Test
    void returnsEveryActiveZoneOfTheFarmWithoutCoercingMissingValuesToZero() throws Exception {
        alert(zone1, "LOW_MOISTURE", "OPEN");
        alert(zone1, "OLD_ONE", "RESOLVED");
        jdbc.update("insert into irrigation_plans (farm_id, zone_id, plan_date, planned_depth_mm, status, created_by)"
                + " values (?, ?, current_date, 12, 'pending_approval', ?)", farm1, zone1, owner);

        overview(farm1, owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zones.length()").value(2))
                .andExpect(jsonPath("$.zones[0].code").value("A"))
                .andExpect(jsonPath("$.zones[0].openAlertCount").value(1))
                .andExpect(jsonPath("$.zones[1].latestClosingMm").value(nullValue()))
                .andExpect(jsonPath("$.zones[1].latestWaterStatus").value(nullValue()))
                .andExpect(jsonPath("$.summary.zoneCount").value(2))
                .andExpect(jsonPath("$.summary.stressedZoneCount").value(nullValue()))
                .andExpect(jsonPath("$.summary.openAlertCount").value(1))
                .andExpect(jsonPath("$.summary.pendingRecommendationCount").value(1))
                .andExpect(jsonPath("$.alerts.length()").value(1))
                .andExpect(jsonPath("$.pendingRecommendations[0].zoneId").value(zone1.toString()));
    }

    @Test
    void partsOutsideTheCallersScopeAreNullNotEmpty() throws Exception {
        alert(zone1, "LOW_MOISTURE", "OPEN");
        overview(farm1, mapOnly)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zones.length()").value(2))
                .andExpect(jsonPath("$.alerts").value(nullValue()))
                .andExpect(jsonPath("$.pendingRecommendations").value(nullValue()))
                .andExpect(jsonPath("$.summary.openAlertCount").value(nullValue()));
    }

    @Test
    void refusesAnotherFarmAndAnotherOrganization() throws Exception {
        overview(farm1, farm2Operator).andExpect(status().isForbidden());
        overview(farm1, outsider).andExpect(status().isForbidden());
    }
}
