package com.bumi.agropastura.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class UnconfirmedValuesServiceTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired UnconfirmedValuesService service;
    @Autowired JdbcTemplate jdbc;

    UUID org, farm, zone;
    UUID confirmedCfg, placeholderCfg, confirmedCrop, placeholderCrop, confirmedSoil, placeholderSoil;

    @BeforeEach
    void fixtures() {
        org = jdbc.queryForObject("insert into organizations (name) values ('Unconfirmed Test') returning id", UUID.class);
        farm = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'UF', 'UF', 'Asia/Jakarta') returning id",
                UUID.class, org);
        confirmedSoil = insertSoilVersion(1, "confirmed by agronomist");
        placeholderSoil = insertSoilVersion(2, "PLACEHOLDER soil pending review");
        confirmedCrop = insertCropVersion(1, "confirmed by agronomist");
        placeholderCrop = insertCropVersion(2, "seed v1; kc values are placeholders pending agronomy review");
        zone = jdbc.queryForObject("""
                insert into zones (farm_id, code, name, area_m2, soil_profile_version_id)
                values (?, 'Z1', 'Z1', 1000, ?) returning id""", UUID.class, farm, confirmedSoil);
        confirmedCfg = insertConfig("test.unconfirmed.cfg", 1, org, "2026-01-01", "confirmed by agronomist");
        placeholderCfg = insertConfig("test.unconfirmed.cfg", 2, org, "2026-01-02", "PLACEHOLDER pending review");
    }

    private UUID insertConfig(String module, int version, UUID orgId, String from, String notes) {
        return jdbc.queryForObject("""
                insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
                values (?, ?, 1, ?::date, ?, '{}'::jsonb, ?) returning id""",
                UUID.class, module, version, from, orgId, notes);
    }

    private UUID insertCropVersion(int salt, String notes) {
        UUID crop = jdbc.queryForObject(
                "insert into crop_profiles (code, name, category, organization_id) values (?, 'C', 'annual_row', ?) returning id",
                UUID.class, "CROP_" + salt + "_" + UUID.randomUUID().toString().substring(0, 6), org);
        return jdbc.queryForObject("""
                insert into crop_profile_versions (crop_profile_id, version, params, notes)
                values (?, 1, '{}'::jsonb, ?) returning id""", UUID.class, crop, notes);
    }

    private UUID insertSoilVersion(int salt, String notes) {
        UUID soil = jdbc.queryForObject(
                "insert into soil_profiles (code, name, organization_id) values (?, 'S', ?) returning id",
                UUID.class, "SOIL_" + salt + "_" + UUID.randomUUID().toString().substring(0, 6), org);
        return jdbc.queryForObject("""
                insert into soil_profile_versions (soil_profile_id, version, field_capacity_mm, wilting_point_mm,
                    max_daily_drainage_rate_mm, readily_available_fraction, runoff_factor, notes)
                values (?, 1, 150, 70, 30, 0.5, 0.1, ?) returning id""", UUID.class, soil, notes);
    }

    private UUID insertRun(UUID configId) {
        return jdbc.queryForObject("""
                insert into calculation_runs (farm_id, zone_id, subject_type, subject_id, calc_date, module,
                    calc_config_version_id, idempotency_key, status)
                values (?, ?, 'zone', ?, date '2026-03-01', 'water_balance', ?, ?, 'completed') returning id""",
                UUID.class, farm, zone, zone, configId, "k-" + UUID.randomUUID());
    }

    private void addRef(UUID runId, String refType, UUID refId) {
        jdbc.update("insert into run_input_refs (run_id, ref_type, ref_id) values (?, ?, ?)", runId, refType, refId);
    }

    @Test
    void run_trueWhenItsSettingIsAPlaceholder() {
        UUID runId = insertRun(placeholderCfg);
        assertTrue(service.run(runId));
    }

    @Test
    void run_trueWhenOnlyACropOrSoilRowIsAPlaceholder() {
        UUID cropRun = insertRun(confirmedCfg);
        addRef(cropRun, "crop_profile_version", placeholderCrop);
        assertTrue(service.run(cropRun));

        UUID soilRun = insertRun(confirmedCfg);
        addRef(soilRun, "soil_profile_version", placeholderSoil);
        assertTrue(service.run(soilRun));
    }

    @Test
    void run_falseWhenAllAreConfirmed() {
        UUID runId = insertRun(confirmedCfg);
        addRef(runId, "crop_profile_version", confirmedCrop);
        addRef(runId, "soil_profile_version", confirmedSoil);
        assertFalse(service.run(runId));
    }

    @Test
    void modules_listsOnlyTheSettingInForce() {
        String mod = "test.unconfirmed.effective";
        insertConfig(mod, 1, null, "2026-01-01", "PLACEHOLDER global");
        insertConfig(mod, 1, org, "2026-06-01", "confirmed by agronomist");

        assertTrue(service.modules(farm, LocalDate.of(2026, 5, 31)).contains(mod));
        assertFalse(service.modules(farm, LocalDate.of(2026, 6, 1)).contains(mod));
    }

    @Test
    void modules_waterBalance_countsCropValues() {
        insertConfig("water_balance", 1, org, "2026-01-01", "confirmed by agronomist");
        jdbc.update("""
                insert into batches (farm_id, zone_id, subarea_key, crop_profile_version_id, status, start_date, stage)
                values (?, ?, '', ?, 'active', date '2026-01-01', 'growing')""", farm, zone, placeholderCrop);

        List<String> mods = service.modules(farm, LocalDate.of(2026, 3, 1));
        assertTrue(mods.contains("water_balance"));
    }
}
