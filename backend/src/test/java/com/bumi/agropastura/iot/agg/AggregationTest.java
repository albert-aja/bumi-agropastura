package com.bumi.agropastura.iot.agg;

import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Organization;
import com.bumi.agropastura.dto.IotDtos.AttachRequest;
import com.bumi.agropastura.iot.DeviceKeys;
import com.bumi.agropastura.iot.DeviceService;
import com.bumi.agropastura.mapper.DeviceMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.OrganizationMapper;
import com.bumi.agropastura.platform.ModuleDescriptor;
import com.bumi.agropastura.simulator.ScenarioLoader;
import com.bumi.agropastura.simulator.SimReading;
import com.bumi.agropastura.simulator.Simulation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Aggregation passes against a farm in Asia/Jakarta (UTC+7). Local day 2026-03-01 is [2026-02-28T17:00Z,
 * 2026-03-01T17:00Z). Soil probes sample every 900 s (4 per hour, 96 per day). Each test rolls back, including the
 * aggregation_state watermark, except the NOT_SUPPORTED ones, which must commit. Those work in the year 2001, before
 * any other attachment, so their passes write features and jobs for their own farm only; {@link #cleanUp()} deletes
 * that farm, puts the watermark back and checks that nothing else is left.
 */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class AggregationTest {

    static final String CONSUMER = "test_soil_consumer";

    @TestConfiguration
    static class ExtraModules {
        @Bean
        ModuleDescriptor soilConsumer() {
            return new ModuleDescriptor(CONSUMER, 1, "zone", List.of(), Set.of("soil_moisture_mm"));
        }
    }

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    static final Instant DAY_START = Instant.parse("2026-02-28T17:00:00Z");   // 2026-03-01 00:00 Asia/Jakarta
    static final Instant DAY_END = Instant.parse("2026-03-01T17:00:00Z");     // 2026-03-02 00:00 Asia/Jakarta
    static final Instant NOW = Instant.parse("2026-03-01T17:10:00Z");
    static final Instant RECEIVED = Instant.parse("2026-03-01T17:05:00Z");

    @Autowired AggregationService aggregation;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txm;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired DeviceMapper devices;
    @Autowired DeviceService deviceService;

    Farm farm;
    UUID zoneA = UUID.randomUUID();
    UUID zoneB = UUID.randomUUID();

    /** Set only for tests that commit: the shared state before the test. */
    Map<String, Object> watermarkBefore;
    Map<String, Object> rowsBefore;

    @BeforeEach
    void fixtures() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            // a pass in 2001 would delete later requests as already covered, and commit that
            assertEquals(0, jdbc.queryForObject("select count(*) from aggregation_requests", Integer.class),
                    "pending aggregation_requests; rerun bash scripts/scratch-db.sh");
            watermarkBefore = jdbc.queryForMap("select last_received_at, last_hour_end from aggregation_state where id = 1");
            rowsBefore = rowCounts();
        }
        // start from a clean watermark regardless of what the scratch DB holds (rolled back afterwards)
        jdbc.update("update aggregation_state set last_received_at = null, last_hour_end = null where id = 1");
        Organization org = new Organization(); org.setName("T"); orgs.insert(org);
        farm = new Farm(); farm.setOrganizationId(org.getId()); farm.setCode("F"); farm.setName("F");
        farm.setTimezone("Asia/Jakarta"); farms.insert(farm);
    }

    @AfterEach
    void cleanUp() {
        aggregation.lateSliceForTest(AggregationService.LATE_SLICE);
        if (watermarkBefore == null) return;
        // the append-only triggers forbid deletes; the scratch DB superuser may switch them off for one transaction.
        // That also switches off foreign keys: rows made by insert triggers (spatial_layers, org_module_configs) do not
        // cascade and are deleted here
        new TransactionTemplate(txm).executeWithoutResult(s -> {
            jdbc.execute("set local session_replication_role = replica");
            jdbc.update("delete from calc_config_versions where notes like 'AggregationTest:%'");
            if (farm != null && farm.getId() != null) {
                for (String table : List.of("calc_jobs", "telemetry_features", "telemetry_readings", "aggregation_requests",
                        "device_attachments", "devices", "spatial_layers")) {
                    jdbc.update("delete from " + table + " where farm_id = ?", farm.getId());
                }
                jdbc.update("delete from farms where id = ?", farm.getId());
                jdbc.update("delete from org_module_configs where organization_id = ?", farm.getOrganizationId());
                jdbc.update("delete from organizations where id = ?", farm.getOrganizationId());
            }
            jdbc.update("update aggregation_state set last_received_at = ?, last_hour_end = ? where id = 1",
                    watermarkBefore.get("last_received_at"), watermarkBefore.get("last_hour_end"));
        });
        assertEquals(rowsBefore, rowCounts(), "rows left behind for later tests");
    }

    private Map<String, Object> rowCounts() {
        return jdbc.queryForMap("""
                select (select count(*) from telemetry_features) as features,
                       (select count(*) from telemetry_features where is_current) as current_features,
                       (select count(*) from telemetry_readings) as readings,
                       (select count(*) from calc_jobs) as jobs,
                       (select count(*) from aggregation_requests) as requests,
                       (select count(*) from calc_config_versions) as configs,
                       (select count(*) from device_attachments) as attachments,
                       (select count(*) from devices) as devices,
                       (select count(*) from spatial_layers) as spatial_layers,
                       (select count(*) from org_module_configs) as org_module_configs,
                       (select count(*) from farms) as farms,
                       (select count(*) from organizations) as organizations""");
    }

    private UUID soilProbe(String serial) {
        UUID version = jdbc.queryForObject("""
                select v.id from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = 'SOIL_PROBE' order by v.version desc limit 1""", UUID.class);
        Device d = new Device();
        d.setFarmId(farm.getId()); d.setDeviceTypeVersionId(version); d.setSerial(serial); d.setName(serial);
        d.setStatus("active"); d.setIsSimulated(true); d.setKeyHash(DeviceKeys.hash(DeviceKeys.generate()));
        devices.insert(d);
        return d.getId();
    }

    private void attach(UUID device, UUID zone, Instant from, Instant to) {
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'zone', ?, tstzrange(?, ?))""",
                farm.getId(), device, zone, ts(from), to == null ? null : ts(to));
    }

    private long reading(UUID device, String channel, Instant at, Double value, Instant receivedAt) {
        return jdbc.queryForObject("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, value, raw_value, unit, source, quality, received_at)
                values (?, ?, ?, ?, ?, ?, 'mm', 'simulated', ?, ?) returning id""", Long.class,
                farm.getId(), device, channel, ts(at), value, value, value == null ? "missing" : "measured", ts(receivedAt));
    }

    /** Soil-moisture readings every 900 s over [from, to); value by sample index. */
    private void series(UUID device, Instant from, Instant to, IntFunction<Double> value, Instant receivedAt) {
        int i = 0;
        for (Instant t = from; t.isBefore(to); t = t.plusSeconds(900), i++) {
            reading(device, "soil_moisture_mm", t, value.apply(i), receivedAt);
        }
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    private Map<String, Object> feature(UUID zone, String channel, String periodType, Instant start) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select * from telemetry_features where subject_type = 'zone' and subject_id = ? and channel = ?
                and period_type = ? and period_start = ? and is_current""", zone, channel, periodType, ts(start));
        assertTrue(rows.size() <= 1);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private int featureRows(UUID zone) {
        return jdbc.queryForObject("select count(*) from telemetry_features where subject_id = ?", Integer.class, zone);
    }

    /**
     * Feature rows of subjects other than this test's zones. Passes are global: attachments outside the test (the dev
     * seed attaches simulated devices to Z-CORN-01 and line L-A from 2026-03-01) get features in the same pass.
     */
    private int otherFeatureRows() {
        return jdbc.queryForObject("select count(*) from telemetry_features where subject_id not in (?, ?)",
                Integer.class, zoneA, zoneB);
    }

    private static double d(Object numeric) {
        return ((BigDecimal) numeric).doubleValue();
    }

    @Test
    void hourAndDay_featuresWritten() {
        UUID dev = soilProbe("AGG-1");
        attach(dev, zoneA, DAY_START, null);
        series(dev, DAY_START, DAY_END, i -> 100.0 + i % 4, RECEIVED);   // each hour: 100, 101, 102, 103

        int others = otherFeatureRows();
        int written = aggregation.runOnce(NOW);

        // 24 hours x 3 soil-probe channels + 3 daily features (plus whatever other attachments, e.g. the dev seed's)
        assertEquals(75, written - (otherFeatureRows() - others));
        assertEquals(75, featureRows(zoneA));
        Map<String, Object> h = feature(zoneA, "soil_moisture_mm", "hour", DAY_START);
        assertEquals("measured", h.get("quality"));
        assertEquals(100.0, d(h.get("min_value")));
        assertEquals(103.0, d(h.get("max_value")));
        assertEquals(101.5, d(h.get("mean_value")));
        assertNull(h.get("sum_value"));
        assertEquals(4, h.get("sample_count"));
        assertEquals(1.0, d(h.get("completeness")));
        assertEquals(1, h.get("revision"));
        assertEquals(DAY_START.plusSeconds(3600), ((Timestamp) h.get("period_end")).toInstant());

        Map<String, Object> day = feature(zoneA, "soil_moisture_mm", "day", DAY_START);
        assertEquals("measured", day.get("quality"));
        assertEquals(96, day.get("sample_count"));
        assertEquals(96.0, d(day.get("expected_count")));
        assertEquals(101.5, d(day.get("mean_value")));
        assertEquals(DAY_END, ((Timestamp) day.get("period_end")).toInstant());

        Map<String, Object> ec = feature(zoneA, "soil_ec_ds_m", "day", DAY_START);
        assertEquals("missing", ec.get("quality"));
        assertNull(ec.get("mean_value"));

        Map<String, Object> state = jdbc.queryForMap("select * from aggregation_state where id = 1");
        assertEquals(DAY_END, ((Timestamp) state.get("last_hour_end")).toInstant());
        assertEquals(RECEIVED, ((Timestamp) state.get("last_received_at")).toInstant());
    }

    @Test
    void dailyFeature_usesFarmTimezone() {
        UUID dev = soilProbe("AGG-TZ");
        attach(dev, zoneA, DAY_START, null);
        Instant lateEvening = Instant.parse("2026-03-01T16:30:00Z");   // 23:30 Asia/Jakarta, still 2026-03-01
        series(dev, DAY_START, DAY_END, i -> 100.0, RECEIVED);
        long id = jdbc.queryForObject("""
                select id from telemetry_readings where device_id = ? and ts = ?""", Long.class, dev, ts(lateEvening));
        reading(dev, "soil_moisture_mm", lateEvening.plusSeconds(1), 400.0, RECEIVED);

        aggregation.runOnce(NOW);

        Map<String, Object> day = feature(zoneA, "soil_moisture_mm", "day", DAY_START);
        assertNotNull(day);
        assertEquals(400.0, d(day.get("max_value")));
        assertEquals(97, day.get("sample_count"));
        assertTrue((Long) day.get("last_reading_id") > id);
        // no UTC-midnight day row
        assertNull(feature(zoneA, "soil_moisture_mm", "day", Instant.parse("2026-03-01T00:00:00Z")));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from telemetry_features where subject_id = ? and period_type = 'day'
                and channel = 'soil_moisture_mm'""", Integer.class, zoneA));
    }

    @Test
    void readingsFollowAttachmentAtTimestamp() {
        UUID dev = soilProbe("AGG-MOVE");
        Instant noonLocal = Instant.parse("2026-03-01T05:00:00Z");   // 12:00 Asia/Jakarta
        attach(dev, zoneA, DAY_START, noonLocal);
        attach(dev, zoneB, noonLocal, null);
        series(dev, DAY_START, noonLocal, i -> 100.0, RECEIVED);
        series(dev, noonLocal, DAY_END, i -> 200.0, RECEIVED);

        aggregation.runOnce(NOW);

        Map<String, Object> a = feature(zoneA, "soil_moisture_mm", "day", DAY_START);
        Map<String, Object> b = feature(zoneB, "soil_moisture_mm", "day", DAY_START);
        assertEquals(100.0, d(a.get("max_value")));
        assertEquals(48, a.get("sample_count"));
        assertEquals(48.0, d(a.get("expected_count")));
        assertEquals("measured", a.get("quality"));
        assertEquals(200.0, d(b.get("min_value")));
        assertEquals(48, b.get("sample_count"));
        assertEquals("measured", b.get("quality"));
        assertNotNull(feature(zoneA, "soil_moisture_mm", "hour", noonLocal.minusSeconds(3600)));
        assertNull(feature(zoneA, "soil_moisture_mm", "hour", noonLocal));
        assertNull(feature(zoneB, "soil_moisture_mm", "hour", noonLocal.minusSeconds(3600)));
        assertEquals(200.0, d(feature(zoneB, "soil_moisture_mm", "hour", noonLocal).get("mean_value")));
    }

    @Test
    void silentSensor_producesMissingFeature() throws Exception {
        UUID dev = soilProbe("AGG-SILENT");
        attach(dev, zoneA, DAY_START, null);

        aggregation.runOnce(NOW);

        for (Map<String, Object> f : List.of(feature(zoneA, "soil_moisture_mm", "hour", DAY_START),
                feature(zoneA, "soil_moisture_mm", "day", DAY_START))) {
            assertEquals("missing", f.get("quality"));
            assertEquals(0.0, d(f.get("completeness")));
            assertEquals(0, f.get("sample_count"));
            assertNull(f.get("mean_value"));
            assertNull(f.get("min_value"));
            assertEquals(List.of(dev), List.of((Object[]) ((java.sql.Array) f.get("device_ids")).getArray()));
        }
    }

    @Test
    void lateReadings_createNewRevision_andEnqueueConsumers() throws Exception {
        UUID dev = soilProbe("AGG-LATE");
        attach(dev, zoneA, DAY_START, null);
        Instant gapStart = Instant.parse("2026-03-01T05:00:00Z");
        series(dev, DAY_START, gapStart, i -> 100.0, RECEIVED);
        series(dev, gapStart.plusSeconds(3600), DAY_END, i -> 100.0, RECEIVED);

        aggregation.runOnce(NOW);
        Map<String, Object> hour1 = feature(zoneA, "soil_moisture_mm", "hour", gapStart);
        Map<String, Object> day1 = feature(zoneA, "soil_moisture_mm", "day", DAY_START);
        assertEquals("missing", hour1.get("quality"));
        assertEquals("measured", day1.get("quality"));   // 92 / 96
        assertEquals(100.0, d(day1.get("max_value")));
        // a first daily row also enqueues (consumers may have run before aggregation caught up)
        assertEquals(1, lateJobs(zoneA));
        finishJobs(zoneA);   // so the queue's pending-dedupe cannot hide the next enqueue

        Instant lateReceived = Instant.parse("2026-03-01T18:00:00Z");
        series(dev, gapStart, gapStart.plusSeconds(3600), i -> 300.0, lateReceived);
        aggregation.runOnce(Instant.parse("2026-03-01T18:10:00Z"));

        Map<String, Object> hour2 = feature(zoneA, "soil_moisture_mm", "hour", gapStart);
        Map<String, Object> day2 = feature(zoneA, "soil_moisture_mm", "day", DAY_START);
        assertEquals(2, hour2.get("revision"));
        assertEquals("measured", hour2.get("quality"));
        assertEquals(300.0, d(hour2.get("mean_value")));
        assertEquals(2, day2.get("revision"));
        assertEquals(300.0, d(day2.get("max_value")));
        assertEquals(96, day2.get("sample_count"));
        assertEquals(Boolean.FALSE, jdbc.queryForObject(
                "select is_current from telemetry_features where id = ?", Boolean.class, day1.get("id")));
        // other channels did not change: still revision 1
        assertEquals(1, feature(zoneA, "battery_v", "day", DAY_START).get("revision"));

        assertEquals(2, lateJobs(zoneA));
        assertEquals(1, pendingJobs(zoneA));
        Map<String, Object> job = jdbc.queryForMap(
                "select * from calc_jobs where module_key = 'test_soil_consumer' and subject_id = ? and status = 'pending'", zoneA);
        assertEquals(CONSUMER, job.get("module_key"));
        assertEquals("zone", job.get("subject_type"));
        assertEquals(java.sql.Date.valueOf("2026-03-01"), job.get("period_date"));
        assertEquals(farm.getId(), job.get("farm_id"));
        assertEquals(lateReceived, ((Timestamp) jdbc.queryForMap("select * from aggregation_state where id = 1")
                .get("last_received_at")).toInstant());
    }

    // job counts are scoped to the test consumer: telemetry.residual@1 also consumes soil_moisture_mm
    private void finishJobs(UUID subject) {
        jdbc.update("update calc_jobs set status = 'done', finished_at = now() where subject_id = ?", subject);
    }

    private int pendingJobs(UUID subject) {
        return jdbc.queryForObject("select count(*) from calc_jobs where module_key = 'test_soil_consumer' and subject_id = ? and status = 'pending'",
                Integer.class, subject);
    }

    private int lateJobs(UUID subject) {
        return jdbc.queryForObject("select count(*) from calc_jobs where module_key = 'test_soil_consumer' and subject_id = ? and reason = 'late_data'",
                Integer.class, subject);
    }

    @Test
    void unchangedRecompute_writesNothing() {
        UUID dev = soilProbe("AGG-SAME");
        attach(dev, zoneA, DAY_START, null);
        series(dev, DAY_START, DAY_END, i -> 100.0 + (i % 7) / 3.0, RECEIVED);   // non-terminating decimals
        int others = otherFeatureRows();
        assertEquals(75, aggregation.runOnce(NOW) - (otherFeatureRows() - others));
        assertEquals(1, lateJobs(zoneA));   // first soil_moisture daily row
        finishJobs(zoneA);

        assertEquals(0, aggregation.runOnce(NOW));
        // forget the watermark: every hour and day is recomputed, values are identical, nothing is written
        jdbc.update("update aggregation_state set last_received_at = null, last_hour_end = null where id = 1");
        assertEquals(0, aggregation.runOnce(NOW));
        // a late reading that is itself missing does not change any value
        reading(dev, "soil_moisture_mm", DAY_START.plusSeconds(60), null, Instant.parse("2026-03-01T18:00:00Z"));
        assertEquals(0, aggregation.runOnce(NOW));

        assertEquals(75, featureRows(zoneA));
        assertEquals(1, lateJobs(zoneA));    // unchanged recomputes enqueue nothing
        assertEquals(0, pendingJobs(zoneA));
    }

    @Test
    void readingInsideOverlapWindow_isRescanned() {
        UUID dev = soilProbe("AGG-OVERLAP");
        attach(dev, zoneA, DAY_START, null);
        Instant gap = Instant.parse("2026-03-01T05:00:00Z");
        series(dev, DAY_START, gap, i -> 100.0, RECEIVED);
        series(dev, gap.plusSeconds(3600), DAY_END, i -> 100.0, RECEIVED);
        aggregation.runOnce(NOW);
        assertEquals("missing", feature(zoneA, "soil_moisture_mm", "hour", gap).get("quality"));

        // an ingest transaction that started before the pass but committed after it: received_at < last_received_at
        series(dev, gap, gap.plusSeconds(3600), i -> 300.0, RECEIVED.minusSeconds(60));
        aggregation.runOnce(NOW);

        Map<String, Object> hour = feature(zoneA, "soil_moisture_mm", "hour", gap);
        assertEquals(2, hour.get("revision"));
        assertEquals("measured", hour.get("quality"));
        assertEquals(2, feature(zoneA, "soil_moisture_mm", "day", DAY_START).get("revision"));
        // the watermark never moves backwards
        assertEquals(RECEIVED, ((Timestamp) jdbc.queryForMap("select * from aggregation_state where id = 1")
                .get("last_received_at")).toInstant());
    }

    /**
     * The no-arg (scheduled) path runs outside any test transaction. A pass that fails half-way must leave nothing:
     * hours of local 2001-02-28 are aggregated first, then the config effective 2001-03-01 (no min_completeness)
     * makes the pass throw. Atomic => no feature rows and the watermark untouched. Fixtures here are committed;
     * {@link #cleanUp()} removes them.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void scheduledPath_failedPass_isAtomic() {
        UUID dev = soilProbe("AGG-ATOMIC");
        attach(dev, zoneA, Instant.parse("2001-02-28T10:00:00Z"), null);   // 17:00 local on 2001-02-28
        jdbc.update("""
                insert into calc_config_versions (module, version, config, notes, effective_from)
                values ('telemetry_aggregation', 9001, '{}'::jsonb, 'AggregationTest: broken', '2001-03-01')""");

        assertThrows(RuntimeException.class, () -> aggregation.runOnce());
        assertEquals(0, featureRows(zoneA));
        Map<String, Object> state = jdbc.queryForMap("select * from aggregation_state where id = 1");
        assertNull(state.get("last_hour_end"));
        assertNull(state.get("last_received_at"));
    }

    @Test
    void featureBeforeAnyPass_notWrittenForOpenPeriods() {
        UUID dev = soilProbe("AGG-OPEN");
        attach(dev, zoneA, DAY_START, null);
        series(dev, DAY_START, DAY_END, i -> 100.0, RECEIVED);

        aggregation.runOnce(Instant.parse("2026-03-01T10:20:00Z"));   // 17:20 local: the day is still open

        assertNull(feature(zoneA, "soil_moisture_mm", "day", DAY_START));
        assertNotNull(feature(zoneA, "soil_moisture_mm", "hour", Instant.parse("2026-03-01T09:00:00Z")));
        assertNull(feature(zoneA, "soil_moisture_mm", "hour", Instant.parse("2026-03-01T10:00:00Z")));
        assertEquals(OffsetDateTime.parse("2026-03-01T10:00:00Z").toInstant(), ((Timestamp) jdbc.queryForMap(
                "select * from aggregation_state where id = 1").get("last_hour_end")).toInstant());
    }

    // ------------------------------------------------------------------ fix wave: battery interval, tenancy,
    // back-dated attachments, chunked catch-up

    /**
     * Battery is reported hourly while the soil probe samples every 900 s: the channel's own interval_s (3600) sets
     * the expected count, so the simulator's hourly battery readings make measured hour and day features.
     */
    @Test
    void simulatedHourlyBattery_isMeasured() {
        UUID dev = soilProbe("AGG-BATT");
        attach(dev, zoneA, DAY_START, null);
        List<SimReading> sim = Simulation.run(ScenarioLoader.load("sim/scenarios/normal_week.yaml"));
        List<SimReading> battery = sim.stream().filter(r -> r.deviceSerial().equals("SIM-SP-CORN-01")
                && r.channel().equals("battery_v") && !r.ts().isBefore(DAY_START) && r.ts().isBefore(DAY_END)).toList();
        assertEquals(24, battery.size());
        battery.forEach(r -> reading(dev, "battery_v", r.ts(), r.value(), RECEIVED));

        aggregation.runOnce(NOW);

        Map<String, Object> hour = feature(zoneA, "battery_v", "hour", DAY_START);
        assertEquals("measured", hour.get("quality"));
        assertEquals(1.0, d(hour.get("expected_count")));
        assertEquals(1, hour.get("sample_count"));
        Map<String, Object> day = feature(zoneA, "battery_v", "day", DAY_START);
        assertEquals("measured", day.get("quality"));
        assertEquals(24.0, d(day.get("expected_count")));
        assertEquals(1.0, d(day.get("completeness")));
        assertNotNull(day.get("min_value"));
        // channels without interval_s keep the type's interval
        assertEquals(96.0, d(feature(zoneA, "soil_moisture_mm", "day", DAY_START).get("expected_count")));
    }

    /** A current feature of another farm with the same subject id is neither found nor demoted. */
    @Test
    void currentFeatureLookup_isScopedByFarm() {
        Organization org = new Organization(); org.setName("T2"); orgs.insert(org);
        Farm other = new Farm(); other.setOrganizationId(org.getId()); other.setCode("F2"); other.setName("F2");
        other.setTimezone("Asia/Jakarta"); farms.insert(other);
        long foreign = jdbc.queryForObject("""
                insert into telemetry_features (farm_id, subject_type, subject_id, channel, period_type, period_start,
                    period_end, quality, mean_value, sample_count)
                values (?, 'zone', ?, 'soil_moisture_mm', 'hour', ?, ?, 'measured', 999, 4) returning id""", Long.class,
                other.getId(), zoneA, ts(DAY_START), ts(DAY_START.plusSeconds(3600)));
        UUID dev = soilProbe("AGG-TENANT");
        attach(dev, zoneA, DAY_START, null);
        series(dev, DAY_START, DAY_END, i -> 100.0, RECEIVED);

        aggregation.runOnce(NOW);

        assertEquals(Boolean.TRUE, jdbc.queryForObject("select is_current from telemetry_features where id = ?",
                Boolean.class, foreign));
        Map<String, Object> own = jdbc.queryForMap("""
                select * from telemetry_features where farm_id = ? and subject_id = ? and channel = 'soil_moisture_mm'
                and period_type = 'hour' and period_start = ? and is_current""", farm.getId(), zoneA, ts(DAY_START));
        assertEquals(1, own.get("revision"));
        assertEquals(100.0, d(own.get("mean_value")));
    }

    private UUID line(String code) {
        return jdbc.queryForObject("""
                insert into irrigation_lines (farm_id, code, name, flow_rate_l_min) values (?, ?, ?, 100) returning id""",
                UUID.class, farm.getId(), code, code);
    }

    private Map<String, Object> lineFeature(UUID line, String periodType, Instant start) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select * from telemetry_features where farm_id = ? and subject_type = 'irrigation_line'
                and subject_id = ? and channel = 'soil_moisture_mm' and period_type = ? and period_start = ?
                and is_current""", farm.getId(), line, periodType, ts(start));
        assertTrue(rows.size() <= 1);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Recent hours are summarised ahead of the watermark, so a move during a backlog must recompute them too. */
    @Test
    void move_duringBacklog_recomputesRecentHoursAlreadySummarised() throws Exception {
        UUID lineA = line("LA"), lineB = line("LB");
        UUID dev = soilProbe("AGG-MOVE-BACKLOG");
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'irrigation_line', ?, tstzrange(?, null))""", farm.getId(), dev, lineA,
                ts(DAY_END.minus(Duration.ofDays(30))));
        Instant moved = DAY_END.minusSeconds(3 * 3600);
        series(dev, moved, DAY_END, i -> 100.0, RECEIVED);
        aggregation.runOnce(NOW, Duration.ZERO);
        assertEquals("measured", lineFeature(lineA, "hour", moved).get("quality"));

        deviceService.attach(farm.getId(), dev,
                new AttachRequest("irrigation_line", lineB, null, moved.atOffset(ZoneOffset.UTC)));
        aggregation.runOnce(NOW, Duration.ofMinutes(5));

        assertEquals("missing", lineFeature(lineA, "hour", moved).get("quality"),
                "the old place must not keep the moved sensor's readings");
        assertEquals("measured", lineFeature(lineB, "hour", moved).get("quality"));
    }

    /**
     * Readings first, a pass, then the device is moved with a start in the already aggregated past: the move records
     * re-aggregation requests for the old and the new subject, and the next pass moves the readings' contribution.
     */
    @Test
    void backDatedMove_reaggregatesOldAndNewSubject() throws Exception {
        UUID lineA = line("LA"), lineB = line("LB");
        UUID dev = soilProbe("AGG-BACKDATE");
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'irrigation_line', ?, tstzrange(?, null))""", farm.getId(), dev, lineA, ts(DAY_START));
        series(dev, DAY_START, DAY_END, i -> 100.0, RECEIVED);
        aggregation.runOnce(NOW);
        assertEquals(96, lineFeature(lineA, "day", DAY_START).get("sample_count"));
        assertNull(lineFeature(lineB, "day", DAY_START));

        Instant noonLocal = Instant.parse("2026-03-01T05:00:00Z");   // 12:00 Asia/Jakarta
        deviceService.attach(farm.getId(), dev,
                new AttachRequest("irrigation_line", lineB, null, noonLocal.atOffset(ZoneOffset.UTC)));
        List<Map<String, Object>> requests = jdbc.queryForList(
                "select * from aggregation_requests where farm_id = ? order by subject_id", farm.getId());
        assertEquals(Set.of(lineA, lineB), Set.of(requests.get(0).get("subject_id"), requests.get(1).get("subject_id")));
        assertEquals(2, requests.size());
        requests.forEach(r -> {
            assertEquals(noonLocal, ((Timestamp) r.get("from_ts")).toInstant());
            assertEquals(DAY_END, ((Timestamp) r.get("to_ts")).toInstant());
        });

        aggregation.runOnce(NOW);

        Map<String, Object> dayA = lineFeature(lineA, "day", DAY_START);
        assertEquals(2, dayA.get("revision"));
        assertEquals(48, dayA.get("sample_count"));
        assertEquals(48.0, d(dayA.get("expected_count")));
        assertEquals("measured", dayA.get("quality"));
        Map<String, Object> dayB = lineFeature(lineB, "day", DAY_START);
        assertEquals(1, dayB.get("revision"));
        assertEquals(48, dayB.get("sample_count"));
        assertEquals("measured", dayB.get("quality"));
        // the hour after the move: no device on A any more (missing, empty device list), B has the readings
        Map<String, Object> hourA = lineFeature(lineA, "hour", noonLocal);
        assertEquals(2, hourA.get("revision"));
        assertEquals("missing", hourA.get("quality"));
        assertEquals(0, hourA.get("sample_count"));
        assertNull(hourA.get("mean_value"));
        assertEquals(0, ((Object[]) ((java.sql.Array) hourA.get("device_ids")).getArray()).length);
        Map<String, Object> hourB = lineFeature(lineB, "hour", noonLocal);
        assertEquals(100.0, d(hourB.get("mean_value")));
        assertEquals("measured", hourB.get("quality"));
        // the hour before the move is untouched
        assertEquals(1, lineFeature(lineA, "hour", noonLocal.minusSeconds(3600)).get("revision"));
        assertEquals(0, jdbc.queryForObject("select count(*) from aggregation_requests where farm_id = ?",
                Integer.class, farm.getId()));
        // nothing left to do: a further pass writes nothing for these lines
        int before = jdbc.queryForObject("select count(*) from telemetry_features where subject_id in (?, ?)",
                Integer.class, lineA, lineB);
        aggregation.runOnce(NOW);
        assertEquals(before, jdbc.queryForObject("select count(*) from telemetry_features where subject_id in (?, ?)",
                Integer.class, lineA, lineB));
    }

    /** An attachment starting at or after last_hour_end needs no re-aggregation request. */
    @Test
    void forwardMove_recordsNoRequest() {
        UUID lineA = line("LA"), lineB = line("LB");
        UUID dev = soilProbe("AGG-FWD");
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'irrigation_line', ?, tstzrange(?, null))""", farm.getId(), dev, lineA, ts(DAY_START));
        aggregation.runOnce(NOW);
        deviceService.attach(farm.getId(), dev, new AttachRequest("irrigation_line", lineB, null,
                DAY_END.atOffset(ZoneOffset.UTC)));
        assertEquals(0, jdbc.queryForObject("select count(*) from aggregation_requests where farm_id = ?",
                Integer.class, farm.getId()));
    }

    static final Instant CATCHUP_FROM = Instant.parse("2026-02-20T00:00:00Z");
    static final Instant CATCHUP_NOW = Instant.parse("2026-03-01T00:00:00Z");   // 216 hours = 3 chunks of 72

    @Test
    void catchUp_isChunked_andReachesNow() {
        UUID dev = soilProbe("AGG-CATCHUP");
        attach(dev, zoneA, CATCHUP_FROM, null);
        series(dev, CATCHUP_FROM, CATCHUP_FROM.plusSeconds(3600), i -> 100.0, RECEIVED);
        jdbc.update("update aggregation_state set last_hour_end = ? where id = 1", ts(CATCHUP_FROM));

        // a zero time budget stops after the first chunk: 72 hours. The late-data pass runs first in every run and
        // has no already aggregated period to recompute here, so the received watermark moves to M at once.
        aggregation.runOnce(CATCHUP_NOW, Duration.ZERO);
        Map<String, Object> state = jdbc.queryForMap("select * from aggregation_state where id = 1");
        assertEquals(CATCHUP_FROM.plus(AggregationService.MAX_CHUNK), ((Timestamp) state.get("last_hour_end")).toInstant());
        assertEquals(RECEIVED, ((Timestamp) state.get("last_received_at")).toInstant());
        assertNotNull(feature(zoneA, "soil_moisture_mm", "hour", CATCHUP_FROM));
        assertNull(feature(zoneA, "soil_moisture_mm", "hour", CATCHUP_FROM.plus(AggregationService.MAX_CHUNK)));

        aggregation.runOnce(CATCHUP_NOW);
        state = jdbc.queryForMap("select * from aggregation_state where id = 1");
        assertEquals(CATCHUP_NOW, ((Timestamp) state.get("last_hour_end")).toInstant());
        assertEquals(RECEIVED, ((Timestamp) state.get("last_received_at")).toInstant());
        assertNotNull(feature(zoneA, "soil_moisture_mm", "hour", CATCHUP_NOW.minusSeconds(3600)));
        assertEquals("measured", feature(zoneA, "soil_moisture_mm", "hour", CATCHUP_FROM).get("quality"));
    }

    // ------------------------------------------------------------------ late data while catching up

    private Map<String, Object> state() {
        return jdbc.queryForMap("select * from aggregation_state where id = 1");
    }

    private static Instant instantOf(Object ts) {
        return ts == null ? null : ((Timestamp) ts).toInstant();
    }

    /**
     * Day D is closed and aggregated as missing; the readings for D arrive later while aggregation is behind by more
     * than one chunk. The up-front late-data pass fixes D on the next run, without first catching up to now.
     */
    @Test
    void lateReadings_forAlreadyClosedPeriod_areFixedNextRun_evenWhileCatchingUp() {
        UUID dev = soilProbe("AGG-LATE-BEHIND");
        attach(dev, zoneA, DAY_START, null);
        aggregation.runOnce(NOW);
        assertEquals("missing", feature(zoneA, "soil_moisture_mm", "day", DAY_START).get("quality"));
        assertEquals(DAY_END, instantOf(state().get("last_hour_end")));
        finishJobs(zoneA);   // so the queue's pending-dedupe cannot hide the revision's enqueue

        Instant lateReceived = DAY_END.plus(Duration.ofDays(5));
        series(dev, DAY_START, DAY_END, i -> 100.0, lateReceived);
        Instant later = DAY_END.plus(Duration.ofDays(10));   // 240 h behind: more than one 72 h chunk
        aggregation.runOnce(later, Duration.ZERO);           // budget for one chunk only

        Map<String, Object> st = state();
        assertEquals(DAY_END.plus(AggregationService.MAX_CHUNK), instantOf(st.get("last_hour_end")));   // not caught up
        Map<String, Object> day = feature(zoneA, "soil_moisture_mm", "day", DAY_START);
        assertEquals(2, day.get("revision"));
        assertEquals("measured", day.get("quality"));
        assertEquals(96, day.get("sample_count"));
        Map<String, Object> hour = feature(zoneA, "soil_moisture_mm", "hour", DAY_START);
        assertEquals(2, hour.get("revision"));
        assertEquals("measured", hour.get("quality"));
        assertEquals(lateReceived, instantOf(st.get("last_received_at")));
        // the measured revision of D enqueued a late_data job for D (the chunk's new days enqueue their own)
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from calc_jobs where module_key = 'test_soil_consumer' and subject_id = ? and status = 'pending' and reason = 'late_data'
                and period_date = '2026-03-01'""", Integer.class, zoneA));
    }

    /**
     * last_hour_end null: nothing is aggregated yet, so there is no late recompute (no scan from the epoch); the
     * chunks read raw readings, and the received watermark moves to M even though catch-up is not finished.
     */
    @Test
    void firstRun_withNullWatermark_doesNotScanFromEpoch_inOneTransaction() {
        UUID dev = soilProbe("AGG-FIRST");
        attach(dev, zoneA, CATCHUP_FROM, null);
        series(dev, CATCHUP_FROM, CATCHUP_FROM.plusSeconds(3600), i -> 100.0, RECEIVED);

        int featuresBefore = jdbc.queryForObject("select count(*) from telemetry_features", Integer.class);
        int written = aggregation.runOnce(CATCHUP_NOW, Duration.ZERO);   // one chunk

        Map<String, Object> st = state();
        Instant hourEnd = instantOf(st.get("last_hour_end"));
        assertTrue(hourEnd.isBefore(CATCHUP_NOW), "still catching up");
        assertEquals(RECEIVED, instantOf(st.get("last_received_at")));
        // every row written is a first revision of a period inside the one chunk: no late recompute happened
        assertEquals(written, jdbc.queryForObject("select count(*) from telemetry_features", Integer.class)
                - featuresBefore);
        assertEquals(0, jdbc.queryForObject("select count(*) from telemetry_features where subject_id = ? "
                + "and revision > 1", Integer.class, zoneA));
        // past the chunk, only the recent days (summarised first, see below) exist
        Instant recent = CATCHUP_NOW.minus(AggregationService.MAX_CHUNK).minus(Duration.ofDays(1));
        assertEquals(0, jdbc.queryForObject("select count(*) from telemetry_features where subject_id = ? and "
                + "period_end > ? and period_end < ?", Integer.class, zoneA, ts(hourEnd), ts(recent)));
        assertEquals("measured", feature(zoneA, "soil_moisture_mm", "hour", CATCHUP_FROM).get("quality"));
    }

    /** A long backlog (fresh farm, long outage) must not leave today's charts empty until it has caught up. */
    @Test
    void backlog_summarisesRecentDaysFirst() {
        UUID dev = soilProbe("AGG-RECENT");
        attach(dev, zoneA, DAY_END.minus(Duration.ofDays(30)), null);
        Instant lastHour = DAY_END.minusSeconds(3600);
        series(dev, lastHour, DAY_END, i -> 100.0, RECEIVED);

        aggregation.runOnce(NOW, Duration.ZERO);

        assertEquals("measured", feature(zoneA, "soil_moisture_mm", "hour", lastHour).get("quality"));
        assertNotNull(feature(zoneA, "soil_moisture_mm", "day", DAY_START), "yesterday's day point too");
        assertNull(feature(zoneA, "soil_moisture_mm", "hour", DAY_END.minus(Duration.ofDays(10))),
                "the middle of the backlog still waits its turn");
        assertTrue(instantOf(state().get("last_hour_end")).isBefore(DAY_END.minus(Duration.ofDays(20))),
                "the watermark only moves with the oldest-first chunks");

        aggregation.runOnce(NOW, Duration.ofMinutes(5));

        assertNotNull(feature(zoneA, "soil_moisture_mm", "hour", DAY_END.minus(Duration.ofDays(10))));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from telemetry_features where subject_id = ? and revision > 1", Integer.class, zoneA),
                "catching up over the recent days rewrites nothing");
    }

    static final Instant LATE_BASE = Instant.parse("2026-03-01T17:06:00Z");

    private int soilFeatures(String periodType) {
        return jdbc.queryForObject("""
                select count(*) from telemetry_features where subject_id = ? and channel = 'soil_moisture_mm'
                and period_type = ? and is_current""", Integer.class, zoneA, periodType);
    }

    /** 30 local days (720 hours) before DAY_END, one late reading per hour, received one minute apart from LATE_BASE. */
    private Instant lateMonth(String serial) {
        Instant from = DAY_END.minus(Duration.ofDays(30));
        UUID dev = soilProbe(serial);
        attach(dev, zoneA, from, null);
        for (int i = 0; i < 720; i++) {
            reading(dev, "soil_moisture_mm", from.plus(Duration.ofHours(i)), 100.0, LATE_BASE.plus(Duration.ofMinutes(i)));
        }
        return LATE_BASE.plus(Duration.ofMinutes(719));   // M
    }

    /**
     * The upgrade path: last_hour_end set, last_received_at null, all history to scan. A tiny budget makes partial
     * progress and commits the watermark at a slice boundary (never past unprocessed readings); repeated runs
     * converge to every target done and the watermark at M.
     */
    @Test
    void lateData_nullWatermark_withAggregatedHistory_advancesBySlices_andConverges() {
        Instant m = lateMonth("AGG-LATE-NULLW");
        jdbc.update("update aggregation_state set last_hour_end = ?, last_received_at = null where id = 1", ts(DAY_END));
        aggregation.lateSliceForTest(100);

        aggregation.runOnce(NOW, Duration.ZERO);   // one slice: readings 0..99

        Instant w = instantOf(state().get("last_received_at"));
        assertNotNull(w);
        // next start = w - OVERLAP = received_at of reading 99: readings 0..99 are done for good
        assertEquals(LATE_BASE.plus(Duration.ofMinutes(99)), w.minus(AggregationService.OVERLAP));
        assertFalse(w.minus(AggregationService.OVERLAP).isAfter(m.minus(AggregationService.OVERLAP)));
        assertEquals(100, soilFeatures("hour"));

        for (int run = 0; run < 20 && !m.equals(instantOf(state().get("last_received_at"))); run++) {
            aggregation.runOnce(NOW, Duration.ZERO);
        }
        assertEquals(m, instantOf(state().get("last_received_at")));
        assertEquals(720, soilFeatures("hour"));
        assertEquals(30, soilFeatures("day"));
    }

    /**
     * Late work larger than one run's budget converges over several runs, and no run redoes a completed slice: each
     * run reads only readings no earlier run completed.
     */
    @Test
    void lateData_largerThanOneRunsBudget_convergesWithoutRedoingSlices() {
        Instant m = lateMonth("AGG-LATE-LIVE");
        jdbc.update("update aggregation_state set last_hour_end = ?, last_received_at = ? where id = 1",
                ts(DAY_END), ts(RECEIVED));
        aggregation.lateSliceForTest(100);
        long scanned = aggregation.lateReadingsScanned();

        int runs = 0;
        while (!m.equals(instantOf(state().get("last_received_at"))) && runs < 20) {
            int before = soilFeatures("hour");
            aggregation.runOnce(NOW, Duration.ZERO);
            runs++;
            assertTrue(soilFeatures("hour") > before, "run " + runs + " made progress");
        }

        assertEquals(8, runs);   // slices end at readings 99, 199, ..., 699; run 8 reads 700..719
        assertEquals(720, aggregation.lateReadingsScanned() - scanned);
        assertEquals(720, soilFeatures("hour"));
        assertEquals(30, soilFeatures("day"));
    }

    /**
     * One ingest batch (a single received_at) larger than a slice is never split: the slice extends to the whole tie
     * group, so even a zero budget finishes it in one run (a split group would restart from scratch every run). The
     * walk is done, but a slice boundary passed M first, so the watermark ends at M + OVERLAP: the next run starts at M
     * and reads nothing.
     */
    @Test
    void lateData_ingestBatchLargerThanASlice_isNeverSplit() {
        Instant from = DAY_END.minus(Duration.ofDays(30));
        UUID dev = soilProbe("AGG-LATE-TIE");
        attach(dev, zoneA, from, null);
        jdbc.update("update aggregation_state set last_hour_end = ?, last_received_at = ? where id = 1",
                ts(DAY_END), ts(RECEIVED));   // caught up at NOW, nothing aggregated yet for zoneA
        Instant lateReceived = Instant.parse("2026-03-01T17:08:00Z");
        for (Instant t = from; t.isBefore(DAY_END); t = t.plusSeconds(3600)) {
            reading(dev, "soil_moisture_mm", t, 100.0, lateReceived);
        }
        aggregation.lateSliceForTest(100);
        long scanned = aggregation.lateReadingsScanned();

        aggregation.runOnce(NOW, Duration.ZERO);

        assertEquals(720, aggregation.lateReadingsScanned() - scanned);
        assertEquals(720, soilFeatures("hour"));
        assertEquals(30, soilFeatures("day"));
        assertEquals(lateReceived.plus(AggregationService.OVERLAP), instantOf(state().get("last_received_at")));
        scanned = aggregation.lateReadingsScanned();
        aggregation.runOnce(NOW);
        assertEquals(scanned, aggregation.lateReadingsScanned());
    }

    /** Late readings for periods after last_hour_end are left to the chunks (which read all raw readings). */
    @Test
    void lateReadings_afterLastHourEnd_areLeftToChunks() {
        UUID dev = soilProbe("AGG-LATE-AFTER");
        attach(dev, zoneA, DAY_START, null);
        Instant lastHourEnd = DAY_START.plus(Duration.ofHours(12));
        jdbc.update("update aggregation_state set last_hour_end = ?, last_received_at = ? where id = 1",
                ts(lastHourEnd), ts(RECEIVED));
        Instant late = Instant.parse("2026-03-01T17:08:00Z");
        reading(dev, "soil_moisture_mm", DAY_START.plus(Duration.ofHours(2)), 100.0, late);
        reading(dev, "soil_moisture_mm", DAY_START.plus(Duration.ofHours(14)), 100.0, late);

        aggregation.lateData(NOW, System.nanoTime() + Duration.ofMinutes(1).toNanos(), new int[1]);

        assertNotNull(feature(zoneA, "soil_moisture_mm", "hour", DAY_START.plus(Duration.ofHours(2))));
        assertNull(feature(zoneA, "soil_moisture_mm", "hour", DAY_START.plus(Duration.ofHours(14))));
        assertNull(feature(zoneA, "soil_moisture_mm", "day", DAY_START));   // ends after last_hour_end
        assertEquals(late, instantOf(state().get("last_received_at")));
        assertEquals(lastHourEnd, instantOf(state().get("last_hour_end")));
    }

    /**
     * Late slice 1 commits; slice 2 hits a broken config (local 2001-02-25) and fails. The run does not throw: slice 1's
     * features and watermark stay committed and the chunks still advance last_hour_end. {@link #cleanUp()} removes
     * the committed fixtures.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void lateSliceFailure_keepsEarlierSlices_andChunksStillRun() {
        UUID dev = soilProbe("AGG-LATE-POISON");
        attach(dev, zoneA, Instant.parse("2001-02-24T17:00:00Z"), null);   // local 2001-02-25 00:00
        String good = jdbc.queryForObject("""
                select config::text from calc_config_versions where module = 'telemetry_aggregation'
                order by effective_from desc, version desc limit 1""", String.class);
        jdbc.update("""
                insert into calc_config_versions (module, version, config, notes, effective_from)
                values ('telemetry_aggregation', 9004, '{}'::jsonb, 'AggregationTest: broken late slice', '2001-02-25')""");
        jdbc.update("""
                insert into calc_config_versions (module, version, config, notes, effective_from)
                values ('telemetry_aggregation', 9005, ?::jsonb, 'AggregationTest: good again', '2001-02-26')""", good);
        Instant okHour = Instant.parse("2001-02-26T03:00:00Z"), badHour = Instant.parse("2001-02-25T03:00:00Z");
        Instant r1 = Instant.parse("2001-02-28T10:00:00Z");
        reading(dev, "soil_moisture_mm", okHour, 100.0, r1);                         // slice 1
        reading(dev, "soil_moisture_mm", badHour, 100.0, r1.plusSeconds(60));       // slice 2: broken config
        jdbc.update("update aggregation_state set last_hour_end = ?, last_received_at = ? where id = 1",
                ts(Instant.parse("2001-02-28T00:00:00Z")), ts(Instant.parse("2001-02-28T09:00:00Z")));
        aggregation.lateSliceForTest(1);

        Instant now = Instant.parse("2001-02-28T12:00:00Z");
        assertDoesNotThrow(() -> aggregation.runOnce(now));

        Map<String, Object> st = state();
        assertEquals(now, instantOf(st.get("last_hour_end")));   // chunks ran
        assertEquals(r1.plus(AggregationService.OVERLAP), instantOf(st.get("last_received_at")));
        assertEquals(1, feature(zoneA, "soil_moisture_mm", "hour", okHour).get("sample_count"));   // slice 1 kept
        assertNull(feature(zoneA, "soil_moisture_mm", "hour", badHour));
    }

    /**
     * Each chunk commits on its own: a failure in chunk 2 (a broken config effective on a local date inside it)
     * leaves chunk 1's features and last_hour_end committed. {@link #cleanUp()} removes the
     * committed fixtures.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void catchUp_failureInChunk2_keepsChunk1Committed() {
        Instant from = Instant.parse("2001-02-20T00:00:00Z"), now = Instant.parse("2001-03-01T00:00:00Z");
        Instant received = Instant.parse("2001-03-01T17:05:00Z");
        UUID dev = soilProbe("AGG-CHUNK");
        attach(dev, zoneA, from, null);
        series(dev, from, from.plusSeconds(3600), i -> 100.0, received);
        jdbc.update("update aggregation_state set last_hour_end = ? where id = 1", ts(from));
        jdbc.update("""
                insert into calc_config_versions (module, version, config, notes, effective_from)
                values ('telemetry_aggregation', 9002, '{}'::jsonb, 'AggregationTest: broken in chunk 2', '2001-02-24')""");

        assertThrows(RuntimeException.class, () -> aggregation.runOnce(now));
        Instant chunk1End = from.plus(AggregationService.MAX_CHUNK);
        Map<String, Object> state = jdbc.queryForMap("select * from aggregation_state where id = 1");
        assertEquals(chunk1End, ((Timestamp) state.get("last_hour_end")).toInstant());
        // committed by the late-data pass before the chunks (nothing to recompute, so it moved to M)
        assertEquals(received, ((Timestamp) state.get("last_received_at")).toInstant());
        assertEquals("measured", feature(zoneA, "soil_moisture_mm", "hour", from).get("quality"));
        assertNotNull(feature(zoneA, "soil_moisture_mm", "hour", chunk1End.minusSeconds(3600)));
        assertNull(feature(zoneA, "soil_moisture_mm", "hour", chunk1End));
    }

    @Test
    void brokenTimezone_skipsThatFarmOnly() {
        UUID goodDev = soilProbe("AGG-GOOD-TZ");
        attach(goodDev, zoneA, DAY_START, null);
        series(goodDev, DAY_START, DAY_END, i -> 100.0, RECEIVED);

        jdbc.execute("alter table farms disable trigger trg_farms_timezone");
        UUID badFarm = jdbc.queryForObject("""
                insert into farms (organization_id, code, name, timezone)
                values (?, 'BAD-TZ', 'Broken TZ', 'Asia/Jakata') returning id""",
                UUID.class, farm.getOrganizationId());
        UUID badZone = UUID.randomUUID();
        UUID version = jdbc.queryForObject("""
                select v.id from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = 'SOIL_PROBE' order by v.version desc limit 1""", UUID.class);
        UUID badDev = jdbc.queryForObject("""
                insert into devices (farm_id, device_type_version_id, serial, name, status, is_simulated, key_hash)
                values (?, ?, 'AGG-BAD-TZ', 'AGG-BAD-TZ', 'active', true, ?) returning id""",
                UUID.class, badFarm, version, DeviceKeys.hash(DeviceKeys.generate()));
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'zone', ?, tstzrange(?, null))""", badFarm, badDev, badZone, ts(DAY_START));
        jdbc.update("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, value, raw_value, unit, source, quality, received_at)
                values (?, ?, 'soil_moisture_mm', ?, 100.0, 100.0, 'mm', 'simulated', 'measured', ?)""",
                badFarm, badDev, ts(DAY_START.plusSeconds(900)), ts(RECEIVED));

        assertDoesNotThrow(() -> aggregation.runOnce(NOW));

        assertNotNull(feature(zoneA, "soil_moisture_mm", "hour", DAY_START));
        assertNotNull(feature(zoneA, "soil_moisture_mm", "day", DAY_START));
        Integer badCount = jdbc.queryForObject(
                "select count(*) from telemetry_features where farm_id = ?", Integer.class, badFarm);
        assertEquals(0, badCount);
    }
}
