package com.bumi.agropastura.cropprotection;

import com.bumi.agropastura.cropprotection.CropProtectionDtos.WaitingDaysResolution;
import com.bumi.agropastura.dto.CoreOpsDtos.TreatmentDto;
import com.bumi.agropastura.dto.CoreOpsDtos.TreatmentRequest;
import com.bumi.agropastura.lots.ProductionLotService;
import com.bumi.agropastura.service.AlertService;
import com.bumi.agropastura.service.CropTreatmentService;
import com.bumi.agropastura.service.IdempotencyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PhiCatalogAndHoldUnitTest {

    @Test
    void resolveWaitingDays_prefersCropSpecificOverride_caseInsensitive() {
        WaitingDaysResolution res = CropProtectionCatalogService.resolveWaitingDays(
                14, 24, Map.of("CHILI", 7, "CORN", 10), true, "chili");

        assertEquals(7, res.phiDays());
        assertEquals(24, res.reiHours());
        assertTrue(res.matchedCropOverride());
        assertTrue(res.isPlaceholder());
    }

    @Test
    void resolveWaitingDays_fallsBackToDefault_andPreservesNullRei() {
        WaitingDaysResolution res = CropProtectionCatalogService.resolveWaitingDays(
                14, null, Map.of("CHILI", 7), false, "TOMATO");

        assertEquals(14, res.phiDays());
        assertNull(res.reiHours());
        assertFalse(res.matchedCropOverride());
        assertFalse(res.isPlaceholder());
    }

    @Test
    void resolveWaitingDays_blankCropCode_usesDefault() {
        WaitingDaysResolution res = CropProtectionCatalogService.resolveWaitingDays(
                21, 12, Map.of("CHILI", 7), true, "   ");

        assertEquals(21, res.phiDays());
        assertEquals(12, res.reiHours());
        assertFalse(res.matchedCropOverride());
        assertTrue(res.isPlaceholder());
    }

    @Test
    void cropTreatment_explicitPhiDaysOverridesCatalogDefault_withoutMutatingCatalog() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AlertService alerts = mock(AlertService.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        ProductionLotService lots = mock(ProductionLotService.class);
        CropProtectionCatalogService catalog = mock(CropProtectionCatalogService.class);

        com.bumi.agropastura.inventory.InventoryService inventory = mock(com.bumi.agropastura.inventory.InventoryService.class);
        ResistanceRotationService rotation = mock(ResistanceRotationService.class);
        CropTreatmentService service = new CropTreatmentService(jdbc, alerts, idempotency, lots, catalog, rotation, inventory, new ObjectMapper());

        UUID farmId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID treatmentId = UUID.randomUUID();
        OffsetDateTime appliedAt = OffsetDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneOffset.UTC);

        when(idempotency.executeAtomic(eq(farmId), eq(userId), eq("crop-treatments"), any(), any(), eq(201), any(), eq(TreatmentDto.class)))
                .thenAnswer(inv -> ((Supplier<TreatmentDto>) inv.getArgument(6)).get());
        when(jdbc.queryForObject(eq("select timezone from farms where id = ?"), eq(String.class), eq(farmId)))
                .thenReturn("UTC");
        when(catalog.resolveVersionForTreatment(eq(farmId), eq(versionId), eq(zoneId), eq(LocalDate.of(2026, 6, 1))))
                .thenReturn(new WaitingDaysResolution(14, 24, false, true));
        when(jdbc.queryForObject(startsWith("insert into crop_treatments"), eq(UUID.class), any(Object[].class)))
                .thenReturn(treatmentId);
        when(jdbc.queryForList(startsWith("select id from harvest_reports"), eq(UUID.class), eq(farmId), eq(zoneId), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(List.of());

        // Operator explicitly passes phiDays = 10 (overriding catalog default 14) and leaves reiHours null
        TreatmentRequest req = new TreatmentRequest(
                "Mancozeb 80 WP", null, appliedAt, 10, "label override",
                null, null, null, null, null, null, versionId);

        TreatmentDto dto = service.record(farmId, zoneId, req, userId, "idem-1");

        assertEquals(10, dto.phiDays());
        assertEquals(LocalDate.of(2026, 6, 11), dto.phiUntilDate());
        assertEquals(BigDecimal.valueOf(24), dto.reiHours());
        assertEquals(versionId, dto.productVersionId());
        verify(lots).quarantineLotsForRetroactiveTreatment(
                farmId, zoneId, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 11), treatmentId, userId);
    }

    @Test
    void cropTreatment_missingPhiDaysAndNoCatalog_returns422() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AlertService alerts = mock(AlertService.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        ProductionLotService lots = mock(ProductionLotService.class);
        CropProtectionCatalogService catalog = mock(CropProtectionCatalogService.class);

        com.bumi.agropastura.inventory.InventoryService inventory = mock(com.bumi.agropastura.inventory.InventoryService.class);
        ResistanceRotationService rotation = mock(ResistanceRotationService.class);
        CropTreatmentService service = new CropTreatmentService(jdbc, alerts, idempotency, lots, catalog, rotation, inventory, new ObjectMapper());

        UUID farmId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        OffsetDateTime appliedAt = OffsetDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneOffset.UTC);

        when(idempotency.executeAtomic(eq(farmId), eq(userId), eq("crop-treatments"), any(), any(), eq(201), any(), eq(TreatmentDto.class)))
                .thenAnswer(inv -> ((Supplier<TreatmentDto>) inv.getArgument(6)).get());
        when(jdbc.queryForObject(eq("select timezone from farms where id = ?"), eq(String.class), eq(farmId)))
                .thenReturn("UTC");

        TreatmentRequest req = new TreatmentRequest("Custom Spray", null, appliedAt, null, null);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.record(farmId, zoneId, req, userId, "idem-2"));
        assertEquals(422, ex.getStatusCode().value());
        verifyNoInteractions(lots);
    }

    @Test
    void cropTreatment_omittedPhiDaysWithCatalog_usesResolvedOverride() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AlertService alerts = mock(AlertService.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        ProductionLotService lots = mock(ProductionLotService.class);
        CropProtectionCatalogService catalog = mock(CropProtectionCatalogService.class);

        com.bumi.agropastura.inventory.InventoryService inventory = mock(com.bumi.agropastura.inventory.InventoryService.class);
        ResistanceRotationService rotation = mock(ResistanceRotationService.class);
        CropTreatmentService service = new CropTreatmentService(jdbc, alerts, idempotency, lots, catalog, rotation, inventory, new ObjectMapper());

        UUID farmId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID treatmentId = UUID.randomUUID();
        OffsetDateTime appliedAt = OffsetDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneOffset.UTC);

        when(idempotency.executeAtomic(eq(farmId), eq(userId), eq("crop-treatments"), any(), any(), eq(201), any(), eq(TreatmentDto.class)))
                .thenAnswer(inv -> ((Supplier<TreatmentDto>) inv.getArgument(6)).get());
        when(jdbc.queryForObject(eq("select timezone from farms where id = ?"), eq(String.class), eq(farmId)))
                .thenReturn("UTC");
        when(catalog.resolveVersionForTreatment(eq(farmId), eq(versionId), eq(zoneId), eq(LocalDate.of(2026, 6, 1))))
                .thenReturn(new WaitingDaysResolution(7, null, true, true));
        when(jdbc.queryForObject(startsWith("insert into crop_treatments"), eq(UUID.class), any(Object[].class)))
                .thenReturn(treatmentId);
        when(jdbc.queryForList(startsWith("select id from harvest_reports"), eq(UUID.class), eq(farmId), eq(zoneId), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(List.of());

        TreatmentRequest req = new TreatmentRequest(
                "Azoxystrobin 250 SC", null, appliedAt, null, null,
                null, null, null, null, null, null, versionId);

        TreatmentDto dto = service.record(farmId, zoneId, req, userId, "idem-3");

        assertEquals(7, dto.phiDays());
        assertNull(dto.reiHours());
        assertEquals(LocalDate.of(2026, 6, 8), dto.phiUntilDate());
        verify(lots).quarantineLotsForRetroactiveTreatment(
                farmId, zoneId, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 8), treatmentId, userId);
    }

    @Test
    void productionLotService_retroactivePropagation_appendsIdempotentHoldToLinkedInvLot() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ProductionLotService service = new ProductionLotService(jdbc, null);

        UUID farmId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID treatmentId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID rootLotId = UUID.randomUUID();
        UUID childLotId = UUID.randomUUID();
        UUID invLotId = UUID.randomUUID();
        LocalDate applied = LocalDate.of(2026, 6, 1);
        LocalDate until = LocalDate.of(2026, 6, 15);

        when(jdbc.queryForList(startsWith("select id from trace_lots"), eq(UUID.class),
                eq(farmId), eq(zoneId), eq(Date.valueOf(applied)), eq(Date.valueOf(until))))
                .thenReturn(List.of(rootLotId));
        when(jdbc.queryForList(startsWith("with recursive roots"), eq(UUID.class),
                eq(farmId), eq(zoneId), eq(Date.valueOf(applied)), eq(Date.valueOf(until)), eq(farmId)))
                .thenReturn(List.of(rootLotId, childLotId));
        when(jdbc.queryForList(startsWith("select distinct inv_lot_id from inv_lot_trace_links"), eq(UUID.class),
                eq(farmId), eq(rootLotId), eq(childLotId)))
                .thenReturn(List.of(invLotId));
        when(jdbc.queryForObject(startsWith("select count(*) from inv_lot_hold_events"), eq(Integer.class),
                eq(invLotId), eq(treatmentId)))
                .thenReturn(0);

        service.quarantineLotsForRetroactiveTreatment(farmId, zoneId, applied, until, treatmentId, actorId);

        verify(jdbc).update(startsWith("insert into inv_lot_hold_events"),
                eq(farmId), eq(invLotId), contains(treatmentId.toString()), eq(treatmentId), eq(actorId));
    }
}
