package com.bumi.agropastura.security;

import java.util.UUID;

/**
 * Per-request authenticated user UUID propagated to Postgres via {@code set_config('request.jwt.claim.sub', ...)}
 * for defense-in-depth RLS enforcement alongside {@link FarmAccessGuard}.
 */
public final class TenantContext {
    private static final ThreadLocal<UUID> USER_ID = new ThreadLocal<>();

    private TenantContext() {}

    public static void setUserId(UUID userId) {
        if (userId == null) {
            USER_ID.remove();
        } else {
            USER_ID.set(userId);
        }
    }

    public static UUID currentUserId() {
        return USER_ID.get();
    }

    public static void clear() {
        USER_ID.remove();
    }
}
