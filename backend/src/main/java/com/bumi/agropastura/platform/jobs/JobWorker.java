package com.bumi.agropastura.platform.jobs;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.bumi.agropastura.dto.ApiDtos.RunResultDto;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.CalcJobMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.service.RunService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;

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
    private final CascadeService cascade;
    private final Clock clock;
    private final boolean enabled;
    private final TransactionTemplate claimTx;
    private final TransactionTemplate jobTx;

    public JobWorker(CalcJobMapper jobs, ZoneMapper zones, RunService runService, CascadeService cascade, Clock clock,
                     PlatformTransactionManager txm, @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.jobs = jobs;
        this.zones = zones;
        this.runService = runService;
        this.cascade = cascade;
        this.clock = clock;
        this.enabled = enabled;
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
                jobTx.executeWithoutResult(s -> markError(job, e));
            }
        }
        return claimed.size();
    }

    private void process(CalcJob job) {
        RunResultDto result = execute(job);
        jobs.update(null, new LambdaUpdateWrapper<CalcJob>().eq(CalcJob::getId, job.getId())
                .set(CalcJob::getStatus, "done")
                .set(CalcJob::getRunId, result.runId())
                .set(CalcJob::getLastError, null)
                .set(CalcJob::getFinishedAt, OffsetDateTime.now(clock)));
        job.setStatus("done");
        job.setRunId(result.runId());
        cascade.afterRun(job, result);
    }

    /** Only water_balance on a zone is executable in F0. A recorded 'failed' run is a result, not an error. */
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
        boolean giveUp = job.getAttempts() >= MAX_ATTEMPTS;
        String msg = String.valueOf(e.getMessage() == null ? e.getClass().getName() : e.getMessage());
        if (msg.length() > 2000) msg = msg.substring(0, 2000);
        jobs.update(null, new LambdaUpdateWrapper<CalcJob>().eq(CalcJob::getId, job.getId())
                .set(CalcJob::getStatus, giveUp ? "failed" : "pending")
                .set(CalcJob::getLastError, msg)
                .set(CalcJob::getFinishedAt, giveUp ? OffsetDateTime.now(clock) : null));
    }
}
