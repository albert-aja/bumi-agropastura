package com.bumi.agropastura.cycles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.OutboxDispatcher;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CycleScorecardApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxDispatcher outbox;
    @Autowired CycleClosedHandler handler;
    @Autowired CycleScorecardService scorecards;
    @SpyBean AquaCycleFacts aquaFacts;

    @BeforeEach
    void enable() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('aquaculture', 'crop_plantation', 'livestock', 'ag_business')", ORG);
    }

    @Test
    void fullHarvestCreatesRevisionOne() throws Exception {
        UUID pond = pond("active");
        target(pond, "{'yieldKg':50,'survivalPct':80,'endOn':'2026-03-01'}");
        harvest(pond, "2026-03-10", 900, 60);

        outbox.dispatchOnce(1000);

        list(OPERATOR, pond).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].revision").value(1))
                .andExpect(jsonPath("$[0].automatic").value(true))
                .andExpect(jsonPath("$[0].startedOn").value("2026-01-10"))
                .andExpect(jsonPath("$[0].endedOn").value("2026-03-10"))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='duration_days')].actual").value(60))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].actual").value(60))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].verdict").value("better"))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='survival_pct')].actual").value(90.0))
                .andExpect(jsonPath("$[0].notes[0]").value("labour_not_included"))
                .andExpect(jsonPath("$[0].notes[1]").value("equipment_not_included"));
    }

    @Test
    void deliveredTwiceStoresOnce() {
        UUID pond = pond("harvested");
        DomainEvent event = new DomainEvent(UUID.randomUUID(), UUID.fromString(ORG), UUID.fromString(FARM),
                "CYCLE_CLOSED", "aqua_cohort", pond, Map.of("type", "aqua_cohort"));

        handler.handle(event);
        handler.handle(event);

        assertEquals(1, count(pond));
    }

    @Test
    void failingScorecardKeepsTheHarvest() throws Exception {
        UUID pond = pond("active");
        doThrow(new IllegalStateException("boom")).when(aquaFacts).load(any(), any());

        harvest(pond, "2026-03-10", 900, 60);
        outbox.dispatchOnce(1000);

        assertEquals("harvested", jdbc.queryForObject("select status from aqua_cohorts where id = ?",
                String.class, pond));
        assertEquals("pending", jdbc.queryForObject("select status from domain_events_outbox"
                + " where event_type = 'CYCLE_CLOSED' and aggregate_id = ?", String.class, pond));
        assertEquals(0, count(pond));
    }

    @Test
    void correctionDoesNotChangeRevisionOne() throws Exception {
        UUID pond = pond("active");
        UUID event = harvest(pond, "2026-03-10", 900, 60);
        outbox.dispatchOnce(1000);

        event(pond, "{'eventType':'full_harvest','eventAt':'2026-03-10T05:00:00Z','countQty':900,"
                + "'weightKg':70,'correctsEventId':'" + event + "'}");
        outbox.dispatchOnce(1000);

        list(OPERATOR, pond).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].actual").value(60));
        revise(SUPERVISOR, pond, "corrected weight").andExpect(status().isCreated())
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.metrics[?(@.key=='yield_kg')].actual").value(70));
    }

    @Test
    void reviseNeedsReason() throws Exception {
        UUID pond = pond("harvested");
        revise(SUPERVISOR, pond, null).andExpect(status().isCreated());

        revise(SUPERVISOR, pond, null).andExpect(status().isBadRequest());
        revise(SUPERVISOR, pond, "   ").andExpect(status().isBadRequest());
        revise(SUPERVISOR, pond, "x".repeat(1001)).andExpect(status().isBadRequest());
    }

    @Test
    void reviseTwiceGivesTwoAndThree() throws Exception {
        UUID pond = pond("harvested");
        revise(SUPERVISOR, pond, null).andExpect(status().isCreated());
        revise(SUPERVISOR, pond, "late sale").andExpect(jsonPath("$.revision").value(2));
        revise(SUPERVISOR, pond, "late sale again").andExpect(jsonPath("$.revision").value(3));

        list(OPERATOR, pond).andExpect(jsonPath("$[0].revision").value(3))
                .andExpect(jsonPath("$[0].reason").value("late sale again"))
                .andExpect(jsonPath("$[0].automatic").value(false))
                .andExpect(jsonPath("$[2].revision").value(1));
    }

    /** Runs outside the test transaction, so it leaves its pond in the database. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void parallelReviseHasNoDuplicate() {
        UUID pond = pond("harvested");
        UUID farm = UUID.fromString(FARM);
        UUID user = UUID.fromString(SUPERVISOR);
        scorecards.revise(farm, CycleType.AQUA_COHORT, pond, null, user);

        List<CompletableFuture<Void>> both = List.of(1, 2, 3, 4).stream()
                .map(i -> CompletableFuture.runAsync(
                        () -> scorecards.revise(farm, CycleType.AQUA_COHORT, pond, "again", user)))
                .toList();
        both.forEach(CompletableFuture::join);

        assertEquals(5, jdbc.queryForObject("select max(revision) from cycle_scorecards where subject_id = ?",
                Integer.class, pond));
        assertEquals(5, count(pond));
    }

    @Test
    void openPondIsRefused() throws Exception {
        revise(SUPERVISOR, pond("active"), "early").andExpect(status().isConflict());
        revise(SUPERVISOR, pond("cancelled"), "no").andExpect(status().isConflict());
    }

    @Test
    void oldHarvestedPondGetsRevisionOneByHand() throws Exception {
        UUID pond = pond("harvested");
        list(SUPERVISOR, pond).andExpect(jsonPath("$.length()").value(0));

        revise(SUPERVISOR, pond, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.automatic").value(false));
        revise(OPERATOR, pond, "no").andExpect(status().isForbidden());
    }

    @Test
    void emptyPondListsWhatIsMissing() throws Exception {
        UUID pond = pond("harvested");

        revise(MANAGER, pond, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.metrics[?(@.key=='yield_kg')].actual").value((Object) null))
                .andExpect(jsonPath("$.metrics[?(@.key=='yield_kg')].missing[0]").value("no_harvest"))
                .andExpect(jsonPath("$.metrics[?(@.key=='survival_pct')].actual").value((Object) null))
                .andExpect(jsonPath("$.metrics[?(@.key=='unit_cost_idr')].actual").value((Object) null));
    }

    @Test
    void alertsOfOtherPondsAndPeriodsAreLeftOut() throws Exception {
        UUID pond = pond("harvested");
        String unit = unit(pond);
        alert(FARM + ":LOW_OXYGEN:" + unit + ":do_mg_l", "LOW_OXYGEN", "CRITICAL", "2026-02-01", 4);
        alert("x:HIGH_AMMONIA:" + pond, "HIGH_AMMONIA", "WARNING", "2026-02-01", 9);
        alert("x:LOW_OXYGEN:" + UUID.randomUUID(), "OTHER_POND", "CRITICAL", "2026-02-01", 2);
        alert("x:OLD:" + unit, "OLD_ONE", "CRITICAL", "2025-06-01", 2);

        revise(SUPERVISOR, pond, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.alerts.length()").value(2))
                .andExpect(jsonPath("$.alerts[0].code").value("LOW_OXYGEN"))
                .andExpect(jsonPath("$.alerts[0].occurrences").value(4))
                .andExpect(jsonPath("$.alerts[1].code").value("HIGH_AMMONIA"));
    }

    @Test
    void costingAlertsAreLeftOut() throws Exception {
        UUID pond = pond("harvested");
        alert("aqua_cohort:" + pond + ":NEGATIVE_MARGIN", "NEGATIVE_MARGIN", "WARNING", "2026-02-01", 1);
        alert("aqua_cohort:" + pond + ":QUOTE_BELOW_BREAKEVEN", "QUOTE_BELOW_BREAKEVEN", "WARNING", "2026-02-01", 1);

        revise(SUPERVISOR, pond, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.alerts.length()").value(0));
    }

    @Test
    void costHiddenBelowManagerAndWhenBusinessIsOff() throws Exception {
        UUID pond = pond("harvested");
        revise(SUPERVISOR, pond, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.metrics[?(@.key=='unit_cost_idr')]").isEmpty())
                .andExpect(jsonPath("$.costBreakdown").doesNotExist());

        list(MANAGER, pond).andExpect(jsonPath("$[0].metrics[?(@.key=='unit_cost_idr')]").isNotEmpty())
                .andExpect(jsonPath("$[0].costBreakdown.currency").exists());

        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key = 'ag_business'", ORG);
        list(MANAGER, pond).andExpect(jsonPath("$[0].metrics[?(@.key=='unit_cost_idr')]").isEmpty());
    }

    @Test
    void rowCannotBeUpdated() throws Exception {
        UUID pond = pond("harvested");
        revise(SUPERVISOR, pond, null).andExpect(status().isCreated());

        assertThrows(DataAccessException.class,
                () -> jdbc.update("update cycle_scorecards set reason = 'x' where subject_id = ?", pond));
    }

    private static String cycleUrl(UUID pond) {
        return "/api/v1/farms/" + FARM + "/cycles/aqua_cohort/" + pond;
    }

    private ResultActions list(String user, UUID pond) throws Exception {
        return mvc.perform(get(cycleUrl(pond) + "/scorecards").with(jwt().jwt(j -> j.subject(user))));
    }

    private ResultActions revise(String user, UUID pond, String reason) throws Exception {
        return mvc.perform(post(cycleUrl(pond) + "/scorecards").with(jwt().jwt(j -> j.subject(user)))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(reason == null ? "{}" : "{\"reason\":\"" + reason + "\"}"));
    }

    private void target(UUID pond, String body) throws Exception {
        mvc.perform(put(cycleUrl(pond) + "/targets").with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')))
                .andExpect(status().isOk());
    }

    private UUID harvest(UUID pond, String day, int count, int kg) throws Exception {
        return event(pond, "{'eventType':'full_harvest','eventAt':'" + day + "T05:00:00Z','countQty':" + count
                + ",'weightKg':" + kg + "}");
    }

    private UUID event(UUID pond, String body) throws Exception {
        String json = mvc.perform(post("/api/v1/farms/" + FARM + "/aquaculture/cohorts/" + pond + "/events")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(json, "$.id"));
    }

    private int count(UUID pond) {
        return jdbc.queryForObject("select count(*) from cycle_scorecards where subject_id = ?", Integer.class, pond);
    }

    private String unit(UUID pond) {
        return jdbc.queryForObject("select water_unit_id::text from aqua_cohorts where id = ?", String.class, pond);
    }

    private void alert(String key, String code, String severity, String day, int times) {
        jdbc.update("insert into anomaly_alerts (farm_id, dedup_key, code, severity, message, first_seen_date,"
                        + " last_seen_date, occurrence_count) values (?::uuid,?,?,?,'m',?::date,?::date,?)",
                FARM, key, code, severity, day, day, times);
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private UUID pond(String status) {
        UUID unit = UUID.randomUUID();
        jdbc.update("insert into water_units (id, farm_id, code, name, unit_type, water_type)"
                + " values (?,?::uuid,?,'Pond','earthen_pond','freshwater')", unit, FARM, "U-" + suffix());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aqua_cohorts (id, farm_id, water_unit_id, aqua_profile_version_id, code, status,"
                        + " start_date, end_date, initial_count, initial_biomass_kg) select ?,?::uuid,?, v.id, ?, ?,"
                        + " date '2026-01-10', ?::date, 1000, 10 from aqua_profile_versions v"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id where p.code = 'CATFISH'"
                        + " and p.organization_id is null order by v.version_no desc limit 1",
                id, FARM, unit, "C-" + suffix(), status,
                "harvested".equals(status) || "cancelled".equals(status) ? "2026-03-01" : null);
        return id;
    }
}
