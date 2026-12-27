package com.bumi.agropastura.company;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * H6 Whole Company analytics integration tests (Slices 17-20).
 * Requires live Postgres (set BUMI_IT_DB_URL / USER / PASSWORD).
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CompanyAnalyticsApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID manager, supervisor, stranger, orgId, otherOrgId, farmId, otherFarmId, eqId;

    @BeforeEach
    void fixtures() {
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(manager, supervisor, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT H6 Org') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT H6 Other') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm H6', 'UTC') returning id",
                UUID.class, orgId, "H6-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other H6', 'UTC') returning id",
                UUID.class, otherOrgId, "HX-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", farmId, manager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['equipment'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        jdbc.update("update org_module_configs set enabled = true where organization_id = ? and module_key = 'ag_business'", orgId);

        eqId = jdbc.queryForObject("""
                insert into equipment (farm_id, code, name, category, initial_hours)
                values (?, 'TR-01', 'Tractor 1', 'tractor', 100) returning id
                """, UUID.class, farmId);
        Instant now = Instant.now();
        jdbc.update("""
                insert into equipment_logs (id, farm_id, equipment_id, log_type, engine_hours, observed_at, recorded_by)
                values (?, ?, ?, 'hours', 120, ?, ?)
                """, UUID.randomUUID(), farmId, eqId, java.sql.Timestamp.from(now.minus(90, ChronoUnit.DAYS)), supervisor);
        jdbc.update("""
                insert into equipment_logs (id, farm_id, equipment_id, log_type, engine_hours, observed_at, recorded_by)
                values (?, ?, ?, 'breakdown', 150, ?, ?)
                """, UUID.randomUUID(), farmId, eqId, java.sql.Timestamp.from(now.minus(30, ChronoUnit.DAYS)), supervisor);
        jdbc.update("""
                insert into equipment_logs (id, farm_id, equipment_id, log_type, engine_hours, back_in_service, observed_at, recorded_by)
                values (?, ?, ?, 'repair', 150, true, ?, ?)
                """, UUID.randomUUID(), farmId, eqId, java.sql.Timestamp.from(now.minus(28, ChronoUnit.DAYS)), supervisor);
    }

    @Test
    void roleAndCrossFarmEnforcement() throws Exception {
        LocalDate today = LocalDate.now();
        // Stranger refused everywhere
        mvc.perform(get("/api/v1/farms/" + farmId + "/company/machine-risk")
                        .with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmId + "/company/sustainability")
                        .param("from", today.minusDays(30).toString()).param("to", today.toString())
                        .with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());

        // Supervisor allowed machine-risk (zero money keys), denied financial endpoints
        mvc.perform(get("/api/v1/farms/" + farmId + "/company/machine-risk")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMachines").value(1))
                .andExpect(jsonPath("$.machines[0].code").value("TR-01"));

        mvc.perform(get("/api/v1/farms/" + farmId + "/company/season-comparison")
                        .param("aFrom", today.minusDays(90).toString()).param("aTo", today.minusDays(46).toString())
                        .param("bFrom", today.minusDays(45).toString()).param("bTo", today.toString())
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/farms/" + farmId + "/company/what-if")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"from":"%s","to":"%s","waterCostDeltaPct":10,"feedCostDeltaPct":0,"priceDeltaPct":5,"yieldDeltaPct":0,"includeOrgFarms":false}
                                """.formatted(today.minusDays(30), today)))
                .andExpect(status().isForbidden());
    }

    @Test
    void managerEndpoints_returnComparisonsWhatIfAndSustainability() throws Exception {
        LocalDate today = LocalDate.now();
        mvc.perform(get("/api/v1/farms/" + farmId + "/company/season-comparison")
                        .param("aFrom", today.minusDays(90).toString()).param("aTo", today.minusDays(46).toString())
                        .param("bFrom", today.minusDays(45).toString()).param("bTo", today.toString())
                        .with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.farms.length()").value(1));

        mvc.perform(post("/api/v1/farms/" + farmId + "/company/what-if")
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"from":"%s","to":"%s","waterCostDeltaPct":15,"feedCostDeltaPct":10,"priceDeltaPct":5,"yieldDeltaPct":0,"includeOrgFarms":true}
                                """.formatted(today.minusDays(30), today)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.farmCount").value(1));

        mvc.perform(get("/api/v1/farms/" + farmId + "/company/sustainability")
                        .param("from", today.minusDays(30).toString()).param("to", today.toString())
                        .with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incomplete").value(true));
    }
}
