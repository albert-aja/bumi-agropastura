package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.ReadingRequest;
import com.bumi.agropastura.dto.ApiDtos.SoilTestDto;
import com.bumi.agropastura.dto.ApiDtos.SoilTestRequest;
import com.bumi.agropastura.dto.NutrientDtos.NutrientApplicationDto;
import com.bumi.agropastura.dto.NutrientDtos.NutrientApplicationRequest;
import com.bumi.agropastura.entity.CalculationResult;
import com.bumi.agropastura.entity.FieldReading;
import com.bumi.agropastura.events.OutboxDispatcher;
import com.bumi.agropastura.fertilizer.CreditAllocationService;
import com.bumi.agropastura.fertilizer.FertilizerBatchService;
import com.bumi.agropastura.fertilizer.FertilizerDtos.BatchRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.BomLineRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.DispositionRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.QaLogRequest;
import com.bumi.agropastura.fertilizer.FertilizerDtos.TransferDto;
import com.bumi.agropastura.fertilizer.FertilizerDtos.TransferRequest;
import com.bumi.agropastura.fertilizer.FertilizerStockService;
import com.bumi.agropastura.mapper.FieldReadingMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** flora.npk@1 against the dev seed: late inputs, the next-day cascade, the block-to-zone credit split. */
class FloraNpkServiceTest extends FieldModulesTestBase {

    static final String NPK = "flora.npk";
    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID USER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    static final UUID NORTH = UUID.fromString("d0000000-0000-0000-0000-000000000001");
    static final UUID SOUTH = UUID.fromString("d0000000-0000-0000-0000-000000000002");

    @Autowired SoilTestService soilTests;
    @Autowired SalinityService salinity;
    @Autowired FloraNpkService npk;
    @Autowired NutrientService nutrients;
    @Autowired FertilizerBatchService batches;
    @Autowired FertilizerStockService stock;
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

    /** A released batch of 1000 kg holding 2 % N, 1 % P2O5 and 1 % K2O. */
    private UUID releasedBatch() {
        UUID id = batches.create(FARM, ORG, new BatchRequest("NPK-" + UUID.randomUUID(), "solid",
                LocalDate.of(2026, 11, 1), bd("1000"), null, null, List.of(new BomLineRequest("internal_manure",
                "Manure", null, bd("1000"), bd("100"), bd("2"), bd("1"), bd("1"), null))), USER);
        batches.addQaLog(FARM, id, new QaLogRequest(bd("32"), bd("35"), bd("18"), null, null, null, null, null), USER);
        batches.changeDisposition(FARM, id, new DispositionRequest("INTERNAL_READY", "test", null), USER);
        return id;
    }

