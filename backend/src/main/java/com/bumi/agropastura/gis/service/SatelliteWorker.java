package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.ops.WorkerRun;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Background worker executing queued Sentinel-2 index calculation runs outside synchronous HTTP requests.
 * Heavy work is dispatched onto the dedicated bounded {@code gisRasterExecutor} pool so Sentinel jobs never
 * stall the core {@code @Scheduled} pool. Decouples attempt-counter persistence and failure recording
 * from job execution (R2) so an uncaught DB/processing failure rolls back only the job work without
 * resetting {@code attempt_count}.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "bumi.gis.satellite-worker-enabled", havingValue = "true", matchIfMissing = true)
public class SatelliteWorker {

    private final SpatialQueryDao spatialDao;
    private final GisSatelliteService satelliteService;
    private final TransactionTemplate requiresNewTx;
    private final Executor rasterExecutor;
    private final AtomicBoolean dispatched = new AtomicBoolean(false);
    /** A claim that failed on the raster thread, for the next poll to report: no queue row records it. */
    private final AtomicReference<RuntimeException> lastFailure = new AtomicReference<>();

    public SatelliteWorker(SpatialQueryDao spatialDao,
                           GisSatelliteService satelliteService,
                           PlatformTransactionManager txManager,
                           @Qualifier(GisRasterExecutorConfig.BEAN_NAME) Executor rasterExecutor) {
        this.spatialDao = spatialDao;
        this.satelliteService = satelliteService;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.rasterExecutor = rasterExecutor;
    }

    @Scheduled(fixedDelayString = "${bumi.gis.satellite-worker-delay-ms:10000}")
    public void pollAndExecuteOne() {
        RuntimeException failed = lastFailure.getAndSet(null);
        if (failed != null) WorkerRun.failed(failed);
        if (!dispatched.compareAndSet(false, true)) {
            return;
        }
        try {
            rasterExecutor.execute(() -> {
                try {
                    runOnce();
                } catch (RuntimeException e) {
                    lastFailure.set(e);
                    log.error("satellite worker failed outside a run", e);
                } finally {
                    dispatched.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            dispatched.set(false);
            log.warn("satellite worker dispatch skipped: raster executor queue is full");
        } catch (RuntimeException e) {
            WorkerRun.failed(e);
            dispatched.set(false);
            log.warn("satellite worker dispatch failed: {}", e.getMessage(), e);
        }
    }

    void runOnce() {
        SpatialQueryDao.ClaimedRun claimed = requiresNewTx.execute(status -> {
            Optional<SpatialQueryDao.ClaimedRun> next = spatialDao.claimNextQueuedSatelliteRun();
            next.ifPresent(c -> satelliteService.markRunStarted(c.farmId(), c.runId()));
            return next.orElse(null);
        });
        if (claimed == null) return;

        log.info("executing satellite run {} for farm {}", claimed.runId(), claimed.farmId());
        try {
            requiresNewTx.executeWithoutResult(status ->
                    satelliteService.executeClaimedRun(claimed.farmId(), claimed.runId()));
        } catch (RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            log.error("satellite run {} failed for farm {}: {}", claimed.runId(), claimed.farmId(), cause.getMessage(), cause);
            requiresNewTx.executeWithoutResult(status ->
                    satelliteService.markRunFailed(claimed.farmId(), claimed.runId(), cause.getMessage()));
        }
    }
}
