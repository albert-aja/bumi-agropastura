package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.*;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.iot.agg.AggregationService;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.LineAttributeService;
import com.bumi.agropastura.platform.ZoneAttributeService;
import com.bumi.agropastura.platform.jobs.JobWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * water_balance@2 through the database, on seeded Z-NAPIER-01 (2500 m2, sandy FC 90 / WP 30 / p 0.6 / runoff 0.05,
 * REW 5 / TEW 10; Kc 1.0, Kcb 0.95, Kc_max 1.15, interception 1.5 mm; lines L-A share 0.4 and L-B share 1.0).
 * Farm time is Asia/Jakarta (UTC+7). Every test rolls back.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Transactional
class WaterBalanceV2RunTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID OTHER_FARM = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final UUID NAPIER = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID CORN01 = UUID.fromString("e0000000-0000-0000-0000-000000000001");
    static final UUID LINE_A = UUID.fromString("f3000000-0000-0000-0000-00000000000a");
    static final UUID LINE_B = UUID.fromString("f3000000-0000-0000-0000-00000000000b");
    static final LocalDate DEC31 = LocalDate.of(2026, 12, 31);
    static final LocalDate JAN1 = LocalDate.of(2027, 1, 1);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired RunService runService;
    @Autowired InputService inputs;
    @Autowired ZoneAttributeService zoneAttributes;
    @Autowired LineAttributeService lineAttributes;
    @Autowired AggregationService aggregation;
    @Autowired JobWorker worker;
    @Autowired com.bumi.agropastura.iot.DeviceService devices;
    @Autowired com.bumi.agropastura.platform.WaterRecalcService recalc;
    @Autowired ZoneMapper zones;
    @Autowired CalcJobMapper jobs;
    @Autowired AnomalyAlertMapper alerts;
    @Autowired WaterBalanceSnapshotMapper snapshots;
    @Autowired JdbcTemplate jdbc;

    Zone zone;

    @BeforeEach
    void load() {
        zone = zones.selectById(NAPIER);
        jdbc.update("update calc_jobs set status = 'done' where status in ('pending', 'running')");
    }

    // ------------------------------------------------------------------ helpers

    private static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private void reading(LocalDate d, String rain, String et0) {
        inputs.saveReading(zone, new ReadingRequest(NAPIER, d, bd(rain), "manual", rain == null ? "missing" : "measured",
                bd("30"), "manual", "measured", bd(et0), "weather_api", et0 == null ? "missing" : "imported",
                null, null, null), null);
    }

    private void baseline(LocalDate d, String mm) {
        inputs.saveBaseline(zone, new StorageBaselineRequest(NAPIER, d, bd(mm), "manual", "measured"), null);
    }

    private RunResultDto run(LocalDate d) {
        return runService.run(zone, d, "v2-it-" + UUID.randomUUID(), null);
    }

    private static double out(SnapshotDto s, String key) {
        assertNotNull(s.outputs().get(key), key);
        return ((Number) s.outputs().get(key)).doubleValue();
    }

    private static void assertMm(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private List<AnomalyAlert> alertsOf(String code) {
        return alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>().eq(AnomalyAlert::getZoneId, NAPIER)
                .eq(AnomalyAlert::getCode, code));
    }

    private boolean live(String code) {
        return alertsOf(code).stream().anyMatch(a -> !"RESOLVED".equals(a.getStatus()));
    }

    private SnapshotDto latest(LocalDate d) {
        return RunService.toDto(snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getZoneId, NAPIER).eq(WaterBalanceSnapshot::getSnapshotDate, d)
                .eq(WaterBalanceSnapshot::getIsLatestAccepted, true)));
    }

    private List<LocalDate> pendingWater() {
        return jobs.selectList(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, NAPIER)
                        .eq(CalcJob::getModuleKey, "water_balance").eq(CalcJob::getStatus, "pending")
                        .orderByAsc(CalcJob::getPeriodDate))
                .stream().map(CalcJob::getPeriodDate).toList();
    }

    private void drain() {
        for (int i = 0; i < 100; i++) if (worker.runOnce(50) == 0) return;
        fail("queue did not drain");
    }

    private void cover(String fCover) {
        zoneAttributes.add(zone, new ZoneAttributeRequest(NAPIER, LocalDate.of(2026, 1, 1), bd("1"), bd(fCover), null), null);
    }

    /** A device of the type attached to the zone, with one sample of {@code value} per interval over the farm-local day. */
    private void telemetry(String type, String role, String channel, String value, int intervalS, LocalDate day) {
        telemetry(type, role, channel, value, intervalS, day, "1 day");
    }

    private void telemetry(String type, String role, String channel, String value, int intervalS, LocalDate day, String span) {
        UUID dev = UUID.randomUUID();
        jdbc.update("""
                insert into devices (id, farm_id, device_type_version_id, serial, name, is_simulated, key_hash)
                select ?, ?, v.id, ?, 'it', true, 'x' from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = ? and v.version = 1""", dev, FARM, "IT-" + dev, type);
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, meter_role, valid_during)
                values (?, ?, 'zone', ?, ?, tstzrange(?::timestamptz, null))""", FARM, dev, NAPIER, role, day + "T00:00:00+07:00");
        jdbc.update("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, value, raw_value, source, quality)
                select ?, ?, ?, g, ?, ?, 'simulated', 'measured'
                from generate_series(?::timestamptz, ?::timestamptz + ?::interval - interval '1 second', ? * interval '1 second') g""",
                FARM, dev, channel, bd(value), bd(value), day + "T00:00:00+07:00", day + "T00:00:00+07:00", span, intervalS);
    }

    /** Aggregates as if every hour up to 2027-01-04 local had already been closed: the new readings are late data. */
    private void aggregateLate() {
        jdbc.update("update aggregation_state set last_received_at = null, last_hour_end = '2027-01-03T17:00:00Z' where id = 1");
        aggregation.runOnce(Instant.parse("2027-01-03T17:00:00Z"));
    }

    // ------------------------------------------------------------------ tests

    @Test
    void cutover_opensFromV1_closesV1OnlyAlertsOnTheFirstAcceptedRun() {
        baseline(DEC31, "50");
        reading(DEC31, "0", "5");
        RunResultDto v1 = run(DEC31);
        // v1: 50 - 5*1.0 = 45 < 54 -> WATER_STRESS
        assertEquals(1, v1.snapshot().moduleVersion());
        assertMm("45", v1.snapshot().closingMm());
        assertTrue(live("WATER_STRESS"));

        RunResultDto noData = run(JAN1);
        assertEquals("incomplete", noData.status());
        assertEquals(2, noData.snapshot().moduleVersion());
        assertTrue(live("WATER_STRESS"), "an incomplete v2 run proves nothing");

        reading(JAN1, "0", "5");
        SnapshotDto s = run(JAN1).snapshot();
        // Dr = 90-45 = 45 > RAW 36 -> Ks = (60-45)/(0.4*60) = 0.625 ; De unknown -> Ke = 1.0-0.95 = 0.05
        // ETc = 5*(0.625*0.95 + 0.05) = 3.21875 ; M = 41.78125 ; target = 30+0.85*60 = 81 -> 39.21875
        assertEquals(2, s.moduleVersion());
        assertMm("45", s.openingMm());
        assertMm("41.781", s.closingMm());
        assertEquals("STRESS", s.waterStatus());
        assertEquals(3.219, out(s, "etcMm"), 0.001);
        assertEquals(39.219, out(s, "recommendedIrrigationMm"), 0.001);
        assertEquals(2, ((List<?>) s.outputs().get("recommendations")).size());
        assertNull(s.surfaceDepletionCloseMm(), "unknown, never 0");
        assertEquals("v1_snapshot", s.inputs().get("openingBasis"));
        assertTrue(s.trace().get(0).containsKey("outputValue"), "trace v2");

        AnomalyAlert stress = alertsOf("WATER_STRESS").get(0);
        assertEquals("RESOLVED", stress.getStatus());
        assertEquals("system|replaced at v2 cutover", jdbc.queryForObject(
                "select actor_type || '|' || reason from alert_transitions where alert_id = ? and to_status = 'RESOLVED'",
                String.class, stress.getId()));
        assertTrue(live("LOW_MOISTURE_WARN"));
        assertTrue(live("KE_SINGLE_KC_FALLBACK"));

        // a late re-run of a version-1 date neither resolves v2 alerts nor revives v1-only ones
        assertEquals(1, run(DEC31).snapshot().moduleVersion());
        assertTrue(live("LOW_MOISTURE_WARN"));
        assertFalse(live("WATER_STRESS"));
        assertEquals(List.of("calc_config_version", "crop_water_param_version", "soil_water_param_version"), jdbc.queryForList("""
                select distinct ref_type from run_input_refs where run_id = ? and ref_type in
                ('calc_config_version', 'crop_water_param_version', 'soil_water_param_version') order by 1""", String.class, s.runId()));
    }

    @Test
    void surfaceDepletion_isResetByASoaking_carriedOneDay_andLostOverAGap() {
        cover("0.5");
        baseline(JAN1, "80");
        reading(JAN1, "20", "5");
        SnapshotDto d1 = run(JAN1).snapshot();
        // I_c = 1.5*0.5 = 0.75 ; R_eff = 19.25*0.95 = 18.2875 >= TEW 10 -> De = 0
        // Ks 1 ; Ke = 0.05 (fallback) ; ETc 5 ; W = 93.2875 ; D = 3.2875 ; M = 90
        assertMm("90", d1.closingMm());
        assertMm("0", d1.surfaceDepletionCloseMm());

        reading(JAN1.plusDays(1), "0", "5");
        SnapshotDto d2 = run(JAN1.plusDays(1)).snapshot();
        // Kr 1 ; few 0.5 ; Ke = min(0.20, 0.575) = 0.20 ; ETc = 5*(0.95+0.20) = 5.75 ; De = 0 + 1/0.5 = 2
        assertMm("84.25", d2.closingMm());
        assertMm("2", d2.surfaceDepletionCloseMm());
        assertFalse(live("KE_SINGLE_KC_FALLBACK"), "auto-resolved once De is known");

        reading(JAN1.plusDays(3), "0", "5");
        SnapshotDto d4 = run(JAN1.plusDays(3)).snapshot();
        assertNull(d4.surfaceDepletionCloseMm(), "01-03 was never calculated: De is unknown again");
        assertTrue(live("KE_SINGLE_KC_FALLBACK"));
    }

    @Test
    void lateCorrection_cascadesAcrossTheCutover() {
        baseline(DEC31, "70");
        for (int i = 0; i < 3; i++) {
            reading(DEC31.plusDays(i), "0", "5");
            run(DEC31.plusDays(i));
        }
        BigDecimal before = latest(JAN1.plusDays(1)).closingMm();
        reading(DEC31, "10", "5"); // v1: +9.5 mm
        assertEquals(List.of(DEC31), pendingWater());
        drain();
        assertEquals(1, latest(DEC31).moduleVersion());
        assertEquals(2, latest(JAN1).moduleVersion());
        assertEquals(0, latest(DEC31).closingMm().compareTo(latest(JAN1).openingMm()));
        assertEquals(1, latest(JAN1.plusDays(1)).closingMm().compareTo(before), "the last day got wetter");
        assertEquals(List.of(), pendingWater());
    }

    @Test
    void lateSoilMoisture_reRunsV2_butNotAVersion1Day() {
        baseline(DEC31, "80");
        for (LocalDate d : List.of(DEC31, JAN1, JAN1.plusDays(1))) {
            reading(d, "0", "5");
            run(d);
        }
        telemetry("SOIL_PROBE", null, "soil_moisture_mm", "79", 900, DEC31);
        aggregateLate();
        assertEquals(List.of(), pendingWater().stream().filter(d -> d.equals(DEC31)).toList(), "v1 reads no telemetry");
        jdbc.update("update calc_jobs set status = 'done' where status = 'pending'");

        // the first probe is taken out before the second one reports for 01-01
        jdbc.update("update device_attachments set valid_during = tstzrange(lower(valid_during), '2027-01-01T00:00:00+07:00') "
                + "where target_id = ? and upper_inf(valid_during)", NAPIER);
        telemetry("SOIL_PROBE", null, "soil_moisture_mm", "50", 900, JAN1);
        aggregateLate();
        assertTrue(pendingWater().contains(JAN1));
        drain();
        SnapshotDto s = latest(JAN1);
        assertEquals(50.0, out(s, "sensorMoistureMm"), 0.001);
        assertEquals(50.0 - s.closingMm().doubleValue(), out(s, "moistureDeltaVsSensorMm"), 0.001);
        // sensor 79 -> 50 = 29 mm, the model lost 5: 24 > 10
        assertTrue(live("MOISTURE_DROP_ANOMALY"));
        assertEquals(24.0, out(s, "moistureDropExcessMm"), 0.001);
        assertFalse(((List<?>) ((Map<?, ?>) s.inputs().get("provenance")).get("telemetryFeatureIds")).isEmpty());
    }

    @Test
    void zoneMeter_winsOverMinutes_andRaisesSuspectClog() {
        cover("0.5");
        lineAttributes.add(FARM, new LineAttributeRequest(LINE_B, LocalDate.of(2026, 1, 1), "sprinkler", bd("1"), bd("1.2"), null), null);
        baseline(JAN1, "60");
        reading(JAN1, "0", "5");
        inputs.saveEvent(zone, new IrrigationEventRequest(NAPIER, LINE_B, null, JAN1, bd("60"), null, "manual", "measured"), null);
        assertMm("6", run(JAN1).snapshot().actualIrrigationMm()); // 250 L/min * 60 min / 2500 m2

        telemetry("FLOW_METER", "zone_meter", "volume_l", "5", 60, JAN1); // 1440 * 5 = 7200 L of 15000 L
        aggregateLate();
        assertEquals(List.of(JAN1), pendingWater());
        drain();
        SnapshotDto s = latest(JAN1);
        assertMm("2.88", s.actualIrrigationMm());
        assertEquals(0.48, out(s, "qRatio"), 0.001);
        assertEquals("zone_meter", s.inputs().get("actualIrrigationSource"));
        assertTrue(live("SUSPECT_CLOG_OR_LEAK"));
    }

    @Test
    void lineMeterAttachedToAZone_isNotAZoneMeter() {
        baseline(JAN1, "60");
        reading(JAN1, "0", "5");
        telemetry("FLOW_METER", "line_meter", "volume_l", "5", 60, JAN1);
        aggregateLate();
        SnapshotDto s = run(JAN1).snapshot();
        assertMm("0", s.actualIrrigationMm());
        assertFalse(s.outputs().containsKey("qRatio"));
    }

    @Test
    void missingEt0_usesHargreaves_onceTminAndLatitudeAreKnown() {
        baseline(JAN1, "80");
        reading(JAN1, "0", null);
        assertEquals("incomplete", run(JAN1).status());
        jdbc.update("update farms set latitude = 0, longitude = 100 where id = ?", FARM);
        inputs.saveReading(zone, new ReadingRequest(NAPIER, JAN1, bd("0"), "manual", "measured", bd("36"), "manual", "measured",
                null, "weather_api", "missing", null, null, null, bd("24"), "weather_api", "imported",
                null, null, null, null, null, null), null);
        SnapshotDto s = run(JAN1).snapshot();
        assertEquals("accepted", s.acceptanceStatus());
        assertEquals(5.554, out(s, "et0Mm"), 0.001); // same day and temperatures as the golden Hargreaves case
        assertTrue(live("ET0_HARGREAVES"));
        assertFalse(live("DATA_INCOMPLETE"));

        // a client that does not know T_min corrects the rain: T_min survives the new revision
        reading(JAN1, "2", null);
        assertEquals("completed", run(JAN1).status());
        assertThrows(IllegalArgumentException.class, () -> inputs.saveReading(zone, new ReadingRequest(NAPIER, JAN1,
                bd("0"), "manual", "measured", bd("20"), "manual", "measured", null, "weather_api", "missing",
                null, null, null, bd("24"), "manual", "measured", null, null, null, null, null, null), null));
    }

    @Test
    void backDatedAttributes_requeueEveryV2Day() {
        baseline(DEC31, "80");
        for (int i = 0; i < 3; i++) {
            reading(DEC31.plusDays(i), "0", "5");
            run(DEC31.plusDays(i));
        }
        cover("0.5");
        assertEquals(List.of(JAN1, JAN1.plusDays(1)), pendingWater(), "version-1 days do not read the attributes");
        jdbc.update("update calc_jobs set status = 'done' where status = 'pending'");
        LineAttributeRequest r = new LineAttributeRequest(LINE_A, JAN1.plusDays(1), "drip", bd("0.3"), null, null);
        lineAttributes.add(FARM, r, null);
        assertEquals(List.of(JAN1.plusDays(1)), pendingWater());
        assertEquals("drip", lineAttributes.list(FARM, LINE_A).get(0).method());
        assertThrows(AccessDeniedException.class, () -> lineAttributes.add(OTHER_FARM, r, null));
    }

    /** Jan 1 fine, Jan 2 fine from its own baseline, Jan 3 critical from its own baseline (Dr 58 > RAW 36, Ks ~ 0.08). */
    private AnomalyAlert criticalOnJan3() {
        baseline(JAN1, "80");
        baseline(JAN1.plusDays(1), "80");
        baseline(JAN1.plusDays(2), "32");
        for (int i = 0; i < 3; i++) {
            reading(JAN1.plusDays(i), "0", "5");
            run(JAN1.plusDays(i));
        }
        AnomalyAlert a = alertsOf("CRITICAL_DEFICIT").get(0);
        assertEquals(JAN1.plusDays(2), a.getLastSeenDate());
        jdbc.update("insert into alert_transitions (alert_id, from_status, to_status, actor_type, reason) "
                + "values (?, 'OPEN', 'ACKNOWLEDGED', 'system', 'it')", a.getId());
        return a;
    }

    private void assertUntouched(AnomalyAlert before) {
        AnomalyAlert now = alerts.selectById(before.getId());
        assertEquals("ACKNOWLEDGED", now.getStatus());
        assertEquals(before.getOccurrenceCount(), now.getOccurrenceCount());
        assertEquals(before.getDetails(), now.getDetails());
        assertEquals(before.getLastSeenDate(), now.getLastSeenDate());
        assertEquals(1, alertsOf(before.getCode()).size());
    }

    @Test
    void reRunOfAnOlderDay_leavesANewerAlertAlone() {
        AnomalyAlert critical = criticalOnJan3();
        run(JAN1);
        assertUntouched(critical);

        // the older day fires the same code with other numbers: the newer sighting stays
        reading(JAN1, "0", "55"); // 80 - 55 = 25 < WP 30
        assertEquals("CRITICAL", run(JAN1).snapshot().waterStatus());
        assertUntouched(critical);

        // a newer day still clears it
        baseline(JAN1.plusDays(3), "85");
        reading(JAN1.plusDays(3), "0", "5");
        run(JAN1.plusDays(3));
        assertFalse(live("CRITICAL_DEFICIT"));
    }

    @Test
    void cascadeThatStopsEarly_leavesANewerAlertAlone() {
        AnomalyAlert critical = criticalOnJan3();
        reading(JAN1, "0", "4");
        drain(); // Jan 1 changed, Jan 2 opens from its baseline and is unchanged: the chain stops there
        assertEquals(1, jobs.selectCount(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, NAPIER)
                .eq(CalcJob::getModuleKey, "water_balance").eq(CalcJob::getPeriodDate, JAN1.plusDays(1))
                .eq(CalcJob::getReason, "cascade")));
        assertUntouched(critical);
    }

    @Test
    void lateVersion1ReRunWithoutTmax_leavesAVersion2HeatAlertAlone() {
        baseline(DEC31, "80");
        inputs.saveReading(zone, new ReadingRequest(NAPIER, DEC31, bd("0"), "manual", "measured", null, "manual", "missing",
                bd("5"), "weather_api", "imported", null, null, null), null);
        run(DEC31);
        inputs.saveReading(zone, new ReadingRequest(NAPIER, JAN1, bd("0"), "manual", "measured", bd("45"), "manual", "measured",
                bd("5"), "weather_api", "imported", null, null, null), null);
        run(JAN1);
        assertTrue(live("HEAT_STRESS"));
        assertEquals("accepted", run(DEC31).snapshot().acceptanceStatus());
        assertTrue(live("HEAT_STRESS"));
    }

    @Test
    void zoneMeterOutage_isMissing_untilAnEventIsLogged() {
        baseline(JAN1, "60");
        reading(JAN1, "0", "5");
        telemetry("FLOW_METER", "zone_meter", "volume_l", "5", 60, JAN1, "6 hours"); // then offline
        SnapshotDto notAggregated = run(JAN1).snapshot();
        assertEquals("incomplete", notAggregated.acceptanceStatus(), "a meter is attached but has no daily value yet");
        aggregateLate();
        SnapshotDto s = run(JAN1).snapshot();
        assertEquals("incomplete", s.acceptanceStatus());
        assertEquals(List.of("irrigation_actual"), s.completeness().get("missing"));
        assertNull(s.actualIrrigationMm());

        inputs.saveEvent(zone, new IrrigationEventRequest(NAPIER, LINE_B, null, JAN1, bd("60"), null, "manual", "measured"), null);
        assertMm("6", run(JAN1).snapshot().actualIrrigationMm());
    }

    @Test
    void backDatedMeterMove_leavesTheOldZoneWithoutAMeter_notWithAnOutage() {
        LocalDate jan2 = JAN1.plusDays(1);
        baseline(JAN1, "60");
        reading(JAN1, "0", "5");
        reading(jan2, "0", "5");
        telemetry("FLOW_METER", "zone_meter", "volume_l", "5", 60, JAN1, "2 days");
        aggregateLate();
        run(JAN1);
        assertMm("2.88", run(jan2).snapshot().actualIrrigationMm());

        // recorded late: since Jan 2 the meter has been on another zone
        UUID device = jdbc.queryForObject("select device_id from device_attachments where target_id = ? and meter_role = 'zone_meter'",
                UUID.class, NAPIER);
        devices.attach(FARM, device, new com.bumi.agropastura.dto.IotDtos.AttachRequest("zone", CORN01, "zone_meter",
                java.time.OffsetDateTime.parse("2027-01-02T00:00:00+07:00")));
        aggregateLate();
        assertEquals("missing", jdbc.queryForObject("select quality from telemetry_features where subject_id = ? and channel = 'volume_l' "
                + "and period_type = 'day' and is_current and period_start = '2027-01-02T00:00:00+07:00'", String.class, NAPIER));
        assertTrue(pendingWater().contains(jan2));
        drain();
        SnapshotDto s = RunService.toDto(snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getZoneId, NAPIER).eq(WaterBalanceSnapshot::getSnapshotDate, jan2)
                .eq(WaterBalanceSnapshot::getIsLatestAccepted, true)));
        assertMm("0", s.actualIrrigationMm());
        assertFalse(live("DATA_INCOMPLETE"));
        assertEquals("accepted", run(jan2).snapshot().acceptanceStatus());
        assertMm("2.88", run(JAN1).snapshot().actualIrrigationMm()); // before the move it was this zone's meter
    }

    @Test
    void typedEventVolume_isIrrigation_butNoZoneMeterCheck() {
        baseline(JAN1, "60");
        reading(JAN1, "0", "5");
        inputs.saveEvent(zone, new IrrigationEventRequest(NAPIER, LINE_B, null, JAN1, bd("60"), bd("9000"), "manual", "estimated"), null);
        SnapshotDto s = run(JAN1).snapshot();
        assertMm("3.6", s.actualIrrigationMm()); // 9000 L / 2500 m2 ; 60% of the 15000 L expected
        assertFalse(s.outputs().containsKey("qRatio"));
        assertFalse(live("SUSPECT_CLOG_OR_LEAK"));
    }

    @Test
    void wettedFraction_isCarriedOverDryDays() {
        cover("0.5");
        lineAttributes.add(FARM, new LineAttributeRequest(LINE_B, LocalDate.of(2026, 1, 1), "drip", bd("0.1"), null, null), null);
        baseline(JAN1, "80");
        reading(JAN1, "20", "5"); // De = 0, whole surface wet
        run(JAN1);
        reading(JAN1.plusDays(1), "0", "5");
        inputs.saveEvent(zone, new IrrigationEventRequest(NAPIER, LINE_B, null, JAN1.plusDays(1), bd("10"), null, "manual", "measured"), null);
        assertEquals(0.1, out(run(JAN1.plusDays(1)).snapshot(), "surfaceWettedFraction"), 1e-9);
        reading(JAN1.plusDays(2), "0", "5");
        SnapshotDto dry = run(JAN1.plusDays(2)).snapshot();
        // day 2: Ke = min(0.20, 0.1*1.15) = 0.115, De = 0.575/0.1 = 5.75 ; day 3: Kr = (10-5.75)/5 = 0.85 -> min(0.17, 0.115)
        assertEquals(0.115, out(dry, "ke"), 0.001);
        assertEquals(0.1, out(dry, "surfaceWettedFraction"), 1e-9);
        reading(JAN1.plusDays(4), "0", "5");
        assertFalse(run(JAN1.plusDays(4)).snapshot().outputs().containsKey("surfaceWettedFraction"), "lost over a gap");
    }

    @Test
    void backDatedAttribute_beyondTheCap_raisesTheAlert_evenWhenNothingChanged() {
        for (int i = 0; i < 4; i++) {
            baseline(JAN1.plusDays(i), "80");
            reading(JAN1.plusDays(i), "0", "5");
            run(JAN1.plusDays(i));
        }
        LineAttributeRequest unused = new LineAttributeRequest(LINE_A, JAN1.plusDays(2), "drip", bd("0.3"), null, null);
        org.springframework.test.util.ReflectionTestUtils.setField(recalc, "maxDays", 1);
        try {
            lineAttributes.add(FARM, unused, null); // Jan 3 and Jan 4: inside the cap
            assertFalse(live("RECALC_WINDOW_EXCEEDED"));
            jdbc.update("update calc_jobs set status = 'done' where status = 'pending'");
            lineAttributes.add(FARM, new LineAttributeRequest(LINE_A, JAN1, "drip", bd("0.4"), null, null), null);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(recalc, "maxDays", 60);
        }
        assertEquals(List.of(JAN1, JAN1.plusDays(1)), pendingWater());
        drain();
        assertTrue(live("RECALC_WINDOW_EXCEEDED"));
        assertEquals("2027-01-03", alertsOf("RECALC_WINDOW_EXCEEDED").get(0).getDetails().get("staleFrom"));
    }

    @Test
    void backDatedAttribute_alsoRequeuesADayThatIsRunningNow() {
        jdbc.update("insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date, reason, status) "
                + "values (?, 'water_balance', 'zone', ?, ?, ?, 'nightly', 'running')", FARM, NAPIER, JAN1, JAN1);
        jdbc.update("insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date, reason, status) "
                + "values (?, 'water_balance', 'zone', ?, ?, ?, 'nightly', 'running')", FARM, NAPIER, DEC31, DEC31);
        cover("0.5");
        assertEquals(List.of(JAN1), pendingWater());
    }

    @Test
    void unchangedReRun_givesTheSameResult_andNoCascade() {
        baseline(JAN1, "80");
        for (int i = 0; i < 2; i++) {
            reading(JAN1.plusDays(i), "0", "5");
            run(JAN1.plusDays(i));
        }
        SnapshotDto a = latest(JAN1);
        jobs.enqueue(new com.bumi.agropastura.platform.jobs.JobRequest(FARM, "water_balance", "zone", NAPIER, JAN1, JAN1, "late_data"));
        assertEquals(1, worker.runOnce(50));
        SnapshotDto b = latest(JAN1);
        assertNotEquals(a.runId(), b.runId());
        assertEquals(a.outputs(), b.outputs());
        assertEquals(a.trace(), b.trace());
        assertEquals(List.of(), pendingWater());
    }
}
