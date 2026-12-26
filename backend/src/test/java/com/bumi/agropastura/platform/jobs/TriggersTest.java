package com.bumi.agropastura.platform.jobs;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.ReadingRequest;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.CalculationRun;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.service.InputService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class TriggersTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    static final UUID ALPHA = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final LocalDate D = LocalDate.of(2026, 3, 5);

    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired BatchMapper batches;
    @Autowired CalcJobMapper jobs;
    @Autowired JobQueue queue;
    @Autowired CalculationRunMapper runs;
    @Autowired InputService input;
    @Autowired CalcConfigVersionMapper cfgs;
    @Autowired JdbcTemplate jdbc;
    @Autowired FieldModuleScheduler fieldModuleScheduler;
    @Autowired FaunaScheduler faunaScheduler;
    @Autowired TelemetryAnalyticsScheduler telemetryAnalyticsScheduler;

    NightlyScheduler at(String instant) {
        return new NightlyScheduler(farms, zones, batches, jobs, queue,
                Clock.fixed(Instant.parse(instant), ZoneOffset.UTC), true);
    }

    List<CalcJob> alphaNightly(LocalDate d) {
        return jobs.selectList(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getFarmId, ALPHA)
                .eq(CalcJob::getReason, "nightly").eq(CalcJob::getPeriodDate, d));
    }

    @Test
    void nightly_usesFarmLocalDate() {
        at("2026-03-05T17:30:00Z").tick(); // 00:30 Jakarta 03-06: too early for Alpha
        assertEquals(0, alphaNightly(D).size());
        at("2026-03-05T18:30:00Z").tick(); // 01:30 Jakarta 03-06 -> target 03-05
        List<CalcJob> js = alphaNightly(D);
        assertEquals(3, js.size());
        js.forEach(j -> {
            assertEquals("water_balance", j.getModuleKey());
            assertEquals(D, j.getOriginDate());
            assertEquals("pending", j.getStatus());
        });
    }

    @Test
    void nightly_isIdempotentAcrossTicks() {
        NightlyScheduler s = at("2026-03-05T18:30:00Z");
        assertTrue(s.tick() >= 3);
        assertEquals(0, s.tick());
        // still idempotent after the jobs completed (enqueue alone only dedupes pending)
        jobs.selectList(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getReason, "nightly")).forEach(j -> {
            j.setStatus("done");
            jobs.updateById(j);
        });
        assertEquals(0, s.tick());
        assertEquals(3, alphaNightly(D).size());
    }

    @Test
    void nightly_skipsZonesWithoutActiveBatch() {
        // Z-CORN-01's active batch ended 2026-06-01 -> only NAPIER and CORN-02 are due for 06-02
        at("2026-06-02T18:30:00Z").tick(); // 01:30 Jakarta 06-03 -> target 06-02
        List<CalcJob> js = alphaNightly(LocalDate.of(2026, 6, 2));
        assertEquals(2, js.size());
        UUID corn01 = zones.selectOne(new LambdaQueryWrapper<Zone>().eq(Zone::getFarmId, ALPHA)
                .eq(Zone::getCode, "Z-CORN-01")).getId();
        assertTrue(js.stream().noneMatch(j -> j.getSubjectId().equals(corn01)));
    }

    private Zone corn01() {
        return zones.selectOne(new LambdaQueryWrapper<Zone>().eq(Zone::getFarmId, ALPHA).eq(Zone::getCode, "Z-CORN-01"));
    }

    private void run(Zone z, LocalDate d) {
        CalculationRun r = new CalculationRun();
        r.setFarmId(z.getFarmId()); r.setZoneId(z.getId()); r.setCalcDate(d); r.setModule("water_balance");
        r.setCalcConfigVersionId(cfgs.selectList(null).get(0).getId());
        r.setIdempotencyKey("t-" + UUID.randomUUID()); r.setStatus("completed");
        runs.insert(r);
    }

    private ReadingRequest reading(Zone z, LocalDate d) {
        return new ReadingRequest(z.getId(), d, new BigDecimal("1"), "manual", "measured",
                null, "manual", "missing", new BigDecimal("4"), "manual", "measured", null, null, null);
    }

    private long pendingLate(Zone z) {
        return jobs.selectCount(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, z.getId())
                .eq(CalcJob::getReason, "late_data").eq(CalcJob::getStatus, "pending"));
    }

    @Test
    void lateReading_enqueuesLateDataJob() {
        Zone z = corn01();
        LocalDate d1 = LocalDate.of(2026, 3, 1);
        run(z, d1); run(z, LocalDate.of(2026, 3, 2));
        input.saveReading(z, reading(z, d1), null);
        List<CalcJob> js = jobs.selectList(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, z.getId())
                .eq(CalcJob::getReason, "late_data").eq(CalcJob::getStatus, "pending"));
        assertEquals(1, js.size());
        assertEquals(d1, js.get(0).getPeriodDate());
        assertEquals(d1, js.get(0).getOriginDate());
    }

    @Test
    void newDayReading_enqueuesNothing() {
        Zone z = corn01();
        run(z, LocalDate.of(2026, 3, 1)); run(z, LocalDate.of(2026, 3, 2));
        input.saveReading(z, reading(z, LocalDate.of(2026, 3, 3)), null);
        assertEquals(0, pendingLate(z));
    }

    private void insertBrokenFarm() {
        jdbc.execute("alter table farms disable trigger trg_farms_timezone");
        jdbc.update("""
                insert into farms (organization_id, code, name, timezone)
                values ('a0000000-0000-0000-0000-000000000001', 'BAD-TZ', 'Broken TZ', 'Asia/Jakata')""");
    }

    @Test
    void nightly_brokenFarmDoesNotStopOthers() {
        insertBrokenFarm();
        assertDoesNotThrow(() -> at("2026-03-05T18:30:00Z").tick());
        assertEquals(3, alphaNightly(D).size());
    }

    @Test
    void otherSchedulers_brokenFarmDoesNotStopOthers() {
        insertBrokenFarm();
        assertDoesNotThrow(() -> fieldModuleScheduler.tick());
        assertDoesNotThrow(() -> faunaScheduler.tick());
        assertDoesNotThrow(() -> telemetryAnalyticsScheduler.tick());
    }
}
