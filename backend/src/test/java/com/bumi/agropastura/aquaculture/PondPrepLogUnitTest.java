package com.bumi.agropastura.aquaculture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bumi.agropastura.aquaculture.AquacultureDtos.PondPrepLogDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.PondPrepLogRequest;
import com.bumi.agropastura.lots.ProductionLotService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

class PondPrepLogUnitTest {

    private JdbcTemplate jdbc;
    private AquacultureService service;

    private final UUID farmId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        Clock clock = Clock.fixed(Instant.parse("2026-03-10T08:00:00Z"), ZoneOffset.UTC);
        service = new AquacultureService(
                jdbc,
                clock,
                mock(WaterLimitAlerts.class),
                mock(AquaFeedingService.class),
                mock(ProductionLotService.class),
                mock(com.bumi.agropastura.loss.LossReviewService.class),
                mock(com.bumi.agropastura.events.DomainEventPublisher.class));
    }

    @Test
    void addPondPrepLogRejectsSamePreviousAndNextCohort() {
        UUID cohortId = UUID.randomUUID();
        when(jdbc.queryForList(anyString(), eq(unitId), eq(farmId)))
                .thenReturn(List.of(Map.of("?column?", 1)));

        PondPrepLogRequest req = new PondPrepLogRequest(
                "liming",
                OffsetDateTime.parse("2026-03-09T07:00:00Z"),
                cohortId,
                cohortId,
                new BigDecimal("25.0"),
                "kg",
                null,
                "CaCO3");

        assertThrows(IllegalArgumentException.class,
                () -> service.addPondPrepLog(farmId, unitId, req, userId));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void addPondPrepLogDeniesForeignWaterUnit() {
        when(jdbc.queryForList(anyString(), eq(unitId), eq(farmId)))
                .thenReturn(List.of());

        PondPrepLogRequest req = new PondPrepLogRequest(
                "drying",
                OffsetDateTime.parse("2026-03-09T07:00:00Z"),
                null,
                null,
                null,
                null,
                null,
                null);

        assertThrows(AccessDeniedException.class,
                () -> service.addPondPrepLog(farmId, unitId, req, userId));
    }

    @Test
    void addPondPrepLogRejectsCohortNotOnWaterUnit() {
        UUID foreignCohort = UUID.randomUUID();
        when(jdbc.queryForList(anyString(), eq(unitId), eq(farmId)))
                .thenReturn(List.of(Map.of("?column?", 1)));
        when(jdbc.queryForList(anyString(), eq(foreignCohort), eq(farmId), eq(unitId)))
                .thenReturn(List.of());

        PondPrepLogRequest req = new PondPrepLogRequest(
                "disinfection",
                OffsetDateTime.parse("2026-03-09T07:00:00Z"),
                foreignCohort,
                null,
                new BigDecimal("10"),
                "L",
                null,
                null);

        assertThrows(IllegalArgumentException.class,
                () -> service.addPondPrepLog(farmId, unitId, req, userId));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void addPondPrepLogPreservesNullsAndTrimsText() {
        when(jdbc.queryForList(anyString(), eq(unitId), eq(farmId)))
                .thenReturn(List.of(Map.of("?column?", 1)));

        OffsetDateTime performedAt = OffsetDateTime.parse("2026-03-09T07:00:00Z");
        PondPrepLogDto expected = new PondPrepLogDto(
                UUID.randomUUID(), unitId, null, null, "drying", performedAt,
                null, null, null, null, userId, performedAt);
        when(jdbc.queryForObject(anyString(), any(RowMapper.class), any(UUID.class)))
                .thenReturn(expected);

        PondPrepLogRequest req = new PondPrepLogRequest(
                "drying", performedAt, null, null, null, "   ", null, "  ");

        PondPrepLogDto result = service.addPondPrepLog(farmId, unitId, req, userId);
        assertNull(result.quantity());
        assertNull(result.uom());
        assertNull(result.waterExchangePct());
        assertNull(result.notes());

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(anyString(), args.capture());
        assertEquals("drying", args.getValue()[5]);
        assertNull(args.getValue()[7]); // quantity stays null
        assertNull(args.getValue()[8]); // blank uom becomes null
        assertNull(args.getValue()[9]); // water_exchange_pct stays null
        assertNull(args.getValue()[10]); // blank notes becomes null
    }
}
