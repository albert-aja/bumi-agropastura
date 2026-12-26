package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * hydraulics.line@1 through the database, and its split of the clog/leak check with water_balance@2.
 * L-A: 100 L/min, corn 0.6 and napier 0.4. L-B: 250 L/min, napier only (2500 m2).
 */
class HydraulicsLineRunTest extends FieldModulesTestBase {

    static final String M = "hydraulics.line", CLOG = "CLOGGED_LINE", BURST = "PIPE_BURST_LEAK", SUSPECT = "SUSPECT_CLOG_OR_LEAK";

    @Autowired HydraulicsLineService hydraulics;
    @Autowired com.bumi.agropastura.mapper.FarmMapper farms;
    @Autowired com.bumi.agropastura.platform.jobs.JobQueue queue;

    private void nominal(UUID line) {
        lineAttributes.add(FARM, new LineAttributeRequest(line, LocalDate.of(2026, 1, 1), "drip", bd("0.3"), bd("0.5"), null,
                bd("250")), null);
    }

    private ModuleRunRecorder.Outcome run(UUID line, LocalDate d) {
        return hydraulics.run(M, FARM, line, d, key(), null);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> window(UUID line, LocalDate d, int i) {
        return ((List<Map<String, Object>>) latest(M, line, d).getOutputs().get("windows")).get(i);
    }

    private Map<String, Object> water(LocalDate d) {
        inputs.saveReading(zones.selectById(NAPIER), new ReadingRequest(NAPIER, d, bd("0"), "manual", "measured",
                bd("30"), "manual", "measured", bd("5"), "weather_api", "imported", null, null, null), null);
        return runService.run(zones.selectById(NAPIER), d, key(), null).snapshot().outputs();
    }

    private void baseline() {
        inputs.saveBaseline(zones.selectById(NAPIER), new StorageBaselineRequest(NAPIER, D1, bd("60"), "manual", "measured"), null);
    }

    /** 1 January: the value from 06:00 to 07:00, else 0. */
    private void dayWithOneHour(UUID dev, String channel, String value) {
        samples(dev, channel, local(D1, "00:00"), 360, "0");
        samples(dev, channel, local(D1, "06:00"), 60, value);
        samples(dev, channel, local(D1, "07:00"), 1020, "0");
    }

    private String resolvedReason(String code) {
        return jdbc.queryForObject("select e.reason from alert_transitions e join anomaly_alerts a on a.id = e.alert_id "
                + "where a.code = ? and a.farm_id = ? and e.to_status = 'RESOLVED' order by e.created_at desc limit 1",
                String.class, code, FARM);
    }

    // ------------------------------------------------------------------ the module

    @Test
    void sharedLine_overlappingZones_haveOneWindowPerSetOfZones() {
        nominal(LINE_A);
        event(CORN01, LINE_A, D1, "06:00", "60");
        event(NAPIER, LINE_A, D1, "06:30", "60");
        UUID dev = meter("irrigation_line", LINE_A);
        samples(dev, "flow_l_min", local(D1, "06:00"), 90, "60");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 90, "350");
        run(LINE_A, D1);
        // 30 min alone, 30 min together (0.6 + 0.4), 30 min alone: each 30 share-minutes * 100 L/min
        assertEquals(List.of("06:00-06:30", "06:30-07:00", "07:00-07:30"),
                List.of(window(LINE_A, D1, 0).get("window"), window(LINE_A, D1, 1).get("window"), window(LINE_A, D1, 2).get("window")));
        assertEquals(3000, num(window(LINE_A, D1, 1), "expectedL"), 1e-9);
        assertEquals(0.6, num(window(LINE_A, D1, 0), "qRatio"), 1e-9);
        assertEquals(1.4, num(window(LINE_A, D1, 0), "pRatio"), 1e-9);
        var alert = alertsOf(CLOG).get(0);
        assertNull(alert.getZoneId(), "a line serves several zones");
        assertEquals("L-A", alert.getDetails().get("lineCode"));
        assertEquals(LINE_A + ":" + CLOG, alert.getDedupKey());
    }

