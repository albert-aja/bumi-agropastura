package com.bumi.agropastura.iot;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class SensorViewApiTest extends SensorViewApiBase {

    private JsonNode cards() throws Exception {
        var res = mvc.perform(get("/api/v1/farms/" + farm.getId() + "/sensors")
                .with(jwt().jwt(j -> j.subject(operator.toString())))).andReturn().getResponse();
        assertEquals(200, res.getStatus(), res.getContentAsString());
        return json.readTree(res.getContentAsString());
    }

    private static JsonNode byName(JsonNode cards, String name) {
        for (JsonNode c : cards) if (name.equals(c.get("name").asText())) return c;
        return null;
    }

    private static JsonNode channel(JsonNode card, String channel) {
        for (JsonNode r : card.get("readings")) if (channel.equals(r.get("channel").asText())) return r;
        return null;
    }
    @Test
    void aFreshDoorDoesNotHideASilentThermometer() throws Exception {
        UUID d = sensor(farm, "COLD_ROOM_SENSOR", "cold_room", place("cold_rooms", farm, "Milk"));
        reading(farm, d, "door_open", 0, min(5));
        JsonNode never = byName(cards(), "Milk");
        assertEquals("none", never.get("level").asText());
        assertTrue(never.get("missing").asBoolean());

        reading(farm, d, "temp_c", 4, Duration.ofHours(5));
        JsonNode stale = byName(cards(), "Milk");
        assertEquals("none", stale.get("level").asText());
        assertTrue(stale.get("missing").asBoolean());

        reading(farm, d, "door_open", 1, min(1));
        assertEquals("warning", byName(cards(), "Milk").get("level").asText());

        reading(farm, d, "door_open", 0, min(0));
        reading(farm, d, "temp_c", 4, min(1));
        JsonNode fine = byName(cards(), "Milk");
        assertEquals("ok", fine.get("level").asText());
        assertFalse(fine.get("missing").asBoolean());
    }

    @Test
    void newestReadingPerChannel() throws Exception {
        UUID room = place("cold_rooms", farm, "Milk");
        UUID d = sensor(farm, "COLD_ROOM_SENSOR", "cold_room", room);
        reading(farm, d, "temp_c", 9, min(10));
        reading(farm, d, "temp_c", 4, min(5));
        reading(farm, d, "door_open", 0, min(5));
        JsonNode card = byName(cards(), "Milk");
        assertEquals("cold_room", card.get("targetType").asText());
        assertEquals(room.toString(), card.get("targetId").asText());
        assertEquals(1, card.get("sensors").asInt());
        JsonNode temp = channel(card, "temp_c");
        assertEquals(4.0, temp.get("value").asDouble());
        assertEquals("ok", temp.get("level").asText());
        assertEquals("value", temp.get("kind").asText());
        assertFalse(temp.get("stale").asBoolean());
        assertEquals("ok", card.get("level").asText());
    }

    @Test
    void staleReadingHasNoLevel_andPlaceIsNone() throws Exception {
        UUID d = sensor(farm, "COLD_ROOM_SENSOR", "cold_room", place("cold_rooms", farm, "Milk"));
        reading(farm, d, "temp_c", 20, Duration.ofHours(5));
        JsonNode card = byName(cards(), "Milk");
        assertTrue(channel(card, "temp_c").get("stale").asBoolean());
        assertEquals("none", channel(card, "temp_c").get("level").asText());
        assertEquals("none", card.get("level").asText());
    }

    @Test
    void worstFreshSensorWins() throws Exception {
        UUID room = place("cold_rooms", farm, "Milk");
        reading(farm, sensor(farm, "COLD_ROOM_SENSOR", "cold_room", room), "temp_c", 4, min(1));
        reading(farm, sensor(farm, "COLD_ROOM_SENSOR", "cold_room", room), "temp_c", 9, min(5));
        JsonNode card = byName(cards(), "Milk");
        assertEquals(9.0, channel(card, "temp_c").get("value").asDouble());
        assertEquals("critical", card.get("level").asText());
        assertEquals(2, card.get("sensors").asInt());
    }

    @Test
    void summedChannelIsTodaysTotalInFarmTimezone() throws Exception {
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?", farm.getId());
        UUID zone = place("inv_warehouses", farm, "Shed");
        UUID d = sensor(farm, "RAIN_GAUGE", "warehouse", zone);
        reading(farm, d, "gauge_rain_mm", 7, min(30)); // 23:50 yesterday, local
        reading(farm, d, "gauge_rain_mm", 2, min(10)); // 00:10 today
        reading(farm, d, "gauge_rain_mm", 1, min(5));
        JsonNode rain = channel(byName(cards(), "Shed"), "gauge_rain_mm");
        assertEquals(3.0, rain.get("value").asDouble());
        assertEquals("total", rain.get("kind").asText());
    }

    @Test
    void tankAndColdRoomWithoutSensorStillListed_otherPlacesNot() throws Exception {
        place("tanks", farm, "Upper");
        place("cold_rooms", farm, "Milk");
        place("inv_warehouses", farm, "Shed");
        JsonNode cards = cards();
        assertEquals(0, byName(cards, "Upper").get("sensors").asInt());
        assertEquals(0, byName(cards, "Upper").get("readings").size());
        assertEquals("none", byName(cards, "Milk").get("level").asText());
        assertNull(byName(cards, "Shed"));
    }

    @Test
    void batteryAndMissingReadingsNotListed() throws Exception {
        UUID d = sensor(farm, "COLD_ROOM_SENSOR", "cold_room", place("cold_rooms", farm, "Milk"));
        reading(farm, d, "battery_v", 3.9, min(5));
        jdbc.update("insert into telemetry_readings(farm_id, device_id, channel, ts, source, quality) " +
                "values (?, ?, 'temp_c', ?::timestamptz, 'simulated', 'missing')", farm.getId(), d, NOW.toString());
        JsonNode card = byName(cards(), "Milk");
        assertEquals(0, card.get("readings").size());
        assertEquals(1, card.get("sensors").asInt());
    }

    @Test
    void readingsFromBeforeTheSensorWasMovedHereAreNotShown() throws Exception {
        UUID d = sensor(farm, "COLD_ROOM_SENSOR", "cold_room", place("cold_rooms", farm, "Milk"));
        jdbc.update("update device_attachments set valid_during = tstzrange(?::timestamptz, null) where device_id = ?",
                NOW.minus(min(3)).toString(), d);
        reading(farm, d, "temp_c", 20, min(5));
        assertEquals(0, byName(cards(), "Milk").get("readings").size());
    }

    @Test
    void retiredSensorsAndOtherFarmsAbsent() throws Exception {
        UUID d = sensor(farm, "COLD_ROOM_SENSOR", "cold_room", place("cold_rooms", farm, "Milk"));
        jdbc.update("update devices set status = 'retired' where id = ?", d);
        place("tanks", farm2, "Theirs");
        JsonNode cards = cards();
        assertEquals(0, byName(cards, "Milk").get("sensors").asInt());
        assertNull(byName(cards, "Theirs"));
    }

    @Test
    void notAMemberOfTheFarmGets403() throws Exception {
        assertEquals(403, mvc.perform(get("/api/v1/farms/" + farm.getId() + "/sensors")
                .with(jwt().jwt(j -> j.subject(stranger.toString())))).andReturn().getResponse().getStatus());
    }
}
