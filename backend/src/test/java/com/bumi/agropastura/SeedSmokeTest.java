package com.bumi.agropastura;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.RunResultDto;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.service.RunService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the engine over supabase/seed/001_v1_dev_seed.sql and checks the documented demo outcomes.
 * Needs BUMI_IT_DB_* and BUMI_IT_SEEDED=1 (seed applied). Rolls back, so the seed stays untouched.
 */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Transactional
class SeedSmokeTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired ZoneMapper zones;
    @Autowired RunService runs;
    @Autowired JdbcTemplate jdbc;

    private Zone zone(String code) {
        return zones.selectOne(new LambdaQueryWrapper<Zone>().eq(Zone::getCode, code));
    }

    private RunResultDto run(String code, int day) {
        LocalDate d = LocalDate.of(2026, 3, day);
        return runs.run(zone(code), d, "seedtest-" + code + "-" + d, null);
    }

    private static void closing(String expected, RunResultDto r) {
        assertEquals(0, new BigDecimal(expected).compareTo(r.snapshot().closingMm()), r.snapshot().closingMm().toPlainString());
    }

    private static Set<String> codes(RunResultDto r) {
        return r.openAlerts().stream().map(a -> a.code()).collect(Collectors.toSet());
    }

    @Test
    void seedShape() {
        assertEquals(1, jdbc.queryForObject("select count(*) from organizations where name='Bumi Demo Org'", Integer.class));
        assertEquals(4, jdbc.queryForObject("select count(distinct role) from organization_memberships where organization_id='a0000000-0000-0000-0000-000000000001'", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from farms where organization_id='a0000000-0000-0000-0000-000000000001'", Integer.class));
        assertEquals(4, jdbc.queryForObject("select count(*) from zones where farm_id in ('c0000000-0000-0000-0000-000000000001','c0000000-0000-0000-0000-000000000002')", Integer.class));
        assertTrue(jdbc.queryForObject("select count(*) from zone_irrigation_lines zl where irrigation_line_id='f3000000-0000-0000-0000-00000000000a'", Integer.class) == 2, "shared line");
        // 35 before Tier 2 part 2 + 15 crop profiles (10 fruits/spices, 5 hydroponic greens) + 2 bee species profiles + the 2 demo-org profiles of the care-cue seed (1 crop, 1 species)
        assertEquals(54, jdbc.queryForObject("select count(*) from (select code from soil_profiles union all select code from crop_profiles union all select code from species_profiles) x", Integer.class));
        assertEquals(3, jdbc.queryForObject("select count(*) from aqua_profiles where organization_id is null and code in ('EEL_SIDAT', 'EEL_BELUT', 'OYSTER')", Integer.class));
        // every new global version is a placeholder; aquaculture limits stay NULL; oyster never uses feed
        assertEquals(15, jdbc.queryForObject("select count(*) from crop_profile_versions v join crop_profiles p on p.id = v.crop_profile_id where p.code in ('CITRUS','DURIAN','AVOCADO','PINEAPPLE','MANGO','GINGER','TURMERIC','BLACK_PEPPER','GRAPES','STRAWBERRY','LETTUCE','PAK_CHOI','KALE','SPINACH_BAYAM','KANGKUNG') and v.version = 1 and v.is_placeholder", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from species_profile_versions v join species_profiles p on p.id = v.species_profile_id where p.code in ('BEE_TRIGONA','BEE_HONEY') and coalesce(v.notes, '') ~* '(placeholder|pending)' and v.tracking_mode = 'colony' and v.tracking_unit = 'colony' and v.uses_feed = false and v.feed_mode = 'none' and v.harvest_mode = 'recurring' and v.gestation_days is null and v.oestrous_cycle_days is null and v.output_types = array['honey','beeswax']", Integer.class));
        assertEquals(3, jdbc.queryForObject("select count(*) from aqua_profile_versions v join aqua_profiles p on p.id = v.aqua_profile_id where p.code in ('EEL_SIDAT','EEL_BELUT','OYSTER') and v.is_placeholder", Integer.class));
        assertEquals(3, jdbc.queryForObject("select count(*) from bioconversion_profiles where organization_id is null and code in ('BSF_MAGGOT','JAMUR_TIRAM','JAMUR_MERANG')", Integer.class));
        assertEquals(3, jdbc.queryForObject("select count(*) from bioconversion_profile_versions v join bioconversion_profiles p on p.id = v.profile_id where p.organization_id is null and v.version_no = 1 and v.notes = 'PLACEHOLDER pending entomology/mycology review'", Integer.class));
        assertEquals(Boolean.FALSE, jdbc.queryForObject("select uses_feed from aqua_profiles where code = 'OYSTER'", Boolean.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from (select code from crop_profiles union all select code from species_profiles union all select code from aqua_profiles) x where code ~* '(luwak|crocodile|wheat|bsf|maggot|frass|tiram_jamur|merang)'", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from field_readings where rainfall_quality='missing' and rainfall_mm is null", Integer.class));
    }

    @Test
    void corn01_story() {
        RunResultDto d1 = run("Z-CORN-01", 1);       // baseline 140 + 18 - 5.75 = 152.25 -> drain 2.25
        assertEquals("completed", d1.status());
        closing("150.000", d1);

        RunResultDto d2 = run("Z-CORN-01", 2);       // plan 10 mm, logged 3.6 mm (100 L/min * 60 min * 0.6 / 1000 m2)
        assertEquals(0, new BigDecimal("3.600").compareTo(d2.snapshot().actualIrrigationMm()));
        assertEquals(0, new BigDecimal("10.000").compareTo(d2.snapshot().plannedIrrigationMm()));
        closing("147.275", d2);
        assertTrue(codes(d2).contains("IRRIGATION_DEVIATES_FROM_PLAN"));

        RunResultDto d3 = run("Z-CORN-01", 3);       // rainfall missing
        assertEquals("incomplete", d3.status());
        assertNull(d3.snapshot().closingMm());
        assertTrue(codes(d3).contains("DATA_INCOMPLETE"));

        RunResultDto d4 = run("Z-CORN-01", 4);       // plan 8 mm but nothing logged
        assertEquals("incomplete", d4.status());
        assertNull(d4.snapshot().actualIrrigationMm());
        assertEquals(0, new BigDecimal("8.000").compareTo(d4.snapshot().plannedIrrigationMm()));

        RunResultDto d5 = run("Z-CORN-01", 5);       // opening is from 03-02 snapshot, 2 days old
        assertEquals("completed", d5.status());
        closing("141.525", d5);
        assertTrue(codes(d5).contains("OPENING_STALE"));
        assertFalse(codes(d5).contains("DATA_INCOMPLETE"), "auto-resolved by the accepted run");
    }

    @Test
    void napier01_missingOptionalTemp_stillCompletes() {
        assertEquals("completed", run("Z-NAPIER-01", 1).status());
        RunResultDto d2 = run("Z-NAPIER-01", 2);
        assertEquals("completed", d2.status());
        assertEquals(java.util.List.of("temp_max_c"), d2.snapshot().completeness().get("optionalMissing"));
    }

    @Test
    void corn02_harvestReady_cutoffIgnoresLoggedIrrigation() {
        RunResultDto d1 = run("Z-CORN-02", 1);
        assertEquals(0, new BigDecimal("6.000").compareTo(d1.snapshot().actualIrrigationMm()));
        assertEquals(0, new BigDecimal("0.000").compareTo(d1.snapshot().effectiveIrrigationMm()));
        assertTrue(codes(d1).contains("IRRIGATION_AFTER_CUTOFF"));
        assertEquals("STRESS", d1.snapshot().waterStatus()); // 150 - 3.0 = 147 < 148
    }

    @Test
    void palm01_otherFarm_runs() {
        assertEquals("completed", run("Z-PALM-01", 1).status());
    }
}
