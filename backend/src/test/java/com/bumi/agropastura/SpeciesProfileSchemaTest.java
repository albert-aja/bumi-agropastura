package com.bumi.agropastura;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PR 4 tests for species profile traits, private org-scoped profile version RLS, and untouched v1 rows. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class SpeciesProfileSchemaTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    private int countAsUser(UUID userId, String sql, UUID id) {
        jdbc.execute("set local role authenticated");
        jdbc.execute("select set_config('request.jwt.claim.sub', '" + userId + "', true)");
        try {
            Integer n = jdbc.queryForObject(sql, Integer.class, id);
            return n == null ? 0 : n;
        } finally {
            jdbc.execute("reset role");
        }
    }

    @Test
    @Transactional
    void orgProfileVersion_isHiddenFromOtherOrganizations() {
        UUID member = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?), (?)", member, outsider);
        UUID orgA = jdbc.queryForObject("insert into organizations (name) values ('Org A Priv') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgA, member);

        String tag = UUID.randomUUID().toString().substring(0, 6);
        UUID specP = jdbc.queryForObject(
                "insert into species_profiles (code, name, category, species_key, organization_id) values (?, 'Priv Spec', 'ruminant', 'cattle', ?) returning id",
                UUID.class, "PS-" + tag, orgA);
        UUID specV = jdbc.queryForObject(
                "insert into species_profile_versions (species_profile_id, version, params) values (?, 1, '{}'::jsonb) returning id",
                UUID.class, specP);

        UUID cropP = jdbc.queryForObject(
                "insert into crop_profiles (code, name, category, organization_id) values (?, 'Priv Crop', 'annual_row', ?) returning id",
                UUID.class, "PC-" + tag, orgA);
        UUID cropV = jdbc.queryForObject(
                "insert into crop_profile_versions (crop_profile_id, version, params) values (?, 1, '{}'::jsonb) returning id",
                UUID.class, cropP);

        UUID soilP = jdbc.queryForObject(
                "insert into soil_profiles (code, name, organization_id) values (?, 'Priv Soil', ?) returning id",
                UUID.class, "PL-" + tag, orgA);
        UUID soilV = jdbc.queryForObject(
                "insert into soil_profile_versions (soil_profile_id, version, field_capacity_mm, wilting_point_mm, max_daily_drainage_rate_mm, readily_available_fraction, runoff_factor) values (?, 1, 120, 50, 20, 0.5, 0.2) returning id",
                UUID.class, soilP);

        assertThat(countAsUser(outsider, "select count(*) from species_profile_versions where id = ?", specV)).isZero();
        assertThat(countAsUser(member, "select count(*) from species_profile_versions where id = ?", specV)).isEqualTo(1);
        assertThat(countAsUser(outsider, "select count(*) from crop_profile_versions where id = ?", cropV)).isZero();
        assertThat(countAsUser(member, "select count(*) from crop_profile_versions where id = ?", cropV)).isEqualTo(1);
        assertThat(countAsUser(outsider, "select count(*) from soil_profile_versions where id = ?", soilV)).isZero();
        assertThat(countAsUser(member, "select count(*) from soil_profile_versions where id = ?", soilV)).isEqualTo(1);
    }

    @Test
    @Transactional
    void globalProfileVersion_isReadableByAll() {
        UUID outsider = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", outsider);
        UUID globalV = jdbc.queryForObject("""
                select v.id from species_profile_versions v
                  join species_profiles p on p.id = v.species_profile_id
                 where p.code = 'POULTRY_LAYER' and p.organization_id is null and v.version = 1
                """, UUID.class);
        assertThat(countAsUser(outsider, "select count(*) from species_profile_versions where id = ?", globalV)).isEqualTo(1);
    }

    @Test
    @Transactional
    void moduleNameWithVersion_isRefused() {
        UUID p = jdbc.queryForObject("select id from species_profiles where code = 'CATTLE' and organization_id is null", UUID.class);
        assertThatThrownBy(() -> jdbc.update("""
                insert into species_profile_versions (species_profile_id, version, params, enabled_calc_modules)
                values (?, 99, '{}'::jsonb, array['fauna.ration@1']::text[])
                """, p)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void oldSpeciesVersion_isUnchanged() {
        var row = jdbc.queryForMap("""
                select v.tracking_mode, v.tracking_unit, v.uses_feed, v.feed_mode,
                       v.harvest_mode, v.output_types, v.allowed_event_types, v.enabled_calc_modules
                  from species_profile_versions v
                  join species_profiles p on p.id = v.species_profile_id
                 where p.code = 'CATTLE' and p.organization_id is null and v.version = 1
                """);
        row.values().forEach(v -> assertThat(v).isNull());
    }
}
