package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GisRasterExecutorIsolationTest {

    private static PlatformTransactionManager stubTxManager() {
        return new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(org.springframework.transaction.TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        };
    }

    @Test
    void configBuildsBoundedExecutorWithAbortPolicy() {
        GisRasterExecutorConfig cfg = new GisRasterExecutorConfig();
        ThreadPoolTaskExecutor ex = cfg.gisRasterExecutor(1, 2, 4);
        try {
            assertThat(ex.getCorePoolSize()).isEqualTo(1);
            assertThat(ex.getMaxPoolSize()).isEqualTo(2);
            assertThat(ex.getQueueCapacity()).isEqualTo(4);
            assertThat(ex.getThreadNamePrefix()).isEqualTo("gis-raster-");
            assertThat(ex.getThreadPoolExecutor().getRejectedExecutionHandler())
                    .isInstanceOf(ThreadPoolExecutor.AbortPolicy.class);
        } finally {
            ex.shutdown();
        }
    }

    @Test
    void terrainWorkerRunsOnDedicatedExecutorAndRecordsFailureViaRequiresNew() throws Exception {
        SpatialQueryDao dao = mock(SpatialQueryDao.class);
        GisTerrainService service = mock(GisTerrainService.class);
        UUID farmId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        when(dao.claimNextQueuedTerrainRun()).thenReturn(Optional.of(new SpatialQueryDao.ClaimedRun(runId, farmId)));
        org.mockito.Mockito.doThrow(new RuntimeException("dem boom")).when(service).executeClaimedRun(farmId, runId);

        ThreadPoolTaskExecutor ex = new GisRasterExecutorConfig().gisRasterExecutor(1, 1, 2);
        AtomicReference<String> threadName = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Executor spy = r -> ex.execute(() -> {
            threadName.set(Thread.currentThread().getName());
            try {
                r.run();
            } finally {
                done.countDown();
            }
        });
        try {
            TerrainWorker worker = new TerrainWorker(dao, service, stubTxManager(), spy);
            worker.pollAndExecuteOne();
            assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(threadName.get()).startsWith("gis-raster-");
            verify(service).markRunStarted(farmId, runId);
            verify(service).markRunFailed(eq(farmId), eq(runId), eq("dem boom"));
        } finally {
            ex.shutdown();
        }
    }

    @Test
    void satelliteWorkerIgnoresOverlappingPollAndHandlesRejectionWithoutThrowing() {
        SpatialQueryDao dao = mock(SpatialQueryDao.class);
        GisSatelliteService service = mock(GisSatelliteService.class);
        AtomicInteger submitted = new AtomicInteger();

        // Executor that holds the task unexecuted to simulate in-flight work
        Executor holding = r -> submitted.incrementAndGet();
        SatelliteWorker w1 = new SatelliteWorker(dao, service, stubTxManager(), holding);
        w1.pollAndExecuteOne();
        w1.pollAndExecuteOne();
        assertThat(submitted.get()).isEqualTo(1);

        // Saturated executor rejects immediately without bubbling to scheduler thread
        Executor rejecting = r -> {
            throw new RejectedExecutionException("full");
        };
        SatelliteWorker w2 = new SatelliteWorker(dao, service, stubTxManager(), rejecting);
        w2.pollAndExecuteOne(); // must not throw
    }
}

