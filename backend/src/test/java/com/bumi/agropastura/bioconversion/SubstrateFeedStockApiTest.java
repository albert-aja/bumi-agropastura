package com.bumi.agropastura.bioconversion;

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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;

/** A substrate feeding draws the named stock item FEFO, as the store stood on the day, and says what it could not draw. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class SubstrateFeedStockApiTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String BASE = "/api/v1/farms/" + FARM + "/bioconversion";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txManager;

    private final String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    private LocalDate today;
    private String batchId;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'bioconversion_substrate', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG);
        jdbc.update("insert into inv_warehouses (organization_id, farm_id, code, name, created_by)"
                + " select ?, ?, 'BIOWH', 'Bio store', ?::uuid"
                + " where not exists (select 1 from inv_warehouses where farm_id = ?)", ORG, FARM, SUPERVISOR, FARM);
        jdbc.update("insert into inv_bins (farm_id, warehouse_id, code, created_by) select ?, w.id, 'BIOBIN', ?::uuid"
                + " from inv_warehouses w where w.farm_id = ?"
                + " and not exists (select 1 from inv_bins where farm_id = ?) limit 1", FARM, SUPERVISOR, FARM, FARM);
        today = LocalDate.now(farmZone());
        batchId = newBatch(today.minusDays(5));
    }

    @Test
    void feedFromStock_drawsAndLinksTheIssue() throws Exception {
        UUID kg = item("feed", "kg");
        lot(kg, "A", "8", today.plusDays(30), today.minusDays(4));

        MvcResult r = event(batchId, feed(today, kg, "5"), "full-" + tag);

        assertStock(r, "posted", 5.0, 5.0);
        assertThat(onHand(kg)).isEqualByComparingTo("3");
        assertThat(count("select count(*) from inv_ledger l join bioconversion_feed_ledger_links k on k.inv_ledger_id = l.id"
                + " where l.item_id = ? and l.reference_type = 'bioconversion_batch' and l.reference_id = ?::uuid"
                + " and l.movement_type = 'issue'", kg, batchId)).isEqualTo(1);
        // the list shows the same outcome as the write
        MvcResult listed = mvc.perform(get(BASE + "/batches/" + batchId + "/events")
                .with(jwt().jwt(j -> j.subject(SUPERVISOR)))).andReturn();
        assertThat(JsonPath.<String>read(listed.getResponse().getContentAsString(), "$[0].stockStatus")).isEqualTo("posted");
        assertThat(JsonPath.<Double>read(listed.getResponse().getContentAsString(), "$[0].issuedKg")).isEqualTo(5.0);
    }

    @Test
    void shortStock_drawsWhatIsThereAndSaysSo() throws Exception {
        UUID kg = item("feed", "kg");
        lot(kg, "A", "3", today.plusDays(30), today.minusDays(4));

        assertStock(event(batchId, feed(today, kg, "5"), "short-" + tag), "short", 5.0, 3.0);
        assertThat(onHand(kg)).isEqualByComparingTo("0");
    }

    @Test
    void heldAndExpiredLots_areNotDrawn() throws Exception {
        UUID kg = item("feed", "kg");
        UUID held = lot(kg, "HELD", "10", today.plusDays(30), today.minusDays(4));
        lot(kg, "OLD", "10", today.minusDays(1), today.minusDays(4));
        jdbc.update("insert into inv_lot_hold_events (farm_id, lot_id, action, reason, recorded_by)"
                + " values (?, ?, 'hold', 'test', ?::uuid)", FARM, held, SUPERVISOR);

        MvcResult r = event(batchId, feed(today, kg, "5"), "held-" + tag);

        assertStock(r, "short", 5.0, 0.0);
        assertThat(JsonPath.<Boolean>read(r.getResponse().getContentAsString(), "$.heldStockPresent")).isTrue();
        assertThat(onHand(kg)).isEqualByComparingTo("20");
    }

    @Test
    void stockThatArrivedAfterTheEventDay_isNotDrawn() throws Exception {
        UUID kg = item("feed", "kg");
        lot(kg, "A", "10", today.plusDays(30), today);

        assertStock(event(batchId, feed(today.minusDays(2), kg, "5"), "late-" + tag), "short", 5.0, 0.0);
        assertThat(onHand(kg)).isEqualByComparingTo("10");
    }

    @Test
    void retryWithTheSameKey_drawsOnce() throws Exception {
        UUID kg = item("feed", "kg");
        lot(kg, "A", "10", today.plusDays(30), today.minusDays(4));

        MvcResult first = event(batchId, feed(today, kg, "4"), "retry-" + tag);
        MvcResult again = event(batchId, feed(today, kg, "4"), "retry-" + tag);

        assertThat(again.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(onHand(kg)).isEqualByComparingTo("6");
        assertThat(event(batchId, feed(today, kg, "5"), "retry-" + tag).getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void feedWithoutAnItem_isUnlinkedAndClaimsNoDraw() throws Exception {
        MvcResult r = event(batchId, feed(today, null, null), "none-" + tag);

        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String json = r.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(json, "$.stockStatus")).isEqualTo("unlinked");
        assertThat(JsonPath.<Object>read(json, "$.requestedKg")).isNull();
        assertThat(JsonPath.<Object>read(json, "$.issuedKg")).isNull();
    }

    @Test
    @Transactional
    void inventoryModuleOff_savesTheEventWithoutDrawing() throws Exception {
        UUID kg = item("feed", "kg");
        lot(kg, "A", "10", today.plusDays(30), today.minusDays(4));
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'inventory', false)"
                + " on conflict (organization_id, module_key) do update set enabled = false", ORG);

        MvcResult r = event(batchId, feed(today, kg, "5"), "off-" + tag);

        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(JsonPath.<String>read(r.getResponse().getContentAsString(), "$.stockStatus")).isEqualTo("inventory_off");
        assertThat(onHand(kg)).isEqualByComparingTo("10");
    }

    @Test
    void anItemNotCountedInKg_orWithoutAQuantity_isRefusedAndWritesNothing() throws Exception {
        MvcResult grams = event(batchId, feed(today, item("feed", "g"), "5"), "g-" + tag);
        assertThat(grams.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(grams, "$.code")).isEqualTo("BIOCONVERSION_ITEM_UNIT_NOT_KG");

        MvcResult noQuantity = event(batchId, feed(today, item("feed", "kg"), null), "noq-" + tag);
        assertThat(noQuantity.getResponse().getStatus()).isEqualTo(400);

        assertThat(count("select count(*) from bioconversion_events where batch_id = ?::uuid", batchId)).isZero();
    }

    @Test
    @Transactional
    void stockEntriesAreReadableByMembersOnlyAndNeverWritableDirectly() throws Exception {
        event(batchId, feed(today, null, null), "rls-" + tag);
        String mine = "select count(*) from bioconversion_feed_stock_entries e join bioconversion_events v"
                + " on v.id = e.event_id where v.batch_id = ?::uuid";

        jdbc.execute("set local role authenticated");
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class, SUPERVISOR);
        assertThat(count(mine, batchId)).isEqualTo(1);
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class,
                UUID.randomUUID().toString());
        assertThat(count(mine, batchId)).isZero();
        assertThatThrownBy(() -> jdbc.update("insert into bioconversion_feed_stock_entries (farm_id, event_id, status,"
                + " recorded_by) select farm_id, id, 'posted', recorded_by from bioconversion_events limit 1"))
                .hasStackTraceContaining("permission denied");
    }

    private static String feed(LocalDate on, UUID itemId, String kg) {
        return "{\"eventType\":\"substrate_feed\",\"occurredOn\":\"%s\",\"quantityKg\":%s,\"invItemId\":%s}"
                .formatted(on, kg, itemId == null ? "null" : "\"" + itemId + "\"");
    }

    private void assertStock(MvcResult r, String status, double requested, double issued) throws Exception {
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String json = r.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(json, "$.stockStatus")).isEqualTo(status);
        assertThat(JsonPath.<Double>read(json, "$.requestedKg")).isEqualTo(requested);
        assertThat(JsonPath.<Double>read(json, "$.issuedKg")).isEqualTo(issued);
    }

    /** A lot that arrived at the start of {@code receivedOn}: the ledger is append-only, so the time is set here. */
    private UUID lot(UUID itemId, String code, String kg, LocalDate expiresOn, LocalDate receivedOn) {
        UUID lotId = jdbc.queryForObject("insert into inv_lots (organization_id, farm_id, item_id, lot_code, expires_on,"
                        + " created_by) values (?, ?, ?, ?, ?, ?::uuid) returning id", UUID.class,
                ORG, FARM, itemId, code + "-" + tag, expiresOn, SUPERVISOR);
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by,"
                        + " created_at) select ?, ?, ?, b.id, 'receipt', ?, ?::uuid, ? from inv_bins b"
                        + " where b.farm_id = ? limit 1",
                FARM, itemId, lotId, new BigDecimal(kg), SUPERVISOR,
                receivedOn.atStartOfDay(farmZone()).toOffsetDateTime(), FARM);
        return lotId;
    }

    private BigDecimal onHand(UUID itemId) {
        return jdbc.queryForObject("select coalesce(sum(quantity), 0) from inv_ledger where item_id = ?",
                BigDecimal.class, itemId);
    }

    // ---------------------------------------------------------------- helpers

    private ZoneId farmZone() {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, FARM));
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private UUID item(String category, String uom) {
        return jdbc.queryForObject("insert into inv_items (organization_id, code, name, category, uom_code, created_by)"
                        + " values (?, ?, ?, ?, ?, ?::uuid) returning id", UUID.class,
                ORG, "BIO-" + category + "-" + uom + "-" + tag, "Bio item", category, uom, SUPERVISOR);
    }

    private String unit() throws Exception {
        String code = "U-" + UUID.randomUUID().toString().substring(0, 12);
        return body(send("/units", "{\"code\":\"%s\",\"name\":\"Rack\",\"unitType\":\"tray_rack\"}".formatted(code),
                null), "$.id");
    }

    private String newBatch(LocalDate startedOn) throws Exception {
        MvcResult r = send("/batches", batchBody(unit(), "B-" + tag, startedOn), "batch-" + tag);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return body(r, "$.id");
    }

    private String batchBody(String unitId, String code, LocalDate startedOn) {
        UUID version = jdbc.queryForObject("select v.id from bioconversion_profile_versions v"
                + " join bioconversion_profiles p on p.id = v.profile_id"
                + " where p.organization_id is null and p.code = 'BSF_MAGGOT' and v.version_no = 1", UUID.class);
        return "{\"substrateUnitId\":\"%s\",\"profileVersionId\":\"%s\",\"batchCode\":\"%s\",\"startedOn\":\"%s\"}"
                .formatted(unitId, version, code, startedOn);
    }

    private MvcResult event(String batch, String body, String key) throws Exception {
        return send("/batches/" + batch + "/events", body, key);
    }

    private MvcResult send(String path, String body, String key) throws Exception {
        var request = post(BASE + path)
                .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request).andReturn();
    }

    private static String body(MvcResult r, String path) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), path);
    }
}
