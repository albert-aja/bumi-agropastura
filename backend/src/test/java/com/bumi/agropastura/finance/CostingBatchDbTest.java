package com.bumi.agropastura.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.bumi.agropastura.finance.CostingBatchDtos.CostingBatchAnalysisDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** Cycle costing against the real schema. The date range is 2019, where the seed data has nothing. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CostingBatchDbTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID USER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    static final LocalDate FROM = LocalDate.of(2019, 1, 1);
    static final LocalDate TO = LocalDate.of(2019, 3, 31);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired CostingBatchService costing;
    @Autowired JdbcTemplate jdbc;

    @Test
    void pondCostUsesHarvestWeight() {
        UUID cohort = cohort("active", null);
        UUID wrong = harvest(cohort, "cutting_harvest", new BigDecimal("999"), null);
        harvest(cohort, "cutting_harvest", new BigDecimal("40"), wrong);
        harvest(cohort, "full_harvest", new BigDecimal("60"), null);
        stockIssue("aqua_cohort", cohort, 1_000_000);

        CostingBatchAnalysisDto dto = analyze("aqua_cohort", cohort);

        assertMoney("100", dto.outputKg());
        assertMoney("10000", dto.unitCostPerKg());
    }

    @Test
    void pondHarvestWithoutWeightMakesOutputUnknown() {
        UUID cohort = cohort("active", null);
        harvest(cohort, "cutting_harvest", new BigDecimal("40"), null);
        harvest(cohort, "full_harvest", null, null);

        assertNull(analyze("aqua_cohort", cohort).outputKg());
    }

    @Test
    void cropCostUsesLotWeight() {
        UUID batch = batch("closed", LocalDate.of(2019, 1, 10), LocalDate.of(2019, 3, 1));
        lot(batch, new BigDecimal("300"), false);
        lot(batch, new BigDecimal("200"), false);
        lot(batch, new BigDecimal("70"), true);

        assertMoney("500", analyze("batch", batch).outputKg());
    }

    @Test
    void cropLotWithoutWeightMakesOutputUnknown() {
        UUID batch = batch("closed", LocalDate.of(2019, 1, 10), LocalDate.of(2019, 3, 1));
        lot(batch, new BigDecimal("300"), false);
        lot(batch, null, false);

        assertNull(analyze("batch", batch).outputKg());
    }

    @Test
    void herdOutputCountsOnlyKg() {
        UUID herd = herd();
        output(herd, new BigDecimal("50"), "kg", "milk");
        output(herd, new BigDecimal("20"), "l", "milk");
        output(herd, new BigDecimal("30"), "piece", "egg");

        assertMoney("50", analyze("herd", herd).outputKg());
    }

    @Test
    void farmEquipmentIsNotChargedToAPondOrHerd() {
        UUID equipment = UUID.randomUUID();
        jdbc.update("insert into equipment (id, farm_id, code, name, category) values (?,?,?,'Truck','vehicle')",
                equipment, FARM, "EQ-" + suffix());
        jdbc.update("insert into equipment_logs (id, farm_id, equipment_id, log_type, description, cost_idr,"
                        + " observed_at, recorded_by) values (?,?,?,'repair','x',500000,'2019-02-01T05:00:00Z',?)",
                UUID.randomUUID(), FARM, equipment, USER);

        assertMoney("0", analyze("aqua_cohort", cohort("active", null)).equipmentCost());
        assertMoney("0", analyze("herd", herd()).equipmentCost());
    }

    @Test
    void equalOverheadCountsSubjectsOfThePeriod() {
        jdbc.update("insert into finance_allocation_policies (organization_id, overhead_split) values (?, 'equal')"
                + " on conflict (organization_id) do update set overhead_split = 'equal'", ORG);
        jdbc.update("insert into farm_expenses (id, farm_id, expense_date, category, target_type, description,"
                        + " amount_idr, recorded_by) values (?,?,'2019-02-01','overhead','farm','rent',1000000,?)",
                UUID.randomUUID(), FARM, USER);
        UUID herd = herd();
        long before = subjects(herd);

        batch("closed", LocalDate.of(2019, 1, 10), LocalDate.of(2019, 2, 1));
        assertEquals(before + 1, subjects(herd), "closed inside the range");

        batch("closed", LocalDate.of(2018, 1, 10), LocalDate.of(2018, 3, 1));
        assertEquals(before + 1, subjects(herd), "closed before the range");

        cohort("harvested", LocalDate.of(2019, 2, 20));
        assertEquals(before + 2, subjects(herd), "pond harvested inside the range");
    }

    @Test
    void overrideReplacesOutput() {
        UUID herd = herd();
        output(herd, new BigDecimal("50"), "kg", "milk");

        assertMoney("250", costing.analyze(FARM, "herd", herd, FROM, TO, null, null, 250d).outputKg());
    }

    private long subjects(UUID herd) {
        BigDecimal share = analyze("herd", herd).overheadCost();
        return Math.round(1_000_000d / share.doubleValue());
    }

    @Test
    void herdRunSavesItsInputRefs() {
        UUID herd = herd();

        costing.runForSubject(FARM, "herd", herd, null, null, null, null, "it-herd-" + herd, USER);

        assertEquals(1, refs("animal_group", herd));
    }

    @Test
    void lotRunSavesItsInputRefs() {
        UUID batch = batch("closed", LocalDate.of(2019, 1, 10), LocalDate.of(2019, 3, 1));
        lot(batch, new BigDecimal("300"), false);
        UUID lot = jdbc.queryForObject("select id from trace_lots where source_batch_id = ?", UUID.class, batch);

        costing.runForSubject(FARM, "lot", lot, null, null, null, null, "it-lot-" + lot, USER);

        assertEquals(1, refs("cold_chain_lot", lot));
    }

    private int refs(String type, UUID id) {
        return jdbc.queryForObject("select count(*) from run_input_refs where ref_type = ? and ref_id = ?",
                Integer.class, type, id);
    }

    private CostingBatchAnalysisDto analyze(String type, UUID subject) {
        return costing.analyze(FARM, type, subject, FROM, TO, null, null);
    }

    private static void assertMoney(String expected, Number actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(String.valueOf(actual))),
                () -> "expected " + expected + " but was " + actual);
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private UUID cohort(String status, LocalDate endDate) {
        UUID unit = UUID.randomUUID();
        jdbc.update("insert into water_units (id, farm_id, code, name, unit_type, water_type)"
                + " values (?,?,?,'Pond','earthen_pond','freshwater')", unit, FARM, "U-" + suffix());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aqua_cohorts (id, farm_id, water_unit_id, aqua_profile_version_id, code, status,"
                        + " start_date, end_date) select ?,?,?, v.id, ?, ?, date '2019-01-05', ?::date"
                        + " from aqua_profile_versions v join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where p.code = 'CATFISH' and p.organization_id is null order by v.version_no desc limit 1",
                id, FARM, unit, "C-" + suffix(), status, endDate == null ? null : endDate.toString());
        return id;
    }

    private UUID harvest(UUID cohort, String type, BigDecimal weightKg, UUID corrects) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aqua_cohort_events (id, farm_id, cohort_id, event_at, event_type, count_qty,"
                        + " weight_kg, corrects_event_id, recorded_by)"
                        + " values (?,?,?,'2019-02-15T05:00:00Z',?,10,?,?,?)",
                id, FARM, cohort, type, weightKg, corrects, USER);
        return id;
    }

    private UUID batch(String status, LocalDate start, LocalDate end) {
        UUID zone = UUID.randomUUID();
        jdbc.update("insert into zones (id, farm_id, block_id, code, name, zone_type, area_m2,"
                + " soil_profile_version_id) select ?, farm_id, block_id, ?, 'Zone', zone_type, area_m2,"
                + " soil_profile_version_id from zones where farm_id = ? limit 1", zone, "Z-" + suffix(), FARM);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into batches (id, farm_id, zone_id, crop_profile_version_id, status, start_date,"
                        + " end_date, stage) select ?,?,?, v.id, ?, ?::date, ?::date, 'initial'"
                        + " from crop_profile_versions v limit 1",
                id, FARM, zone, status, start.toString(), end.toString());
        return id;
    }

    private void lot(UUID batch, BigDecimal weightKg, boolean voided) {
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " quantity, uom_code, weight_kg, status, voided_at, harvested_on, source_batch_id)"
                        + " values (?,?,?,?,'crop_harvest','field_harvest',5,'kg',?,?,"
                        + " case when ? then now() end, date '2019-02-15', ?)",
                UUID.randomUUID(), ORG, FARM, "L-" + suffix(), weightKg, voided ? "voided" : "active", voided, batch);
    }

    private UUID herd() {
        UUID pen = UUID.randomUUID();
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?,?,?,'Pen')",
                pen, FARM, "P-" + suffix());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)"
                + " values (?,?,?,'Herd','cattle',?,10)", id, FARM, "H-" + suffix(), pen);
        return id;
    }

    private void output(UUID herd, BigDecimal quantity, String uom, String product) {
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, quantity, uom, product,"
                        + " observed_at, recorded_by) values (?,?,?,'output',?,?,?,'2019-02-15T05:00:00Z',?)",
                UUID.randomUUID(), FARM, herd, quantity, uom, product, USER);
    }

    private void stockIssue(String refType, UUID refId, int totalIdr) {
        UUID wh = UUID.randomUUID();
        UUID bin = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        UUID lot = UUID.randomUUID();
        jdbc.update("insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by)"
                + " values (?,?,?,?,'Main',?)", wh, ORG, FARM, "WH-" + suffix(), USER);
        jdbc.update("insert into inv_bins (id, warehouse_id, farm_id, code, created_by) values (?,?,?,?,?)",
                bin, wh, FARM, "BIN-" + suffix(), USER);
        jdbc.update("insert into inv_items (id, organization_id, code, name, category, uom_code, created_by)"
                + " values (?,?,?,'Feed','feed','kg',?)", item, ORG, "AF-" + suffix(), USER);
        jdbc.update("insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, created_by)"
                + " values (?,?,?,?,?,?)", lot, ORG, FARM, item, "LOT-" + suffix(), USER);
        jdbc.update("insert into inv_ledger (id, farm_id, item_id, lot_id, bin_id, movement_type, quantity,"
                        + " total_cost_idr, reference_type, reference_id, recorded_by, created_at)"
                        + " values (?,?,?,?,?,'issue',-10,?,?,?,?,'2019-02-01T05:00:00Z')",
                UUID.randomUUID(), FARM, item, lot, bin, totalIdr, refType, refId, USER);
    }
}
