package com.bumi.agropastura.fire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/** Open-Meteo daily precipitation for the last days. Errors never carry the URL: it can hold the API key. */
class OpenMeteoRainClient implements RainHistoryClient {

    private final String baseUrl;
    private final String apiKey;
    private final Clock clock;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json = new ObjectMapper();

    OpenMeteoRainClient(String baseUrl, String apiKey, Clock clock) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.clock = clock;
    }

    @Override
    public Map<LocalDate, Double> daily(double lat, double lon, ZoneId zone, int pastDays) {
        String url = baseUrl + "?latitude=" + lat + "&longitude=" + lon + "&daily=precipitation_sum&past_days="
                + pastDays + "&forecast_days=1&timezone=" + URLEncoder.encode(zone.getId(), StandardCharsets.UTF_8)
                + (apiKey.isBlank() ? "" : "&apikey=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8));
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("rain history: HTTP " + response.statusCode());
            }
            return parse(json.readTree(response.body()), LocalDate.now(clock.withZone(zone)));
        } catch (IOException e) {
            throw new IllegalStateException("rain history: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("rain history: interrupted");
        }
    }

    static Map<LocalDate, Double> parse(JsonNode root, LocalDate today) {
        JsonNode dates = root.path("daily").path("time");
        JsonNode rain = root.path("daily").path("precipitation_sum");
        if (!dates.isArray() || !rain.isArray()) throw new IllegalStateException("rain history: unexpected answer");
        Map<LocalDate, Double> out = new LinkedHashMap<>();
        for (int i = 0; i < dates.size(); i++) {
            LocalDate date = LocalDate.parse(dates.get(i).asText());
            JsonNode value = rain.path(i);
            if (date.isBefore(today) && value.isNumber() && value.asDouble() >= 0) out.put(date, value.asDouble());
        }
        return out;
    }
}
