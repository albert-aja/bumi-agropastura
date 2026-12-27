package com.bumi.agropastura.platform.jobs;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.CalculationRun;
import com.bumi.agropastura.mapper.CalcJobMapper;
import com.bumi.agropastura.mapper.CalculationRunMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Job queue + worker against the seeded scratch DB. The scheduled wrapper is off (bumi.jobs.enabled=false);
 * tests call {@link JobWorker#runOnce(int)} directly.
 *
 * Tests 1-4 are @Transactional and roll back (the worker's per-job transactions become savepoints inside the
 * test transaction). The concurrency test cannot be: two threads need two real transactions. It commits, then
 * deletes the jobs it created. It targets Z-CORN-01 on 2025-01-01..10 (before the batch starts), so each job
 * records a 'failed' run (no snapshot, no alerts) whose leftover rows cannot affect the seeded 2026-03 story;
 * idempotency keys are "job:<bigserial id>", so reruns on the same scratch DB never collide.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
class JobQueueTest {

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
    @Autowired CalculationRunMapper runs;
    @Autowired JdbcTemplate jdbc;

    private static JobRequest water(UUID zone, LocalDate d) {
        return new JobRequest(FARM, "water_balance", "zone", zone, d, d, "manual");
    }

    private CalcJob job(UUID zone, LocalDate d) {
        // water_balance only: an accepted water run also queues a telemetry.residual dependency job
        return jobs.selectOne(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, zone)
                .eq(CalcJob::getModuleKey, "water_balance")
                .eq(CalcJob::getPeriodDate, d).orderByDesc(CalcJob::getId).last("limit 1"));
    }

    private long runsWithKey(String key) {
        return runs.selectCount(new LambdaQueryWrapper<CalculationRun>().eq(CalculationRun::getIdempotencyKey, key));
    }

    @Test
    @Transactional
    void enqueue_dedupesLiveJobs() {
        LocalDate d = LocalDate.of(2026, 3, 1);
        assertTrue(queue.enqueue(water(CORN01, d)));
        assertFalse(queue.enqueue(water(CORN01, d)));
        assertEquals(1, jobs.selectCount(new LambdaQueryWrapper<CalcJob>().eq(CalcJob::getSubjectId, CORN01)
                .eq(CalcJob::getPeriodDate, d)));
        CalcJob j = job(CORN01, d);
        assertEquals("pending", j.getStatus());
        assertEquals(0, j.getAttempts());
    }

    @Test
    @Transactional
    void worker_runsWaterJob_andLinksRun() {
        LocalDate d = LocalDate.of(2026, 3, 1);
        assertTrue(queue.enqueue(water(CORN01, d)));
        assertTrue(worker.runOnce(50) >= 1);
        CalcJob j = job(CORN01, d);
        assertEquals("done", j.getStatus());
        assertEquals(1, j.getAttempts());
        assertNotNull(j.getRunId());
        assertNotNull(j.getStartedAt());
        assertNotNull(j.getFinishedAt());
        CalculationRun run = runs.selectById(j.getRunId());
        assertEquals("job:" + j.getId(), run.getIdempotencyKey());
        assertEquals("completed", run.getStatus());
        // a done job no longer blocks a new live job for the same key
        assertTrue(queue.enqueue(water(CORN01, d)));
    }

    @Test
    @Transactional
    void worker_isIdempotentOnRetry() {
        LocalDate d = LocalDate.of(2026, 3, 2);
        assertTrue(queue.enqueue(water(CORN01, d)));
        worker.runOnce(50);
        CalcJob j = job(CORN01, d);
        assertEquals("done", j.getStatus());
        // drain dependency and cascade jobs (telemetry.residual, flora.npk next-day chain)
        for (int i = 0; i < 100 && worker.runOnce(50) > 0; i++) { /* drain */ }
        assertEquals(0, worker.runOnce(50), "a done job is not claimed again");

        // simulate a redelivery of the same job (e.g. crash after the run committed)
        jdbc.update("update calc_jobs set status='pending' where id=?", j.getId());
        worker.runOnce(50);
        CalcJob again = jobs.selectById(j.getId());
        assertEquals("done", again.getStatus());
        assertEquals(j.getRunId(), again.getRunId(), "replayed run");
        assertEquals(1, runsWithKey("job:" + j.getId()));
    }

    @Test
    @Transactional
    void unregisteredModuleVersion_failsOnTheFirstAttempt() {
        LocalDate d = LocalDate.of(2026, 3, 5);
        jdbc.update("insert into calc_config_versions (module, version, module_version, effective_from, config) "
                + "values ('water_balance', 98, 9, ?, '{}'::jsonb)", java.sql.Date.valueOf(d));
        assertTrue(queue.enqueue(water(CORN01, d)));
        worker.runOnce(50);
        CalcJob j = job(CORN01, d);
        assertEquals("failed", j.getStatus());
        assertEquals(1, j.getAttempts());
        assertTrue(j.getLastError().contains("unregistered module version: water_balance@9"), j.getLastError());
        assertNotNull(j.getFinishedAt());
    }

    @Test
    @Transactional
    void failingJob_retriesThenFails() {
        // no batch on this date: RunService records a failed run -> that is a result, job is done
        LocalDate noBatch = LocalDate.of(2025, 12, 1);
        assertTrue(queue.enqueue(water(CORN01, noBatch)));
        worker.runOnce(50);
        CalcJob nb = job(CORN01, noBatch);
        assertEquals("done", nb.getStatus());
        assertEquals("failed", runs.selectById(nb.getRunId()).getStatus());

        // unknown subject -> exception -> back to pending until attempts reach 3
        UUID ghost = UUID.randomUUID();
        LocalDate d = LocalDate.of(2026, 3, 1);
        assertTrue(queue.enqueue(water(ghost, d)));
        worker.runOnce(50);
        CalcJob g = job(ghost, d);
        assertEquals("pending", g.getStatus());
        assertEquals(1, g.getAttempts());
        assertNotNull(g.getLastError());
        assertNull(g.getRunId());

        worker.runOnce(50);
        assertEquals("pending", jobs.selectById(g.getId()).getStatus());
        worker.runOnce(50);
        CalcJob failed = jobs.selectById(g.getId());
        assertEquals("failed", failed.getStatus());
        assertEquals(3, failed.getAttempts());
        assertNotNull(failed.getLastError());
        assertNotNull(failed.getFinishedAt());
        assertEquals(0, worker.runOnce(50), "failed jobs are not claimed");
    }

    private long insertRunning(UUID zone, LocalDate d, String startedAt) {
        return jdbc.queryForObject("""
                insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date, reason,
                                       status, attempts, started_at)
                values (?, 'water_balance', 'zone', ?, ?, ?, 'manual', 'running', 1, now() - ?::interval)
                returning id""", Long.class, FARM, zone, d, d, startedAt);
    }

    @Test
    @Transactional
    void staleRunningJob_isReclaimedAndProcessed() {
        LocalDate d = LocalDate.of(2026, 3, 3);
        long stale = insertRunning(CORN01, d, "1 hour");                       // worker died mid-pass
        long fresh = insertRunning(CORN01, LocalDate.of(2026, 3, 4), "1 minute"); // still within the lease
        worker.runOnce(50);
        CalcJob j = jobs.selectById(stale);
        assertEquals("done", j.getStatus());
        assertEquals(2, j.getAttempts());
        assertNotNull(j.getRunId());
        assertEquals("job:" + stale, runs.selectById(j.getRunId()).getIdempotencyKey());
        assertEquals("running", jobs.selectById(fresh).getStatus(), "within lease: untouched");
    }

    @Test
    @Transactional
    void runningJob_doesNotSwallowNewerEnqueue() {
        LocalDate d = LocalDate.of(2026, 3, 1);
        long running = insertRunning(CORN01, d, "1 minute");
        assertTrue(queue.enqueue(water(CORN01, d)), "running job may have read old inputs: queue a new one");
        CalcJob pending = job(CORN01, d);
        assertNotEquals(running, pending.getId());
        assertEquals("pending", pending.getStatus());
        assertFalse(queue.enqueue(water(CORN01, d)), "but only one pending per key");
    }

    /** Non-transactional on purpose: see class comment. */
    @Test
    void concurrentWorkers_doNotDoubleClaim() throws Exception {
        List<Long> ids = new ArrayList<>();
        try {
            for (int i = 1; i <= 10; i++) {
                LocalDate d = LocalDate.of(2025, 1, i);
                assertTrue(queue.enqueue(water(CORN01, d)));
                ids.add(job(CORN01, d).getId());
            }
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CyclicBarrier start = new CyclicBarrier(2);
            Callable<Integer> w = () -> { start.await(); return worker.runOnce(10); };
            Future<Integer> a = pool.submit(w);
            Future<Integer> b = pool.submit(w);
            int processed = a.get(60, TimeUnit.SECONDS) + b.get(60, TimeUnit.SECONDS);
            pool.shutdown();

            assertEquals(10, processed, "each job claimed by exactly one worker");
            for (Long id : ids) {
                CalcJob j = jobs.selectById(id);
                assertEquals("done", j.getStatus(), "job " + id);
                assertEquals(1, j.getAttempts(), "job " + id + " claimed once");
                assertEquals(1, runsWithKey("job:" + id), "job " + id + " ran once");
            }
        } finally {
            if (!ids.isEmpty()) {
                jdbc.update("delete from calc_jobs where id = any(?)", (Object) ids.toArray(new Long[0]));
            }
        }
    }
}
