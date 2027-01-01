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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ArrivalRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant NOW = Instant.parse("2027-01-01T08:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    private static final LocalDate TODAY = LocalDate.parse("2027-01-01");

    @Autowired ArrivalRules rules;
    @Autowired JdbcTemplate jdbc;

    private UUID farm, pen;

    @BeforeEach
    void fixtures() {
        UUID org = UUID.randomUUID();
        farm = UUID.randomUUID();
        pen = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?, ?, 'PEN', 'Pen')", pen, farm);
    }

    private UUID herd(int heads) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)"
                + " values (?, ?, ?, 'Herd', 'goat', ?, ?)", id, farm, id.toString().substring(0, 8), pen, heads);
        return id;
    }

    private void purchase(UUID herd, int heads, LocalDate on) {
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, observed_at, recorded_by)"
                        + " values (?, ?, ?, 'purchase', ?, ?::timestamptz, ?)",
                UUID.randomUUID(), farm, herd, heads, on + "T05:00:00Z", UUID.randomUUID());
    }

    private void animal(UUID herd, String tag, LocalDate bornOn, String status) {
        jdbc.update("insert into lvs_animals (organization_id, farm_id, group_id, tag, sex, birth_date, status,"
                + " created_by) select organization_id, id, ?, ?, 'female', ?::date, ?, ? from farms where id = ?",
                herd, tag, bornOn.toString(), status, UUID.randomUUID(), farm);
    }

    /** Assigns a new goat profile with the given weaning age, which may be null. */
    private void assign(UUID herd, Integer weaningAgeDays) {
        UUID profile = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        jdbc.update("insert into species_profiles (id, code, name, category, species_key)"
                        + " select ?, ?, 'Goat', category, species_key from species_profiles"
                        + " where organization_id is null and species_key = 'goat' limit 1",
                profile, profile.toString().substring(0, 12));
        jdbc.update("insert into species_profile_versions (id, species_profile_id, version, weaning_age_days)"
                + " values (?, ?, 1, ?)", version, profile, weaningAgeDays);
        jdbc.update("insert into herd_profile_assignments (farm_id, group_id, species_profile_version_id,"
                + " effective_from, created_by) values (?, ?, ?, '2026-01-01', ?)",
                farm, herd, version, UUID.randomUUID());
    }

    private List<CareCueDto> cues() {
        return rules.cues(new CueContext(farm, ZONE, NOW, CareCueConfig.from(Map.of(
                "horizon_days", 14, "arrival_watch_days", 14, "post_weaning_watch_days", 14))));
    }

    private static Instant dayStart(LocalDate day) {
        return day.atStartOfDay(ZONE).toInstant();
    }

    @Test
    void purchase_givesACueUntilTheWatchEnds() {
        purchase(herd(0), 5, TODAY);

        CareCueDto cue = cues().get(0);
        assertEquals("NEW_ARRIVAL_WATCH", cue.code());
        assertEquals(dayStart(TODAY), cue.showFrom().toInstant());
        assertEquals(dayStart(TODAY.plusDays(14)), cue.showUntil().toInstant());
        assertEquals(5, cue.params().get("heads"));
    }

    @Test
    void twoPurchases_giveTwoCues() {
        UUID herd = herd(0);
        purchase(herd, 5, TODAY.minusDays(3));
        purchase(herd, 2, TODAY);

        assertEquals(2, cues().size());
    }

    @Test
    void headsReceivedThroughATrip_countAsArrivals() {
        UUID herd = herd(0);
        UUID trip = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        jdbc.update("insert into farms (id, organization_id, code, name)"
                + " select ?, organization_id, 'SRC', 'Source' from farms where id = ?", source, farm);
        // the trip belongs to the farm the heads left; this farm is its destination
        jdbc.update("insert into lvs_trips (id, organization_id, farm_id, code, purpose, route, species,"
                        + " dest_farm_id, created_by) select ?, organization_id, ?, 'T1', 'own_farm',"
                        + " 'within_regency', 'goat', id, ? from farms where id = ?",
                trip, source, UUID.randomUUID(), farm);
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, trip_id, observed_at,"
                        + " recorded_by) values (?, ?, ?, 'transfer_in', 3, ?, ?::timestamptz, ?)",
                UUID.randomUUID(), farm, herd, trip, TODAY + "T05:00:00Z", UUID.randomUUID());

        assertEquals(3, cues().get(0).params().get("heads"));
    }

    @Test
    void weanedAnimal_isWatchedForTheRestOfTheWindow() {
        UUID herd = herd(10);
        assign(herd, 90);
        animal(herd, "A1", TODAY.minusDays(100), "active");

        CareCueDto cue = cues().get(0);
        assertEquals("POST_WEANING_WATCH", cue.code());
        assertEquals("animal", cue.subjectType());
        assertEquals(dayStart(TODAY.plusDays(4)), cue.showUntil().toInstant());
    }

    @Test
    void moreThanFiveWeanedAnimals_giveOneHerdCue() {
        UUID herd = herd(10);
        assign(herd, 90);
        for (int i = 0; i < 6; i++) animal(herd, "A" + i, TODAY.minusDays(95), "active");

        List<CareCueDto> cues = cues();
        assertEquals(1, cues.size());
        assertEquals("herd", cues.get(0).subjectType());
        assertEquals(6, cues.get(0).params().get("count"));
    }

    @Test
    void noWeaningAge_orADeadOrSoldAnimal_givesNone() {
        UUID unknown = herd(10);
        assign(unknown, null);
        animal(unknown, "U1", TODAY.minusDays(100), "active");
        UUID known = herd(10);
        assign(known, 90);
        animal(known, "D1", TODAY.minusDays(100), "dead");
        animal(known, "S1", TODAY.minusDays(100), "sold");

        assertEquals(List.of(), cues());
    }
}
