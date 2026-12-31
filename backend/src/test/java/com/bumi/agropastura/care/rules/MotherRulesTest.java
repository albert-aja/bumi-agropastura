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
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class MotherRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant NOW = Instant.parse("2027-01-01T08:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    private static final LocalDate TODAY = LocalDate.parse("2027-01-01");

    @Autowired MotherRules rules;
    @Autowired JdbcTemplate jdbc;

    private UUID farm, herd;

    @BeforeEach
    void fixtures() {
        UUID org = UUID.randomUUID();
        farm = UUID.randomUUID();
        UUID pen = UUID.randomUUID();
        herd = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?, ?, 'PEN', 'Pen')", pen, farm);
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)"
                + " values (?, ?, 'H1', 'Herd', 'goat', ?, 10)", herd, farm, pen);
        // dry-off 60 days before due, weaning at 90 days, re-breeding after 45
        UUID profile = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        jdbc.update("insert into species_profiles (id, code, name, category, species_key)"
                        + " select ?, ?, 'Goat', category, species_key from species_profiles"
                        + " where organization_id is null and species_key = 'goat' limit 1",
                profile, profile.toString().substring(0, 12));
        jdbc.update("insert into species_profile_versions (id, species_profile_id, version, gestation_days,"
                + " oestrous_cycle_days, dry_off_days_before_due, lactation_days, weaning_age_days,"
                + " rebreed_after_days) values (?, ?, 1, 150, 21, 60, 240, 90, 45)", version, profile);
        jdbc.update("insert into herd_profile_assignments (farm_id, group_id, species_profile_version_id,"
                + " effective_from, created_by) values (?, ?, ?, '2026-01-01', ?)",
                farm, herd, version, UUID.randomUUID());
    }

    private UUID dam(String tag) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into lvs_animals (id, organization_id, farm_id, group_id, tag, sex, created_by)"
                        + " select ?, organization_id, id, ?, ?, 'female', ? from farms where id = ?",
                id, herd, tag, UUID.randomUUID(), farm);
        return id;
    }

    private UUID mating(UUID dam, LocalDate bredOn, LocalDate dueOn) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into lvs_matings (id, farm_id, dam_id, bred_on, method, expected_due_on, recorded_by)"
                + " values (?, ?, ?, ?::date, 'ai', ?::date, ?)",
                id, farm, dam, bredOn.toString(), dueOn.toString(), UUID.randomUUID());
        return id;
    }

    private void check(UUID mating, String result) {
        jdbc.update("insert into lvs_pregnancy_checks (farm_id, mating_id, checked_on, result, method, recorded_by)"
                + " values (?, ?, ?::date, ?, 'palpation', ?)",
                farm, mating, TODAY.toString(), result, UUID.randomUUID());
    }

    private void birth(UUID dam, LocalDate on) {
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, reference_id,"
                        + " observed_at, recorded_by) values (?, ?, ?, 'birth', 1, ?, ?::timestamptz, ?)",
                UUID.randomUUID(), farm, herd, dam, on + "T05:00:00Z", UUID.randomUUID());
    }

    private List<CareCueDto> cues() {
        return rules.cues(new CueContext(farm, ZONE, NOW,
                CareCueConfig.from(Map.of("horizon_days", 14, "heat_check_soon_days", 3))));
    }

    private void assertWindow(String code, LocalDate from, LocalDate until) {
        CareCueDto cue = cues().stream().filter(c -> c.code().equals(code)).findFirst().orElseThrow();
        assertEquals(from.atStartOfDay(ZONE).toInstant(), cue.showFrom().toInstant());
        assertEquals(until.atStartOfDay(ZONE).toInstant(), cue.showUntil().toInstant());
    }

    @Test
    void heatCheckRunsFromThreeDaysBeforeToSevenAfter() {
        LocalDate bred = TODAY.minusDays(20);
        mating(dam("G-1"), bred, bred.plusDays(150));
        LocalDate heat = bred.plusDays(21);
        assertWindow("HEAT_CHECK_DUE", heat.minusDays(3), heat.plusDays(7));
    }

    @Test
    void birthStartsFourteenDaysBeforeAndKeepsTheOverdueGrace() {
        LocalDate due = TODAY.plusDays(5);
        UUID mating = mating(dam("G-1"), due.minusDays(150), due);
        check(mating, "pregnant");
        assertWindow("BIRTH_DUE", due.minusDays(14), due.plusDays(61));
        assertWindow("DRY_OFF_DUE", due.minusDays(63), due.minusDays(53));
    }

    @Test
    void recordedBirthEndsTheBirthCueAndDatesWeaningAndRebreeding() {
        UUID dam = dam("G-1");
        LocalDate due = TODAY;
        mating(dam, due.minusDays(150), due);
        birth(dam, TODAY);
        assertTrue(cues().stream().noneMatch(c -> c.code().equals("BIRTH_DUE")));
        assertWindow("WEANING_DUE", TODAY.plusDays(87), TODAY.plusDays(97));
        assertWindow("REBREED_DUE", TODAY.plusDays(42), TODAY.plusDays(52));
    }

    @Test
    void notPregnantCheckRemovesTheBirthAndDryOffCues() {
        LocalDate due = TODAY.plusDays(5);
        check(mating(dam("G-1"), due.minusDays(150), due), "not_pregnant");
        assertTrue(cues().stream().noneMatch(c -> c.code().equals("BIRTH_DUE") || c.code().equals("DRY_OFF_DUE")));
    }

    @Test
    void damWithNoMatingOrBirthHasNoCue() {
        dam("G-1");
        assertTrue(cues().isEmpty());
    }

    @Test
    void vet_readsTheHerdsAssignedProfileAsTheApiRole() {
        UUID vet = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", vet);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                + " select organization_id, ?, 'field_operator' from farms where id = ?", vet, farm);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes)"
                + " values (?, ?, 'vet', array['livestock'])", farm, vet);

        jdbc.execute("set local role bumi_api");
        jdbc.execute("set local \"request.jwt.claim.sub\" = '" + vet + "'");

        assertEquals(1, jdbc.queryForObject(
                "select count(*) from herd_profile_assignments where farm_id = ?", Integer.class, farm));
    }
}
