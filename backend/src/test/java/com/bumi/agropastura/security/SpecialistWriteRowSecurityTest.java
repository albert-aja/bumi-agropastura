package com.bumi.agropastura.security;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** With database row security on, everything the API lets a vet or agronomist record must actually be saved. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.security.db-rls-role=bumi_api",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class SpecialistWriteRowSecurityTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");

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
    private final String now = OffsetDateTime.now().minusHours(1).toString();
    private final List<String> failures = new ArrayList<>();
    private String user;

    @BeforeEach
    void modules() {
        for (String module : new String[]{"livestock", "crop_plantation", "health_biosecurity",
                "horticulture_hydroponics", "inventory", "field_ops"}) {
            jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, ?, true)"
                    + " on conflict (organization_id, module_key) do update set enabled = true", ORG, module);
        }
    }

    /** Stock on hand, received the normal way by a manager, so a write has something to deduct. */
    private String stocked(String category) throws Exception {
        String specialist = user;
        user = member("manager", "{inventory,crop,livestock}");
        String warehouse = JsonPath.read(send("POST", "/inventory/warehouses",
                "{'code':'W-%s-%s','name':'W'}", tag, category), "$.id");
        String bin = JsonPath.read(send("POST", "/inventory/bins",
                "{'warehouseId':'%s','code':'A1'}", warehouse), "$.id");
        String item = JsonPath.read(send("POST", "/inventory/items",
                "{'code':'I-%s-%s','name':'Item','category':'%s','uomCode':'L'}", tag, category, category), "$.id");
        send("POST", "/inventory/receipts", "{'itemId':'%s','binId':'%s','lotCode':'L1','quantity':50}", item, bin);
        user = specialist;
        return item;
    }

    @Test
    void aVetCanRecordWhatTheApiAllows() throws Exception {
        user = member("vet", "{livestock}");
        UUID pen = one("select id from livestock_pens where farm_id = ? limit 1");
        UUID herd = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head)"
                + " values (?, ?, 'Vet herd', 'goat', ?, 5) returning id", UUID.class, FARM, "SV-" + tag, pen);
        UUID dam = jdbc.queryForObject("insert into lvs_animals (organization_id, farm_id, group_id, tag, sex,"
                + " created_by) values (?, ?, ?, ?, 'female', ?::uuid) returning id", UUID.class,
                ORG, FARM, herd, "DAM-" + tag, user);
        UUID mating = jdbc.queryForObject("insert into lvs_matings (farm_id, dam_id, bred_on, method,"
                        + " expected_due_on, recorded_by) values (?, ?, ?, 'natural', ?, ?::uuid) returning id",
                UUID.class, FARM, dam, today.minusDays(60), today.plusDays(90), user);

        String medicine = stocked("veterinary");
        send("POST", "/health/vet-visits", "{'id':'%s','groupId':'%s','observedAt':'%s','vetName':'drh. T',"
                + "'reason':'check','followUpDate':'%s'}", UUID.randomUUID(), herd, now, today.plusDays(1));
        String visit = jdbc.queryForList("select id::text from vet_visits where group_id = ?", String.class, herd)
                .stream().findFirst().orElse(null);
        if (visit != null) {
            send("POST", "/health/vet-follow-ups/" + visit + "/complete", "{'id':'%s','note':'done'}",
                    UUID.randomUUID());
        }
        String careCase = send("POST", "/health/care-cases", "{'animalId':'%s','conditionName':'Lame',"
                + "'severity':'mild','careInstructions':'Rest'}", dam);
        if (careCase != null) {
            send("POST", "/health/care-cases/" + JsonPath.read(careCase, "$.id") + "/events",
                    "{'status':'recovering','note':'better'}");
        }
        send("POST", "/livestock/pregnancy-checks",
                "{'matingId':'%s','checkedOn':'%s','result':'pregnant','method':'ultrasound'}", mating, today);
        send("POST", "/livestock/parasite-control/schedules",
                "{'id':'%s','groupId':'%s','enabled':true,'intervalDays':90,'dueSoonDays':7}", UUID.randomUUID(), herd);
        String given = send("POST", "/livestock/vaccinations", "{'id':'%s','groupId':'%s','disease':'PMK',"
                + "'dose':'first','vaccine':'V','givenAt':'%s','animalIds':['%s'],'invItemId':'%s'}",
                UUID.randomUUID(), herd, now, dam, medicine);
        if (given != null) {
            send("POST", "/livestock/vaccinations/" + JsonPath.read(given, "$.id") + "/void", "{'reason':'wrong'}");
        }
        send("POST", "/livestock/vaccinations/postpone",
                "{'disease':'PMK','groupId':'%s','untilOn':'%s','reason':'sick'}", herd, today.plusDays(7));
        send("POST", "/livestock/vaccine-schedules", "{'disease':'PMK','active':true,'species':['goat'],"
                + "'firstAgeDays':90,'firstAgeDamDays':120,'repeatDays':180,'withdrawalDays':0,'vetName':'drh. T','confirmedOn':'%s','validFrom':'%s'}", today, today);

        assertThat(failures).as(String.join("\n", failures)).isEmpty();
        assertThat(issued(medicine)).as("doses taken from stock").isEqualTo(1);
    }

    @Test
    void anAgronomistCanRecordWhatTheApiAllows() throws Exception {
        user = member("agronomist", "{crop,water,sensors}");
        UUID zone = one("select z.id from zones z join batches b on b.zone_id = z.id where z.farm_id = ?"
                + " and b.status = 'active' order by z.id limit 1");

        String spray = stocked("crop_protection");
        send("POST", "/crop-observations", "{'id':'%s','zoneId':'%s','ph':6.5,'observedAt':'%s'}",
                UUID.randomUUID(), zone, now);
        send("POST", "/zones/" + zone + "/treatments",
                "{'productName':'Neem','appliedAt':'%s','phiDays':3,'inventoryItemId':'%s',"
                + "'quantityUsed':2,'uomCode':'L','deductStock':true}", now, spray);
        send("POST", "/soil-tests", "{'zoneId':'%s','sampleDate':'%s','availableN':20,'source':'manual',"
                + "'quality':'measured','inputUnit':'kg_ha','pkBasis':'elemental'}", zone, today);
        send("POST", "/health/scouting", "{'id':'%s','zoneId':'%s','scoutedAt':'%s','category':'pest',"
                + "'agentName':'aphid','severity':'low'}", UUID.randomUUID(), zone, now);
        send("POST", "/horticulture/media", "{'code':'M-%s','name':'Coco','mediumKind':'coco_coir'}", tag);
        String cycle = send("POST", "/horticulture/cycles", "{'zoneId':'%s','cycleCode':'C-%s','cropName':'Lettuce',"
                + "'systemKind':'nft','sownOn':'%s'}", zone, tag, today.minusDays(10));
        if (cycle != null) {
            String id = JsonPath.read(cycle, "$.id");
            send("PATCH", "/horticulture/cycles/" + id, "{'notes':'ok'}");
            send("POST", "/horticulture/cycles/" + id + "/solution-advice/run", "{}");
        }
        send("POST", "/horticulture/readings", "{'zoneId':'%s','observedAt':'%s','ph':6.1}", zone, now);

        assertThat(failures).as(String.join("\n", failures)).isEmpty();
        assertThat(issued(spray)).as("litres taken from stock").isEqualTo(2);
    }

    private int issued(String item) {
        return jdbc.queryForObject("select coalesce(-sum(quantity), 0)::int from inv_ledger"
                + " where item_id = ?::uuid and movement_type = 'issue'", Integer.class, item);
    }

    /** The response body, or null after noting why the write failed. */
    private String send(String method, String path, String body, Object... args) throws Exception {
        MockHttpServletResponse r = mvc.perform(request(HttpMethod.valueOf(method), "/api/v1/farms/" + FARM + path)
                .with(jwt().jwt(j -> j.subject(user)))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted(args).replace('\'', '"'))).andReturn().getResponse();
        if (r.getStatus() / 100 == 2) return r.getContentAsString();
        String why = r.getContentAsString();
        failures.add(method + " " + path + " -> " + r.getStatus() + " "
                + (why.length() > 200 ? why.substring(0, 200) : why));
        return null;
    }

    private UUID one(String sql) {
        return jdbc.queryForObject(sql, UUID.class, FARM);
    }

    private String member(String role, String scopes) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", id);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                + " values (?, ?, 'field_operator')", ORG, id);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, ?, ?::text[])",
                FARM, id, role, scopes);
        return id.toString();
    }
}
