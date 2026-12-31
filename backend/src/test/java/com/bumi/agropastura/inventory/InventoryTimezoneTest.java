package com.bumi.agropastura.inventory;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.fertilizer.AutomatedNpkFeedService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies farm timezone resolution for expiry checks (D12):
 * at 23:30 UTC it is already 06:30 WIB the next calendar day in Asia/Jakarta (UTC+7),
 * so a lot expiring on the UTC date is already expired in Jakarta.
 */
class InventoryTimezoneTest {

    @Test
    void farmTodayUsesFarmTimezoneNotServerUtcClock() {
        UUID farmId = UUID.fromString("c0000000-0000-0000-0000-000000000001");
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class), eq(farmId)))
                .thenReturn(List.of("Asia/Jakarta"));

        InventoryService service = new InventoryService(
                jdbc, mock(DomainEventPublisher.class), mock(AutomatedNpkFeedService.class));
        // 2026-12-30T23:30:00Z == 2026-12-31T06:30:00+07:00
        service.clock = Clock.fixed(Instant.parse("2026-12-30T23:30:00Z"), ZoneOffset.UTC);

        assertEquals(LocalDate.of(2026, 12, 31), service.farmToday(farmId));
    }

    @Test
    void lotExpiringYesterdayInJakartaIsUnusableAt2330Utc() {
        UUID farmId = UUID.fromString("c0000000-0000-0000-0000-000000000001");
        UUID lotId = UUID.fromString("d0000000-0000-0000-0000-000000000001");
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class), eq(farmId)))
                .thenReturn(List.of("Asia/Jakarta"));

        InventoryService service = new InventoryService(
                jdbc, mock(DomainEventPublisher.class), mock(AutomatedNpkFeedService.class));
        service.clock = Clock.fixed(Instant.parse("2026-12-30T23:30:00Z"), ZoneOffset.UTC);

        FefoAllocator.LotStock expiringOnUtcDate = new FefoAllocator.LotStock(
                lotId, null, LocalDate.of(2026, 12, 30), java.math.BigDecimal.TEN);
        // Expiry check uses farmToday(farmId) = 2026-12-31, so 2026-12-30 is already expired.
        java.math.BigDecimal usable = FefoAllocator.usable(List.of(expiringOnUtcDate), service.farmToday(farmId));
        assertEquals(0, usable.compareTo(java.math.BigDecimal.ZERO));
    }
}
