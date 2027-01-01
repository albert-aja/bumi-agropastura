package com.bumi.agropastura.cycles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bumi.agropastura.events.OutboxDispatcher;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.service.RunService;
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
class CropCloseApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxDispatcher outbox;
    @Autowired RunService runs;
    @Autowired ZoneMapper zones;

    private final UUID org = UUID.randomUUID();
    private final UUID farm = UUID.randomUUID();
    private final UUID block = UUID.randomUUID();
    private final UUID manager = UUID.randomUUID();
    private final UUID supervisor = UUID.randomUUID();
    private final UUID operator = UUID.randomUUID();
    private UUID zone;
    private UUID cropVersion;
    private String stage;
    private LocalDate today;

    @BeforeEach
    void fixtures() {
        for (UUID u : new UUID[] {manager, supervisor, operator}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Close Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'FC', 'Close Farm')", farm, org);
        jdbc.update("insert into blocks (id, farm_id, code, name) values (?, ?, 'B1', 'Block 1')", block, farm);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')",
                org, manager);
        for (UUID u : new UUID[] {supervisor, operator}) {
            String role = u.equals(supervisor) ? "supervisor" : "field_operator";
            jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, ?)",
                    org, u, role);
            jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, ?, array['crop'])",
                    farm, u, role);
        }
        cropVersion = jdbc.queryForObject("select v.id from crop_profile_versions v join crop_profiles p"
                + " on p.id = v.crop_profile_id where p.organization_id is null and p.code = 'CORN'"
                + " order by v.version desc limit 1", UUID.class);
        stage = jdbc.queryForObject("select jsonb_object_keys(params -> 'stages') from crop_profile_versions"
                + " where id = ? limit 1", String.class, cropVersion);
        zone = zone("Z1");
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farm);
        today = LocalDate.now(ZoneId.of(tz));
    }

    @Test
    void listShowsTheCropsOfAZoneWithTheirLastDay() throws Exception {
        UUID closed = batch(zone, day(-90), day(-40), "closed");
        UUID active = batch(zone, day(-30), null, "active");

        mvc.perform(get("/api/v1/farms/{f}/crop-batches", farm).param("zoneId", zone.toString()).with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(active.toString()))
                .andExpect(jsonPath("$[0].status").value("active"))
                .andExpect(jsonPath("$[0].cropCode").value("CORN"))
                .andExpect(jsonPath("$[0].lastDay").doesNotExist())
                .andExpect(jsonPath("$[1].id").value(closed.toString()))
                .andExpect(jsonPath("$[1].lastDay").value(day(-41).toString()));
    }

    @Test
    void closeSetsExclusiveEndAndMakesScorecard() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");
        harvest(zone, day(-5), 120, "kg");

        close(supervisor, batch, day(-2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lastDay").value(day(-2).toString()));

        assertEquals("closed", jdbc.queryForObject("select status from batches where id = ?", String.class, batch));
        assertEquals(day(-1), jdbc.queryForObject("select end_date from batches where id = ?", LocalDate.class, batch));
        outbox.dispatchOnce(1000);
        scorecards(operator, batch).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].revision").value(1))
                .andExpect(jsonPath("$[0].endedOn").value(day(-2).toString()))
                .andExpect(jsonPath("$[0].metrics.length()").value(2))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='duration_days')].actual").value(29))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].actual").value(120.0))
                .andExpect(jsonPath("$[0].notes[0]").value("equipment_not_included"));
    }

    @Test
    void futureOrBeforeStartIsRefused() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");

        close(supervisor, batch, day(1)).andExpect(status().isBadRequest());
        close(supervisor, batch, day(-31)).andExpect(status().isBadRequest());
        close(supervisor, batch, null).andExpect(status().isBadRequest());
    }

    @Test
    void secondCloseIsConflict() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");

        close(supervisor, batch, day(-2)).andExpect(status().isOk());
        close(supervisor, batch, day(-1)).andExpect(status().isConflict());
    }

    @Test
    void fieldOperatorCannotClose() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");

        close(operator, batch, day(-2)).andExpect(status().isForbidden());
        close(supervisor, UUID.randomUUID(), day(-2)).andExpect(status().isForbidden());
    }

    @Test
    void lastDayBeforeAnExistingHarvestIsRefused() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");
        harvest(zone, day(-5), 10, "kg");

        close(supervisor, batch, day(-6)).andExpect(status().isConflict());
        close(supervisor, batch, day(-5)).andExpect(status().isOk());
    }

    @Test
    void lateHarvestBelongsToClosedBatch() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");
        close(supervisor, batch, day(-2)).andExpect(status().isOk());

        UUID onLastDay = harvest(zone, day(-2), 10, "kg");
        UUID afterwards = harvest(zone, day(-1), 10, "kg");

        assertEquals(batch, source(onLastDay));
        assertEquals(null, source(afterwards));
    }

    @Test
    void zoneCostsStayWithClosedBatch() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");
        expense(zone, day(-10), 500_000);
        String before = margin(day(-20), today);

        close(supervisor, batch, day(-5)).andExpect(status().isOk());

        assertEquals(before, margin(day(-20), today));
    }

    @Test
    void nextBatchKeepsItsOwnCosts() throws Exception {
        UUID first = batch(zone, day(-30), null, "active");
        close(supervisor, first, day(-11)).andExpect(status().isOk());
        UUID second = batch(zone, day(-10), null, "active");
        expense(zone, day(-15), 300_000);
        expense(zone, day(-5), 700_000);

        mvc.perform(get(url("/finance/margin")).param("from", day(-30).toString()).param("to", today.toString())
                        .with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(jsonPath("$..[?(@.unitId=='" + first + "')].directCostIdr").value(300000.0))
                .andExpect(jsonPath("$..[?(@.unitId=='" + second + "')].directCostIdr").value(700000.0));
    }

    @Test
    void newBatchCannotStartInsideClosedOne() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");
        close(supervisor, batch, day(-5)).andExpect(status().isOk());

        start(day(-5)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CROP_START_OVERLAP"));
        start(day(-4)).andExpect(status().isCreated());
    }

    @Test
    void lotWithoutWeightMakesYieldUnknown() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");
        harvest(zone, day(-5), 100, "kg");
        harvest(zone, day(-4), 12, "bunch");

        close(supervisor, batch, day(-2)).andExpect(status().isOk());
        outbox.dispatchOnce(1000);

        scorecards(operator, batch)
                .andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].actual").value((Object) null))
                .andExpect(jsonPath("$[0].metrics[?(@.key=='yield_kg')].missing[0]").value("no_harvest_weight"));
    }

    @Test
    void zoneWithoutCropStillRunsDailyJobs() throws Exception {
        UUID batch = batch(zone, day(-30), null, "active");
        close(supervisor, batch, day(-5)).andExpect(status().isOk());
        UUID empty = zone("Z2");

        var closed = runs.run(zones.selectById(zone), today, "k-" + UUID.randomUUID(), null);
        var never = runs.run(zones.selectById(empty), today, "k-" + UUID.randomUUID(), null);

        assertEquals(never.status(), closed.status());
        assertEquals(never.errorDetail(), closed.errorDetail());
    }

    private LocalDate day(int offset) {
        return today.plusDays(offset);
    }

    private String url(String path) {
        return "/api/v1/farms/" + farm + path;
    }

    private UUID zone(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into zones (id, farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                + " select ?, ?, ?, ?, 'Zone', 10000, id from soil_profile_versions limit 1", id, farm, block, code);
        return id;
    }

    private UUID batch(UUID zoneId, LocalDate start, LocalDate end, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into batches (id, farm_id, zone_id, crop_profile_version_id, status, start_date,"
                + " end_date, stage) values (?, ?, ?, ?, ?, ?, ?, ?)",
                id, farm, zoneId, cropVersion, status, start, end, stage);
        return id;
    }

    private ResultActions close(UUID user, UUID batch, LocalDate lastDay) throws Exception {
        return mvc.perform(post(url("/crop-batches/" + batch + "/close")).with(jwt().jwt(j -> j.subject(user.toString())))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(lastDay == null ? "{}" : "{\"lastDay\":\"" + lastDay + "\"}"));
    }

    private ResultActions scorecards(UUID user, UUID batch) throws Exception {
        return mvc.perform(get(url("/cycles/batch/" + batch + "/scorecards"))
                .with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    private ResultActions start(LocalDate on) throws Exception {
        return mvc.perform(post(url("/crop-batches")).with(jwt().jwt(j -> j.subject(manager.toString())))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"zoneId\":\"" + zone + "\",\"cropProfileVersionId\":\"" + cropVersion
                        + "\",\"stage\":\"" + stage + "\",\"startDate\":\"" + on + "\"}"));
    }

    private UUID harvest(UUID zoneId, LocalDate on, int quantity, String uom) throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post(url("/harvest-reports")).with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + id + "\",\"zoneId\":\"" + zoneId + "\",\"quantity\":" + quantity
                                + ",\"uom\":\"" + uom + "\",\"observedAt\":\"" + on + "T05:00:00Z\"}"))
                .andExpect(status().isCreated());
        return id;
    }

    private UUID source(UUID reportId) {
        return jdbc.queryForObject("select source_batch_id from trace_lots where origin_entity_id = ?",
                UUID.class, reportId);
    }

    private void expense(UUID zoneId, LocalDate on, int amount) throws Exception {
        mvc.perform(post(url("/finance/expenses")).with(jwt().jwt(j -> j.subject(manager.toString())))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expenseDate\":\"" + on + "\",\"category\":\"fertilizer\",\"targetType\":\"zone\","
                                + "\"zoneId\":\"" + zoneId + "\",\"description\":\"x\",\"amountIdr\":" + amount + "}"))
                .andExpect(status().isCreated());
    }

    private String margin(LocalDate from, LocalDate to) throws Exception {
        return mvc.perform(get(url("/finance/margin")).param("from", from.toString()).param("to", to.toString())
                        .with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
}
