package com.bumi.agropastura.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory sliding-window limiter for the unauthenticated SMS code routes: at most {@code limit}
 * accepted calls per key within {@link #WINDOW}. Refused calls are not counted. Counts are per server
 * instance and reset on restart.
 */
class OtpThrottle {

    static final Duration WINDOW = Duration.ofMinutes(15);
    private static final long PRUNE_EVERY_CALLS = 1024;

    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Instant>> hits = new ConcurrentHashMap<>();
    private final AtomicLong calls = new AtomicLong();

    OtpThrottle(Clock clock) {
        this.clock = clock;
    }

    /** Returns empty when allowed, or seconds to wait (at least 1) when throttled. */
    OptionalInt tryTake(String key, int limit) {
        Instant now = clock.instant();
        Instant cutoff = now.minus(WINDOW);
        if (calls.incrementAndGet() % PRUNE_EVERY_CALLS == 0) {
            hits.entrySet().removeIf(e -> {
                Instant last = e.getValue().peekLast();
                return last == null || !last.isAfter(cutoff);
            });
        }
        int[] wait = {0};
        hits.compute(key, (k, old) -> {
            Deque<Instant> times = old == null ? new ArrayDeque<>() : old;
            while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) times.pollFirst();
            if (times.size() < limit) {
                times.addLast(now);
            } else {
                long millis = Duration.between(now, times.peekFirst().plus(WINDOW)).toMillis();
                wait[0] = (int) Math.max(1, (millis + 999) / 1000);
            }
            return times;
        });
        return wait[0] == 0 ? OptionalInt.empty() : OptionalInt.of(wait[0]);
    }
}
