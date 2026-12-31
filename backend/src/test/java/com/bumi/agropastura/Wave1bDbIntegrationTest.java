package com.bumi.agropastura;

import com.bumi.agropastura.commerce.CommerceDtos.QuoteCreateRequest;
import com.bumi.agropastura.commerce.CommerceDtos.QuoteDto;
import com.bumi.agropastura.commerce.CommerceService;
import com.bumi.agropastura.finance.CostingBatchDtos.CostingBatchAnalysisDto;
import com.bumi.agropastura.finance.CostingBatchService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real PostgreSQL + RLS integration tests for Wave 1B:
 * D2 (honest & complete multi-bucket costing.batch@1),
 * D4 (camelCase keys in Asset Passport costRollup),
 * and non-blocking QUOTE_BELOW_BREAKEVEN advisory warning on quote creation.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class Wave1bDbIntegrationTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CostingBatchService costing;
    @Autowired CommerceService commerce;

    @BeforeEach
    void enableModules() {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'ag_business', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG);
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'commerce_b2b', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG);
    }

    @Test
    void d2_directExpensesAndMissingAllocationPolicyAreReportedHonestly() {
        UUID lotId = jdbc.queryForObject("""
                insert into trace_lots (organization_id, farm_id, lot_code, lot_kind,
                    origin_domain, origin_entity_id, quantity, uom_code, status, created_by)
                values (?, ?, ?, 'bulk_processed', 'cold_chain', ?, 100, 'kg', 'active', ?)
                returning id
                """, UUID.class, ORG, FARM, "W1B-LOT-" + UUID.randomUUID().toString().substring(0, 6),
                UUID.randomUUID(), MANAGER);

        // Delete any allocation policy and insert farm-level overhead expense -> must be incomplete with missing_allocation_policy!
        jdbc.update("delete from finance_allocation_policies where organization_id = ?", ORG);
        jdbc.update("""
                insert into farm_expenses (id, farm_id, expense_date, category, target_type, description, amount_idr, recorded_by)
                values (?, ?, date '2026-12-15', 'utilities', 'farm', 'Electricity', 500000, ?)
                """, UUID.randomUUID(), FARM, MANAGER);

        CostingBatchAnalysisDto inc = costing.analyze(
                FARM, "lot", lotId, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), null, 10.0);
        assertTrue(inc.incomplete(), "must be incomplete when overhead exists without allocation policy");
        assertTrue(inc.missing().contains("missing_allocation_policy"));
        assertNull(inc.totalCost(), "totalCost must be null when incomplete");
    }

    @Test
    void d4_passportReadsCamelCaseCostRollupForManagerAndMasksForOperator() throws Exception {
        UUID herdId = jdbc.queryForObject(
                "select id from animal_groups where farm_id = ? limit 1", UUID.class, FARM);
        assertNotNull(herdId);

        // Ensure allocation policy exists so costing.batch completes cleanly when no unpriced data blocks it.
        jdbc.update("""
                insert into finance_allocation_policies (organization_id, overhead_split)
                values (?, 'equal')
                on conflict (organization_id) do update set overhead_split = 'equal'
                """, ORG);

        // Persist a real camelCase costing.batch calculation_results row (matching CostingBatchModule output keys).
        UUID runId = UUID.randomUUID();
        UUID cfgId = jdbc.queryForObject("select id from calc_config_versions limit 1", UUID.class);
        jdbc.update("""
                insert into calculation_runs
                    (id, farm_id, calc_date, module, module_version, calc_config_version_id,
                     idempotency_key, status, subject_type, subject_id)
                values (?, ?, date '2026-12-30', 'costing.batch', 1, ?, ?, 'completed', 'herd', ?)
                """, runId, FARM, cfgId, "w1b-d4-" + runId, herdId);
        jdbc.update("""
                insert into calculation_results
                    (run_id, farm_id, module_key, subject_type, subject_id,
                     period_start, period_end, acceptance_status, outputs, flags, completeness, is_latest_accepted)
                values (?, ?, 'costing.batch', 'herd', ?, date '2026-12-01', date '2026-12-30', 'accepted',
                     '{"totalCost":2000000,"unitCostPerKg":10000,"breakevenPricePerKg":11500,"currency":"IDR"}'::jsonb,
                     '{}'::jsonb, '{"complete":true,"missing":[]}'::jsonb, true)
                """, runId, FARM, herdId);

        // Manager with ag_business enabled sees populated camelCase costRollup
        mvc.perform(get("/api/v1/farms/" + FARM + "/passport/herd/" + herdId)
                        .with(jwt().jwt(j -> j.subject(MANAGER.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.costRollup.unitCostPerKg").value(10000))
                .andExpect(jsonPath("$.costRollup.totalCost").value(2000000))
                .andExpect(jsonPath("$.costRollup.breakevenPricePerKg").value(11500));

        // Field operator MUST receive null costRollup
        mvc.perform(get("/api/v1/farms/" + FARM + "/passport/herd/" + herdId)
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.costRollup").doesNotExist());
    }

    @Test
    void quoteBelowBreakevenEmitsNonBlockingAdvisoryWarning() {
        String lotCode = "W1B-QT-" + UUID.randomUUID().toString().substring(0, 6);
        UUID lotId = jdbc.queryForObject("""
                insert into trace_lots (organization_id, farm_id, lot_code, lot_kind,
                    origin_domain, origin_entity_id, quantity, uom_code, status, created_by)
                values (?, ?, ?, 'bulk_processed', 'cold_chain', ?, 100, 'kg', 'active', ?)
                returning id
                """, UUID.class, ORG, FARM, lotCode, UUID.randomUUID(), MANAGER);

        UUID runId = UUID.randomUUID();
        UUID cfgId = jdbc.queryForObject("select id from calc_config_versions limit 1", UUID.class);
        jdbc.update("""
                insert into calculation_runs
                    (id, farm_id, calc_date, module, module_version, calc_config_version_id,
                     idempotency_key, status, subject_type, subject_id)
                values (?, ?, date '2026-12-30', 'costing.batch', 1, ?, ?, 'completed', 'lot', ?)
                """, runId, FARM, cfgId, "w1b-qt-" + runId, lotId);
        jdbc.update("""
                insert into calculation_results
                    (run_id, farm_id, module_key, subject_type, subject_id,
                     period_start, period_end, acceptance_status, outputs, flags, completeness, is_latest_accepted)
                values (?, ?, 'costing.batch', 'lot', ?, date '2026-12-01', date '2026-12-30', 'accepted',
                     '{"totalCost":1000000,"unitCostPerKg":10000,"breakevenPricePerKg":12000,"currency":"IDR"}'::jsonb,
                     '{}'::jsonb, '{"complete":true,"missing":[]}'::jsonb, true)
                """, runId, FARM, lotId);

        UUID cpId = jdbc.queryForObject("""
                insert into com_counterparties (organization_id, farm_id, code, name, party_kind, created_by)
                values (?, ?, ?, 'Test Buyer', 'customer', ?)
                returning id
                """, UUID.class, ORG, FARM, "CP-" + UUID.randomUUID().toString().substring(0, 6), MANAGER);

        QuoteDto below = commerce.createQuote(FARM, ORG, new QuoteCreateRequest(
                "QT-LOW-" + UUID.randomUUID().toString().substring(0, 5),
                "sale", cpId, null, lotCode, new BigDecimal("50"), "kg",
                new BigDecimal("10500"), LocalDate.of(2027, 1, 15), null), MANAGER);
        assertEquals("QUOTE_BELOW_BREAKEVEN", below.warning());
        assertEquals(0, new BigDecimal("12000").compareTo(below.breakevenPricePerKg()));

        QuoteDto above = commerce.createQuote(FARM, ORG, new QuoteCreateRequest(
                "QT-HI-" + UUID.randomUUID().toString().substring(0, 5),
                "sale", cpId, null, lotCode, new BigDecimal("50"), "kg",
                new BigDecimal("15000"), LocalDate.of(2027, 1, 15), null), MANAGER);
        assertNull(above.warning());
    }
}
