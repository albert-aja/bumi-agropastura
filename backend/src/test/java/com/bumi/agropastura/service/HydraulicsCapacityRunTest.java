package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * hydraulics.capacity@1 through the database. Today is 3 January 2027. L-A (100 L/min) hangs on P-1; L-B (250) and
 * L-C (80) on P-1 and P-2. The tests set the rated flows to P-1 150 and P-2 100.
 */
class HydraulicsCapacityRunTest extends FieldModulesTestBase {

    static final String M = "hydraulics.capacity", OVER = "PUMP_CAPACITY_EXCEEDED", POWER = "POWER_CAP_EXCEEDED",
            UNCHECKED = "CAPACITY_UNCHECKED";
    static final UUID P1 = UUID.fromString("f1000000-0000-0000-0000-000000000001");
    static final LocalDate D4 = D3.plusDays(1), D5 = D3.plusDays(2);

    @Autowired HydraulicsCapacityService capacity;
    @Autowired PowerSupplyService power;

    private void smallPumps() {
        jdbc.update("update pumps set rated_flow_l_min = case code when 'P-1' then 150 else 100 end where code in ('P-1', 'P-2')");
    }

    private void plan(UUID zone, UUID line, LocalDate d, String start, String minutes) {
        inputs.savePlan(zones.selectById(zone), new IrrigationPlanRequest(zone, line, d, bd("5"), null,
                start == null ? null : LocalTime.parse(start), bd(minutes)), null, false);
    }

    @Test
    void overlappingPlans_raiseAFarmAlert_andACancelledPlanResolvesIt() {
        smallPumps();
        plan(CORN01, LINE_A, D4, "06:00", "60");
        plan(CORN02, LINE_C, D4, "06:00", "60");
        assertEquals(List.of(D4), pending(M, FARM));
        drain();
        assertFalse(live(OVER), "180 of 250 L/min");
        plan(NAPIER, LINE_B, D4, "06:30", "60");
        drain();
        var a = alertsOf(OVER).get(0);
        assertNull(a.getZoneId());
        assertEquals(FARM + ":" + OVER + ":" + D4, a.getDedupKey());
        assertEquals("Planned irrigation needs 430 L/min from P-1+P-2 at 06:30-07:00; the rated flow is 250 L/min.", a.getMessage());
        assertEquals(3, jdbc.queryForObject("select count(*) from run_input_refs where run_id = ? and ref_type = 'irrigation_plan'",
                Integer.class, latest(M, FARM, D4).getRunId()));

        jdbc.update("update irrigation_plans set status = 'cancelled' where zone_id = ? and plan_date = ?", NAPIER, D4);
        capacity.run(M, FARM, FARM, D4, key(), null);
        assertFalse(live(OVER));
    }

    @Test
    void daysDoNotTouchEachOther_andAPassedDayIsClosedByTheNextMorning() {
        smallPumps();
        plan(NAPIER, LINE_B, D4, null, null);
        plan(NAPIER, LINE_B, D5, "06:00", "30");
        drain();
        assertTrue(live(UNCHECKED), "4 January has no start time");
        assertFalse(live(OVER), "250 of 250 L/min on 5 January");
        assertEquals("INFO", alertsOf(UNCHECKED).get(0).getSeverity());

        clock.now = local(D5, "01:30");
        scheduler.tick();
        assertEquals(List.of(D5), pending(M, FARM));
        drain();
        assertFalse(live(UNCHECKED));
        assertEquals("skipped", capacity.run(M, FARM, FARM, D4, key(), null).status(), "nothing left to plan");
    }

    @Test
    void aPlanPastMidnight_isCheckedOnBothDays() {
        smallPumps();
        plan(NAPIER, LINE_B, D3, "23:30", "60");
        assertEquals(List.of(D3, D4), pending(M, FARM));
        plan(CORN01, LINE_A, D4, "00:00", "60");
        drain();
        assertEquals(D4, alertsOf(OVER).get(0).getLastSeenDate());
        assertEquals(1, alertsOf(OVER).size(), "350 of 250 L/min only from 00:00 to 00:30");
    }

    @Test
    void schedule_needsBothValuesAndALine_andAPastPlanQueuesNothing() {
        assertThrows(IllegalArgumentException.class, () -> plan(NAPIER, LINE_B, D4, "06:00", null));
        assertThrows(IllegalArgumentException.class, () -> plan(NAPIER, LINE_B, D4, null, "60"));
        assertThrows(IllegalArgumentException.class, () -> plan(NAPIER, null, D4, "06:00", "60"));
        plan(NAPIER, LINE_B, D1, "06:00", "60");
        assertEquals(List.of(), pending(M, FARM));
    }

    @Test
    void powerLimits_reRunThePlannedDays() {
        plan(CORN01, LINE_A, D4, "06:00", "60");
        drain();
        UUID supply = power.create(FARM, new PowerSupplyRequest("GEN", "Generator", D1, bd("5000")), null);
        power.addLoad(FARM, supply, new PowerLoadRequest(P1, D1, bd("7500")), null);
        assertEquals(List.of(D4), pending(M, FARM));
        drain();
        assertEquals("Planned irrigation needs 7500 W from supply GEN at 06:00-07:00; the limit is 5000 W.",
                alertsOf(POWER).get(0).getMessage());
        power.addLimit(FARM, supply, new PowerLimitRequest(D4, bd("8000")), null);
        drain();
        assertFalse(live(POWER));
        assertEquals(List.of(bd("8000.0"), bd("5000.0")), power.list(FARM).stream().filter(s -> s.id().equals(supply))
                .findFirst().orElseThrow().limits().stream().map(PowerLimitDto::maxPowerW).toList());

        assertThrows(IllegalArgumentException.class, () -> power.create(FARM, new PowerSupplyRequest("GEN", "x", D1, bd("1")), null));
        UUID foreign = jdbc.queryForObject("select id from pumps where code = 'P-9'", UUID.class);
        assertThrows(AccessDeniedException.class, () -> power.addLoad(FARM, supply, new PowerLoadRequest(foreign, D1, bd("1")), null));
    }

    @Test
    void aPowerChange_isSilentAboutPlansBeyondTheWindow() {
        plan(CORN01, LINE_A, D4, "06:00", "60");
        plan(CORN01, LINE_A, D4.plusDays(90), "06:00", "60");
        drain();
        power.create(FARM, new PowerSupplyRequest("GEN", "Generator", D1, bd("5000")), null);
        assertEquals(List.of(D4), pending(M, FARM));
        assertFalse(live("RECALC_WINDOW_EXCEEDED"), "the daily run checks that day when it comes");
    }

    @Test
    void nightlyJob_checksTodayOnce_onlyForFarmsWithPlans() {
        scheduler.tick();
        assertEquals(List.of(), pending(M, FARM));
        plan(CORN01, LINE_A, D3, "18:00", "60");
        drain();
        clock.now = local(D3, "13:00");
        scheduler.tick();
        assertEquals(List.of(D3), pending(M, FARM));
        drain();
        jdbc.update("update calc_jobs set created_at = ?::timestamptz where module_key = ?", clock.now.toString(), M);
        scheduler.tick();
        assertEquals(List.of(), pending(M, FARM));
    }
}
