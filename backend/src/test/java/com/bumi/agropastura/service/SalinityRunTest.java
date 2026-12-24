package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.LineAttributeRequest;
import com.bumi.agropastura.dto.ApiDtos.SoilTestRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** flora.salinity@1 through the database, on Z-CORN-02 (corn, threshold EC_e 1.7 dS/m; line L-C). */
class SalinityRunTest extends FieldModulesTestBase {

    static final String CODE = "SALINITY_LEACHING_REQUIRED";

    @Autowired SalinityService salinity;
    @Autowired SoilTestService soilTests;
    @Autowired com.bumi.agropastura.platform.jobs.CascadeService cascade;

    private void soil(LocalDate d, String ecE) {
        soilTests.add(zones.selectById(CORN02), new SoilTestRequest(CORN02, d, bd(ecE), "manual", "measured", null), null);
    }

    private void water(LocalDate from, String ecW) {
        lineAttributes.add(FARM, new LineAttributeRequest(LINE_C, from, "drip", bd("0.3"), bd(ecW), null), null);
    }

    private ModuleRunRecorder.Outcome run(LocalDate d) {
        return salinity.run("flora.salinity", FARM, CORN02, d, key(), null);
    }

    @Test
    void nightlyJob_raisesTheAlert_withLineage() {
        water(D1, "1.2");
        soil(D1, "2.5");
        assertEquals(List.of(), pending("flora.salinity", CORN02), "nothing calculated yet: the nightly job picks it up");
        scheduler.tick();
        assertEquals(0, scheduler.tick(), "once per zone and day");
        assertEquals(List.of(D2), pending("flora.salinity", CORN02));
        drain();
        var r = latest("flora.salinity", CORN02, D2);
        assertEquals(0.164, num(r.getOutputs(), "leachingRequirement"), 1e-9);
        assertEquals(0.8, num(r.getOutputs(), "soilEcExcessDsM"), 1e-9);
        assertEquals("L-C", r.getOutputs().get("waterLine"));
        assertEquals(CORN02, alertsOf(CODE).get(0).getZoneId());
        assertEquals(List.of("batch", "calc_config_version", "crop_water_param_version", "irrigation_line_attribute_version",
                "soil_test"), jdbc.queryForList("select ref_type from run_input_refs where run_id = ? order by 1",
                String.class, r.getRunId()));
    }

    @Test
    void lateSoilTest_reRunsTheCalculatedDays_andResolves() {
        soil(D1, "2.5");
        run(D1);
        run(D2);
        assertTrue(live(CODE));
        soil(D2, "1.0");
        assertEquals(List.of(D2), pending("flora.salinity", CORN02));
        drain();
        assertFalse(live(CODE));
        soil(D1, "1.1"); // a correction of the first test: the last row for a sample date wins
        assertEquals(List.of(D1, D2), pending("flora.salinity", CORN02));
        drain();
        assertEquals(-0.6, num(latest("flora.salinity", CORN02, D1).getOutputs(), "soilEcExcessDsM"), 1e-9);
    }

    @Test
    void lateWaterTest_reRunsTheZonesOfTheLine() {
        soil(D1, "1.0");
        run(D1);
        run(D2);
        water(D2, "1.2");
        assertEquals(List.of(D2), pending("flora.salinity", CORN02));
    }

    @Test
    void olderRun_andRunWithoutASoilTest_leaveTheAlertAlone() {
        water(D1, "1.2");
        soil(D1, "1.0");
        soil(D2, "2.5");
        run(D2);
        assertTrue(live(CODE));
        run(D1);
        assertTrue(live(CODE), "1 Jan is older than the day the alert was last seen");

        // more than 365 days later the test no longer counts: nothing is decided
        clock.now = local(D2.plusDays(368), "12:00");
        var o = run(D2.plusDays(366));
        assertEquals("completed", o.status());
        assertFalse(result(o.runId()).getOutputs().containsKey("soilEcExcessDsM"));
        assertTrue(live(CODE));
    }

    @Test
    void windowExceeded_ofSalinityAndWater_areTwoAlerts() {
        cascade.reportWindowExceeded(CORN02, "water_balance", D1, D2, 60);
        cascade.reportWindowExceeded(FARM, CORN02, CORN02, "flora.salinity", D1, D3, 60);
        cascade.reportWindowExceeded(CORN02, "water_balance", D1, D2, 60);
        assertEquals(java.util.Set.of("water_balance", "flora.salinity"), java.util.Set.copyOf(
                alertsOf("RECALC_WINDOW_EXCEEDED").stream().map(a -> a.getDetails().get("moduleKey")).toList()));
        assertEquals(CORN02 + ":RECALC_WINDOW_EXCEEDED", alertsOf("RECALC_WINDOW_EXCEEDED").stream()
                .filter(a -> "water_balance".equals(a.getDetails().get("moduleKey"))).findFirst().orElseThrow().getDedupKey());
    }

    @Test
    void futureSampleDate_isRefused_andQualityIsThatOfTheTest() {
        assertThrows(IllegalArgumentException.class, () -> soil(D3.plusDays(1), "1.0"));
        water(D1, "1.2");
        assertNull(result(run(D1).runId()).getCompleteness().get("resultQuality"), "the quality of a water test is not stored");
        soilTests.add(zones.selectById(CORN02), new SoilTestRequest(CORN02, D1, bd("1"), "manual", "imported", null), null);
        assertEquals("imported", result(run(D1).runId()).getCompleteness().get("resultQuality"));
    }

    @Test
    void nothingMeasured_orNoCropThreshold() {
        assertEquals("skipped", run(D1).status());
        // napier has no EC_e threshold
        soilTests.add(zones.selectById(NAPIER), new SoilTestRequest(NAPIER, D1, bd("9"), "manual", "measured", null), null);
        UUID run = salinity.run("flora.salinity", FARM, NAPIER, D1, key(), null).runId();
        assertEquals("incomplete", result(run).getAcceptanceStatus());
        assertFalse(live(CODE));
    }
}
