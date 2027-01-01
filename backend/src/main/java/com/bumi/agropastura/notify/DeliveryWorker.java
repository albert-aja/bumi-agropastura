package com.bumi.agropastura.notify;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Sends pending push rows. Rows are claimed in a short transaction ({@code for update skip locked}, then
 * {@code next_attempt_at} moved ahead by the lease duration so no other worker takes them) and sent outside
 * any transaction. While a batch is in flight, a lightweight heartbeat extends the lease on unfinished rows
 * so a slow batch cannot be reclaimed and duplicated mid-flight; finalization verifies lease ownership.
 */
@Slf4j
@Component
public class DeliveryWorker {

    static final int MAX_ATTEMPTS = 5;
    static final int BACKOFF_SECONDS = 30;   // doubles on every failed attempt
    static final Duration DEFAULT_LEASE = Duration.ofMinutes(2);
    static final Duration DEFAULT_RENEW_INTERVAL = Duration.ofSeconds(40);
    private static final int BATCH = 20;

    private record Claimed(UUID id, UUID farmId, String token, String title, String body, String route,
                           int attempts, AtomicReference<OffsetDateTime> leaseUntil) {
    }

    private final JdbcTemplate jdbc;
    private final PushClient push;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled;
    private final Duration leaseDuration;
    private final Duration renewInterval;

    @Autowired
    public DeliveryWorker(JdbcTemplate jdbc, PushClient push, PlatformTransactionManager txm, Clock clock,
                          @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this(jdbc, push, txm, clock, enabled, DEFAULT_LEASE, DEFAULT_RENEW_INTERVAL);
    }

    public DeliveryWorker(JdbcTemplate jdbc, PushClient push, PlatformTransactionManager txm, Clock clock,
                          boolean enabled, Duration leaseDuration, Duration renewInterval) {
        this.jdbc = jdbc;
        this.push = push;
        this.tx = new TransactionTemplate(txm);
        this.clock = clock;
        this.enabled = enabled;
        this.leaseDuration = leaseDuration;
        this.renewInterval = renewInterval;
    }

    @Scheduled(fixedDelayString = "PT15S")
    void scheduled() {
        if (enabled) sendOnce();
    }

    /** @return number of rows sent or tried in this pass */
    public int sendOnce() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        tx.executeWithoutResult(s -> jdbc.update("update notification_deliveries set status = 'expired'"
                + " where status = 'pending' and expires_at <= ?", now));
        if (!push.configured()) return 0;

        OffsetDateTime initialLease = now.plus(leaseDuration);
        List<Claimed> claimed = tx.execute(s -> {
            List<Claimed> rows = jdbc.query("""
                    select id, farm_id, address, title, body, route, attempts from notification_deliveries
                    where status = 'pending' and channel = 'push' and next_attempt_at <= ? and expires_at > ?
                    order by next_attempt_at, id limit ?
                    for update skip locked""",
                    (rs, i) -> new Claimed(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                            rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7),
                            new AtomicReference<>(initialLease)),
                    now, now, BATCH);
            for (Claimed r : rows) {
                jdbc.update("update notification_deliveries set next_attempt_at = ? where id = ?",
                        initialLease, r.id());
            }
            return rows;
        });
        if (claimed == null || claimed.isEmpty()) return 0;

        Set<UUID> finished = ConcurrentHashMap.newKeySet();
        ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "delivery-lease-heartbeat");
            t.setDaemon(true);
            return t;
        });
        long periodMs = Math.max(10L, renewInterval.toMillis());
        ScheduledFuture<?> future = heartbeat.scheduleAtFixedRate(
                () -> renewLeases(claimed, finished), periodMs, periodMs, TimeUnit.MILLISECONDS);
        try {
            for (Claimed r : claimed) {
                PushClient.PushResult result;
                String error = null;
                try {
                    result = push.send(r.token(), r.title(), r.body(),
                            Map.of("route", r.route(), "farmId", r.farmId().toString()));
                } catch (RuntimeException e) {
                    log.warn("push {} failed: {}", r.id(), e.toString());
                    result = PushClient.PushResult.RETRY;
                    error = e.getClass().getSimpleName();
                }
                PushClient.PushResult res = result;
                String err = error;
                finished.add(r.id());
                tx.executeWithoutResult(s -> record(r, res, err, OffsetDateTime.now(clock)));
            }
        } finally {
            future.cancel(false);
            heartbeat.shutdown();
        }
        return claimed.size();
    }

    private void renewLeases(List<Claimed> claimed, Set<UUID> finished) {
        try {
            OffsetDateTime newLease = OffsetDateTime.now(clock).plus(leaseDuration);
            tx.executeWithoutResult(s -> {
                for (Claimed r : claimed) {
                    if (finished.contains(r.id())) continue;
                    OffsetDateTime expected = r.leaseUntil().get();
                    if (!newLease.isAfter(expected)) continue;
                    int updated = jdbc.update(
                            "update notification_deliveries set next_attempt_at = ?"
                                    + " where id = ? and status = 'pending' and next_attempt_at = ?",
                            newLease, r.id(), expected);
                    if (updated > 0) {
                        r.leaseUntil().compareAndSet(expected, newLease);
                    }
                }
            });
        } catch (RuntimeException e) {
            log.warn("delivery lease renewal failed: {}", e.toString());
        }
    }

    private void record(Claimed r, PushClient.PushResult result, String error, OffsetDateTime now) {
        int attempts = r.attempts() + 1;
        OffsetDateTime lease = r.leaseUntil().get();
        int updated = switch (result) {
            case SENT -> jdbc.update("update notification_deliveries set status = 'sent', attempts = ?,"
                    + " last_error = null where id = ? and status = 'pending' and next_attempt_at = ?",
                    attempts, r.id(), lease);
            case TOKEN_GONE -> {
                int count = jdbc.update("update notification_deliveries set status = 'failed', attempts = ?,"
                        + " last_error = 'TOKEN_GONE' where id = ? and status = 'pending' and next_attempt_at = ?",
                        attempts, r.id(), lease);
                if (count > 0) {
                    jdbc.update("delete from push_tokens where token = ?", r.token());
                }
                yield count;
            }
            case RETRY -> {
                if (attempts >= MAX_ATTEMPTS) {
                    yield jdbc.update("update notification_deliveries set status = 'failed', attempts = ?, last_error = ?"
                                    + " where id = ? and status = 'pending' and next_attempt_at = ?",
                            attempts, error == null ? "RETRY" : error, r.id(), lease);
                } else {
                    yield jdbc.update("update notification_deliveries set attempts = ?, next_attempt_at = ?,"
                                    + " last_error = ? where id = ? and status = 'pending' and next_attempt_at = ?",
                            attempts, now.plusSeconds((long) BACKOFF_SECONDS << (attempts - 1)),
                            error == null ? "RETRY" : error, r.id(), lease);
                }
            }
        };
        if (updated == 0) {
            log.warn("delivery {} lease expired or reclaimed before finalization (expected lease {})", r.id(), lease);
        }
    }
}
