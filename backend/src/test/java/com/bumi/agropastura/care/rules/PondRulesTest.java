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
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.bumi.agropastura.aquaculture.PondWaterStatusService;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class PondRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant NOW = Instant.parse("2027-01-10T08:00:00Z");

    @Autowired PondRules rules;
    @Autowired PondWaterStatusService water;
    @Autowired JdbcTemplate jdbc;

    private UUID org, farm, unit;

    @BeforeEach
    void fixtures() {
        org = UUID.randomUUID();
        farm = UUID.randomUUID();
        unit = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
        jdbc.update("insert into water_units (id, farm_id, code, name, unit_type, water_type)"
                + " values (?, ?, 'P1', 'Pond 1', 'earthen_pond', 'freshwater')", unit, farm);
    }

    private void cohort(Double doMin, Double phMin, Double phMax) {
        UUID profile = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        jdbc.update("insert into aqua_profiles (id, organization_id, code, name, commodity_group, uses_feed)"
                + " values (?, ?, 'CATFISH', 'Catfish', 'finfish_fresh_brackish', true)", profile, org);
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from,"
                + " do_min_mg_l, ph_min, ph_max) values (?, ?, 1, '2026-01-01', ?, ?, ?)",
                version, profile, doMin, phMin, phMax);
        jdbc.update("insert into aqua_cohorts (farm_id, water_unit_id, aqua_profile_version_id, code, status,"
                + " start_date) values (?, ?, ?, 'C1', 'active', '2026-12-01')", farm, unit, version);
    }

    private void reading(int hoursAgo, Double doMgL, Double ph, String source) {
        jdbc.update("insert into water_quality_readings (farm_id, water_unit_id, reading_at, do_mg_l, ph, source,"
                        + " quality, recorded_by) values (?, ?, ?, ?, ?, ?, 'measured', ?)",
                farm, unit, Timestamp.from(NOW.minusSeconds(hoursAgo * 3600L)), doMgL, ph, source,
                UUID.randomUUID());
    }

    private List<CareCueDto> cues() {
        return rules.cues(new CueContext(farm, ZoneId.of("Asia/Jakarta"), NOW, CareCueConfig.from(Map.of())));
    }

    private void stockedCohort(String species, String group, String status, String start) {
        UUID profile = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        jdbc.update("insert into aqua_profiles (id, organization_id, code, name, commodity_group, uses_feed)"
                + " values (?, ?, ?, ?, ?, true)", profile, org, species, species, group);
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from)"
                + " values (?, ?, 1, '2026-01-01')", version, profile);
        jdbc.update("insert into aqua_cohorts (farm_id, water_unit_id, aqua_profile_version_id, code, status,"
                + " start_date, end_date) values (?, ?, ?, 'C1', ?, ?::date, ?::date)", farm, unit, version, status,
                start, "harvested".equals(status) ? start : null);
    }

    private List<CareCueDto> scheduled(Instant now) {
        return rules.cues(new CueContext(farm, ZoneId.of("Asia/Jakarta"), now, CareCueConfig.from(
                Map.of("horizon_days", 21, "grading_every_days", Map.of("CATFISH", 14)))));
    }

    @Test
    void gradingComesEveryIntervalForThreeDays() {
        stockedCohort("CATFISH", "finfish_fresh_brackish", "active", "2027-01-01");

        List<CareCueDto> cues = scheduled(NOW);
        assertEquals(List.of("GRADE_SIZES", "GRADE_SIZES"), cues.stream().map(CareCueDto::code).toList());
        assertEquals(Instant.parse("2027-01-14T17:00:00Z"), cues.get(0).showFrom().toInstant());
        assertEquals(Instant.parse("2027-01-17T17:00:00Z"), cues.get(0).showUntil().toInstant());
        assertEquals(Instant.parse("2027-01-28T17:00:00Z"), cues.get(1).showFrom().toInstant());
        assertEquals(14, cues.get(0).params().get("ageDays"));
    }

    @Test
    void startDayItselfGivesNoGradingCue() {
        stockedCohort("CATFISH", "finfish_fresh_brackish", "active", "2027-01-10");

        assertEquals(List.of(), scheduled(NOW).stream()
                .filter(c -> c.showFrom().toInstant().isBefore(NOW)).toList());
    }

    @Test
    void speciesWithoutAnIntervalGivesNoCue() {
        stockedCohort("BANDENG", "finfish_fresh_brackish", "active", "2027-01-01");

        assertEquals(List.of(), scheduled(NOW));
    }

    @Test
    void plannedCohortGivesNoCue() {
        stockedCohort("CATFISH", "finfish_fresh_brackish", "planned", "2027-01-01");

        assertEquals(List.of(), scheduled(NOW));
    }

    @Test
    void harvestedCohortGivesNoCue() {
        stockedCohort("CATFISH", "finfish_fresh_brackish", "harvested", "2027-01-01");

        assertEquals(List.of(), scheduled(NOW));
    }

    @Test
    void crustaceanGetsTheFeedTrayCueForTheWholeHorizon() {
        stockedCohort("VANAMEI", "crustacean", "active", "2027-01-01");

        CareCueDto cue = scheduled(NOW).get(0);
        assertEquals("CHECK_FEED_TRAY", cue.code());
        assertEquals(Instant.parse("2027-01-09T17:00:00Z"), cue.showFrom().toInstant());
        assertEquals(Instant.parse("2027-01-30T17:00:00Z"), cue.showUntil().toInstant());
    }

    @Test
    void lowOxygen_givesTheCueForADayAfterTheReading() {
        cohort(4.0, null, null);
        reading(1, 2.5, null, "manual");

        CareCueDto cue = cues().get(0);
        assertEquals("POND_WATER_CHECK", cue.code());
        assertEquals("water_unit", cue.subjectType());
        assertEquals(unit, cue.subjectId());
        assertEquals(List.of("DO_LOW"), cue.params().get("reasons"));
        assertEquals(NOW.plusSeconds(23 * 3600), cue.showUntil().toInstant());
    }

    @Test
    void phOutsideLimits_givesTheCueButIsNotUnsafe() {
        cohort(null, 6.5, 8.5);
        reading(1, null, 9.2, "manual");

        assertEquals(List.of("PH_OUT_OF_BAND"), cues().get(0).params().get("reasons"));
        assertEquals(false, water.statuses(farm, NOW).get(unit).unsafe());
    }

    @Test
    void normalReading_givesNoCue() {
        cohort(4.0, 6.5, 8.5);
        reading(1, 6.0, 7.5, "manual");

        assertEquals(List.of(), cues());
    }

    @Test
    void simulatedReading_givesNoCue() {
        cohort(4.0, null, null);
        reading(1, 2.5, null, "simulated");

        assertEquals(List.of(), cues());
    }

    @Test
    void noLimits_givesNoCue() {
        cohort(null, null, null);
        reading(1, 0.5, 2.0, "manual");

        assertEquals(List.of(), cues());
    }

    @Test
    void readingOlderThanADay_givesNoCue() {
        cohort(4.0, null, null);
        reading(25, 2.5, null, "manual");

        assertEquals(List.of(), cues());
    }
}
