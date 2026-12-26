package com.bumi.agropastura.fire;

import com.bumi.agropastura.service.ModuleConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class FireWeatherSyncTest extends FireTestBase {

    @Autowired FireWeatherSyncService syncService;
    @Autowired RainSyncService rainService;
    @Autowired HotspotSyncService hotspotService;
    @Autowired ModuleConfigService modules;

    private static JsonNode hourlyPayload(LocalDate startDate, int numDays,
                                          Double missingRainAtHourOfLastDay) {
        ObjectMapper om = new ObjectMapper();
        ObjectNode root = om.createObjectNode();
        ObjectNode hourly = root.putObject("hourly");
        ArrayNode times = hourly.putArray("time");
        ArrayNode temps = hourly.putArray("temperature_2m");
        ArrayNode rhs = hourly.putArray("relative_humidity_2m");
        ArrayNode winds = hourly.putArray("wind_speed_10m");
        ArrayNode precs = hourly.putArray("precipitation");

        for (int d = 0; d < numDays; d++) {
            LocalDate date = startDate.plusDays(d);
            for (int h = 0; h < 24; h++) {
                times.add(LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), h, 0).toString());
                temps.add(h == 12 ? 31.5 : 26.0);
                rhs.add(h == 12 ? 55.0 : 80.0);
                winds.add(h == 12 ? 12.0 : 5.0);
                if (d == numDays - 1 && missingRainAtHourOfLastDay != null && h == missingRainAtHourOfLastDay.intValue()) {
                    precs.addNull();
                } else {
                    precs.add(0.5); // 24 * 0.5 = 12.0 mm over 24h ending at noon
                }
            }
        }
        return root;
    }

    @Test
    void parserExtractsNoonAndTwentyFourHourRainAndDropsMissingOrFutureToday() {
        ZoneId zone = ZoneId.of("Asia/Jakarta");
        JsonNode root = hourlyPayload(LocalDate.of(2026, 9, 8), 3, null);

        // At 12:59 local on Sep 10, today is NOT included yet
        ZonedDateTime beforeOne = ZonedDateTime.of(2026, 9, 10, 12, 59, 0, 0, zone);
        Map<LocalDate, FireWeatherIndex.Weather> resBefore = OpenMeteoFireWeatherClient.parse(root, beforeOne, 5);
        assertEquals(List.of(LocalDate.of(2026, 9, 9)), resBefore.keySet().stream().toList());
        FireWeatherIndex.Weather w = resBefore.get(LocalDate.of(2026, 9, 9));
        assertEquals(31.5, w.tempC(), 1e-6);
        assertEquals(55.0, w.rhPct(), 1e-6);
        assertEquals(12.0, w.windKmh(), 1e-6);
        assertEquals(12.0, w.rain24Mm(), 1e-6);

        // At 13:00 local on Sep 10, today IS included
        ZonedDateTime atOne = ZonedDateTime.of(2026, 9, 10, 13, 0, 0, 0, zone);
        Map<LocalDate, FireWeatherIndex.Weather> resAfter = OpenMeteoFireWeatherClient.parse(root, atOne, 5);
        assertEquals(List.of(LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 10)),
                resAfter.keySet().stream().toList());

        // Missing any hourly rain value drops that day
        JsonNode missing = hourlyPayload(LocalDate.of(2026, 9, 8), 3, 10.0);
        Map<LocalDate, FireWeatherIndex.Weather> resMissing = OpenMeteoFireWeatherClient.parse(missing, atOne, 5);
        assertEquals(List.of(LocalDate.of(2026, 9, 9)), resMissing.keySet().stream().toList());
    }

    @Test
    void firstRunAsksFor92DaysAndLaterRunAsksAtLeast3AndRecomputesForward() {
        LocalDate d1 = LocalDate.of(2026, 9, 7);
        LocalDate d2 = LocalDate.of(2026, 9, 8);
        LocalDate d3 = LocalDate.of(2026, 9, 9);
        fireWeather.days.put(d1, new FireWeatherIndex.Weather(30, 60, 10, 0));
        fireWeather.days.put(d2, new FireWeatherIndex.Weather(31, 55, 12, 0));
        fireWeather.days.put(d3, new FireWeatherIndex.Weather(32, 50, 14, 0));

        syncService.sync(farm.getId());
        assertEquals(List.of(92), fireWeather.asked);

        double fwi1Before = jdbc.queryForObject(
                "select fwi from fire_weather_days where farm_id = ? and weather_date = ?",
                Double.class, farm.getId(), d1);
        double fwi3Before = jdbc.queryForObject(
                "select fwi from fire_weather_days where farm_id = ? and weather_date = ?",
                Double.class, farm.getId(), d3);

        // Change day 2 weather (heavy rain) -> day 2 and day 3 recompute, day 1 untouched
        fireWeather.asked.clear();
        fireWeather.days.put(d2, new FireWeatherIndex.Weather(26, 90, 4, 40));
        syncService.sync(farm.getId());
        assertEquals(1, fireWeather.asked.size());
        assertTrue(fireWeather.asked.get(0) >= 3);

        double fwi1After = jdbc.queryForObject(
                "select fwi from fire_weather_days where farm_id = ? and weather_date = ?",
                Double.class, farm.getId(), d1);
        double fwi3After = jdbc.queryForObject(
                "select fwi from fire_weather_days where farm_id = ? and weather_date = ?",
                Double.class, farm.getId(), d3);

        assertEquals(fwi1Before, fwi1After, 1e-6);
        assertTrue(fwi3After < fwi3Before);
    }

    @Test
    void missingDayRestartsChainWithNewChainStartAndSettlingLasts52Days() {
        LocalDate d1 = LocalDate.of(2026, 9, 1);
        LocalDate d2 = LocalDate.of(2026, 9, 2);
        // Gap on Sep 3
        LocalDate d4 = LocalDate.of(2026, 9, 4);
        fireWeather.days.put(d1, new FireWeatherIndex.Weather(31, 55, 12, 0));
        fireWeather.days.put(d2, new FireWeatherIndex.Weather(31, 55, 12, 0));
        fireWeather.days.put(d4, new FireWeatherIndex.Weather(31, 55, 12, 0));

        syncService.sync(farm.getId());

        LocalDate c1 = jdbc.queryForObject(
                "select chain_start from fire_weather_days where farm_id = ? and weather_date = ?",
                LocalDate.class, farm.getId(), d1);
        LocalDate c2 = jdbc.queryForObject(
                "select chain_start from fire_weather_days where farm_id = ? and weather_date = ?",
                LocalDate.class, farm.getId(), d2);
        LocalDate c4 = jdbc.queryForObject(
                "select chain_start from fire_weather_days where farm_id = ? and weather_date = ?",
                LocalDate.class, farm.getId(), d4);
        double fwi1 = jdbc.queryForObject(
                "select fwi from fire_weather_days where farm_id = ? and weather_date = ?",
                Double.class, farm.getId(), d1);
        double fwi4 = jdbc.queryForObject(
                "select fwi from fire_weather_days where farm_id = ? and weather_date = ?",
                Double.class, farm.getId(), d4);

        assertEquals(d1, c1);
        assertEquals(d1, c2);
        assertEquals(d4, c4);
        assertEquals(fwi1, fwi4, 0.01); // both started from START under identical weather & equatorial factors

        assertTrue(FireWeatherSyncService.isSettling(d4, d4));
        assertTrue(FireWeatherSyncService.isSettling(d4, d4.plusDays(51)));
        assertFalse(FireWeatherSyncService.isSettling(d4, d4.plusDays(52)));
    }

    @Test
    void farmWithoutCoordinatesWritesNothingAndSkipsClient() {
        fireWeather.days.put(LocalDate.of(2026, 9, 9), new FireWeatherIndex.Weather(30, 60, 10, 0));
        syncService.sync(bare.getId());
        assertTrue(fireWeather.asked.isEmpty());
        Integer rows = jdbc.queryForObject("select count(*) from fire_weather_days where farm_id = ?",
                Integer.class, bare.getId());
        assertEquals(0, rows);
    }

    @Test
    void workerWeatherFailureDoesNotStopRainSync() {
        rain.days.put(LocalDate.of(2026, 9, 9), 5.0);
        fireWeather.failing = true;
        FireSyncWorker worker = new FireSyncWorker(farms, modules, rainService, syncService, hotspotService, true, true);
        assertDoesNotThrow(worker::scheduledRain);
        Integer rainRows = jdbc.queryForObject("select count(*) from fire_rain_days where farm_id = ?",
                Integer.class, farm.getId());
        assertEquals(1, rainRows);
    }
}

