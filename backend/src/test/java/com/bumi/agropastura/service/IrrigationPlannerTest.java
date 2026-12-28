package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.IrrigationPlanRequest;
import com.bumi.agropastura.entity.IrrigationPlan;
import com.bumi.agropastura.entity.WaterBalanceSnapshot;
import com.bumi.agropastura.entity.Zone;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 1: Irrigation planner auto-suggestions, approve, reject, replace, and guard trigger. */
@AutoConfigureMockMvc
class IrrigationPlannerTest extends FieldModulesTestBase {

    static final UUID BRAVO = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final LocalDate D4 = D3.plusDays(1), D5 = D3.plusDays(2);

    @Autowired MockMvc mvc;
    @Autowired IrrigationPlannerService planner;

    private WaterBalanceSnapshot fakeSnapshot(UUID zoneId, LocalDate snapshotDate, String acceptance,
                                                Double recommendedMm, boolean cutoff) {
        UUID cfgId = jdbc.queryForObject(
                "select id from calc_config_versions where module = 'water_balance' order by version desc limit 1",
                UUID.class);
        UUID runId = jdbc.queryForObject("""
                insert into calculation_runs (farm_id, zone_id, calc_date, module, module_version,
                    calc_config_version_id, subject_type, subject_id, status, idempotency_key, requested_by)
                values (?, ?, ?, 'water_balance', 2, ?, 'zone', ?, ?, ?, ?) returning id""",
                UUID.class, FARM, zoneId, snapshotDate, cfgId, zoneId,
                "accepted".equals(acceptance) ? "completed" : "incomplete",
                "snap-" + UUID.randomUUID(), SUPERVISOR);

        String outputs = recommendedMm == null ? "{}" : "{\"recommendedIrrigationMm\":" + recommendedMm + "}";
        String flags = "{\"irrigationCutoff\":" + cutoff + "}";
        boolean accepted = "accepted".equals(acceptance);
        UUID snapId = jdbc.queryForObject("""
                insert into water_balance_snapshots (run_id, farm_id, zone_id, snapshot_date,
                    acceptance_status, opening_mm, closing_mm, water_status,
                    outputs, completeness, active_flags_json, calculation_trace_json, module_version)
                values (?, ?, ?, ?, ?, 40, ?, ?,
                    ?::jsonb, '{}'::jsonb, ?::jsonb, '[]'::jsonb, 2) returning id""",
                UUID.class, runId, FARM, zoneId, snapshotDate, acceptance,
                accepted ? new BigDecimal("20") : null, accepted ? "STRESS" : null, outputs, flags);

        WaterBalanceSnapshot snap = new WaterBalanceSnapshot();
        snap.setId(snapId);
        snap.setFarmId(FARM);
        snap.setZoneId(zoneId);
        snap.setSnapshotDate(snapshotDate);
        snap.setAcceptanceStatus(acceptance);
        snap.setOutputs(recommendedMm == null ? Map.of() : Map.of("recommendedIrrigationMm", recommendedMm));
        snap.setActiveFlagsJson(Map.of("irrigationCutoff", cutoff));
        return snap;
    }

    private Map<String, Object> row(UUID planId) {
        return jdbc.queryForMap("""
                select status, source, source_snapshot_id, planned_depth_mm, irrigation_line_id,
                       start_time, duration_min, approved_by, rejected_by, reject_reason,
                       superseded_by_plan_id, superseded_by, replace_reason
                  from irrigation_plans where id = ?""", planId);
    }

    private ResultActions postJson(UUID user, String path, String body) throws Exception {
        var req = post(path).with(jwt().jwt(j -> j.subject(user.toString()).audience(List.of("authenticated"))));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }

