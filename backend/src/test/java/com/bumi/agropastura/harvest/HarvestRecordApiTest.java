package com.bumi.agropastura.harvest;

import com.bumi.agropastura.engine.modules.harvest.BlockModule;
import com.bumi.agropastura.engine.modules.harvest.TripModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Truck loads, mill tickets, harvest report corrections, and the jobs they queue. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HarvestRecordApiTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID BRAVO_FARM = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final String ALPHA = "/api/v1/farms/" + FARM;
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final UUID ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000001");
    static final UUID ZONE_2 = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID ZONE_3 = UUID.fromString("e0000000-0000-0000-0000-000000000003");
    static final UUID BRAVO_ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    // ---------------------------------------------------------------- helpers

    ResultActions call(HttpMethod method, String user, String url, String body) throws Exception {
        var req = request(method, url).with(jwt().jwt(j -> j.subject(user)));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }

    ResultActions post(String user, String url, String body) throws Exception {
        return call(HttpMethod.POST, user, ALPHA + url, body);
    }

    ResultActions loads(String user, String query) throws Exception {
        return call(HttpMethod.GET, user, ALPHA + "/truck-loads" + query, null);
    }

    ZoneId tz() {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, FARM));
    }

    LocalDate today() {
        return LocalDate.now(tz());
    }

    OffsetDateTime noon(LocalDate day) {
        return day.atTime(12, 0).atZone(tz()).toOffsetDateTime();
    }

    static String opt(UUID corrects, Boolean voided) {
        return (corrects == null ? "" : ",\"correctsId\":\"" + corrects + "\"")
                + (voided == null ? "" : ",\"voided\":" + voided);
    }

    static String loadBody(UUID id, OffsetDateTime at, UUID corrects, Boolean voided, UUID... zones) {
        List<String> lines = new ArrayList<>();
        for (UUID z : zones) lines.add("{\"zoneId\":\"%s\",\"bunches\":10}".formatted(z));
        return "{\"id\":\"%s\",\"plate\":\"B 1 AB\",\"driverName\":\"Driver\",\"lines\":[%s],\"loadedAt\":\"%s\"%s}"
                .formatted(id, String.join(",", lines), at, opt(corrects, voided));
    }

    static String ticketBody(UUID id, UUID load, UUID mill, String no, String gross, String tare, UUID corrects,
                             Boolean voided) {
        return ("{\"id\":\"%s\",\"loadId\":\"%s\",\"millId\":\"%s\",\"ticketNo\":\"%s\",\"grossKg\":%s,\"tareKg\":%s,"
                + "\"weighedAt\":\"%s\"%s}").formatted(id, load, mill, no, gross, tare,
                OffsetDateTime.now().minusMinutes(5), opt(corrects, voided));
    }

    static String reportBody(UUID id, UUID zone, OffsetDateTime at, UUID corrects, Boolean voided) {
        return "{\"id\":\"%s\",\"zoneId\":\"%s\",\"quantity\":20,\"uom\":\"bunch\",\"observedAt\":\"%s\"%s}"
                .formatted(id, zone, at, opt(corrects, voided));
    }

    UUID load(UUID... zones) throws Exception {
        UUID id = UUID.randomUUID();
        post(OPERATOR, "/truck-loads", loadBody(id, noon(today().minusDays(1)), null, null, zones))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id.toString()));
        return id;
    }

    UUID correctLoad(UUID corrects, Boolean voided, UUID... zones) throws Exception {
        UUID id = UUID.randomUUID();
        post(SUPERVISOR, "/truck-loads", loadBody(id, noon(today().minusDays(1)), corrects, voided, zones))
                .andExpect(status().isCreated());
        return id;
    }

    ResultActions ticket(UUID load, UUID mill, String no) throws Exception {
        return post(OPERATOR, "/mill-tickets",
                ticketBody(UUID.randomUUID(), load, mill, no, "8000", "3000", null, null));
    }

    UUID ticketId(UUID load, UUID mill, String no) throws Exception {
        UUID id = UUID.randomUUID();
        post(OPERATOR, "/mill-tickets", ticketBody(id, load, mill, no, "8000", "3000", null, null))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id.toString()));
        return id;
    }

    UUID mill(String name) {
        return mill(FARM, name);
    }

    UUID mill(UUID farm, String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?,?,?,?::uuid)",
                id, farm, name, SUPERVISOR);
        return id;
    }

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    void clearJobs() {
        jdbc.update("delete from calc_jobs");
    }

    /** "subject period" of every pending job of one module. */
    List<String> pending(String module) {
        return jdbc.queryForList("select subject_id || ' ' || period_date from calc_jobs"
                        + " where farm_id = ? and module_key = ? and status = 'pending' and reason = 'late_data'",
                String.class, FARM, module);
    }

    // ---------------------------------------------------------------- tests

    @Test
    void sameIdTwice_isOneRecord() throws Exception {
        UUID load = UUID.randomUUID();
        String body = loadBody(load, noon(today().minusDays(1)), null, null, ZONE);
        post(OPERATOR, "/truck-loads", body).andExpect(status().isCreated());
        post(OPERATOR, "/truck-loads", body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(load.toString()));
        assertThat(count("truck_loads")).isEqualTo(1);
        assertThat(count("truck_load_lines")).isEqualTo(1);
        post(SUPERVISOR, "/truck-loads", body).andExpect(status().isConflict());

        String ticket = ticketBody(UUID.randomUUID(), load, mill("Mill A"), "T-1", "8000", "3000", null, null);
        post(OPERATOR, "/mill-tickets", ticket).andExpect(status().isCreated());
        post(OPERATOR, "/mill-tickets", ticket).andExpect(status().isCreated());
        assertThat(count("mill_tickets")).isEqualTo(1);
        post(SUPERVISOR, "/mill-tickets", ticket).andExpect(status().isConflict());

        String report = reportBody(UUID.randomUUID(), ZONE, noon(today().minusDays(1)), null, null);
        post(OPERATOR, "/harvest-reports", report).andExpect(status().isCreated());
        post(OPERATOR, "/harvest-reports", report).andExpect(status().isCreated());
        assertThat(count("harvest_reports where uom = 'bunch'")).isEqualTo(1);
        post(SUPERVISOR, "/harvest-reports", report).andExpect(status().isConflict());
    }

    @Test
    void resendOfACorrection_isNotAConflict() throws Exception {
        UUID load = load(ZONE);
        String body = loadBody(UUID.randomUUID(), noon(today().minusDays(1)), load, null, ZONE);
        post(SUPERVISOR, "/truck-loads", body).andExpect(status().isCreated());
        post(SUPERVISOR, "/truck-loads", body).andExpect(status().isCreated());
        assertThat(count("truck_loads")).isEqualTo(2);

        UUID report = UUID.randomUUID();
        post(OPERATOR, "/harvest-reports", reportBody(report, ZONE, noon(today().minusDays(1)), null, null))
                .andExpect(status().isCreated());
        String fix = reportBody(UUID.randomUUID(), ZONE, noon(today().minusDays(1)), report, null);
        post(SUPERVISOR, "/harvest-reports", fix).andExpect(status().isCreated());
        post(SUPERVISOR, "/harvest-reports", fix).andExpect(status().isCreated());
    }

    @Test
    void ticketRules() throws Exception {
        UUID mill = mill("Mill A");
        UUID first = load(ZONE);
        UUID second = load(ZONE);
        UUID ticket = ticketId(first, mill, "T-1");

        ticket(first, mill, "T-2").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("this load already has a ticket"));
        ticket(second, mill, " t-1 ").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("this ticket number is already used for this mill"));
        ticket(second, mill("Mill B"), "T-1").andExpect(status().isCreated());

        post(SUPERVISOR, "/mill-tickets",
                ticketBody(UUID.randomUUID(), first, mill, "T-1", "8000", "3000", ticket, true))
                .andExpect(status().isCreated());
        ticket(load(ZONE), mill, "T-1").andExpect(status().isCreated());
        ticket(first, mill, "T-3").andExpect(status().isCreated());
    }

    @Test
    void correctingATicket_keepsItsNumber_andMayMoveItToAnotherLoad() throws Exception {
        UUID mill = mill("Mill A");
        UUID first = load(ZONE);
        UUID second = load(ZONE);
        UUID ticket = ticketId(first, mill, "T-1");
        clearJobs();

        UUID fixed = UUID.randomUUID();
        post(SUPERVISOR, "/mill-tickets", ticketBody(fixed, second, mill, "T-1", "9000", "3000", ticket, null))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select load_root_id from current_mill_tickets where id = ?",
                UUID.class, fixed)).isEqualTo(second);
        assertThat(jdbc.queryForObject("select root_id from mill_tickets where id = ?", UUID.class, fixed))
                .isEqualTo(ticket);
        LocalDate day = today().minusDays(1);
        assertThat(pending(TripModule.KEY)).containsExactlyInAnyOrder(first + " " + day, second + " " + day);
    }

    @Test
    void invisibleCharactersDoNotMakeANewTicketNumber() throws Exception {
        UUID mill = mill("Mill A");
        ticketId(load(ZONE), mill, "T-1");
        UUID second = load(ZONE);
        // non-breaking space, zero width space, full width letters
        for (String no : List.of("T-1\u00A0", "T\u200B-1", "\uFF34-\uFF11")) {
            ticket(second, mill, no).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value("this ticket number is already used for this mill"));
        }
        ticket(second, mill, "\u200B\u00A0").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("ticket number is empty"));
        ticket(second, mill, "\u00A0T\u200B-2").andExpect(status().isCreated());
        assertThat(jdbc.queryForList("select ticket_no from mill_tickets where load_root_id = ?",
                String.class, second)).containsExactly("T-2");
    }

    @Test
    void grossMustExceedTare() throws Exception {
        UUID load = load(ZONE);
        UUID mill = mill("Mill A");
        for (String gross : List.of("3000", "8000")) {
            post(OPERATOR, "/mill-tickets",
                    ticketBody(UUID.randomUUID(), load, mill, "T-1", gross, "8000", null, null))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("gross weight must be more than empty weight"));
        }
        assertThat(count("mill_tickets")).isZero();
    }

    @Test
    void cutAboveNet_isRefused() throws Exception {
        UUID load = load(ZONE);
        UUID mill = mill("Mill A");
        String body = ticketBody(UUID.randomUUID(), load, mill, "T-1", "8000", "3000", null, null)
                .replace("\"tareKg\"", "\"deductionKg\":5001,\"tareKg\"");
        post(OPERATOR, "/mill-tickets", body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("deduction must not be more than net weight"));
        assertThat(count("mill_tickets")).isZero();
    }

    @Test
    void badNumbers_nameTheField() throws Exception {
        UUID load = load(ZONE);
        UUID mill = mill("Mill A");
        String[][] cases = {
                {"grossKg", "100000000000", "3000"},
                {"grossKg", "8000.0001", "3000"},
                {"tareKg", "8000", "-1"},
        };
        for (String[] c : cases) {
            post(OPERATOR, "/mill-tickets", ticketBody(UUID.randomUUID(), load, mill, "T-1", c[1], c[2], null, null))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(containsString(c[0])));
        }
        String deduction = ticketBody(UUID.randomUUID(), load, mill, "T-1", "8000", "3000", null, null)
                .replace("\"tareKg\"", "\"deductionKg\":1.00001,\"tareKg\"");
        post(OPERATOR, "/mill-tickets", deduction).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("deductionKg")));
        post(OPERATOR, "/truck-loads", loadBody(UUID.randomUUID(), noon(today().minusDays(1)), null, null, ZONE)
                .replace("\"bunches\":10", "\"bunches\":0"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(containsString("bunches")));
        post(OPERATOR, "/harvest-reports", reportBody(UUID.randomUUID(), ZONE, noon(today().minusDays(1)), null, null)
                .replace("\"quantity\":20", "\"quantity\":100000000000"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(containsString("quantity")));
    }

    @Test
    void duplicateBlockInLoad_isRefused() throws Exception {
        post(OPERATOR, "/truck-loads",
                loadBody(UUID.randomUUID(), noon(today().minusDays(1)), null, null, ZONE, ZONE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("the same block is listed twice"));
        assertThat(count("truck_loads")).isZero();
    }

    @Test
    void futureTimeIsRefused() throws Exception {
        post(OPERATOR, "/truck-loads",
                loadBody(UUID.randomUUID(), OffsetDateTime.now().plusDays(1), null, null, ZONE))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlySupervisorCorrects() throws Exception {
        UUID load = load(ZONE);
        UUID mill = mill("Mill A");
        UUID ticket = ticketId(load, mill, "T-1");
        UUID report = UUID.randomUUID();
        OffsetDateTime at = noon(today().minusDays(1));
        post(OPERATOR, "/harvest-reports", reportBody(report, ZONE, at, null, null)).andExpect(status().isCreated());

        String loadFix = loadBody(UUID.randomUUID(), at, load, null, ZONE);
        String ticketFix = ticketBody(UUID.randomUUID(), load, mill, "T-1", "8100", "3000", ticket, null);
        String reportFix = reportBody(UUID.randomUUID(), ZONE, at, report, null);
        post(OPERATOR, "/truck-loads", loadFix).andExpect(status().isForbidden());
        post(OPERATOR, "/mill-tickets", ticketFix).andExpect(status().isForbidden());
        post(OPERATOR, "/harvest-reports", reportFix).andExpect(status().isForbidden());
        post(SUPERVISOR, "/truck-loads", loadFix).andExpect(status().isCreated());
        post(SUPERVISOR, "/mill-tickets", ticketFix).andExpect(status().isCreated());
        post(SUPERVISOR, "/harvest-reports", reportFix).andExpect(status().isCreated());

        post(SUPERVISOR, "/truck-loads", loadBody(UUID.randomUUID(), at, null, true, ZONE))
                .andExpect(status().isBadRequest());
        post(SUPERVISOR, "/mill-tickets",
                ticketBody(UUID.randomUUID(), load, mill, "T-9", "8000", "3000", null, true))
                .andExpect(status().isBadRequest());
        post(SUPERVISOR, "/harvest-reports", reportBody(UUID.randomUUID(), ZONE, at, null, true))
                .andExpect(status().isBadRequest());
    }

    @Test
    void correctingTwice_conflicts() throws Exception {
        UUID load = load(ZONE);
        UUID mill = mill("Mill A");
        UUID ticket = ticketId(load, mill, "T-1");
        UUID report = UUID.randomUUID();
        OffsetDateTime at = noon(today().minusDays(1));
        post(OPERATOR, "/harvest-reports", reportBody(report, ZONE, at, null, null)).andExpect(status().isCreated());

        UUID load2 = correctLoad(load, null, ZONE);
        post(SUPERVISOR, "/truck-loads", loadBody(UUID.randomUUID(), at, load, null, ZONE))
                .andExpect(status().isConflict());
        correctLoad(load2, null, ZONE);

        UUID ticket2 = UUID.randomUUID();
        post(SUPERVISOR, "/mill-tickets", ticketBody(ticket2, load, mill, "T-1", "8100", "3000", ticket, null))
                .andExpect(status().isCreated());
        post(SUPERVISOR, "/mill-tickets",
                ticketBody(UUID.randomUUID(), load, mill, "T-1", "8200", "3000", ticket, null))
                .andExpect(status().isConflict());
        post(SUPERVISOR, "/mill-tickets",
                ticketBody(UUID.randomUUID(), load, mill, "T-1", "8200", "3000", ticket2, null))
                .andExpect(status().isCreated());

        UUID report2 = UUID.randomUUID();
        post(SUPERVISOR, "/harvest-reports", reportBody(report2, ZONE, at, report, null))
                .andExpect(status().isCreated());
        post(SUPERVISOR, "/harvest-reports", reportBody(UUID.randomUUID(), ZONE, at, report, null))
                .andExpect(status().isConflict());
        post(SUPERVISOR, "/harvest-reports", reportBody(UUID.randomUUID(), ZONE, at, report2, null))
                .andExpect(status().isCreated());
    }

    @Test
    void aCancelledRecordCannotBeCorrected() throws Exception {
        UUID load = load(ZONE);
        UUID cancel = correctLoad(load, true, ZONE);
        post(SUPERVISOR, "/truck-loads", loadBody(UUID.randomUUID(), noon(today().minusDays(1)), cancel, null, ZONE))
                .andExpect(status().isConflict());
        ticket(load, mill("Mill A"), "T-1").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("this load was cancelled"));
    }

    @Test
    void ticketFollowsCorrectedLoad() throws Exception {
        UUID load = load(ZONE);
        UUID mill = mill("Mill A");
        loads(OPERATOR, "?open=true").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].hasTicket").value(false));
        ticketId(load, mill, "T-1");
        loads(OPERATOR, "?open=true").andExpect(jsonPath("$.length()").value(0));
        UUID fixed = correctLoad(load, null, ZONE, ZONE_2);

        loads(OPERATOR, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(fixed.toString()))
                .andExpect(jsonPath("$[0].rootId").value(load.toString()))
                .andExpect(jsonPath("$[0].plate").value("B 1 AB"))
                .andExpect(jsonPath("$[0].driverName").value("Driver"))
                .andExpect(jsonPath("$[0].lines.length()").value(2))
                .andExpect(jsonPath("$[0].hasTicket").value(true));
        // a ticket posted against any id of the chain is the same trip
        ticket(fixed, mill, "T-2").andExpect(status().isConflict());
        UUID other = load(ZONE);
        UUID otherFixed = correctLoad(other, null, ZONE);
        ticketId(otherFixed, mill, "T-3");
        assertThat(jdbc.queryForList("select load_root_id from current_mill_tickets where ticket_no = 'T-3'",
                UUID.class)).containsExactly(other);
    }

    @Test
    void listWithoutFlag_coversThirtyDays_openCoversAll() throws Exception {
        UUID old = UUID.randomUUID();
        post(OPERATOR, "/truck-loads", loadBody(old, noon(today().minusDays(40)), null, null, ZONE))
                .andExpect(status().isCreated());
        loads(OPERATOR, "").andExpect(jsonPath("$.length()").value(0));
        loads(OPERATOR, "?open=true").andExpect(jsonPath("$[0].id").value(old.toString()));
    }

    @Test
    void voidingALoad_withTicket() throws Exception {
        UUID load = load(ZONE);
        UUID mill = mill("Mill A");
        ticketId(load, mill, "T-1");

        correctLoad(load, true, ZONE);

        loads(OPERATOR, "").andExpect(jsonPath("$.length()").value(0));
        loads(OPERATOR, "?open=true").andExpect(jsonPath("$.length()").value(0));
        ticket(load(ZONE), mill, "T-1").andExpect(status().isCreated());
    }

    @Test
    void operatorListHasNoWeights() throws Exception {
        UUID load = load(ZONE);
        ticketId(load, mill("Mill A"), "T-1");
        String json = loads(OPERATOR, "").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(json).contains(load.toString()).doesNotContain("Kg");
    }

    @Test
    void otherFarm_isForbidden() throws Exception {
        UUID load = load(ZONE);
        UUID mill = mill("Mill A");
        UUID bravoMill = mill(BRAVO_FARM, "Mill Z");
        UUID bravoLoad = UUID.randomUUID();
        jdbc.update("insert into truck_loads (id, farm_id, root_id, plate, driver_name, loaded_at, recorded_by)"
                + " values (?,?,?,'B 1 AB','Driver', now(), ?::uuid)", bravoLoad, BRAVO_FARM, bravoLoad, SUPERVISOR);
        UUID bravoTicket = UUID.randomUUID();
        jdbc.update("insert into mill_tickets (id, farm_id, root_id, load_root_id, mill_id, ticket_no, gross_kg,"
                        + " tare_kg, weighed_at, recorded_by) values (?,?,?,?,?,'T-1',8000,3000, now(), ?::uuid)",
                bravoTicket, BRAVO_FARM, bravoTicket, bravoLoad, bravoMill, SUPERVISOR);
        UUID bravoReport = UUID.randomUUID();
        jdbc.update("insert into harvest_reports (id, farm_id, zone_id, quantity, uom, observed_at, recorded_by)"
                + " values (?,?,?,1,'bunch', now(), ?::uuid)", bravoReport, BRAVO_FARM, BRAVO_ZONE, SUPERVISOR);
        OffsetDateTime at = noon(today().minusDays(1));

        post(OPERATOR, "/truck-loads", loadBody(UUID.randomUUID(), at, null, null, BRAVO_ZONE))
                .andExpect(status().isForbidden());
        post(SUPERVISOR, "/truck-loads", loadBody(UUID.randomUUID(), at, bravoLoad, null, ZONE))
                .andExpect(status().isForbidden());
        ticket(bravoLoad, mill, "T-5").andExpect(status().isForbidden());
        ticket(load, bravoMill, "T-5").andExpect(status().isForbidden());
        post(SUPERVISOR, "/mill-tickets",
                ticketBody(UUID.randomUUID(), load, mill, "T-5", "8000", "3000", bravoTicket, null))
                .andExpect(status().isForbidden());
        post(SUPERVISOR, "/harvest-reports", reportBody(UUID.randomUUID(), ZONE, at, bravoReport, null))
                .andExpect(status().isForbidden());
        call(HttpMethod.GET, OPERATOR, "/api/v1/farms/" + BRAVO_FARM + "/truck-loads", null)
                .andExpect(status().isForbidden());
    }

    @Test
    void writesQueueJobs() throws Exception {
        LocalDate day = today().minusDays(1);
        clearJobs();
        UUID load = load(ZONE, ZONE_2);
        assertThat(pending(TripModule.KEY)).containsExactly(load + " " + day);
        assertThat(pending(BlockModule.KEY)).containsExactlyInAnyOrder(ZONE + " " + today(), ZONE_2 + " " + today());

        clearJobs();
        UUID fixed = correctLoad(load, null, ZONE_3);
        assertThat(pending(TripModule.KEY)).containsExactly(load + " " + day);
        assertThat(pending(BlockModule.KEY)).containsExactlyInAnyOrder(
                ZONE + " " + today(), ZONE_2 + " " + today(), ZONE_3 + " " + today());

        clearJobs();
        ticketId(fixed, mill("Mill A"), "T-1");
        assertThat(pending(TripModule.KEY)).containsExactly(load + " " + day);
        assertThat(pending(BlockModule.KEY)).isEmpty();

        clearJobs();
        correctLoad(fixed, true, ZONE_3);
        assertThat(pending(TripModule.KEY)).containsExactly(load + " " + day);
        assertThat(pending(BlockModule.KEY)).containsExactly(ZONE_3 + " " + today());
    }

    @Test
    void reportsInAnyUnitQueueJobs() throws Exception {
        LocalDate day = today().minusDays(1);
        UUID load = load(ZONE);
        UUID report = UUID.randomUUID();
        clearJobs();
        post(OPERATOR, "/harvest-reports",
                reportBody(report, ZONE, noon(day), null, null).replace("\"bunch\"", "\"kg\""))
                .andExpect(status().isCreated());
        assertThat(pending(BlockModule.KEY)).containsExactly(ZONE + " " + today());
        assertThat(pending(TripModule.KEY)).containsExactly(load + " " + day);

        // the void names another block, so both the new and the replaced row must queue
        clearJobs();
        post(SUPERVISOR, "/harvest-reports",
                reportBody(UUID.randomUUID(), ZONE_2, noon(day), report, true).replace("\"bunch\"", "\"kg\""))
                .andExpect(status().isCreated());
        assertThat(pending(BlockModule.KEY)).containsExactlyInAnyOrder(ZONE + " " + today(), ZONE_2 + " " + today());
        assertThat(pending(TripModule.KEY)).containsExactly(load + " " + day);
    }

    @Test
    void harvestReportsQueueBlockAndLaterTrips() throws Exception {
        LocalDate day = today().minusDays(6);
        // independence_days is 2: days +0 and +2 are in, -1 and +3 are out
        List<UUID> trips = new ArrayList<>();
        for (int offset : new int[]{-1, 0, 2, 3}) {
            UUID id = UUID.randomUUID();
            post(OPERATOR, "/truck-loads", loadBody(id, noon(day.plusDays(offset)), null, null, ZONE))
                    .andExpect(status().isCreated());
            trips.add(id);
        }
        clearJobs();
        UUID report = UUID.randomUUID();
        post(OPERATOR, "/harvest-reports", reportBody(report, ZONE, noon(day), null, null))
                .andExpect(status().isCreated());
        assertThat(pending(BlockModule.KEY)).containsExactly(ZONE + " " + today());
        assertThat(pending(TripModule.KEY)).containsExactlyInAnyOrder(
                trips.get(1) + " " + day, trips.get(2) + " " + day.plusDays(2));

        // moving the report to another block redoes both
        clearJobs();
        UUID moved = UUID.randomUUID();
        post(SUPERVISOR, "/harvest-reports", reportBody(moved, ZONE_2, noon(day), report, null))
                .andExpect(status().isCreated());
        assertThat(pending(BlockModule.KEY)).containsExactlyInAnyOrder(ZONE + " " + today(), ZONE_2 + " " + today());
        assertThat(pending(TripModule.KEY)).hasSize(2);

        clearJobs();
        post(SUPERVISOR, "/harvest-reports", reportBody(UUID.randomUUID(), ZONE_2, noon(day), moved, true))
                .andExpect(status().isCreated());
        assertThat(pending(BlockModule.KEY)).containsExactly(ZONE_2 + " " + today());
        assertThat(jdbc.queryForList("select id from current_harvest_reports where farm_id = ?", UUID.class, FARM))
                .isEmpty();
    }
}