    @Test
    void windowIsCutAtLocalMidnight() {
        nominal(LINE_B);
        event(NAPIER, LINE_B, D1, "23:30", "60");
        UUID dev = meter("irrigation_line", LINE_B);
        assertEquals(List.of(), pending(M, LINE_B), "logged before the meter was there");
        samples(dev, "flow_l_min", local(D1, "23:30"), 60, "250");
        run(LINE_B, D1);
        run(LINE_B, D2);
        assertEquals("23:30-00:00", window(LINE_B, D1, 0).get("window"));
        assertEquals("00:00-00:30", window(LINE_B, D2, 0).get("window"));
        assertEquals(1.0, num(window(LINE_B, D2, 0), "qRatio"), 1e-9);
    }

    @Test
    void withoutStartTimes_oneZoneIsComparedOverTheDay_twoCannotBe() {
        nominal(LINE_B);
        event(NAPIER, LINE_B, D1, null, "60");
        UUID b = meter("irrigation_line", LINE_B), a = meter("irrigation_line", LINE_A);
        dayWithOneHour(b, "flow_l_min", "375");
        dayWithOneHour(b, "pressure_kpa", "125");
        run(LINE_B, D1);
        assertEquals(1.5, num(window(LINE_B, D1, 0), "qRatio"), 1e-9);
        assertEquals(0.5, num(window(LINE_B, D1, 0), "pRatio"), 1e-9, "pressure only while water ran");
        assertEquals("CRITICAL", alertsOf(BURST).get(0).getSeverity());

        event(CORN01, LINE_A, D1, null, "60");
        event(NAPIER, LINE_A, D1, "08:00", "60");
        samples(a, "flow_l_min", local(D1, "00:00"), 1440, "10");
        assertEquals("incomplete", result(run(LINE_A, D1).runId()).getAcceptanceStatus());
    }

    @Test
    void idleDayIsSkipped_andUnloggedFlowIsIncomplete() {
        UUID dev = meter("irrigation_line", LINE_B);
        samples(dev, "flow_l_min", local(D1, "00:00"), 1440, "0");
        assertEquals("skipped", run(LINE_B, D1).status());
        samples(dev, "flow_l_min", local(D2, "06:00"), 60, "250");
        var r = result(run(LINE_B, D2).runId());
        assertEquals("incomplete", r.getAcceptanceStatus());
        assertEquals(List.of("irrigation_log"), r.getCompleteness().get("missing"));
    }

    @Test
    void alertResolvesOnlyByAnAcceptedNewerRun() {
        nominal(LINE_B);
        UUID dev = meter("irrigation_line", LINE_B);
        event(NAPIER, LINE_B, D2, "06:00", "60");
        samples(dev, "flow_l_min", local(D2, "06:00"), 60, "150");
        samples(dev, "pressure_kpa", local(D2, "06:00"), 60, "350");
        run(LINE_B, D2);
        assertTrue(live(CLOG));

        event(NAPIER, LINE_B, D1, "06:00", "60");
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "250");
        run(LINE_B, D1);
        assertTrue(live(CLOG), "an older normal day proves nothing about 2 January");

