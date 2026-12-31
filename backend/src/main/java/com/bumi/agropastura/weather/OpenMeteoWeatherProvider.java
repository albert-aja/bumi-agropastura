package com.bumi.agropastura.weather;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Open-Meteo daily and hourly forecast: one request gives yesterday, the next seven days, and hourly data. */
public class OpenMeteoWeatherProvider implements WeatherProvider {

    private static final String DAILY = "precipitation_sum,precipitation_probability_max,temperature_2m_max,"
            + "temperature_2m_min,relative_humidity_2m_mean,wind_speed_10m_max,et0_fao_evapotranspiration,weather_code";
    private static final String HOURLY = "precipitation,precipitation_probability,wind_speed_10m";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String baseUrl;
    private final String apiKey;
    private final Duration readTimeout;
    private final HttpClient http;

    public OpenMeteoWeatherProvider(String baseUrl, String apiKey, Duration connectTimeout, Duration readTimeout) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.readTimeout = readTimeout;
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
    }

    @Override
    public String name() {
        return "open_meteo";
    }

    @Override
    public List<DailyWeather> fetch(Location at) {
        return fetchBundle(at).days();
    }

    @Override
    public List<DailyWeather> fetch(Location at, LocalDate startDate, LocalDate endDate) {
        return fetchBundle(at, startDate, endDate).days();
    }

    @Override
    public WeatherBundle fetchBundle(Location at) {
        StringBuilder url = baseUrl(at)
                .append("&past_days=1&forecast_days=7&daily=").append(DAILY)
                .append("&hourly=").append(HOURLY);
        return executeBundle(url, ZoneId.of(at.timezone()));
    }

    @Override
    public WeatherBundle fetchBundle(Location at, LocalDate startDate, LocalDate endDate) {
        StringBuilder url = baseUrl(at)
                .append("&start_date=").append(startDate)
                .append("&end_date=").append(endDate)
                .append("&daily=").append(DAILY)
                .append("&hourly=").append(HOURLY);
        return executeBundle(url, ZoneId.of(at.timezone()));
    }

    private StringBuilder baseUrl(Location at) {
        StringBuilder url = new StringBuilder(baseUrl)
                .append("?latitude=").append(at.latitude().toPlainString())
                .append("&longitude=").append(at.longitude().toPlainString())
                .append("&timezone=").append(URLEncoder.encode(at.timezone(), StandardCharsets.UTF_8));
        if (at.elevationM() != null) url.append("&elevation=").append(at.elevationM().toPlainString());
        if (apiKey != null && !apiKey.isBlank())
            url.append("&apikey=").append(URLEncoder.encode(apiKey, StandardCharsets.UTF_8));
        return url;
    }

    private WeatherBundle executeBundle(StringBuilder url, ZoneId zone) {
        try {
            HttpResponse<String> res = http.send(
                    HttpRequest.newBuilder(URI.create(url.toString())).timeout(readTimeout).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200)
                throw new WeatherProviderException("weather service returned HTTP " + res.statusCode());
            return parseBundle(JSON.readTree(res.body()), zone);
        } catch (HttpTimeoutException e) {
            throw new WeatherProviderException("weather service timed out");
        } catch (com.fasterxml.jackson.core.JacksonException e) {
            throw new WeatherProviderException("weather service sent an unreadable answer");
        } catch (IOException e) {
            throw new WeatherProviderException("weather service could not be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WeatherProviderException("weather request was interrupted");
        }
    }

    static WeatherBundle parseBundle(JsonNode root, ZoneId zone) {
        List<DailyWeather> days = parse(root);
        JsonNode hourly = root.path("hourly");
        JsonNode time = hourly.path("time");
        if (!time.isArray() || time.isEmpty()) {
            return new WeatherBundle(days, List.of());
        }
        List<HourlyWeather> hours = new ArrayList<>(time.size());
        for (int i = 0; i < time.size(); i++) {
            LocalDateTime local;
            try {
                local = LocalDateTime.parse(time.get(i).asText());
            } catch (DateTimeParseException e) {
                throw new WeatherProviderException("weather service sent an unreadable hourly time");
            }
            hours.add(new HourlyWeather(
                    local.atZone(zone).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC),
                    number(hourly, "precipitation", i, 0, 100_000),
                    whole(hourly, "precipitation_probability", i, 0, 100),
                    number(hourly, "wind_speed_10m", i, 0, 500)));
        }
        return new WeatherBundle(days, hours);
    }

    static List<DailyWeather> parse(JsonNode root) {
        JsonNode daily = root.path("daily");
        JsonNode time = daily.path("time");
        if (!time.isArray() || time.isEmpty())
            throw new WeatherProviderException("weather service sent no daily values");
        List<DailyWeather> out = new ArrayList<>(time.size());
        for (int i = 0; i < time.size(); i++) {
            LocalDate date;
            try {
                date = LocalDate.parse(time.get(i).asText());
            } catch (DateTimeParseException e) {
                throw new WeatherProviderException("weather service sent an unreadable date");
            }
            out.add(new DailyWeather(date,
                    number(daily, "precipitation_sum", i, 0, 100_000),
                    whole(daily, "precipitation_probability_max", i, 0, 100),
                    number(daily, "temperature_2m_max", i, -90, 70),
                    number(daily, "temperature_2m_min", i, -90, 70),
                    number(daily, "relative_humidity_2m_mean", i, 0, 100),
                    number(daily, "wind_speed_10m_max", i, 0, 500),
                    number(daily, "et0_fao_evapotranspiration", i, 0, 100),
                    whole(daily, "weather_code", i, 0, 999)));
        }
        return out;
    }

    /** null for an omitted array, a null or non-numeric element, or a value that cannot be real. */
    private static BigDecimal number(JsonNode daily, String name, int i, double min, double max) {
        JsonNode v = daily.path(name).path(i);
        if (!v.isNumber() || v.doubleValue() < min || v.doubleValue() > max) return null;
        return v.decimalValue().setScale(2, RoundingMode.HALF_UP);
    }

    private static Integer whole(JsonNode daily, String name, int i, int min, int max) {
        BigDecimal v = number(daily, name, i, min, max);
        return v == null ? null : v.setScale(0, RoundingMode.HALF_UP).intValue();
    }
}
