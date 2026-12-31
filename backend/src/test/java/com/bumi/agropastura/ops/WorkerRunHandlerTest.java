package com.bumi.agropastura.ops;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.scheduling.support.ScheduledMethodRunnable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WorkerRunHandlerTest {

    private record Saved(String worker, boolean ok, String error, String runId, int failedItems) {}

    private static class MovableClock extends Clock {
        Instant now = Instant.parse("2026-12-31T00:00:00Z");
        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    private final List<Saved> saved = new ArrayList<>();
    private final MovableClock clock = new MovableClock();
    private boolean storeBroken;
    private final ObservationRegistry registry = ObservationRegistry.create();

    WorkerRunHandlerTest() {
        WorkerRunStore store = new WorkerRunStore(null) {
            @Override
            public void save(String worker, Instant startedAt, Instant finishedAt, boolean ok, String error,
                             String runId, int failedItems) {
                if (storeBroken) throw new IllegalStateException("database down");
                saved.add(new Saved(worker, ok, error, runId, failedItems));
            }
        };
        registry.observationConfig().observationHandler(new WorkerRunHandler(store, clock));
    }

    static class Sample {
        Runnable body = () -> {};
        public void run() { body.run(); }
    }

    private final Sample sample = new Sample();

    private void run() throws Exception {
        new ScheduledMethodRunnable(sample, Sample.class.getMethod("run"), null, () -> registry).run();
    }

    @Test
    void normalRunIsASuccess() throws Exception {
        run();
        assertEquals("Sample.run", saved.get(0).worker());
        assertTrue(saved.get(0).ok());
        assertEquals(0, saved.get(0).failedItems());
    }

    @Test
    void escapedExceptionIsAFailure() {
        sample.body = () -> { throw new IllegalStateException("secret message"); };
        assertThrows(IllegalStateException.class, this::run);
        assertFalse(saved.get(0).ok());
        assertEquals("IllegalStateException", saved.get(0).error());
        assertEquals(1, saved.get(0).failedItems());
    }

    @Test
    void swallowedFailuresMakeTheRunAFailure() throws Exception {
        sample.body = () -> {
            WorkerRun.failed(new IllegalArgumentException("a"));
            WorkerRun.failed(new IllegalArgumentException("b"));
        };
        run();
        assertFalse(saved.get(0).ok());
        assertEquals("IllegalArgumentException", saved.get(0).error());
        assertEquals(2, saved.get(0).failedItems());
    }

    @Test
    void aFailureDoesNotLeakIntoTheNextRunOnTheSameThread() throws Exception {
        sample.body = () -> WorkerRun.failed(new RuntimeException());
        run();
        sample.body = () -> {};
        run();
        assertTrue(saved.get(1).ok());
        assertEquals(0, saved.get(1).failedItems());
    }

    @Test
    void storeFailureNeverReachesTheWorker() {
        storeBroken = true;
        assertDoesNotThrow(this::run);
        assertNull(MDC.get("requestId"));
    }

    @Test
    void fastWorkersWriteAtMostOncePerMinuteButAChangeOfOutcomeIsWrittenAtOnce() throws Exception {
        run();
        clock.now = clock.now.plus(Duration.ofSeconds(15));
        run();
        assertEquals(1, saved.size());
        sample.body = () -> WorkerRun.failed(new RuntimeException());
        run();
        assertEquals(2, saved.size());
        sample.body = () -> {};
        run();
        assertEquals(3, saved.size());
        clock.now = clock.now.plus(Duration.ofMinutes(1));
        run();
        assertEquals(4, saved.size());
    }

    @Test
    void logLinesOfARunCarryItsRunId() throws Exception {
        List<String> seen = new ArrayList<>();
        sample.body = () -> seen.add(MDC.get("requestId"));
        run();
        assertTrue(seen.get(0).matches("job-[0-9a-f]{8}"), seen.get(0));
        assertEquals(seen.get(0), saved.get(0).runId());
        assertNull(MDC.get("requestId"));
    }

    /** Spring logs an escaped exception only after the run has ended, so the run has to log it with its ID. */
    @Test
    void anEscapedExceptionIsLoggedWithItsRunId() {
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(WorkerRunHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>() {
            @Override
            protected void append(ILoggingEvent event) {
                event.getMDCPropertyMap();   // read on the logging thread, before the run removes it
                super.append(event);
            }
        };
        appender.start();
        logger.addAppender(appender);
        try {
            sample.body = () -> { throw new IllegalStateException("escaped-marker"); };
            assertThrows(IllegalStateException.class, this::run);
        } finally {
            logger.detachAppender(appender);
        }
        ILoggingEvent event = appender.list.get(0);
        assertTrue(event.getFormattedMessage().contains("Sample.run"));
        assertEquals(saved.get(0).runId(), event.getMDCPropertyMap().get("requestId"));
        assertTrue(event.getThrowableProxy().getMessage().contains("escaped-marker"));
    }

    @Test
    void reportingOutsideARunDoesNothing() {
        assertDoesNotThrow(() -> WorkerRun.failed(new RuntimeException()));
    }
}
