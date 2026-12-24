package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.modules.water.WaterBalanceModule.Result;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Input;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Input.Line;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Input.Reading;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Module;
import com.bumi.agropastura.engine.trace.TraceStep;
import com.bumi.agropastura.engine.trace.TraceValue;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * water_balance@2: GT-01..GT-06 and the incomplete / fallback cases, all calculated by hand (working in comments).
 * Tolerance 0.001 (mm, minutes) unless stated.
 *
 * <p>Base day: loam FC 150, WP 70 -> TAW 80, p 0.5 -> RAW 40, threshold FC - RAW = 110; REW 9, TEW 20.
 * Crop Kc 1.15, Kcb 0.90, Kc_max 1.20, T_thresh 35. f_cover 0.9, exposure 1.0. Dry, ET0 5, T_max 30, M_open 140, De 9.
 * <pre>
 * HM   = 1 + 0.02*0 + 1*(1-1)                       = 1
 * Kr   = 1 (De 9 <= REW 9) ; few = min(1-0.9, 1)    = 0.1
 * Ke   = min(1*(1.20-0.90)=0.30, 0.1*1.20=0.12)     = 0.12
 * Dr   = 150-140 = 10 <= 40                         -> Ks = 1
 * ETc  = 5*(1*0.90 + 0.12)                          = 5.10
 * M    = 140 - 5.10                                 = 134.90
 * De'  = 9 + E/few = 9 + 5*0.12/0.1                 = 15
 * </pre>
 */
class WaterBalanceV2GoldenTest {

    private static final double EPS = 0.001;

    record Run(CalculationContext ctx, Result res) {
        Set<String> codes() {
            return ctx.alerts().stream().map(AlertDraft::code).collect(Collectors.toSet());
        }
        double out(String k) {
            Object v = res.outputs().get(k);
            assertNotNull(v, "output " + k);
            return ((Number) v).doubleValue();
        }
        TraceStep step(String name) {
            return ctx.traceV2().stream().filter(s -> s.step().equals(name)).findFirst()
                    .orElseThrow(() -> new AssertionError("no trace step " + name));
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> recommendations() {
            return (List<Map<String, Object>>) res.outputs().get("recommendations");
        }
    }

    private static Reading measured(double v) {
        return new Reading(v, "measured", "manual");
    }

    private static Reading missing() {
        return new Reading(null, "missing", "manual");
    }

    private static WaterBalanceV2Input.WaterBalanceV2InputBuilder base() {
        return WaterBalanceV2Input.builder()
                .calcDate(LocalDate.of(2027, 1, 1)).stage("growing").irrigationCutoff(false).areaM2(1000)
                .rainfall(measured(0)).et0(measured(5)).tempMax(measured(30))
                .openingMm(140.0).openingBasis("previous_snapshot").openingGapDays(0).surfaceDepletionOpenMm(9.0)
                .wettedFractionOpen(1.0)
                .fieldCapacityMm(150).wiltingPointMm(70).maxDailyDrainageMm(30).depletionFraction(0.5).runoffFactor(0.1)
                .rewMm(9.0).tewMm(20.0)
                .kc(1.15).kcb(0.90).kcMax(1.20).heatThresholdC(35.0).alphaHeat(0.02).alphaExp(1.0)
                .interceptionCapacityMm(2.0).ksCritical(0.5).targetFraction(0.9)
                .exposureIndex(1.0).fCover(0.9)
                .lines(List.of())
                .irrigationEfficiency(0.9).planDeviationFraction(0.2).maxOpeningGapDays(1)
                .qLow(0.8).qHigh(1.2).dropToleranceMm(10);
    }

    private static Run run(WaterBalanceV2Input in) {
        WaterBalanceV2Module m = new WaterBalanceV2Module(in);
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        return new Run(ctx, m.resultOf(ctx));
    }

    /** M_open + R_eff + I = ETc + D + surface_excess + (M_close - M_open), and M in [0, FC]. */
    private static void assertMassBalance(Run r, double fc) {
        double in = r.res().openingMm() + r.out("effectiveRainMm") + r.res().effectiveIrrigationMm();
        double out = r.out("etcMm") + r.out("drainageMm") + r.out("surplusRunoffMm") + r.res().closingMm();
        assertEquals(in, out, 0.005, "mass balance"); // seven values, each rounded to 0.001
        assertTrue(r.res().closingMm() >= 0 && r.res().closingMm() <= fc, "0 <= M <= FC: " + r.res().closingMm());
    }

