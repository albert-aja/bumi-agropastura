package com.bumi.agropastura.livestock;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

    static final String FARM_API = "/api/v1/farms/" + FARM;

    String group(String species, int head) throws Exception {
        String pen = idOf(send(SUPERVISOR, FARM_API + "/pens", "{'code':'P-" + suffix()
                + "','name':'Barn','quarantine':false}"));
        return idOf(send(SUPERVISOR, FARM_API + "/animal-groups", "{'code':'G-" + suffix() + "','name':'Herd',"
                + "'species':'" + species + "','penId':'" + pen + "','initialHead':" + head + "}"));
    }

    /** The event call the mobile app uses. */
    ResultActions fieldEvent(String group, String type, String rest) throws Exception {
        return send(OPERATOR, FARM_API + "/animal-groups/" + group + "/events", "{'id':'" + UUID.randomUUID()
                + "','type':'" + type + "','observedAt':'" + java.time.OffsetDateTime.now() + "'," + rest + "}");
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
        read(FARM_API + "/animal-groups").andExpect(jsonPath("$[?(@.id == '" + group + "')].headCount").value(heads));
    }

    ResultActions placement(String user, String group, LocalDate on) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch(BASE + "/groups/" + group + "/placement").with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(("{'placedOn':'" + on + "','placedAgeDays':3}").replace('\'', '"')));
    }

    @Test
    void storedPlacementAge_isReadBack() throws Exception {
        String flock = group("poultry", 50);
        placement(SUPERVISOR, flock, TODAY).andExpect(status().isOk());

        read(FARM_API + "/animal-groups")
                .andExpect(jsonPath("$[?(@.id == '" + flock + "')].placedAgeDays").value(3));
    }

    @Test
    void clearingThePlacementDate_alsoClearsThePlacementAge() throws Exception {
        String flock = group("poultry", 50);
        placement(SUPERVISOR, flock, TODAY).andExpect(status().isOk());

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch(FARM_API + "/animal-groups/" + flock + "/dates").with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch(FARM_API + "/animal-groups/" + flock + "/dates").with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"placedOn\":\"" + TODAY + "\"}"))
                .andExpect(status().isOk());

        read(FARM_API + "/animal-groups")
                .andExpect(jsonPath("$[?(@.id == '" + flock + "')].placedAgeDays").value(0));
    }

    @Test
    void futurePlacement_is400() throws Exception {
        placement(SUPERVISOR, group("poultry", 50), TODAY.plusDays(2)).andExpect(status().isBadRequest());
    }

    @Test
    void fieldOperator_is403() throws Exception {
        placement(OPERATOR, group("poultry", 50), TODAY).andExpect(status().isForbidden());
    }

    @Test
    void livestockReadsRequireLivestockScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        read(FARM_API + "/livestock/animals").andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['livestock'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        read(FARM_API + "/livestock/animals").andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ tests

    @Test
    void qurbanProjectsFromIndividualWeighingAndReleasesCancelledReservation() throws Exception {
        LocalDate target = TODAY.plusDays(10);
        String group = group("goat", 2);
        String eligible = idOf(send(SUPERVISOR, BASE + "/animals", "{'groupId':'" + group
                + "','tag':'T-" + suffix() + "','sex':'male','birthDate':'" + target.minusMonths(12) + "'}"));
        String unknownAge = animal(group, "female");
        idOf(send(OPERATOR, BASE + "/weighings", "{'groupId':'" + group + "','animalId':'" + eligible
                + "','weighedOn':'" + TODAY.minusDays(10) + "','headCount':1,'totalWeightKg':20}"));
        idOf(send(OPERATOR, BASE + "/weighings", "{'groupId':'" + group + "','weighedOn':'"
                + TODAY.minusDays(1) + "','headCount':2,'totalWeightKg':200}"));

        String qurban = BASE + "/qurban";
        String plan = idOf(send(SUPERVISOR, qurban + "/plans", "{'name':'Idul Adha','targetDate':'" + target
                + "','species':'goat','minAgeMonths':12,'minWeightKg':22,'adgKgDay':0.1}"));
        String fit = "$[0].candidates[?(@.animalId == '" + eligible + "')]";
        String unknown = "$[0].candidates[?(@.animalId == '" + unknownAge + "')]";
        read(qurban + "/plans")
                .andExpect(jsonPath(fit + ".fit").value(true))
                .andExpect(jsonPath(fit + ".projectedWeightKg").value(22.0))
                .andExpect(jsonPath(unknown + ".fit").value(false));

        String reservationBody = "{'planId':'" + plan + "','animalId':'" + eligible + "','buyerName':'Buyer'}";
        String reservation = idOf(send(SUPERVISOR, qurban + "/reservations", reservationBody));
        read(qurban + "/plans").andExpect(jsonPath(fit + ".reservationId").value(reservation));
        send(SUPERVISOR, qurban + "/reservations/" + reservation + "/cancel", "{}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("cancelled"));
        String replacement = idOf(send(SUPERVISOR, qurban + "/reservations", reservationBody));
        read(qurban + "/plans").andExpect(jsonPath(fit + ".reservationId").value(replacement));
        send(SUPERVISOR, qurban + "/reservations", reservationBody).andExpect(status().isConflict());
    }

    @Test
    void qurbanRejectsReservationWithMissingIndividualData() throws Exception {
        String group = group("goat", 1);
        String animal = animal(group, "male");
        String qurban = BASE + "/qurban";
        String plan = idOf(send(SUPERVISOR, qurban + "/plans", "{'name':'Idul Adha','targetDate':'" + TODAY.plusDays(10)
                + "','species':'goat','minAgeMonths':0,'minWeightKg':22,'adgKgDay':0.1}"));
        String body = "{'planId':'" + plan + "','animalId':'" + animal + "','buyerName':'Buyer'}";
        send(OPERATOR, qurban + "/reservations", body).andExpect(status().isForbidden());
        send(SUPERVISOR, qurban + "/reservations", body).andExpect(status().isConflict());
    }

    @Test
    void movementKeepsTotalHeads() throws Exception {
        String a = group("cattle", 10);
        String b = group("cattle", 0);

        idOf(send(OPERATOR, BASE + "/movements", "{'fromGroupId':'" + a + "','toGroupId':'" + b
                + "','heads':4,'eventDate':'" + TODAY + "'}"));

        expectHeads(a, 6);
        expectHeads(b, 4);
    }

    @Test
    void headCountCannotGoNegativeOnAnyDate() throws Exception {
        String a = group("goat", 0);
        idOf(headEvent(SUPERVISOR, a, "purchase", 5, TODAY.minusDays(2)));
        // five now, but none on that earlier day
        headEvent(OPERATOR, a, "death", 1, TODAY.minusDays(10)).andExpect(status().isConflict());
    }

    @Test
    void operatorCannotSell() throws Exception {
        String a = group("goat", 5);
        headEvent(OPERATOR, a, "sale", 1, TODAY).andExpect(status().isForbidden());
    }

    @Test
    void registryCannotExceedHeadCount() throws Exception {
        String a = group("cattle", 1);
        animal(a, "female");
        send(SUPERVISOR, BASE + "/animals", "{'groupId':'" + a + "','tag':'X-" + suffix() + "','sex':'male'}")
                .andExpect(status().isConflict());
    }

    @Test
    void birthAddsHeadsAndRecordsLineage() throws Exception {
        String a = group("cattle", 1);
        String dam = animal(a, "female");
        idOf(send(SUPERVISOR, BASE + "/matings", "{'damId':'" + dam + "','bredOn':'" + TODAY.minusDays(283)
                + "','method':'ai'}"));
        // by dam: the dev seed has matings of its own on this farm
        read(BASE + "/matings")
                .andExpect(jsonPath("$[?(@.damId == '" + dam + "')].expectedDueOn").value(TODAY.toString()));

        String calf = "C-" + suffix();
        idOf(send(OPERATOR, BASE + "/births", "{'damId':'" + dam + "','bornOn':'" + TODAY
                + "','liveBorn':1,'offspring':[{'tag':'" + calf + "','sex':'male'}]}"));

        expectHeads(a, 2);
        read(BASE + "/animals?groupId=" + a)
                .andExpect(jsonPath("$[?(@.tag == '" + calf + "')].damId").value(dam));
    }

    private String mating(String dam, LocalDate bredOn) throws Exception {
        return idOf(send(SUPERVISOR, BASE + "/matings", "{'damId':'" + dam + "','bredOn':'" + bredOn
                + "','method':'ai'}"));
    }

    private static String check(String mating, LocalDate on) {
        return "{'matingId':'" + mating + "','checkedOn':'" + on + "','result':'pregnant','method':'palpation'}";
    }

    @Test
    void pregnancyCheckDatesAndRolesAreEnforced() throws Exception {
        String dam = animal(group("cattle", 1), "female");
        String mating = mating(dam, TODAY.minusDays(40));
        String url = BASE + "/pregnancy-checks";

        send(SUPERVISOR, url, check(mating, TODAY.minusDays(41))).andExpect(status().isBadRequest());
        send(SUPERVISOR, url, check(mating, TODAY.plusDays(2))).andExpect(status().isBadRequest());
        send(SUPERVISOR, url, check(UUID.randomUUID().toString(), TODAY)).andExpect(status().isForbidden());
        send(OPERATOR, url, check(mating, TODAY)).andExpect(status().isForbidden());
        send(SUPERVISOR, url, check(mating, TODAY)).andExpect(status().isCreated());
    }

    @Test
    void retriedPregnancyCheckStoresOneRow() throws Exception {
        String dam = animal(group("cattle", 1), "female");
        String mating = mating(dam, TODAY.minusDays(40));
        String key = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(BASE + "/pregnancy-checks").with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                            .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                            .content(check(mating, TODAY).replace('\'', '"')))
                    .andExpect(status().isCreated());
        }
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from lvs_pregnancy_checks where mating_id = ?::uuid", Integer.class, mating));
    }

    @Test
    void deadAnimalLeavesRegistryAndCount() throws Exception {
        String a = group("sheep", 2);
        String ewe = animal(a, "female");

        idOf(send(OPERATOR, BASE + "/head-events", "{'groupId':'" + a + "','animalId':'" + ewe
                + "','eventType':'death','heads':1,'eventDate':'" + TODAY + "'}"));

        expectHeads(a, 1);
        read(BASE + "/animals?groupId=" + a).andExpect(jsonPath("$[0].status").value("dead"));
    }

    @Test
    void retriedRequestIsAppliedOnce() throws Exception {
        jdbc.update("update farms set halal_designated = false, allow_porcine = true where id = ?::uuid", FARM);
        String a = group("pig", 0);
        String body = "{'groupId':'" + a + "','eventType':'purchase','heads':3,'eventDate':'" + TODAY + "'}";
        String key = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(BASE + "/head-events").with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                            .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                            .content(body.replace('\'', '"')))
                    .andExpect(status().isCreated());
        }
        expectHeads(a, 3);
        everyEventPublishedOnce(a);
    }

    private void everyEventPublishedOnce(String a) {
        assertEquals(0, jdbc.queryForObject("select count(*) from livestock_events e where e.farm_id = ?::uuid "
                + "and e.group_id = ?::uuid and (select count(*) from domain_events_outbox o where o.aggregate_id = e.id "
                + "and o.event_type = 'LIVESTOCK_EVENT_RECORDED') <> 1", Integer.class, FARM, a));
    }

    @Test
    void feedingDrawsStockAndGivesFcr() throws Exception {
        String warehouse = idOf(send(SUPERVISOR, INV + "/warehouses", "{'code':'W-" + suffix() + "','name':'Feed'}"));
        String bin = idOf(send(SUPERVISOR, INV + "/bins", "{'warehouseId':'" + warehouse + "','code':'A'}"));
        String feed = idOf(send(SUPERVISOR, INV + "/items", "{'code':'F-" + suffix()
                + "','name':'Concentrate','category':'feed','uomCode':'t'}"));
        // in the store before yesterday's feeding; the append-only ledger takes its time when the row is written
        jdbc.update("with l as (insert into inv_lots (organization_id, farm_id, item_id, lot_code, created_by)"
                + " select organization_id, id, ?::uuid, 'L1', ?::uuid from farms where id = ?::uuid"
                + " returning id, farm_id, item_id, created_by)"
                + " insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by,"
                + " created_at) select farm_id, item_id, id, ?::uuid, 'receipt', 2, created_by,"
                + " now() - interval '3 days' from l", feed, SUPERVISOR, FARM, bin);
        String a = group("cattle", 10);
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
                + "','quantity':5,'fedOn':'" + TODAY + "'}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("short"));
    }

    void weigh(String group, LocalDate on, int heads, int totalKg) throws Exception {
        idOf(send(OPERATOR, BASE + "/weighings", "{'groupId':'" + group + "','weighedOn':'" + on
                + "','headCount':" + heads + ",'totalWeightKg':" + totalKg + "}"));
    }

    @Test
    void paddockHoldsOneStayAtATime() throws Exception {
        String a = group("cattle", 0);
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
    void fishHerdIsRefused() throws Exception {
        String pen = idOf(send(SUPERVISOR, FARM_API + "/pens", "{'code':'P-" + suffix()
                + "','name':'Pond','quarantine':false}"));
        send(SUPERVISOR, FARM_API + "/animal-groups", "{'code':'F-" + suffix() + "','name':'Pond','species':'fish',"
                + "'penId':'" + pen + "','initialHead':0}").andExpect(status().isBadRequest());
    }

    @Test
    void fieldAndLivestockEventsShareOneHeadCount() throws Exception {
        String a = group("cattle", 10);
        fieldEvent(a, "mortality", "'head':2").andExpect(status().isCreated());
        idOf(headEvent(SUPERVISOR, a, "cull", 3, TODAY));
        expectHeads(a, 5);
        fieldEvent(a, "mortality", "'head':6").andExpect(status().isConflict());
        everyEventPublishedOnce(a);
    }

    @Test
    void fieldDeathCannotOrphanATaggedAnimal() throws Exception {
        String a = group("cattle", 1);
        animal(a, "female");
        fieldEvent(a, "mortality", "'head':1").andExpect(status().isConflict());
    }

    @Test
    void fieldDeathCannotBeDatedBeforeTheHeadsArrived() throws Exception {
        String a = group("cattle", 0);
        idOf(headEvent(SUPERVISOR, a, "purchase", 5, TODAY));
        send(OPERATOR, FARM_API + "/animal-groups/" + a + "/events", "{'id':'" + UUID.randomUUID()
                + "','type':'mortality','head':1,'observedAt':'" + java.time.OffsetDateTime.now().minusDays(3) + "'}")
                .andExpect(status().isConflict());
        expectHeads(a, 5);
    }

    @Test
    void withdrawalBlocksCull() throws Exception {
        String a = group("cattle", 5);
        fieldEvent(a, "treatment", "'item':'antibiotic','withdrawalDays':7").andExpect(status().isCreated());
        headEvent(SUPERVISOR, a, "cull", 1, TODAY).andExpect(status().isConflict());
    }

    @Test
    void backdatedSaleSeesTreatmentLaterThatDay() throws Exception {
        String a = group("cattle", 5);
        String evening = TODAY.minusDays(1).atTime(18, 0).atZone(java.time.ZoneId.of("Asia/Jakarta"))
                .toOffsetDateTime().toString();
        send(OPERATOR, FARM_API + "/animal-groups/" + a + "/events", "{'id':'" + UUID.randomUUID()
                + "','type':'treatment','item':'antibiotic','withdrawalDays':3,'observedAt':'" + evening + "'}")
                .andExpect(status().isCreated());
        headEvent(SUPERVISOR, a, "sale", 1, TODAY.minusDays(1)).andExpect(status().isConflict());
    }

    @Test
    void fieldReportCanNameTheTaggedAnimal() throws Exception {
        String a = group("cattle", 2);
        String cow = animal(a, "female");
        String bull = animal(a, "male");

        fieldEvent(a, "mortality", "'head':1,'animalId':'" + cow + "'").andExpect(status().isCreated());
        fieldEvent(a, "output", "'product':'live_animal','head':1,'animalId':'" + bull + "'")
                .andExpect(status().isConflict());

        expectHeads(a, 1);
        read(BASE + "/animals?groupId=" + a)
                .andExpect(jsonPath("$[?(@.id == '" + cow + "')].status").value("dead"))
                .andExpect(jsonPath("$[?(@.id == '" + bull + "')].status").value("active"));
        fieldEvent(a, "mortality", "'head':1,'animalId':'" + cow + "'").andExpect(status().isConflict());
    }

    @Test
    void namedAnimalIsOneHeadOfThatHerd() throws Exception {
        String a = group("cattle", 3);
        String b = group("cattle", 1);
        String other = animal(b, "female");
        fieldEvent(a, "mortality", "'head':2,'animalId':'" + other + "'").andExpect(status().isBadRequest());
        fieldEvent(a, "mortality", "'head':1,'animalId':'" + other + "'").andExpect(status().isConflict());
    }

    @Test
    void quarantineBlocksSale() throws Exception {
        String a = group("cattle", 5);
        send(SUPERVISOR, FARM_API + "/animal-groups/" + a + "/quarantine", "{'reason':'cough','at':'"
                + java.time.OffsetDateTime.now().minusHours(1) + "'}").andExpect(status().is2xxSuccessful());
        headEvent(SUPERVISOR, a, "sale", 1, TODAY).andExpect(status().isConflict());
    }

    @Test
    void withdrawalBlocksMovingHeadsAway() throws Exception {
        String a = group("cattle", 5);
        String b = group("cattle", 0);
        fieldEvent(a, "treatment", "'item':'antibiotic','withdrawalDays':7").andExpect(status().isCreated());
        send(OPERATOR, BASE + "/movements", "{'fromGroupId':'" + a + "','toGroupId':'" + b
                + "','heads':1,'eventDate':'" + TODAY + "'}").andExpect(status().isConflict());
    }
}
