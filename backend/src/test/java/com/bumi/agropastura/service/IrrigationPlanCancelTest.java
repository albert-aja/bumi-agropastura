package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST .../irrigation-plans/{planId}/cancel against the dev seed. Today is 3 January 2027. */
@AutoConfigureMockMvc
class IrrigationPlanCancelTest extends FieldModulesTestBase {

    static final String M = "hydraulics.capacity", OVER = "PUMP_CAPACITY_EXCEEDED", WATER = "water_balance";
    static final UUID BRAVO = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final LocalDate D4 = D3.plusDays(1), D5 = D3.plusDays(2);

    @Autowired MockMvc mvc;
    @Autowired PlatformTransactionManager txm;

    private void smallPumps() {
        jdbc.update("update pumps set rated_flow_l_min = case code when 'P-1' then 150 else 100 end where code in ('P-1', 'P-2')");
    }

    private UUID plan(UUID zone, UUID line, LocalDate d, String start, String minutes) {
        return inputs.savePlan(zones.selectById(zone), new IrrigationPlanRequest(zone, line, d, bd("5"), null,
                start == null ? null : LocalTime.parse(start), bd(minutes)), SUPERVISOR, false);
    }

    private ResultActions cancel(UUID user, UUID farm, UUID planId, String body) throws Exception {
        var req = post("/api/v1/farms/" + farm + "/irrigation-plans/" + planId + "/cancel")
                .with(jwt().jwt(j -> j.subject(user.toString()).audience(List.of("authenticated"))));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }

    private Map<String, Object> row(UUID planId) {
        return jdbc.queryForMap("select status, cancelled_by, cancelled_at, cancel_reason from irrigation_plans where id = ?", planId);
    }

    private UUID overloadedDay(LocalDate day) {
        smallPumps();
        plan(CORN01, LINE_A, day, "06:00", "60");
        plan(CORN02, LINE_C, day, "06:00", "60");
        UUID third = plan(NAPIER, LINE_B, day, "06:30", "60");
        drain();
        assertTrue(live(OVER));
        return third;
    }

    @Test
    void cancelling_keepsTheRow_recordsWhoWhenWhy_andClearsTheCapacityAlert() throws Exception {
        UUID id = overloadedDay(D4);
        cancel(SUPERVISOR, FARM, id, "{\"reason\":\"  rain expected \"}").andExpect(status().isOk());

        Map<String, Object> r = row(id);
        assertEquals("cancelled", r.get("status"));
        assertEquals(SUPERVISOR, r.get("cancelled_by"));
        assertNotNull(r.get("cancelled_at"));
        assertEquals("rain expected", r.get("cancel_reason"));
        assertEquals(List.of(D4), pending(M, FARM));
        drain();
        assertFalse(live(OVER));
    }

