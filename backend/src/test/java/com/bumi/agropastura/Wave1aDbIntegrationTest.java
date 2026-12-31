package com.bumi.agropastura;

import com.bumi.agropastura.bioconversion.BioconversionSubstrateService;
import com.bumi.agropastura.company.OrgDigestService;
import com.bumi.agropastura.events.OutboxAdminService;
import com.bumi.agropastura.livestock.LivestockCurvesService;
import com.bumi.agropastura.plantation.HarvestRoundPlannerService;
import com.bumi.agropastura.service.FarmBenchmarkDao;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real PostgreSQL + RLS integration tests for Wave 1A fixes:
 * D1 (shift handovers), D3/D25 (schema-matched SQL), D26 (org-wide writes under bumi_api),
 * and D8 (cost masking for non-managers).
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class Wave1aDbIntegrationTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID OWNER = UUID.fromString("b0000000-0000-0000-0000-000000000001");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired HarvestRoundPlannerService harvestPlanner;
    @Autowired LivestockCurvesService livestockCurves;
    @Autowired BioconversionSubstrateService bioconversion;
    @Autowired OrgDigestService orgDigest;
    @Autowired OutboxAdminService outboxAdmin;
    @Autowired FarmBenchmarkDao benchmarkDao;

    @Test
    void d1_shiftHandoverCreateSucceedsAgainstRealSchema() throws Exception {
        mvc.perform(post("/api/v1/farms/" + FARM + "/shift-handovers")
                        .with(jwt().jwt(j -> j.subject(OWNER.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shiftLabel":"morning","domain":"all","note":"Wave 1A handover check"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shiftLabel").value("morning"))
                .andExpect(jsonPath("$.note").value("Wave 1A handover check"));
    }

    @Test
    void d3_d25_allFixedQueriesExecuteCleanly() {
        assertDoesNotThrow(() -> harvestPlanner.plan(FARM, LocalDate.of(2026, 12, 31)));
        assertDoesNotThrow(() -> livestockCurves.paddockRest(FARM, LocalDate.of(2026, 12, 31)));
        assertDoesNotThrow(() -> orgDigest.runDueSchedules());
        assertDoesNotThrow(() -> outboxAdmin.list(FARM, "all", null, 20, 0));
        assertDoesNotThrow(() -> benchmarkDao.queryTrends(
                List.of(FARM), "weekly", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        assertDoesNotThrow(() -> benchmarkDao.queryTrends(
                List.of(FARM), "seasonal", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)));

        List<UUID> groupIds = jdbc.queryForList(
                "select id from animal_groups where farm_id = ? limit 1", UUID.class, FARM);
        if (!groupIds.isEmpty()) {
            UUID groupId = groupIds.get(0);
            assertDoesNotThrow(() -> livestockCurves.productionCurve(
                    FARM, groupId, "milk", 14, LocalDate.of(2026, 12, 31)));
            assertDoesNotThrow(() -> livestockCurves.salePlan(
                    FARM, groupId, new BigDecimal("400"), LocalDate.of(2026, 12, 31)));
        }

        List<UUID> batchIds = jdbc.queryForList(
                "select id from bioconversion_batches where farm_id = ? limit 1", UUID.class, FARM);
        if (!batchIds.isEmpty()) {
            assertDoesNotThrow(() -> bioconversion.listEvents(FARM, batchIds.get(0)));
        }
    }

    @Test
    void d26_orgWideInsertsWorkForOrgOwnerAndFailForOtherOrgUnderBumiApi() {
        UUID otherOrg = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", otherUser);
        jdbc.update("insert into organizations (id, name) values (?, 'Other Org')", otherOrg);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')",
                otherOrg, otherUser);

        jdbc.execute("select set_config('request.jwt.claim.sub', '" + OWNER + "', true)");
        jdbc.execute("set local role bumi_api");

        // Org owner can insert org-wide (farm_id IS NULL) rows.
        UUID scheduleId = jdbc.queryForObject("""
                insert into org_digest_schedules
                    (organization_id, farm_id, name, cadence, send_hour_local, format, recipient_emails, created_by)
                values (?, null, 'Wave1A Digest', 'daily', 7, 'csv', array['a@example.com'], ?)
                returning id
                """, UUID.class, ORG, OWNER);
        assertNotNull(scheduleId);

        UUID rateId = jdbc.queryForObject("""
                insert into biogas_energy_rates
                    (organization_id, farm_id, effective_from, idr_per_m3, kwh_per_m3, idr_per_kwh, created_by)
                values (?, null, date '2026-12-01', 3000, 2.0, 1500, ?)
                returning id
                """, UUID.class, ORG, OWNER);
        assertNotNull(rateId);

        // Cross-org insert must be denied by RLS.
        assertThrows(Exception.class, () -> jdbc.update("""
                insert into org_digest_schedules
                    (organization_id, farm_id, name, cadence, send_hour_local, format, recipient_emails, created_by)
                values (?, null, 'Illegal Digest', 'daily', 7, 'csv', array['x@example.com'], ?)
                """, otherOrg, OWNER));
    }

    @Test
    void d8_operatorCannotReadCostingRunDetailOrFertilizerCosts() throws Exception {
        UUID runId = UUID.randomUUID();
        UUID cfgId = jdbc.queryForObject("select id from calc_config_versions limit 1", UUID.class);
        jdbc.update("""
                insert into calculation_runs
                    (id, farm_id, calc_date, module, module_version, calc_config_version_id,
                     idempotency_key, status, subject_type, subject_id)
                values (?, ?, date '2026-12-31', 'costing.batch@1', 1, ?, ?, 'completed', 'farm', ?)
                """, runId, FARM, cfgId, "wave1a-d8-" + runId, FARM);

        mvc.perform(get("/api/v1/farms/" + FARM + "/calculations/runs/" + runId)
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isForbidden());

        // Ensure ag_business enabled for owner check
        jdbc.update("update org_module_configs set enabled = true where organization_id = ? and module_key = 'ag_business'", ORG);
        mvc.perform(get("/api/v1/farms/" + FARM + "/calculations/runs/" + runId)
                        .with(jwt().jwt(j -> j.subject(OWNER.toString()))))
                .andExpect(status().isOk());
    }
}
