package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueConfig;
import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class FeedingRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant NOW = Instant.parse("2027-01-08T08:00:00Z");

    @Autowired FeedingRules rules;
    @Autowired JdbcTemplate jdbc;

    private UUID org, farm, herd, animal;

    @BeforeEach
    void fixtures() {
        org = UUID.randomUUID();
        farm = UUID.randomUUID();
        UUID pen = UUID.randomUUID();
        herd = UUID.randomUUID();
        animal = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?, ?, 'PEN', 'Pen')", pen, farm);
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)"
                + " values (?, ?, 'G1', 'Goats', 'goat', ?, 5)", herd, farm, pen);
        jdbc.update("insert into lvs_animals (id, organization_id, farm_id, group_id, tag, sex, status,"
                + " created_by) values (?, ?, ?, ?, 'T-1', 'female', 'active', ?)",
                animal, org, farm, herd, UUID.randomUUID());
    }

    private UUID trip(String purpose, String status, String plannedOn) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into lvs_trips (id, organization_id, farm_id, code, purpose, route, species, planned_on,"
                        + " status, left_on, created_by)"
                        + " values (?, ?, ?, ?, ?, 'within_regency', 'goat', ?::date, ?, ?::date, ?)",
                id, org, farm, "TR-" + id.toString().substring(0, 8), purpose, plannedOn, status,
                "left".equals(status) || "closed".equals(status) ? plannedOn : null, UUID.randomUUID());
        return id;
    }

    private void heads(UUID trip) {
        jdbc.update("insert into lvs_trip_heads (trip_id, farm_id, group_id, heads) values (?, ?, ?, 2)",
                trip, farm, herd);
    }

    private void tagged(UUID trip) {
        jdbc.update("insert into lvs_trip_animals (trip_id, farm_id, animal_id, group_id) values (?, ?, ?, ?)",
                trip, farm, animal, herd);
    }

    private List<CareCueDto> cues() {
        return rules.cues(new CueContext(farm, ZoneId.of("Asia/Jakarta"), NOW,
                CareCueConfig.from(Map.of("fasting_days_before", Map.of("livestock", 1)))));
    }

    @Test
    void coversTheDayBeforeAndThePlannedDay() {
        heads(trip("sale", "draft", "2027-01-10"));

        CareCueDto cue = cues().get(0);
        assertEquals("HOLD_FEED", cue.code());
        assertEquals("herd", cue.subjectType());
        assertEquals(herd, cue.subjectId());
        assertEquals("transport", cue.params().get("reason"));
        assertEquals(Instant.parse("2027-01-08T17:00:00Z"), cue.showFrom().toInstant());
        assertEquals(Instant.parse("2027-01-10T17:00:00Z"), cue.showUntil().toInstant());
    }

    @Test
    void tripThatLeftClosedOrWasCancelledGivesNoCue() {
        heads(trip("sale", "left", "2027-01-10"));
        heads(trip("sale", "closed", "2027-01-10"));
        heads(trip("sale", "cancelled", "2027-01-10"));

        assertEquals(List.of(), cues());
    }

    @Test
    void noPlannedDateOrThereAndBackGivesNoCue() {
        heads(trip("sale", "draft", null));
        heads(trip("there_and_back", "draft", "2027-01-10"));

        assertEquals(List.of(), cues());
    }

    @Test
    void taggedAndCountedHeadsGiveOneCueForTheWholeHerd() {
        UUID trip = trip("slaughter", "draft", "2027-01-10");
        heads(trip);
        tagged(trip);

        assertEquals(1, cues().size());
        assertEquals("slaughter", cues().get(0).params().get("reason"));
        assertNull(cues().get(0).params().get("animalTags"));
    }

    @Test
    void onlyTaggedAnimalsAreNamed() {
        tagged(trip("sale", "draft", "2027-01-10"));

        assertEquals(List.of("T-1"), cues().get(0).params().get("animalTags"));
    }

    @Test
    void cueSaysHowManyHeadsTravel() {
        UUID trip = trip("sale", "draft", "2027-01-10");
        heads(trip);
        tagged(trip);
        heads(trip("sale", "draft", "2027-01-10"));

        assertEquals(5, cues().get(0).params().get("heads"));
    }
}
