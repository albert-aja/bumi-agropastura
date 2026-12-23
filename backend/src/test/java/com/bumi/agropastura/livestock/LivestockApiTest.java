package com.bumi.agropastura.livestock;

import com.jayway.jsonpath.JsonPath;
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

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Livestock (D3). Each request shares the test transaction, so a refused change is only rolled back
 * at the end of the test: every test therefore makes its refused call last, or refuses before writing.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class LivestockApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/livestock";
    static final String INV = "/api/v1/farms/" + FARM + "/inventory";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String BLOCK = "d0000000-0000-0000-0000-000000000001";
    static final String OTHER_FARM_BLOCK = "d0000000-0000-0000-0000-000000000003";
    static final LocalDate TODAY = LocalDate.now();

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void enableModules() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('livestock', 'inventory')", ORG);
    }

    // ------------------------------------------------------------------ helpers

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    ResultActions read(String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    String idOf(ResultActions r) throws Exception {
        r.andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    String group(String species) throws Exception {
        return idOf(send(SUPERVISOR, BASE + "/groups", "{'code':'G-" + suffix() + "','name':'Pen','species':'"
                + species + "','purpose':'meat'}"));
    }

    ResultActions headEvent(String user, String group, String type, int heads, LocalDate on) throws Exception {
        return send(user, BASE + "/head-events", "{'groupId':'" + group + "','eventType':'" + type
                + "','heads':" + heads + ",'eventDate':'" + on + "','reason':'r'}");
    }

    String animal(String group, String sex) throws Exception {
        return idOf(send(SUPERVISOR, BASE + "/animals", "{'groupId':'" + group + "','tag':'T-" + suffix()
                + "','sex':'" + sex + "'}"));
    }

    void expectHeads(String group, int heads) throws Exception {
        read(BASE + "/groups").andExpect(jsonPath("$[?(@.id == '" + group + "')].headCount").value(heads));
    }

    // ------------------------------------------------------------------ tests

    @Test
    void movementKeepsTotalHeads() throws Exception {
        String a = group("cattle");
        String b = group("cattle");
        idOf(headEvent(SUPERVISOR, a, "opening", 10, TODAY.minusDays(5)));

        idOf(send(OPERATOR, BASE + "/movements", "{'fromGroupId':'" + a + "','toGroupId':'" + b
                + "','heads':4,'eventDate':'" + TODAY + "'}"));

        expectHeads(a, 6);
        expectHeads(b, 4);
    }

    @Test
    void headCountCannotGoNegativeOnAnyDate() throws Exception {
        String a = group("goat");
        idOf(headEvent(SUPERVISOR, a, "purchase", 5, TODAY.minusDays(2)));
        // five now, but none on that earlier day
        headEvent(OPERATOR, a, "death", 1, TODAY.minusDays(10)).andExpect(status().isConflict());
    }

    @Test
    void operatorCannotSell() throws Exception {
        String a = group("goat");
        idOf(headEvent(SUPERVISOR, a, "opening", 5, TODAY));
        headEvent(OPERATOR, a, "sale", 1, TODAY).andExpect(status().isForbidden());
    }

    @Test
    void registryCannotExceedHeadCount() throws Exception {
        String a = group("cattle");
        idOf(headEvent(SUPERVISOR, a, "opening", 1, TODAY));
        animal(a, "female");
        send(SUPERVISOR, BASE + "/animals", "{'groupId':'" + a + "','tag':'X-" + suffix() + "','sex':'male'}")
                .andExpect(status().isConflict());
    }

    @Test
    void birthAddsHeadsAndRecordsLineage() throws Exception {
        String a = group("cattle");
        idOf(headEvent(SUPERVISOR, a, "opening", 1, TODAY.minusDays(300)));
        String dam = animal(a, "female");
        idOf(send(SUPERVISOR, BASE + "/matings", "{'damId':'" + dam + "','bredOn':'" + TODAY.minusDays(283)
                + "','method':'ai'}"));
        read(BASE + "/matings").andExpect(jsonPath("$[0].expectedDueOn").value(TODAY.toString()));

        String calf = "C-" + suffix();
        idOf(send(OPERATOR, BASE + "/births", "{'damId':'" + dam + "','bornOn':'" + TODAY
                + "','liveBorn':1,'offspring':[{'tag':'" + calf + "','sex':'male'}]}"));

        expectHeads(a, 2);
        read(BASE + "/animals?groupId=" + a)
                .andExpect(jsonPath("$[?(@.tag == '" + calf + "')].damId").value(dam));
    }

    @Test
    void deadAnimalLeavesRegistryAndCount() throws Exception {
        String a = group("sheep");
        idOf(headEvent(SUPERVISOR, a, "opening", 2, TODAY));
        String ewe = animal(a, "female");

        idOf(send(OPERATOR, BASE + "/head-events", "{'groupId':'" + a + "','animalId':'" + ewe
                + "','eventType':'death','heads':1,'eventDate':'" + TODAY + "'}"));

        expectHeads(a, 1);
        read(BASE + "/animals?groupId=" + a).andExpect(jsonPath("$[0].status").value("dead"));
    }

    @Test
    void retriedRequestIsAppliedOnce() throws Exception {
        String a = group("pig");
        String body = "{'groupId':'" + a + "','eventType':'purchase','heads':3,'eventDate':'" + TODAY + "'}";
        String key = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(BASE + "/head-events").with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                            .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                            .content(body.replace('\'', '"')))
                    .andExpect(status().isCreated());
        }
        expectHeads(a, 3);
    }

    @Test
    void feedingDrawsStockAndGivesFcr() throws Exception {
        String warehouse = idOf(send(SUPERVISOR, INV + "/warehouses", "{'code':'W-" + suffix() + "','name':'Feed'}"));
        String bin = idOf(send(SUPERVISOR, INV + "/bins", "{'warehouseId':'" + warehouse + "','code':'A'}"));
        String feed = idOf(send(SUPERVISOR, INV + "/items", "{'code':'F-" + suffix()
                + "','name':'Concentrate','category':'feed','uomCode':'t'}"));
        idOf(send(SUPERVISOR, INV + "/receipts", "{'itemId':'" + feed + "','binId':'" + bin
                + "','lotCode':'L1','quantity':2}"));
        String a = group("cattle");
        idOf(headEvent(SUPERVISOR, a, "opening", 10, TODAY.minusDays(30)));
        weigh(a, TODAY.minusDays(20), 10, 2000);

        idOf(send(OPERATOR, BASE + "/feedings", "{'groupId':'" + a + "','itemId':'" + feed
                + "','quantity':0.9,'fedOn':'" + TODAY.minusDays(1) + "'}"));
        weigh(a, TODAY, 10, 2150);

        read(BASE + "/groups/" + a + "/performance")
                .andExpect(jsonPath("$.adgKg").value(0.75))
                .andExpect(jsonPath("$.feedKg").value(900.0))
                .andExpect(jsonPath("$.fcr").value(6.0));
        read(INV + "/items/" + feed + "/lots").andExpect(jsonPath("$[0].onHand").value(1.1));

        send(OPERATOR, BASE + "/feedings", "{'groupId':'" + a + "','itemId':'" + feed
                + "','quantity':5,'fedOn':'" + TODAY + "'}").andExpect(status().isConflict());
    }

    void weigh(String group, LocalDate on, int heads, int totalKg) throws Exception {
        idOf(send(OPERATOR, BASE + "/weighings", "{'groupId':'" + group + "','weighedOn':'" + on
                + "','headCount':" + heads + ",'totalWeightKg':" + totalKg + "}"));
    }

    @Test
    void paddockHoldsOneStayAtATime() throws Exception {
        String a = group("cattle");
        send(OPERATOR, BASE + "/grazing", "{'groupId':'" + a + "','blockId':'" + OTHER_FARM_BLOCK
                + "','enteredOn':'" + TODAY + "'}").andExpect(status().isForbidden());
        String stay = idOf(send(OPERATOR, BASE + "/grazing", "{'groupId':'" + a + "','blockId':'" + BLOCK
                + "','enteredOn':'" + TODAY + "'}"));
        send(OPERATOR, BASE + "/grazing", "{'groupId':'" + a + "','blockId':'" + BLOCK
                + "','enteredOn':'" + TODAY + "'}").andExpect(status().isConflict());
        send(OPERATOR, BASE + "/grazing/" + stay + "/exit", "{'exitedOn':'" + TODAY + "'}")
                .andExpect(status().isOk());
    }

    @Test
    void aquacultureIsOffByDefault() throws Exception {
        send(SUPERVISOR, BASE + "/groups", "{'code':'P-" + suffix() + "','name':'Pond','species':'fish',"
                + "'purpose':'meat'}").andExpect(status().isForbidden());
    }
}
