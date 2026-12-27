package com.bumi.agropastura.finance;

import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Integration tests for H2 Slice 8: expenses, income, budgets, allocation policy, and margin rollups. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class FinanceApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private UUID orgA, orgB, farmA, farmB, zoneA, batchA, penA, herdA, managerA, supervisorA, operatorA, outsiderB;

    @BeforeEach
    void fixtures() {
        orgA = UUID.randomUUID();
        orgB = UUID.randomUUID();
        farmA = UUID.randomUUID();
        farmB = UUID.randomUUID();
        zoneA = UUID.randomUUID();
        batchA = UUID.randomUUID();
        penA = UUID.randomUUID();
        herdA = UUID.randomUUID();
        managerA = UUID.randomUUID();
        supervisorA = UUID.randomUUID();
        operatorA = UUID.randomUUID();
        outsiderB = UUID.randomUUID();

        for (UUID u : new UUID[]{managerA, supervisorA, operatorA, outsiderB}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')", orgA, orgB);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'FA', 'Farm A'), (?, ?, 'FB', 'Farm B')",
                farmA, orgA, farmB, orgB);

        UUID blockA = UUID.randomUUID();
        jdbc.update("insert into blocks (id, farm_id, code, name) values (?, ?, 'B1', 'Block 1')", blockA, farmA);
        UUID soilProfile = jdbc.queryForObject("select id from soil_profile_versions limit 1", UUID.class);
        UUID cropProfile = jdbc.queryForObject("select id from crop_profile_versions limit 1", UUID.class);
        jdbc.update("insert into zones (id, farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                + " values (?, ?, ?, 'Z1', 'Zone 1', 20000, ?)", zoneA, farmA, blockA, soilProfile);
        jdbc.update("insert into batches (id, farm_id, zone_id, crop_profile_version_id, status, start_date, stage)"
                + " values (?, ?, ?, ?, 'active', ?, 'vegetative')",
                batchA, farmA, zoneA, cropProfile, LocalDate.now().minusDays(30));

        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?, ?, 'P1', 'Pen 1')", penA, farmA);
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)"
                + " values (?, ?, 'H1', 'Cattle Herd', 'cattle', ?, 20)", herdA, farmA, penA);

        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgA, managerA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, supervisorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgA, operatorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgB, outsiderB);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop'])", farmA, supervisorA);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['crop'])", farmA, operatorA);
    }

    @Test
    void policyExpensesIncomeBudgetsAndMarginComplete() throws Exception {
        LocalDate today = LocalDate.now();
        String from = today.minusDays(9).toString();
        String to = today.toString();

        mvc.perform(put("/api/v1/farms/" + farmA + "/finance/allocation-policy")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "cropBasis", "area_ha",
                                "livestockBasis", "head_days",
                                "overheadSplit", "equal"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overheadSplit").value("equal"));

        // Direct batch expense + farm overhead
        String expBody = json.writeValueAsString(Map.of(
                "expenseDate", today.toString(),
                "category", "fertilizer",
                "targetType", "batch",
                "batchId", batchA.toString(),
                "description", "NPK top dressing",
                "amountIdr", 1000000));
        String expRes = mvc.perform(post("/api/v1/farms/" + farmA + "/finance/expenses")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .header("Idempotency-Key", "exp-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String expId = json.readTree(expRes).get("id").asText();

        mvc.perform(post("/api/v1/farms/" + farmA + "/finance/expenses")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .header("Idempotency-Key", "exp-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(expId));

        mvc.perform(post("/api/v1/farms/" + farmA + "/finance/expenses")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "expenseDate", today.toString(),
                                "category", "utilities",
                                "targetType", "farm",
                                "description", "Electricity",
                                "amountIdr", 400000))))
                .andExpect(status().isCreated());

        // Income linked to batch
        mvc.perform(post("/api/v1/farms/" + farmA + "/finance/income")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "incomeDate", today.toString(),
                                "sourceType", "crop_sale",
                                "targetType", "batch",
                                "batchId", batchA.toString(),
                                "productLabel", "Fresh Produce",
                                "quantity", 500,
                                "uomCode", "kg",
                                "unitPriceIdr", 5000))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amountIdr").value(2500000.00));

        // Budget + variance
        mvc.perform(post("/api/v1/farms/" + farmA + "/finance/budgets")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "budgetCode", "B-FERT",
                                "name", "Fertilizer Q4",
                                "periodStart", from,
                                "periodEnd", to,
                                "category", "fertilizer",
                                "targetType", "farm",
                                "plannedAmountIdr", 800000))))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/farms/" + farmA + "/finance/budgets/variance")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .param("from", from).param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].actualAmountIdr").value(1000000.00))
                .andExpect(jsonPath("$[0].overBudget").value(true));

        // Complete margin (overhead split equally: 200k batch, 200k herd)
        mvc.perform(get("/api/v1/farms/" + farmA + "/finance/margin")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .param("from", from).param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incomplete").value(false))
                .andExpect(jsonPath("$.totalIncomeIdr").value(2500000.00))
                .andExpect(jsonPath("$.totalCostIdr").value(1400000.00))
                .andExpect(jsonPath("$.marginIdr").value(1100000.00));
    }

    @Test
    void unpricedEquipmentMarksMarginIncompleteAndNeverCoercesZero() throws Exception {
        LocalDate today = LocalDate.now();
        UUID eqId = UUID.randomUUID();
        jdbc.update("insert into equipment (id, farm_id, code, name, category) values (?, ?, 'TR-1', 'Tractor', 'tractor')",
                eqId, farmA);
        jdbc.update("insert into equipment_logs (id, farm_id, equipment_id, log_type, fuel_litres, observed_at, recorded_by)"
                + " values (?, ?, ?, 'fuel', 25.0, now(), ?)", UUID.randomUUID(), farmA, eqId, managerA);

        mvc.perform(get("/api/v1/farms/" + farmA + "/finance/margin")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .param("from", today.minusDays(1).toString())
                        .param("to", today.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incomplete").value(true))
                .andExpect(jsonPath("$.totalCostIdr").doesNotExist())
                .andExpect(jsonPath("$.marginIdr").doesNotExist())
                .andExpect(jsonPath("$.missingReasons[0]").value("unpriced_equipment_logs"));
    }

    @Test
    void enforcesManagerOnlyCrossFarmAndModuleFlag() throws Exception {
        LocalDate today = LocalDate.now();
        mvc.perform(get("/api/v1/farms/" + farmA + "/finance/margin")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString())))
                        .param("from", today.toString()).param("to", today.toString()))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/farms/" + farmA + "/finance/margin")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString())))
                        .param("from", today.toString()).param("to", today.toString()))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/farms/" + farmA + "/finance/margin")
                        .with(jwt().jwt(j -> j.subject(outsiderB.toString())))
                        .param("from", today.toString()).param("to", today.toString()))
                .andExpect(status().isForbidden());

        jdbc.update("update org_module_configs set enabled = false where organization_id = ? and module_key = 'ag_business'", orgA);
        mvc.perform(get("/api/v1/farms/" + farmA + "/finance/margin")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .param("from", today.toString()).param("to", today.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void shortFeeding_marksHerdCostIncomplete_andTransferIssuedToHerd_isCostedOnce() throws Exception {
        LocalDate today = LocalDate.now();
        UUID penId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name) values (?, 'FP1', 'Fin Pen') returning id",
                UUID.class, farmA);
        UUID groupId = jdbc.queryForObject(
                "insert into animal_groups (farm_id, pen_id, code, name, species, initial_head) values (?, ?, 'FG1', 'Fin Herd', 'cattle', 10) returning id",
                UUID.class, farmA, penId);
        UUID evId = UUID.randomUUID();
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, item, observed_at, recorded_by)"
                + " values (?, ?, ?, 'feeding', 10, 10, 'kg', 'Hay', now(), ?)", evId, farmA, groupId, managerA);
        jdbc.update("insert into lvs_feeding_stock_entries (farm_id, event_id, status, requested_kg, issued_kg, recorded_by)"
                + " values (?, ?, 'short', 10, 0, ?)", farmA, evId, managerA);

        // Also record a stock-moving transfer (inv_ledger_id non-null) and matching ledger issue of 50,000
        UUID itemId = jdbc.queryForObject(
                "insert into inv_items (organization_id, code, name, category, uom_code, created_by) values (?, 'FINF1', 'Fin Feed', 'feed', 'kg', ?) returning id",
                UUID.class, orgA, managerA);
        UUID whId = jdbc.queryForObject(
                "insert into inv_warehouses (organization_id, farm_id, code, name, created_by) values (?, ?, 'FW1', 'Fin WH', ?) returning id",
                UUID.class, orgA, farmA, managerA);
        UUID binId = jdbc.queryForObject(
                "insert into inv_bins (farm_id, warehouse_id, code, created_by) values (?, ?, 'FB1', ?) returning id",
                UUID.class, farmA, whId, managerA);
        UUID lotId = jdbc.queryForObject(
                "insert into inv_lots (organization_id, farm_id, item_id, lot_code, created_by) values (?, ?, ?, 'FL1', ?) returning id",
                UUID.class, orgA, farmA, itemId, managerA);
        UUID ledgerId = jdbc.queryForObject(
                "insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, reference_type, reference_id, unit_cost_idr, total_cost_idr, recorded_by)"
                        + " values (?, ?, ?, ?, 'issue', -10, 'herd', ?, 5000, 50000, ?) returning id",
                UUID.class, farmA, itemId, lotId, binId, groupId, managerA);
        jdbc.update("insert into internal_transfers (id, organization_id, farm_id, transfer_date, origin_domain, dest_domain, dest_entity_id, transfer_kind, item_label, quantity, uom_code, unit_cost, total_cost, inv_ledger_id, stock_action, recorded_by)"
                        + " values (?, ?, ?, ?, 'inventory', 'livestock', ?, 'other', 'Fin Feed', 10, 'kg', 5000, 50000, ?, 'issue', ?)",
                UUID.randomUUID(), orgA, farmA, java.sql.Date.valueOf(today), groupId, ledgerId, managerA);

        mvc.perform(get("/api/v1/farms/" + farmA + "/finance/margin")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .param("from", today.minusDays(1).toString())
                        .param("to", today.plusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incomplete").value(true))
                .andExpect(jsonPath("$.missingReasons[?(@ == 'unsettled_feedings')]").exists())
                .andExpect(jsonPath("$.knownTotalCostIdr").value(50000));
    }
}
