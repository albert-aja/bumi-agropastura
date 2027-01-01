package com.bumi.agropastura.lineage;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** A cohort can name the cohorts it came from. Links are history: added and withdrawn, never edited, never circular. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class CohortLineageApiTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String BASE = "/api/v1/farms/" + FARM + "/lineage";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();

    @Test
    void anUnlinkedCohortReportsNoParentsAndNoChildren() throws Exception {
        UUID herd = herd("A");

        String json = read("animal_group", herd);

        assertThat(JsonPath.<List<Object>>read(json, "$.parents")).isEmpty();
        assertThat(JsonPath.<List<Object>>read(json, "$.children")).isEmpty();
        assertThat(JsonPath.<Object>read(json, "$.profileVersionId")).isNull();
    }

    @Test
    void aLinkIsReadFromBothEnds() throws Exception {
        UUID mother = herd("A");
        UUID young = herd("B");

        assertThat(link("animal_group", young, "animal_group", mother, "l-" + tag)).isEqualTo(201);

        String child = read("animal_group", young);
        assertThat(JsonPath.<String>read(child, "$.parents[0].id")).isEqualTo(mother.toString());
        assertThat(JsonPath.<String>read(child, "$.parents[0].code")).isEqualTo("H-A-" + tag);
        assertThat(JsonPath.<Object>read(child, "$.parents[0].traceLotCodes")).isNull();
        assertThat(JsonPath.<String>read(read("animal_group", mother), "$.children[0].id")).isEqualTo(young.toString());
    }

    @Test
    void selfAndCircularLinksAreRefused() throws Exception {
        UUID a = herd("A");
        UUID b = herd("B");
        UUID c = herd("C");

        assertThat(link("animal_group", a, "animal_group", a, "self-" + tag)).isEqualTo(400);
        assertThat(link("animal_group", b, "animal_group", a, "ab-" + tag)).isEqualTo(201);
        assertThat(link("animal_group", c, "animal_group", b, "bc-" + tag)).isEqualTo(201);
        assertThat(link("animal_group", a, "animal_group", c, "ca-" + tag)).isEqualTo(409);
        assertThat(link("animal_group", b, "animal_group", a, "again-" + tag)).isEqualTo(409);
    }

    @Test
    void aWithdrawnLinkDisappearsButItsHistoryStays() throws Exception {
        UUID a = herd("A");
        UUID b = herd("B");
        link("animal_group", b, "animal_group", a, "add-" + tag);

        assertThat(write(BASE + "/unlink", body("animal_group", b, "animal_group", a), "del-" + tag, SUPERVISOR))
                .isEqualTo(201);

        assertThat(JsonPath.<List<Object>>read(read("animal_group", b), "$.parents")).isEmpty();
        assertThat(count("select count(*) from cohort_lineage_links where child_id = ?", b)).isEqualTo(2);
        assertThat(write(BASE + "/unlink", body("animal_group", b, "animal_group", a), "del2-" + tag, SUPERVISOR))
                .isEqualTo(409);
        // withdrawn links no longer count towards a cycle
        assertThat(link("animal_group", a, "animal_group", b, "rev-" + tag)).isEqualTo(201);
    }

    @Test
    void aRetryDoesNotLinkTwiceAndTheKeyIsRequired() throws Exception {
        UUID a = herd("A");
        UUID b = herd("B");

        assertThat(link("animal_group", b, "animal_group", a, "k-" + tag)).isEqualTo(201);
        assertThat(link("animal_group", b, "animal_group", a, "k-" + tag)).isEqualTo(201);
        assertThat(count("select count(*) from cohort_lineage_links where child_id = ?", b)).isEqualTo(1);
        assertThat(link("animal_group", a, "animal_group", b, null)).isEqualTo(400);
    }

    @Test
    void kindsThatCannotDescendFromEachOtherAndStrangersAreRefused() throws Exception {
        enable("aquaculture");
        UUID a = herd("A");
        UUID b = herd("B");

        assertThat(link("animal_group", a, "aqua_cohort", b, "x-" + tag)).isEqualTo(400);
        assertThat(link("animal_group", a, "animal_group", UUID.randomUUID(), "nf-" + tag)).isEqualTo(404);
        assertThat(write(BASE, body("animal_group", b, "animal_group", a), "out-" + tag,
                UUID.randomUUID().toString())).isEqualTo(403);
    }

    @Test
    void aNurseryBatchCanBeTheParentOfAFieldBatch() throws Exception {
        enable("crop_plantation");
        UUID nursery = jdbc.queryForObject("insert into nursery_batches (farm_id, batch_code, variety, sown_on,"
                        + " initial_seedlings, created_by) values (?, ?, 'Tenera', ?, 100, ?::uuid) returning id", UUID.class,
                FARM, "NB-" + tag, LocalDate.now().minusDays(200), SUPERVISOR);
        UUID batch = jdbc.queryForObject("select id from batches where farm_id = ? limit 1", UUID.class, FARM);

        assertThat(link("crop_batch", batch, "nursery_batch", nursery, "nb-" + tag)).isEqualTo(201);

        String json = read("crop_batch", batch);
        assertThat(JsonPath.<String>read(json, "$.profileVersionId")).isNotNull();
        assertThat(JsonPath.<List<String>>read(json, "$.parents[*].code")).contains("NB-" + tag);
    }

    @Test
    void linksCannotBeRewritten() throws Exception {
        link("animal_group", herd("B"), "animal_group", herd("A"), "rw-" + tag);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(
                () -> jdbc.update("delete from cohort_lineage_links")))
                .hasStackTraceContaining("not allowed");
    }

    private void enable(String module) {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, ?, true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG, module);
    }

    private UUID herd(String letter) {
        enable("livestock");
        UUID pen = jdbc.queryForObject("select id from livestock_pens where farm_id = ? limit 1", UUID.class, FARM);
        return jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head)"
                        + " values (?, ?, 'Lineage herd', 'goat', ?, 5) returning id", UUID.class,
                FARM, "H-" + letter + "-" + tag, pen);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private String read(String type, UUID id) throws Exception {
        MvcResult r = mvc.perform(get(BASE + "/" + type + "/" + id).with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private static String body(String childType, UUID child, String parentType, UUID parent) {
        return "{\"childType\":\"%s\",\"childId\":\"%s\",\"parentType\":\"%s\",\"parentId\":\"%s\"}"
                .formatted(childType, child, parentType, parent);
    }

    private int link(String childType, UUID child, String parentType, UUID parent, String key) throws Exception {
        return write(BASE, body(childType, child, parentType, parent), key, SUPERVISOR);
    }

    private int write(String path, String body, String key, String user) throws Exception {
        var request = post(path).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }
}