    @Test
    void upcomingShowsOnlyThisFarmsPlannedRowsFromItsLocalToday() throws Exception {
        UUID past = plan(CORN01, LINE_A, D3.minusDays(1), null, null);
        UUID today = plan(CORN01, LINE_A, D3, "09:15", "30");
        UUID cancelled = plan(CORN02, LINE_C, D4, null, null);
        cancel(SUPERVISOR, FARM, cancelled, null).andExpect(status().isOk());
        UUID foreign = UUID.randomUUID();
        assertEquals(1, jdbc.update("""
                insert into irrigation_plans (id, farm_id, zone_id, plan_date, planned_depth_mm)
                select ?, farm_id, id, ?::date, 5 from zones where farm_id = ? order by code limit 1""",
                foreign, D4.toString(), BRAVO));

        String url = "/api/v1/farms/" + FARM + "/irrigation-plans";
        var operator = jwt().jwt(j -> j.subject(OPERATOR.toString()).audience(List.of("authenticated")));
        mvc.perform(get(url).param("upcoming", "true").with(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')].startTime", today).isNotEmpty())
                .andExpect(jsonPath("$[?(@.id == '%s')]", past).isEmpty())
                .andExpect(jsonPath("$[?(@.id == '%s')]", cancelled).isEmpty())
                .andExpect(jsonPath("$[?(@.id == '%s')]", foreign).isEmpty());
        mvc.perform(get(url).with(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')]", cancelled).isNotEmpty());
    }

    @Test
    void theReasonIsOptional_andASecondCancelIsRejected() throws Exception {
        UUID id = plan(CORN01, LINE_A, D4, null, null);
        cancel(SUPERVISOR, FARM, id, null).andExpect(status().isOk());
        assertNull(row(id).get("cancel_reason"));
        cancel(SUPERVISOR, FARM, id, "{\"reason\":\"again\"}").andExpect(status().isConflict());
        assertNull(row(id).get("cancel_reason"), "the first cancel stays as it was");
    }

    @Test
    void aSupersededPlanIsRejected_andALongReasonIsABadRequest() throws Exception {
        UUID id = plan(CORN01, LINE_A, D4, null, null);
        cancel(SUPERVISOR, FARM, id, "{\"reason\":\"" + "x".repeat(501) + "\"}").andExpect(status().isBadRequest());
        assertEquals("planned", row(id).get("status"));
        jdbc.update("update irrigation_plans set status = 'superseded' where id = ?", id);
        cancel(SUPERVISOR, FARM, id, null).andExpect(status().isConflict());
    }

    @Test
    void rolesAndFarmsAreEnforced() throws Exception {
        UUID id = plan(CORN01, LINE_A, D4, null, null);
        cancel(OPERATOR, FARM, id, null).andExpect(status().isForbidden());
        cancel(UUID.randomUUID(), FARM, id, null).andExpect(status().isForbidden());
        UUID foreign = UUID.randomUUID();
        assertEquals(1, jdbc.update("""
                insert into irrigation_plans (id, farm_id, zone_id, plan_date, planned_depth_mm)
                select ?, farm_id, id, ?::date, 5 from zones where farm_id = ? order by code limit 1""",
                foreign, D4.toString(), BRAVO));
        cancel(SUPERVISOR, FARM, foreign, null).andExpect(status().isNotFound());
        cancel(SUPERVISOR, FARM, UUID.randomUUID(), null).andExpect(status().isNotFound());
        assertEquals("planned", row(foreign).get("status"));
        assertEquals("planned", row(id).get("status"));
    }

    @Test
    void anOvernightPlanIsRecalculatedOnBothDays() throws Exception {
        UUID id = plan(CORN01, LINE_A, D4, "23:30", "60");
        drain();
        cancel(SUPERVISOR, FARM, id, null).andExpect(status().isOk());
        assertEquals(List.of(D4, D5), pending(M, FARM));
    }

    @Test
    void cancellingAPassedPlanRecalculatesToday_whichClosesItsStaleAlert() throws Exception {
        UUID id = overloadedDay(D4);
        clock.now = local(D5, "12:00");
        cancel(SUPERVISOR, FARM, id, null).andExpect(status().isOk());
        assertEquals(List.of(D5), pending(M, FARM));
        drain();
        assertFalse(live(OVER));
    }

    @Test
    void anExistingWaterBalanceRunIsQueuedAgain_andNoLongerSeesThePlan() throws Exception {
        UUID id = plan(CORN01, LINE_A, D3, null, null);
        drain();
        jdbc.update("delete from batches where zone_id = ? and status = 'planned'", CORN01); // rolled back with the test
        assertEquals(1, jdbc.update("update batches set end_date = null where zone_id = ? and status = 'active'", CORN01), "the seeded batch ends before the test's today");
        RunResultDto first = runService.run(zones.selectById(CORN01), D3, key(), SUPERVISOR);
        assertNotEquals("failed", first.status(), first.errorDetail());
        UUID before = first.runId();
        assertEquals(1, planRefs(before, id));
        cancel(SUPERVISOR, FARM, id, null).andExpect(status().isOk());
        assertEquals(List.of(D3), pending(WATER, CORN01));
        Long job = jdbc.queryForObject("select id from calc_jobs where subject_id = ? and module_key = ? and status = 'pending'",
                Long.class, CORN01, WATER);
        drain();
        UUID after = jdbc.queryForObject("select run_id from calc_jobs where id = ?", UUID.class, job);
        assertNotNull(after);
        assertEquals(0, planRefs(after, id));
    }

    private int planRefs(UUID run, UUID planId) {
        return jdbc.queryForObject("select count(*) from run_input_refs where run_id = ? and ref_id = ?", Integer.class, run, planId);
    }

    @Test
    void withoutAWaterBalanceRunNothingIsQueuedForTheZone() throws Exception {
        UUID id = plan(CORN01, LINE_A, D4, null, null);
        drain();
        cancel(SUPERVISOR, FARM, id, null).andExpect(status().isOk());
        assertEquals(List.of(), pending(WATER, CORN01));
    }

    @Test
    void aCancelledPlanIsNotScheduled_andAnEventCannotBeLoggedAgainstIt() throws Exception {
        UUID id = plan(CORN01, LINE_A, D3, null, null);
        cancel(SUPERVISOR, FARM, id, null).andExpect(status().isOk());
        drain();
        scheduler.tick();
        assertEquals(List.of(), pending(M, FARM));
        assertThrows(ConflictException.class, () -> inputs.saveEvent(zones.selectById(CORN01),
                new IrrigationEventRequest(CORN01, LINE_A, id, D3, bd("10"), null, "manual", "measured", null), SUPERVISOR));
    }

    /** Commits, so it cleans up after itself. The second request waits on the row lock and then finds the plan cancelled. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void twoConcurrentCancels_oneWins_oneConflicts() throws Exception {
        UUID id = UUID.randomUUID();
        LocalDate far = LocalDate.of(2031, 6, 1);
        jdbc.update("""
                insert into irrigation_plans (id, farm_id, zone_id, plan_date, planned_depth_mm)
                values (?, ?, ?, ?::date, 5)""", id, FARM, CORN01, far.toString());
        try {
            CountDownLatch updated = new CountDownLatch(1), commit = new CountDownLatch(1);
            var first = CompletableFuture.runAsync(() -> new TransactionTemplate(txm).executeWithoutResult(s -> {
                inputs.cancelPlan(FARM, id, "first", SUPERVISOR);
                updated.countDown();
                await(commit);
            }));
            assertTrue(updated.await(10, TimeUnit.SECONDS));
            var second = CompletableFuture.runAsync(() -> inputs.cancelPlan(FARM, id, "second", SUPERVISOR));
            assertThrows(TimeoutException.class, () -> second.get(500, TimeUnit.MILLISECONDS));
            commit.countDown();
            first.get(10, TimeUnit.SECONDS);
            var e = assertThrows(ExecutionException.class, () -> second.get(10, TimeUnit.SECONDS));
            assertInstanceOf(ConflictException.class, e.getCause());
            assertEquals("first", row(id).get("cancel_reason"));
        } finally {
            jdbc.execute("alter table irrigation_plans disable trigger trg_irrigation_plans_guard");
            try {
                jdbc.update("delete from irrigation_plans where id = ?", id);
            } finally {
                jdbc.execute("alter table irrigation_plans enable trigger trg_irrigation_plans_guard");
            }
            jdbc.update("delete from calc_jobs where farm_id = ? and period_date = ?::date", FARM, far.toString());
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
