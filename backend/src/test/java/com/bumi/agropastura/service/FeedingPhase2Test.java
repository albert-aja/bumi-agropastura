package com.bumi.agropastura.service;

import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillInputLine;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillMixRequest;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillRunDto;
import com.bumi.agropastura.livestock.FeedDtos.FeedNutrientSpecRequest;
import com.bumi.agropastura.livestock.FeedMillService;
import com.bumi.agropastura.livestock.FeedNutrientService;
import com.bumi.agropastura.livestock.FeedingService;
import com.bumi.agropastura.transfers.TransferDtos.TransferCreateRequest;
import com.bumi.agropastura.transfers.TransferService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Home-grown feed QA hold, feed-mill mixing and fauna.ration@2 selection through the database. */
class FeedingPhase2Test extends FieldModulesTestBase {

    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");

    @Autowired InventoryService inventory;
    @Autowired TransferService transfers;
    @Autowired FeedingService feeding;
    @Autowired FeedMillService mill;
    @Autowired FeedNutrientService nutrients;
    @Autowired FaunaRationService rations;

    LocalDate today;
    UUID org, bin, grass, bran, mixed, grassLot, branLot, herd;

    @BeforeEach
    void setUp() {
        today = LocalDate.now();
        clock.now = local(today, "12:00");
        org = jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, FARM);
        String code = UUID.randomUUID().toString().substring(0, 8);
        UUID warehouse = jdbc.queryForObject("insert into inv_warehouses (organization_id, farm_id, code, name,"
                + " created_by) values (?,?,?,'Feed store',?) returning id", UUID.class, org, FARM, "W-" + code,
                SUPERVISOR);
        bin = jdbc.queryForObject("insert into inv_bins (warehouse_id, farm_id, code, created_by)"
                + " values (?,?,'B1',?) returning id", UUID.class, warehouse, FARM, SUPERVISOR);
        grass = item("GR-" + code);
        bran = item("BR-" + code);
        mixed = item("MX-" + code);
        grassLot = receive(grass, "G1", "100", "1000");
        branLot = receive(bran, "B1", "100", "4000");
        UUID pen = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name, area_m2)"
                + " values (?,?,'Pen',60) returning id", UUID.class, FARM, "P-" + code);
        herd = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head,"
                        + " created_at) values (?,?,'Herd','cattle',?,10,?) returning id", UUID.class, FARM,
                "H-" + code, pen, Timestamp.from(local(today.minusDays(60), "08:00")));
    }

    UUID item(String code) {
        return jdbc.queryForObject("insert into inv_items (organization_id, code, name, category, uom_code, created_by)"
                + " values (?,?,?,'feed','kg',?) returning id", UUID.class, org, code, code, SUPERVISOR);
    }

    UUID receive(UUID item, String lot, String kg, String cost) {
        return inventory.receiveWithLedger(FARM, org, SUPERVISOR,
                new ReceiptRequest(item, bin, lot, today.plusDays(30), bd(kg), bd(cost))).lotId();
    }

    void plan(UUID item) {
        jdbc.update("insert into lvs_ration_plans (farm_id, group_id, item_id, kg_per_head_day, valid_from, created_by)"
                + " values (?,?,?,2,?,?)", FARM, herd, item, today.minusDays(30), SUPERVISOR);
    }

    void spec(UUID item, String dm, String cp, String me) {
        nutrients.add(FARM, org, SUPERVISOR, new FeedNutrientSpecRequest(item, today.minusDays(30), bd(dm), null,
                bd(cp), bd(me), null, "lab_assay", null));
    }

    FeedingService.FeedingCommand feed(UUID item, String kg) {
        return feed(item, kg, today);
    }

    FeedingService.FeedingCommand feed(UUID item, String kg, LocalDate day) {
        return new FeedingService.FeedingCommand(null, herd, item, null, bd(kg), "kg",
                local(day, "07:00").atOffset(ZoneOffset.UTC), null, null);
    }

    Map<String, Object> ration(LocalDate day) {
        var outcome = rations.run("fauna.ration", FARM, herd, day, key(), SUPERVISOR);
        return outcome.runId() == null ? null : result(outcome.runId()).getOutputs();
    }

    @Test
    void homeGrownFeedCannotBeDrawnUntilReleased() {
        UUID forage = item("FG-" + UUID.randomUUID().toString().substring(0, 8));
        transfers.create(FARM, org, SUPERVISOR, new TransferCreateRequest(today, "crop", null, "inventory", null,
                "residue_to_feed", "Napier", bd("50"), "kg", null, null, null, null, "receive", forage, bin,
                today.plusDays(20), null, null, null));
        UUID lot = jdbc.queryForObject("select id from inv_lots where item_id = ?", UUID.class, forage);
        assertEquals("manual", jdbc.queryForObject("select inv_lot_block_reason(?)", String.class, lot));
        assertEquals("HOME_GROWN_FEED_QA_PENDING", jdbc.queryForObject(
                "select reason from inv_lot_hold_events where lot_id = ?", String.class, lot));

        assertEquals("QA_HOLD", jdbc.queryForObject(
                "select reason_code from inv_lot_hold_events where lot_id = ?", String.class, lot));

        var held = feeding.record(FARM, org, SUPERVISOR, feed(forage, "5"));
        assertEquals("short", held.stockStatus());
        assertEquals(0, held.issuedKg().signum());

        inventory.releaseLot(FARM, org, SUPERVISOR, lot, "inspected");
        assertEquals("posted", feeding.record(FARM, org, SUPERVISOR, feed(forage, "5")).stockStatus());
    }

    FeedMillMixRequest mixOf(boolean record) {
        return new FeedMillMixRequest(today, mixed, bin, today.plusDays(10),
                List.of(new FeedMillInputLine(grassLot, bd("30")), new FeedMillInputLine(branLot, bd("10"))),
                record, null);
    }

    @Test
    void mixConsumesLotsBlendsCostAndNutrientsAndTraces() {
        spec(grass, "20", "10", "8");
        spec(bran, "90", "15", "12");

        FeedMillRunDto run = mill.mix(FARM, org, SUPERVISOR, mixOf(true));

        assertEquals(0, bd("40").compareTo(run.totalKg()));
        assertEquals(0, bd("37.50").compareTo(run.dryMatterPct()));
        // dry matter: 6 kg grass + 9 kg bran
        assertEquals(0, bd("13.00").compareTo(run.crudeProteinPct()));
        assertEquals(0, bd("10.40").compareTo(run.meMjKg()));
        assertEquals(0, bd("1750.00").compareTo(run.unitCostIdrPerKg()));
        assertTrue(run.specRecorded());
        assertEquals(2, run.inputs().size());
        assertEquals(0, bd("70").compareTo(jdbc.queryForObject(
                "select sum(quantity) from inv_ledger where lot_id = ?", BigDecimal.class, grassLot)));
        assertEquals(1, jdbc.queryForObject("select count(*) from inv_lot_trace_links where inv_lot_id = ?",
                Integer.class, run.outputLotId()));
        assertEquals(1, mill.runs(FARM).stream().filter(r -> r.id().equals(run.id())).count());
    }

    @Test
    void mixRefusesAHeldLotAndLeavesUnknownCostAndNutrientsNull() {
        inventory.holdLot(FARM, org, SUPERVISOR, branLot, "mouldy");
        assertThrows(ConflictException.class, () -> mill.mix(FARM, org, SUPERVISOR, mixOf(true)));
        inventory.releaseLot(FARM, org, SUPERVISOR, branLot, "rechecked");

        FeedMillRunDto run = mill.mix(FARM, org, SUPERVISOR, mixOf(true));
        assertNull(run.dryMatterPct());
        assertFalse(run.specRecorded());
    }

    @Test
    void rationVersionFollowsTheNutrientSpecs() {
        LocalDate older = today.minusDays(2), yesterday = today.minusDays(1);
        plan(grass);
        feeding.record(FARM, org, SUPERVISOR, feed(grass, "20", older));
        feeding.record(FARM, org, SUPERVISOR, feed(grass, "20", yesterday));
        assertFalse(ration(older).containsKey("rationModel"), "no spec: wet-kg version 1");

        spec(grass, "25", "10", "9");
        Map<String, Object> v2 = ration(yesterday);
        assertEquals("v2", v2.get("rationModel"));
        assertEquals(5.0, num(v2, "dmiKg"));
        var row = rations.analytics(FARM).stream().filter(a -> a.groupId().equals(herd)).findFirst().orElseThrow();
        assertEquals(2, row.moduleVersion());
        assertEquals(5.0, row.dmiKg());

        plan(bran);
        spec(bran, null, "15", null);
        var outcome = rations.run("fauna.ration", FARM, herd, yesterday, key(), SUPERVISOR);
        assertEquals("incomplete", jdbc.queryForObject("select status from calculation_runs where id = ?",
                String.class, outcome.runId()));
    }

    @Test
    void aHerdOfAnUnfedSpeciesIsSkipped() {
        plan(grass);
        String code = "nofeed-" + UUID.randomUUID().toString().substring(0, 8);
        UUID profile = jdbc.queryForObject("insert into species_profiles (organization_id, code, name, species_key,"
                + " category, purpose) values (?,?,'No feed','cattle','livestock','meat') returning id", UUID.class, org, code);
        UUID version = jdbc.queryForObject("insert into species_profile_versions (species_profile_id, version,"
                        + " uses_feed, feed_mode) values (?,1,false,'none') returning id",
                UUID.class, profile);
        jdbc.update("insert into herd_profile_assignments (farm_id, group_id, species_profile_version_id,"
                + " effective_from, created_by) values (?,?,?,?,?)", FARM, herd, version, today.minusDays(30),
                SUPERVISOR);

        Map<String, Object> out = ration(today);
        assertEquals(List.of(), out.get("activeCodes"));
        assertNull(out.get("dmiKg"));
    }
}
