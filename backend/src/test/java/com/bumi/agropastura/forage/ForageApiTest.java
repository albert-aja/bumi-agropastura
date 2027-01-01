package com.bumi.agropastura.forage;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Grass measurements, the herd's daily need and the minimum to leave are recorded facts, never guessed. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class ForageApiTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String WORKER = "b0000000-0000-0000-0000-000000000004";
    static final String BASE = "/api/v1/farms/" + FARM + "/forage";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));
    private UUID paddock;

    @BeforeEach
    void paddock() {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'livestock', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG);
        paddock = paddock(FARM, new BigDecimal("5000"));
    }

    @Test
    void measurementOfZeroIsKept() throws Exception {
        MockHttpServletResponse r = measure(paddock, today, "0", null, "zero");

        assertThat(r.getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject("select forage_kg_dm_ha from forage_measurements where id = ?::uuid",
                BigDecimal.class, id(r))).isEqualByComparingTo("0");
    }

    @Test
    void futureMeasurementIsRefused() throws Exception {
        assertThat(measure(paddock, today.plusDays(1), "1500", null, "future").getStatus()).isEqualTo(400);
    }

    @Test
    void unknownMethodAndNegativeGrassAreRefused() throws Exception {
        assertThat(measure(paddock, today, "-1", null, "neg").getStatus()).isEqualTo(400);
        String body = measurement(paddock, today, "1500", null).replace("plate_meter", "guess");
        assertThat(send(post(BASE + "/measurements"), body, "guess-" + tag, SUPERVISOR).getStatus()).isEqualTo(400);
    }

    @Test
    void needWithoutSourceIsRefused() throws Exception {
        UUID herd = herd("A", 20);

        assertThat(need(herd, today, "1.2", " ", MANAGER, "blank").getStatus()).isEqualTo(400);
        assertThat(need(herd, today, "0", "Vet", MANAGER, "zero").getStatus()).isEqualTo(400);
        assertThat(need(herd, today, "1.2", "Vet", MANAGER, "ok").getStatus()).isEqualTo(201);
    }

    @Test
    void workerCannotSetNeed() throws Exception {
        UUID herd = herd("A", 20);

        assertThat(need(herd, today, "1.2", "Vet", WORKER, "w").getStatus()).isEqualTo(403);
        assertThat(need(herd, today, "1.2", "Vet", SUPERVISOR, "s").getStatus()).isEqualTo(403);
        assertThat(minimum(paddock, "600", SUPERVISOR, "m").getStatus()).isEqualTo(403);
        assertThat(send(post(BASE + "/measurements"), measurement(paddock, today, "1500", null), "wm-" + tag, WORKER)
                .getStatus()).isEqualTo(403);
    }

    @Test
    void minimumIsSetAndCleared() throws Exception {
        assertThat(minimum(paddock, "600", MANAGER, "set").getStatus()).isEqualTo(200);
        assertThat(minimumOf(paddock)).isEqualByComparingTo("600");

        assertThat(minimum(paddock, "-1", MANAGER, "neg").getStatus()).isEqualTo(400);
        assertThat(minimum(paddock, "null", MANAGER, "clear").getStatus()).isEqualTo(200);
        assertThat(minimumOf(paddock)).isNull();
    }

    @Test
    void sameKeyReplays() throws Exception {
        String first = id(measure(paddock, today, "1500", null, "same"));
        MockHttpServletResponse again = measure(paddock, today, "1500", null, "same");

        assertThat(again.getStatus()).isEqualTo(201);
        assertThat(id(again)).isEqualTo(first);
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void sameKeyOtherBodyConflicts() throws Exception {
        measure(paddock, today, "1500", null, "same");

        assertThat(measure(paddock, today, "1600", null, "same").getStatus()).isEqualTo(409);
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void everyWriteNeedsAKey() throws Exception {
        assertThat(send(post(BASE + "/measurements"), measurement(paddock, today, "1", null), null, SUPERVISOR)
                .getStatus()).isEqualTo(400);
        assertThat(send(put(BASE + "/paddocks/" + paddock + "/min-residual"), "{\"minResidualKgDmHa\":1}", null, MANAGER)
                .getStatus()).isEqualTo(400);
    }

    @Test
    void otherFarmsPaddockIsRefused() throws Exception {
        UUID farm = jdbc.queryForObject("select id from farms where id <> ? order by id limit 1", UUID.class, FARM);
        UUID foreign = paddock(farm, new BigDecimal("5000"));

        assertThat(measure(foreign, today, "1500", null, "of").getStatus()).isEqualTo(403);
        assertThat(minimum(foreign, "600", MANAGER, "ofm").getStatus()).isEqualTo(403);
        assertThat(need(UUID.randomUUID(), today, "1.2", "Vet", MANAGER, "ofn").getStatus()).isEqualTo(403);
    }

    @Test
    void aMeasurementIsCorrectedOnceAndOnlyInItsOwnPaddock() throws Exception {
        String wrong = id(measure(paddock, today, "9000", null, "wrong"));

        assertThat(measure(paddock(FARM, null), today, "900", wrong, "other").getStatus()).isEqualTo(409);
        assertThat(measure(paddock, today, "900", wrong, "right").getStatus()).isEqualTo(201);
        assertThat(measure(paddock, today, "800", wrong, "twice").getStatus()).isEqualTo(409);
    }

    @Test
    void rowsCannotBeChanged() throws Exception {
        String m = id(measure(paddock, today, "1500", null, "rw"));
        String n = id(need(herd("A", 20), today, "1.2", "Vet", MANAGER, "rwn"));

        for (String sql : new String[]{
                "update forage_measurements set forage_kg_dm_ha = 1 where id = '" + m + "'",
                "delete from forage_measurements where id = '" + m + "'",
                "update herd_forage_needs set kg_dm_head_day = 9 where id = '" + n + "'",
                "delete from herd_forage_needs where id = '" + n + "'"}) {
            assertThat(catchThrowable(() -> jdbc.update(sql))).as(sql).hasStackTraceContaining("not allowed");
        }
    }

    // ------------------------------------------------------------------ helpers

    private UUID paddock(UUID farm, BigDecimal areaM2) {
        String code = "FP-" + UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("insert into blocks (farm_id, code, name, area_m2) values (?, ?, 'Forage paddock', ?)"
                + " returning id", UUID.class, farm, code, areaM2);
    }

    private UUID herd(String letter, int heads) {
        UUID pen = jdbc.queryForObject("select id from livestock_pens where farm_id = ? limit 1", UUID.class, FARM);
        return jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head)"
                        + " values (?, ?, 'Forage herd', 'goat', ?, ?) returning id", UUID.class,
                FARM, "FH-" + letter + "-" + tag, pen, heads);
    }

    private long rows() {
        return jdbc.queryForObject("select count(*) from forage_measurements where block_id = ?", Long.class, paddock);
    }

    private BigDecimal minimumOf(UUID block) {
        return jdbc.queryForObject("select min_residual_kg_dm_ha from blocks where id = ?", BigDecimal.class, block);
    }

    private static String id(MockHttpServletResponse r) throws Exception {
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        return JsonPath.read(r.getContentAsString(), "$.id");
    }

    private static String measurement(UUID block, LocalDate on, String kg, String corrects) {
        return "{\"blockId\":\"%s\",\"measuredOn\":\"%s\",\"forageKgDmHa\":%s,\"method\":\"plate_meter\",\"correctsId\":%s}"
                .formatted(block, on, kg, corrects == null ? "null" : "\"" + corrects + "\"");
    }

    private MockHttpServletResponse measure(UUID block, LocalDate on, String kg, String corrects, String key)
            throws Exception {
        String user = SUPERVISOR;
        return send(post(BASE + "/measurements"), measurement(block, on, kg, corrects), key + "-" + tag, user);
    }

    private MockHttpServletResponse need(UUID herd, LocalDate from, String kg, String source, String user, String key)
            throws Exception {
        return send(post(BASE + "/needs"),
                "{\"groupId\":\"%s\",\"effectiveFrom\":\"%s\",\"kgDmHeadDay\":%s,\"sourceNote\":\"%s\"}"
                        .formatted(herd, from, kg, source), key + "-" + tag, user);
    }

    private MockHttpServletResponse minimum(UUID block, String kg, String user, String key) throws Exception {
        return send(put(BASE + "/paddocks/" + block + "/min-residual"),
                "{\"minResidualKgDmHa\":" + kg + "}", key + "-" + tag, user);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String body, String key, String user)
            throws Exception {
        request.with(jwt().jwt(j -> j.subject(user))).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request).andReturn().getResponse();
    }
}
