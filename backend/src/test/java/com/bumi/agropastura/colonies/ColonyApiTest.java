package com.bumi.agropastura.colonies;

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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/** A hive is a registered animal of a colony-tracked herd: it can be split, inspected and credited with its honey. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class ColonyApiTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String BASE = "/api/v1/farms/" + FARM + "/colonies";
    /** Never in the farm's future, whatever the zone of the test machine. */
    static final LocalDate DAY = LocalDate.now().minusDays(2);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.bumi.agropastura.livestock.HerdLedger ledger;

    private final String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    private UUID herd;
    private UUID hive;

    @BeforeEach
    void beeHerdWithOneHive() {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'livestock', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG);
        herd = beeHerd("BEES-" + tag);
        hive = hive(herd, "H1-" + tag, DAY.minusDays(60));
    }

    // ---------------------------------------------------------------- split

    @Test
    void splitAddsOneHiveAndOneHead() throws Exception {
        var r = split(hive, "H2-" + tag, DAY, "s-" + tag);

        assertThat(r.getStatus()).isEqualTo(201);
        String json = r.getContentAsString();
        assertThat(JsonPath.<String>read(json, "$.parentColonyId")).isEqualTo(hive.toString());
        assertThat(JsonPath.<String>read(json, "$.startedOn")).isEqualTo(DAY.toString());
        assertThat(JsonPath.<String>read(json, "$.groupId")).isEqualTo(herd.toString());
        assertThat(heads()).isEqualTo(2);
    }

    @Test
    void splitReplaysSameKey() throws Exception {
        String first = split(hive, "H2-" + tag, DAY, "s-" + tag).getContentAsString();
        var again = split(hive, "H2-" + tag, DAY, "s-" + tag);

        assertThat(JsonPath.<String>read(again.getContentAsString(), "$.id"))
                .isEqualTo(JsonPath.<String>read(first, "$.id"));
        assertThat(split(hive, "H3-" + tag, DAY, "s-" + tag).getStatus()).isEqualTo(409);
        assertThat(heads()).isEqualTo(2);
    }

    @Test
    void oneKeyCannotSplitTwoDifferentHives() throws Exception {
        UUID other = hive(beeHerd("BEES2-" + tag), "X-" + tag, null);
        split(hive, "H2-" + tag, DAY, "s-" + tag);
        assertThat(split(other, "H2-" + tag, DAY, "s-" + tag).getStatus()).isEqualTo(409);
    }

    @Test
    void splitNeedsAKey() throws Exception {
        assertThat(split(hive, "H2-" + tag, DAY, null).getStatus()).isEqualTo(400);
        assertThat(heads()).isEqualTo(1);
    }

    @Test
    void splitRefusedForHeadTrackedHerd() throws Exception {
        UUID cow = hive(herd("COWS-" + tag, "cattle"), "C1-" + tag, null);

        var r = split(cow, "C2-" + tag, DAY, "s-" + tag);

        assertThat(r.getStatus()).isEqualTo(409);
        assertThat(r.getContentAsString()).contains("NOT_COLONY_TRACKED");
    }

    @Test
    void splitRefusedForLostHive() throws Exception {
        jdbc.update("update lvs_animals set status = 'dead' where id = ?", hive);
        assertThat(split(hive, "H2-" + tag, DAY, "s-" + tag).getStatus()).isEqualTo(409);
        assertThat(heads()).isEqualTo(1);
    }

    @Test
    void splitRefusedOutsideTheHivesLife() throws Exception {
        assertThat(split(hive, "H2-" + tag, DAY.minusDays(61), "early-" + tag).getStatus()).isEqualTo(409);
        assertThat(split(hive, "H2-" + tag, LocalDate.now().plusDays(3), "late-" + tag).getStatus()).isEqualTo(400);
        assertThat(heads()).isEqualTo(1);
    }

    @Test
    void aHiveWithoutAStartDateCannotBeSplitBeforeItWasRegistered() throws Exception {
        UUID other = hive(herd, "H9-" + tag, null);
        assertThat(split(other, "H2-" + tag, LocalDate.of(2001, 1, 1), "old-" + tag).getStatus()).isEqualTo(409);
    }

    @Test
    void honeyAndInspectionsCannotPredateTheHive() throws Exception {
        UUID young = UUID.fromString(JsonPath.read(split(hive, "H2-" + tag, DAY.plusDays(1), "s-" + tag)
                .getContentAsString(), "$.id"));
        assertThat(event("honey", young).getStatus()).isEqualTo(409);
        assertThat(send(young + "/inspections", "{\"inspectedOn\":\"%s\",\"brood\":\"low\"}".formatted(DAY),
                "p-" + tag, SUPERVISOR).getStatus()).isEqualTo(409);
    }

    @Test
    void aHiveThatCameBackKeepsItsParentAndHistory() throws Exception {
        UUID child = UUID.fromString(JsonPath.read(split(hive, "H2-" + tag, DAY, "s-" + tag)
                .getContentAsString(), "$.id"));
        assertThat(event("honey", child).getStatus()).isEqualTo(201);
        assertThat(send(child + "/inspections", "{\"inspectedOn\":\"%s\",\"brood\":\"low\"}".formatted(DAY),
                "p-" + tag, SUPERVISOR).getStatus()).isEqualTo(201);
        jdbc.update("update lvs_animals set status = 'culled' where id = ?", child);

        UUID back = ledger.insertLinkedAnimal(child, FARM, herd, null, new java.sql.Timestamp(System.currentTimeMillis()),
                UUID.fromString(SUPERVISOR));

        List<Map<String, Object>> rows = JsonPath.read(read(""), "$.colonies[?(@.tag == 'H2-" + tag + "')]");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("id", back.toString()).containsEntry("parentTag", "H1-" + tag);
        assertThat(rows.get(0).get("honeyKg")).isNotNull();
        assertThat(rows.get(0).get("lastInspection")).isNotNull();
    }

    @Test
    void splitRefusedForATagInUse() throws Exception {
        assertThat(split(hive, "H1-" + tag, DAY, "s-" + tag).getStatus()).isEqualTo(409);
        assertThat(heads()).isEqualTo(1);
    }

    @Test
    void parallelSplitsKeepCountRight() {
        var results = Stream.of("A", "B")
                .map(n -> CompletableFuture.supplyAsync(() -> {
                    try {
                        return split(hive, n + "-" + tag, DAY, n + "-" + tag).getStatus();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })).toList();

        assertThat(results.stream().map(CompletableFuture::join).toList()).containsExactly(201, 201);
        assertThat(heads()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from lvs_animals where group_id = ?", Integer.class, herd))
                .isEqualTo(3);
    }

    @Test
    void strangersAndUnknownHivesAreRefused() throws Exception {
        assertThat(send(hive + "/split", splitBody("H2-" + tag, DAY), "o-" + tag, UUID.randomUUID().toString())
                .getStatus()).isEqualTo(403);
        assertThat(split(UUID.randomUUID(), "H2-" + tag, DAY, "u-" + tag).getStatus()).isEqualTo(403);
    }

    // ---------------------------------------------------------------- inspections and honey

    @Test
    void honeyIsSummedPerHive() throws Exception {
        honey("0.4", "kg");
        honey("0.3", "kg");

        assertThat(new BigDecimal(row().get("honeyKg").toString())).isEqualByComparingTo("0.7");
        assertThat(row().get("lastHarvestOn")).isEqualTo(DAY.toString());
    }

    @Test
    void honeyRecordedForOneHiveLeavesItActive() throws Exception {
        assertThat(event("honey", hive).getStatus()).isEqualTo(201);

        assertThat(new BigDecimal(row().get("honeyKg").toString())).isEqualByComparingTo("0.4");
        assertThat(row().get("status")).isEqualTo("active");
        assertThat(heads()).isEqualTo(1);
        // other products still belong to the whole herd
        assertThat(event("milk", hive).getStatus()).isEqualTo(400);
        assertThat(event("honey", UUID.randomUUID()).getStatus()).isEqualTo(409);
    }

    @Test
    void honeyStaysWithAHiveThatMovedToAnotherHerd() throws Exception {
        honey("0.4", "kg");
        jdbc.update("update lvs_animals set group_id = ? where id = ?", beeHerd("BEES2-" + tag), hive);
        assertThat(new BigDecimal(row().get("honeyKg").toString())).isEqualByComparingTo("0.4");
    }

    @Test
    void hiveWithoutHarvestHasNullHoney() throws Exception {
        assertThat(row()).containsEntry("honeyKg", null).containsEntry("lastHarvestOn", null)
                .containsEntry("lastInspection", null);
    }

    @Test
    void honeyInLitresMakesTheWeightUnknown() throws Exception {
        honey("0.4", "kg");
        honey("1", "l");

        assertThat(row().get("honeyKg")).isNull();
        assertThat(row().get("lastHarvestOn")).isEqualTo(DAY.toString());
    }

    @Test
    void honeyOutsideThePeriodIsLeftOut() throws Exception {
        honey("0.4", "kg");
        assertThat(rowOf(read("?from=" + DAY.plusDays(1) + "&to=" + DAY.plusDays(2))).get("honeyKg")).isNull();
        assertThat(list("?from=" + DAY + "&to=" + DAY.minusDays(1)).getStatus()).isEqualTo(400);
    }

    @Test
    void correctionReplacesInspectionInList() throws Exception {
        String first = inspect("{\"inspectedOn\":\"%s\",\"brood\":\"low\"}".formatted(DAY), "i1-" + tag)
                .getContentAsString();
        String fix = "{\"inspectedOn\":\"%s\",\"brood\":\"high\",\"correctsId\":\"%s\"}"
                .formatted(DAY.minusDays(1), JsonPath.<String>read(first, "$.id"));

        assertThat(inspect(fix, "i2-" + tag).getStatus()).isEqualTo(201);

        // the correction counts although it names an earlier day
        assertThat(lastInspection()).containsEntry("brood", "high").containsEntry("queenSeen", null);
        assertThat(jdbc.queryForObject("select count(*) from colony_inspections where colony_id = ?",
                Integer.class, hive)).isEqualTo(2);
        // one record can be corrected once; a second change corrects the correction
        assertThat(inspect(fix, "i3-" + tag).getStatus()).isEqualTo(409);
    }

    @Test
    void badInspectionsAreRefused() throws Exception {
        assertThat(inspect("{\"inspectedOn\":\"%s\"}".formatted(DAY), "e-" + tag).getStatus()).isEqualTo(400);
        assertThat(inspect("{\"inspectedOn\":\"%s\",\"note\":\"  \"}".formatted(DAY), "b-" + tag).getStatus())
                .isEqualTo(400);
        assertThat(inspect("{\"inspectedOn\":\"%s\",\"brood\":\"lots\"}".formatted(DAY), "v-" + tag).getStatus())
                .isEqualTo(400);
        assertThat(inspect("{\"inspectedOn\":\"%s\",\"brood\":\"low\"}".formatted(LocalDate.now().plusDays(3)),
                "f-" + tag).getStatus()).isEqualTo(400);
        assertThat(inspect("{\"inspectedOn\":\"%s\",\"brood\":\"low\",\"correctsId\":\"%s\"}"
                .formatted(DAY, UUID.randomUUID()), "c-" + tag).getStatus()).isEqualTo(409);
    }

    @Test
    void inspectionRowsCannotBeChanged() throws Exception {
        inspect("{\"inspectedOn\":\"%s\",\"queenSeen\":false}".formatted(DAY), "i-" + tag);
        assertThat(lastInspection()).containsEntry("queenSeen", false);
        assertThatThrownBy(() -> jdbc.update("update colony_inspections set note = 'x' where colony_id = ?", hive));
        assertThatThrownBy(() -> jdbc.update("delete from colony_inspections where colony_id = ?", hive));
        assertThat(lastInspection()).containsEntry("note", null);
    }

    @Test
    void onlyColonyTrackedHerdsAreListed() throws Exception {
        UUID cows = herd("COWS-" + tag, "cattle");
        hive(cows, "C1-" + tag, null);
        split(hive, "H2-" + tag, DAY, "s-" + tag);

        String json = read("");

        assertThat(JsonPath.<List<String>>read(json, "$.herds[*].id")).contains(herd.toString())
                .doesNotContain(cows.toString());
        assertThat(JsonPath.<List<String>>read(json, "$.colonies[?(@.groupId == '" + herd + "')].tag"))
                .containsExactly("H1-" + tag, "H2-" + tag);
        assertThat(JsonPath.<List<String>>read(json, "$.colonies[*].tag")).doesNotContain("C1-" + tag);
    }

    // ---------------------------------------------------------------- helpers

    private UUID beeHerd(String code) {
        UUID id = herd(code, "bee");
        jdbc.update("insert into herd_profile_assignments (farm_id, group_id, species_profile_version_id,"
                + " effective_from, created_by) select ?, ?, v.id, ?, ?::uuid from species_profile_versions v"
                + " join species_profiles p on p.id = v.species_profile_id where p.code = 'BEE_TRIGONA'"
                + " order by v.version limit 1", FARM, id, DAY.minusDays(100), SUPERVISOR);
        return id;
    }

    private UUID herd(String code, String species) {
        UUID pen = jdbc.queryForObject("select id from livestock_pens where farm_id = ? limit 1", UUID.class, FARM);
        return jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head)"
                + " values (?, ?, 'Colony test', ?, ?, 1) returning id", UUID.class, FARM, code, species, pen);
    }

    private UUID hive(UUID group, String name, LocalDate startedOn) {
        return jdbc.queryForObject("insert into lvs_animals (organization_id, farm_id, group_id, tag, sex, birth_date,"
                        + " created_by) values (?, ?, ?, ?, 'unknown', ?, ?::uuid) returning id", UUID.class,
                ORG, FARM, group, name, startedOn, SUPERVISOR);
    }

    private void honey(String quantity, String uom) {
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, product, quantity, uom, animal_id,"
                        + " observed_at, recorded_by) select gen_random_uuid(), f.id, ?, 'output', 'honey', ?, ?, ?,"
                        + " (?::date + time '12:00') at time zone f.timezone, ?::uuid from farms f where f.id = ?",
                herd, new BigDecimal(quantity), uom, hive, DAY, SUPERVISOR, FARM);
    }

    private MockHttpServletResponse event(String product, UUID animal) throws Exception {
        String body = ("{\"id\":\"%s\",\"type\":\"output\",\"product\":\"%s\",\"quantity\":0.4,\"uom\":\"kg\","
                + "\"observedAt\":\"%sT05:00:00Z\",\"animalId\":\"%s\"}")
                .formatted(UUID.randomUUID(), product, DAY, animal);
        return mvc.perform(MockMvcRequestBuilders.post("/api/v1/farms/" + FARM + "/animal-groups/" + herd + "/events")
                .with(jwt().jwt(j -> j.subject(SUPERVISOR))).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse();
    }

    private int heads() {
        return jdbc.queryForObject("select g.initial_head + coalesce((select sum(livestock_head_delta(e))"
                + " from livestock_events e where e.group_id = g.id), 0) from animal_groups g where g.id = ?",
                Integer.class, herd);
    }

    private Map<String, Object> row() throws Exception {
        return rowOf(read(""));
    }

    private Map<String, Object> rowOf(String json) {
        return JsonPath.<List<Map<String, Object>>>read(json, "$.colonies[?(@.id == '" + hive + "')]").get(0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> lastInspection() throws Exception {
        return (Map<String, Object>) row().get("lastInspection");
    }

    private static String splitBody(String newTag, LocalDate on) {
        return "{\"newTag\":\"%s\",\"splitOn\":\"%s\"}".formatted(newTag, on);
    }

    private MockHttpServletResponse split(UUID colony, String newTag, LocalDate on, String key) throws Exception {
        return send(colony + "/split", splitBody(newTag, on), key, SUPERVISOR);
    }

    private MockHttpServletResponse inspect(String body, String key) throws Exception {
        return send(hive + "/inspections", body, key, SUPERVISOR);
    }

    private MockHttpServletResponse send(String path, String body, String key, String user) throws Exception {
        var request = MockMvcRequestBuilders.post(BASE + "/" + path).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse list(String query) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get(BASE + query).with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andReturn().getResponse();
    }

    private String read(String query) throws Exception {
        var r = list(query);
        assertThat(r.getStatus()).isEqualTo(200);
        return r.getContentAsString();
    }
}
