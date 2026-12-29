package com.bumi.agropastura.iot;

import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DB-gated schema test for 003_iot.sql. One expected failure per method (a failed statement aborts the tx). */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class IotSchemaTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000001");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired DeviceTypeMapper types;
    @Autowired DeviceTypeVersionMapper typeVersions;
    @Autowired DeviceMapper devices;
    @Autowired DeviceAttachmentMapper attachments;
    @Autowired TelemetryReadingMapper readings;
    @Autowired TelemetryFeatureMapper features;
    @Autowired AggregationStateMapper aggState;
    @Autowired JdbcTemplate jdbc;

    private Device newDevice() {
        DeviceTypeVersion v = typeVersions.selectList(null).get(0);
        Device d = new Device();
        d.setFarmId(FARM); d.setDeviceTypeVersionId(v.getId());
        d.setSerial("T-" + UUID.randomUUID()); d.setName("t"); d.setStatus("active");
        d.setIsSimulated(true); d.setKeyHash("hash");
        devices.insert(d);
        return d;
    }

    private DeviceAttachment attach(Device d, String range) {
        DeviceAttachment a = new DeviceAttachment();
        a.setFarmId(FARM); a.setDeviceId(d.getId()); a.setTargetType("zone"); a.setTargetId(ZONE);
        a.setValidDuring(range);
        attachments.insert(a);
        return a;
    }

    private TelemetryReading reading(Device d, String channel, OffsetDateTime ts, int seq, BigDecimal value, String quality) {
        TelemetryReading r = new TelemetryReading();
        r.setFarmId(FARM); r.setDeviceId(d.getId()); r.setChannel(channel); r.setTs(ts); r.setSeq(seq);
        r.setValue(value); r.setSource("simulated"); r.setQuality(quality);
        return r;
    }

    @Test
    void attachmentsCannotOverlapPerDevice_nonOverlappingOk() {
        Device d = newDevice();
        attach(d, "[2026-03-01 00:00:00+00,2026-03-02 00:00:00+00)");
        DeviceAttachment open = attach(d, "[2026-03-02 00:00:00+00,)");
        assertTrue(attachments.selectById(open.getId()).getValidDuring().contains("2026-03-02"));
    }

    @Test
    void attachmentsCannotOverlapPerDevice_overlapRejected() {
        Device d = newDevice();
        attach(d, "[2026-03-01 00:00:00+00,2026-03-03 00:00:00+00)");
        assertThrows(DataAccessException.class,
                () -> attach(d, "[2026-03-02 00:00:00+00,2026-03-04 00:00:00+00)"));
    }

    @Test
    void readings_valueNullIffMissing() {
        Device d = newDevice();
        OffsetDateTime ts = OffsetDateTime.of(2026, 3, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        TelemetryReading ok = reading(d, "temp_c", ts, 0, null, "missing");
        readings.insert(ok);
        assertNotNull(ok.getId());
        assertThrows(DataAccessException.class,
                () -> readings.insert(reading(d, "temp_c", ts.plusMinutes(5), 0, null, "measured")));
    }

    @Test
    void readings_appendOnly_updateRejected() {
        Device d = newDevice();
        TelemetryReading r = reading(d, "temp_c", OffsetDateTime.of(2026, 3, 1, 0, 0, 0, 0, ZoneOffset.UTC), 0,
                new BigDecimal("25.5"), "measured");
        readings.insert(r);
        assertEquals(0, new BigDecimal("25.5").compareTo(readings.selectById(r.getId()).getValue()));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update telemetry_readings set value = 1 where id = ?", r.getId()));
    }

    @Test
    void readings_uniqueOnDeviceChannelTsSeq() {
        Device d = newDevice();
        OffsetDateTime ts = OffsetDateTime.of(2026, 3, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        readings.insert(reading(d, "temp_c", ts, 0, new BigDecimal("1"), "measured"));
        readings.insert(reading(d, "temp_c", ts, 1, new BigDecimal("1"), "measured")); // different seq ok
        assertThrows(DataAccessException.class,
                () -> readings.insert(reading(d, "temp_c", ts, 0, new BigDecimal("2"), "measured")));
    }

    private TelemetryFeature feature(int revision, boolean current) {
        TelemetryFeature f = new TelemetryFeature();
        f.setFarmId(FARM); f.setSubjectType("zone"); f.setSubjectId(ZONE); f.setChannel("temp_c");
        f.setPeriodType("hour");
        f.setPeriodStart(OffsetDateTime.of(2026, 3, 1, 0, 0, 0, 0, ZoneOffset.UTC));
        f.setPeriodEnd(OffsetDateTime.of(2026, 3, 1, 1, 0, 0, 0, ZoneOffset.UTC));
        f.setRevision(revision); f.setIsCurrent(current);
        f.setMeanValue(new BigDecimal("25.0")); f.setSampleCount(12); f.setQuality("measured");
        f.setDeviceIds(List.of(UUID.randomUUID(), UUID.randomUUID()));
        return f;
    }

    @Test
    void features_roundTripUuidArray_andDemotionAllowed() {
        TelemetryFeature f = feature(1, true);
        features.insert(f);
        TelemetryFeature back = features.selectById(f.getId());
        assertEquals(f.getDeviceIds(), back.getDeviceIds());
        assertEquals(1, jdbc.update("update telemetry_features set is_current = false where id = ?", f.getId()));
        features.insert(feature(2, true)); // partial unique frees up after demotion
    }

    @Test
    void features_onlyCurrentFlagMayChange_valueUpdateRejected() {
        TelemetryFeature f = feature(1, true);
        features.insert(f);
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update telemetry_features set mean_value = 99 where id = ?", f.getId()));
    }

    @Test
    void features_promotionRejected() {
        TelemetryFeature f = feature(1, false);
        features.insert(f);
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update telemetry_features set is_current = true where id = ?", f.getId()));
    }

    @Test
    void features_deleteRejected() {
        TelemetryFeature f = feature(1, true);
        features.insert(f);
        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from telemetry_features where id = ?", f.getId()));
    }

    @Test
    void features_secondCurrentRevisionRejected() {
        features.insert(feature(1, true));
        assertThrows(DataAccessException.class, () -> features.insert(feature(2, true)));
    }

    @Test
    void deviceTypeSeeds_present() {
        assertEquals(19, types.selectCount(null));
        DeviceType ws = types.selectList(null).stream().filter(t -> t.getCode().equals("WEATHER_STATION")).findFirst().orElseThrow();
        DeviceTypeVersion v = typeVersions.selectList(null).stream()
                .filter(x -> x.getDeviceTypeId().equals(ws.getId())).findFirst().orElseThrow();
        Map<String, Object> temp = v.getChannels().stream().filter(c -> "temp_c".equals(c.get("channel"))).findFirst().orElseThrow();
        assertEquals("°C", temp.get("unit"));
        assertEquals(300, v.getSampleIntervalS());
        assertEquals(30, v.getStaleAfterMin());
        assertEquals(5, v.getChannels().size());
    }

    @Test
    void aggregationState_singleRow_andConfigSeed() {
        assertNotNull(aggState.selectById(1));
        assertThrows(DataAccessException.class, () -> jdbc.update("insert into aggregation_state (id) values (2)"));
    }

    @Test
    void aggregationConfig_resolvesForAnyDate() {
        Integer n = jdbc.queryForObject("""
                select count(*) from calc_config_versions
                where module = 'telemetry_aggregation' and version = 1 and effective_from = '1970-01-01'
                  and config->>'max_batch' = '1000'""", Integer.class);
        assertEquals(1, n);
    }

    @Test
    void batteryChannel_hasHourlyInterval_onEveryType() {
        List<Map<String, Object>> battery = typeVersions.selectList(null).stream()
                .flatMap(v -> v.getChannels().stream()).filter(c -> "battery_v".equals(c.get("channel"))).toList();
        assertEquals(20, battery.size());
        // the simulator sends battery at this interval: seed and generator must agree
        battery.forEach(c -> assertEquals(com.bumi.agropastura.simulator.generators.GenContext.BATTERY_INTERVAL_S,
                ((Number) c.get("interval_s")).intValue()));
    }

    /**
     * The backend is the sole writer of devices and attachments: users hold select policies only. Since 082 the
     * write policies belong to the backend role bumi_api.
     */
    @Test
    void devicesAndAttachments_haveNoUserWritePolicies() {
        List<Map<String, Object>> policies = jdbc.queryForList("""
                select tablename, cmd from pg_policies
                where schemaname = 'public' and tablename in ('devices', 'device_attachments')
                  and roles <> array['bumi_api']::name[]""");
        assertEquals(2, policies.size(), policies.toString());
        policies.forEach(p -> assertEquals("SELECT", p.get("cmd"), p.toString()));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from unnest(array['devices', 'device_attachments']) t(name),
                     unnest(array['insert', 'update', 'delete']) p(priv)
                where has_table_privilege('authenticated', 'public.' || t.name, p.priv)""", Integer.class));
    }

    @Test
    void currentFeatureIndex_isScopedByFarm() {
        String def = jdbc.queryForObject("select indexdef from pg_indexes where indexname = 'uq_telemetry_features_current'",
                String.class);
        assertTrue(def.contains("(farm_id, subject_type, subject_id, channel, period_type, period_start)"), def);
    }

    @Test
    void aggregationRequests_backendOnly() {
        assertEquals(Boolean.TRUE, jdbc.queryForObject(
                "select relrowsecurity from pg_class where relname = 'aggregation_requests'", Boolean.class));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from pg_policies
                where tablename = 'aggregation_requests' and roles <> array['bumi_api']::name[]""", Integer.class));
    }

    @Autowired org.apache.ibatis.session.SqlSessionFactory sqlSessionFactory;

    /** UuidArrayTypeHandler is used only where a field names it; no handler is registered for every java.util.List. */
    @Test
    void noGlobalListTypeHandler() {
        assertNull(sqlSessionFactory.getConfiguration().getTypeHandlerRegistry().getTypeHandler(List.class));
    }
}
