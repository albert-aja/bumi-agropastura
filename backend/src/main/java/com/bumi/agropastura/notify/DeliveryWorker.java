package com.bumi.agropastura.notify;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sends pending push rows. Rows are claimed in a short transaction ({@code for update skip locked}, then
 * {@code next_attempt_at} moved 2 minutes ahead so no other worker takes them) and sent outside any transaction.
 */
@Slf4j
@Component
public class DeliveryWorker {

    static final int MAX_ATTEMPTS = 5;
    static final int BACKOFF_SECONDS = 30;   // doubles on every failed attempt
    private static final int LEASE_MINUTES = 2;
    private static final int BATCH = 20;

    private record Claimed(UUID id, UUID farmId, String token, String title, String body, String route,
                           int attempts) {
    }

    private final JdbcTemplate jdbc;
    private final PushClient push;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled;

    public DeliveryWorker(JdbcTemplate jdbc, PushClient push, PlatformTransactionManager txm, Clock clock,
                          @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.push = push;
        this.tx = new TransactionTemplate(txm);
        this.clock = clock;
        this.enabled = enabled;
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

        List<Claimed> claimed = tx.execute(s -> {
            List<Claimed> rows = jdbc.query("""
                    select id, farm_id, address, title, body, route, attempts from notification_deliveries
                    where status = 'pending' and channel = 'push' and next_attempt_at <= ? and expires_at > ?
                    order by next_attempt_at, id limit ?
                    for update skip locked""",
                    (rs, i) -> new Claimed(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                            rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7)),
                    now, now, BATCH);
            for (Claimed r : rows) {
                jdbc.update("update notification_deliveries set next_attempt_at = ? where id = ?",
                        now.plusMinutes(LEASE_MINUTES), r.id());
            }
            return rows;
        });
        if (claimed == null) return 0;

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
            tx.executeWithoutResult(s -> record(r, res, err, OffsetDateTime.now(clock)));
        }
        return claimed.size();
    }

    private void record(Claimed r, PushClient.PushResult result, String error, OffsetDateTime now) {
        int attempts = r.attempts() + 1;
        switch (result) {
            case SENT -> jdbc.update("update notification_deliveries set status = 'sent', attempts = ?,"
                    + " last_error = null where id = ?", attempts, r.id());
            case TOKEN_GONE -> {
                jdbc.update("update notification_deliveries set status = 'failed', attempts = ?,"
                        + " last_error = 'TOKEN_GONE' where id = ?", attempts, r.id());
                jdbc.update("delete from push_tokens where token = ?", r.token());
            }
            case RETRY -> {
                if (attempts >= MAX_ATTEMPTS) {
                    jdbc.update("update notification_deliveries set status = 'failed', attempts = ?, last_error = ?"
                            + " where id = ?", attempts, error == null ? "RETRY" : error, r.id());
                } else {
                    jdbc.update("update notification_deliveries set attempts = ?, next_attempt_at = ?,"
                                    + " last_error = ? where id = ?", attempts,
                            now.plusSeconds((long) BACKOFF_SECONDS << (attempts - 1)),
                            error == null ? "RETRY" : error, r.id());
                }
            }
        }
    }
}
