package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * hydraulics.line@1 through the database, and its split of the clog/leak check with water_balance@2.
 * L-A: 100 L/min, corn 0.6 and napier 0.4. L-B: 250 L/min, napier only (2500 m2).
 */
class HydraulicsLineRunTest extends FieldModulesTestBase {

    static final String M = "hydraulics.line", CLOG = "CLOGGED_LINE", BURST = "PIPE_BURST_LEAK", SUSPECT = "SUSPECT_CLOG_OR_LEAK";

    @Autowired HydraulicsLineService hydraulics;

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
    void sharedLine_overlappingZones_formOneWindow() {
        nominal(LINE_A);
        event(CORN01, LINE_A, D1, "06:00", "60");
        event(NAPIER, LINE_A, D1, "06:30", "60");
        UUID dev = meter("irrigation_line", LINE_A);
        samples(dev, "flow_l_min", local(D1, "06:00"), 90, "60");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 90, "350");
        run(LINE_A, D1);
        // 30 min alone, 30 min together (0.6 + 0.4), 30 min alone: 90 share-minutes * 100 L/min
        assertEquals("06:00-07:30", window(LINE_A, D1, 0).get("window"));
        assertEquals(9000, num(window(LINE_A, D1, 0), "expectedL"), 1e-9);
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
        samples(meter("irrigation_line", LINE_B), "flow_l_min", local(D1, "06:00"), 60, "250");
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

    @Test
    void zoneMeterTakesOver_whenTheLineMeterGoesSilent() {
        nominal(LINE_B);
        baseline();
        UUID dev = meter("irrigation_line", LINE_B);
        event(NAPIER, LINE_B, D1, "06:00", "60");
        samples(dev, "flow_l_min", local(D1, "06:00"), 60, "150");
        samples(dev, "pressure_kpa", local(D1, "06:00"), 60, "350");
        run(LINE_B, D1);
        assertTrue(live(CLOG));
        water(D1);
        assertTrue(live(CLOG), "1 January is judged by the line");

        event(NAPIER, LINE_B, D2, "06:00", "60");
        samples(meter("zone", NAPIER), "volume_l", local(D2, "00:00"), 1440, "10.4167"); // 15000 L
        aggregateLate();
        water(D2);
        assertFalse(live(CLOG));
        assertEquals(HydraulicsLineService.HANDED_TO_ZONE, resolvedReason(CLOG));
    }

    @Test
    void anIrrigationTheLineCannotJudge_isStillCheckedByTheZoneMeter() {
        nominal(LINE_B);
        baseline();
        event(NAPIER, LINE_B, D1, "06:00", "60");
        event(NAPIER, LINE_B, D1, "17:00", "60");
        samples(meter("irrigation_line", LINE_B), "flow_l_min", local(D1, "06:00"), 60, "250"); // silent at 17:00
        samples(meter("zone", NAPIER), "volume_l", local(D1, "00:00"), 1440, "12.5"); // 18000 L: 15000 + 3000 of 15000
        aggregateLate();
        assertEquals(0.2, num(water(D1), "qRatio"), 1e-3);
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