    @Test
    void baseDay_dualKc_noFlags() {
        Run r = run(base().build());
        assertTrue(r.res().accepted());
        assertEquals(0.12, r.out("ke"), EPS);
        assertEquals(5.10, r.out("etcMm"), EPS);
        assertEquals(134.90, r.res().closingMm(), EPS);
        assertEquals(15.0, r.out("surfaceDepletionCloseMm"), EPS);
        assertEquals("OK", r.res().waterStatus());
        assertEquals(Set.of(), r.codes());
        assertEquals("measured", r.res().completeness().get("resultQuality"));
        assertMassBalance(r, 150);
    }

    // ------------------------------------------------------------ GT-01..GT-06

    @Test
    void GT01_heatMultiplier_appliesToKcbOnly_andRaisesHeatStress() {
        Run r = run(base().tempMax(measured(40)).build());
        // HM = 1 + 0.02*(40-35) = 1.10 ; Kcb_adj = 0.90*1.10 = 0.99 ; Ke stays 0.12 (heat is on transpiration only)
        // ETc = 5*(0.99+0.12) = 5.55 ; T_act = T_pot = 5*0.99 = 4.95 ; M = 140-5.55 = 134.45
        assertEquals(1.10, r.out("heatMultiplier"), EPS);
        assertEquals(0.12, r.out("ke"), EPS);
        assertEquals(5.55, r.out("etcMm"), EPS);
        assertEquals(4.95, r.out("tActMm"), EPS);
        assertEquals(4.95, r.out("tPotMm"), EPS);
        assertEquals(134.45, r.res().closingMm(), EPS);
        assertEquals(Set.of("HEAT_STRESS"), r.codes());
        assertEquals(List.of("HEAT_STRESS"), r.step("heat_multiplier").flagsApplied());
        assertMassBalance(r, 150);
    }

    @Test
    void GT02_lowMoisture_recommendsForTomorrow_withDurationOnASharedLine() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        Run r = run(base().openingMm(112.0)
                .lines(List.of(new Line(a, "L-A", 100), new Line(b, "L-B", 250))).build());
        // Dr = 38 <= 40 -> Ks 1 ; ETc 5.10 ; M = 106.90 < 110 -> LOW_MOISTURE_WARN
        // M_target = 70 + 0.9*80 = 142 ; Deficit = 142-106.9 = 35.10 ; no EC data -> I_rec = 35.10
        // the zone runs alone, so it gets the full line flow, also on the shared line (its share 0.6 does not count)
        // L-A: 35.10*1000 / (100*0.9) = 35100/90  = 390 min
        // L-B: 35.10*1000 / (250*0.9) = 35100/225 = 156 min
        assertEquals(106.90, r.res().closingMm(), EPS);
        assertEquals(110.0, r.out("thresholdMm"), EPS);
        assertEquals("STRESS", r.res().waterStatus());
        assertEquals(35.10, r.out("recommendedIrrigationMm"), EPS);
        assertEquals("2027-01-02", r.res().outputs().get("recommendationForDate"));
        assertEquals(2, r.recommendations().size());
        assertEquals(a.toString(), r.recommendations().get(0).get("lineId"));
        assertEquals("zone_runs_alone", r.recommendations().get(0).get("assumes"));
        assertEquals(390.0, (double) r.recommendations().get(0).get("durationMin"), EPS);
        assertEquals(156.0, (double) r.recommendations().get(1).get("durationMin"), EPS);
        assertEquals(Set.of("LOW_MOISTURE_WARN"), r.codes());
        assertMassBalance(r, 150);
    }

    @Test
    void GT03_criticalDeficit_whenKsFallsBelowTheCriticalValue() {
        Run r = run(base().openingMm(80.0).build());
        // Dr = 70 > 40 -> Ks = (80-70)/((1-0.5)*80) = 0.25 < 0.5 -> CRITICAL_DEFICIT
        // ETc = 5*(0.25*0.90+0.12) = 1.725 ; T_act = 1.125 ; T_pot = 4.50 ; M = 78.275 (< 110 as well)
        assertEquals(0.25, r.out("ks"), EPS);
        assertEquals(1.725, r.out("etcMm"), EPS);
        assertEquals(1.125, r.out("tActMm"), EPS);
        assertEquals(4.50, r.out("tPotMm"), EPS);
        assertEquals(78.275, r.res().closingMm(), EPS);
        assertEquals("CRITICAL", r.res().waterStatus());
        assertEquals(Set.of("CRITICAL_DEFICIT", "LOW_MOISTURE_WARN"), r.codes());
        assertEquals(AlertDraft.CRITICAL, r.ctx().alerts().stream()
                .filter(x -> x.code().equals("CRITICAL_DEFICIT")).findFirst().orElseThrow().severity());
        assertMassBalance(r, 150);
    }

