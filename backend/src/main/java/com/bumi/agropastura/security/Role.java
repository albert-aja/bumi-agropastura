package com.bumi.agropastura.security;

/** Hierarchical: owner > manager > supervisor > field_operator. Mirrors role_rank() in SQL. */
public enum Role {
    FIELD_OPERATOR(1, "field_operator"),
    SUPERVISOR(2, "supervisor"),
    MANAGER(3, "manager"),
    OWNER(4, "owner");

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

    public boolean atLeast(Role min) {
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
