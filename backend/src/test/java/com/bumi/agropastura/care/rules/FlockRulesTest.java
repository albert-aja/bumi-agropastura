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
class FlockRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant NOW = Instant.parse("2027-01-01T08:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    private static final LocalDate PLACED = LocalDate.parse("2027-01-01");

    @Autowired FlockRules rules;
    @Autowired JdbcTemplate jdbc;

    private UUID org, farm, pen;

    @BeforeEach
    void fixtures() {
        org = UUID.randomUUID();
        farm = UUID.randomUUID();
        pen = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?, ?, 'PEN', 'Pen')", pen, farm);
    }

    private UUID herd(String species, int heads, LocalDate placedOn, int age) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head,"
                        + " placed_on, placed_age_days) values (?, ?, ?, 'Flock', ?, ?, ?, ?::date, ?)",
                id, farm, id.toString().substring(0, 8), species, pen, heads,
                placedOn == null ? null : placedOn.toString(), age);
        return id;
    }

    /** Assigns the global profile of the herd's species; the settings are keyed by its code. */
    private String assign(UUID herd) {
        jdbc.update("insert into herd_profile_assignments (farm_id, group_id, species_profile_version_id,"
                + " effective_from, created_by) select ?, g.id, v.id, '2026-01-01', ? from animal_groups g"
                + " join species_profiles p on p.species_key = g.species and p.organization_id is null"
                + " join species_profile_versions v on v.species_profile_id = p.id where g.id = ?"
                + " order by p.code, v.version desc limit 1", farm, UUID.randomUUID(), herd);
        return jdbc.queryForObject("select p.code from herd_profile_assignments a"
                + " join species_profile_versions v on v.id = a.species_profile_version_id"
                + " join species_profiles p on p.id = v.species_profile_id where a.group_id = ?", String.class, herd);
    }

    private List<CareCueDto> cues(String code, Map<String, Object> stages) {
        return rules.cues(new CueContext(farm, ZONE, NOW,
                CareCueConfig.from(Map.of("horizon_days", 40, "flock", Map.of(code, stages)))));
    }

    private static final Map<String, Object> STAGES = Map.of(
            "brooding_until_day", 14, "grower_from_day", 21, "late_growth_from_day", 28);

    private static Instant dayStart(LocalDate day) {
        return day.atStartOfDay(ZONE).toInstant();
    }

    private static void assertWindow(CareCueDto cue, String code, int from, int until) {
        assertEquals(code, cue.code());
        assertEquals(dayStart(PLACED.plusDays(from)), cue.showFrom().toInstant());
        assertEquals(dayStart(PLACED.plusDays(until)), cue.showUntil().toInstant());
    }

    @Test
    void placedAtAgeZero_givesTheThreeAgeCues() {
        String code = assign(herd("poultry", 100, PLACED, 0));

        List<CareCueDto> cues = cues(code, STAGES);
        assertWindow(cues.get(0), "BROODING_CHECK", 0, 15);
        assertWindow(cues.get(1), "FEED_STAGE_CHANGE", 21, 24);
        assertEquals("LATE_GROWTH_HEAT", cues.get(2).code());
        assertEquals(dayStart(PLACED.plusDays(28)), cues.get(2).showFrom().toInstant());
    }

    @Test
    void placedAtAgeTen_shiftsAllThree() {
        String code = assign(herd("poultry", 100, PLACED, 10));

        List<CareCueDto> cues = cues(code, STAGES);
        assertWindow(cues.get(0), "BROODING_CHECK", 0, 5);
        assertWindow(cues.get(1), "FEED_STAGE_CHANGE", 11, 14);
        assertEquals(dayStart(PLACED.plusDays(18)), cues.get(2).showFrom().toInstant());
    }

    @Test
    void noPlacementDate_givesNoCue() {
        String code = assign(herd("poultry", 100, null, 0));

        assertEquals(List.of(), cues(code, STAGES));
    }

    @Test
    void nullSetting_hidesOnlyItsOwnCue() {
        String code = assign(herd("poultry", 100, PLACED, 0));

        assertEquals(List.of("BROODING_CHECK", "LATE_GROWTH_HEAT"),
                cues(code, Map.of("brooding_until_day", 14, "late_growth_from_day", 28)).stream()
                        .map(CareCueDto::code).toList());
    }

    @Test
    void emptyFlockOrNoProfile_givesNoCue() {
        String code = assign(herd("poultry", 0, PLACED, 0));
        herd("poultry", 100, PLACED, 0);

        assertEquals(List.of(), cues(code, STAGES));
    }

    @Test
    void nonPoultryHerd_givesNoCue() {
        String code = assign(herd("goat", 10, PLACED, 0));

        assertEquals(List.of(), cues(code, STAGES));
    }
}
