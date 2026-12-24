package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.engine.alert.AlertLifecycle.*;
import com.bumi.agropastura.engine.modules.water.WaterBalanceInput;
import com.bumi.agropastura.engine.modules.water.WaterBalanceModule;
import com.bumi.agropastura.engine.modules.water.WaterBalanceModule.Result;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Hand-calculated expected values. If a WB1-GT test changes, the formulas changed.
 * WB1-GT-01..06 are the six golden scenarios of water_balance@1 (v2: WaterBalanceV2GoldenTest); the rest cover incomplete data and alert lifecycle.
 */
class WaterBalanceGoldenTest {

    private static final double EPS = 0.001;

    record Run(CalculationContext ctx, Result res) {
        Set<String> alertCodes() {
            return ctx.alerts().stream().map(AlertDraft::code).collect(Collectors.toSet());
        }
        double out(String k) {
            return (double) res.outputs().get(k);
        }
    }

    /** loam (FC150 WP70 drain30 RAF0.5 runoff0.10), growing kc 1.15, 1000 m2, all inputs measured, opening 140. */
    private static WaterBalanceInput.WaterBalanceInputBuilder base() {
        return WaterBalanceInput.builder()
                .calcDate(LocalDate.of(2026, 3, 1)).stage("growing").kc(1.15).irrigationCutoff(false)
                .heatThresholdC(35.0).areaM2(1000)
                .rainfallMm(0.0).rainfallQuality("measured")
                .et0Mm(5.0).et0Quality("measured")
                .tempMaxC(30.0).tempMaxQuality("measured")
                .openingMm(140.0).openingBasis("previous_snapshot").openingGapDays(0)
                .fieldCapacityMm(150).wiltingPointMm(70).maxDailyDrainageMm(30)
                .readilyAvailableFraction(0.5).runoffFactor(0.10)
                .requiredInputs(Set.of("rainfall_mm", "et0_mm")).sensorDriftMm(20)
                .irrigationApplicationEfficiency(1.0).planDeviationFraction(0.2).maxOpeningGapDays(1);
    }

    private static Run run(WaterBalanceInput in) {
        WaterBalanceModule m = new WaterBalanceModule(in);
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        return new Run(ctx, m.resultOf(ctx));
    }

    // ------------------------------------------------------------ WB1-GT-01..WB1-GT-06

    @Test
    void WB1_GT01_loam_rainAndIrrigation_drainsToFieldCapacity() {
        Run r = run(base().rainfallMm(20.0).actualIrrigationMm(10.0).build());
        // eff rain 18 ; etc 5.75 ; avail 140+18+10-5.75 = 162.25 ; drain 12.25
        assertEquals(18.0, r.out("effectiveRainMm"), EPS);
        assertEquals(5.75, r.out("etcMm"), EPS);
        assertEquals(12.25, r.out("drainageMm"), EPS);
        assertEquals(150.0, r.res().closingMm(), EPS);
        assertEquals("OK", r.res().waterStatus());
        assertTrue(r.res().accepted());
        assertTrue(r.alertCodes().isEmpty());
        assertEquals(11, r.ctx().trace().size());
    }

    @Test
    void WB1_GT02_sandy_heavyRain_exceedsDrainageCap_surplusRunsOff() {
        // sandy FC90 WP30 drain60 RAF0.6 runoff0.05 ; kc 1.0
        Run r = run(base().kc(1.0).rainfallMm(80.0).et0Mm(4.0).openingMm(85.0)
                .fieldCapacityMm(90).wiltingPointMm(30).maxDailyDrainageMm(60)
                .readilyAvailableFraction(0.6).runoffFactor(0.05).build());
        // eff 76 ; etc 4 ; avail 157 ; excess 67 ; drain 60 ; surplus 7 ; runoff 4 + 7
        assertEquals(60.0, r.out("drainageMm"), EPS);
        assertEquals(7.0, r.out("surplusRunoffMm"), EPS);
        assertEquals(11.0, r.out("totalRunoffMm"), EPS);
        assertEquals(90.0, r.res().closingMm(), EPS);
        assertEquals(Set.of("WATERLOGGING_RISK"), r.alertCodes());
    }

    @Test
    void WB1_GT03_clay_dryDay_raisesStress_andRecommendsRefill() {
        // clay FC180 WP100 drain15 RAF0.4 runoff0.2 ; threshold 180 - 0.4*80 = 148
        Run r = run(base().et0Mm(6.0).openingMm(150.0)
                .fieldCapacityMm(180).wiltingPointMm(100).maxDailyDrainageMm(15)
                .readilyAvailableFraction(0.4).runoffFactor(0.2).build());
        // etc 6.9 ; closing 143.1 ; refill 36.9 mm
        assertEquals(143.1, r.res().closingMm(), EPS);
        assertEquals(148.0, r.out("thresholdMm"), EPS);
        assertEquals("STRESS", r.res().waterStatus());
        assertEquals(36.9, r.out("recommendedIrrigationMm"), EPS);
        assertEquals(Set.of("WATER_STRESS"), r.alertCodes());
    }

