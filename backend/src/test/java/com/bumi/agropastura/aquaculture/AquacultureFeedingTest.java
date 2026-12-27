package com.bumi.agropastura.aquaculture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
class AquacultureFeedingTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String OWNER = "b0000000-0000-0000-0000-000000000001";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Jakarta"));
    static final LocalDate START = TODAY.minusDays(10);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID warehouseId;
    UUID binId;
    UUID feedItemId;
    UUID otherItemId;

    @BeforeEach
    void setup() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('aquaculture', 'inventory')", ORG);

        warehouseId = jdbc.queryForObject(
                "insert into inv_warehouses (organization_id, farm_id, code, name, created_by)"
                        + " values (?::uuid, ?::uuid, ?, 'Aqua WH', ?::uuid) returning id",
                UUID.class, ORG, FARM, "AWH-" + shortId(), OWNER);
        binId = jdbc.queryForObject(
                "insert into inv_bins (warehouse_id, farm_id, code, created_by)"
                        + " values (?, ?::uuid, ?, ?::uuid) returning id",
                UUID.class, warehouseId, FARM, "AB-" + shortId(), OWNER);
        feedItemId = jdbc.queryForObject(
                "insert into inv_items (organization_id, code, name, category, uom_code, created_by)"
                        + " values (?::uuid, ?, 'Fish Pellet', 'feed', 'kg', ?::uuid) returning id",
                UUID.class, ORG, "AFD-" + shortId(), OWNER);
        otherItemId = jdbc.queryForObject(
                "insert into inv_items (organization_id, code, name, category, uom_code, created_by)"
                        + " values (?::uuid, ?, 'Disinfectant', 'veterinary', 'L', ?::uuid) returning id",
                UUID.class, ORG, "AVT-" + shortId(), OWNER);
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 6);
    }

    private UUID receiveStock(UUID itemId, String qty, boolean hold) {
        UUID lotId = jdbc.queryForObject(
                "insert into inv_lots (organization_id, farm_id, item_id, lot_code, expires_on, created_by)"
                        + " values (?::uuid, ?::uuid, ?, ?, ?, ?::uuid) returning id",
                UUID.class, ORG, FARM, itemId, "LOT-" + shortId(), TODAY.plusMonths(6), OWNER);
        if (hold) {
            jdbc.update(
                    "insert into inv_lot_hold_events (farm_id, lot_id, action, reason, recorded_by)"
                            + " values (?::uuid, ?, 'hold', 'lab pending', ?::uuid)",
                    FARM, lotId, OWNER);
        }
        return jdbc.queryForObject(
                "insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity,"
                        + " reference_type, unit_cost_idr, total_cost_idr, recorded_by)"
                        + " values (?::uuid, ?, ?, ?, 'receipt', ?::numeric, 'manual', 9000, 90000, ?::uuid)"
                        + " returning id",
                UUID.class, FARM, itemId, lotId, binId, qty, OWNER);
    }

    private BigDecimal onHand(UUID itemId) {
        return jdbc.queryForObject(
                "select coalesce(sum(quantity), 0) from inv_ledger where farm_id = ?::uuid and item_id = ?",
                BigDecimal.class, FARM, itemId);
    }

    private String createActiveCohort(String profileCode) throws Exception {
        String unitId = JsonPath.read(mvc.perform(post(BASE + "/water-units")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"P-" + shortId() + "\",\"name\":\"Pond\","
                                + "\"unitType\":\"earthen_pond\",\"waterType\":\"freshwater\",\"volumeM3\":100}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");

        String versionId = jdbc.queryForObject(
                "select v.id::text from aqua_profile_versions v"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where p.code = ? and p.organization_id is null"
                        + " order by v.version_no desc limit 1",
                String.class, profileCode);

        return JsonPath.read(mvc.perform(post(BASE + "/cohorts")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"C-" + shortId() + "\",\"waterUnitId\":\"" + unitId
                                + "\",\"profileVersionId\":\"" + versionId + "\",\"status\":\"active\","
                                + "\"startDate\":\"" + START + "\",\"initialCount\":1000}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions postEvent(String user, String cohortId, String key, String body) throws Exception {
        return mvc.perform(post(BASE + "/cohorts/" + cohortId + "/events")
                .with(jwt().jwt(j -> j.subject(user)))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String feedingBody(String weightKg, UUID itemId, String correctsEventId) {
        String item = itemId == null ? "" : ",\"itemId\":\"" + itemId + "\"";
        String corrects = correctsEventId == null ? "" : ",\"correctsEventId\":\"" + correctsEventId + "\"";
        return "{\"eventAt\":\"" + OffsetDateTime.now().minusMinutes(5)
                + "\",\"eventType\":\"feeding\",\"weightKg\":" + weightKg + item + corrects + "}";
    }

    @Test
    void fullStock_postsAndLinks() throws Exception {
        receiveStock(feedItemId, "25", false);
        String cohortId = createActiveCohort("CATFISH");

        String resp = postEvent(OPERATOR, cohortId, "k-full", feedingBody("10", feedItemId, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("posted"))
                .andExpect(jsonPath("$.requestedKg").value(10))
                .andExpect(jsonPath("$.issuedKg").value(10))
                .andReturn().getResponse().getContentAsString();
        String eventId = JsonPath.read(resp, "$.id");

        assertEquals(0, new BigDecimal("15").compareTo(onHand(feedItemId)));
        Integer links = jdbc.queryForObject(
                "select count(*) from aqua_feeding_ledger_links where event_id = ?::uuid",
                Integer.class, eventId);
        assertEquals(1, links);
    }

    @Test
    void shortStock_savesFeeding() throws Exception {
        receiveStock(feedItemId, "4", false);
        String cohortId = createActiveCohort("CATFISH");

        postEvent(OPERATOR, cohortId, "k-short", feedingBody("10", feedItemId, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("short"))
                .andExpect(jsonPath("$.requestedKg").value(10))
                .andExpect(jsonPath("$.issuedKg").value(4));

        assertEquals(0, BigDecimal.ZERO.compareTo(onHand(feedItemId)));
    }

    @Test
    void withoutItem_isUnlinked() throws Exception {
        String cohortId = createActiveCohort("CATFISH");

        postEvent(OPERATOR, cohortId, "k-nolink", feedingBody("10", null, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("unlinked"))
                .andExpect(jsonPath("$.requestedKg").value(10))
                .andExpect(jsonPath("$.issuedKg").value(0));
    }

    @Test
    void inventoryOff_savesFeeding() throws Exception {
        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key = 'inventory'", ORG);
        String cohortId = createActiveCohort("CATFISH");

        postEvent(OPERATOR, cohortId, "k-off", feedingBody("10", feedItemId, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("inventory_off"))
                .andExpect(jsonPath("$.issuedKg").value(0));
    }

    @Test
    void sameKeyTwice_drawsOnce() throws Exception {
        receiveStock(feedItemId, "25", false);
        String cohortId = createActiveCohort("CATFISH");
        String body = feedingBody("10", feedItemId, null);

        postEvent(OPERATOR, cohortId, "k-dup", body).andExpect(status().isCreated());
        postEvent(OPERATOR, cohortId, "k-dup", body).andExpect(status().isCreated());

        assertEquals(0, new BigDecimal("15").compareTo(onHand(feedItemId)));
    }

    @Test
    void heldLot_isNotDrawn() throws Exception {
        receiveStock(feedItemId, "20", true);
        String cohortId = createActiveCohort("CATFISH");

        postEvent(OPERATOR, cohortId, "k-held", feedingBody("10", feedItemId, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("short"))
                .andExpect(jsonPath("$.issuedKg").value(0));

        assertEquals(0, new BigDecimal("20").compareTo(onHand(feedItemId)));
    }

    @Test
    void correction_drawsNothing() throws Exception {
        receiveStock(feedItemId, "100", false);
        String cohortId = createActiveCohort("CATFISH");

        String origId = JsonPath.read(postEvent(OPERATOR, cohortId, "k-orig", feedingBody("50", feedItemId, null))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        assertEquals(0, new BigDecimal("50").compareTo(onHand(feedItemId)));

        postEvent(OPERATOR, cohortId, "k-corr", feedingBody("5", feedItemId, origId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("unlinked"))
                .andExpect(jsonPath("$.requestedKg").value(5))
                .andExpect(jsonPath("$.issuedKg").value(0));

        // Review Focus #4: stock must NOT be drawn twice or returned automatically.
        assertEquals(0, new BigDecimal("50").compareTo(onHand(feedItemId)));

        mvc.perform(get(BASE + "/feedings/unsettled")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedings[0].stockStatus").value("unlinked"))
                .andExpect(jsonPath("$.feedings[0].priorLedgerLines.length()").value(1));
    }

    @Test
    void correctionCanLinkLinesOfOldEvent() throws Exception {
        receiveStock(feedItemId, "100", false);
        String cohortId = createActiveCohort("CATFISH");

        String origId = JsonPath.read(postEvent(OPERATOR, cohortId, "k-orig2", feedingBody("50", feedItemId, null))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        String corrId = JsonPath.read(postEvent(OPERATOR, cohortId, "k-corr2", feedingBody("5", feedItemId, origId))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");

        String oldLedgerId = jdbc.queryForObject(
                "select inv_ledger_id::text from aqua_feeding_ledger_links where event_id = ?::uuid limit 1",
                String.class, origId);

        mvc.perform(post(BASE + "/feedings/" + corrId + "/settle")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .header("Idempotency-Key", "k-settle-link")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"link_existing\",\"ledgerIds\":[\"" + oldLedgerId + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockStatus").value("settled"))
                .andExpect(jsonPath("$.issuedKg").value(50));

        // Ledger link row is NOT duplicated; stock is NOT drawn twice.
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from aqua_feeding_ledger_links where inv_ledger_id = ?::uuid",
                Integer.class, oldLedgerId));
        assertEquals(0, new BigDecimal("50").compareTo(onHand(feedItemId)));
    }

    @Test
    void itemOnMortality_isBadRequest() throws Exception {
        String cohortId = createActiveCohort("CATFISH");

        postEvent(OPERATOR, cohortId, "k-mort",
                "{\"eventAt\":\"" + OffsetDateTime.now().minusMinutes(5)
                        + "\",\"eventType\":\"mortality\",\"countQty\":2,\"itemId\":\"" + feedItemId + "\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void nonFeedItem_isBadRequest() throws Exception {
        String cohortId = createActiveCohort("CATFISH");

        postEvent(OPERATOR, cohortId, "k-nonfeed", feedingBody("5", otherItemId, null))
                .andExpect(status().isBadRequest());
    }

    @Test
    void musselFeeding_isStillRefused() throws Exception {
        receiveStock(feedItemId, "20", false);
        String cohortId = createActiveCohort("GREEN_MUSSEL");

        postEvent(OPERATOR, cohortId, "k-mussel", feedingBody("5", feedItemId, null))
                .andExpect(status().isBadRequest());
        assertEquals(0, new BigDecimal("20").compareTo(onHand(feedItemId)));
    }

    @Test
    void operatorCannotSettle() throws Exception {
        String cohortId = createActiveCohort("CATFISH");
        String eventId = JsonPath.read(postEvent(OPERATOR, cohortId, "k-op-feed", feedingBody("5", null, null))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");

        mvc.perform(post(BASE + "/feedings/" + eventId + "/settle")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", "k-op-settle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"no_stock\",\"reason\":\"test\"}"))
                .andExpect(status().isForbidden());
    }
}