        event(NAPIER, LINE_B, D3, "06:00", "60");
        run(LINE_B, D3);
        assertTrue(live(CLOG), "no flow data: incomplete");
        samples(dev, "flow_l_min", local(D3, "06:00"), 60, "250");
        run(LINE_B, D3);
        assertTrue(live(CLOG), "3 January is not over");
        clock.now = local(D3.plusDays(1), "02:00");
        run(LINE_B, D3);
        assertFalse(live(CLOG));
    }

    // ------------------------------------------------------------------ the split with water_balance@2

    @Test
    void lateLineTelemetry_movesTheCheckFromTheZoneMeterToTheLine() {
        nominal(LINE_B);
        baseline();
        event(NAPIER, LINE_B, D1, "06:00", "60");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "5"); // 7200 of 15000 L
        aggregateLate();
        water(D1);
        assertTrue(live(SUSPECT), "no line meter: the zone meter judges");
        drain();

        UUID dev = meter("irrigation_line", LINE_B);
        dayWithOneHour(dev, "flow_l_min", "120");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "350");
        aggregateLate();
        assertEquals(List.of(D1), pending(M, LINE_B));
        assertEquals(List.of(D1), pending("water_balance", NAPIER));
        drain();
        assertFalse(live(SUSPECT));
        assertEquals(HydraulicsLineService.HANDED_TO_LINE, resolvedReason(SUSPECT));
        assertTrue(live(CLOG), "exactly one of the two holds an alert");
    }

    @Test
    void aLineJudgedNormal_isNotJudgedAgainByTheZoneMeter() {
        nominal(LINE_B);
        baseline();
        event(NAPIER, LINE_B, D1, "06:00", "60");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "5"); // 7200 of 15000 L
        UUID dev = meter("irrigation_line", LINE_B);
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "250");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "250");
        aggregateLate();
        assertFalse(water(D1).containsKey("qRatio"));
        run(LINE_B, D1);
        assertFalse(live(SUSPECT));
    }

    @Test
    void pressureWithoutFlow_leavesTheCheckToTheZoneMeter() {
        nominal(LINE_B);
        baseline();
        event(NAPIER, LINE_B, D1, "06:00", "60");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "5");
        samples(meter("irrigation_line", LINE_B), "pressure_kpa", local(D1, "00:00"), 1440, "350");
        aggregateLate();
        water(D1);
        assertEquals("incomplete", result(run(LINE_B, D1).runId()).getAcceptanceStatus());
        assertTrue(live(SUSPECT), "part 1 deferred here, so nobody judged this day");
    }

    /** Day 1: the line meter raises an alert at 60% flow. Day 2: it is silent and the napier zone meter reads normal. */
    private void lineAlertThenOnlyTheZoneMeter(UUID line, String clogPressure, String litresPerMinute) {
        nominal(line);
        baseline();
        UUID dev = meter("irrigation_line", line);
        event(NAPIER, line, D1, "06:00", "60");
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, line.equals(LINE_B) ? "150" : "60");
        if (clogPressure != null) samples(dev, "pressure_kpa", local(D1, "06:00"), 60, clogPressure);
        run(line, D1);
        assertTrue(live(clogPressure == null ? SUSPECT : CLOG));
        water(D1);
        assertTrue(live(clogPressure == null ? SUSPECT : CLOG), "1 January is judged by the line");
        event(NAPIER, line, D2, "06:00", "60");
        samples(meter("zone", NAPIER), "volume_l", local(D2, "00:00"), 1440, litresPerMinute);
        aggregateLate();
        assertEquals(1.0, num(water(D2), "qRatio"), 1e-3);
    }

    @Test
    void zoneMeter_closesTheSuspicionOfALineOnlyItUses() {
        lineAlertThenOnlyTheZoneMeter(LINE_B, null, "10.4167"); // 15000 L
        assertFalse(live(SUSPECT));
        assertEquals(HydraulicsLineService.HANDED_TO_ZONE, resolvedReason(SUSPECT));
    }

    @Test
    void zoneMeter_neverClosesADiagnosedClogOrBurst() {
        lineAlertThenOnlyTheZoneMeter(LINE_B, "350", "10.4167");
        assertTrue(live(CLOG), "only the line's own meter can show that it is over");
    }

    @Test
    void zoneMeter_doesNotCloseTheSuspicionOfASharedLine() {
        lineAlertThenOnlyTheZoneMeter(LINE_A, null, "4.16667"); // 6000 L = 100 * 60: napier runs alone
        assertTrue(live(SUSPECT), "the corn branch was not measured");
    }

    // ------------------------------------------------------------------ review round 1

    @Test
    void zonesIrrigatedOneAfterTheOther_areJudgedOneByOne() {
        nominal(LINE_A);
        event(CORN01, LINE_A, D1, "06:00", "30");
        event(NAPIER, LINE_A, D1, "06:30", "30");
        UUID dev = meter("irrigation_line", LINE_A);
        samples(dev, "flow_l_min", local(D1, "06:00"), 30, "100");
        samples(dev, "flow_l_min", local(D1, "06:30"), 30, "130");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 30, "250");
        samples(dev, "pressure_kpa", local(D1, "06:30"), 30, "150");
        run(LINE_A, D1);
        assertEquals(1.3, num(window(LINE_A, D1, 1), "qRatio"), 1e-9);
        assertTrue(live(BURST), "1.15 on average");
    }

    @Test
    void aShortOverlap_joinsTheNextWindow() {
        nominal(LINE_A);
        event(CORN01, LINE_A, D1, "06:00", "60");
        event(NAPIER, LINE_A, D1, "06:55", "60");
        samples(meter("irrigation_line", LINE_A), "flow_l_min", local(D1, "06:00"), 115, "100");
        run(LINE_A, D1);
        assertEquals("06:00-06:55", window(LINE_A, D1, 0).get("window"));
        assertEquals("06:55-07:55", window(LINE_A, D1, 1).get("window"));
    }

    @Test
    void aNormalLineWithoutPressure_leavesTheZoneMeterItsCheck() {
        nominal(LINE_B);
        baseline();
        event(NAPIER, LINE_B, D1, "06:00", "60");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "5"); // 7200 of 15000 L
        samples(meter("irrigation_line", LINE_B), "flow_l_min", local(D1, "06:00"), 60, "250");
        aggregateLate();
        water(D1);
        run(LINE_B, D1);
        assertTrue(live(SUSPECT));
        assertNotNull(alertsOf(SUSPECT).get(0).getZoneId());
    }

    @Test
    void withoutAStartTime_aMeterGap_isNotReadAsNoFlow_norFilledWithTheMean() {
        nominal(LINE_B);
        UUID dev = meter("irrigation_line", LINE_B);
        event(NAPIER, LINE_B, D1, null, "120"); // it ran at 06:00, while the meter was offline
        samples(dev, "flow_l_min", local(D1, "00:00"), 350, "0");
        samples(dev, "flow_l_min", local(D1, "08:10"), 950, "0");
        assertEquals("incomplete", result(run(LINE_B, D1).runId()).getAcceptanceStatus());

        event(NAPIER, LINE_B, D2, null, "240"); // fully recorded; 280 idle minutes are missing
        samples(dev, "flow_l_min", local(D2, "00:00"), 240, "250");
        samples(dev, "flow_l_min", local(D2, "04:00"), 920, "0");
        assertEquals("incomplete", result(run(LINE_B, D2).runId()).getAcceptanceStatus());
        assertFalse(live(SUSPECT));
    }

    @Test
    void anIrrigationPastMidnight_isCheckedAgainstTheMinutesOfEachDay() {
        nominal(LINE_B);
        baseline();
        UUID zoneMeter = meter("zone", NAPIER);
        samples(zoneMeter, "volume_l", local(D1, "00:00"), 1380, "0");
        samples(zoneMeter, "volume_l", local(D1, "23:00"), 120, "250");
        samples(zoneMeter, "volume_l", local(D2, "01:00"), 1380, "0");
        aggregateLate();
        water(D1);
        water(D2);
        event(NAPIER, LINE_B, D1, "23:00", "120");
        assertEquals(List.of(D1, D2), pending("water_balance", NAPIER));
        assertEquals(1.0, num(water(D1), "qRatio"), 1e-3);
        assertEquals(1.0, num(water(D2), "qRatio"), 1e-3);
        assertFalse(live(SUSPECT));
    }

    @Test
    void aPartlyJudgedOlderDay_doesNotDoubleANewerLineAlert() {
        nominal(LINE_B);
        baseline();
        UUID dev = meter("irrigation_line", LINE_B);
        event(NAPIER, LINE_B, D1, "06:00", "60");
        event(NAPIER, LINE_B, D1, "17:00", "60"); // silent
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "250");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "250");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "12.5");
        event(NAPIER, LINE_B, D2, "06:00", "60");
        samples(dev, "flow_l_min", local(D2, "06:00"), 60, "150");
        samples(dev, "pressure_kpa", local(D2, "06:00"), 60, "350");
        run(LINE_B, D2);
        aggregateLate();
        water(D1);
        assertTrue(live(CLOG));
        assertFalse(live(SUSPECT));
    }

    @org.springframework.beans.factory.annotation.Autowired com.bumi.agropastura.harvest.HarvestJobs harvest;

    @Test
    void scheduler_asksOncePerModule_notOncePerLine() {
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        var counting = new org.springframework.jdbc.core.JdbcTemplate(jdbc.getDataSource()) {
            private void count(String sql) { if (sql.contains("calc_jobs")) asked.incrementAndGet(); }
            @Override public <T> T queryForObject(String sql, Class<T> type, Object... args) { count(sql); return super.queryForObject(sql, type, args); }
            @Override public <T> List<T> queryForList(String sql, Class<T> type, Object... args) { count(sql); return super.queryForList(sql, type, args); }
        };
        var counted = new com.bumi.agropastura.platform.jobs.FieldModuleScheduler(farms, queue, counting, clock, harvest, true);
        counted.tick();
        int before = asked.getAndSet(0);
        meter("irrigation_line", LINE_B);
        meter("irrigation_line", LINE_C);
        counted.tick();
        assertEquals(List.of(D2), pending(M, LINE_C));
        assertEquals(before, asked.get());
        assertEquals(1, jdbc.queryForObject("select count(*) from pg_indexes where indexname = 'ix_calc_jobs_farm_module_date'", Integer.class));
    }


    @Test
    void anIrrigationTheLineCannotJudge_isStillCheckedByTheZoneMeter() {
        nominal(LINE_B);
        baseline();
        event(NAPIER, LINE_B, D1, "06:00", "60");
        event(NAPIER, LINE_B, D1, "17:00", "60");
        UUID dev = meter("irrigation_line", LINE_B);
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "250"); // silent at 17:00
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "250");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "12.5"); // 18000 L: 15000 + 3000 of 15000
        aggregateLate();
        assertEquals(0.6, num(water(D1), "qRatio"), 1e-3); // 18000 of 15000 metered by the line + 15000 expected
        run(LINE_B, D1);
        assertTrue(live(SUSPECT), "the 17:00 irrigation delivered 20%");
        assertNotNull(alertsOf(SUSPECT).get(0).getZoneId());
    }

    @Test
    void olderZoneDay_neitherClosesNorDoublesANewerLineAlert() {
        nominal(LINE_B);
        baseline();
        UUID dev = meter("irrigation_line", LINE_B);
        event(NAPIER, LINE_B, D1, "06:00", "60"); // line meter silent: the zone meter judges 1 January, and it is low
        event(NAPIER, LINE_B, D2, "06:00", "60");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "5");
        samples(dev, "flow_l_min", local(D2, "06:00"), 60, "150");
        samples(dev, "pressure_kpa", local(D2, "06:00"), 60, "350");
        run(LINE_B, D2);
        aggregateLate();
        water(D1);
        assertTrue(live(CLOG));
        assertFalse(live(SUSPECT), "2 January already describes the newer state of the line");
    }

    @Test
    void olderLineDay_neitherClosesNorDoublesANewerZoneAlert() {
        nominal(LINE_B);
        baseline();
        UUID dev = meter("irrigation_line", LINE_B);
        event(NAPIER, LINE_B, D1, "06:00", "60");
        event(NAPIER, LINE_B, D2, "06:00", "60"); // line meter silent
        samples(meter("zone", NAPIER), "volume_l", local(D2, "00:00"), 1440, "5");
        aggregateLate();
        water(D1);
        water(D2);
        assertTrue(live(SUSPECT));
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "150");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "350");
        run(LINE_B, D1);
        assertTrue(live(SUSPECT));
        assertFalse(live(CLOG));
    }

    // ------------------------------------------------------------------ the running share in water_balance@2 (spec 5.1)

    private double irrigatedMm(LocalDate d) {
        water(d);
        return runService.run(zones.selectById(NAPIER), d, key(), null).snapshot().actualIrrigationMm().doubleValue();
    }

    @Test
    void golden_aloneTheZoneGetsTheFullLineFlow_togetherItsShare() {
        baseline();
        event(NAPIER, LINE_A, D1, "06:00", "120");
        // alone: 100 L/min * 120 min = 12000 L / 2500 m2 = 4.80 mm
        assertEquals(4.80, irrigatedMm(D1), 1e-9);

        event(CORN01, LINE_A, D1, "07:00", "60");
        assertEquals(List.of(D1), pending("water_balance", NAPIER), "corn took part of the flow: the day is stale");
        // 60 min alone * 1 + 60 min together * 0.4 / (0.6 + 0.4) = 84 min of full flow ; 8400 L / 2500 m2 = 3.36 mm
        assertEquals(3.36, irrigatedMm(D1), 1e-9);
        assertEquals(1, jdbc.queryForObject("select count(*) from run_input_refs i where i.detail->>'role' = 'same_line_other_zone' "
                + "and i.run_id = (select run_id from water_balance_snapshots where zone_id = ? and is_latest_accepted)",
                Integer.class, NAPIER));

        // the zone meter is compared with the same 8400 L
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "5.83333");
        aggregateLate();
        assertEquals(1.0, num(water(D1), "qRatio"), 1e-3);
    }

    @Test
    void golden_withoutAStartTime_fullFlowOnlyWhenNoOtherZoneUsedTheLine() {
        baseline();
        event(NAPIER, LINE_A, D1, null, "60");
        assertEquals(2.40, irrigatedMm(D1), 1e-9); // 100 * 60 / 2500
        event(CORN01, LINE_A, D1, "07:00", "60");
        assertEquals(0.96, irrigatedMm(D1), 1e-9); // together or not is unknown: 100 * 0.4 * 60 / 2500
    }

    @Test
    void golden_anIrrigationPastMidnight_keepsItsWholeVolumeOnItsOwnDate() {
        baseline();
        event(NAPIER, LINE_A, D1, "23:00", "120");
        assertEquals(4.80, irrigatedMm(D1), 1e-9);
        water(D2);
        event(CORN01, LINE_A, D2, "00:00", "60");
        assertEquals(List.of(D1, D2), pending("water_balance", NAPIER));
        assertEquals(3.36, irrigatedMm(D1), 1e-9); // 60 alone + 60 * 0.4, as above
    }

    @Test
    void runningShare_isTheShareAmongTheZonesThatRun() {
        UUID x = UUID.randomUUID();
        Map<UUID, Double> shares = Map.of(CORN01, 0.5, NAPIER, 0.3, CORN02, 0.2);
        assertEquals(1.0, LineDayResolver.runningShare(NAPIER, Set.of(NAPIER), shares), 1e-12);
        assertEquals(0.375, LineDayResolver.runningShare(NAPIER, Set.of(NAPIER, CORN01), shares), 1e-12); // 0.3 / 0.8
        assertEquals(0.3, LineDayResolver.runningShare(NAPIER, Set.of(NAPIER, CORN01, CORN02), shares), 1e-12);
        assertEquals(0.3, LineDayResolver.runningShare(NAPIER, Set.of(NAPIER, x), shares), 1e-12, "x is not linked: split unknown");
    }

    @Test
    void onASharedLine_theRestIsExpectedAtTheFullFlow_whenTheZoneRunsAlone() {
        nominal(LINE_A);
        baseline();
        event(NAPIER, LINE_A, D1, "06:00", "60");
        event(NAPIER, LINE_A, D1, "17:00", "60"); // the line meter is silent
        UUID dev = meter("irrigation_line", LINE_A);
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "100");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "250");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "8.33333"); // 12000 L
        aggregateLate();
        assertEquals(1.0, num(water(D1), "qRatio"), 1e-3); // 6000 by the line + 100 * 60
        assertFalse(live(SUSPECT));
    }

    // ------------------------------------------------------------------ two of three zones: still the full line flow (spec 5.6)

    /** L-A with shares corn 1 0.3, napier 0.3, corn 2 0.4; corn 1 and napier run together for an hour. */
    private UUID twoOfThreeZones() {
        nominal(LINE_A);
        jdbc.update("update zone_irrigation_lines set allocation_fraction = 0.3 where irrigation_line_id = ?", LINE_A);
        jdbc.update("insert into zone_irrigation_lines (farm_id, zone_id, irrigation_line_id, allocation_fraction) "
                + "values (?, ?, ?, 0.4)", FARM, CORN02, LINE_A);
        event(CORN01, LINE_A, D1, "06:00", "60");
        event(NAPIER, LINE_A, D1, "06:00", "60");
        return meter("irrigation_line", LINE_A);
    }

    @Test
    void twoOfThreeZones_healthyLine_isNormal_forTheLineAndForTheZoneMeter() {
        baseline();
        UUID dev = twoOfThreeZones();
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "2.08333"); // 3000 L = 6000 * 0.3 / 0.6
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "100");
        aggregateLate();
        assertEquals(1.0, num(water(D1), "qRatio"), 1e-3, "no pressure: the zone meter checks its half of the flow");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "250");
        run(LINE_A, D1);
        assertEquals(6000, num(window(LINE_A, D1, 0), "expectedL"), 1e-9);
        assertEquals(1.0, num(window(LINE_A, D1, 0), "qRatio"), 1e-9);
        assertFalse(live(SUSPECT));
    }

    @Test
    void twoOfThreeZones_aClogAtSixtyPercent_isFound() {
        UUID dev = twoOfThreeZones();
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "60");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "350");
        run(LINE_A, D1);
        assertTrue(live(CLOG));
    }

    // ------------------------------------------------------------------ a zone on two lines

    /** 1 January: napier irrigates from L-B only and its meter reads 48%. The next day's meter gives {@code litresPerMinute}. */
    private void suspicionOnLineB_thenADayWith(UUID line, String litresPerMinute) {
        baseline();
        UUID zoneMeter = meter("zone", NAPIER);
        event(NAPIER, LINE_B, D1, "06:00", "60");
        samples(zoneMeter, "volume_l", local(D1, "00:00"), 1440, "5"); // 7200 of 15000 L
        event(NAPIER, line, D2, "06:00", "60");
        samples(zoneMeter, "volume_l", local(D2, "00:00"), 1440, litresPerMinute);
        aggregateLate();
        water(D1);
        assertTrue(live(SUSPECT));
        assertEquals(1.0, num(water(D2), "qRatio"), 1e-3);
    }

    @Test
    void aNormalDayOnAnotherLine_leavesTheSuspicionAlone() {
        nominal(LINE_A);
        nominal(LINE_B);
        suspicionOnLineB_thenADayWith(LINE_A, "4.16667"); // 6000 L = 100 * 60
        assertTrue(live(SUSPECT), "L-B was not used on 2 January");

        UUID a = meter("irrigation_line", LINE_A), b = meter("irrigation_line", LINE_B);
        samples(a, "flow_l_min", local(D2, "06:00"), 60, "100");
        samples(a, "pressure_kpa", local(D2, "06:00"), 60, "250");
        run(LINE_A, D2);
        assertTrue(live(SUSPECT), "L-A's own meter says nothing about L-B either");

        event(NAPIER, LINE_B, D2, "08:00", "60");
        samples(b, "flow_l_min", local(D2, "08:00"), 60, "250");
        samples(b, "pressure_kpa", local(D2, "08:00"), 60, "250");
        run(LINE_B, D2);
        assertFalse(live(SUSPECT), "now L-B was judged");
        assertEquals(HydraulicsLineService.HANDED_TO_LINE, resolvedReason(SUSPECT));
    }

    @Test
    void aNormalDayOnTheSameLine_resolvesTheSuspicion() {
        suspicionOnLineB_thenADayWith(LINE_B, "10.4167"); // 15000 L
        assertFalse(live(SUSPECT));
    }

    @Test
    void aSecondSuspicionOnAnotherLine_keepsBothLines() {
        baseline();
        UUID zoneMeter = meter("zone", NAPIER);
        event(NAPIER, LINE_B, D1, "06:00", "60");
        event(NAPIER, LINE_A, D2, "06:00", "60");
        samples(zoneMeter, "volume_l", local(D1, "00:00"), 1440, "5"); // 48%
        samples(zoneMeter, "volume_l", local(D2, "00:00"), 1440, "2"); // 2880 of 6000 L
        aggregateLate();
        water(D1);
        water(D2);
        assertEquals(Set.of(LINE_A.toString(), LINE_B.toString()),
                Set.copyOf((List<?>) alertsOf(SUSPECT).get(0).getDetails().get("lineIds")));
    }

    /** L-A is clogged at 06:00 (its meter shows it) and unmeasured at 12:00; L-B, without a meter, runs at 17:00. */
    private Map<String, Object> faultOnLineA_andLineBWith(String litresPerMinute) {
        nominal(LINE_A);
        baseline();
        event(NAPIER, LINE_A, D1, "06:00", "60");
        event(NAPIER, LINE_A, D1, "12:00", "60");
        event(NAPIER, LINE_B, D1, "17:00", "60");
        UUID dev = meter("irrigation_line", LINE_A);
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "60");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "350");
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, litresPerMinute);
        aggregateLate();
        Map<String, Object> out = water(D1);
        run(LINE_A, D1);
        assertTrue(live(CLOG));
        return out;
    }

    @Test
    void aFaultOnOneLine_doesNotDeferTheCheckOfAnother() {
        // metered 3600 + 3600 on L-A, 3000 on L-B = 10200 L ; without the open L-A run 3600 + 15000 = 18600 L are expected
        assertEquals(10200 / 18600.0, num(faultOnLineA_andLineBWith("7.08333"), "qRatio"), 1e-3);
        assertTrue(live(SUSPECT));
        assertEquals(List.of(LINE_B.toString()), alertsOf(SUSPECT).get(0).getDetails().get("lineIds"));
    }

    @Test
    void aFaultOnOneLine_andEnoughWaterOverall_decidesNothingAboutTheOther() {
        // 3600 + 3600 + 15000 = 22200 L: how much of it came from the open L-A run is unknown
        assertFalse(faultOnLineA_andLineBWith("15.41667").containsKey("qRatio"));
        assertFalse(live(SUSPECT));
    }

    // ------------------------------------------------------------------ triggers

    @Test
    void eventsAndAttributes_queueTheLineDay() {
        meter("irrigation_line", LINE_B);
        event(NAPIER, LINE_B, D1, "23:30", "60");
        assertEquals(List.of(D1, D2), pending(M, LINE_B), "runs past midnight");
        event(CORN02, LINE_C, D1, "06:00", "60");
        assertEquals(List.of(), pending(M, LINE_C), "no flow meter");
        drain();
        nominal(LINE_B);
        assertEquals(List.of(D1, D2), pending(M, LINE_B));
        assertThrows(IllegalArgumentException.class, () -> inputs.saveEvent(zones.selectById(NAPIER),
                new IrrigationEventRequest(NAPIER, LINE_B, null, D1, bd("60"), null, "manual", "measured",
                        local(D2, "06:00").atOffset(java.time.ZoneOffset.UTC)), null));
    }

    @Test
    void nightlyJob_queuesMeteredLinesOnce() {
        scheduler.tick();
        assertEquals(List.of(D2), pending(M, LINE_A), "the seeded line meter");
        assertEquals(List.of(), pending(M, LINE_C));
        assertEquals(0, scheduler.tick());
    }
}
