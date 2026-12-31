package com.bumi.agropastura.loss;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.math.BigDecimal;
import java.util.Arrays;

public final class LossDtos {

    private LossDtos() {}

    /** A kind of costly loss; {@link #db()} is the value stored and sent over the API. */
    public enum LossType {
        CATTLE_DEATH("cattle_death"),
        POND_MORTALITY("pond_mortality"),
        HARVEST_WRITEOFF("harvest_writeoff"),
        COLD_SPOILAGE("cold_spoilage");

        private final String db;

        LossType(String db) {
            this.db = db;
        }

        @JsonValue
        public String db() {
            return db;
        }

        @JsonCreator
        public static LossType fromDb(String value) {
            return Arrays.stream(values()).filter(t -> t.db.equals(value)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("unknown loss type: " + value));
        }

        /** Head for cattle and ponds, bunches for harvest. */
        boolean limitedByQuantity() {
            return this != COLD_SPOILAGE;
        }

        boolean limitedByKg() {
            return this == POND_MORTALITY || this == COLD_SPOILAGE;
        }
    }

    /** The limit is reached by the day's total; a null limit does not count. */
    public record LossRuleDto(LossType lossType, boolean enabled, BigDecimal minQuantity, BigDecimal minKg) {}
}
