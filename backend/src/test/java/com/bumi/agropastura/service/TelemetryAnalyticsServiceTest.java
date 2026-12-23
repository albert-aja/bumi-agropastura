package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.iot.DeviceKeys;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.bumi.agropastura.platform.jobs.CascadeService;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import com.bumi.agropastura.platform.jobs.JobWorker;
import com.bumi.agropastura.platform.jobs.TelemetryAnalyticsScheduler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * F3 telemetry analytics against the DB. Farm in Asia/Jakarta (UTC+7): local day 2026-03-02 is
 * [2026-03-01T17:00Z, 2026-03-02T17:00Z). "Now" is 2026-03-03T05:00Z (12:00 local on 03-03) unless a test moves it.
 * Every test rolls back.
 */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class TelemetryAnalyticsServiceTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    static final Instant NOW = Instant.parse("2026-03-03T05:00:00Z");
    static final LocalDate TODAY = LocalDate.of(2026, 3, 3);
    static final LocalDate D2 = LocalDate.of(2026, 3, 2);
    static final Instant D2_START = Instant.parse("2026-03-01T17:00:00Z");

    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired DeviceMapper devices;
    @Autowired DeviceTypeVersionMapper typeVersions;
    @Autowired OrganizationMapper orgs;
    @Autowired SoilProfileVersionMapper soilV;
    @Autowired ConfigResolver configResolver;
    @Autowired ModuleRegistry registry;
    @Autowired CalculationRunMapper runs;
    @Autowired CalculationResultMapper results;
    @Autowired RunInputRefMapper refs;
    @Autowired AnomalyAlertMapper alerts;
    @Autowired AlertTransitionMapper transitions;
    @Autowired AlertPlanApplier applier;
    @Autowired LockMapper locks;
    @Autowired CalculationEngine engine;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager txm;
    @Autowired CalcJobMapper jobs;
    @Autowired JobQueue queue;
    @Autowired RunService runService;
    @Autowired CascadeService cascade;

    Farm farm;
    Zone zoneA;
    Zone zoneB;

    TelemetryAnalyticsService at(Instant now) {
        return new TelemetryAnalyticsService(farms, zones, devices, typeVersions, configResolver, registry, runs,
                results, refs, alerts, applier, locks, engine, jdbc, json, Clock.fixed(now, ZoneOffset.UTC), txm);
    }

    @BeforeEach
    void fixtures() {
        Organization org = new Organization(); org.setName("F3"); orgs.insert(org);
        farm = new Farm(); farm.setOrganizationId(org.getId()); farm.setCode("F3"); farm.setName("F3");
        farm.setTimezone("Asia/Jakarta"); farms.insert(farm);
        zoneA = zone("ZA");
        zoneB = zone("ZB");
    }

    private Zone zone(String code) {
        Zone z = new Zone(); z.setFarmId(farm.getId()); z.setCode(code); z.setName(code);
        z.setAreaM2(new BigDecimal("1000")); z.setSoilProfileVersionId(soilV.selectList(null).get(0).getId());
        zones.insert(z);
        return z;
    }

    private UUID device(String type, String serial) {
        UUID version = jdbc.queryForObject("""
                select v.id from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = ? order by v.version desc limit 1""", UUID.class, type);
        Device d = new Device();
        d.setFarmId(farm.getId()); d.setDeviceTypeVersionId(version); d.setSerial(serial + "-" + UUID.randomUUID());
        d.setName(serial); d.setStatus("active"); d.setIsSimulated(true); d.setKeyHash(DeviceKeys.hash(DeviceKeys.generate()));
        devices.insert(d);
        return d.getId();
    }

    private void attach(UUID device, UUID zone) {
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'zone', ?, tstzrange(?, null))""",
                farm.getId(), device, zone, Timestamp.from(Instant.parse("2026-02-01T00:00:00Z")));
    }

    private void reading(UUID device, String channel, Instant ts, double value, Instant receivedAt) {
        jdbc.update("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, value, raw_value, unit, source, quality, received_at)
                values (?, ?, ?, ?, ?, ?, 'x', 'simulated', 'measured', ?)""",
                farm.getId(), device, channel, Timestamp.from(ts), value, value, Timestamp.from(receivedAt));
    }

    private void feature(UUID zone, String channel, String periodType, Instant start, Double mean, Double min) {
        Instant end = start.plus("hour".equals(periodType) ? Duration.ofHours(1) : Duration.ofDays(1));
        jdbc.update("""
                insert into telemetry_features (farm_id, subject_type, subject_id, channel, period_type, period_start,
                    period_end, min_value, max_value, mean_value, sample_count, expected_count, completeness, quality)
                values (?, 'zone', ?, ?, ?, ?, ?, ?, ?, ?, 12, 12, 1, ?)""",
                farm.getId(), zone, channel, periodType, Timestamp.from(start), Timestamp.from(end), min, mean, mean,
                mean == null ? "missing" : "measured");
    }

    private List<AnomalyAlert> alertsOf(UUID zone, String code) {
        return alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>().eq(AnomalyAlert::getZoneId, zone)
                .eq(AnomalyAlert::getCode, code).orderByAsc(AnomalyAlert::getCreatedAt));
    }

    private List<AnomalyAlert> farmAlerts() {
        return alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>().eq(AnomalyAlert::getFarmId, farm.getId()));
    }

    private CalculationResult result(UUID runId) {
        return results.selectOne(new LambdaQueryWrapper<CalculationResult>().eq(CalculationResult::getRunId, runId));
    }

    private static double num(Object o) {
        return ((Number) o).doubleValue();
    }

    // ------------------------------------------------------------------ telemetry.health

    @Test
    void health_staleAlertRaisedThenAutoResolvedByFreshReading() {
        UUID dev = device("SOIL_PROBE", "TH-1");          // stale_after_min = 60
        attach(dev, zoneA.getId());
        reading(dev, "soil_moisture_mm", NOW.minusSeconds(7200), 100, NOW.minusSeconds(7200));

        var o1 = at(NOW).run("telemetry.health", farm.getId(), dev, TODAY, "k1", null);
        assertEquals("completed", o1.status());
        CalculationRun run1 = runs.selectById(o1.runId());
        assertEquals("device", run1.getSubjectType());
        assertEquals(dev, run1.getSubjectId());
        assertNull(run1.getZoneId());
        assertEquals("telemetry.health", run1.getModule());
        assertEquals(1, run1.getModuleVersion());
        CalculationResult r1 = result(o1.runId());
        assertEquals("accepted", r1.getAcceptanceStatus());
        assertTrue(r1.getIsLatestAccepted());
        assertEquals(Instant.parse("2026-03-02T17:00:00Z"), r1.getPeriodStart().toInstant());
        assertEquals(Instant.parse("2026-03-03T17:00:00Z"), r1.getPeriodEnd().toInstant());
        assertEquals(120.0, num(r1.getOutputs().get("minutesSinceLastSeen")));
        assertEquals(true, r1.getOutputs().get("stale"));
        assertFalse(r1.getCalculationTraceJson().isEmpty());
        assertEquals("minutes_since_last_seen", r1.getCalculationTraceJson().get(0).get("step"));

        List<AnomalyAlert> stale = alertsOf(zoneA.getId(), "TELEMETRY_STALE");
        assertEquals(1, stale.size());
        AnomalyAlert a = stale.get(0);
        assertEquals("OPEN", a.getStatus());
        assertEquals(zoneA.getId() + ":TELEMETRY_STALE:" + dev, a.getDedupKey());
        assertEquals(dev.toString(), a.getDetails().get("deviceId"));
        assertEquals(o1.runId(), a.getOpenedByRunId());

        // a fresh reading arrives; the next 15-minute run proves the condition cleared
        reading(dev, "soil_moisture_mm", NOW.plusSeconds(300), 101, NOW.plusSeconds(300));
        var o2 = at(NOW.plusSeconds(600)).run("telemetry.health", farm.getId(), dev, TODAY, "k2", null);
        assertEquals(o1.runId(), runs.selectById(o2.runId()).getSupersedesRunId());
        assertEquals("RESOLVED", alerts.selectById(a.getId()).getStatus());
        assertEquals(1, transitions.selectCount(new LambdaQueryWrapper<AlertTransition>()
                .eq(AlertTransition::getAlertId, a.getId()).eq(AlertTransition::getToStatus, "RESOLVED")
                .eq(AlertTransition::getRunId, o2.runId())));

        // one latest accepted result per module/subject/period: the newer run took the flag
        assertFalse(results.selectById(r1.getId()).getIsLatestAccepted());
        assertTrue(result(o2.runId()).getIsLatestAccepted());
    }

    @Test
    void health_idempotentReplay() {
        UUID dev = device("SOIL_PROBE", "TH-R");
        var o1 = at(NOW).run("telemetry.health", farm.getId(), dev, TODAY, "same", null);
        var o2 = at(NOW).run("telemetry.health", farm.getId(), dev, TODAY, "same", null);
        assertFalse(o1.replayed());
        assertTrue(o2.replayed());
        assertEquals(o1.runId(), o2.runId());
        assertEquals(o1.resultId(), o2.resultId());
        assertThrows(IllegalArgumentException.class,
                () -> at(NOW).run("telemetry.health", farm.getId(), dev, D2, "same", null));
    }

    @Test
    void health_batteryServiceDue() {
        UUID dev = device("WEATHER_STATION", "TH-B");     // v_min 3.3
        attach(dev, zoneA.getId());
        // 48 hourly battery readings ending just before NOW: V = 4.0 - 0.05 V/day * t
        Instant first = NOW.minus(Duration.ofHours(48));
        for (int i = 0; i < 48; i++) {
            Instant t = first.plus(Duration.ofHours(i));
            reading(dev, "battery_v", t, 4.0 - 0.05 * i / 24.0, t.plusSeconds(5));
        }
        reading(dev, "temp_c", NOW.minusSeconds(60), 25, NOW.minusSeconds(55));   // alive: not stale
        var o = at(NOW).run("telemetry.health", farm.getId(), dev, TODAY, "kb", null);
        CalculationResult r = result(o.runId());
        assertEquals(-0.05, num(r.getOutputs().get("batterySlopeVPerDay")), 1e-6);
        assertEquals(12.042, num(r.getOutputs().get("batteryRunwayDays")), 1e-3);
        List<AnomalyAlert> due = alertsOf(zoneA.getId(), "BATTERY_SERVICE_DUE");
        assertEquals(1, due.size());
        assertEquals("OPEN", due.get(0).getStatus());
        assertTrue(alertsOf(zoneA.getId(), "TELEMETRY_STALE").isEmpty());
    }

    @Test
    void health_skippedBatteryFit_doesNotResolveBatteryAlert() {
        UUID dev = device("WEATHER_STATION", "TH-S");
        attach(dev, zoneA.getId());
        Instant first = NOW.minus(Duration.ofHours(48));
        for (int i = 0; i < 48; i++) {
            Instant t = first.plus(Duration.ofHours(i));
            reading(dev, "battery_v", t, 4.0 - 0.05 * i / 24.0, t.plusSeconds(5));
        }
        at(NOW).run("telemetry.health", farm.getId(), dev, TODAY, "s1", null);
        AnomalyAlert due = alertsOf(zoneA.getId(), "BATTERY_SERVICE_DUE").get(0);

        // 8 days later nothing arrived: stale, and the battery window holds no points -> battery not evaluated
        Instant later = NOW.plus(Duration.ofDays(8));
        var o = at(later).run("telemetry.health", farm.getId(), dev, TODAY.plusDays(8), "s2", null);
        CalculationResult r = result(o.runId());
        assertEquals("accepted", r.getAcceptanceStatus());
        assertNull(r.getOutputs().get("batteryRunwayDays"));
        assertEquals("OPEN", alerts.selectById(due.getId()).getStatus(), "an unevaluated code is never auto-resolved");
        assertEquals(1, alertsOf(zoneA.getId(), "TELEMETRY_STALE").size());
    }

    @Test
    void health_unattachedDevice_resultButNoAlert() {
        UUID dev = device("SOIL_PROBE", "TH-U");          // never seen, not attached
        var o = at(NOW).run("telemetry.health", farm.getId(), dev, TODAY, "ku", null);
        CalculationResult r = result(o.runId());
        assertEquals("accepted", r.getAcceptanceStatus());
        assertEquals(true, r.getOutputs().get("stale"));
        assertNull(r.getOutputs().get("minutesSinceLastSeen"));
        assertTrue(farmAlerts().isEmpty());
    }

    @Test
    void health_twoDevicesOnOneZone_doNotResolveEachOther() {
        UUID a = device("SOIL_PROBE", "TH-A");
        UUID b = device("SOIL_PROBE", "TH-B2");
        attach(a, zoneA.getId());
        attach(b, zoneA.getId());
        at(NOW).run("telemetry.health", farm.getId(), a, TODAY, "a1", null);
        at(NOW).run("telemetry.health", farm.getId(), b, TODAY, "b1", null);
        List<AnomalyAlert> stale = alertsOf(zoneA.getId(), "TELEMETRY_STALE");
        assertEquals(2, stale.size(), "one live alert per zone + code + device");
        AnomalyAlert alertA = stale.stream().filter(x -> x.getDedupKey().endsWith(a.toString())).findFirst().orElseThrow();
        AnomalyAlert alertB = stale.stream().filter(x -> x.getDedupKey().endsWith(b.toString())).findFirst().orElseThrow();

        reading(a, "soil_moisture_mm", NOW.plusSeconds(60), 100, NOW.plusSeconds(60));
        at(NOW.plusSeconds(120)).run("telemetry.health", farm.getId(), a, TODAY, "a2", null);
        assertEquals("RESOLVED", alerts.selectById(alertA.getId()).getStatus());
        assertEquals("OPEN", alerts.selectById(alertB.getId()).getStatus(), "A's run must not resolve B's alert");

        at(NOW.plusSeconds(120)).run("telemetry.health", farm.getId(), b, TODAY, "b2", null);
        AnomalyAlert bAfter = alerts.selectById(alertB.getId());
        assertEquals("OPEN", bAfter.getStatus());
        assertEquals(2, bAfter.getOccurrenceCount());
    }

    // ------------------------------------------------------------------ telemetry.dewpoint

    @Test
    void dewpoint_fromSeededHourlyFeatures() {
        // 24 hours of 03-02: hours 0-1 near saturation (risk), hours 2-3 without RH, the rest dry
        for (int h = 0; h < 24; h++) {
            Instant start = D2_START.plus(Duration.ofHours(h));
            boolean wet = h < 2;
            feature(zoneA.getId(), "temp_c", "hour", start, wet ? 15.0 : 25.0, wet ? 15.1 : 24.0);
            if (h != 2 && h != 3) feature(zoneA.getId(), "rh_pct", "hour", start, wet ? 95.0 : 60.0, null);
        }
        var o = at(NOW).run("telemetry.dewpoint", farm.getId(), zoneA.getId(), D2, "d1", null);
        CalculationRun run = runs.selectById(o.runId());
        assertEquals("zone", run.getSubjectType());
        assertEquals(zoneA.getId(), run.getZoneId());
        CalculationResult r = result(o.runId());
        assertEquals("accepted", r.getAcceptanceStatus());
        assertEquals(22, num(r.getOutputs().get("validHours")));
        assertEquals(2, num(r.getOutputs().get("skippedHours")));
        assertEquals(2, num(r.getOutputs().get("riskHours")));
        assertEquals(0.895, num(r.getOutputs().get("minDepressionC")), 0.002);
        assertEquals(24, ((List<?>) r.getOutputs().get("hours")).size());

        List<AnomalyAlert> risk = alertsOf(zoneA.getId(), "CONDENSATION_RISK");
        assertEquals(1, risk.size());
        assertEquals(zoneA.getId() + ":CONDENSATION_RISK", risk.get(0).getDedupKey());

        // today: no closed hour has features -> incomplete, and the live alert is left alone
        var today = at(NOW).run("telemetry.dewpoint", farm.getId(), zoneA.getId(), TODAY, "d2", null);
        CalculationResult rt = result(today.runId());
        assertEquals("incomplete", rt.getAcceptanceStatus());
        assertFalse(rt.getIsLatestAccepted());
        assertEquals(12, num(rt.getOutputs().get("skippedHours")), "17:00Z..05:00Z = 12 closed hours");
        assertEquals("OPEN", alerts.selectById(risk.get(0).getId()).getStatus());
    }

    // ------------------------------------------------------------------ telemetry.residual

    private void waterSnapshot(Zone z, LocalDate date, double closing) {
        CalculationRun r = new CalculationRun();
        r.setFarmId(farm.getId()); r.setZoneId(z.getId()); r.setSubjectType("zone"); r.setSubjectId(z.getId());
        r.setCalcDate(date); r.setModule("water_balance");
        r.setCalcConfigVersionId(configResolver.resolve("water_balance", date).getId());
        r.setIdempotencyKey("w-" + UUID.randomUUID()); r.setStatus("completed");
        runs.insert(r);
        jdbc.update("""
                insert into water_balance_snapshots (run_id, farm_id, zone_id, snapshot_date, acceptance_status,
                    opening_mm, closing_mm, water_status) values (?, ?, ?, ?, 'accepted', ?, ?, 'OK')""",
                r.getId(), farm.getId(), z.getId(), java.sql.Date.valueOf(date), closing, closing);
    }

    @Test
    void residual_persistentBiasAgainstWaterSnapshots() {
        LocalDate d7 = LocalDate.of(2026, 3, 7);
        double[] measured = {120, 121, 119, 120, 122, 118, 120};
        for (int i = 0; i < 7; i++) {
            LocalDate d = d7.minusDays(6 - i);
            feature(zoneA.getId(), "soil_moisture_mm", "day", d.atStartOfDay(ZoneId.of("Asia/Jakarta")).toInstant(),
                    measured[i], measured[i] - 2);
            waterSnapshot(zoneA, d, 100);
        }
        var o = at(Instant.parse("2026-03-08T05:00:00Z")).run("telemetry.residual", farm.getId(), zoneA.getId(), d7,
                "r1", null);
        CalculationResult r = result(o.runId());
        assertEquals("accepted", r.getAcceptanceStatus());
        assertEquals(7, num(r.getOutputs().get("pairedDays")));
        assertEquals(20.0, num(r.getOutputs().get("biasMm")), 1e-9);
        assertEquals(1, alertsOf(zoneA.getId(), "SENSOR_BIAS_SUSPECT").size());
    }

    @Test
    void residual_fewerThanFivePairs_incomplete() {
        LocalDate d7 = LocalDate.of(2026, 3, 7);
        for (int i = 0; i < 7; i++) {
            LocalDate d = d7.minusDays(6 - i);
            feature(zoneA.getId(), "soil_moisture_mm", "day", d.atStartOfDay(ZoneId.of("Asia/Jakarta")).toInstant(),
                    140.0, 139.0);
            if (i < 4) waterSnapshot(zoneA, d, 100);      // water accepted on only 4 of the 7 days
        }
        var o = at(Instant.parse("2026-03-08T05:00:00Z")).run("telemetry.residual", farm.getId(), zoneA.getId(), d7,
                "r2", null);
        assertEquals("incomplete", o.status());
        CalculationResult r = result(o.runId());
        assertEquals("incomplete", r.getAcceptanceStatus());
        assertEquals(4, num(r.getOutputs().get("pairedDays")));
        assertNull(r.getOutputs().get("biasMm"));
        assertTrue(alertsOf(zoneA.getId(), "SENSOR_BIAS_SUSPECT").isEmpty());
    }

    // ------------------------------------------------------------------ jobs and scheduling

    @Test
    void jobWorker_dispatchesTelemetryJobs() {
        jdbc.update("update calc_jobs set status = 'done' where status = 'pending'");   // isolate (rolled back)
        UUID dev = device("SOIL_PROBE", "TJ-1");
        attach(dev, zoneA.getId());
        feature(zoneA.getId(), "temp_c", "hour", D2_START, 20.0, 19.0);
        feature(zoneA.getId(), "rh_pct", "hour", D2_START, 50.0, null);
        assertTrue(queue.enqueue(new JobRequest(farm.getId(), "telemetry.health", "device", dev, TODAY, TODAY, "scheduled")));
        assertTrue(queue.enqueue(new JobRequest(farm.getId(), "telemetry.dewpoint", "zone", zoneA.getId(), D2, D2, "scheduled")));
        assertTrue(queue.enqueue(new JobRequest(farm.getId(), "telemetry.residual", "zone", zoneA.getId(), D2, D2, "dependency")));

        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        JobWorker worker = new JobWorker(jobs, zones, runService, at(NOW), cascade, clock, txm, false,
                Duration.ofMinutes(15));
        assertEquals(3, worker.runOnce(10));

        List<CalcJob> done = jobs.selectList(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getFarmId, farm.getId()));
        assertEquals(3, done.size());
        for (CalcJob j : done) {
            assertEquals("done", j.getStatus(), j.getModuleKey() + ": " + j.getLastError());
            CalculationRun run = runs.selectById(j.getRunId());
            assertEquals(j.getModuleKey(), run.getModule());
            assertEquals("job:" + j.getId(), run.getIdempotencyKey());
            assertNotNull(result(run.getId()));
        }
        CalcJob dew = done.stream().filter(j -> j.getModuleKey().equals("telemetry.dewpoint")).findFirst().orElseThrow();
        assertEquals("completed", runs.selectById(dew.getRunId()).getStatus());
        CalcJob res = done.stream().filter(j -> j.getModuleKey().equals("telemetry.residual")).findFirst().orElseThrow();
        assertEquals("incomplete", runs.selectById(res.getRunId()).getStatus(), "no soil or water data");
    }

    private List<CalcJob> scheduled() {
        return jobs.selectList(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getFarmId, farm.getId())
                .eq(CalcJob::getReason, "scheduled"));
    }

    private static long count(List<CalcJob> js, String module, UUID subject, LocalDate date) {
        return js.stream().filter(j -> j.getModuleKey().equals(module) && j.getSubjectId().equals(subject)
                && j.getPeriodDate().equals(date)).count();
    }

    @Test
    void scheduler_enqueuesExpectedJobs() {
        UUID ws = device("WEATHER_STATION", "TS-WS");
        UUID sp = device("SOIL_PROBE", "TS-SP");
        UUID loose = device("SOIL_PROBE", "TS-LOOSE");     // active, unattached: health only
        UUID retired = device("SOIL_PROBE", "TS-RET");
        jdbc.update("update devices set status = 'retired' where id = ?", retired);
        attach(ws, zoneA.getId());
        attach(sp, zoneB.getId());

        // 00:30 local on 03-03: today's jobs only, yesterday waits for 01:00
        TelemetryAnalyticsScheduler early = new TelemetryAnalyticsScheduler(farms, devices, jobs, queue, jdbc,
                Clock.fixed(Instant.parse("2026-03-02T17:30:00Z"), ZoneOffset.UTC), true);
        early.tick();
        List<CalcJob> js = scheduled();
        assertEquals(1, count(js, "telemetry.health", ws, TODAY));
        assertEquals(1, count(js, "telemetry.health", sp, TODAY));
        assertEquals(1, count(js, "telemetry.health", loose, TODAY));
        assertEquals(0, count(js, "telemetry.health", retired, TODAY));
        assertEquals(1, count(js, "telemetry.dewpoint", zoneA.getId(), TODAY));
        assertEquals(0, count(js, "telemetry.dewpoint", zoneB.getId(), TODAY), "soil probe has no temp/RH");
        assertEquals(4, js.size());

        TelemetryAnalyticsScheduler noon = new TelemetryAnalyticsScheduler(farms, devices, jobs, queue, jdbc,
                Clock.fixed(NOW, ZoneOffset.UTC), true);
        noon.tick();
        js = scheduled();
        assertEquals(1, count(js, "telemetry.dewpoint", zoneA.getId(), D2));
        assertEquals(1, count(js, "telemetry.residual", zoneB.getId(), D2));
        assertEquals(0, count(js, "telemetry.residual", zoneA.getId(), D2));
        assertEquals(6, js.size(), "today's jobs were still pending and collapsed");
        js.forEach(j -> assertEquals(j.getPeriodDate(), j.getOriginDate()));

        // yesterday's jobs are scheduled once per day, even after they ran
        jdbc.update("update calc_jobs set status = 'done' where farm_id = ? and period_date = ?", farm.getId(),
                java.sql.Date.valueOf(D2));
        int again = noon.tick();
        assertEquals(6, scheduled().size(), "nothing new for this farm (today's jobs still pending)");
        assertTrue(again >= 0);
    }

    // ------------------------------------------------------------------ cross-module isolation (seeded story)

    static final UUID CORN01 = UUID.fromString("e0000000-0000-0000-0000-000000000001");

    @Test
    @EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
    void waterRun_neitherResolvesNorSupersedesTelemetry() {
        Zone corn = zones.selectById(CORN01);
        LocalDate d1 = LocalDate.of(2026, 3, 1);
        Instant d1Start = Instant.parse("2026-02-28T17:00:00Z");
        UUID alpha = corn.getFarmId();
        jdbc.update("""
                insert into telemetry_features (farm_id, subject_type, subject_id, channel, period_type, period_start,
                    period_end, min_value, max_value, mean_value, sample_count, quality)
                values (?, 'zone', ?, 'temp_c', 'hour', ?, ?, 15.1, 15.5, 15.0, 12, 'measured'),
                       (?, 'zone', ?, 'rh_pct', 'hour', ?, ?, 94, 96, 95.0, 12, 'measured')
                on conflict do nothing""",
                alpha, CORN01, Timestamp.from(d1Start), Timestamp.from(d1Start.plusSeconds(3600)),
                alpha, CORN01, Timestamp.from(d1Start), Timestamp.from(d1Start.plusSeconds(3600)));

        var dew = at(NOW).run("telemetry.dewpoint", alpha, CORN01, d1, "x-dew-" + UUID.randomUUID(), null);
        AnomalyAlert risk = alertsOf(CORN01, "CONDENSATION_RISK").stream()
                .filter(a -> a.getOpenedByRunId().equals(dew.runId())).findFirst().orElseThrow();

        var water = runService.run(corn, d1, "x-water-" + UUID.randomUUID(), null);
        assertEquals("completed", water.status(), "seeded 03-01 is accepted");
        assertEquals("OPEN", alerts.selectById(risk.getId()).getStatus(), "water must not resolve a dewpoint alert");
        UUID sup = runs.selectById(water.runId()).getSupersedesRunId();
        if (sup != null) assertEquals("water_balance", runs.selectById(sup).getModule());
        assertNotEquals(dew.runId(), sup);
    }
}
