package com.bumi.agropastura.security;

import java.util.UUID;
import java.util.function.Supplier;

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

    /**
     * Runs one step as the server itself: no request user, so no restricted database role.
     * Only for writes that happen before the caller has a membership (company setup, invite claim)
     * and only after Java has verified the caller. Call it outside a transaction, because the role
     * is bound when the connection is taken.
     */
    public static <T> T asServer(Supplier<T> step) {
        UUID user = USER_ID.get();
        USER_ID.remove();
        try {
            return step.get();
        } finally {
            setUserId(user);
        }
    }

    public static void clear() {
        USER_ID.remove();
    }
}
