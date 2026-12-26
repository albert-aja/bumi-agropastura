package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.ReadingRequest;
import com.bumi.agropastura.dto.ApiDtos.SoilTestDto;
import com.bumi.agropastura.dto.ApiDtos.SoilTestRequest;
import com.bumi.agropastura.entity.CalculationResult;
import com.bumi.agropastura.entity.FieldReading;
import com.bumi.agropastura.events.OutboxDispatcher;
import com.bumi.agropastura.fertilizer.FertilizerBatchService;
import com.bumi.agropastura.fertilizer.FertilizerDtos.BatchRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.BomLineRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.DispositionRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.NutrientEntryRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.PolicyRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.QaLogRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.TransferDto;
import com.bumi.agropastura.fertilizer.FertilizerDtos.TransferRequest;
import com.bumi.agropastura.fertilizer.FertilizerPolicyService;
import com.bumi.agropastura.fertilizer.FertilizerStockService;
import com.bumi.agropastura.fertilizer.NutrientBalanceService;
import com.bumi.agropastura.mapper.FieldReadingMapper;
import com.bumi.agropastura.platform.NutrientRecalcService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** flora.npk@1 against the dev seed and block fertilizer ledger: late inputs, cascades, area splits, pk_unit. */
class FloraNpkServiceTest extends FieldModulesTestBase {

    static final String NPK = "flora.npk";
    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID USER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    static final UUID NORTH = UUID.fromString("d0000000-0000-0000-0000-000000000001");
    static final UUID SOUTH = UUID.fromString("d0000000-0000-0000-0000-000000000002");

    @Autowired SoilTestService soilTests;
    @Autowired SalinityService salinity;
    @Autowired FloraNpkService npk;
    @Autowired FertilizerBatchService batches;
    @Autowired FertilizerStockService stock;
    @Autowired FertilizerPolicyService policies;
    @Autowired NutrientBalanceService ledger;
    @Autowired OutboxDispatcher outbox;
    @Autowired FieldReadingMapper readings;

    private SoilTestRequest test(UUID zone, LocalDate date, String ec, String n, String p, String k, String unit,
                                 String basis, String depth, String density) {
        return new SoilTestRequest(zone, date, bd(ec), bd(n), bd(p), bd(k), null, unit, basis, bd(depth), bd(density),
                "manual", "measured", null);
    }

    private Map<String, Object> npkDay(UUID zone, LocalDate day) {
        CalculationResult r = latest(NPK, zone, day);
        assertNotNull(r, "no accepted flora.npk result for " + day);
        return r.getOutputs();
    }

    private CalculationResult runNpk(UUID zone, LocalDate day) {
        return result(npk.run(NPK, FARM, zone, day, key(), null).runId());
    }

    /** A released batch of 1000 kg holding 2 % N, 1 % P and 1 % K with the requested form and pk_unit. */
    private UUID releasedBatch(String form, String pkUnit) {
        UUID id = batches.create(FARM, ORG, new BatchRequest("NPK-" + UUID.randomUUID(), form,
                LocalDate.of(2026, 11, 1), bd("1000"), null, null, pkUnit,
                List.of(new BomLineRequest("internal_manure", "Manure", null, bd("1000"), bd("100"),
                        bd("2"), bd("1"), bd("1"), null))), USER);
        batches.addQaLog(FARM, id, new QaLogRequest(bd("32"), bd("35"), bd("18"), null, null, null, null, null), USER);
        batches.changeDisposition(FARM, id, new DispositionRequest("INTERNAL_READY", "test", null), USER);
        return id;
    }

    private TransferDto transfer(UUID block, String form, String pkUnit, String quantity, LocalDate date) {
        return stock.transfer(FARM, ORG, new TransferRequest(releasedBatch(form, pkUnit), block, bd(quantity), date,
                null, null), null, USER);
    }

    @Test
    void npkOnlyTest_doesNotHideTheEcFromSalinity() {
        soilTests.add(zones.selectById(CORN02), test(CORN02, D1, "5", null, null, null, null, null, null, null), USER);
        soilTests.add(zones.selectById(CORN02), test(CORN02, D2, null, "80", null, null, null, null, null, null), USER);

        SoilTestDto inForce = soilTests.resolve(CORN02, D2).orElseThrow();
        assertEquals(0, bd("5").compareTo(inForce.ecEDsM()));
        UUID run = salinity.run("flora.salinity", FARM, CORN02, D2, key(), null).runId();
        assertTrue(result(run).getOutputs().containsKey("soilEcExcessDsM"));
        assertTrue(live("SALINITY_LEACHING_REQUIRED"));
    }