    @Test
    void GT04_saturation_withInterceptionAndCappedDrainage_closesTheMassBalance() {
        Run r = run(base().openingMm(145.0).rainfall(measured(80)).build());
        // I_c = min(80, 2.0*0.9) = 1.80 ; R_eff = 78.20*0.9 = 70.38 ; rain runoff 7.82
        // W = 145+70.38-5.10 = 210.28 ; excess 60.28 ; D = min(30, 60.28) = 30 ; surface 30.28 ; M = 150
        // total runoff = 7.82+30.28 = 38.10 ; De = max(0, 9-70.38) + 6 = 6
        assertEquals(1.80, r.out("interceptionMm"), EPS);
        assertEquals(70.38, r.out("effectiveRainMm"), EPS);
        assertEquals(30.0, r.out("drainageMm"), EPS);
        assertEquals(30.28, r.out("surplusRunoffMm"), EPS);
        assertEquals(38.10, r.out("totalRunoffMm"), EPS);
        assertEquals(150.0, r.res().closingMm(), EPS);
        assertEquals(6.0, r.out("surfaceDepletionCloseMm"), EPS);
        assertEquals(Set.of("SATURATION_RISK"), r.codes());
        assertMassBalance(r, 150);
    }

    @Test
    void GT05_zoneMeterFarBelowExpected_suspectsClogOrLeak() {
        Run r = run(base().actualIrrigationMm(3.0).wettedFraction(0.3)
                .meteredVolumeL(3000.0).expectedVolumeL(6000.0).build());
        // meter 3000 L / 1000 m2 = 3 mm ; expected 100 L/min * 60 min alone = 6000 L ; Q = 0.5 < 0.8
        // I = 3*0.9 = 2.70 ; few = min(0.1, 0.3) = 0.1 -> Ke 0.12 ; ETc 5.10 ; M = 140+2.70-5.10 = 137.60
        // De = max(0, 9 - 2.70/0.3) + 6 = 6
        assertEquals(0.5, r.out("qRatio"), EPS);
        assertEquals(2.70, r.res().effectiveIrrigationMm(), EPS);
        assertEquals(137.60, r.res().closingMm(), EPS);
        assertEquals(6.0, r.out("surfaceDepletionCloseMm"), EPS);
        assertEquals(Set.of("SUSPECT_CLOG_OR_LEAK"), r.codes());
        assertMassBalance(r, 150);
    }

    @Test
    void GT05b_judgedByHydraulicsLine_defersTheCheck() {
        Run r = run(base().actualIrrigationMm(3.0).wettedFraction(0.3)
                .meteredVolumeL(3000.0).lineCoveredVolumeL(3000.0).expectedVolumeL(0.0).deferredToLine(true).build());
        assertEquals(Set.of(), r.codes());
        assertTrue(r.step("hydraulic_check").note().startsWith("skipped: deferred to hydraulics.line"));
    }

    @Test
    void GT05c_partlyJudgedByTheLineMeter_comparesTheWholeDay() {
        // 7200 L metered, 6000 L judged by the line meter, 6000 L expected of the rest: 7200 / 12000 = 0.6
        Run r = run(base().actualIrrigationMm(7.2).actualIrrigationSource("zone_meter").wettedFraction(0.3)
                .meteredVolumeL(7200.0).lineCoveredVolumeL(6000.0).expectedVolumeL(6000.0).build());
        assertEquals(0.6, r.out("qRatio"), EPS);
        assertEquals(Set.of("SUSPECT_CLOG_OR_LEAK"), r.codes());
        // a small rest: the 4% tolerance of the zone meter on 12000 L is not a fault of 500 L. 12000 / 12500 ; 13000 / 12500
        for (double metered : new double[]{12000, 13000}) {
            Run small = run(base().actualIrrigationMm(12.0).actualIrrigationSource("zone_meter").wettedFraction(0.3)
                    .meteredVolumeL(metered).lineCoveredVolumeL(12000.0).expectedVolumeL(500.0).build());
            assertEquals(metered / 12500, small.out("qRatio"), EPS);
            assertFalse(small.codes().contains("SUSPECT_CLOG_OR_LEAK"));
        }
    }

