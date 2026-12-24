package com.bumi.agropastura.inventory;

import com.bumi.agropastura.inventory.FefoAllocator.Allocation;
import com.bumi.agropastura.inventory.FefoAllocator.LotStock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FefoAllocatorTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 23);
    static final UUID OLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID NEW = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID NO_EXPIRY = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    static final UUID BIN = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    @Test
    void takesEarliestExpiryFirst() {
        List<LotStock> stock = List.of(
                new LotStock(NEW, BIN, TODAY.plusDays(90), new BigDecimal("10")),
                new LotStock(OLD, BIN, TODAY.plusDays(10), new BigDecimal("4")));

        List<Allocation> out = FefoAllocator.allocate(stock, new BigDecimal("6"), TODAY);

        assertThat(out).containsExactly(
                new Allocation(OLD, BIN, new BigDecimal("4")),
                new Allocation(NEW, BIN, new BigDecimal("2")));
    }

    @Test
    void noExpiryComesLast() {
        List<LotStock> stock = List.of(
                new LotStock(NO_EXPIRY, BIN, null, new BigDecimal("5")),
                new LotStock(NEW, BIN, TODAY.plusDays(365), new BigDecimal("5")));

        List<Allocation> out = FefoAllocator.allocate(stock, new BigDecimal("3"), TODAY);

        assertThat(out).containsExactly(new Allocation(NEW, BIN, new BigDecimal("3")));
    }

    @Test
    void expiredLotsAreNeverIssued() {
        List<LotStock> stock = List.of(
                new LotStock(OLD, BIN, TODAY.minusDays(1), new BigDecimal("100")),
                new LotStock(NEW, BIN, TODAY, new BigDecimal("2")));

        // expiry day itself is still usable, the day before is not
        assertThat(FefoAllocator.usable(stock, TODAY)).isEqualByComparingTo("2");
        assertThat(FefoAllocator.allocate(stock, new BigDecimal("2"), TODAY))
                .containsExactly(new Allocation(NEW, BIN, new BigDecimal("2")));
    }

    @Test
    void refusesWhenUsableStockIsShort() {
        List<LotStock> stock = List.of(
                new LotStock(OLD, BIN, TODAY.minusDays(5), new BigDecimal("50")),
                new LotStock(NEW, BIN, TODAY.plusDays(5), new BigDecimal("1")));

        assertThatThrownBy(() -> FefoAllocator.allocate(stock, new BigDecimal("2"), TODAY))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void splitsOneLotAcrossBins() {
        UUID binB = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
        List<LotStock> stock = List.of(
                new LotStock(OLD, BIN, TODAY.plusDays(3), new BigDecimal("2")),
                new LotStock(OLD, binB, TODAY.plusDays(3), new BigDecimal("7")));

        List<Allocation> out = FefoAllocator.allocate(stock, new BigDecimal("5"), TODAY);

        assertThat(out).containsExactly(
                new Allocation(OLD, BIN, new BigDecimal("2")),
                new Allocation(OLD, binB, new BigDecimal("3")));
    }
}
