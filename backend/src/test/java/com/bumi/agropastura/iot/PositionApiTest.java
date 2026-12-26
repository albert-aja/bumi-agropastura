package com.bumi.agropastura.iot;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** NOW is 00:20 on 10 March in the farm's zone (Asia/Jakarta). */
class PositionApiTest extends GpsTestBase {

    private JsonNode call(String path, UUID user, int status, Object... vars) throws Exception {
        var res = mvc.perform(get(path, vars).with(jwt().jwt(j -> j.subject(user.toString())))).andReturn().getResponse();
        assertEquals(status, res.getStatus(), res.getContentAsString());
        return status == 200 ? json.readTree(res.getContentAsString()) : null;
    }

    private JsonNode list() throws Exception {
        return call("/api/v1/farms/{f}/positions", operator, 200, farm.getId());
    }

    private JsonNode track(UUID device) throws Exception {
        return call("/api/v1/farms/{f}/positions/{d}/track", operator, 200, farm.getId(), device);
    }

    private void fix(UUID device, String ts, double lat) {
        jdbc.update("insert into device_positions(farm_id, device_id, ts, lat, lon, accuracy_m, source) "
                + "values (?, ?, ?::timestamptz, ?, 106.8, 4, 'simulated')", farm.getId(), device, ts, lat);
    }

    private UUID cow(String tag) {
        return animal(farm, group(farm), tag);
    }

    @Test
    void trackerRoutesRequireSensorsScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        call("/api/v1/farms/{f}/positions", operator, 403, farm.getId());

        jdbc.update("update farm_memberships set scopes = array['sensors'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        call("/api/v1/farms/{f}/positions", operator, 200, farm.getId());
    }

    @Test
    void listsTrackersWithNewestFixAndBattery() throws Exception {
        UUID cow = cow("COW-7");
        UUID collar = sensor(farm, "ANIMAL_COLLAR", "animal", cow);
        sensor(farm, "TRACTOR_TRACKER", "equipment", equipment(farm, "tractor", "Big red"));
        sensor(farm, "COLD_ROOM_SENSOR", "cold_room", place("cold_rooms", farm, "C"));
        fix(collar, NOW.minus(min(1)).toString(), -6.2);
        fix(collar, NOW.minus(min(2)).toString(), -6.3);
        reading(farm, collar, "battery_v", 3.9, min(30));

        JsonNode all = list();
        assertEquals(2, all.size());
        JsonNode a = all.get(0).path("kind").asText().equals("animal") ? all.get(0) : all.get(1);
        JsonNode t = a == all.get(0) ? all.get(1) : all.get(0);
        assertEquals("COW-7", a.path("label").asText());
        assertEquals(cow.toString(), a.path("subjectId").asText());
        assertEquals(-6.2, a.path("latest").path("lat").asDouble());
        assertEquals(3.9, a.path("batteryV").asDouble());
        assertEquals("Big red", t.path("label").asText());
        assertEquals("tractor", t.path("kind").asText());
        assertTrue(t.path("latest").isNull());
        assertTrue(t.path("stale").asBoolean());
        assertEquals(false, a.path("outside").asBoolean());
    }

    @Test
    void staleAfterFifteenMinutes() throws Exception {
        UUID fresh = sensor(farm, "ANIMAL_COLLAR", "animal", cow("A"));
        UUID old = sensor(farm, "ANIMAL_COLLAR", "animal", cow("B"));
        fix(fresh, NOW.minus(min(14)).toString(), -6.2);
        fix(old, NOW.minus(min(16)).toString(), -6.2);
        JsonNode all = list();
        assertEquals(false, all.get(0).path("stale").asBoolean());
        assertEquals(true, all.get(1).path("stale").asBoolean());
    }

    @Test
    void outsideWhileAPaddockAlertIsLive() throws Exception {
        UUID cow = cow("A");
        sensor(farm, "ANIMAL_COLLAR", "animal", cow);
        String key = farm.getId() + ":PADDOCK_EXIT:" + cow;
        jdbc.update("insert into anomaly_alerts(farm_id, dedup_key, code, severity, message, first_seen_date, last_seen_date) "
                + "values (?, ?, 'PADDOCK_EXIT', 'WARNING', 'out', '2026-03-09', '2026-03-09')", farm.getId(), key);
        assertEquals(true, list().get(0).path("outside").asBoolean());
        jdbc.update("update anomaly_alerts set status = 'RESOLVED', resolved_at = now() where dedup_key = ?", key);
        assertEquals(false, list().get(0).path("outside").asBoolean());
    }

    @Test
    void trackIsTodayInFarmTimeOldestFirst() throws Exception {
        UUID collar = sensor(farm, "ANIMAL_COLLAR", "animal", cow("A"));
        fix(collar, "2026-03-09T16:30:00Z", -6.0);   // 23:30 on 9 March in Jakarta
        fix(collar, "2026-03-09T17:10:00Z", -6.2);
        fix(collar, "2026-03-09T17:05:00Z", -6.1);
        JsonNode t = track(collar);
        assertEquals(2, t.size());
        assertEquals(-6.1, t.get(0).path("lat").asDouble());
        assertEquals(-6.2, t.get(1).path("lat").asDouble());
    }

    @Test
    void fixesBeforeTheCurrentAttachmentBelongToTheOldAnimal() throws Exception {
        UUID collar = sensor(farm, "ANIMAL_COLLAR", "animal", cow("OLD"));
        fix(collar, "2026-03-09T17:05:00Z", -6.1);
        String moved = "2026-03-09T17:10:00Z";
        jdbc.update("update device_attachments set valid_during = tstzrange(lower(valid_during), ?::timestamptz) "
                + "where device_id = ?", moved, collar);
        jdbc.update("insert into device_attachments(farm_id, device_id, target_type, target_id, valid_during) "
                + "values (?, ?, 'animal', ?, tstzrange(?::timestamptz, null))", farm.getId(), collar, cow("NEW"), moved);
        JsonNode one = list().get(0);
        assertEquals("NEW", one.path("label").asText());
        assertTrue(one.path("latest").isNull());
        assertEquals(0, track(collar).size());
    }

    @Test
    void emptyFarmAndTenancy() throws Exception {
        assertEquals(0, list().size());
        call("/api/v1/farms/{f}/positions", stranger, 403, farm.getId());
        UUID theirs = sensor(farm2, "ANIMAL_COLLAR", "animal", animal(farm2, group(farm2), "X"));
        call("/api/v1/farms/{f}/positions/{d}/track", operator, 403, farm.getId(), theirs);
    }
}
