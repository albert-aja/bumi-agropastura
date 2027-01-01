package com.bumi.agropastura.marketprice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import org.springframework.http.MediaType;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Not transactional, so API requests take their own connections and run under the RLS role when
 * BUMI_DB_RLS_ROLE is set. Reference prices are append-only, so test rows use TEST_ codes and stay.
 */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class MarketPriceApiTest {

    private static final String FARM = "c0000000-0000-0000-0000-000000000001";
    private static final String USER = "b0000000-0000-0000-0000-000000000002";

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;

    private final ObjectMapper json = new ObjectMapper();
    private String province;
    private boolean halal;

    @BeforeEach
    void rememberFarm() {
        province = jdbc.queryForObject("select province_code from farms where id = ?::uuid", String.class, FARM);
        halal = Boolean.TRUE.equals(jdbc.queryForObject(
                "select halal_designated from farms where id = ?::uuid", Boolean.class, FARM));
        jdbc.update("update farms set province_code = '12' where id = ?::uuid", FARM);
    }

    @AfterEach
    void restoreFarm() {
        jdbc.update("update farms set province_code = ?, halal_designated = ? where id = ?::uuid",
                province, halal, FARM);
    }

    private void price(String code, String provinceCode, int rupiah, String date, String variant) {
        jdbc.update("insert into commodity_reference_prices (commodity_code, price_tier, province_code, region_label,"
                        + " price_idr, unit, effective_date, source_agency, source_variant_id)"
                        + " values (?, 'retail_hnt', ?, ?, ?, 'kg', ?::date, 'kemendag_sp2kp', ?) on conflict do nothing",
                code, provinceCode, provinceCode, rupiah, date, variant);
    }

    private JsonNode benchmarks(String query) throws Exception {
        String body = mvc.perform(get("/api/v1/farms/" + FARM + "/reference-prices/benchmarks?" + query)
                        .with(jwt().jwt(j -> j.subject(USER))))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    @Test
    void provincePriceWinsAndNationalFillsTheGap() throws Exception {
        price("TEST_A", "12", 100, "2020-03-01", "test-a");
        price("TEST_A", "NATIONAL", 200, "2020-03-05", "test-a");
        price("TEST_B", "NATIONAL", 300, "2020-03-01", "test-b");

        JsonNode a = benchmarks("commodityCode=TEST_A&asOf=2020-03-08").path("benchmarks").get(0);
        assertEquals(100, a.path("priceIdr").asInt());
        assertFalse(a.path("isNationalFallback").asBoolean());
        assertFalse(a.path("isStale").asBoolean(), "seven days old is not stale");
        assertTrue(benchmarks("commodityCode=TEST_A&asOf=2020-03-09")
                .path("benchmarks").get(0).path("isStale").asBoolean());

        JsonNode b = benchmarks("commodityCode=TEST_B&asOf=2020-03-02").path("benchmarks").get(0);
        assertEquals(300, b.path("priceIdr").asInt());
        assertTrue(b.path("isNationalFallback").asBoolean());
    }

    @Test
    void anUncoveredCommodityIsNullNeverZero() throws Exception {
        JsonNode none = benchmarks("commodityCode=OIL_PALM_FFB").path("benchmarks").get(0);
        assertTrue(none.path("priceIdr").isNull());
        assertTrue(none.path("effectiveDate").isNull());
    }

    @Test
    void aHalalFarmNeverSeesPork() throws Exception {
        price("TEST_PORK", "12", 100, "2020-03-01", "103");
        jdbc.update("update farms set halal_designated = true, allow_porcine = false where id = ?::uuid", FARM);
        assertTrue(benchmarks("commodityCode=TEST_PORK&asOf=2020-03-02")
                .path("benchmarks").get(0).path("priceIdr").isNull());
    }

    @Test
    void anotherFarmIsRefused() throws Exception {
        int status = mvc.perform(get("/api/v1/farms/" + UUID.randomUUID() + "/reference-prices/benchmarks")
                        .with(jwt().jwt(j -> j.subject(USER))))
                .andReturn().getResponse().getStatus();
        assertEquals(403, status);
    }

    @Test
    void pricesCannotBeChangedOrDeleted() {
        price("TEST_C", "12", 100, "2020-03-01", "test-c");
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "update commodity_reference_prices set price_idr = 1 where commodity_code = 'TEST_C'"));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "delete from commodity_reference_prices where commodity_code = 'TEST_C'"));
    }

    @Test
    void theApiRoleReadsButCannotWrite() {
        price("TEST_D", "12", 100, "2020-03-01", "test-d");
        TransactionTemplate tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> {
            jdbc.execute("set local role bumi_api");
            assertTrue(jdbc.queryForObject("select count(*) from current_commodity_reference_prices"
                    + " where commodity_code = 'TEST_D'", Integer.class) > 0);
            assertEquals(0, jdbc.update("update commodity_reference_prices set price_idr = 1"));
            assertEquals(0, jdbc.update("delete from commodity_reference_prices"));
            status.setRollbackOnly();
        });
        assertThrows(DataAccessException.class, () -> tx.executeWithoutResult(status -> {
            jdbc.execute("set local role bumi_api");
            price("TEST_E", "12", 100, "2020-03-01", "test-e");
        }));
    }

    @Test
    void syncIsIdempotentAndOneAgencyFailingLeavesTheOtherAlone() throws Exception {
        try (MarketPriceFeedServer pihps = new MarketPriceFeedServer("<html></html>");
             MarketPriceFeedServer sp2kp = new MarketPriceFeedServer(MarketPriceFeedServer.SP2KP_JSON)) {
            pihps.status = 500;
            Duration timeout = Duration.ofSeconds(5);
            List<CommodityPriceFeedAdapter> adapters = List.of(
                    new PihpsBiAdapter(pihps.url(), timeout), new Sp2kpAdapter(sp2kp.url(), timeout));
            // later than any earlier run in this database, so "latest run" is unambiguous
            Instant now = Instant.now();
            CommodityPriceSyncWorker worker = worker(adapters, now);

            worker.sync();
            assertEquals("failed", lastRun("pihps_bi", "status"));
            assertEquals("success", lastRun("kemendag_sp2kp", "status"));
            String count = "select count(*) from commodity_reference_prices where province_code = '15'"
                    + " and effective_date = date '2026-12-31'";
            int stored = jdbc.queryForObject(count, Integer.class);
            assertEquals(Sp2kpVariantCatalog.VARIANTS.size(), stored);

            worker(adapters, now.plusSeconds(60)).sync();
            assertEquals(stored, jdbc.queryForObject(count, Integer.class));
            assertEquals("0", lastRun("kemendag_sp2kp", "rows_inserted"));
        }
    }

    @Test
    void farmSettingsUpdatesProvinceAndBenchmarkFallback() throws Exception {
        price("TEST_PROV", "12", 15000, "2020-04-01", "test-prov");
        price("TEST_PROV", "NATIONAL", 18000, "2020-04-01", "test-prov");

        // Clear province -> falls back to national price
        String clearedBody = mvc.perform(put("/api/v1/farms/" + FARM + "/settings")
                        .with(jwt().jwt(j -> j.subject(USER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provinceCode\":null}"))
                .andReturn().getResponse().getContentAsString();
        assertTrue(json.readTree(clearedBody).path("provinceCode").isNull());

        JsonNode nat = benchmarks("commodityCode=TEST_PROV&asOf=2020-04-02");
        assertTrue(nat.path("farmProvinceCode").isNull());
        assertEquals(18000, nat.path("benchmarks").get(0).path("priceIdr").asInt());
        assertTrue(nat.path("benchmarks").get(0).path("isNationalFallback").asBoolean());

        // Set province to 12 -> prefers provincial price
        String setBody = mvc.perform(put("/api/v1/farms/" + FARM + "/settings")
                        .with(jwt().jwt(j -> j.subject(USER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provinceCode\":\"12\"}"))
                .andReturn().getResponse().getContentAsString();
        assertEquals("12", json.readTree(setBody).path("provinceCode").asText());

        JsonNode local = benchmarks("commodityCode=TEST_PROV&asOf=2020-04-02");
        assertEquals("12", local.path("farmProvinceCode").asText());
        assertEquals(15000, local.path("benchmarks").get(0).path("priceIdr").asInt());
        assertFalse(local.path("benchmarks").get(0).path("isNationalFallback").asBoolean());

        // Invalid province rejected with 400
        int bad = mvc.perform(put("/api/v1/farms/" + FARM + "/settings")
                        .with(jwt().jwt(j -> j.subject(USER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provinceCode\":\"99\"}"))
                .andReturn().getResponse().getStatus();
        assertEquals(400, bad);

        // Unauthorized farm refused with 403
        int denied = mvc.perform(put("/api/v1/farms/" + UUID.randomUUID() + "/settings")
                        .with(jwt().jwt(j -> j.subject(USER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provinceCode\":\"12\"}"))
                .andReturn().getResponse().getStatus();
        assertEquals(403, denied);
    }

    private CommodityPriceSyncWorker worker(List<CommodityPriceFeedAdapter> adapters, Instant now) {
        return new CommodityPriceSyncWorker(adapters, jdbc, Clock.fixed(now, ZoneOffset.UTC), true, true,
                List.of("15"), 7);
    }

    private String lastRun(String agency, String column) {
        return jdbc.queryForObject("select " + column + " from commodity_feed_sync_runs where source_agency = ?"
                + " order by finished_at desc, started_at desc, id limit 1", String.class, agency);
    }
}
