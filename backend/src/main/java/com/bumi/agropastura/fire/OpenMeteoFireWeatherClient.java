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
import java.time.*;
import java.util.*;

/** Open-Meteo hourly weather at 12:00 local time and 24-hour precipitation ending at noon. */
class OpenMeteoFireWeatherClient implements FireWeatherClient {

    private final String baseUrl;
    private final String apiKey;
    private final Clock clock;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json = new ObjectMapper();

    OpenMeteoFireWeatherClient(String baseUrl, String apiKey, Clock clock) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.clock = clock;
    }

    @Override
    public Map<LocalDate, FireWeatherIndex.Weather> noon(double lat, double lon, ZoneId zone, int pastDays) {
        // Request one extra past day so the first target day has all 24 hourly rain values ending at noon.
        int fetchDays = Math.min(92, Math.max(1, pastDays + 1));
        String url = baseUrl + "?latitude=" + lat + "&longitude=" + lon
                + "&hourly=temperature_2m,relative_humidity_2m,wind_speed_10m,precipitation"
                + "&wind_speed_unit=kmh&past_days=" + fetchDays + "&forecast_days=1&timezone="
                + URLEncoder.encode(zone.getId(), StandardCharsets.UTF_8)
                + (apiKey.isBlank() ? "" : "&apikey=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8));
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("fire weather: HTTP " + response.statusCode());
            }
            return parse(json.readTree(response.body()), ZonedDateTime.now(clock.withZone(zone)), pastDays);
        } catch (IOException e) {
            throw new IllegalStateException("fire weather: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("fire weather: interrupted");
        }
    }

    static Map<LocalDate, FireWeatherIndex.Weather> parse(JsonNode root, ZonedDateTime nowLocal, int pastDays) {
        JsonNode hourly = root.path("hourly");
        JsonNode times = hourly.path("time");
        JsonNode temps = hourly.path("temperature_2m");
        JsonNode rhs = hourly.path("relative_humidity_2m");
        JsonNode winds = hourly.path("wind_speed_10m");
        JsonNode precs = hourly.path("precipitation");
        if (!times.isArray() || !temps.isArray() || !rhs.isArray() || !winds.isArray() || !precs.isArray()) {
            throw new IllegalStateException("fire weather: unexpected answer");
        }

        Map<LocalDateTime, Integer> index = new HashMap<>();
        Set<LocalDate> dates = new TreeSet<>();
        for (int i = 0; i < times.size(); i++) {
            LocalDateTime dt = LocalDateTime.parse(times.get(i).asText());
            index.put(dt, i);
            dates.add(dt.toLocalDate());
        }

        LocalDate today = nowLocal.toLocalDate();
        LocalDate earliest = today.minusDays(pastDays);
        // Keep today only after 13:00 local time so forecast values are never stored as observed.
        LocalDate latest = nowLocal.getHour() >= 13 ? today : today.minusDays(1);

        Map<LocalDate, FireWeatherIndex.Weather> out = new TreeMap<>();
        for (LocalDate d : dates) {
            if (d.isBefore(earliest) || d.isAfter(latest)) continue;
            LocalDateTime noon = d.atTime(12, 0);
            Integer ni = index.get(noon);
            if (ni == null) continue;
            Double temp = num(temps, ni);
            Double rh = num(rhs, ni);
            Double wind = num(winds, ni);
            if (temp == null || rh == null || wind == null) continue;

            double rain24 = 0.0;
            boolean complete = true;
            for (int h = 0; h < 24; h++) {
                Integer hi = index.get(noon.minusHours(h));
                Double p = hi == null ? null : num(precs, hi);
                if (p == null || p < 0) {
                    complete = false;
                    break;
                }
                rain24 += p;
            }
            if (!complete) continue;
            out.put(d, new FireWeatherIndex.Weather(temp, rh, wind, rain24));
        }
        return out;
    }

    private static Double num(JsonNode arr, int i) {
        JsonNode n = arr.path(i);
        return n.isNumber() && Double.isFinite(n.asDouble()) ? n.asDouble() : null;
    }
}
