package com.bumi.agropastura.fire;

import com.bumi.agropastura.notify.DeliveryWorker;
import com.bumi.agropastura.notify.PushClient.PushResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class DeliveryWorkerTest extends FireTestBase {

    @Autowired DeliveryWorker worker;

    private UUID owner;

    private UUID row(String token, Instant expires) {
        if (owner == null) {
            owner = UUID.randomUUID();
            jdbc.update("insert into auth.users(id) values (?)", owner);
        }
        jdbc.update("insert into push_tokens (token, user_id, platform, locale) values (?,?,'android','en')"
                + " on conflict do nothing", token, owner);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into notification_deliveries (id, event_id, farm_id, user_id, channel, address, title,"
                        + " body, route, next_attempt_at, expires_at) values (?,?,?,?,'push',?,'t','b','/fire',?,?)",
                id, UUID.randomUUID(), farm.getId(), owner, token, NOW.atOffset(ZoneOffset.UTC),
                expires.atOffset(ZoneOffset.UTC));
        return id;
    }

    private UUID row(String token) {
        return row(token, NOW.plusSeconds(3600));
    }

    private Map<String, Object> get(UUID id) {
        return jdbc.queryForMap("select status, attempts, next_attempt_at, last_error from notification_deliveries"
                + " where id = ?", id);
    }

    private Instant next(UUID id) {
        return ((java.sql.Timestamp) get(id).get("next_attempt_at")).toInstant();
    }

    @Test
    void sentOnce() {
        UUID id = row("a");
        assertEquals(1, worker.sendOnce());
        assertEquals(0, worker.sendOnce());
        assertEquals(List.of("a"), push.sent);
        assertEquals("sent", get(id).get("status"));
        assertEquals(1, get(id).get("attempts"));
    }

    @Test
    void retryBacksOffThirtySecondsDoublingAndFailsAfterFive() {
        UUID id = row("a", NOW.plusSeconds(86_400));
        push.answers.put("a", PushResult.RETRY);
        long[] waits = {30, 60, 120, 240};
        for (long wait : waits) {
            Instant before = clock.now;
            worker.sendOnce();
            assertEquals("pending", get(id).get("status"));
            assertEquals(before.plusSeconds(wait), next(id));
            clock.now = next(id).minusSeconds(1);
            assertEquals(0, worker.sendOnce(), "not due yet");
            clock.now = next(id);
        }
        worker.sendOnce();
        assertEquals("failed", get(id).get("status"));
        assertEquals(5, get(id).get("attempts"));
        assertEquals(5, push.sent.size());
    }

    @Test
    void goneTokenIsDeleted() {
        UUID id = row("dead");
        push.answers.put("dead", PushResult.TOKEN_GONE);
        worker.sendOnce();
        assertEquals("failed", get(id).get("status"));
        assertEquals("TOKEN_GONE", get(id).get("last_error"));
        assertEquals(0, jdbc.queryForObject("select count(*) from push_tokens where token = 'dead'", Integer.class));
    }

    @Test
    void pastExpiryIsExpiredAndNotSent() {
        UUID id = row("a", NOW.minusSeconds(1));
        worker.sendOnce();
        assertEquals("expired", get(id).get("status"));
        assertTrue(push.sent.isEmpty());
    }

    @Test
    void withoutFirebaseRowsWaitAndThenExpire() {
        UUID id = row("a", NOW.plusSeconds(60));
        push.configured = false;
        assertEquals(0, worker.sendOnce());
        assertEquals("pending", get(id).get("status"));
        clock.now = NOW.plusSeconds(60);
        worker.sendOnce();
        assertEquals("expired", get(id).get("status"));
        assertTrue(push.sent.isEmpty());
    }

    @Test
    void aSecondWorkerDoesNotTakeClaimedRows() {
        row("a");
        row("b");
        int[] second = {-1};
        push.during = () -> {
            if (second[0] < 0) second[0] = worker.sendOnce();
        };
        worker.sendOnce();
        assertEquals(0, second[0]);
        assertEquals(2, push.sent.size());
        assertEquals(2, push.sent.stream().distinct().count());
    }

    @Test
    void oneFailingRowDoesNotStopTheRest() {
        UUID bad = row("bad"), good = row("good");
        push.throwing.add("bad");
        assertEquals(2, worker.sendOnce());
        assertEquals("sent", get(good).get("status"));
        assertEquals("pending", get(bad).get("status"));
        assertEquals("IllegalStateException", get(bad).get("last_error"));
    }

    @Test
    void fireMessageGoesAllTheWayToThePhone() throws Exception {
        UUID boss = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", boss);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?,?,'owner')",
                org.getId(), boss);
        jdbc.update("insert into push_tokens (token, user_id, platform, locale) values ('boss-phone',?,'android','id')",
                boss);
        firms.bySource.put(SNPP, List.of(spot(SNPP, 3, "high", NOW.minusSeconds(600))));
        hotspotService.sync(farm.getId());
        dispatcher.dispatchOnce(100);
        worker.sendOnce();
        assertEquals(List.of("boss-phone"), push.sent);
    }

    @Autowired HotspotSyncService hotspotService;
    @Autowired com.bumi.agropastura.events.OutboxDispatcher dispatcher;
}
