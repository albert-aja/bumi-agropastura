package com.bumi.agropastura.ops;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.config.Task;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Says for each scheduled worker whether it is doing its work. The list and the intervals come from Spring's own
 * task list, so there is no second list to maintain; with workers switched off it is empty.
 */
@Component
public class WorkerHealth {

    public record WorkerStatus(String worker, String state, Instant lastSuccessAt, Instant lastFailureAt,
                               String lastError, int failedItems) {}

    private static final Duration CACHE_TTL = Duration.ofSeconds(30);
    private static final Duration GRACE = Duration.ofMinutes(10);

    private record Cached(Instant at, List<WorkerStatus> statuses) {}

    private final WorkerRunStore store;
    private final Supplier<Stream<ScheduledTaskHolder>> holders;
    private final MeterRegistry registry;
    private final Clock clock;
    private final AtomicReference<Cached> cache = new AtomicReference<>();

    @Autowired
    public WorkerHealth(WorkerRunStore store, ObjectProvider<ScheduledTaskHolder> holders, MeterRegistry registry) {
        this(store, holders::orderedStream, registry, Clock.systemUTC());
    }

    WorkerHealth(WorkerRunStore store, Supplier<Stream<ScheduledTaskHolder>> holders, MeterRegistry registry,
                 Clock clock) {
        this.store = store;
        this.holders = holders;
        this.registry = registry;
        this.clock = clock;
    }

    public List<WorkerStatus> statuses() {
        Instant now = clock.instant();
        Cached cached = cache.get();
        if (cached != null && now.isBefore(cached.at().plus(CACHE_TTL))) return cached.statuses();
        Map<String, Duration> intervals = intervals();
        Map<String, WorkerRunStore.Row> rows = intervals.isEmpty() ? Map.of()
                : store.all().stream().collect(Collectors.toMap(WorkerRunStore.Row::worker, Function.identity()));
        List<WorkerStatus> statuses = intervals.entrySet().stream()
                .map(e -> status(e.getKey(), e.getValue(), rows.get(e.getKey()), now))
                .toList();
        cache.set(new Cached(now, statuses));
        return statuses;
    }

    @EventListener(ApplicationReadyEvent.class)
    void registerGauges() {
        for (String worker : intervals().keySet()) {
            Gauge.builder("bumi.worker.seconds_since_success", this, h -> h.secondsSinceSuccess(worker))
                    .description("Seconds since the worker last succeeded (-1 if it never has)")
                    .tag("worker", worker)
                    .register(registry);
            Gauge.builder("bumi.worker.failing", this, h -> h.failing(worker))
                    .description("1 when the worker's last run failed")
                    .tag("worker", worker)
                    .register(registry);
        }
    }

    private double secondsSinceSuccess(String worker) {
        return statuses().stream()
                .filter(s -> s.worker().equals(worker) && s.lastSuccessAt() != null)
                .map(s -> (double) Duration.between(s.lastSuccessAt(), clock.instant()).toSeconds())
                .findFirst().orElse(OperationalMetrics.NO_VALUE_SENTINEL);
    }

    private double failing(String worker) {
        return statuses().stream().anyMatch(s -> s.worker().equals(worker) && s.state().equals("FAILING")) ? 1 : 0;
    }

    private static WorkerStatus status(String worker, Duration interval, WorkerRunStore.Row row, Instant now) {
        if (row == null) return new WorkerStatus(worker, "WAITING", null, null, null, 0);
        boolean failing = row.lastFailureAt() != null
                && (row.lastSuccessAt() == null || row.lastFailureAt().isAfter(row.lastSuccessAt()));
        String state = failing ? "FAILING"
                : now.isAfter(row.lastSuccessAt().plus(interval.multipliedBy(2)).plus(GRACE)) ? "OVERDUE" : "OK";
        return new WorkerStatus(worker, state, row.lastSuccessAt(), row.lastFailureAt(), row.lastError(),
                row.failedItems());
    }

    /** By worker name, in name order. */
    private Map<String, Duration> intervals() {
        Map<String, Duration> intervals = new java.util.TreeMap<>();
        holders.get().flatMap(holder -> holder.getScheduledTasks().stream())
                .map(ScheduledTask::getTask)
                .forEach(task -> {
                    Duration interval = interval(task);
                    if (interval != null) intervals.put(name(task), interval);
                });
        return new LinkedHashMap<>(intervals);
    }

    private Duration interval(Task task) {
        if (task instanceof IntervalTask fixed) return fixed.getIntervalDuration();
        if (task instanceof CronTask cron) {
            CronExpression expression = CronExpression.parse(cron.getExpression());
            ZonedDateTime next = expression.next(ZonedDateTime.ofInstant(clock.instant(), clock.getZone()));
            ZonedDateTime after = next == null ? null : expression.next(next);
            return after == null ? null : Duration.between(next, after);
        }
        return null;
    }

    /** A task prints as its method's full name; the worker is the simple class name and the method. */
    private static String name(Task task) {
        String full = task.toString();
        int method = full.lastIndexOf('.');
        String simple = full.substring(full.lastIndexOf('.', method - 1) + 1);
        return simple.substring(simple.lastIndexOf('$') + 1);
    }
}
