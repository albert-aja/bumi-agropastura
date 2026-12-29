package com.bumi.agropastura.company;

import com.bumi.agropastura.company.DigestDtos.DigestScheduleDto;
import com.bumi.agropastura.company.DigestExportBuilder.DigestLine;
import com.bumi.agropastura.company.DigestExportBuilder.DigestPayload;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.service.CropTreatmentService;
import com.bumi.agropastura.settings.RuntimeCalcConfig.MachineRiskConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CompanyAnalyticsIspoUnitTest {

    @Test
    void lowStockRespectsNullThresholdAndBoundary() {
        // Null threshold never alerts (zero-vs-missing integrity)
        assertFalse(InventoryService.isLowStock(BigDecimal.ZERO, null));
        assertFalse(InventoryService.isLowStock(new BigDecimal("10"), null));
        // Usable available <= threshold triggers low stock
        assertTrue(InventoryService.isLowStock(new BigDecimal("5.000"), new BigDecimal("5.000")));
        assertTrue(InventoryService.isLowStock(new BigDecimal("2.500"), new BigDecimal("5.000")));
        // Above threshold is OK
        assertFalse(InventoryService.isLowStock(new BigDecimal("5.001"), new BigDecimal("5.000")));
    }

    @Test
    void presetServiceEnforcesManagerRoleAndOrgIsolation() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID userId = UUID.randomUUID();
        UUID otherOrgId = UUID.randomUUID();
        WhatIfPresetService svc = new WhatIfPresetService(jdbc, new ObjectMapper(), null);

        // No org membership -> AccessDeniedException (403)
        when(jdbc.queryForList(anyString(), eq(String.class), eq(otherOrgId), eq(userId)))
                .thenReturn(List.of());
        assertThrows(AccessDeniedException.class, () -> svc.requireOrgManager(userId, otherOrgId));

        // Supervisor role -> AccessDeniedException (403)
        when(jdbc.queryForList(anyString(), eq(String.class), eq(otherOrgId), eq(userId)))
                .thenReturn(List.of("supervisor"));
        assertThrows(AccessDeniedException.class, () -> svc.requireOrgManager(userId, otherOrgId));

        // Manager role -> allowed
        when(jdbc.queryForList(anyString(), eq(String.class), eq(otherOrgId), eq(userId)))
                .thenReturn(List.of("manager"));
        assertDoesNotThrow(() -> svc.requireOrgManager(userId, otherOrgId));
    }

    @Test
    void machineRiskUsesConfiguredThresholdsFromCompanyMachineRisk() {
        MachineRiskConfig strict = new MachineRiskConfig(
                1, 1, 50,
                1, 40, 1, 20,
                10, 30, 5, 15,
                30, 25, 15, 10,
                100, 15,
                50, 25);
        var eval = CompanyAnalyticsService.scoreMachineRisk(
                2, 5, new BigDecimal("120"), 1, new BigDecimal("12"), 35, false, strict);
        assertEquals("high", eval.riskLevel());
        assertTrue(eval.riskScore() >= 50);
    }

    @Test
    void digestDueEvaluationRespectsTimezoneAndCadence() {
        ZoneId wib = ZoneId.of("Asia/Jakarta"); // UTC+7
        // 2026-12-28 is Monday (ISO day 1); 01:10 UTC = 08:10 WIB
        Instant monday0810Wib = Instant.parse("2026-12-28T01:10:00Z");

        DigestScheduleDto daily = new DigestScheduleDto(
                UUID.randomUUID(), UUID.randomUUID(), null, null,
                "Daily Ops", "csv", "daily", (short) 8, null,
                List.of("mgr@example.com"), true, null, UUID.randomUUID(),
                monday0810Wib.atOffset(ZoneOffset.UTC), null);
        assertTrue(OrgDigestService.isDue(daily, monday0810Wib, wib));
        assertFalse(OrgDigestService.isDue(daily, monday0810Wib, ZoneOffset.UTC)); // hour is 1 in UTC

        // Already sent today in WIB -> not due again
        DigestScheduleDto sentToday = new DigestScheduleDto(
                daily.id(), daily.organizationId(), null, null,
                "Daily Ops", "csv", "daily", (short) 8, null,
                List.of("mgr@example.com"), true,
                Instant.parse("2026-12-28T00:05:00Z").atOffset(ZoneOffset.UTC),
                daily.createdBy(), daily.createdAt(), "skipped_no_smtp");
        assertFalse(OrgDigestService.isDue(sentToday, monday0810Wib, wib));

        // Weekly on Monday (1) is due; Tuesday (2) is not
        DigestScheduleDto weeklyMon = new DigestScheduleDto(
                daily.id(), daily.organizationId(), null, null,
                "Weekly Ops", "pdf", "weekly", (short) 8, (short) 1,
                List.of("mgr@example.com"), true, null, daily.createdBy(), daily.createdAt(), null);
        assertTrue(OrgDigestService.isDue(weeklyMon, monday0810Wib, wib));

        DigestScheduleDto weeklyTue = new DigestScheduleDto(
                daily.id(), daily.organizationId(), null, null,
                "Weekly Tue", "pdf", "weekly", (short) 8, (short) 2,
                List.of("mgr@example.com"), true, null, daily.createdBy(), daily.createdAt(), null);
        assertFalse(OrgDigestService.isDue(weeklyTue, monday0810Wib, wib));
    }

    @Test
    void digestExportBuilderGeneratesValidCsvAndPdfAndNoOpSenderIsUnconfigured() {
        List<DigestLine> lines = List.of(
                new DigestLine("Operations", "Open Work Orders", "4", "Advisory"),
                new DigestLine("Inventory", "Low Stock, Active", "2", "Quote \"test\"")
        );
        DigestPayload csv = DigestExportBuilder.build("Morning Digest", "csv", lines);
        String csvText = new String(csv.bytes(), StandardCharsets.UTF_8);
        assertTrue(csvText.startsWith("section,metric,value,note"));
        assertTrue(csvText.contains("\"Low Stock, Active\""));
        assertTrue(csvText.contains("\"Quote \"\"test\"\"\""));

        DigestPayload pdf = DigestExportBuilder.build("Morning Digest", "pdf", lines);
        String pdfText = new String(pdf.bytes(), StandardCharsets.US_ASCII);
        assertTrue(pdfText.startsWith("%PDF-1.4"));
        assertTrue(pdfText.contains("%%EOF"));

        assertFalse(new NoOpDigestMailSender().isConfigured());
    }

    @Test
    void sprayReiComputationHandlesNullAndActiveFlag() {
        Timestamp applied = Timestamp.from(Instant.parse("2026-12-29T06:00:00Z"));
        assertNull(CropTreatmentService.computeReentryAllowedAt(applied, null));
        assertFalse(CropTreatmentService.isReiActive(null, Instant.parse("2026-12-29T07:00:00Z")));

        Timestamp reentry = CropTreatmentService.computeReentryAllowedAt(applied, new BigDecimal("12.5"));
        assertNotNull(reentry);
        OffsetDateTime reentryOffset = reentry.toInstant().atOffset(ZoneOffset.UTC);
        assertEquals(Instant.parse("2026-12-29T18:30:00Z"), reentry.toInstant());
        assertTrue(CropTreatmentService.isReiActive(reentryOffset, Instant.parse("2026-12-29T18:29:59Z")));
        assertFalse(CropTreatmentService.isReiActive(reentryOffset, Instant.parse("2026-12-29T18:30:00Z")));
    }
}
