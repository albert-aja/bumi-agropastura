package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.*;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.iot.agg.AggregationService;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.LineAttributeService;
import com.bumi.agropastura.platform.jobs.FieldModuleScheduler;
import com.bumi.agropastura.platform.jobs.JobWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Shared set-up of the flora.salinity and hydraulics.* database tests: the dev seed, a clock the test moves, rollback.
 * Farm time is Asia/Jakarta (UTC+7). Subclasses share one Spring context.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Transactional
@org.springframework.context.annotation.Import(FieldModulesTestBase.ClockOverride.class)
abstract class FieldModulesTestBase {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID CORN01 = UUID.fromString("e0000000-0000-0000-0000-000000000001");
    static final UUID NAPIER = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID CORN02 = UUID.fromString("e0000000-0000-0000-0000-000000000003");
    static final UUID LINE_A = UUID.fromString("f3000000-0000-0000-0000-00000000000a");
    static final UUID LINE_B = UUID.fromString("f3000000-0000-0000-0000-00000000000b");
    static final UUID LINE_C = UUID.fromString("f3000000-0000-0000-0000-00000000000c");
    static final LocalDate D1 = LocalDate.of(2027, 1, 1), D2 = D1.plusDays(1), D3 = D1.plusDays(2);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    static class MovableClock extends Clock {
        volatile Instant now;

        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        public Instant instant() { return now; }
    }

    @TestConfiguration
    static class ClockOverride {
        @Bean @Primary
        MovableClock testClock() { return new MovableClock(); }
    }

    @Autowired MovableClock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired JobWorker worker;
    @Autowired CalcJobMapper jobs;
    @Autowired AnomalyAlertMapper alerts;
    @Autowired CalculationResultMapper results;
    @Autowired ZoneMapper zones;
    @Autowired InputService inputs;
    @Autowired RunService runService;
    @Autowired LineAttributeService lineAttributes;
    @Autowired AggregationService aggregation;
    @Autowired FieldModuleScheduler scheduler;

    @BeforeEach
    void quietQueue() {
        clock.now = local(D3, "12:00");
        jdbc.update("update calc_jobs set status = 'done' where status in ('pending', 'running')");
    }

    static Instant local(LocalDate d, String time) {
        return d.atTime(LocalTime.parse(time)).atZone(ZoneId.of("Asia/Jakarta")).toInstant();
    }

    static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    List<AnomalyAlert> alertsOf(String code) {
        return alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>().eq(AnomalyAlert::getFarmId, FARM)
                .eq(AnomalyAlert::getCode, code).orderByAsc(AnomalyAlert::getCreatedAt));
    }

    boolean live(String code) {
        return alertsOf(code).stream().anyMatch(a -> !"RESOLVED".equals(a.getStatus()));
    }

    CalculationResult result(UUID runId) {
        return results.selectOne(new LambdaQueryWrapper<CalculationResult>().eq(CalculationResult::getRunId, runId));
    }

    CalculationResult latest(String module, UUID subject, LocalDate day) {
        return results.selectOne(new LambdaQueryWrapper<CalculationResult>().eq(CalculationResult::getModuleKey, module)
                .eq(CalculationResult::getSubjectId, subject).eq(CalculationResult::getIsLatestAccepted, true)
                .eq(CalculationResult::getPeriodStart, local(day, "00:00").atOffset(ZoneOffset.UTC)));
    }

    List<LocalDate> pending(String module, UUID subject) {
        return jobs.selectList(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, subject)
                .eq(CalcJob::getModuleKey, module).eq(CalcJob::getStatus, "pending").orderByAsc(CalcJob::getPeriodDate))
                .stream().map(CalcJob::getPeriodDate).toList();
    }

    void drain() {
        for (int i = 0; i < 100; i++) if (worker.runOnce(50) == 0) {
            assertEquals(List.of(), jdbc.queryForList("select last_error from calc_jobs where last_error is not null "
                    + "and status in ('pending', 'failed') and created_at = now()", String.class));
            return;
        }
        fail("queue did not drain");
    }

    static double num(Map<String, Object> m, String key) {
        assertNotNull(m.get(key), key + " in " + m);
        return ((Number) m.get(key)).doubleValue();
    }

    static String key() {
        return "fm-" + UUID.randomUUID();
    }

    /** A flow meter attached to a line or a zone from 1 January 2026. */
    UUID meter(String targetType, UUID target) {
        UUID dev = UUID.randomUUID();
        jdbc.update("""
                insert into devices (id, farm_id, device_type_version_id, serial, name, is_simulated, key_hash)
                select ?, ?, v.id, ?, 'it', true, 'x' from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = 'FLOW_METER' and v.version = 1""", dev, FARM, "IT-" + dev);
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, meter_role, valid_during)
                values (?, ?, ?, ?, ?, tstzrange('2026-01-01T00:00:00+07:00', null))""", FARM, dev, targetType, target,
                targetType.equals("zone") ? "zone_meter" : "line_meter");
        return dev;
    }

    /** One sample a minute over [start, start + minutes). */
    void samples(UUID device, String channel, Instant start, int minutes, String value) {
        jdbc.update("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, value, raw_value, source, quality)
                select ?, ?, ?, g, ?, ?, 'simulated', 'measured'
                from generate_series(?::timestamptz, ?::timestamptz + (? - 1) * interval '1 minute', interval '1 minute') g""",
                FARM, device, channel, bd(value), bd(value), start.toString(), start.toString(), minutes);
    }

    void event(UUID zone, UUID line, LocalDate d, String start, String minutes) {
        inputs.saveEvent(zones.selectById(zone), new IrrigationEventRequest(zone, line, null, d, bd(minutes), null,
                "manual", "measured", start == null ? null : local(d, start).atOffset(ZoneOffset.UTC)), null);
    }

    /** Aggregates as if every hour up to 3 January local had been closed already: the new readings are late data. */
    void aggregateLate() {
        jdbc.update("update aggregation_state set last_received_at = null, last_hour_end = ?::timestamptz where id = 1",
                local(D3, "00:00").toString());
        aggregation.runOnce(local(D3, "00:00"));
    }
}
