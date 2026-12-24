package com.bumi.agropastura.platform.jobs;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.ReadingRequest;
import com.bumi.agropastura.entity.AlertTransition;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.CalculationRun;
import com.bumi.agropastura.entity.FieldReading;
import com.bumi.agropastura.entity.WaterBalanceSnapshot;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.AlertTransitionMapper;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.mapper.CalcJobMapper;
import com.bumi.agropastura.mapper.CalculationRunMapper;
import com.bumi.agropastura.mapper.FieldReadingMapper;
import com.bumi.agropastura.mapper.WaterBalanceSnapshotMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.bumi.agropastura.service.AlertService;
import com.bumi.agropastura.service.InputService;
import com.bumi.agropastura.service.RunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Cascade over the seeded Z-CORN-01 story (2026-03-01..05). Every test is @Transactional and rolls back; the
 * worker's per-job transactions become savepoints. Setup records the initial runs directly through RunService
 * (manual idempotency keys, so no cascade is planned for them).
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Transactional
class CascadeServiceTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID CORN01 = UUID.fromString("e0000000-0000-0000-0000-000000000001");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JobQueue queue;
    @Autowired JobWorker worker;
    @Autowired CalcJobMapper jobs;
    @Autowired ZoneMapper zones;
    @Autowired com.bumi.agropastura.mapper.FarmMapper farms;
    @Autowired RunService runService;
    @Autowired com.bumi.agropastura.service.TelemetryAnalyticsService telemetry;
    @Autowired InputService inputService;
    @Autowired FieldReadingMapper readings;
    @Autowired CalculationRunMapper runs;
    @Autowired WaterBalanceSnapshotMapper snapshots;
    @Autowired AnomalyAlertMapper alerts;
    @Autowired AlertTransitionMapper transitions;
    @Autowired AlertService alertService;
    @Autowired ModuleRegistry registry;
    @Autowired Clock clock;
    @Autowired PlatformTransactionManager txm;

    Zone zone;
    Map<LocalDate, UUID> initialRun = new HashMap<>();

    static LocalDate d(int day) {
        return LocalDate.of(2026, 3, day);
    }

    @BeforeEach
    void seedRuns() {
        zone = zones.selectById(CORN01);
        for (int day = 1; day <= 5; day++) {
            UUID runId = runService.run(zone, d(day), "cascade-test-seed-" + day + "-" + UUID.randomUUID(), null).runId();
            initialRun.put(d(day), runId);
        }
        assertEquals("completed", status(initialRun.get(d(1))));
        assertEquals("completed", status(initialRun.get(d(2))));
        assertEquals("incomplete", status(initialRun.get(d(3))));
        assertEquals("incomplete", status(initialRun.get(d(4))));
        assertEquals("completed", status(initialRun.get(d(5))));
    }

    private String status(UUID runId) {
        return runs.selectById(runId).getStatus();
    }

    /** Rewrites 03-01 with a different rainfall (new revision) and queues the late-data job for it. */
    private void correctMarchFirstRainfall(String rainfallMm) {
        correctRainfall(d(1), rainfallMm);
    }

    /** Rewrites the day's rainfall (new revision) (InputService queues the late_data job, origin = that day). */
    private void correctRainfall(LocalDate day, String rainfallMm) {
        FieldReading cur = readings.selectOne(new LambdaQueryWrapper<FieldReading>()
                .eq(FieldReading::getZoneId, CORN01).eq(FieldReading::getReadingDate, day)
                .eq(FieldReading::getIsCurrent, true));
        inputService.saveReading(zone, new ReadingRequest(CORN01, day, new BigDecimal(rainfallMm), "manual", "measured",
                cur.getTempMaxC(), cur.getTempMaxSource(), cur.getTempMaxQuality(),
                cur.getEt0Mm(), cur.getEt0Source(), cur.getEt0Quality(),
                cur.getSoilMoistureMm(), cur.getSoilMoistureSource(), cur.getSoilMoistureQuality()), null);
        // saveReading itself queues the late_data job (a run for that day already exists)
    }

    private static int drain(JobWorker w) {
        int total = 0;
        for (int i = 0; i < 100; i++) {
            int n = w.runOnce(50);
            if (n == 0) return total;
            total += n;
        }
        fail("queue did not drain");
        return total;
    }

    // water_balance jobs only: telemetry.residual depends on water, so water changes also queue residual jobs

    /** The run of the latest job for the day, or null when no job ran for it. */
    private CalcJob latestJob(LocalDate day) {
        return jobs.selectOne(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, CORN01)
                .eq(CalcJob::getModuleKey, "water_balance")
                .eq(CalcJob::getPeriodDate, day).orderByDesc(CalcJob::getId).last("limit 1"));
    }

    private List<CalcJob> allJobs() {
        return jobs.selectList(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, CORN01)
                .eq(CalcJob::getModuleKey, "water_balance").orderByAsc(CalcJob::getId));
    }

    private long pending() {
        return jobs.selectCount(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getStatus, "pending"));
    }

    private WaterBalanceSnapshot latestAccepted(LocalDate day) {
        return snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getZoneId, CORN01).eq(WaterBalanceSnapshot::getSnapshotDate, day)
                .eq(WaterBalanceSnapshot::getIsLatestAccepted, true));
    }

    @Test
    void lateCorrection_reRunsLaterDays_untilUnchanged() {
        BigDecimal closing02Before = latestAccepted(d(2)).getClosingMm();
        BigDecimal closing05Before = latestAccepted(d(5)).getClosingMm();

        correctMarchFirstRainfall("5");
        drain(worker);

        for (int day = 1; day <= 5; day++) {
            CalcJob j = latestJob(d(day));
            assertNotNull(j, "job for 03-0" + day);
            assertEquals("done", j.getStatus(), "job for 03-0" + day);
            assertEquals(d(1), j.getOriginDate(), "origin carried along the chain");
            assertEquals(day == 1 ? "late_data" : "cascade", j.getReason());
            CalculationRun r = runs.selectById(j.getRunId());
            assertEquals(initialRun.get(d(day)), r.getSupersedesRunId(), "03-0" + day + " supersedes the seed run");
        }
        assertEquals("completed", status(latestJob(d(2)).getRunId()));
        assertEquals("incomplete", status(latestJob(d(3)).getRunId()), "03-03 stays incomplete");
        assertEquals("incomplete", status(latestJob(d(4)).getRunId()), "03-04 stays incomplete");
        assertEquals("completed", status(latestJob(d(5)).getRunId()));

        assertEquals(latestJob(d(2)).getRunId(), latestAccepted(d(2)).getRunId());
        assertEquals(latestJob(d(5)).getRunId(), latestAccepted(d(5)).getRunId());
        assertNotEquals(0, closing02Before.compareTo(latestAccepted(d(2)).getClosingMm()), "03-02 changed");
        assertNotEquals(0, closing05Before.compareTo(latestAccepted(d(5)).getClosingMm()), "03-05 changed");

        assertNull(latestJob(d(6)), "no job beyond the last calculated day");
        assertEquals(5, allJobs().size());
        assertEquals(0, pending());
    }

    @Test
    void unchangedRerun_createsNoCascade() {
        assertTrue(queue.enqueue(new JobRequest(FARM, "water_balance", "zone", CORN01, d(2), d(2), "late_data")));
        assertEquals(1, worker.runOnce(50));
        CalcJob j = latestJob(d(2));
        assertEquals("done", j.getStatus());
        assertEquals(initialRun.get(d(2)), runs.selectById(j.getRunId()).getSupersedesRunId(), "it did re-run");
        assertEquals(0, pending(), "identical result: nothing queued");
        assertEquals(1, allJobs().size());
    }

    @Test
    void cascade_isCappedAndAlertsOnce() {
        JobWorker capped = new JobWorker(jobs, zones, runService, java.util.List.of(telemetry),
                new CascadeService(snapshots, zones, farms, queue, registry, alertService, clock, 2),
                clock, txm, false, Duration.ofMinutes(15));

        correctMarchFirstRainfall("5");
        drain(capped);

        List<LocalDate> ran = allJobs().stream().map(CalcJob::getPeriodDate).toList();
        assertEquals(List.of(d(1), d(2), d(3)), ran, "03-02 and 03-03 only, nothing past the cap");

        List<AnomalyAlert> live = liveCapAlerts();
        assertEquals(1, live.size());
        AnomalyAlert a = live.get(0);
        assertEquals("OPEN", a.getStatus());
        assertEquals("WARNING", a.getSeverity());
        assertEquals("2026-03-04", String.valueOf(a.getDetails().get("staleFrom")));
        assertEquals(1, a.getOccurrenceCount());
        assertNull(a.getOpenedByRunId());
        List<AlertTransition> created = transitions.selectList(new LambdaQueryWrapper<AlertTransition>()
                .eq(AlertTransition::getAlertId, a.getId()));
        assertEquals(1, created.size());
        assertNull(created.get(0).getFromStatus());
        assertEquals("OPEN", created.get(0).getToStatus());
        assertEquals("system", created.get(0).getActorType());
        assertNull(created.get(0).getRunId());

        // re-trigger: another correction runs into the cap again
        correctMarchFirstRainfall("10");
        drain(capped);
        List<AnomalyAlert> again = liveCapAlerts();
        assertEquals(1, again.size(), "still one live alert");
        assertEquals(a.getId(), again.get(0).getId());
        assertEquals(2, again.get(0).getOccurrenceCount());
        assertEquals(1, transitions.selectCount(new LambdaQueryWrapper<AlertTransition>()
                .eq(AlertTransition::getAlertId, a.getId())));

        // a later-origin correction caps further out (03-02 + 2 -> stale from 03-05); the earlier window
        // (from 03-04) was never recalculated, so the alert must keep the earliest staleFrom and origin
        correctRainfall(d(2), "3");
        drain(capped);
        List<AnomalyAlert> third = liveCapAlerts();
        assertEquals(1, third.size());
        assertEquals(a.getId(), third.get(0).getId());
        assertEquals(3, third.get(0).getOccurrenceCount(), "the later cap did trip");
        assertEquals("2026-03-04", String.valueOf(third.get(0).getDetails().get("staleFrom")), "earliest stale day kept");
        assertEquals("2026-03-01", String.valueOf(third.get(0).getDetails().get("originDate")), "earliest origin kept");
    }

    /**
     * The cap alert's dates are the farm-local date: at 2026-03-05T18:00Z it is already 2026-03-06 in Asia/Jakarta
     * (UTC+7), while the UTC date is still 03-05.
     */
    @Test
    void capAlert_usesFarmLocalDate() {
        Clock lateUtcEvening = Clock.fixed(java.time.Instant.parse("2026-03-05T18:00:00Z"), java.time.ZoneOffset.UTC);
        assertEquals("Asia/Jakarta", farms.selectById(FARM).getTimezone());
        JobWorker capped = new JobWorker(jobs, zones, runService, java.util.List.of(telemetry),
                new CascadeService(snapshots, zones, farms, queue, registry, alertService, lateUtcEvening, 2),
                clock, txm, false, Duration.ofMinutes(15));
        correctMarchFirstRainfall("5");
        drain(capped);
        List<AnomalyAlert> live = liveCapAlerts();
        assertEquals(1, live.size());
        assertEquals(d(6), live.get(0).getFirstSeenDate());
        assertEquals(d(6), live.get(0).getLastSeenDate());
    }

    private List<AnomalyAlert> liveCapAlerts() {
        return alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>().eq(AnomalyAlert::getZoneId, CORN01)
                .eq(AnomalyAlert::getCode, "RECALC_WINDOW_EXCEEDED").in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED"));
    }
}
