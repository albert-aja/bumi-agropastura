package com.bumi.agropastura.ops;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.support.ScheduledTaskObservationContext;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records the outcome of every {@code @Scheduled} run. Spring already reports each run to Micrometer, so the
 * workers themselves only have to say when they swallowed a failure ({@link WorkerRun#failed}).
 */
@Slf4j
@Component
public class WorkerRunHandler implements ObservationHandler<ScheduledTaskObservationContext> {

    /** Workers that run every few seconds would otherwise write a row each time. */
    private static final Duration WRITE_EVERY = Duration.ofMinutes(1);

    private record Started(WorkerRun run, Instant at) {}

    private record Written(Instant at, boolean ok) {}

    private final WorkerRunStore store;
    private final Clock clock;
    private final Map<String, Written> written = new ConcurrentHashMap<>();

    @Autowired
    public WorkerRunHandler(WorkerRunStore store) {
        this(store, Clock.systemUTC());
    }

    WorkerRunHandler(WorkerRunStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    public boolean supportsContext(Observation.Context context) {
        return context instanceof ScheduledTaskObservationContext;
    }

    @Override
    public void onStart(ScheduledTaskObservationContext context) {
        WorkerRun run = WorkerRun.open("job-" + UUID.randomUUID().toString().substring(0, 8));
        MDC.put(RequestIdFilter.MDC_KEY, run.id());
        context.put(Started.class, new Started(run, clock.instant()));
    }

    @Override
    public void onStop(ScheduledTaskObservationContext context) {
        Started started = context.get(Started.class);
        if (started == null) return;
        try {
            // Spring logs an escaped exception only after this, when the run ID is gone
            if (context.getError() != null) log.error("Worker {} failed", name(context), context.getError());
            record(context, started);
        } catch (RuntimeException e) {
            log.warn("Could not record a worker run", e);
        } finally {
            WorkerRun.close();
            MDC.remove(RequestIdFilter.MDC_KEY);
        }
    }

    private static String name(ScheduledTaskObservationContext context) {
        return context.getMethod().getDeclaringClass().getSimpleName() + "." + context.getMethod().getName();
    }

    private void record(ScheduledTaskObservationContext context, Started started) {
        String worker = name(context);
        Throwable escaped = context.getError();
        int failures = started.run().failures() + (escaped == null ? 0 : 1);
        boolean ok = failures == 0;
        Instant now = clock.instant();
        Written last = written.get(worker);
        if (last != null && last.ok() == ok && now.isBefore(last.at().plus(WRITE_EVERY))) return;
        String error = escaped != null ? escaped.getClass().getSimpleName() : started.run().error();
        store.save(worker, started.at(), now, ok, error, started.run().id(), failures);
        written.put(worker, new Written(now, ok));
    }
}