    @Test
    void WB1_GT04_sandy_belowWiltingPoint_isCritical() {
        Run r = run(base().et0Mm(8.0).openingMm(35.0)
                .fieldCapacityMm(90).wiltingPointMm(30).maxDailyDrainageMm(60)
                .readilyAvailableFraction(0.6).runoffFactor(0.05).build());
        // etc 9.2 ; closing 25.8 < 30
        assertEquals(25.8, r.res().closingMm(), EPS);
        assertEquals("CRITICAL", r.res().waterStatus());
        assertEquals(Set.of("BELOW_WILTING_POINT"), r.alertCodes());
    }

    @Test
    void WB1_GT05_harvestStage_cutoff_ignoresLoggedIrrigation_andNeverRecommends() {
        Run r = run(base().stage("harvest_ready").kc(0.6).irrigationCutoff(true)
                .actualIrrigationMm(6.0).et0Mm(5.0).openingMm(100.0).build());
        // actual 6 logged but effective 0 ; etc 3.0 ; closing 97 ; threshold 110 -> STRESS, no refill advice
        assertEquals(6.0, r.res().actualIrrigationMm(), EPS);
        assertEquals(0.0, r.res().effectiveIrrigationMm(), EPS);
        assertEquals(97.0, r.res().closingMm(), EPS);
        assertEquals("STRESS", r.res().waterStatus());
        assertEquals(0.0, r.out("recommendedIrrigationMm"), EPS);
        assertEquals(Set.of("IRRIGATION_AFTER_CUTOFF", "WATER_STRESS"), r.alertCodes());
    }

    @Test
    void WB1_GT06_irrigation_plannedActualEffective_areThreeSeparateNumbers() {
        // planned 12, actual 8, efficiency 0.9 -> effective 7.2
        Run r = run(base().plannedIrrigationMm(12.0).actualIrrigationMm(8.0)
                .irrigationApplicationEfficiency(0.9).build());
        assertEquals(12.0, r.res().plannedIrrigationMm(), EPS);
        assertEquals(8.0, r.res().actualIrrigationMm(), EPS);
        assertEquals(7.2, r.res().effectiveIrrigationMm(), EPS);
        // avail 140 + 0 + 7.2 - 5.75 = 141.45 (below FC: no drainage)
        assertEquals(141.45, r.res().closingMm(), EPS);
        assertEquals("OK", r.res().waterStatus());
        assertEquals(Set.of("IRRIGATION_DEVIATES_FROM_PLAN"), r.alertCodes());
    }

    // ------------------------------------------------------------ incomplete / missing data

    @Test
    void missingRainfall_isIncomplete_notZero() {
        Run r = run(base().rainfallMm(null).rainfallQuality("missing").build());
        assertFalse(r.res().accepted());
        assertEquals("incomplete", r.res().acceptance());
        assertNull(r.res().closingMm(), "no closing storage may be invented");
        assertNull(r.res().waterStatus());
        assertFalse(r.res().outputs().containsKey("effectiveRainMm"), "rain must not be treated as 0");
        assertEquals(Set.of("DATA_INCOMPLETE"), r.alertCodes());
        assertEquals(List.of("rainfall_mm"), r.res().completeness().get("missing"));
        assertEquals(Boolean.FALSE, r.res().completeness().get("complete"));
        // later steps are listed as skipped, not silently absent
        List<TraceEntry> t = r.ctx().trace();
        assertEquals(11, t.size());
        assertEquals("input_completeness", t.get(0).step());
        assertTrue(t.subList(1, 11).stream().allMatch(e -> e.note().startsWith("skipped")));
    }

    @Test
    void missingEt0_isIncomplete() {
        Run r = run(base().et0Mm(null).et0Quality("missing").build());
        assertEquals("incomplete", r.res().acceptance());
        assertEquals(List.of("et0_mm"), r.res().completeness().get("missing"));
    }

    @Test
    void qualityMissing_evenWithANumber_isTreatedAsMissing() {
        Run r = run(base().rainfallMm(0.0).rainfallQuality("missing").build());
        assertEquals("incomplete", r.res().acceptance());
    }

