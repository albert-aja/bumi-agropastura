package com.bumi.agropastura.harvest;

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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Harvest reconciliation set-up: mills, bunch weights, start date, and the jobs a change queues. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HarvestSetupApiTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final String ALPHA = "/api/v1/farms/" + FARM;
    static final String BRAVO = "/api/v1/farms/c0000000-0000-0000-0000-000000000002";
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
    @Autowired HarvestJobs jobs;

    ResultActions call(HttpMethod method, String user, String url, String body) throws Exception {
        var req = request(method, url).with(jwt().jwt(j -> j.subject(user)));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }

    ResultActions get(String user, String url) throws Exception {
        return call(HttpMethod.GET, user, ALPHA + url, null);
    }

    ResultActions mill(String user, String name) throws Exception {
        return call(HttpMethod.POST, user, ALPHA + "/mills", "{\"name\":\"%s\"}".formatted(name));
    }

    static String weightBody(UUID id, UUID zone, LocalDate from) {
        return "{\"id\":\"%s\",\"zoneId\":\"%s\",\"avgKg\":18.5,\"sampleBunches\":30,\"effectiveFrom\":\"%s\"}"
                .formatted(id, zone, from);
    }

    ResultActions weight(String user, UUID zone, LocalDate from) throws Exception {
        return call(HttpMethod.POST, user, ALPHA + "/bunch-weights", weightBody(UUID.randomUUID(), zone, from));
    }

    ResultActions startDate(String user, LocalDate day) throws Exception {
        return call(HttpMethod.PUT, user, ALPHA + "/harvest-settings", "{\"startDate\":\"%s\"}".formatted(day));
    }

    ZoneId tz() {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, FARM));
    }

    LocalDate today() {
        return LocalDate.now(tz());
    }

    /** Noon farm-local of {@code day}. */
    OffsetDateTime noon(LocalDate day) {
        return day.atTime(12, 0).atZone(tz()).toOffsetDateTime();
    }

    /** No load API yet, so loads go straight into the table. A null {@code corrects} makes an original. */
    UUID load(UUID zone, OffsetDateTime at, UUID corrects) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into truck_loads (id, farm_id, root_id, plate, driver_name, loaded_at, corrects_id,"
                        + " recorded_by) values (?,?,?,?,?,?,?,?::uuid)",
                id, FARM, corrects == null ? id : corrects, "B 1 AB", "Driver", at, corrects, OPERATOR);
        jdbc.update("insert into truck_load_lines (load_id, farm_id, zone_id, bunches, recorded_by)"
                + " values (?,?,?,?,?::uuid)", id, FARM, zone, 10, OPERATOR);
        return id;
    }

    /** "subject period" of every pending job of one module. */
    List<String> pending(String module) {
        return jdbc.queryForList("select subject_id || ' ' || period_date from calc_jobs"
                        + " where farm_id = ? and module_key = ? and status = 'pending' and reason = 'late_data'",
                String.class, FARM, module);
    }

    @Test
    void rolesAreEnforced() throws Exception {
        get(OPERATOR, "/mills").andExpect(status().isOk());
        mill(OPERATOR, "Mill A").andExpect(status().isForbidden());
        get(OPERATOR, "/bunch-weights").andExpect(status().isForbidden());
        weight(OPERATOR, ZONE, today()).andExpect(status().isForbidden());
        get(OPERATOR, "/harvest-settings").andExpect(status().isForbidden());
        startDate(OPERATOR, today()).andExpect(status().isForbidden());

        mill(SUPERVISOR, "Mill A").andExpect(status().isCreated()).andExpect(jsonPath("$.id").exists());
        get(SUPERVISOR, "/mills").andExpect(status().isOk()).andExpect(jsonPath("$[?(@.name == 'Mill A')]").exists());
        get(SUPERVISOR, "/harvest-settings").andExpect(status().isOk())
                .andExpect(jsonPath("$.startDate").value(nullValue()));
        weight(SUPERVISOR, ZONE, today()).andExpect(status().isCreated()).andExpect(jsonPath("$.id").exists());
        get(SUPERVISOR, "/bunch-weights").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].zoneId").value(ZONE.toString()))
                .andExpect(jsonPath("$[0].avgKg").value(18.5))
                .andExpect(jsonPath("$[0].sampleBunches").value(30))
                .andExpect(jsonPath("$[0].effectiveFrom").value(today().toString()));
        startDate(SUPERVISOR, today()).andExpect(status().isOk());
        get(SUPERVISOR, "/harvest-settings").andExpect(jsonPath("$.startDate").value(today().toString()));
        assertThat(jdbc.queryForList("select distinct recorded_by::text from (select recorded_by from mills"
                + " union all select recorded_by from bunch_weights union all select recorded_by from harvest_settings)"
                + " r", String.class)).containsExactly(SUPERVISOR);

        call(HttpMethod.GET, SUPERVISOR, BRAVO + "/mills", null).andExpect(status().isForbidden());
        weight(SUPERVISOR, BRAVO_ZONE, today()).andExpect(status().isForbidden());
    }

    @Test
    void cropScopeIsRequired() throws Exception {
        jdbc.update("update farm_memberships set scopes = '{livestock}' where user_id = ?::uuid", SUPERVISOR);
        get(SUPERVISOR, "/mills").andExpect(status().isForbidden());
        mill(SUPERVISOR, "Mill A").andExpect(status().isForbidden());
    }

    @Test
    void cropPlantationModuleIsRequired() throws Exception {
        jdbc.update("update org_module_configs set enabled = false where module_key = 'crop_plantation'");
        get(SUPERVISOR, "/mills").andExpect(status().isForbidden());
        mill(SUPERVISOR, "Mill A").andExpect(status().isForbidden());
    }

    @Test
    void millNameIsUnique_ignoringCase() throws Exception {
        mill(SUPERVISOR, "Mill A").andExpect(status().isCreated());
        mill(SUPERVISOR, "mill a").andExpect(status().isConflict());
    }

    @Test
    void blankOrNonPositiveValuesAreRefused() throws Exception {
        mill(SUPERVISOR, " ").andExpect(status().isBadRequest());
        call(HttpMethod.POST, SUPERVISOR, ALPHA + "/bunch-weights",
                "{\"id\":\"%s\",\"zoneId\":\"%s\",\"avgKg\":0,\"sampleBunches\":30,\"effectiveFrom\":\"%s\"}"
                        .formatted(UUID.randomUUID(), ZONE, today())).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, SUPERVISOR, ALPHA + "/harvest-settings", "{}").andExpect(status().isBadRequest());
    }

    @Test
    void firstWeightMayBeBackdated_laterOnesMayNot() throws Exception {
        String first = weightBody(UUID.randomUUID(), ZONE, today().minusDays(10));
        call(HttpMethod.POST, SUPERVISOR, ALPHA + "/bunch-weights", first).andExpect(status().isCreated());
        weight(SUPERVISOR, ZONE, today().minusDays(1)).andExpect(status().isBadRequest());
        weight(SUPERVISOR, ZONE, today()).andExpect(status().isCreated());
        // a resend after a lost reply is the same record, not a second backdated one
        call(HttpMethod.POST, SUPERVISOR, ALPHA + "/bunch-weights", first).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from bunch_weights where zone_id = ?", Integer.class, ZONE))
                .isEqualTo(2);
        // the zone of an existing id cannot be swapped
        call(HttpMethod.POST, SUPERVISOR, ALPHA + "/bunch-weights",
                first.replace(ZONE.toString(), ZONE_2.toString())).andExpect(status().isConflict());
    }

    @Test
    void weightQueuesTrips() throws Exception {
        LocalDate from = today().minusDays(3);
        load(ZONE, noon(from.minusDays(1)), null);
        load(ZONE_2, noon(from), null);
        UUID onDay = load(ZONE, noon(from), null);
        // 00:30 farm-local belongs to that farm day, whatever the UTC date is
        UUID early = load(ZONE, from.plusDays(1).atTime(0, 30).atZone(tz()).toOffsetDateTime(), null);
        // corrected to a later day: selected by the current date, queued under the original one
        UUID moved = load(ZONE, noon(from.minusDays(2)), null);
        load(ZONE, noon(from), moved);

        weight(SUPERVISOR, ZONE, from).andExpect(status().isCreated());

        assertThat(pending("harvest.trip")).containsExactlyInAnyOrder(
                onDay + " " + from, early + " " + from.plusDays(1), moved + " " + from.minusDays(2));
    }

    @Test
    void tripsWithZone_endDateIsIncluded() {
        LocalDate from = today().minusDays(4);
        UUID first = load(ZONE, noon(from), null);
        UUID last = load(ZONE, noon(from.plusDays(1)), null);
        load(ZONE, noon(from.plusDays(2)), null);

        jobs.tripsWithZone(FARM, ZONE, from, from.plusDays(1));

        assertThat(pending("harvest.trip")).containsExactlyInAnyOrder(
                first + " " + from, last + " " + from.plusDays(1));
    }

    @Test
    void startDateChange_queuesEverything() throws Exception {
        LocalDate start = today().minusDays(5);
        load(ZONE, noon(start.minusDays(1)), null);
        UUID inside = load(ZONE_2, noon(start), null);
        jdbc.update("insert into harvest_reports (id, farm_id, zone_id, quantity, uom, observed_at, recorded_by)"
                + " values (?,?,?,?,?,?,?::uuid)", UUID.randomUUID(), FARM, ZONE, 40, "bunch", noon(start), OPERATOR);
        jdbc.update("insert into harvest_write_offs (id, farm_id, zone_id, bunches, reason, recorded_by)"
                + " values (?,?,?,?,?,?::uuid)", UUID.randomUUID(), FARM, ZONE_3, 2, "rotten", SUPERVISOR);

        startDate(SUPERVISOR, start).andExpect(status().isOk())
                .andExpect(jsonPath("$.startDate").value(start.toString()));

        assertThat(pending("harvest.trip")).containsExactly(inside + " " + start);
        assertThat(pending("harvest.block")).containsExactlyInAnyOrder(
                ZONE + " " + today(), ZONE_2 + " " + today(), ZONE_3 + " " + today());
    }

    @Test
    void startDateInTheFuture_isRefused() throws Exception {
        startDate(SUPERVISOR, today().plusDays(1)).andExpect(status().isBadRequest());
    }
}
