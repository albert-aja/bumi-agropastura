package com.bumi.agropastura.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory per-key token bucket rate limiter.
 * {@code perMinute <= 0} disables limiting. Keys unused for 10 minutes are pruned.
 */
public class RateLimiter {

    private static final Duration IDLE_TTL = Duration.ofMinutes(10);
    private static final long PRUNE_EVERY_CALLS = 1024;
    private static final int MAX_BUCKETS = 20_000;

    private final int perMinute;
    private final double tokensPerSecond;
    private final Clock clock;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicLong calls = new AtomicLong();

    public RateLimiter(int perMinute, Clock clock) {
        this.perMinute = perMinute;
        this.tokensPerSecond = perMinute > 0 ? perMinute / 60.0 : 0.0;
        this.clock = clock;
    }

    /** Returns empty when allowed, or seconds to wait (>= 1) when throttled. */
    public OptionalInt tryTake(String key) {
        if (perMinute <= 0) return OptionalInt.empty();
        Instant now = clock.instant();
        if (calls.incrementAndGet() % PRUNE_EVERY_CALLS == 0 || buckets.size() >= MAX_BUCKETS) {
            prune(now);
            if (buckets.size() >= MAX_BUCKETS) {
                buckets.entrySet().stream()
                        .min(java.util.Comparator.comparing(e -> e.getValue().lastSeen))
                        .ifPresent(oldest -> buckets.remove(oldest.getKey()));
            }
        }
        int[] waitSeconds = {0};
        buckets.compute(key, (k, b) -> {
            Bucket bucket = (b == null) ? new Bucket(perMinute, now) : b;
            bucket.refill(now, perMinute, tokensPerSecond);
            if (bucket.tokens >= 1.0) {
                bucket.tokens -= 1.0;
                waitSeconds[0] = 0;
            } else {
                double missing = 1.0 - bucket.tokens;
                waitSeconds[0] = Math.max(1, (int) Math.ceil(missing / tokensPerSecond));
            }
            bucket.lastSeen = now;
            return bucket;
        });
        return waitSeconds[0] == 0 ? OptionalInt.empty() : OptionalInt.of(waitSeconds[0]);
    }

    /** Removes keys that have been idle longer than 10 minutes. */
    public void prune(Instant now) {
        Instant cutoff = now.minus(IDLE_TTL);
        buckets.entrySet().removeIf(e -> e.getValue().lastSeen.isBefore(cutoff));
    }

    int size() {
        return buckets.size();
    }

    private static final class Bucket {
        double tokens;
        Instant lastRefill;
        volatile Instant lastSeen;

        Bucket(double tokens, Instant now) {
            this.tokens = tokens;
            this.lastRefill = now;
            this.lastSeen = now;
        }

        void refill(Instant now, double capacity, double ratePerSecond) {
            long millis = Duration.between(lastRefill, now).toMillis();
            if (millis > 0) {
                double added = (millis / 1000.0) * ratePerSecond;
                tokens = Math.min(capacity, tokens + added);
                lastRefill = now;
            }
        }
    }
}
