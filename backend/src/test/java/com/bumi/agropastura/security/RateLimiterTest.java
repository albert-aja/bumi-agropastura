package com.bumi.agropastura.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class RateLimiterTest {

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-28T00:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void enforcesPerMinuteLimitAndRefills() {
        MutableClock clock = new MutableClock();
        RateLimiter limiter = new RateLimiter(3, clock);

        assertTrue(limiter.tryTake("u1").isEmpty());
        assertTrue(limiter.tryTake("u1").isEmpty());
        assertTrue(limiter.tryTake("u1").isEmpty());

        OptionalInt wait = limiter.tryTake("u1");
        assertTrue(wait.isPresent());
        assertEquals(20, wait.getAsInt());

        // Another key is unaffected.
        assertTrue(limiter.tryTake("u2").isEmpty());

        clock.advance(Duration.ofSeconds(20));
        assertTrue(limiter.tryTake("u1").isEmpty());
    }

    @Test
    void zeroDisablesLimiting() {
        RateLimiter limiter = new RateLimiter(0, new MutableClock());
        for (int i = 0; i < 50; i++) {
            assertTrue(limiter.tryTake("u1").isEmpty());
        }
    }

    @Test
    void prunesKeysUnusedForTenMinutes() {
        MutableClock clock = new MutableClock();
        RateLimiter limiter = new RateLimiter(10, clock);

        assertTrue(limiter.tryTake("old").isEmpty());
        clock.advance(Duration.ofMinutes(11));
        assertTrue(limiter.tryTake("fresh").isEmpty());
        limiter.prune(clock.instant());
        assertEquals(1, limiter.size());
    }
}
