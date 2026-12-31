package com.bumi.agropastura.security;

import java.util.Set;

/**
 * 4-tier hierarchical ladder: owner > manager > supervisor > field_operator (mirrors role_rank() in SQL).
 * Parallel specialist roles (vet, agronomist) have rank 0: they NEVER satisfy ladder atLeast(...) checks
 * and are granted access only on explicit specialist-enabled endpoints with matching domain scopes.
 */
public enum Role {
    FIELD_OPERATOR(1, "field_operator"),
    SUPERVISOR(2, "supervisor"),
    MANAGER(3, "manager"),
    OWNER(4, "owner"),
    VET(0, "vet"),
    AGRONOMIST(0, "agronomist");

    public static final Set<Role> LADDER_ROLES = Set.of(FIELD_OPERATOR, SUPERVISOR, MANAGER, OWNER);

    private final int rank;
    private final String db;

    Role(int rank, String db) {
        this.rank = rank;
        this.db = db;
    }

    public String db() {
        return db;
    }

    public int rank() {
        return rank;
    }

    public boolean isSpecialist() {
        return rank == 0;
    }

    public boolean atLeast(Role min) {
        if (this.rank == 0 || min.rank == 0) return false;
        return rank >= min.rank;
    }

    public static Role fromDb(String s) {
        for (Role r : values()) if (r.db.equals(s)) return r;
        throw new IllegalArgumentException("unknown role: " + s);
    }

    public static Role max(Role a, Role b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.rank >= b.rank ? a : b;
    }
}
