package com.bumi.agropastura.cycles;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bumi.agropastura.events.OutboxDispatcher;
import com.bumi.agropastura.livestock.HerdLedger;
import com.bumi.agropastura.livestock.LivestockService;
import com.bumi.agropastura.service.ConflictException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
class HerdCloseApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxDispatcher outbox;
    @Autowired LivestockService livestock;
    @Autowired HerdLedger ledger;

    private final UUID org = UUID.randomUUID();
    private final UUID farm = UUID.randomUUID();
    private final UUID pen = UUID.randomUUID();
    private final UUID manager = UUID.randomUUID();
    private final UUID supervisor = UUID.randomUUID();
    private final UUID operator = UUID.randomUUID();
    private LocalDate today;

    @BeforeEach
    void fixtures() {
        for (UUID u : new UUID[] {manager, supervisor, operator}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Flock Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'FF', 'Flock Farm')", farm, org);
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?, ?, 'P1', 'Pen 1')", pen, farm);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')",
                org, manager);
        for (UUID u : new UUID[] {supervisor, operator}) {
            String role = u.equals(supervisor) ? "supervisor" : "field_operator";
            jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, ?)",
                    org, u, role);
            jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, ?,"
                    + " array['livestock'])", farm, u, role);
        }
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farm);
        today = LocalDate.now(ZoneId.of(tz));
    }

    @Test
    void headsLeftIsRefused() throws Exception {
        UUID group = group(10, day(-30));

        close(supervisor, group, day(-1), null, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("10")));
    }

    @Test
    void openTripIsRefused() throws Exception {
        UUID group = group(0, day(-30));
        UUID trip = UUID.randomUUID();
        jdbc.update("insert into lvs_trips (id, organization_id, farm_id, code, purpose, route, species, created_by)"
                + " values (?, ?, ?, 'TR-9', 'sale', 'within_regency', 'cattle', ?)", trip, org, farm, supervisor);
        jdbc.update("insert into lvs_trip_heads (trip_id, farm_id, group_id, heads) values (?, ?, ?, 1)",
                trip, farm, group);

        close(supervisor, group, day(-1), null, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("TR-9")));
    }

    @Test
    void missingPlacedOnIsRefused() throws Exception {
        UUID group = group(0, null);

        close(supervisor, group, day(-1), null, null).andExpect(status().isBadRequest());
        close(supervisor, group, day(-1), day(-40), null).andExpect(status().isOk());
        assertEquals(day(-40), jdbc.queryForObject("select placed_on from animal_groups where id = ?",
                LocalDate.class, group));
    }

    @Test
    void closedBeforeLastEventIsRefused() throws Exception {
        UUID group = group(0, day(-30));
        event(group, "weighing", 1, "2.0", day(-3));

        close(supervisor, group, day(-4), null, null).andExpect(status().isConflict());
        close(supervisor, group, day(1), null, null).andExpect(status().isBadRequest());
        close(supervisor, group, day(-3), null, null).andExpect(status().isOk());
        close(supervisor, group, day(-1), null, null).andExpect(status().isConflict());
    }

    @Test
    void fieldOperatorCannotClose() throws Exception {
        UUID group = group(0, day(-30));

        close(operator, group, day(-1), null, null).andExpect(status().isForbidden());
    }

    @Test
    void survivalCountsOnlyDeaths() throws Exception {
        UUID group = group(1000, day(-30));
        event(group, "mortality", 40, null, day(-10));
        event(group, "cull", 10, null, day(-9));
        event(group, "sale", 950, null, day(-2));

        close(supervisor, group, day(-1), null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.closedOn").value(day(-1).toString()));
        outbox.dispatchOnce(1000);

        scorecards(group).andExpect(jsonPath("$[0].startedOn").value(day(-30).toString()))
                .andExpect(jsonPath("$[0].endedOn").value(day(-1).toString()))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='survival_pct')].actual").value(96.0))
                .andExpect(jsonPath("$[0].notes[?(@=='labour_not_included')]").exists());
    }

    @Test
    void headsLostOnATripCountAsDeaths() throws Exception {
        UUID group = group(100, day(-30));
        UUID trip = UUID.randomUUID();
        jdbc.update("insert into lvs_trips (id, organization_id, farm_id, code, purpose, route, species, status,"
                        + " left_on, closed_on, created_by) values (?, ?, ?, 'TR-7', 'there_and_back', 'within_regency',"
                        + " 'cattle', 'closed', ?, ?, ?)",
                trip, org, farm, day(-10), day(-8), supervisor);
        jdbc.update("insert into lvs_trip_heads (trip_id, farm_id, group_id, heads, arrived, lost, lost_reason)"
                + " values (?, ?, ?, 100, 95, 5, 'died on the road')", trip, farm, group);
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, trip_id, observed_at,"
                        + " recorded_by) values (gen_random_uuid(), ?, ?, 'transfer_out', 100, ?, ?, ?)",
                farm, group, trip, Timestamp.from(day(-10).atTime(12, 0).atZone(ledger.zone(farm)).toInstant()),
                supervisor);

        close(supervisor, group, day(-1), null, null).andExpect(status().isOk());
        outbox.dispatchOnce(1000);

        scorecards(group).andExpect(jsonPath("$[0].metrics[?(@.key=='survival_pct')].actual").value(95.0));
    }

    @Test
    void typedWeightWins() throws Exception {
        UUID group = sold(950, "2.5");

        close(supervisor, group, day(-1), null, 1900).andExpect(status().isOk());
        outbox.dispatchOnce(1000);

        scorecards(group).andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].actual").value(1900))
                .andExpect(jsonPath("$[0].notes[?(@=='yield_estimated')]").doesNotExist());
    }

    @Test
    void weightIsEstimatedFromLastWeighing() throws Exception {
        UUID group = sold(950, "2.0");

        close(supervisor, group, day(-1), null, null).andExpect(status().isOk());
        outbox.dispatchOnce(1000);

        scorecards(group).andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].actual").value(1900.0))
                .andExpect(jsonPath("$[0].notes[?(@=='yield_estimated')]").exists());
    }

    @Test
    void noWeighingLeavesWeightAndFcrUnknown() throws Exception {
        UUID group = sold(950, null);

        close(supervisor, group, day(-1), null, null).andExpect(status().isOk());
        outbox.dispatchOnce(1000);

        scorecards(group).andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].missing[0]").value("no_sale_weight"))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='fcr')].missing[0]").value("no_weighing"));
    }

    @Test
    void fcrComesFromPerformance() throws Exception {
        UUID group = group(100, day(-30));
        event(group, "weighing", 10, "1.0", day(-20));
        event(group, "feeding", 100, "300", day(-15));
        event(group, "weighing", 10, "2.5", day(-5));
        event(group, "sale", 100, null, day(-2));
        BigDecimal expected = livestock.performance(farm, group).fcr();

        close(supervisor, group, day(-1), null, null).andExpect(status().isOk());
        outbox.dispatchOnce(1000);

        scorecards(group).andExpect(jsonPath("$[0].metrics[?(@.key=='fcr')].actual").value(expected.doubleValue()));
    }

    @Test
    void eventAfterCloseIsRefused() throws Exception {
        UUID group = closed();

        phone(group, "weighing", day(-1), "\"head\":1,\"quantity\":2,\"uom\":\"kg\"").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("closed")));
        phone(group, "feeding", day(-1), "\"quantity\":2,\"uom\":\"kg\",\"item\":\"bran\"")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail", containsString("closed")));
    }

    @Test
    void lateFeedBeforeCloseIsAccepted() throws Exception {
        UUID group = closed();

        phone(group, "feeding", day(-6), "\"quantity\":2,\"uom\":\"kg\",\"item\":\"bran\"")
                .andExpect(status().isCreated());
    }

    @Test
    void lateDeathBeforeCloseIsRefused() throws Exception {
        UUID group = closed();

        phone(group, "mortality", day(-6), "\"head\":1").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("closed")));
    }

    @Test
    void headChangesThroughTheLedgerAreRefused() throws Exception {
        UUID group = closed();

        // trip arrivals and web head events both write through the ledger
        ConflictException e = assertThrows(ConflictException.class, () -> ledger.insertEvent(farm, group,
                "transfer_in", 5, null, null, null, null, day(-6), supervisor));
        assertTrue(e.getMessage().contains("closed"));
        assertThrows(ConflictException.class, () -> ledger.insertEvent(farm, group, "sale", 1, null, null, null,
                null, today, supervisor));
    }

    @Test
    void vaccinationAfterCloseIsRefused() throws Exception {
        UUID group = closed();

        mvc.perform(post(url("/livestock/vaccinations")).with(as(supervisor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"groupId\":\"" + group
                                + "\",\"disease\":\"PMK\",\"dose\":\"first\",\"vaccine\":\"x\",\"givenAt\":\""
                                + day(-1) + "T05:00:00Z\",\"untaggedHeads\":1}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail", containsString("closed")));
    }

    @Test
    void closedFlockHasNoVaccineReminder() throws Exception {
        UUID group = group(20, day(-200));
        mvc.perform(post(url("/livestock/vaccine-schedules")).with(as(manager)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"disease\":\"PMK\",\"active\":true,\"species\":[\"cattle\"],\"firstAgeDays\":90,"
                                + "\"firstAgeDamDays\":120,\"dose2GapDays\":30,\"repeatDays\":180,"
                                + "\"vetName\":\"v\",\"confirmedOn\":\"" + day(-100) + "\",\"validFrom\":\""
                                + day(-100) + "\"}"))
                .andExpect(status().is2xxSuccessful());
        due().andExpect(jsonPath("$.rows[?(@.groupId=='" + group + "')]").isNotEmpty());
        event(group, "sale", 20, null, day(-2));

        close(supervisor, group, day(-1), null, null).andExpect(status().isOk());

        due().andExpect(jsonPath("$.rows[?(@.groupId=='" + group + "')]").isEmpty());
    }

    private LocalDate day(int offset) {
        return today.plusDays(offset);
    }

    private String url(String path) {
        return "/api/v1/farms/" + farm + path;
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(UUID user) {
        return jwt().jwt(j -> j.subject(user.toString()));
    }

    private UUID group(int initialHead, LocalDate placedOn) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head, placed_on)"
                        + " values (?, ?, ?, 'Flock', 'cattle', ?, ?, ?)", id, farm,
                "H-" + id.toString().substring(0, 6), pen, initialHead, placedOn);
        return id;
    }

    /** A flock whose {@code heads} were all sold, weighed at {@code avgKg} each when given. */
    private UUID sold(int heads, String avgKg) {
        UUID group = group(heads, day(-30));
        if (avgKg != null) event(group, "weighing", 10, avgKg, day(-5));
        event(group, "sale", heads, null, day(-2));
        return group;
    }

    private UUID closed() throws Exception {
        UUID group = group(0, day(-30));
        close(supervisor, group, day(-5), null, null).andExpect(status().isOk());
        return group;
    }

    private void event(UUID group, String type, int head, String quantity, LocalDate on) {
        Timestamp at = Timestamp.from(on.atTime(12, 0).atZone(ledger.zone(farm)).toInstant());
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom,"
                        + " observed_at, recorded_by) values (gen_random_uuid(), ?, ?, ?, ?, ?, ?, ?, ?)",
                farm, group, type, head, quantity == null ? null : new BigDecimal(quantity),
                quantity == null ? null : "kg", at, supervisor);
    }

    private ResultActions phone(UUID group, String type, LocalDate on, String fields) throws Exception {
        return mvc.perform(post(url("/animal-groups/" + group + "/events")).with(as(supervisor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"" + UUID.randomUUID() + "\",\"type\":\"" + type + "\",\"observedAt\":\"" + on
                        + "T05:00:00Z\"," + fields + "}"));
    }

    private ResultActions close(UUID user, UUID group, LocalDate closedOn, LocalDate placedOn, Integer soldKg)
            throws Exception {
        String body = "{\"closedOn\":\"" + closedOn + "\""
                + (placedOn == null ? "" : ",\"placedOn\":\"" + placedOn + "\"")
                + (soldKg == null ? "" : ",\"soldWeightKg\":" + soldKg) + "}";
        return mvc.perform(post(url("/animal-groups/" + group + "/close")).with(as(user))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions scorecards(UUID group) throws Exception {
        return mvc.perform(get(url("/cycles/herd/" + group + "/scorecards")).with(as(operator)));
    }

    private ResultActions due() throws Exception {
        return mvc.perform(get(url("/livestock/vaccinations/due")).with(as(supervisor))).andExpect(status().isOk());
    }
}