    @Test
    void drySnapshot_createsSuggestedPlan_isIdempotent_andSupersedesCleanlyOnRecalc() throws Exception {
        Zone zone = zones.selectById(CORN01);
        WaterBalanceSnapshot s1 = fakeSnapshot(CORN01, D3, "accepted", 12.5, false);

        UUID p1 = planner.suggestFromSnapshot(zone, s1);
        assertNotNull(p1);
        Map<String, Object> r1 = row(p1);
        assertEquals("suggested", r1.get("status"));
        assertEquals("system_suggested", r1.get("source"));
        assertEquals(s1.getId(), r1.get("source_snapshot_id"));
        assertEquals(0, new BigDecimal("12.50").compareTo((BigDecimal) r1.get("planned_depth_mm")));
        assertNull(r1.get("start_time"));
        assertNull(r1.get("duration_min"));

        // Re-running with same depth and line is idempotent.
        assertEquals(p1, planner.suggestFromSnapshot(zone, s1));

        // Recalculation changes depth: old row marked superseded BEFORE insert, then backfilled with new ID.
        WaterBalanceSnapshot s2 = fakeSnapshot(CORN01, D3, "accepted", 18.0, false);
        UUID p2 = planner.suggestFromSnapshot(zone, s2);
        assertNotNull(p2);
        assertNotEquals(p1, p2);

        Map<String, Object> oldRow = row(p1);
        assertEquals("superseded", oldRow.get("status"));
        assertEquals(p2, oldRow.get("superseded_by_plan_id"));
        assertEquals("recalculated_water_balance", oldRow.get("replace_reason"));

        Map<String, Object> newRow = row(p2);
        assertEquals("suggested", newRow.get("status"));
        assertEquals(0, new BigDecimal("18.00").compareTo((BigDecimal) newRow.get("planned_depth_mm")));

        // Verify GET endpoint returns status=suggested with candidateLines populated.
        mvc.perform(get("/api/v1/farms/" + FARM + "/irrigation-plans")
                        .param("status", "suggested")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()).audience(List.of("authenticated")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(p2.toString()))
                .andExpect(jsonPath("$[0].source").value("system_suggested"))
                .andExpect(jsonPath("$[0].candidateLines").isArray());

        // Late rain clears deficit: untouched suggestion is superseded without replacement.
        WaterBalanceSnapshot s3 = fakeSnapshot(CORN01, D3, "accepted", 0.0, false);
        assertNull(planner.suggestFromSnapshot(zone, s3));
        Map<String, Object> cleared = row(p2);
        assertEquals("superseded", cleared.get("status"));
        assertNull(cleared.get("superseded_by_plan_id"));
        assertEquals("deficit_cleared", cleared.get("replace_reason"));
    }

    @Test
    void incompleteOrCutoffSnapshot_doesNotCreateSuggestion() {
        Zone zone = zones.selectById(CORN01);
        assertNull(planner.suggestFromSnapshot(zone, fakeSnapshot(CORN01, D3, "incomplete", 15.0, false)));
        assertNull(planner.suggestFromSnapshot(zone, fakeSnapshot(CORN01, D3, "accepted", 15.0, true)));
    }

    @Test
    void approveSuggestion_movesToPlanned_andRejectPreventsRecreation() throws Exception {
        Zone zone = zones.selectById(CORN01);
        WaterBalanceSnapshot s1 = fakeSnapshot(CORN01, D3, "accepted", 10.0, false);
        UUID p1 = planner.suggestFromSnapshot(zone, s1);

        postJson(SUPERVISOR, "/api/v1/farms/" + FARM + "/irrigation-plans/" + p1 + "/approve", null)
                .andExpect(status().isOk());
        assertEquals("planned", row(p1).get("status"));
        assertEquals(SUPERVISOR, row(p1).get("approved_by"));

        // Second approve conflicts.
        postJson(SUPERVISOR, "/api/v1/farms/" + FARM + "/irrigation-plans/" + p1 + "/approve", null)
                .andExpect(status().isConflict());

        // Separate zone: reject with required reason prevents recreation from same snapshot or smaller/equal depth.
        Zone z2 = zones.selectById(CORN02);
        WaterBalanceSnapshot s2 = fakeSnapshot(CORN02, D3, "accepted", 14.0, false);
        UUID p2 = planner.suggestFromSnapshot(z2, s2);

        postJson(SUPERVISOR, "/api/v1/farms/" + FARM + "/irrigation-plans/" + p2 + "/reject",
                "{\"reason\":\"  \"}").andExpect(status().isBadRequest());
        postJson(OPERATOR, "/api/v1/farms/" + FARM + "/irrigation-plans/" + p2 + "/reject",
                "{\"reason\":\"soil probe checked\"}").andExpect(status().isForbidden());
        postJson(SUPERVISOR, "/api/v1/farms/" + FARM + "/irrigation-plans/" + p2 + "/reject",
                "{\"reason\":\"  soil probe checked  \"}").andExpect(status().isOk());

        Map<String, Object> rejected = row(p2);
        assertEquals("rejected", rejected.get("status"));
        assertEquals(SUPERVISOR, rejected.get("rejected_by"));
        assertEquals("soil probe checked", rejected.get("reject_reason"));

        assertNull(planner.suggestFromSnapshot(z2, s2));
        assertNull(planner.suggestFromSnapshot(z2, fakeSnapshot(CORN02, D3, "accepted", 12.0, false)));
    }

