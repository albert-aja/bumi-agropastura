package com.bumi.agropastura.coldchain;

import com.bumi.agropastura.service.ConflictException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.UUID;

/** What a cold lot can still get back: everything taken out of it, less what was already given back. */
public final class ColdLotBalance {

    private ColdLotBalance() {}

    /** Call with the lot row locked, so two reversals cannot both use the same kilograms. */
    public static BigDecimal removedKg(JdbcTemplate jdbc, UUID lotId) {
        return jdbc.queryForObject("select coalesce(-sum(quantity_kg) filter (where quantity_kg < 0), 0)"
                + " - coalesce(sum(quantity_kg) filter (where quantity_kg > 0"
                + "   and movement_type in ('REVERSAL', 'RETURN_IN')), 0)"
                + " from cold_lot_movements where lot_id = ?", BigDecimal.class, lotId);
    }

    static void requireGiveBack(JdbcTemplate jdbc, UUID lotId, BigDecimal quantityKg) {
        BigDecimal left = removedKg(jdbc, lotId).max(BigDecimal.ZERO);
        if (quantityKg.compareTo(left) > 0) {
            throw new ConflictException("COLD_REVERSAL_EXCEEDS_REMOVED: a reversal cannot add back more than was"
                    + " taken from this lot; " + left.stripTrailingZeros().toPlainString() + " kg is left");
        }
    }
}
