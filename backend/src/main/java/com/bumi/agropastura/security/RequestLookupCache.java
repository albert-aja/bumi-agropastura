package com.bumi.agropastura.security;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Memoizes authorization lookups (farm, organization membership, farm membership) for the lifetime of one
 * HTTP request. {@link RequestLookupCacheFilter} opens the scope and always closes it in a finally block, so
 * nothing survives into the next request: revocations and scope edits apply immediately.
 * Outside a request (scheduled workers, direct service calls) no scope is open and every call goes to the database.
 * Absent rows (null) are never cached, so a row created later in the same request is still found.
 */
public final class RequestLookupCache {

    private static final ThreadLocal<Map<Object, Object>> SCOPE = new ThreadLocal<>();

    private RequestLookupCache() {}

    public static void begin() {
        SCOPE.set(new HashMap<>());
    }

    public static void end() {
        SCOPE.remove();
    }

    public static boolean active() {
        return SCOPE.get() != null;
    }

    @SuppressWarnings("unchecked")
    public static <T> T get(Object key, Supplier<T> loader) {
        Map<Object, Object> scope = SCOPE.get();
        if (scope == null) return loader.get();
        Object hit = scope.get(key);
        if (hit != null) return (T) hit;
        T value = loader.get();
        if (value != null) scope.put(key, value);
        return value;
    }
}