    @Test
    void soilTestIsStoredElemental_andRejectsWhatCannotBeConverted() {
        UUID id = soilTests.add(zones.selectById(CORN02),
                test(CORN02, D2, null, "10", "10", "10", "mg_kg", "oxide", "20", "1.3"), USER);
        SoilTestDto t = soilTests.list(CORN02).stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
        assertEquals(0, bd("26").compareTo(t.availableNKgHa()));
        assertEquals(0, bd("11.3464").compareTo(t.availablePKgHa()));
        assertEquals(0, bd("21.5826").compareTo(t.availableKKgHa()));
        assertNull(t.ecEDsM());

        var zone = zones.selectById(CORN02);
        for (SoilTestRequest bad : List.of(
                test(CORN02, D2, null, null, null, null, null, null, null, null),
                test(CORN02, D2, null, null, "10", null, null, null, null, null),
                test(CORN02, D2, null, "10", null, null, "mg_kg", null, "20", null))) {
            assertThrows(IllegalArgumentException.class, () -> soilTests.add(zone, bad, USER));
        }
    }

    @Test
    void lateSoilTest_reanchorsThatDayAndCascades_oldOneOnlyWarns() {
        runNpk(CORN02, D1);
        runNpk(CORN02, D2);
        soilTests.add(zones.selectById(CORN02), test(CORN02, D1, null, "500", null, null, null, null, null, null), USER);
        assertEquals(List.of(D1), pending(NPK, CORN02));
        drain();
        assertEquals(500, num(npkDay(CORN02, D1), "nOpenKgHa"), 1e-9);
        assertEquals(num(npkDay(CORN02, D1), "nCloseKgHa"), num(npkDay(CORN02, D2), "nOpenKgHa"), 1e-9);

        soilTests.add(zones.selectById(CORN02),
                test(CORN02, D1.minusDays(90), null, "1", null, null, null, null, null, null), USER);
        assertEquals(List.of(), pending(NPK, CORN02));
        assertTrue(live("RECALC_WINDOW_EXCEEDED"));
    }

    @Test
    void internalTransfer_splitsByZoneArea_appliesLedgerLossAndPkUnit_andCascades() {
        // 100 kg solid oxide batch -> 2 kg N (stored raw), 1 kg P2O5, 1 kg K2O on NORTH (CORN01 = 0.1 ha)
        TransferDto t = transfer(NORTH, "solid", "oxide", "100", D1);
        assertEquals(0, bd("2").compareTo(t.estimatedNKg()));
        assertEquals(0, bd("1").compareTo(t.estimatedPKg()));
        assertEquals(0, bd("1").compareTo(t.estimatedKKg()));

        outbox.dispatchOnce(100);
        assertEquals(List.of(D1), pending(NPK, CORN01));
        drain();

        Map<String, Object> first = npkDay(CORN01, D1);
        // 2 kg / 0.1 ha = 20 kg/ha N; 0.4364 kg / 0.1 ha = 4.364 kg/ha P; 0.8301 kg / 0.1 ha = 8.301 kg/ha K
        assertEquals(20.0, num(first, "creditNKgHa"), 1e-9);
        assertEquals(4.364, num(first, "creditPKgHa"), 1e-9);
        assertEquals(8.301, num(first, "creditKKgHa"), 1e-9);
        // Solid default loss = 30%: 20 * 0.70 = 14 enters organic N pool (seed 013 has org N = 200 for CORN01 -> 214 total)
        double expectedOrgPool = 200.0 + 14.0;
        assertEquals(expectedOrgPool * 0.005, num(first, "nReleasedKgHa"), 1e-9);
        assertEquals(expectedOrgPool * 0.995, num(first, "nOrgCloseKgHa"), 1e-9);

        Map<String, Object> next = npkDay(CORN01, D2); // cascade reached yesterday
        assertEquals(num(first, "nCloseKgHa"), num(next, "nOpenKgHa"), 1e-9);
        assertEquals(num(first, "nOrgCloseKgHa"), num(next, "nOrgOpenKgHa"), 1e-9);
    }

