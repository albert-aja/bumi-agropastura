package com.bumi.agropastura.marketprice;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Bank Indonesia PIHPS Nasional price grid, one request per province, price tier and commodity. */
class PihpsBiAdapter implements CommodityPriceFeedAdapter {

    private static final DateTimeFormatter DATE_KEY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private record Tier(int id, String code) {}

    private record Commodity(String comcatId, String code) {}

    private static final List<Tier> TIERS = List.of(
            new Tier(1, "retail_traditional"), new Tier(2, "retail_modern"),
            new Tier(3, "wholesale"), new Tier(4, "producer"));

    private static final List<Commodity> COMMODITIES = List.of(
            new Commodity("cat_1", "RICE"), new Commodity("com_7", "POULTRY_BROILER"),
            new Commodity("com_8", "BEEF_CARCASS"), new Commodity("com_10", "EGG"),
            new Commodity("com_11", "SHALLOT"), new Commodity("com_12", "GARLIC"),
            new Commodity("com_13", "CHILI_RED_LARGE"), new Commodity("com_14", "CHILI_RED_CURLY"),
            new Commodity("com_15", "CHILI_CAYENNE_GREEN"), new Commodity("com_16", "CHILI_CAYENNE_RED"),
            new Commodity("com_17", "PALM_COOKING_OIL"), new Commodity("com_21", "SUGAR"));

    private final String baseUrl;
    private final FeedHttp http;

    PihpsBiAdapter(String baseUrl, Duration readTimeout) {
        this.baseUrl = baseUrl;
        this.http = new FeedHttp(readTimeout);
    }

    @Override
    public String sourceAgency() {
        return "pihps_bi";
    }

    @Override
    public FetchResult fetch(List<String> provinceCodes, LocalDate from, LocalDate to) {
        FeedRun run = new FeedRun();
        for (String code : provinceCodes) {
            Provinces.Province province = Provinces.byBps(code);
            if (province == null) continue;
            for (Tier tier : TIERS) {
                for (Commodity commodity : COMMODITIES) {
                    run.request(() -> request(province, tier, commodity, from, to));
                }
            }
        }
        return run.result();
    }

    private List<FeedPrice> request(Provinces.Province province, Tier tier, Commodity commodity,
                                    LocalDate from, LocalDate to) {
        String url = baseUrl + "/WebSite/TabelHarga/GetGridDataKomoditas?price_type_id=" + tier.id()
                + "&comcat_id=" + commodity.comcatId() + "&province_id=" + province.biId()
                + "&showKota=false&showPasar=false&tipe_laporan=1&start_date=" + from + "&end_date=" + to;
        JsonNode root = http.send(HttpRequest.newBuilder(URI.create(url)).header("X-Requested-With", "XMLHttpRequest")
                .GET(), baseUrl + "/TabelHarga/PasarTradisionalDaerah");
        return parse(root, province, tier.code(), commodity.code(), commodity.comcatId());
    }

    private static List<FeedPrice> parse(JsonNode root, Provinces.Province province, String tier, String commodity,
                                         String comcatId) {
        JsonNode rows = root.path("data");
        if (!rows.isArray()) throw new IllegalStateException("unexpected answer");
        List<FeedPrice> out = new ArrayList<>();
        int provinceRows = 0;
        for (JsonNode row : rows) {
            int level = row.path("level").asInt(-1);
            if (level != 0 && level != 1) continue;
            // only one province was asked for; more would mean the filter was ignored
            if (level == 1 && ++provinceRows > 1) throw new IllegalStateException("unexpected answer");
            String code = level == 0 ? Provinces.NATIONAL : province.bpsCode();
            String label = level == 0 ? Provinces.NATIONAL_LABEL : province.name();
            row.fields().forEachRemaining(field -> {
                LocalDate date = date(field.getKey());
                BigDecimal price = date == null ? null : price(field.getValue().asText());
                if (price != null) {
                    out.add(new FeedPrice(commodity, tier, code, label, price, "kg", date, comcatId,
                            "GetGridDataKomoditas"));
                }
            });
        }
        return out;
    }

    private static LocalDate date(String key) {
        try {
            return LocalDate.parse(key, DATE_KEY);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** "17,100" is seventeen thousand one hundred; "-" and "" mean no price. */
    private static BigDecimal price(String text) {
        try {
            BigDecimal value = new BigDecimal(text.replace(",", "").trim()).setScale(2, RoundingMode.HALF_UP);
            return value.signum() > 0 ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
