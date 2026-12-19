package com.bumi.agropastura.iot.agg;

import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Organization;
import com.bumi.agropastura.iot.DeviceKeys;
import com.bumi.agropastura.mapper.DeviceMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.OrganizationMapper;
import com.bumi.agropastura.platform.ModuleDescriptor;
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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Aggregation passes against a farm in Asia/Jakarta (UTC+7). Local day 2026-03-01 is [2026-02-28T17:00Z,
 * 2026-03-01T17:00Z). Soil probes sample every 900 s (4 per hour, 96 per day). Each test rolls back, including the
 * aggregation_state watermark.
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
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired DeviceMapper devices;

    Farm farm;
    UUID zoneA = UUID.randomUUID();
    UUID zoneB = UUID.randomUUID();

    @BeforeEach
    void fixtures() {
        // start from a clean watermark regardless of what the scratch DB holds (rolled back afterwards)
        jdbc.update("update aggregation_state set last_received_at = null, last_hour_end = null where id = 1");
        Organization org = new Organization(); org.setName("T"); orgs.insert(org);
        farm = new Farm(); farm.setOrganizationId(org.getId()); farm.setCode("F"); farm.setName("F");
        farm.setTimezone("Asia/Jakarta"); farms.insert(farm);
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

    private static double d(Object numeric) {
        return ((BigDecimal) numeric).doubleValue();
    }

    @Test
    void hourAndDay_featuresWritten() {
        UUID dev = soilProbe("AGG-1");
        attach(dev, zoneA, DAY_START, null);
        series(dev, DAY_START, DAY_END, i -> 100.0 + i % 4, RECEIVED);   // each hour: 100, 101, 102, 103

        int written = aggregation.runOnce(NOW);

        // 24 hours x 3 soil-probe channels + 3 daily features
        assertEquals(75, written);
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
        assertEquals(0, lateJobs(zoneA));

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

        assertEquals(1, lateJobs(zoneA));
        Map<String, Object> job = jdbc.queryForMap("select * from calc_jobs where subject_id = ?", zoneA);
        assertEquals(CONSUMER, job.get("module_key"));
        assertEquals("zone", job.get("subject_type"));
        assertEquals(java.sql.Date.valueOf("2026-03-01"), job.get("period_date"));
        assertEquals(farm.getId(), job.get("farm_id"));
        assertEquals(lateReceived, ((Timestamp) jdbc.queryForMap("select * from aggregation_state where id = 1")
                .get("last_received_at")).toInstant());
    }

    private int lateJobs(UUID subject) {
        return jdbc.queryForObject("select count(*) from calc_jobs where subject_id = ? and reason = 'late_data'",
                Integer.class, subject);
    }

    @Test
    void unchangedRecompute_writesNothing() {
        UUID dev = soilProbe("AGG-SAME");
        attach(dev, zoneA, DAY_START, null);
        series(dev, DAY_START, DAY_END, i -> 100.0 + (i % 7) / 3.0, RECEIVED);   // non-terminating decimals
        assertEquals(75, aggregation.runOnce(NOW));

        assertEquals(0, aggregation.runOnce(NOW));
        // forget the watermark: every hour and day is recomputed, values are identical, nothing is written
        jdbc.update("update aggregation_state set last_received_at = null, last_hour_end = null where id = 1");
        assertEquals(0, aggregation.runOnce(NOW));
        // a late reading that is itself missing does not change any value
        reading(dev, "soil_moisture_mm", DAY_START.plusSeconds(60), null, Instant.parse("2026-03-01T18:00:00Z"));
        assertEquals(0, aggregation.runOnce(NOW));

        assertEquals(75, featureRows(zoneA));
        assertEquals(0, lateJobs(zoneA));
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
}
