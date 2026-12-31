package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.bumi.agropastura.dto.ApiDtos.RunResultDto;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.WaterBalanceSnapshot;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.CalcJobMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.service.RunService;
import com.bumi.agropastura.service.UnregisteredModuleVersionException;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunner;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Claims pending calc_jobs and executes them. The claim commits on its own; each job then runs in its own
 * transaction (NESTED: a new transaction when called standalone, a savepoint when a caller already has one),
 * so one job's failure never undoes the claim or the outcome of another.
 */
@Slf4j
@Service
public class JobWorker {

    static final int MAX_ATTEMPTS = 3;

    private final CalcJobMapper jobs;
    private final ZoneMapper zones;
    private final RunService runService;
    private final List<ModuleRunner> runners;
    private final CascadeService cascade;
    private final Clock clock;
    private final boolean enabled;
    private final Duration lease;
    private final TransactionTemplate claimTx;
    private final TransactionTemplate jobTx;

    public JobWorker(CalcJobMapper jobs, ZoneMapper zones, RunService runService, List<ModuleRunner> runners,
                     CascadeService cascade, Clock clock,
                     PlatformTransactionManager txm, @Value("${bumi.jobs.enabled:true}") boolean enabled,
                     @Value("${bumi.jobs.lease:PT15M}") Duration lease) {
        this.jobs = jobs;
        this.zones = zones;
        this.runService = runService;
        this.runners = List.copyOf(runners);
        this.cascade = cascade;
        this.clock = clock;
        this.enabled = enabled;
        this.lease = lease;
        this.claimTx = new TransactionTemplate(txm);
        this.jobTx = new TransactionTemplate(txm);
        this.jobTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    @Scheduled(fixedDelayString = "PT30S")
    public void scheduled() {
        if (enabled) runOnce(50);
    }

    /** @return number of jobs claimed (and processed) in this pass */
    public int runOnce(int max) {
        reclaimStale();
        List<CalcJob> claimed = claimTx.execute(s -> jobs.claim(max));
        if (claimed == null || claimed.isEmpty()) return 0;
        // RETURNING has no guaranteed order; process oldest period first
        claimed = claimed.stream().sorted(Comparator.comparing(CalcJob::getPeriodDate).thenComparing(CalcJob::getId)).toList();
        for (CalcJob job : claimed) {
            try {
                jobTx.executeWithoutResult(s -> process(job));
            } catch (RuntimeException e) {
                log.warn("calc job {} ({} {} {} {}) attempt {} failed: {}", job.getId(), job.getModuleKey(),
                        job.getSubjectType(), job.getSubjectId(), job.getPeriodDate(), job.getAttempts(), e.toString());
                try {
                    jobTx.executeWithoutResult(s -> markError(job, e));
                } catch (RuntimeException markFailure) {
                    // job stays 'running'; the lease-based reclaim picks it up later
                    log.error("calc job {}: could not record failure: {}", job.getId(), markFailure.toString());
                }
            }
        }
        return claimed.size();
    }

    /** Jobs 'running' longer than the lease belong to a dead worker pass: put them back (or fail them). */
    private void reclaimStale() {
        try {
            int n = claimTx.execute(s -> jobs.reclaimStale(lease.toSeconds(), MAX_ATTEMPTS));
            if (n > 0) log.warn("reclaimed {} stale running calc jobs (lease {})", n, lease);
        } catch (RuntimeException e) {
            WorkerRun.failed(e);
            log.error("stale calc job reclaim failed: {}", e.toString());
        }
    }

    private void process(CalcJob job) {
        for (ModuleRunner runner : runners) {
            if (runner.supports(job.getModuleKey(), job.getSubjectType())
                    || runner.subjectType(job.getModuleKey()) != null) {
                processSubjectModule(job, runner);
                return;
            }
        }
        // captured before the run: rows of one transaction share created_at, so "previous" is ambiguous afterwards
        Optional<WaterBalanceSnapshot> before = cascade.latestAcceptedBefore(job);
        RunResultDto result = execute(job);
        jobs.update(null, new LambdaUpdateWrapper<CalcJob>().eq(CalcJob::getId, job.getId())
                .set(CalcJob::getStatus, "done")
                .set(CalcJob::getRunId, result.runId())
                .set(CalcJob::getLastError, null)
                .set(CalcJob::getFinishedAt, OffsetDateTime.now(clock)));
        job.setStatus("done");
        job.setRunId(result.runId());
        cascade.afterRun(job, result, before);
    }

    /** Most subject modules have nothing to cascade; flora.npk carries into the next day (ModuleRunner.afterJob). */
    private void processSubjectModule(CalcJob job, ModuleRunner runner) {
        if (!runner.supports(job.getModuleKey(), job.getSubjectType())) {
            throw new IllegalStateException("no executor for " + job.getModuleKey() + "/" + job.getSubjectType());
        }
        Object before = runner.beforeJob(job);
        ModuleRunRecorder.Outcome o = runner.run(job.getModuleKey(), job.getFarmId(), job.getSubjectType(),
                job.getSubjectId(), job.getPeriodDate(), "job:" + job.getId(), null);
        jobs.update(null, new LambdaUpdateWrapper<CalcJob>().eq(CalcJob::getId, job.getId())
                .set(CalcJob::getStatus, "done")
                .set(CalcJob::getRunId, o.runId())
                .set(CalcJob::getLastError, null)
                .set(CalcJob::getFinishedAt, OffsetDateTime.now(clock)));
        job.setStatus("done");
        job.setRunId(o.runId());
        runner.afterJob(job, o, before);
    }

    /** water_balance on a zone (RunService); other modules go to processSubjectModule. A recorded 'failed' run is a result, not an error. */
    private RunResultDto execute(CalcJob job) {
        if (!"water_balance".equals(job.getModuleKey()) || !"zone".equals(job.getSubjectType())) {
            throw new IllegalStateException("no executor for " + job.getModuleKey() + "/" + job.getSubjectType());
        }
        Zone zone = zones.selectById(job.getSubjectId());
        if (zone == null) throw new IllegalStateException("zone " + job.getSubjectId() + " not found");
        if (!zone.getFarmId().equals(job.getFarmId())) {
            throw new IllegalStateException("zone " + zone.getId() + " is not on farm " + job.getFarmId());
        }
        return runService.run(zone, job.getPeriodDate(), "job:" + job.getId(), null);
    }

    private void markError(CalcJob job, RuntimeException e) {
        // a newer pending job for the same key will redo this work; re-pending would violate the pending-only index
        boolean superseded = jobs.hasPendingSibling(job.getId());
        boolean giveUp = superseded || job.getAttempts() >= MAX_ATTEMPTS
                || e instanceof UnregisteredModuleVersionException;
        String msg = String.valueOf(e.getMessage() == null ? e.getClass().getName() : e.getMessage());
        if (superseded) msg = "superseded by a pending job; " + msg;
        if (msg.length() > 2000) msg = msg.substring(0, 2000);
        jobs.update(null, new LambdaUpdateWrapper<CalcJob>().eq(CalcJob::getId, job.getId())
                .set(CalcJob::getStatus, giveUp ? "failed" : "pending")
                .set(CalcJob::getLastError, msg)
                .set(CalcJob::getFinishedAt, giveUp ? OffsetDateTime.now(clock) : null));
    }
}