    @Test
    void measuredZeroRain_isComplete() {
        Run r = run(base().rainfallMm(0.0).rainfallQuality("measured").build());
        assertTrue(r.res().accepted());
        assertEquals(0.0, r.out("effectiveRainMm"), EPS);
    }

    @Test
    void missingTemp_isOptional_runCompletes_heatCheckSkipped() {
        Run r = run(base().tempMaxC(null).tempMaxQuality("missing").build());
        assertTrue(r.res().accepted());
        assertEquals(List.of("temp_max_c"), r.res().completeness().get("optionalMissing"));
        assertFalse(r.alertCodes().contains("HEAT_STRESS"));
        TraceEntry heat = r.ctx().trace().stream().filter(e -> e.step().equals("heat_check")).findFirst().orElseThrow();
        assertEquals("skipped: temp_max_c missing", heat.note());
        assertEquals("unknown", heat.outputs().get("heatStress"));
    }

    @Test
    void missingTemp_whenConfiguredRequired_isIncomplete() {
        Run r = run(base().tempMaxC(null).tempMaxQuality("missing")
                .requiredInputs(Set.of("rainfall_mm", "et0_mm", "temp_max_c")).build());
        assertEquals("incomplete", r.res().acceptance());
    }

    @Test
    void estimatedInputs_areAccepted_butFlaggedNonMeasured() {
        Run r = run(base().et0Quality("estimated").rainfallQuality("carried_forward").build());
        assertTrue(r.res().accepted());
        @SuppressWarnings("unchecked")
        Map<String, String> nm = (Map<String, String>) r.res().completeness().get("nonMeasured");
        assertEquals("estimated", nm.get("et0_mm"));
        assertEquals("carried_forward", nm.get("rainfall_mm"));
    }

    @Test
    void plannedIrrigation_withNoLoggedEvents_isIncomplete_notAssumedExecuted() {
        Run r = run(base().plannedIrrigationMm(12.0).actualIrrigationMm(null).build());
        assertEquals("incomplete", r.res().acceptance());
        assertEquals(List.of("irrigation_actual"), r.res().completeness().get("missing"));
        assertEquals(12.0, r.res().plannedIrrigationMm(), EPS);
        assertNull(r.res().actualIrrigationMm());
    }

    @Test
    void noPlanAndNoEvents_assumesNoIrrigation_andSaysSo() {
        Run r = run(base().build());
        assertTrue(r.res().accepted());
        assertEquals(0.0, r.res().actualIrrigationMm(), EPS);
        assertEquals(Boolean.TRUE, r.res().flags().get("irrigationAssumedNone"));
    }

    @Test
    void noOpeningStorage_isIncomplete() {
        Run r = run(base().openingMm(null).openingBasis(null).build());
        assertEquals("incomplete", r.res().acceptance());
        assertEquals(List.of("opening_storage"), r.res().completeness().get("missing"));
        assertNull(r.res().openingMm());
    }

    @Test
    void staleOpening_isAcceptedButWarned() {
        Run r = run(base().openingGapDays(3).build());
        assertTrue(r.res().accepted());
        assertEquals(Boolean.TRUE, r.res().flags().get("openingStale"));
        assertTrue(r.alertCodes().contains("OPENING_STALE"));
    }

    @Test
    void sensorDrift_andHeat_alertsRaised() {
        Run r = run(base().tempMaxC(37.0).soilMoistureMm(100.0).soilMoistureQuality("measured").build());
        // etc 5.75 ; closing 134.25 ; sensor 100 -> diff -34.25
        assertEquals(134.25, r.res().closingMm(), EPS);
        assertTrue(r.alertCodes().containsAll(Set.of("HEAT_STRESS", "SENSOR_DRIFT")));
    }

    @Test
    void traceIsOrdered_andRecommendationIsAdvisory() {
        Run r = run(base().build());
        List<TraceEntry> t = r.ctx().trace();
        for (int i = 0; i < t.size(); i++) assertEquals(i + 1, t.get(i).seq());
        assertEquals("irrigation_recommendation", t.get(9).step());
        assertTrue(t.get(9).note().contains("advisory"));
    }

    // ------------------------------------------------------------ alert dedup / ack / auto-resolve

    @Nested
    class AlertLifecycleTests {
        private final UUID id = UUID.randomUUID();

        private AlertDraft draft(String code, String sev) {
            return new AlertDraft(code, sev, "m", Map.of());
        }

        private LiveAlert live(String code, String sev, String status) {
            return new LiveAlert(id, code, sev, status);
        }

        @Test
        void firstSighting_createsOpenAlert() {
            List<Action> a = AlertLifecycle.plan(List.of(), List.of(draft("WATER_STRESS", "WARNING")), true);
            assertEquals(1, a.size());
            assertInstanceOf(Create.class, a.get(0));
        }

