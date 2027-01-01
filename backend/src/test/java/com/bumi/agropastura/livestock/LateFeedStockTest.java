package com.bumi.agropastura.livestock;

import com.bumi.agropastura.inventory.InventoryDtos.BinRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ItemRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.inventory.InventoryDtos.WarehouseRequest;
import com.bumi.agropastura.inventory.InventoryService;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A feeding entered late draws only what the store could have given on the feed day: lots that had arrived by then and
 * were not held then. Settling a short feeding stays a decision about today's stock.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class LateFeedStockTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryService inventory;
    @Autowired ObjectMapper json;

    UUID supervisor, operator, stranger, orgId, otherOrgId, farmId, otherFarmId, groupId, otherGroupId, binId, otherBinId, itemId, otherItemId;

    @BeforeEach
    void fixtures() {
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Feed API') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT Other Feed') returning id", UUID.class);
        for (UUID o : List.of(orgId, otherOrgId)) {
            jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'livestock', true) on conflict (organization_id, module_key) do update set enabled = true", o);
            jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'inventory', true) on conflict (organization_id, module_key) do update set enabled = true", o);
        }
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject("insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm F', 'UTC') returning id",
                UUID.class, orgId, "FF-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject("insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other F', 'UTC') returning id",
                UUID.class, otherOrgId, "OF-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['all'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['all'])", farmId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        UUID penId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name) values (?, 'P1', 'Pen 1') returning id", UUID.class, farmId);
        UUID otherPen = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name) values (?, 'P2', 'Pen 2') returning id", UUID.class, otherFarmId);
        groupId = jdbc.queryForObject("insert into animal_groups (farm_id, pen_id, code, name, species, initial_head) values (?, ?, 'G1', 'Group 1', 'cattle', 10) returning id",
                UUID.class, farmId, penId);
        otherGroupId = jdbc.queryForObject("insert into animal_groups (farm_id, pen_id, code, name, species, initial_head) values (?, ?, 'G2', 'Group 2', 'cattle', 5) returning id",
                UUID.class, otherFarmId, otherPen);

        UUID wh1 = inventory.createWarehouse(farmId, orgId, supervisor, new WarehouseRequest("W1", "WH 1"));
        binId = inventory.createBin(farmId, supervisor, new BinRequest(wh1, "B1"));
        itemId = inventory.createItem(orgId, supervisor, new ItemRequest("CORN-" + UUID.randomUUID().toString().substring(0, 5), "Corn", "feed", "kg"));
        inventory.receive(farmId, orgId, supervisor, new ReceiptRequest(
                itemId, binId, "L1", LocalDate.now().plusDays(30), new BigDecimal("20"), new BigDecimal("4000")));

        UUID wh2 = inventory.createWarehouse(otherFarmId, otherOrgId, stranger, new WarehouseRequest("W2", "WH 2"));
        otherBinId = inventory.createBin(otherFarmId, stranger, new BinRequest(wh2, "B2"));
        otherItemId = inventory.createItem(otherOrgId, stranger, new ItemRequest("OT-" + UUID.randomUUID().toString().substring(0, 5), "Other", "feed", "kg"));
        inventory.receive(otherFarmId, otherOrgId, stranger, new ReceiptRequest(
                otherItemId, otherBinId, "L2", LocalDate.now().plusDays(30), new BigDecimal("20"), new BigDecimal("4000")));
    }

    /** The feed day of the late feedings here. The fixture's 20 kg lot L1 arrives today, so after it. */
    private final LocalDate feedDay = LocalDate.now(ZoneOffset.UTC).minusDays(3);

    private OffsetDateTime noon(long daysFromFeedDay) {
        return feedDay.plusDays(daysFromFeedDay).atTime(12, 0).atOffset(ZoneOffset.UTC);
    }

    /** A lot received at a chosen time: the ledger is append-only, so its time is set when the row is written. */
    private UUID lot(String code, String kg, OffsetDateTime receivedAt) {
        UUID lotId = jdbc.queryForObject("insert into inv_lots (organization_id, farm_id, item_id, lot_code, created_by)"
                + " values (?, ?, ?, ?, ?) returning id", UUID.class, orgId, farmId, itemId, code, supervisor);
        receive(lotId, kg, receivedAt);
        return lotId;
    }

    private void receive(UUID lotId, String kg, OffsetDateTime at) {
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by,"
                        + " created_at) values (?, ?, ?, ?, 'receipt', ?, ?, ?)",
                farmId, itemId, lotId, binId, new BigDecimal(kg), supervisor, at);
    }

    private void holdEvent(UUID lotId, String action, String reasonCode, OffsetDateTime at) {
        jdbc.update("insert into inv_lot_hold_events (farm_id, lot_id, action, reason, reason_code, recorded_by,"
                + " created_at) values (?, ?, ?, 'test', ?, ?, ?)", farmId, lotId, action, reasonCode, supervisor, at);
    }

    private ResultActions feed(String kg) throws Exception {
        return mvc.perform(post("/api/v1/farms/" + farmId + "/livestock/feedings")
                .with(jwt().jwt(j -> j.subject(operator.toString())))
                .header("Idempotency-Key", "late-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"groupId":"%s","itemId":"%s","quantity":%s,"fedOn":"%s"}
                        """.formatted(groupId, itemId, kg, feedDay)))
                .andExpect(status().isCreated());
    }

    private ResultActions assertFed(ResultActions result, String stockStatus, double issuedKg) throws Exception {
        return result.andExpect(jsonPath("$.stockStatus").value(stockStatus))
                .andExpect(jsonPath("$.issuedKg").value(issuedKg));
    }

    @Test
    void stockThatArrivedAfterTheFeedDayIsNotDrawn() throws Exception {
        assertFed(feed("10"), "short", 0);
        assertThat(onHand()).isEqualByComparingTo("20");
    }

    @Test
    void aTopUpAfterTheFeedDayDoesNotAddToWhatTheLotHadThen() throws Exception {
        UUID old = lot("OLD", "5", noon(-1));
        receive(old, "20", noon(1));
        assertFed(feed("10"), "short", 5);
    }

    @Test
    void aLotHeldOnTheFeedDayAndReleasedLaterIsNotDrawn() throws Exception {
        UUID old = lot("OLD", "20", noon(-2));
        holdEvent(old, "hold", "QA_HOLD", noon(-1));
        holdEvent(old, "release", null, noon(1));
        assertFed(feed("10"), "short", 0).andExpect(jsonPath("$.heldStockPresent").value(true));
    }

    @Test
    void aHoldPlacedAfterTheFeedDayDoesNotBlockIt() throws Exception {
        UUID old = lot("OLD", "20", noon(-2));
        holdEvent(old, "hold", "MANUAL_HOLD", noon(1));
        assertFed(feed("10"), "posted", 10);
    }

    @Test
    void aRetroactiveHoldBlocksEvenWhenPlacedAfterTheFeedDay() throws Exception {
        UUID old = lot("OLD", "20", noon(-2));
        holdEvent(old, "hold", "RETRO_PHI_HOLD", noon(1));
        assertFed(feed("10"), "short", 0);
    }

    @Test
    void settlingAShortFeedingDrawsFromTodaysStock() throws Exception {
        String eventId = json.readTree(feed("10").andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(post("/api/v1/farms/" + farmId + "/livestock/feedings/" + eventId + "/settle")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"draw\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockStatus").value("settled"));
        assertThat(onHand()).isEqualByComparingTo("10");
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select coalesce(sum(quantity), 0) from inv_ledger where farm_id = ? and item_id = ?",
                BigDecimal.class, farmId, itemId);
    }
}