    @Test
    void replaceSuggestion_atomicallySupersedesAndCreatesPlannedRow_andRecalcsCapacity() throws Exception {
        Zone zone = zones.selectById(CORN01);
        WaterBalanceSnapshot s1 = fakeSnapshot(CORN01, D3, "accepted", 10.0, false);
        UUID suggestedId = planner.suggestFromSnapshot(zone, s1);

        String body = """
                {
                  "irrigationLineId": "%s",
                  "planDate": "%s",
                  "plannedDepthMm": 8.5,
                  "startTime": "06:30",
                  "durationMin": 45,
                  "note": "Adjusted for wind",
                  "reason": "Reduced depth and scheduled morning slot"
                }""".formatted(LINE_A, D5);

        postJson(OPERATOR, "/api/v1/farms/" + FARM + "/irrigation-plans/" + suggestedId + "/replace", body)
                .andExpect(status().isForbidden());

        String resp = postJson(SUPERVISOR, "/api/v1/farms/" + FARM + "/irrigation-plans/" + suggestedId + "/replace", body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID replacementId = UUID.fromString(resp.replaceAll(".*\"id\"\\s*:\\s*\"([^\"]+)\".*", "$1"));

        Map<String, Object> oldRow = row(suggestedId);
        assertEquals("superseded", oldRow.get("status"));
        assertEquals(replacementId, oldRow.get("superseded_by_plan_id"));
        assertEquals(SUPERVISOR, oldRow.get("superseded_by"));
        assertEquals("Reduced depth and scheduled morning slot", oldRow.get("replace_reason"));

        Map<String, Object> newRow = row(replacementId);
        assertEquals("planned", newRow.get("status"));
        assertEquals("manual", newRow.get("source"));
        assertEquals(SUPERVISOR, newRow.get("approved_by"));
        assertEquals(0, new BigDecimal("8.50").compareTo((BigDecimal) newRow.get("planned_depth_mm")));
        assertEquals(List.of(D5), pending("hydraulics.capacity", FARM));

        // Replacing an already superseded row conflicts.
        postJson(SUPERVISOR, "/api/v1/farms/" + FARM + "/irrigation-plans/" + suggestedId + "/replace", body)
                .andExpect(status().isConflict());
    }

    @Test
    void guardTrigger_blocksDeleteAndCoreFactMutation() {
        UUID id = inputs.savePlan(zones.selectById(CORN01),
                new IrrigationPlanRequest(CORN01, LINE_A, D4, bd("5"), null, LocalTime.of(6, 0), bd("30")),
                SUPERVISOR, false);
        assertThrows(DataAccessException.class, () -> jdbc.update("delete from irrigation_plans where id = ?", id));
        assertThrows(DataAccessException.class, () ->
                jdbc.update("update irrigation_plans set planned_depth_mm = 99 where id = ?", id));
    }
}
