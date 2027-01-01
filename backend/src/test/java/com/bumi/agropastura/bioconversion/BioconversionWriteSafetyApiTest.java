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

/**
 * Write safety of the bioconversion_substrate endpoints: kg-only stock receipts, batch row lock,
 * occurredOn bounds, mandatory Idempotency-Key and QA_HOLD on feed by-products.
 * Data is committed (the lock test needs two transactions), so every test uses its own codes.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class BioconversionWriteSafetyApiTest {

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

    // ---------------------------------------------------------------- unit of the stock item

    @Test
    void harvestIntoNonKgItem_isRefusedAndWritesNothing() throws Exception {
        UUID grams = item("feed", "g");
        long traceLots = count("select count(*) from trace_lots");

        MvcResult r = event(batchId, harvest("harvest_primary", today, grams), "unit-" + tag);

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r, "$.code")).isEqualTo("BIOCONVERSION_ITEM_UNIT_NOT_KG");
        assertThat(count("select count(*) from trace_lots")).isEqualTo(traceLots);
        assertThat(count("select count(*) from inv_lots where item_id = ?", grams)).isZero();
        assertThat(count("select count(*) from bioconversion_events where batch_id = ?::uuid", batchId)).isZero();
    }

    @Test
    void harvestIntoKgItem_isReceived() throws Exception {
        UUID kg = item("feed", "kg");

        MvcResult r = event(batchId, harvest("harvest_primary", today, kg), "kg-" + tag);

        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(count("select count(*) from inv_ledger where item_id = ?", kg)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- QA_HOLD parity

    @Test
    void byproductIntoFeedItem_isHeld() throws Exception {
        UUID feed = item("feed", "kg");

        MvcResult r = event(batchId, harvest("harvest_byproduct", today, feed), "byp-" + tag);

        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(JsonPath.<Boolean>read(r.getResponse().getContentAsString(), "$.qaHoldApplied")).isTrue();
        assertThat(count("select count(*) from inv_lot_hold_events h join inv_lots l on l.id = h.lot_id"
                + " where l.item_id = ? and h.action = 'hold' and h.reason_code = 'QA_HOLD'", feed)).isEqualTo(1);
    }

    @Test
    void byproductIntoFertilizerItem_isNotHeld() throws Exception {
        UUID fertilizer = item("fertilizer", "kg");

        MvcResult r = event(batchId, harvest("harvest_byproduct", today, fertilizer), "frass-" + tag);

        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(JsonPath.<Boolean>read(r.getResponse().getContentAsString(), "$.qaHoldApplied")).isFalse();
    }

    // ---------------------------------------------------------------- occurredOn bounds

    @Test
    void occurredOnBeforeBatchStart_isRefused() throws Exception {
        MvcResult r = event(batchId, feed(today.minusDays(6)), "before-" + tag);

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r, "$.code")).isEqualTo("BIOCONVERSION_DATE_OUT_OF_RANGE");
    }

    @Test
    void occurredOnStartAndToday_areAccepted() throws Exception {
        assertThat(event(batchId, feed(today.minusDays(5)), "start-" + tag).getResponse().getStatus()).isEqualTo(201);
        assertThat(event(batchId, feed(today), "today-" + tag).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void occurredOnUsesTheFarmTimezone() throws Exception {
        String original = farmZone().getId();
        // these two zones are 25 hours apart, so their calendar dates never match
        LocalDate ahead = LocalDate.now(ZoneId.of("Pacific/Kiritimati"));
        try {
            jdbc.update("update farms set timezone = 'Pacific/Pago_Pago' where id = ?", FARM);
            MvcResult refused = event(batchId, feed(ahead), "tz-behind-" + tag);
            assertThat(refused.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(refused, "$.code")).isEqualTo("BIOCONVERSION_DATE_OUT_OF_RANGE");

            jdbc.update("update farms set timezone = 'Pacific/Kiritimati' where id = ?", FARM);
            assertThat(event(batchId, feed(ahead), "tz-ahead-" + tag).getResponse().getStatus()).isEqualTo(201);
        } finally {
            jdbc.update("update farms set timezone = ? where id = ?", original, FARM);
        }
    }

    // ---------------------------------------------------------------- Idempotency-Key

    @Test
    void writesWithoutIdempotencyKey_areRefused() throws Exception {
        assertThat(send("/batches", batchBody(unit(), "NOKEY-" + tag, today), null)
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(event(batchId, feed(today), null).getResponse().getStatus()).isEqualTo(400);
        assertThat(event(batchId, feed(today), "  ").getResponse().getStatus()).isEqualTo(400);
        assertThat(send("/units/" + unit() + "/climate", climateBody(), null)
                .getResponse().getStatus()).isEqualTo(400);

        assertThat(count("select count(*) from bioconversion_batches where batch_code = ?", "NOKEY-" + tag)).isZero();
        assertThat(count("select count(*) from bioconversion_events where batch_id = ?::uuid", batchId)).isZero();
    }

    @Test
    void retryWithTheSameKey_replaysAndWritesOnce() throws Exception {
        String first = event(batchId, feed(today), "retry-" + tag).getResponse().getContentAsString();
        String second = event(batchId, feed(today), "retry-" + tag).getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(second, "$.id")).isEqualTo(JsonPath.<String>read(first, "$.id"));
        assertThat(count("select count(*) from bioconversion_events where batch_id = ?::uuid", batchId)).isEqualTo(1);
    }

    /** The web form sends no key here, so it stays optional; a key that is sent is still honoured. */
    @Test
    void createUnit_keyStaysOptionalAndReplaysWhenSent() throws Exception {
        String noKey = "{\"code\":\"OPT-%s\",\"name\":\"Rack\",\"unitType\":\"tray_rack\"}".formatted(tag);
        assertThat(send("/units", noKey, null).getResponse().getStatus()).isEqualTo(201);

        String keyed = "{\"code\":\"KEY-%s\",\"name\":\"Rack\",\"unitType\":\"tray_rack\"}".formatted(tag);
        MvcResult first = send("/units", keyed, "unit-create-" + tag);
        MvcResult second = send("/units", keyed, "unit-create-" + tag);

        assertThat(second.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(second, "$.id")).isEqualTo(body(first, "$.id"));
    }

    // ---------------------------------------------------------------- batch row lock

    @Test
    void eventWaitsForAConcurrentCloseThenIsRefused() throws Exception {
        CompletableFuture<MvcResult> harvest = new CompletableFuture<>();
        new TransactionTemplate(txManager).executeWithoutResult(tx -> {
            jdbc.update("update bioconversion_batches set status = 'harvested' where id = ?::uuid", batchId);
            CompletableFuture.runAsync(() -> {
                try {
                    harvest.complete(event(batchId, harvest("harvest_primary", today, null), "race-" + tag));
                } catch (Exception e) {
                    harvest.completeExceptionally(e);
                }
            });
            // still waiting on the row lock while the close is uncommitted
            assertThatThrownBy(() -> harvest.get(3, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
        });

        assertThat(harvest.get(20, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(409);
        assertThat(count("select count(*) from bioconversion_events where batch_id = ?::uuid", batchId)).isZero();
    }

    @Test
    void listingEventsTakesNoLock() {
        new TransactionTemplate(txManager).executeWithoutResult(tx -> {
            jdbc.update("update bioconversion_batches set status = 'harvested' where id = ?::uuid", batchId);
            CompletableFuture<Integer> listed = CompletableFuture.supplyAsync(() -> {
                try {
                    return mvc.perform(get(BASE + "/batches/" + batchId + "/events")
                                    .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                            .andReturn().getResponse().getStatus();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            assertThat(listed).succeedsWithin(java.time.Duration.ofSeconds(10)).isEqualTo(200);
            tx.setRollbackOnly();
        });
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

    private static String feed(LocalDate on) {
        return "{\"eventType\":\"substrate_feed\",\"occurredOn\":\"%s\",\"quantityKg\":5}".formatted(on);
    }

    private static String harvest(String type, LocalDate on, UUID itemId) {
        return "{\"eventType\":\"%s\",\"occurredOn\":\"%s\",\"quantityKg\":2.5,\"invItemId\":%s}"
                .formatted(type, on, itemId == null ? "null" : "\"" + itemId + "\"");
    }

    private static String climateBody() {
        return "{\"measuredAt\":\"2026-03-01T08:00:00Z\",\"tempC\":28}";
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