        @Test
        void repeatWhileOpen_updatesCounter_noDuplicate() {
            List<Action> a = AlertLifecycle.plan(List.of(live("WATER_STRESS", "WARNING", "OPEN")),
                    List.of(draft("WATER_STRESS", "WARNING")), true);
            assertEquals(1, a.size());
            assertInstanceOf(Update.class, a.get(0));
        }

        @Test
        void acknowledged_staysAcknowledged_onRepeat() {
            List<Action> a = AlertLifecycle.plan(List.of(live("WATER_STRESS", "WARNING", "ACKNOWLEDGED")),
                    List.of(draft("WATER_STRESS", "WARNING")), true);
            assertEquals(1, a.size());
            assertInstanceOf(Update.class, a.get(0));
            assertTrue(a.stream().noneMatch(x -> x instanceof Transition));
        }

        @Test
        void acknowledged_isReopenedByEscalation() {
            List<Action> a = AlertLifecycle.plan(List.of(live("WATER_STRESS", "WARNING", "ACKNOWLEDGED")),
                    List.of(draft("WATER_STRESS", "CRITICAL")), true);
            Transition t = a.stream().filter(x -> x instanceof Transition).map(x -> (Transition) x).findFirst().orElseThrow();
            assertEquals("ACKNOWLEDGED", t.from());
            assertEquals("OPEN", t.to());
            assertEquals("system", t.actorType());
        }

        @Test
        void deEscalation_doesNotReopen() {
            List<Action> a = AlertLifecycle.plan(List.of(live("WATER_STRESS", "CRITICAL", "ACKNOWLEDGED")),
                    List.of(draft("WATER_STRESS", "WARNING")), true);
            assertTrue(a.stream().noneMatch(x -> x instanceof Transition));
        }

        @Test
        void clearedCondition_autoResolves_openAndAcknowledged() {
            for (String status : List.of("OPEN", "ACKNOWLEDGED")) {
                List<Action> a = AlertLifecycle.plan(List.of(live("WATER_STRESS", "WARNING", status)), List.of(), true);
                assertEquals(1, a.size());
                Transition t = (Transition) a.get(0);
                assertEquals(status, t.from());
                assertEquals("RESOLVED", t.to());
                assertEquals("system", t.actorType());
            }
        }

        @Test
        void incompleteRun_neverAutoResolves_otherAlerts() {
            List<Action> a = AlertLifecycle.plan(List.of(live("WATER_STRESS", "WARNING", "OPEN")),
                    List.of(draft("DATA_INCOMPLETE", "WARNING")), false);
            assertEquals(1, a.size());
            assertInstanceOf(Create.class, a.get(0));
        }

        @Test
        void dataIncomplete_autoResolves_onNextAcceptedRun() {
            List<Action> a = AlertLifecycle.plan(List.of(live("DATA_INCOMPLETE", "WARNING", "OPEN")), List.of(), true);
            assertEquals("RESOLVED", ((Transition) a.get(0)).to());
        }

        @Test
        void resolvedAlert_isHistory_recurrenceCreatesNew() {
            List<Action> a = AlertLifecycle.plan(List.of(live("WATER_STRESS", "WARNING", "RESOLVED")),
                    List.of(draft("WATER_STRESS", "WARNING")), true);
            assertEquals(1, a.size());
            assertInstanceOf(Create.class, a.get(0));
        }

        @Test
        void duplicateDraftsInOneRun_collapseToHighestSeverity() {
            List<Action> a = AlertLifecycle.plan(List.of(),
                    List.of(draft("X", "INFO"), draft("X", "CRITICAL")), true);
            assertEquals(1, a.size());
            assertEquals("CRITICAL", ((Create) a.get(0)).draft().severity());
        }

        @Test
        void allowedTransitions_matchSqlStateMachine() {
            assertTrue(AlertLifecycle.isAllowed("OPEN", "ACKNOWLEDGED", "user"));
            assertTrue(AlertLifecycle.isAllowed("ACKNOWLEDGED", "RESOLVED", "user"));
            assertTrue(AlertLifecycle.isAllowed("OPEN", "RESOLVED", "system"));
            assertFalse(AlertLifecycle.isAllowed("ACKNOWLEDGED", "OPEN", "user"));
            assertTrue(AlertLifecycle.isAllowed("ACKNOWLEDGED", "OPEN", "system"));
            assertFalse(AlertLifecycle.isAllowed("RESOLVED", "OPEN", "system"));
            assertFalse(AlertLifecycle.isAllowed("OPEN", "OPEN", "system"));
        }
    }
}