    @Test
    void GT06_sensorDropsFasterThanTheModel_withResidual() {
        Run r = run(base().sensorPrevious(measured(141)).sensor(measured(120)).build());
        // M = 134.90 ; residual = 120-134.90 = -14.90
        // sensor drop = 141-120 = 21 ; model drop = 140-134.90 = 5.10 ; 21-5.10 = 15.90 > 10
        assertEquals(-14.90, r.out("moistureDeltaVsSensorMm"), EPS);
        assertEquals(15.90, r.out("moistureDropExcessMm"), EPS);
        assertEquals(Set.of("MOISTURE_DROP_ANOMALY"), r.codes());
        assertMassBalance(r, 150);
    }

    // ------------------------------------------------------------ f_w of the last wetting

    @Test
    void dryDay_evaporatesOverTheLastWettedFraction() {
        // drip f_w 0.3 yesterday, corn seedling: few = min(1-0.1, 0.3) = 0.3 ; Kr = 1 (De 6 <= REW 9)
        // Ke = min(1*(1.20-0.15), 0.3*1.20) = 0.36 ; ETc = 5*(0.15+0.36) = 2.55 ; De = 6 + 1.80/0.3 = 12
        Run r = run(base().kcb(0.15).fCover(0.1).surfaceDepletionOpenMm(6.0).wettedFractionOpen(0.3).build());
        assertEquals(0.36, r.out("ke"), EPS);
        assertEquals(2.55, r.out("etcMm"), EPS);
        assertEquals(12.0, r.out("surfaceDepletionCloseMm"), EPS);
        assertEquals(0.3, r.out("surfaceWettedFraction"), EPS);
    }

    @Test
    void dryDay_withUnknownLastWetting_fallsBackToSingleKc() {
        Run r = run(base().wettedFractionOpen(null).build());
        assertEquals(0.25, r.out("ke"), EPS); // Kc - Kcb = 1.15 - 0.90
        assertTrue(r.ctx().flags().containsKey("keFallback"));
        assertFalse(r.res().outputs().containsKey("surfaceWettedFraction"), "unknown stays unknown");
    }

    @Test
    void rain_wetsTheWholeSurface_alsoForTheDaysAfterAnIrrigatedDay() {
        Run rain = run(base().rainfall(measured(10)).wettedFractionOpen(0.05).build());
        assertEquals(0.1, rain.step("exposed_wetted_fraction").outputValue(), EPS); // min(1-0.9, 1)
        assertEquals(1.0, rain.out("surfaceWettedFraction"), EPS);
        // both on one day: the day itself uses the line's f_w (spec 5.1), the rain decides what is carried on
        Run both = run(base().rainfall(measured(10)).fCover(0.1).actualIrrigationMm(3.0).wettedFraction(0.3).build());
        assertEquals(0.3, both.step("exposed_wetted_fraction").outputValue(), EPS);
        assertEquals(1.0, both.out("surfaceWettedFraction"), EPS);
        Run drip = run(base().actualIrrigationMm(3.0).wettedFraction(0.3).build());
        assertEquals(0.3, drip.out("surfaceWettedFraction"), EPS);
    }

    @Test
    void evaporationLimitedByTheWaterPresent_alsoLimitsDe() {
        // M_open 0.3 < WP: Ks 0 ; ETc = 5*0.12 = 0.60 > 0.3 present -> share 0.5 ; E = 0.30 ; De = 9 + 0.30/0.1 = 12
        Run r = run(base().openingMm(0.3).build());
        assertEquals(0.3, r.out("etcMm"), EPS);
        assertEquals(12.0, r.out("surfaceDepletionCloseMm"), EPS);
    }

    // ------------------------------------------------------------ zone meter outage, mixed sensors

    @Test
    void zoneMeterOutage_withoutAnEvent_isIncomplete_notZeroIrrigation() {
        Run r = run(base().zoneMeterDataMissing(true).build());
        assertFalse(r.res().accepted());
        assertEquals(List.of("irrigation_actual"), r.res().completeness().get("missing"));
        assertNull(r.res().actualIrrigationMm());

        Run logged = run(base().zoneMeterDataMissing(true).actualIrrigationMm(3.0).wettedFraction(0.3).build());
        assertTrue(logged.res().accepted(), "a logged event tells what ran");
        assertTrue(((List<?>) logged.res().completeness().get("optionalMissing")).contains("zone_meter_volume_l"));

        assertTrue(run(base().build()).res().accepted(), "a zone without a meter keeps 'nothing logged = none'");
    }