    @Test
    void liquidBatchAndCustomPolicyLoss_applyCorrectNLossRate() {
        // Liquid default: 15% loss -> 20 * 0.85 = 17 kg/ha into organic N pool
        transfer(NORTH, "liquid", "element", "100", D1);
        outbox.dispatchOnce(100);
        drain();
        double liquidPool = 200.0 + 17.0;
        assertEquals(liquidPool * 0.005, num(npkDay(CORN01, D1), "nReleasedKgHa"), 1e-9);

        // Custom org policy: 10% solid loss effective D2
        policies.create(ORG, new PolicyRequest(D2, 21, 14, bd("40"), bd("50"), bd("25"),
                bd("10"), bd("5"), null, null, "test policy"), USER);
        transfer(NORTH, "solid", "element", "100", D2);
        outbox.dispatchOnce(100);
        drain();
        double prevOrg = num(npkDay(CORN01, D1), "nOrgCloseKgHa");
        double customPool = prevOrg + 20.0 * 0.90;
        assertEquals(customPool * 0.005, num(npkDay(CORN01, D2), "nReleasedKgHa"), 1e-3);
    }

    @Test
    void multiZoneBlock_splitsCreditProportionallyToArea() {
        // SOUTH has NAPIER (2500 m2) and CORN02 (800 m2) = 3300 m2 total
        transfer(SOUTH, "solid", "element", "100", D1);
        outbox.dispatchOnce(100);
        drain();

        double totalN = num(npkDay(NAPIER, D1), "creditNKgHa") * 0.25
                + num(npkDay(CORN02, D1), "creditNKgHa") * 0.08;
        assertEquals(2.0, totalN, 1e-3);
        // Same kg/ha on both zones when split proportionally to area!
        assertEquals(num(npkDay(NAPIER, D1), "creditNKgHa"), num(npkDay(CORN02, D1), "creditNKgHa"), 1e-3);
    }

    @Test
    void unconfirmedPkUnit_excludesPK_confirmingUnitRecalculates() {
        // 1. Homemade credit with pkUnit = null
        transfer(NORTH, "solid", null, "100", D1);
        outbox.dispatchOnce(100);
        drain();
        UUID creditId = jdbc.queryForObject(
                "select id from fertilizer_nutrient_credits where block_id = ? and credit_date = ?",
                UUID.class, NORTH, D1);

        // 2. Purchased input with pkUnit = null
        UUID entryId = ledger.addEntry(FARM, new NutrientEntryRequest(NORTH, "purchased_input", D1,
                bd("4"), bd("2"), bd("2"), "old bag", null), null, USER).id();
        drain();

        Map<String, Object> before = npkDay(CORN01, D1);
        assertEquals(20.0, num(before, "creditNKgHa"), 1e-9);
        assertEquals(0.0, num(before, "creditPKgHa"), 1e-9);
        assertEquals(0.0, num(before, "creditKKgHa"), 1e-9);
        assertEquals(40.0, num(before, "appliedNKgHa"), 1e-9);
        assertEquals(0.0, num(before, "appliedPKgHa"), 1e-9);
        assertEquals(0.0, num(before, "appliedKKgHa"), 1e-9);

        // Confirm both as oxide -> recalculates immediately
        ledger.confirmCreditPkUnit(FARM, creditId, "oxide");
        ledger.confirmEntryPkUnit(FARM, entryId, "oxide");
        drain();

        Map<String, Object> after = npkDay(CORN01, D1);
        assertEquals(4.364, num(after, "creditPKgHa"), 1e-9);
        assertEquals(8.301, num(after, "creditKKgHa"), 1e-9);
        assertEquals(8.728, num(after, "appliedPKgHa"), 1e-9);
        assertEquals(16.602, num(after, "appliedKKgHa"), 1e-9);
    }

