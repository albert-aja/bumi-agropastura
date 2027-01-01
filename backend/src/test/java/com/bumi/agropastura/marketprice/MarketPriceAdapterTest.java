package com.bumi.agropastura.marketprice;

import com.bumi.agropastura.marketprice.CommodityPriceFeedAdapter.FeedPrice;
import com.bumi.agropastura.marketprice.CommodityPriceFeedAdapter.FetchResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MarketPriceAdapterTest {

    private static final LocalDate FROM = LocalDate.of(2026, 12, 24);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 31);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    @Test
    void pihpsReadsNationalAndProvinceRowsOnly() throws Exception {
        try (MarketPriceFeedServer server = new MarketPriceFeedServer(MarketPriceFeedServer.PIHPS_JSON)) {
            FetchResult result = new PihpsBiAdapter(server.url(), TIMEOUT).fetch(List.of("12"), FROM, DAY);

            assertEquals(48, result.requests());
            assertEquals(0, result.failures());
            // 48 requests, each with one national and one province price; "-", "" and level 2 give nothing
            assertEquals(96, result.prices().size());
            FeedPrice national = result.prices().get(0);
            assertEquals("RICE", national.commodityCode());
            assertEquals("retail_traditional", national.priceTier());
            assertEquals("NATIONAL", national.provinceCode());
            assertEquals("Nasional", national.regionLabel());
            assertEquals(new BigDecimal("17100.00"), national.price());
            assertEquals(DAY, national.date());
            assertEquals("cat_1", national.variantId());
            FeedPrice province = result.prices().get(1);
            assertEquals("12", province.provinceCode());
            assertEquals("Sumatera Utara", province.regionLabel());
            assertEquals(new BigDecimal("16950.00"), province.price());
            assertTrue(result.prices().stream().noneMatch(p -> p.price().signum() == 0));

            MarketPriceFeedServer.Seen first = server.requests.get(0);
            assertEquals("GET", first.method());
            assertEquals("/WebSite/TabelHarga/GetGridDataKomoditas", first.path());
            assertEquals("price_type_id=1&comcat_id=cat_1&province_id=2&showKota=false&showPasar=false"
                    + "&tipe_laporan=1&start_date=2026-12-24&end_date=2026-12-31", first.query());
            assertTrue(first.userAgent().startsWith("Mozilla/5.0"));
        }
    }

    @Test
    void sp2kpAveragesKabupatenIntoOneProvincePricePerDay() throws Exception {
        try (MarketPriceFeedServer server = new MarketPriceFeedServer(MarketPriceFeedServer.SP2KP_JSON)) {
            FetchResult result = new Sp2kpAdapter(server.url(), TIMEOUT).fetch(List.of("15"), FROM, DAY);

            assertEquals(Sp2kpVariantCatalog.VARIANTS.size(), result.requests());
            assertEquals(Sp2kpVariantCatalog.VARIANTS.size(), result.prices().size());
            FeedPrice corn = result.prices().get(0);
            assertEquals("CORN", corn.commodityCode());
            assertEquals("retail_hnt", corn.priceTier());
            assertEquals("15", corn.provinceCode());
            assertEquals("Jambi", corn.regionLabel());
            assertEquals(new BigDecimal("30000.67"), corn.price());
            assertEquals(DAY, corn.date());
            assertEquals("head", unit(result, "43"));
            assertEquals("liter", unit(result, "18"));
            assertEquals("kg", unit(result, "25"));

            MarketPriceFeedServer.Seen first = server.requests.get(0);
            assertEquals("POST", first.method());
            assertEquals("/report/api/average-price/export-variant-daily-json", first.path());
            assertTrue(first.contentType().startsWith("multipart/form-data; boundary="));
            for (String field : List.of("name=\"start_date\"\r\n\r\n2026-12-24", "name=\"end_date\"\r\n\r\n2026-12-31",
                    "name=\"level\"\r\n\r\n2", "name=\"variant_id\"\r\n\r\n34", "name=\"kode_provinsi\"\r\n\r\n15",
                    "name=\"kode_kab_kota\"\r\n\r\n\r\n", "name=\"skip_sat_sun\"\r\n\r\ntrue",
                    "name=\"tipe_komoditas\"\r\n\r\n1")) {
                assertTrue(first.body().contains(field), field);
            }
        }
    }

    @Test
    void porkIsNeverAskedFor() {
        assertTrue(Sp2kpVariantCatalog.VARIANTS.stream().noneMatch(v -> v.id().equals("103")));
    }

    @Test
    void serverErrorHtmlAndTimeoutAreCountedNotThrown() throws Exception {
        try (MarketPriceFeedServer server = new MarketPriceFeedServer("<html>maintenance</html>")) {
            FetchResult html = new PihpsBiAdapter(server.url(), TIMEOUT).fetch(List.of("12"), FROM, DAY);
            // gives up after five failures in a row instead of asking 48 times
            assertEquals(5, html.failures());
            assertTrue(html.prices().isEmpty());

            server.status = 500;
            FetchResult error = new Sp2kpAdapter(server.url(), TIMEOUT).fetch(List.of("12"), FROM, DAY);
            assertEquals(5, error.failures());
            assertEquals("HTTP 500", error.lastError());

            server.status = 200;
            server.delayMillis = 500;
            FetchResult slow = new PihpsBiAdapter(server.url(), Duration.ofMillis(100))
                    .fetch(List.of("12"), FROM, DAY);
            assertEquals(5, slow.failures());
            assertEquals("HttpTimeoutException", slow.lastError());
        }
    }

    private static String unit(FetchResult result, String variantId) {
        return result.prices().stream().filter(p -> p.variantId().equals(variantId)).findFirst().orElseThrow().unit();
    }
}