    @Test
    void zoneMeterOutage_atACutoffStage_doesNotMatter_butIsNotReportedAsZero() {
        // water is not counted at this stage whatever the meter would have shown: the base day, M 134.90
        WaterBalanceV2Module m = new WaterBalanceV2Module(base().irrigationCutoff(true).zoneMeterDataMissing(true).build());
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        Run r = new Run(ctx, m.resultOf(ctx));
        assertTrue(r.res().accepted());
        assertEquals(134.90, r.res().closingMm(), EPS);
        assertEquals(0, r.res().effectiveIrrigationMm(), EPS);
        assertNull(r.res().actualIrrigationMm(), "unknown, never 0");
        assertFalse(ctx.flags().containsKey("irrigationAssumedNone"));
        assertTrue(r.step("irrigation_three_way").note().contains("zone meter down"));
        assertTrue(m.undecidedCodes(ctx).contains("IRRIGATION_AFTER_CUTOFF"));
    }

    @Test
    void moistureDrop_isNotComparedAcrossSources() {
        WaterBalanceV2Module m = new WaterBalanceV2Module(base().sensorPrevious(measured(141))
                .sensor(new Reading(120.0, "measured", "telemetry_features")).build());
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        assertFalse(m.resultOf(ctx).outputs().containsKey("moistureDropExcessMm"));
        assertTrue(ctx.alerts().stream().noneMatch(a -> a.code().equals("MOISTURE_DROP_ANOMALY")));
        assertTrue(m.undecidedCodes(ctx).contains("MOISTURE_DROP_ANOMALY"));
    }

    @Test
    void codesWithoutTheirInput_areUndecided() {
        WaterBalanceV2Module m = new WaterBalanceV2Module(base().tempMax(missing()).build());
        assertEquals(Set.of("HEAT_STRESS", "MOISTURE_DROP_ANOMALY", "SUSPECT_CLOG_OR_LEAK"),
                m.undecidedCodes(new CalculationEngine().run(m, m.newContext())));
        WaterBalanceV2Module all = new WaterBalanceV2Module(base().sensorPrevious(measured(141)).sensor(measured(136))
                .actualIrrigationMm(6.0).wettedFraction(0.3).meteredVolumeL(6000.0).expectedVolumeL(6000.0).build());
        assertEquals(Set.of(), all.undecidedCodes(new CalculationEngine().run(all, all.newContext())));
    }

    // ------------------------------------------------------------ recommendation variants

    @Test
    void forecastEt0_isAddedToTomorrowsDeficit() {
        Run r = run(base().openingMm(112.0).et0Forecast(new Reading(4.0, "imported", "weather_api")).build());
        // projected = 106.90 - 4*1.15 = 102.30 ; deficit = 142 - 102.30 = 39.70
        assertEquals(39.70, r.out("recommendedIrrigationMm"), EPS);
    }

    @Test
    void salinity_addsTheLeachingRequirement() {
        Run r = run(base().openingMm(112.0).waterEcDsM(1.0).ecThresholdDsM(1.7).build());
        // LR = 1/(5*1.7-1) = 1/7.5 = 0.13333 ; I_rec = 35.10/(1-0.13333) = 40.50
        assertEquals(0.133, r.out("leachingRequirement"), EPS);
        assertEquals(40.50, r.out("recommendedIrrigationMm"), EPS);
    }

    @Test
    void waterTooSaltyToLeach_skipsTheLeachingStep_neverDividesByZero() {
        // 5*1.7 - 8.5 = 0
        Run r = run(base().openingMm(112.0).waterEcDsM(8.5).ecThresholdDsM(1.7).build());
        assertEquals(35.10, r.out("recommendedIrrigationMm"), EPS);
        assertEquals(Boolean.TRUE, r.res().flags().get("leachingNotPossible"));
        assertFalse(r.res().outputs().containsKey("leachingRequirement"));
    }

    @Test
    void cutoffStage_ignoresIrrigation_andRecommendsNothing() {
        Run r = run(base().openingMm(112.0).irrigationCutoff(true).actualIrrigationMm(6.0).wettedFraction(1.0).build());
        assertEquals(6.0, r.res().actualIrrigationMm(), EPS);
        assertEquals(0.0, r.res().effectiveIrrigationMm(), EPS);
        assertEquals(0.0, r.out("recommendedIrrigationMm"), EPS);
        assertEquals(Set.of("IRRIGATION_AFTER_CUTOFF", "LOW_MOISTURE_WARN"), r.codes());
    }

    @Test
    void plannedActualEffective_areThreeNumbers_andDeviationIsFlagged() {
        Run r = run(base().plannedIrrigationMm(12.0).actualIrrigationMm(8.0).wettedFraction(0.3).build());
        assertEquals(12.0, r.res().plannedIrrigationMm(), EPS);
        assertEquals(8.0, r.res().actualIrrigationMm(), EPS);
        assertEquals(7.2, r.res().effectiveIrrigationMm(), EPS);
        assertEquals(Set.of("IRRIGATION_DEVIATES_FROM_PLAN"), r.codes());
    }

