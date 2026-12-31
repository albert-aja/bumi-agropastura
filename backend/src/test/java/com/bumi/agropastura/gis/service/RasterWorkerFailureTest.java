package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.ops.WorkerRunHandler;
import com.bumi.agropastura.ops.WorkerRunStore;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.support.ScheduledMethodRunnable;
import org.springframework.transaction.PlatformTransactionManager;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A claim that fails on the raster thread leaves no queue record, so the next poll has to report it. */
class RasterWorkerFailureTest {

    private final SpatialQueryDao dao = mock(SpatialQueryDao.class);
    private final WorkerRunStore store = mock(WorkerRunStore.class);
    private final ObservationRegistry registry = ObservationRegistry.create();

    /** As the raster executor does: the task's exception never reaches the thread that polls. */
    private static void onAnotherThread(Runnable task) {
        Thread thread = new Thread(task);
        thread.setUncaughtExceptionHandler((t, e) -> {});
        thread.start();
        try {
            thread.join();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private void pollTwice(Object worker) throws Exception {
        registry.observationConfig().observationHandler(new WorkerRunHandler(store));
        ScheduledMethodRunnable poll = new ScheduledMethodRunnable(
                worker, worker.getClass().getMethod("pollAndExecuteOne"), null, () -> registry);
        poll.run();
        poll.run();
    }

    private void verifyFailureRecorded(String worker) {
        verify(store).save(eq(worker), any(), any(), eq(false), eq("IllegalStateException"), anyString(), eq(1));
    }

    @Test
    void terrainClaimFailureIsReported() throws Exception {
        when(dao.claimNextQueuedTerrainRun()).thenThrow(new IllegalStateException("claim failed"));
        pollTwice(new TerrainWorker(dao, mock(GisTerrainService.class), mock(PlatformTransactionManager.class),
                RasterWorkerFailureTest::onAnotherThread));
        verifyFailureRecorded("TerrainWorker.pollAndExecuteOne");
    }

    @Test
    void satelliteClaimFailureIsReported() throws Exception {
        when(dao.claimNextQueuedSatelliteRun()).thenThrow(new IllegalStateException("claim failed"));
        pollTwice(new SatelliteWorker(dao, mock(GisSatelliteService.class), mock(PlatformTransactionManager.class),
                RasterWorkerFailureTest::onAnotherThread));
        verifyFailureRecorded("SatelliteWorker.pollAndExecuteOne");
    }
}