    private TransferDto transfer(UUID block, String quantity, LocalDate date) {
        return stock.transfer(FARM, ORG, new TransferRequest(releasedBatch(), block, bd(quantity), date, null, null),
                null, USER);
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
    void internalTransfer_splitsOverActiveZones_andTheCreditReachesTheBalanceAndTheNextDay() {
        TransferDto t = transfer(NORTH, "100", D1);
        // 100 kg of the batch: 2 kg N, 1 kg P2O5 = 0.4364 kg P, 1 kg K2O = 0.8301 kg K
        assertEquals(0, bd("2").compareTo(t.estimatedNKg()));
        assertEquals(0, bd("0.4364").compareTo(t.estimatedPKg()));
        assertEquals(0, bd("0.8301").compareTo(t.estimatedKKg()));

        outbox.dispatchOnce(100);
        assertEquals(List.of(D1), pending(NPK, CORN01));
        drain();

        Map<String, Object> first = npkDay(CORN01, D1);
        assertEquals(20, num(first, "creditNKgHa"), 1e-9);    // 2 kg on 0.1 ha
        assertEquals(4.364, num(first, "creditPKgHa"), 1e-9);
        Map<String, Object> next = npkDay(CORN01, D2);        // yesterday: the cascade reached it
        assertEquals(num(first, "nCloseKgHa"), num(next, "nOpenKgHa"), 1e-9);
        assertEquals(num(first, "nOrgCloseKgHa"), num(next, "nOrgOpenKgHa"), 1e-9);
    }

    @Test
    void splitIsProportionalToAreaAndAddsUpExactly() {
        transfer(SOUTH, "100", D1);
        List<Map<String, Object>> rows = jdbc.queryForList("select zone_id, allocation_fraction, allocated_n_kg, "
                + "allocated_k_kg from fertilizer_credit_zone_allocations where credit_date = ? order by zone_id", D1);
        assertEquals(List.of(NAPIER, CORN02), rows.stream().map(r -> r.get("zone_id")).toList());
        assertEquals(1.5151, ((BigDecimal) rows.get(0).get("allocated_n_kg")).doubleValue(), 1e-9); // 2500 / 3300
        assertEquals(0, bd("2").compareTo(((BigDecimal) rows.get(0).get("allocated_n_kg"))
                .add((BigDecimal) rows.get(1).get("allocated_n_kg"))));
        assertEquals(0, bd("0.8301").compareTo(((BigDecimal) rows.get(0).get("allocated_k_kg"))
                .add((BigDecimal) rows.get(1).get("allocated_k_kg"))));
    }

    @Test
    void blockWithoutActiveZones_raisesAnAlertInsteadOfLosingTheCredit() {
        jdbc.update("update zones set is_active = false where block_id = ?", NORTH);
        transfer(NORTH, "100", D1);
        assertEquals(0, jdbc.queryForObject("select count(*) from fertilizer_credit_zone_allocations "
                + "where credit_date = ?", Integer.class, D1));
        assertTrue(live(CreditAllocationService.UNALLOCATED));
    }

    @Test
    void applicationAndItsVoid_recalculateThatDayAndTheNext() {
        double without = num(runNpk(CORN02, D1).getOutputs(), "nCloseKgHa");
        runNpk(CORN02, D2);
        NutrientApplicationDto a = nutrients.apply(zones.selectById(CORN02), new NutrientApplicationRequest(D1, "Urea",
                null, bd("8"), null, null, null, "manual", "measured", null), USER);
        assertEquals(0, bd("100").compareTo(a.elementalNKgHa())); // 8 kg on 0.08 ha
        drain();
        assertEquals(without + 100, num(npkDay(CORN02, D1), "nCloseKgHa"), 1e-9);
        double nextWith = num(npkDay(CORN02, D2), "nOpenKgHa");

        NutrientApplicationDto voided = nutrients.voidApplication(zones.selectById(CORN02), a.id(), "typo", USER);
        assertTrue(voided.voided());
        assertThrows(ConflictException.class,
                () -> nutrients.voidApplication(zones.selectById(CORN02), a.id(), "again", USER));
        drain();
        assertEquals(without, num(npkDay(CORN02, D1), "nCloseKgHa"), 1e-9);
        assertEquals(nextWith - 100, num(npkDay(CORN02, D2), "nOpenKgHa"), 1e-9);
        assertEquals(List.of(), nutrients.list(CORN02, false));
        assertEquals(1, nutrients.list(CORN02, true).size());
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
        assertTrue(live("FERTILIZER_LEACH_LOSS"));
        Map<String, Object> second = npkDay(CORN01, march.plusDays(1));
        assertTrue(num(second, "nOpenKgHa") < unleached);
        assertEquals(num(first, "nCloseKgHa"), num(second, "nOpenKgHa"), 1e-9);
        assertEquals(num(npkDay(CORN01, march.plusDays(3)), "nCloseKgHa"),
                num(npkDay(CORN01, march.plusDays(4)), "nOpenKgHa"), 1e-9);
    }

    @Test
    void nightlyQueuesEveryActiveZone_andTheBalanceReadShowsIt() {
        scheduler.tick();
        assertEquals(List.of(D2), pending(NPK, NAPIER));
        assertEquals(List.of(D2), pending(NPK, CORN01));
        assertNull(nutrients.balance(zones.selectById(NAPIER)).runId());
        drain();
        var balance = nutrients.balance(zones.selectById(NAPIER));
        assertEquals(D2, balance.date());
        assertNotNull(balance.runId());
        assertNotNull(balance.nCloseKgHa());
        assertNull(balance.nLeachedKgHa());
    }
}
