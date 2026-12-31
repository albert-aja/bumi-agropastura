package com.bumi.agropastura.cropprotection;

import com.bumi.agropastura.cropprotection.CropProtectionCatalogService.ProductVersionResolution;
import com.bumi.agropastura.cropprotection.CropProtectionDtos.WaitingDaysResolution;
import com.bumi.agropastura.dto.CoreOpsDtos.TreatmentDto;
import com.bumi.agropastura.dto.CoreOpsDtos.TreatmentRequest;
import com.bumi.agropastura.inventory.InventoryDtos.AllocationDto;
import com.bumi.agropastura.inventory.InventoryDtos.IssueRequest;
import com.bumi.agropastura.inventory.InventoryDtos.IssueResultDto;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.inventory.InventoryService.IssueLedgerResult;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SprayStockLinkUnitTest {

    @SuppressWarnings("unchecked")
    private CropTreatmentService setup(JdbcTemplate jdbc, IdempotencyService idempotency,
                                       ProductionLotService lots, CropProtectionCatalogService catalog,
                                       InventoryService inventory, UUID farmId, UUID userId) {
        when(idempotency.executeAtomic(eq(farmId), eq(userId), eq("crop-treatments"), any(), any(), eq(201), any(), eq(TreatmentDto.class)))
                .thenAnswer(inv -> ((Supplier<TreatmentDto>) inv.getArgument(6)).get());
        when(jdbc.queryForObject(eq("select timezone from farms where id = ?"), eq(String.class), eq(farmId)))
                .thenReturn("UTC");
        ResistanceRotationService rotation = mock(ResistanceRotationService.class);
        when(rotation.evaluateAndAlertForZoneTreatment(eq(farmId), any(), any())).thenReturn(null);
        return new CropTreatmentService(jdbc, mock(AlertService.class), idempotency, lots, catalog, rotation, inventory, new ObjectMapper());
    }

    @Test
    void linkedStockItem_autoFillsPhiRei_deductsFefo_andReturnsReentryAllowedAt() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        ProductionLotService lots = mock(ProductionLotService.class);
        CropProtectionCatalogService catalog = mock(CropProtectionCatalogService.class);
        InventoryService inventory = mock(InventoryService.class);

        UUID farmId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID cpProductId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID lotId = UUID.randomUUID();
        UUID ledgerId = UUID.randomUUID();
        UUID treatmentId = UUID.randomUUID();
        OffsetDateTime appliedAt = OffsetDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneOffset.UTC);

        CropTreatmentService service = setup(jdbc, idempotency, lots, catalog, inventory, farmId, userId);

        when(jdbc.queryForList(startsWith("select f.organization_id as farm_org_id"), eq(itemId), eq(farmId)))
                .thenReturn(List.of(Map.of(
                        "farm_org_id", orgId,
                        "uom_code", "L",
                        "crop_protection_product_id", cpProductId)));
        when(catalog.resolveLatestVersionForProduct(farmId, cpProductId, zoneId, LocalDate.of(2026, 6, 1)))
                .thenReturn(new ProductVersionResolution(
                        versionId, "Mancozeb 80 WP", "Mancozeb",
                        new WaitingDaysResolution(14, 24, false, true)));
        when(inventory.issueWithLedger(eq(farmId), eq(orgId), eq(userId), any(IssueRequest.class), eq(false)))
                .thenReturn(new IssueLedgerResult(
                        new IssueResultDto(zoneId, List.of(new AllocationDto(lotId, UUID.randomUUID(), new BigDecimal("2.5"), null, null)), null, false),
                        ledgerId));
        when(jdbc.queryForObject(eq("select lot_code from inv_lots where id = ?"), eq(String.class), eq(lotId)))
                .thenReturn("LOT-SPR-01");
        when(jdbc.queryForObject(startsWith("insert into crop_treatments"), eq(UUID.class), any(Object[].class)))
                .thenReturn(treatmentId);
        when(jdbc.queryForList(startsWith("select id from harvest_reports"), eq(UUID.class), eq(farmId), eq(zoneId), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(List.of());

        TreatmentRequest req = new TreatmentRequest(
                "Mancozeb 80 WP", itemId, appliedAt, null, "spray",
                null, null, new BigDecimal("2.5"), null, null, null, null, true);

        TreatmentDto dto = service.record(farmId, zoneId, req, userId, "idem-spray-1");

        assertEquals(14, dto.phiDays());
        assertEquals(LocalDate.of(2026, 6, 15), dto.phiUntilDate());
        assertEquals(BigDecimal.valueOf(24), dto.reiHours());
        assertEquals(appliedAt.plusHours(24), dto.reentryAllowedAt());
        assertEquals(versionId, dto.productVersionId());
        assertEquals(lotId, dto.invLotId());
        assertEquals("LOT-SPR-01", dto.invLotCode());
        assertEquals(ledgerId, dto.invLedgerId());
        assertEquals("L", dto.uomCode());
        verify(inventory).issueWithLedger(eq(farmId), eq(orgId), eq(userId),
                eq(new IssueRequest(itemId, new BigDecimal("2.5"), "zone", zoneId, null)), eq(false));
    }

    @Test
    void deductStock_rejectsHeldLot() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        ProductionLotService lots = mock(ProductionLotService.class);
        CropProtectionCatalogService catalog = mock(CropProtectionCatalogService.class);
        InventoryService inventory = mock(InventoryService.class);

        UUID farmId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID lotId = UUID.randomUUID();
        OffsetDateTime appliedAt = OffsetDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneOffset.UTC);

        CropTreatmentService service = setup(jdbc, idempotency, lots, catalog, inventory, farmId, userId);

        Map<String, Object> itemRow = new HashMap<>();
        itemRow.put("farm_org_id", orgId);
        itemRow.put("uom_code", "L");
        itemRow.put("crop_protection_product_id", null);
        when(jdbc.queryForList(startsWith("select f.organization_id as farm_org_id"), eq(itemId), eq(farmId)))
                .thenReturn(List.of(itemRow));
        when(jdbc.queryForList(startsWith("select item_id, lot_code, expires_on"), eq(lotId), eq(farmId)))
                .thenReturn(List.of(Map.of(
                        "item_id", itemId,
                        "lot_code", "LOT-HELD",
                        "block_reason", "PHI_HOLD")));

        TreatmentRequest req = new TreatmentRequest(
                "Spray", itemId, appliedAt, 7, null,
                lotId, null, BigDecimal.ONE, "L", null, null, null, true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.record(farmId, zoneId, req, userId, "idem-held"));
        assertEquals(409, ex.getStatusCode().value());
        verifyNoInteractions(inventory);
    }

    @Test
    void deductStock_rejectsExpiredLot() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        ProductionLotService lots = mock(ProductionLotService.class);
        CropProtectionCatalogService catalog = mock(CropProtectionCatalogService.class);
        InventoryService inventory = mock(InventoryService.class);

        UUID farmId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID lotId = UUID.randomUUID();
        OffsetDateTime appliedAt = OffsetDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneOffset.UTC);

        CropTreatmentService service = setup(jdbc, idempotency, lots, catalog, inventory, farmId, userId);

        Map<String, Object> itemRow = new HashMap<>();
        itemRow.put("farm_org_id", orgId);
        itemRow.put("uom_code", "L");
        itemRow.put("crop_protection_product_id", null);
        when(jdbc.queryForList(startsWith("select f.organization_id as farm_org_id"), eq(itemId), eq(farmId)))
                .thenReturn(List.of(itemRow));
        Map<String, Object> lotRow = new HashMap<>();
        lotRow.put("item_id", itemId);
        lotRow.put("lot_code", "LOT-EXP");
        lotRow.put("expires_on", Date.valueOf(LocalDate.of(2026, 5, 1)));
        lotRow.put("block_reason", null);
        when(jdbc.queryForList(startsWith("select item_id, lot_code, expires_on"), eq(lotId), eq(farmId)))
                .thenReturn(List.of(lotRow));

        TreatmentRequest req = new TreatmentRequest(
                "Spray", itemId, appliedAt, 7, null,
                lotId, null, BigDecimal.ONE, "L", null, null, null, true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.record(farmId, zoneId, req, userId, "idem-exp"));
        assertEquals(409, ex.getStatusCode().value());
        verifyNoInteractions(inventory);
    }
}
