package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

/**
 * Background worker executing queued DEM terrain processing runs outside synchronous HTTP requests.
 * Decouples attempt-counter persistence and failure recording from job execution (R2) so an uncaught
 * DB/processing failure rolls back only the job work without resetting {@code attempt_count}.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "bumi.gis.terrain-worker-enabled", havingValue = "true", matchIfMissing = true)
public class TerrainWorker {

    private final SpatialQueryDao spatialDao;
    private final GisTerrainService terrainService;
    private final TransactionTemplate requiresNewTx;

    public TerrainWorker(SpatialQueryDao spatialDao,
                         GisTerrainService terrainService,
                         PlatformTransactionManager txManager) {
        this.spatialDao = spatialDao;
        this.terrainService = terrainService;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "${bumi.gis.terrain-worker-delay-ms:10000}")
    public void pollAndExecuteOne() {
        SpatialQueryDao.ClaimedRun claimed = requiresNewTx.execute(status -> {
            Optional<SpatialQueryDao.ClaimedRun> next = spatialDao.claimNextQueuedTerrainRun();
            next.ifPresent(c -> terrainService.markRunStarted(c.farmId(), c.runId()));
            return next.orElse(null);
        });
        if (claimed == null) return;

        log.info("executing terrain run {} for farm {}", claimed.runId(), claimed.farmId());
        try {
            requiresNewTx.executeWithoutResult(status -> {
                try {
                    terrainService.executeClaimedRun(claimed.farmId(), claimed.runId());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } catch (RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            log.error("terrain run {} failed for farm {}: {}", claimed.runId(), claimed.farmId(), cause.getMessage(), cause);
            requiresNewTx.executeWithoutResult(status ->
                    terrainService.markRunFailed(claimed.farmId(), claimed.runId(), cause.getMessage()));
        }
    }
}
