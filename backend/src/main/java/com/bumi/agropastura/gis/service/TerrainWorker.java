package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Background worker executing queued DEM terrain processing runs outside synchronous HTTP requests. */
@Slf4j
@Component
@ConditionalOnProperty(name = "bumi.gis.terrain-worker-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class TerrainWorker {

    private final SpatialQueryDao spatialDao;
    private final GisTerrainService terrainService;

    @Scheduled(fixedDelayString = "${bumi.gis.terrain-worker-delay-ms:10000}")
    @Transactional
    public void pollAndExecuteOne() {
        Optional<SpatialQueryDao.ClaimedRun> claimed = spatialDao.claimNextQueuedTerrainRun();
        if (claimed.isEmpty()) return;
        SpatialQueryDao.ClaimedRun c = claimed.get();
        log.info("executing terrain run {} for farm {}", c.runId(), c.farmId());
        terrainService.executeRun(c.farmId(), c.runId());
    }
}
