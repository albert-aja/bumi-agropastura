package com.bumi.agropastura.iot;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Same farm, clock and fixtures as the cards test. */
class SensorHistoryApiTest extends SensorViewApiBase {

    private void feature(UUID target, String type, String channel, String period, String start, Double mean, Double min,
                         Double max, Double sum, Double above, int revision, boolean current) {
        jdbc.update("insert into telemetry_features(farm_id, subject_type, subject_id, channel, period_type, " +
                        "period_start, period_end, revision, is_current, mean_value, min_value, max_value, sum_value, " +
                        "time_above_min, quality) values (?, ?, ?, ?, ?, ?::timestamptz, ?::timestamptz + interval '1 hour', " +
                        "?, ?, ?, ?, ?, ?, ?, ?)",
                farm.getId(), type, target, channel, period, start, start, revision, current, mean, min, max, sum, above,
                mean == null && sum == null ? "missing" : "measured");
    }

    private int status(String path) throws Exception {
        return mvc.perform(get("/api/v1/farms/" + farm.getId() + "/sensors/" + path)
                .with(jwt().jwt(j -> j.subject(operator.toString())))).andReturn().getResponse().getStatus();
    }

    private JsonNode history(String path) throws Exception {
        var res = mvc.perform(get("/api/v1/farms/" + farm.getId() + "/sensors/" + path)
                .with(jwt().jwt(j -> j.subject(operator.toString())))).andReturn().getResponse();
        assertEquals(200, res.getStatus(), res.getContentAsString());
        return json.readTree(res.getContentAsString());
    }

    private static JsonNode point(JsonNode history, String start) {
        for (JsonNode p : history.get("points"))
            if (Instant.parse(p.get("start").asText()).equals(Instant.parse(start))) return p;
        return null;
    }

    private UUID room() {
        UUID room = place("cold_rooms", farm, "Milk");
        sensor(farm, "COLD_ROOM_SENSOR", "cold_room", room);
        return room;
    }

    @Test
    void hourlyFor24h_currentRevisionOnly_gapIsNull() throws Exception {
        UUID room = room();
        feature(room, "cold_room", "temp_c", "hour", "2026-03-09T15:00:00Z", 9.0, 8.0, 10.0, null, null, 1, false);
        feature(room, "cold_room", "temp_c", "hour", "2026-03-09T15:00:00Z", 4.0, 3.0, 5.0, null, null, 2, true);
        feature(room, "cold_room", "temp_c", "hour", "2026-03-09T14:00:00Z", null, null, null, null, null, 1, true);
        JsonNode h = history("cold_room/" + room + "/history?channel=temp_c&range=24h");
        assertEquals("hour", h.get("period").asText());
        assertEquals("value", h.get("kind").asText());
        assertEquals(24, h.get("points").size());
        assertEquals(4.0, point(h, "2026-03-09T15:00:00Z").get("mean").asDouble());
        assertEquals(3.0, point(h, "2026-03-09T15:00:00Z").get("min").asDouble());
        assertEquals(5.0, point(h, "2026-03-09T15:00:00Z").get("max").asDouble());
        assertTrue(point(h, "2026-03-09T14:00:00Z").get("mean").isNull());
        assertTrue(point(h, "2026-03-09T13:00:00Z").get("mean").isNull());
        // the hour still running is not a point
        assertNull(point(h, "2026-03-09T17:00:00Z"));
        assertNotNull(point(h, "2026-03-09T16:00:00Z"));
        assertEquals(168, history("cold_room/" + room + "/history?channel=temp_c&range=7d").get("points").size());
    }

    @Test
    void dailyFor30d_usesFarmDays() throws Exception {
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?", farm.getId());
        UUID room = room();
        feature(room, "cold_room", "temp_c", "day", "2026-03-08T17:00:00Z", 4.0, 3.0, 5.0, null, null, 1, true);
        JsonNode h = history("cold_room/" + room + "/history?channel=temp_c&range=30d");
        assertEquals("day", h.get("period").asText());
        assertEquals(30, h.get("points").size());
        assertEquals(4.0, point(h, "2026-03-08T17:00:00Z").get("mean").asDouble());
    }

    @Test
    void totalAndFlagShapes_missingMinMaxStayNull() throws Exception {
        UUID room = room();
        feature(room, "cold_room", "door_open", "hour", "2026-03-09T15:00:00Z", 0.2, null, null, null, 12.0, 1, true);
        JsonNode door = history("cold_room/" + room + "/history?channel=door_open&range=24h");
        assertEquals("flag", door.get("kind").asText());
        JsonNode p = point(door, "2026-03-09T15:00:00Z");
        assertEquals(12.0, p.get("minutesOn").asDouble());
        assertTrue(p.get("min").isNull());
        assertTrue(p.get("total").isNull());

        UUID shed = place("inv_warehouses", farm, "Shed");
        sensor(farm, "RAIN_GAUGE", "warehouse", shed);
        feature(shed, "warehouse", "gauge_rain_mm", "hour", "2026-03-09T15:00:00Z", null, null, null, 6.0, null, 1, true);
        JsonNode rain = history("warehouse/" + shed + "/history?channel=gauge_rain_mm&range=24h");
        assertEquals("total", rain.get("kind").asText());
        assertEquals(6.0, point(rain, "2026-03-09T15:00:00Z").get("total").asDouble());
        assertTrue(point(rain, "2026-03-09T15:00:00Z").get("mean").isNull());
    }

    @Test
    void badRangeOrChannelIs400_foreignTargetIs403() throws Exception {
        UUID room = room();
        assertEquals(400, status("cold_room/" + room + "/history?channel=temp_c&range=1y"));
        assertEquals(400, status("cold_room/" + room + "/history?channel=nope&range=24h"));
        assertEquals(400, status("cold_room/" + room + "/history?channel=battery_v&range=24h"));
        UUID theirs = place("cold_rooms", farm2, "Theirs");
        assertEquals(403, status("cold_room/" + theirs + "/history?channel=temp_c&range=24h"));
        assertEquals(403, status("cold_room/" + UUID.randomUUID() + "/history?channel=temp_c&range=24h"));
    }
}
