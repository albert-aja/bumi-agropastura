package com.bumi.agropastura.iot;

import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class SensorViewApiTest {

    /** 00:20 on 10 March in Jakarta, still 9 March in UTC. */
    static final Instant NOW = Instant.parse("2026-03-09T17:20:00Z");

    @TestConfiguration
    static class FixedClock {
        @Bean @Primary Clock testClock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
    }

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired OrganizationMembershipMapper orgMembers;
    @Autowired FarmMembershipMapper farmMembers;

    Farm farm, farm2;
    final UUID operator = UUID.randomUUID(), stranger = UUID.randomUUID();

    @BeforeEach
    void fixtures() {
        jdbc.update("insert into auth.users(id) values (?)", operator);
        Organization org = org("T");
        farm = farm(org, "F");
        farm2 = farm(org("U"), "F2");
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(operator); om.setRole("field_operator"); orgMembers.insert(om);
        FarmMembership fm = new FarmMembership();
        fm.setFarmId(farm.getId()); fm.setUserId(operator); fm.setRole("field_operator"); farmMembers.insert(fm);
    }

    private Organization org(String name) {
        Organization o = new Organization(); o.setName(name); orgs.insert(o); return o;
    }

    private Farm farm(Organization o, String code) {
        Farm f = new Farm(); f.setOrganizationId(o.getId()); f.setCode(code); f.setName(code); farms.insert(f); return f;
    }

    private UUID place(String table, Farm f, String name) {
        if (table.equals("inv_warehouses"))
            return jdbc.queryForObject("insert into inv_warehouses(organization_id, farm_id, code, name, created_by) " +
                    "values (?, ?, ?, ?, ?) returning id", UUID.class, f.getOrganizationId(), f.getId(),
                    UUID.randomUUID().toString().substring(0, 8), name, operator);
        String extra = table.equals("tanks") ? ", contents" : "";
        String value = table.equals("tanks") ? ", 'water'" : "";
        return jdbc.queryForObject("insert into " + table + "(farm_id, code, name" + extra + ") values (?, ?, ?" + value +
                ") returning id", UUID.class, f.getId(), UUID.randomUUID().toString().substring(0, 8), name);
    }

    private UUID sensor(Farm f, String type, String targetType, UUID target) {
        String serial = UUID.randomUUID().toString();
        UUID id = jdbc.queryForObject("insert into devices(farm_id, device_type_version_id, serial, name, is_simulated, key_hash) " +
                "select ?, v.id, ?, ?, true, 'x' from device_type_versions v join device_types t on t.id = v.device_type_id " +
                "where t.code = ? order by v.version desc limit 1 returning id", UUID.class, f.getId(), serial, serial, type);
        jdbc.update("insert into device_attachments(farm_id, device_id, target_type, target_id, valid_during) " +
                "values (?, ?, ?, ?, tstzrange(?::timestamptz, null))", f.getId(), id, targetType, target,
                NOW.minus(Duration.ofDays(30)).toString());
        return id;
    }

    private void reading(Farm f, UUID device, String channel, double value, Duration ago) {
        jdbc.update("insert into telemetry_readings(farm_id, device_id, channel, ts, value, source, quality) " +
                        "values (?, ?, ?, ?::timestamptz, ?, 'simulated', 'measured')",
                f.getId(), device, channel, NOW.minus(ago).toString(), value);
    }

    private static Duration min(long m) { return Duration.ofMinutes(m); }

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
    void newestReadingPerChannel() throws Exception {
        UUID room = place("cold_rooms", farm, "Milk");
        UUID d = sensor(farm, "COLD_ROOM_SENSOR", "cold_room", room);
        reading(farm, d, "temp_c", 9, min(10));
        reading(farm, d, "temp_c", 4, min(5));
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
