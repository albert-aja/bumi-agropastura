package com.bumi.agropastura.weather;

import com.bumi.agropastura.weather.WeatherProvider.DailyWeather;
import com.bumi.agropastura.weather.WeatherProvider.HourlyWeather;
import com.bumi.agropastura.weather.WeatherProvider.Location;
import com.bumi.agropastura.weather.WeatherProvider.WeatherBundle;
import com.bumi.agropastura.weather.WeatherProvider.WeatherProviderException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class OpenMeteoParserTest {

    private static final String BODY = """
            {"daily":{"time":["2026-03-09","2026-03-10"],
              "precipitation_sum":[4.2,0.0],
              "precipitation_probability_max":[80,null],
              "temperature_2m_max":[31.4,"NaN"],
              "temperature_2m_min":[22.1,-1.5],
              "relative_humidity_2m_mean":[84],
              "wind_speed_10m_max":[12.5,-3],
              "weather_code":[61,3]}}
            """;

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private static List<DailyWeather> parse(String json) throws IOException {
        return OpenMeteoWeatherProvider.parse(new ObjectMapper().readTree(json));
    }

    @Test
    void normalDay_isReadInFull() throws IOException {
        DailyWeather d = parse(BODY).get(0);
        assertEquals(LocalDate.of(2026, 3, 9), d.date());
        assertEquals(new BigDecimal("4.20"), d.rainMm());
        assertEquals(80, d.rainProbPct());
        assertEquals(new BigDecimal("31.40"), d.tempMaxC());
        assertEquals(new BigDecimal("22.10"), d.tempMinC());
        assertEquals(new BigDecimal("84.00"), d.rhMeanPct());
        assertEquals(new BigDecimal("12.50"), d.windMaxKmh());
        assertEquals(61, d.weatherCode());
    }

    @Test
    void whatTheApiOmits_isNullNeverZero() throws IOException {
        DailyWeather d = parse(BODY).get(1);
        assertEquals(new BigDecimal("0.00"), d.rainMm(), "a real zero stays zero");
        assertNull(d.rainProbPct(), "null element");
        assertNull(d.tempMaxC(), "text instead of a number");
        assertNull(d.rhMeanPct(), "array shorter than time");
        assertNull(d.et0Mm(), "whole array omitted");
        assertNull(d.windMaxKmh(), "impossible negative");
        assertEquals(new BigDecimal("-1.50"), d.tempMinC(), "cold is possible");
    }

    @Test
    void bodyWithoutDays_isAnError() {
        assertThrows(WeatherProviderException.class, () -> parse("{\"error\":true}"));
        assertThrows(WeatherProviderException.class, () -> parse("{\"daily\":{\"time\":[\"soon\"]}}"));
    }

    private OpenMeteoWeatherProvider serve(int status, String body, long delayMs, AtomicReference<String> query)
            throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/forecast", ex -> {
            if (query != null) query.set(ex.getRequestURI().getQuery());
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        return new OpenMeteoWeatherProvider("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/forecast",
                "secret-key", Duration.ofSeconds(2), Duration.ofMillis(1500));
    }

    private static final Location FARM = new Location(new BigDecimal("-6.915000"), new BigDecimal("107.600000"),
            null, "Asia/Jakarta");

    private static final String HOURLY_BODY = """
            {"daily":{"time":["2026-03-09","2026-03-10"],
              "precipitation_sum":[4.2,0.0],
              "precipitation_probability_max":[80,null],
              "temperature_2m_max":[31.4,"NaN"],
              "temperature_2m_min":[22.1,-1.5],
              "relative_humidity_2m_mean":[84],
              "wind_speed_10m_max":[12.5,-3],
              "weather_code":[61,3]},
             "hourly":{"time":["2026-03-10T07:00","2026-03-10T08:00"],
              "precipitation":[0.0,1.25],
              "precipitation_probability":[null,75],
              "wind_speed_10m":[8.5,-1]}}
            """;

    @Test
    void parseBundle_convertsLocalHoursToUtcAndKeepsMissingNull() throws IOException {
        WeatherBundle bundle = OpenMeteoWeatherProvider.parseBundle(
                new ObjectMapper().readTree(HOURLY_BODY), ZoneId.of("Asia/Jakarta"));
        assertEquals(2, bundle.days().size());
        assertEquals(2, bundle.hours().size());

        HourlyWeather h0 = bundle.hours().get(0);
        assertEquals(OffsetDateTime.of(2026, 3, 10, 0, 0, 0, 0, ZoneOffset.UTC), h0.time());
        assertEquals(new BigDecimal("0.00"), h0.rainMm(), "real zero stays zero");
        assertNull(h0.rainProbPct(), "null element stays null");
        assertEquals(new BigDecimal("8.50"), h0.windKmh());

        HourlyWeather h1 = bundle.hours().get(1);
        assertEquals(OffsetDateTime.of(2026, 3, 10, 1, 0, 0, 0, ZoneOffset.UTC), h1.time());
        assertEquals(new BigDecimal("1.25"), h1.rainMm());
        assertEquals(75, h1.rainProbPct());
        assertNull(h1.windKmh(), "impossible negative stays null");
    }

    @Test
    void parseBundle_omittedHourlyReturnsEmptyList_andBadHourlyTimeErrors() throws IOException {
        WeatherBundle dailyOnly = OpenMeteoWeatherProvider.parseBundle(
                new ObjectMapper().readTree(BODY), ZoneId.of("Asia/Jakarta"));
        assertEquals(2, dailyOnly.days().size());
        assertTrue(dailyOnly.hours().isEmpty());

        String badTime = """
                {"daily":{"time":["2026-03-10"]},
                 "hourly":{"time":["later"]}}
                """;
        assertThrows(WeatherProviderException.class, () -> OpenMeteoWeatherProvider.parseBundle(
                new ObjectMapper().readTree(badTime), ZoneId.of("Asia/Jakarta")));
    }

    @Test
    void fetch_asksForYesterdayAndSevenDays_inTheFarmsZone() throws IOException {
        AtomicReference<String> query = new AtomicReference<>();
        assertEquals(2, serve(200, HOURLY_BODY, 0, query).fetch(FARM).size());
        for (String part : List.of("latitude=-6.915000", "longitude=107.600000", "timezone=Asia/Jakarta",
                "past_days=1", "forecast_days=7", "et0_fao_evapotranspiration",
                "hourly=precipitation,precipitation_probability,wind_speed_10m", "apikey=secret-key"))
            assertTrue(query.get().contains(part), part + " in " + query.get());
        assertFalse(query.get().contains("elevation"), "no elevation, none sent");
    }

    private static void assertSafeError(OpenMeteoWeatherProvider p, String expected) {
        String message = assertThrows(WeatherProviderException.class, () -> p.fetch(FARM)).getMessage();
        assertEquals(expected, message);
    }

    @Test
    void httpError_isReportedWithoutUrlOrKey() throws IOException {
        assertSafeError(serve(500, "{}", 0, null), "weather service returned HTTP 500");
    }

    @Test
    void malformedBody_isAnError() throws IOException {
        assertSafeError(serve(200, "<html>", 0, null), "weather service sent an unreadable answer");
    }

    @Test
    void slowServer_timesOut() throws IOException {
        assertSafeError(serve(200, BODY, 3000, null), "weather service timed out");
    }
}