    // ------------------------------------------------------------ evaporation and Kc variants

    @Test
    void dryingSurface_reducesKr() {
        Run r = run(base().surfaceDepletionOpenMm(18.9).build());
        // Kr = (20-18.9)/(20-9) = 0.1 ; Ke = min(0.1*0.30, 0.12) = 0.03 ; ETc = 5*0.93 = 4.65
        // De = 18.9 + 5*0.03/0.1 = 20.4 -> capped at TEW 20
        assertEquals(0.03, r.out("ke"), EPS);
        assertEquals(4.65, r.out("etcMm"), EPS);
        assertEquals(20.0, r.out("surfaceDepletionCloseMm"), EPS);
    }

    @Test
    void cropCoefficient_isCappedAtKcMax() {
        Run r = run(base().tempMax(measured(50)).build());
        // HM 1.30 -> Kcb_adj 1.17 ; 1.17+0.12 = 1.29 -> Kc_max 1.20 ; ETc = 6.00
        assertEquals(6.0, r.out("etcMm"), EPS);
    }

    @Test
    void unknownSurfaceDepletion_usesSingleKcFallback_andStaysUnknown() {
        Run r = run(base().surfaceDepletionOpenMm(null).build());
        // Ke = Kc - Kcb = 1.15-0.90 = 0.25 ; ETc = 5*1.15 = 5.75 ; M = 134.25
        assertEquals(5.75, r.out("etcMm"), EPS);
        assertEquals(134.25, r.res().closingMm(), EPS);
        assertFalse(r.res().outputs().containsKey("surfaceDepletionCloseMm"), "De must not be guessed");
        assertEquals(Set.of("KE_SINGLE_KC_FALLBACK"), r.codes());
        assertEquals("estimated", r.res().completeness().get("resultQuality"));
    }

    @Test
    void unknownSurfaceDepletion_isResetToZero_onlyByAWettingOfTewOrMore() {
        // R_eff = (24-1.8)*0.9 = 19.98 < 20 ; (24.1-1.8)*0.9 = 20.07 >= 20
        assertFalse(run(base().surfaceDepletionOpenMm(null).rainfall(measured(24)).build())
                .res().outputs().containsKey("surfaceDepletionCloseMm"));
        assertEquals(0.0, run(base().surfaceDepletionOpenMm(null).rainfall(measured(24.1)).build())
                .out("surfaceDepletionCloseMm"), EPS);
    }

    @Test
    void irrigatedDay_withUnknownWettedFraction_fallsBack() {
        Run r = run(base().actualIrrigationMm(3.0).wettedFraction(null).build());
        assertEquals(Set.of("KE_SINGLE_KC_FALLBACK"), r.codes());
        assertFalse(r.res().outputs().containsKey("surfaceDepletionCloseMm"));
    }

    @Test
    void cropWithoutDualParameters_usesSingleKc() {
        Run r = run(base().kcb(null).kcMax(null).tempMax(measured(40)).build());
        // ETc = 5*1.15*1.10 = 6.325 ; no transpiration split
        assertEquals(6.325, r.out("etcMm"), EPS);
        assertFalse(r.res().outputs().containsKey("tActMm"));
        assertEquals(Boolean.TRUE, r.res().flags().get("singleKc"));
        assertTrue(r.step("crop_et").note().contains("single_kc"));
        assertEquals(Set.of("HEAT_STRESS"), r.codes(), "no KE_SINGLE_KC_FALLBACK: there is no Ke to fall back from");
    }

    @Test
    void exposure_scalesTranspiration_evenWithoutTmax() {
        Run r = run(base().tempMax(missing()).exposureIndex(1.1).build());
        // heat term skipped ; HM = 1 + 1*(1.1-1) = 1.10 ; ETc = 5*(0.99+0.12) = 5.55
        assertEquals(1.10, r.out("heatMultiplier"), EPS);
        assertEquals(5.55, r.out("etcMm"), EPS);
        assertEquals(Set.of(), r.codes());
        assertTrue(r.step("heat_term").note().startsWith("skipped: temp_max_c missing"));
    }

