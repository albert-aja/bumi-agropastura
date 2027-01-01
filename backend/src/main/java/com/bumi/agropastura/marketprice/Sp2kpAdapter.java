package com.bumi.agropastura.marketprice;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Kemendag SP2KP daily prices. Kabupaten prices are averaged into one price per province and day. */
class Sp2kpAdapter implements CommodityPriceFeedAdapter {

    private static final String PATH = "/report/api/average-price/export-variant-daily-json";

    private final String baseUrl;
    private final FeedHttp http;

    Sp2kpAdapter(String baseUrl, Duration readTimeout) {
        this.baseUrl = baseUrl;
        this.http = new FeedHttp(readTimeout);
    }

    @Override
    public String sourceAgency() {
        return "kemendag_sp2kp";
    }

    @Override
    public FetchResult fetch(List<String> provinceCodes, LocalDate from, LocalDate to) {
        FeedRun run = new FeedRun();
        for (String code : provinceCodes) {
            Provinces.Province province = Provinces.byBps(code);
            if (province == null) continue;
            for (Sp2kpVariantCatalog.Variant variant : Sp2kpVariantCatalog.VARIANTS) {
                run.request(() -> parse(request(province, variant, from, to), province, variant));
            }
        }
        return run.result();
    }

    private JsonNode request(Provinces.Province province, Sp2kpVariantCatalog.Variant variant,
                             LocalDate from, LocalDate to) {
        try {
            return post(province, variant, from, to, "1");
        } catch (FeedHttp.HttpStatusException e) {
            if (e.status < 400 || e.status >= 500) throw e;
            return post(province, variant, from, to, "undefined");   // what the public web page sends
        }
    }

    private JsonNode post(Provinces.Province province, Sp2kpVariantCatalog.Variant variant,
                          LocalDate from, LocalDate to, String commodityType) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("start_date", from.toString());
        form.put("end_date", to.toString());
        form.put("level", "2");
        form.put("variant_id", variant.id());
        form.put("kode_provinsi", province.bpsCode());
        form.put("kode_kab_kota", "");
        form.put("skip_sat_sun", "true");
        form.put("tipe_komoditas", commodityType);

        String boundary = "bumi-" + UUID.randomUUID();
        StringBuilder body = new StringBuilder();
        form.forEach((name, value) -> body.append("--").append(boundary)
                .append("\r\nContent-Disposition: form-data; name=\"").append(name).append("\"\r\n\r\n")
                .append(value).append("\r\n"));
        body.append("--").append(boundary).append("--\r\n");

        return http.send(HttpRequest.newBuilder(URI.create(baseUrl + PATH))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)),
                "https://sp2kp.kemendag.go.id/");
    }

    private static List<FeedPrice> parse(JsonNode root, Provinces.Province province,
                                         Sp2kpVariantCatalog.Variant variant) {
        if (!"success".equals(root.path("status").asText()) || !root.path("data").isArray()) {
            throw new IllegalStateException("unexpected answer");
        }
        Map<LocalDate, List<BigDecimal>> byDate = new TreeMap<>();
        for (JsonNode region : root.path("data")) {
            for (JsonNode entry : region.path("daftarHarga")) {
                JsonNode price = entry.path("harga");
                if (!price.isNumber() || price.decimalValue().signum() <= 0) continue;
                byDate.computeIfAbsent(date(entry.path("date").asText()), d -> new ArrayList<>())
                        .add(price.decimalValue());
            }
        }
        List<FeedPrice> out = new ArrayList<>();
        byDate.forEach((date, prices) -> {
            BigDecimal mean = prices.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                    .divide(BigDecimal.valueOf(prices.size()), 2, RoundingMode.HALF_UP);
            out.add(new FeedPrice(variant.commodityCode(), "retail_hnt", province.bpsCode(), province.name(), mean,
                    variant.unit(), date, variant.id(), "export-variant-daily-json"));
        });
        return out;
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new IllegalStateException("unexpected answer");
        }
    }
}
