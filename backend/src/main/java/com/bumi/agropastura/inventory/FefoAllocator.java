package com.bumi.agropastura.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * First-expired-first-out allocation. Pure logic, no database.
 * Order: earliest expiry first, lots without expiry last, then lot and bin id for a stable result.
 * Expired lots are quarantined: they are never allocated.
 */
public final class FefoAllocator {

    private FefoAllocator() {
    }

    /** On hand of one lot in one bin. */
    public record LotStock(UUID lotId, UUID binId, LocalDate expiresOn, BigDecimal onHand) {
    }

    /** Quantity taken from one lot in one bin. */
    public record Allocation(UUID lotId, UUID binId, BigDecimal quantity) {
    }

    /** Stock that may still be issued: on hand of lots that have not expired on {@code today}. */
    public static BigDecimal usable(List<LotStock> stock, LocalDate today) {
        BigDecimal total = BigDecimal.ZERO;
        for (LotStock s : stock) {
            if (isUsable(s, today)) {
                total = total.add(s.onHand());
            }
        }
        return total;
    }

    /**
     * Takes {@code wanted} from usable stock in FEFO order.
     *
     * @throws IllegalStateException when usable stock is smaller than {@code wanted}
     */
    public static List<Allocation> allocate(List<LotStock> stock, BigDecimal wanted, LocalDate today) {
        if (usable(stock, today).compareTo(wanted) < 0) {
            throw new IllegalStateException("not enough usable stock");
        }
        List<LotStock> ordered = new ArrayList<>();
        for (LotStock s : stock) {
            if (isUsable(s, today) && s.onHand().signum() > 0) {
                ordered.add(s);
            }
        }
        ordered.sort(Comparator
                .comparing(LotStock::expiresOn, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LotStock::lotId)
                .thenComparing(LotStock::binId));

        List<Allocation> result = new ArrayList<>();
        BigDecimal remaining = wanted;
        for (LotStock s : ordered) {
            if (remaining.signum() == 0) {
                break;
            }
            BigDecimal take = s.onHand().min(remaining);
            result.add(new Allocation(s.lotId(), s.binId(), take));
            remaining = remaining.subtract(take);
        }
        return result;
    }

    private static boolean isUsable(LotStock s, LocalDate today) {
        return s.expiresOn() == null || !s.expiresOn().isBefore(today);
    }
}
