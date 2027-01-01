package com.bumi.agropastura.backuppower;

import com.bumi.agropastura.backuppower.BackupPowerReadinessMath.DrillEval;
import com.bumi.agropastura.backuppower.BackupPowerReadinessMath.LoadSummary;
import com.bumi.agropastura.backuppower.BackupPowerReadinessMath.SharedPoolResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BackupPowerReadinessMathTest {

    @Test
    void runtimeHours_handlesNullZeroAndPositive() {
        assertNull(BackupPowerReadinessMath.computeRuntimeHours(null, new BigDecimal("10")));
        assertNull(BackupPowerReadinessMath.computeRuntimeHours(new BigDecimal("100"), null));
        assertNull(BackupPowerReadinessMath.computeRuntimeHours(new BigDecimal("100"), BigDecimal.ZERO));
        assertEquals(new BigDecimal("0.0"),
                BackupPowerReadinessMath.computeRuntimeHours(BigDecimal.ZERO, new BigDecimal("10")));
        assertEquals(new BigDecimal("38.4"),
                BackupPowerReadinessMath.computeRuntimeHours(new BigDecimal("480"), new BigDecimal("12.5")));
    }

    @Test
    void sharedPoolRuntime_flagsIncompleteWhenAnyPeerMissingBurnRate() {
        SharedPoolResult ok = BackupPowerReadinessMath.computeSharedPoolRuntimeHours(
                new BigDecimal("360"), List.of(new BigDecimal("12.5"), new BigDecimal("5.5")));
        assertFalse(ok.incomplete());
        assertEquals(new BigDecimal("20.0"), ok.runtimeHours());

        SharedPoolResult incomplete = BackupPowerReadinessMath.computeSharedPoolRuntimeHours(
                new BigDecimal("360"), Arrays.asList(new BigDecimal("12.5"), null));
        assertTrue(incomplete.incomplete());
        assertNull(incomplete.runtimeHours());
    }

    @Test
    void fuelStatus_respectsMissingEmptyAndTargetThreshold() {
        assertEquals("incomplete", BackupPowerReadinessMath.computeFuelStatus(
                null, new BigDecimal("10"), null, new BigDecimal("24")));
        assertEquals("incomplete", BackupPowerReadinessMath.computeFuelStatus(
                new BigDecimal("200"), null, null, new BigDecimal("24")));
        assertEquals("empty", BackupPowerReadinessMath.computeFuelStatus(
                BigDecimal.ZERO, new BigDecimal("10"), new BigDecimal("0.0"), new BigDecimal("24")));
        assertEquals("below_target", BackupPowerReadinessMath.computeFuelStatus(
                new BigDecimal("150"), new BigDecimal("10"), new BigDecimal("15.0"), new BigDecimal("24")));
        assertEquals("ok", BackupPowerReadinessMath.computeFuelStatus(
                new BigDecimal("300"), new BigDecimal("10"), new BigDecimal("30.0"), new BigDecimal("24")));
        assertEquals("ok", BackupPowerReadinessMath.computeFuelStatus(
                new BigDecimal("50"), new BigDecimal("10"), new BigDecimal("5.0"), null));
    }

    @Test
    void loadSummary_detectsIncompleteAndOverload() {
        LoadSummary empty = BackupPowerReadinessMath.computeLoadSummary(List.of(), new BigDecimal("40"));
        assertEquals(BigDecimal.ZERO, empty.knownConnectedLoadKw());
        assertEquals(BigDecimal.ZERO, empty.totalConnectedLoadKw());
        assertFalse(empty.incomplete());
        assertNull(empty.utilizationPct());
        assertFalse(empty.overloadWarning());

        LoadSummary incomplete = BackupPowerReadinessMath.computeLoadSummary(
                Arrays.asList(new BigDecimal("14.5"), null), new BigDecimal("40"));
        assertTrue(incomplete.incomplete());
        assertEquals(new BigDecimal("14.5"), incomplete.knownConnectedLoadKw());
        assertNull(incomplete.totalConnectedLoadKw());
        assertEquals(new BigDecimal("36.3"), incomplete.utilizationPct());
        assertFalse(incomplete.overloadWarning());

        LoadSummary overload = BackupPowerReadinessMath.computeLoadSummary(
                List.of(new BigDecimal("30"), new BigDecimal("20")), new BigDecimal("48"));
        assertFalse(overload.incomplete());
        assertEquals(new BigDecimal("50"), overload.totalConnectedLoadKw());
        assertEquals(new BigDecimal("104.2"), overload.utilizationPct());
        assertTrue(overload.overloadWarning());
    }

    @Test
    void drillStatus_classifiesEveryOutcomeAndWindow() {
        LocalDate today = LocalDate.of(2026, 6, 30);

        assertEquals("never_drilled", BackupPowerReadinessMath.computeDrillStatus(null, null, 30, today).status());
        assertEquals("failed_last", BackupPowerReadinessMath.computeDrillStatus("fail", today.minusDays(2), 30, today).status());
        assertEquals("issues_last", BackupPowerReadinessMath.computeDrillStatus("pass_with_issues", today.minusDays(2), 30, today).status());

        DrillEval ok = BackupPowerReadinessMath.computeDrillStatus("pass", today.minusDays(10), 30, today);
        assertEquals("ok", ok.status());
        assertEquals(10L, ok.daysSinceLastDrill());
        assertEquals(20L, ok.daysUntilDrillDue());

        DrillEval soon = BackupPowerReadinessMath.computeDrillStatus("pass", today.minusDays(25), 30, today);
        assertEquals("due_soon", soon.status());
        assertEquals(5L, soon.daysUntilDrillDue());

        DrillEval overdue = BackupPowerReadinessMath.computeDrillStatus("pass", today.minusDays(35), 30, today);
        assertEquals("overdue", overdue.status());
        assertEquals(-5L, overdue.daysUntilDrillDue());
    }

    @Test
    void readinessStatus_prioritizesRetiredThenCriticalThenWarningThenReady() {
        assertEquals("retired", BackupPowerReadinessMath.computeReadinessStatus("retired", "empty", "failed_last", true, true));
        assertEquals("critical", BackupPowerReadinessMath.computeReadinessStatus("under_repair", "ok", "ok", false, true));
        assertEquals("critical", BackupPowerReadinessMath.computeReadinessStatus("operational", "empty", "ok", false, false));
        assertEquals("critical", BackupPowerReadinessMath.computeReadinessStatus("operational", "ok", "failed_last", false, false));
        assertEquals("critical", BackupPowerReadinessMath.computeReadinessStatus("operational", "ok", "ok", true, true));
        assertEquals("warning", BackupPowerReadinessMath.computeReadinessStatus("operational", "below_target", "ok", false, true));
        assertEquals("warning", BackupPowerReadinessMath.computeReadinessStatus("operational", "incomplete", "ok", false, true));
        assertEquals("ready", BackupPowerReadinessMath.computeReadinessStatus("operational", "incomplete", "ok", false, false));
        assertEquals("ready", BackupPowerReadinessMath.computeReadinessStatus("operational", "ok", "ok", false, true));
    }

    @Test
    void volumeConversionAndTankEstimate_neverGuessOnMissingInputs() {
        assertEquals(new BigDecimal("1000.00"),
                BackupPowerReadinessMath.toLitres(new BigDecimal("1"), "volume", new BigDecimal("1000")));
        assertNull(BackupPowerReadinessMath.toLitres(new BigDecimal("10"), "mass", new BigDecimal("1")));
        assertNull(BackupPowerReadinessMath.toLitres(null, "volume", new BigDecimal("1")));

        assertEquals(new BigDecimal("1200.00"),
                BackupPowerReadinessMath.estimateTankLitres(new BigDecimal("2000"), new BigDecimal("60")));
        assertNull(BackupPowerReadinessMath.estimateTankLitres(new BigDecimal("2000"), null));
        assertNull(BackupPowerReadinessMath.estimateTankLitres(null, new BigDecimal("60")));
    }

    @Test
    void criticalAssetPriority_marksColdRoomsPumpsAndIntensiveWaterUnits() {
        assertTrue(BackupPowerReadinessMath.isCriticalAssetPriority("cold_room", "cold_room"));
        assertTrue(BackupPowerReadinessMath.isCriticalAssetPriority("pump", "pump"));
        assertTrue(BackupPowerReadinessMath.isCriticalAssetPriority("water_unit", "biofloc_tank"));
        assertTrue(BackupPowerReadinessMath.isCriticalAssetPriority("water_unit", "ras_tank"));
        assertFalse(BackupPowerReadinessMath.isCriticalAssetPriority("water_unit", "earthen_pond"));
    }
}
