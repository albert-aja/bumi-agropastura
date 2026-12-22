package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Background worker executing queued Sentinel-2 index calculation runs outside synchronous HTTP requests. */
@Slf4j
@Component
@ConditionalOnProperty(name = "bumi.gis.satellite-worker-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class SatelliteWorker {

    private final SpatialQueryDao spatialDao;
    private final GisSatelliteService satelliteService;

    @Scheduled(fixedDelayString = "${bumi.gis.satellite-worker-delay-ms:10000}")
    @Transactional
    public void pollAndExecuteOne() {
        Optional<SpatialQueryDao.ClaimedRun> claimed = spatialDao.claimNextQueuedSatelliteRun();
        if (claimed.isEmpty()) return;
        SpatialQueryDao.ClaimedRun c = claimed.get();
        log.info("executing satellite run {} for farm {}", c.runId(), c.farmId());
        satelliteService.executeRun(c.farmId(), c.runId());
    }
}