    @Test
    void missingOptionalParameters_skipOnlyTheirSteps() {
        Run r = run(base().interceptionCapacityMm(null).exposureIndex(null).rainfall(measured(10)).build());
        // no interception: R_eff = 10*0.9 = 9 ; no exposure: HM = 1
        assertTrue(r.res().accepted());
        assertEquals(9.0, r.out("effectiveRainMm"), EPS);
        assertEquals(1.0, r.out("heatMultiplier"), EPS);
        assertFalse(r.res().outputs().containsKey("interceptionMm"));
    }

    @Test
    void etIsLimitedToTheWaterThatExists() {
        // M_open 1, ET0 20: Ks 0 ; Ke 0.12 -> ETc 2.40 > 1 -> only 1 mm can leave, M = 0
        Run r = run(base().openingMm(1.0).et0(measured(20)).build());
        assertEquals(1.0, r.out("etcMm"), EPS);
        assertEquals(0.0, r.res().closingMm(), EPS);
        assertEquals(Boolean.TRUE, r.res().flags().get("etLimitedByWater"));
        assertMassBalance(r, 150);
    }

    // ------------------------------------------------------------ Hargreaves

    @Test
    void ra_matchesFao56Example8() {
        // FAO-56 example 8: 20 deg S, 3 September (J = 246) -> Ra = 32.2 MJ/m2/day = 13.1 mm/day
        assertEquals(13.1, WaterBalanceV2Module.extraterrestrialRadiationMm(-20, 246), 0.05);
        assertEquals(0.0, WaterBalanceV2Module.extraterrestrialRadiationMm(80, 1), 1e-9, "polar night, not NaN");
    }

    @Test
    void hargreaves_matchesFao56Example20() {
        // FAO-56 example 20: Lyon 45 deg 43' N, July, T_max 26.6, T_min 14.8 -> ET0 = 5.0 mm/day (mid-month, J = 196)
        double ra = WaterBalanceV2Module.extraterrestrialRadiationMm(45.7167, 196);
        assertEquals(5.0, WaterBalanceV2Module.hargreavesEt0Mm(ra, 26.6, 14.8), 0.05);
    }

    @Test
    void hargreaves_neverDoubleCountsHeat() {
        Run r = run(base().et0(missing()).tempMax(measured(36)).tempMin(measured(24)).latitudeDeg(0.0).build());
        // J = 1, latitude 0: dr = 1.032995 ; declination = 0.409*sin(2pi/365-1.39) = -0.40101 ; ws = pi/2
        // Ra = 37.5860*1.032995*cos(0.40101) = 35.7460 MJ = 14.5844 mm
        // ET0 = 0.0023*14.5844*(30+17.8)*sqrt(12) = 5.5544
        // T_max 36 > 35 would give 0.02*1, but the term is omitted: HM = 1 ; ETc = 5.5544*1.02 = 5.6655 ; M = 134.3345
        assertEquals(5.554, r.out("et0Mm"), EPS);
        assertEquals(1.0, r.out("heatMultiplier"), EPS);
        assertEquals(5.665, r.out("etcMm"), EPS);
        assertEquals(134.335, r.res().closingMm(), EPS);
        assertEquals(Set.of("ET0_HARGREAVES", "HEAT_STRESS"), r.codes());
        assertEquals("estimated", r.res().completeness().get("resultQuality"));
        assertTrue(r.step("heat_term").note().contains("Hargreaves"));
        // the exposure term still applies: HM = 1.1
        Run e = run(base().et0(missing()).tempMax(measured(36)).tempMin(measured(24)).latitudeDeg(0.0)
                .exposureIndex(1.1).build());
        assertEquals(1.1, e.out("heatMultiplier"), EPS);
    }

    // ------------------------------------------------------------ incomplete

    private static void assertIncomplete(Run r, String... missing) {
        assertEquals("incomplete", r.res().acceptance());
        assertNull(r.res().closingMm(), "no closing storage may be invented");
        assertNull(r.res().waterStatus());
        assertEquals(List.of(missing), r.res().completeness().get("missing"));
        assertEquals(Set.of("DATA_INCOMPLETE"), r.codes());
        List<TraceStep> t = r.ctx().traceV2();
        assertEquals(13, t.size());
        assertEquals("input_completeness", t.get(0).step());
        assertTrue(t.subList(1, 13).stream().allMatch(s -> s.outputValue() == null && s.note().startsWith("skipped:")));
    }

    @Test
    void missingRain_isIncomplete() {
        assertIncomplete(run(base().rainfall(missing()).build()), "rainfall_mm");
        assertIncomplete(run(base().rainfall(new Reading(0.0, "missing", "manual")).build()), "rainfall_mm");
    }

