package com.bumi.agropastura.cycles;

/** The six kinds of production cycle / block scorecard. */
public enum CycleType {
    AQUA_COHORT("aqua_cohort", "aquaculture", "aquaculture"),
    BATCH("batch", "crop", "crop_plantation"),
    HERD("herd", "livestock", "livestock"),
    HORT_CYCLE("hort_cycle", "crop", "horticulture_hydroponics"),
    BIOCONVERSION_BATCH("bioconversion_batch", "bioconversion", "bioconversion_substrate"),
    PALM_BLOCK("palm_block", "crop", "crop_plantation");

    private final String dbValue;
    private final String scope;
    private final String moduleKey;

    CycleType(String dbValue, String scope, String moduleKey) {
        this.dbValue = dbValue;
        this.scope = scope;
        this.moduleKey = moduleKey;
    }

    public String dbValue() {
        return dbValue;
    }

    /** Farm domain scope a user needs. */
    public String scope() {
        return scope;
    }

    /** Organization module that must be switched on. */
    public String moduleKey() {
        return moduleKey;
    }

    /** The cycle type whose profiles are of this kind. */
    static CycleType fromProfileKind(String kind) {
        return switch (kind) {
            case "crop" -> BATCH;
            case "species" -> HERD;
            case "aqua" -> AQUA_COHORT;
            default -> throw new IllegalArgumentException("unknown profile kind: " + kind);
        };
    }

    static CycleType fromDb(String value) {
        for (CycleType type : values()) {
            if (type.dbValue.equals(value)) return type;
        }
        throw new IllegalArgumentException("unknown cycle type: " + value);
    }
}
