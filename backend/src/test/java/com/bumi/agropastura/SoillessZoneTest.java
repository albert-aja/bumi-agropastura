package com.bumi.agropastura;

import com.bumi.agropastura.dto.ApiDtos.ZoneSummaryDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.platform.jobs.NightlyScheduler;
import com.bumi.agropastura.service.QueryService;
import com.bumi.agropastura.service.RunFailure;
import com.bumi.agropastura.service.RunService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PR 4 tests verifying soilless zones are listed cleanly, fail water balance with RunFailure, and are skipped nightly. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.jobs.enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class SoillessZoneTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired QueryService queries;
    @Autowired RunService runs;
    @Autowired NightlyScheduler nightly;
    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired JdbcTemplate jdbc;

    private record Env(Farm farm, Zone soilless, Zone withSoil) {}

    private Env setupEnv() {
        UUID orgId = jdbc.queryForObject("insert into organizations (name) values (?) returning id",
                UUID.class, "Org Soil " + UUID.randomUUID().toString().substring(0, 5));
        UUID farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Soil Farm', 'UTC') returning id",
                UUID.class, orgId, "SF-" + UUID.randomUUID().toString().substring(0, 5));
        UUID blockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name, area_m2) values (?, 'B1', 'Block 1', 1000) returning id",
                UUID.class, farmId);
        UUID soilV = jdbc.queryForObject("select id from soil_profile_versions limit 1", UUID.class);
        UUID cropV = jdbc.queryForObject("select id from crop_profile_versions limit 1", UUID.class);
        UUID soillessId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, zone_type, area_m2, soil_profile_version_id) values (?, ?, 'Z-HYDRO', 'Hydro', 'hydroponic', 100, null) returning id",
                UUID.class, farmId, blockId);
        UUID withSoilId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, zone_type, area_m2, soil_profile_version_id) values (?, ?, 'Z-SOIL', 'Soil', 'field', 500, ?) returning id",
                UUID.class, farmId, blockId, soilV);
        jdbc.update("insert into batches (farm_id, zone_id, crop_profile_version_id, stage, start_date, status, subarea_key) values (?, ?, ?, 'mid', ?, 'active', '')",
                farmId, soillessId, cropV, LocalDate.now().minusDays(10));
        return new Env(farms.selectById(farmId), zones.selectById(soillessId), zones.selectById(withSoilId));
    }

    @Test
    @Transactional
    void soillessZone_isListedWithNullSoil() {
        Env e = setupEnv();
        List<ZoneSummaryDto> list = queries.zoneSummaries(List.of(e.farm()));
        ZoneSummaryDto z = list.stream().filter(x -> x.id().equals(e.soilless().getId())).findFirst().orElseThrow();
        assertThat(z.soilCode()).isNull();
        assertThat(z.fieldCapacityMm()).isNull();
        assertThat(z.wiltingPointMm()).isNull();
    }

    @Test
    @Transactional
    void soillessZone_doesNotHideOtherZones() {
        Env e = setupEnv();
        List<ZoneSummaryDto> list = queries.zoneSummaries(List.of(e.farm()));
        assertThat(list).extracting(ZoneSummaryDto::id).containsExactlyInAnyOrder(e.soilless().getId(), e.withSoil().getId());
    }

    @Test
    @Transactional
    void soillessZone_waterBalanceFailsWithReason() {
        Env e = setupEnv();
        var res = runs.run(e.soilless(), LocalDate.now(), "soilless-" + UUID.randomUUID(), null);
        assertThat(res.status()).isEqualTo("failed");
        assertThat(res.errorDetail()).contains("zone has no soil profile");
    }

    @Test
    @Transactional
    void nightly_skipsSoillessZone() {
        Env e = setupEnv();
        int before = jdbc.queryForObject("select count(*) from calc_jobs where subject_id = ?", Integer.class, e.soilless().getId());
        nightly.tick();
        int after = jdbc.queryForObject("select count(*) from calc_jobs where subject_id = ?", Integer.class, e.soilless().getId());
        assertThat(after - before).isZero();
    }
}