    @Test
    void purchasedInputAndVoid_updateBalanceAndCascade_baselineAndRemovalIgnored() {
        UUID entryId = ledger.addEntry(FARM, new NutrientEntryRequest(NORTH, "purchased_input", D1,
                bd("4"), bd("4"), bd("4"), "NPK", "oxide"), null, USER).id();
        // soil_baseline and crop_removal must NOT feed flora.npk@1
        ledger.addEntry(FARM, new NutrientEntryRequest(NORTH, "soil_baseline", D1,
                bd("999"), bd("999"), bd("999"), "baseline", "element"), null, USER);
        ledger.addEntry(FARM, new NutrientEntryRequest(NORTH, "crop_removal", D1,
                bd("500"), bd("500"), bd("500"), "harvest", "element"), null, USER);
        drain();

        assertEquals(40.0, num(npkDay(CORN01, D1), "appliedNKgHa"), 1e-9);
        assertEquals(17.456, num(npkDay(CORN01, D1), "appliedPKgHa"), 1e-9);
        assertEquals(33.204, num(npkDay(CORN01, D1), "appliedKKgHa"), 1e-9);

        double withApp = num(npkDay(CORN01, D2), "nOpenKgHa");
        ledger.voidEntry(FARM, entryId, null, USER);
        drain();
        assertEquals(0.0, num(npkDay(CORN01, D1), "appliedNKgHa"), 1e-9);
        assertEquals(withApp - 40.0, num(npkDay(CORN01, D2), "nOpenKgHa"), 1e-9);
    }

    @Test
    void blockWithoutActiveZones_raisesUnallocatedWarning() {
        jdbc.update("update zones set is_active = false where block_id = ?", NORTH);
        assertEquals(0, jdbc.queryForObject("select count(*) from anomaly_alerts where farm_id = ? and code = ?",
                Integer.class, FARM, NutrientRecalcService.UNALLOCATED));
        transfer(NORTH, "solid", "element", "50", D1);
        outbox.dispatchOnce(100);
        assertEquals(1, jdbc.queryForObject("select count(*) from anomaly_alerts where farm_id = ? and code = ?",
                Integer.class, FARM, NutrientRecalcService.UNALLOCATED));

        ledger.addEntry(FARM, new NutrientEntryRequest(NORTH, "purchased_input", D1,
                bd("5"), bd("1"), bd("1"), "no zone", "element"), null, USER);
        assertEquals(2, jdbc.queryForObject("select count(*) from anomaly_alerts where farm_id = ? and code = ?",
                Integer.class, FARM, NutrientRecalcService.UNALLOCATED));
    }

    @Test
    void waterBalanceDrainageCascadesIntoTheBalanceAndTheFollowingDays() {
        LocalDate march = LocalDate.of(2026, 3, 1);
        clock.now = local(march.plusDays(5), "12:00");
        var zone = zones.selectById(CORN01);
        for (int i = 0; i < 5; i++) assertNull(runNpk(CORN01, march.plusDays(i)).getOutputs().get("nLeachedKgHa"));
        double unleached = num(npkDay(CORN01, march.plusDays(1)), "nOpenKgHa");
        for (int i = 0; i < 5; i++) runService.run(zone, march.plusDays(i), key(), null);

        FieldReading cur = readings.selectOne(new LambdaQueryWrapper<FieldReading>()
                .eq(FieldReading::getZoneId, CORN01).eq(FieldReading::getReadingDate, march)
                .eq(FieldReading::getIsCurrent, true));
        inputs.saveReading(zone, new ReadingRequest(CORN01, march, bd("300"), "manual", "measured",
                cur.getTempMaxC(), cur.getTempMaxSource(), cur.getTempMaxQuality(), cur.getEt0Mm(), cur.getEt0Source(),
                cur.getEt0Quality(), cur.getSoilMoistureMm(), cur.getSoilMoistureSource(),
                cur.getSoilMoistureQuality()), null);
        drain();

        Map<String, Object> first = npkDay(CORN01, march);
        assertTrue(num(first, "nLeachedKgHa") > 5, first.toString());
        assertTrue(jdbc.queryForObject(
                "select count(*) from anomaly_alerts where zone_id = ? and code = 'FERTILIZER_LEACH_LOSS'",
                Integer.class, CORN01) >= 1);
        Map<String, Object> second = npkDay(CORN01, march.plusDays(1));
        assertTrue(num(second, "nOpenKgHa") < unleached);
        assertEquals(num(first, "nCloseKgHa"), num(second, "nOpenKgHa"), 1e-9);
        assertEquals(num(npkDay(CORN01, march.plusDays(3)), "nCloseKgHa"),
                num(npkDay(CORN01, march.plusDays(4)), "nOpenKgHa"), 1e-9);
    }
}