    @Test
    void missingEt0_withoutHargreavesInputs_isIncomplete() {
        assertIncomplete(run(base().et0(missing()).build()), "et0_mm");
        assertIncomplete(run(base().et0(missing()).tempMin(measured(20)).build()), "et0_mm"); // no latitude
        // T_min above T_max would need the root of a negative number
        assertIncomplete(run(base().et0(missing()).tempMin(measured(31)).latitudeDeg(0.0).build()), "et0_mm");
    }

    @Test
    void plannedButUnloggedIrrigation_isIncomplete() {
        Run r = run(base().plannedIrrigationMm(12.0).build());
        assertIncomplete(r, "irrigation_actual");
        assertEquals(12.0, r.res().plannedIrrigationMm(), EPS);
        assertNull(r.res().actualIrrigationMm());
    }

    @Test
    void noOpening_isIncomplete() {
        assertIncomplete(run(base().openingMm(null).openingBasis(null).openingGapDays(null).build()), "opening_storage");
    }

    @Test
    void staleOpening_isAcceptedButWarned() {
        Run r = run(base().openingGapDays(3).build());
        assertTrue(r.res().accepted());
        assertEquals(Set.of("OPENING_STALE"), r.codes());
    }

    @Test
    void impossibleParameters_areAValidationFailure() {
        assertThrows(IllegalArgumentException.class, () -> new WaterBalanceV2Module(base().wiltingPointMm(150).build()));
        assertThrows(IllegalArgumentException.class, () -> new WaterBalanceV2Module(base().tewMm(9.0).build()));
        assertThrows(IllegalArgumentException.class, () -> new WaterBalanceV2Module(base().irrigationEfficiency(0).build()));
    }

    // ------------------------------------------------------------ properties

    @Test
    void property_massBalanceCloses_storageStaysInRange_andNothingIsNaN() {
        Random rnd = new Random(20270101);
        for (int i = 0; i < 5000; i++) {
            double fc = 60 + rnd.nextDouble() * 200, wp = fc * rnd.nextDouble() * 0.8;
            double p = i % 50 == 0 ? 1 : i % 50 == 1 ? 0 : rnd.nextDouble();
            boolean irrigated = rnd.nextInt(3) == 0;
            WaterBalanceV2Input in = base()
                    .fieldCapacityMm(fc).wiltingPointMm(wp).depletionFraction(p).runoffFactor(rnd.nextDouble())
                    .maxDailyDrainageMm(rnd.nextDouble() * 60)
                    .openingMm(rnd.nextDouble() * fc * 1.1)
                    .rainfall(measured(rnd.nextBoolean() ? 0 : rnd.nextDouble() * 200)).et0(measured(rnd.nextDouble() * 15))
                    .tempMax(rnd.nextInt(4) == 0 ? missing() : measured(20 + rnd.nextDouble() * 25))
                    .actualIrrigationMm(irrigated ? rnd.nextDouble() * 50 : null)
                    .wettedFraction(rnd.nextInt(4) == 0 ? null : 0.05 + 0.95 * rnd.nextDouble())
                    .surfaceDepletionOpenMm(rnd.nextInt(4) == 0 ? null : rnd.nextDouble() * 20)
                    .wettedFractionOpen(rnd.nextInt(4) == 0 ? null : 0.05 + 0.95 * rnd.nextDouble())
                    .fCover(rnd.nextInt(5) == 0 ? 1.0 : rnd.nextDouble())
                    .exposureIndex(0.5 + rnd.nextDouble())
                    .kcb(rnd.nextInt(5) == 0 ? null : rnd.nextDouble() * 1.3)
                    .build();
            Run r = run(in);
            assertTrue(r.res().accepted());
            assertMassBalance(r, Math.round(fc * 1000) / 1000.0);
            Object de = r.res().outputs().get("surfaceDepletionCloseMm");
            if (de != null) assertTrue((double) de >= 0 && (double) de <= 20, "De in [0, TEW]");
            for (TraceStep s : r.ctx().traceV2()) {
                if (s.outputValue() != null) assertTrue(Double.isFinite(s.outputValue()));
                for (TraceValue v : s.inputs().values()) assertTrue(v.value() == null || Double.isFinite(v.value()));
            }
        }
    }

    @Test
    void sameInputs_giveIdenticalResultAndTrace() {
        WaterBalanceV2Input in = base().rainfall(measured(12)).build();
        Run a = run(in), b = run(in);
        assertEquals(a.res(), b.res());
        assertEquals(a.ctx().traceV2(), b.ctx().traceV2());
        for (int i = 0; i < a.ctx().traceV2().size(); i++) assertEquals(i + 1, a.ctx().traceV2().get(i).seq());
    }
}
