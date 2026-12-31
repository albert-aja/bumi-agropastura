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
class TreeRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant NOW = Instant.parse("2027-01-01T08:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    private static final LocalDate TODAY = LocalDate.parse("2027-01-01");

    @Autowired TreeRules rules;
    @Autowired JdbcTemplate jdbc;

    private UUID farm;

    @BeforeEach
    void fixtures() {
        UUID org = UUID.randomUUID();
        farm = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
    }

    private void block(Integer plantingYear, String... crops) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into blocks (id, farm_id, code, name, planting_year) values (?, ?, ?, 'Block', ?)",
                id, farm, id.toString().substring(0, 8), plantingYear);
        for (String crop : crops) {
            UUID zone = UUID.randomUUID();
            jdbc.update("insert into zones (id, farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                    + " select ?, ?, ?, ?, 'Zone', 100, id from soil_profile_versions limit 1",
                    zone, farm, id, zone.toString().substring(0, 8));
            jdbc.update("insert into batches (farm_id, zone_id, crop_profile_version_id, status, start_date, stage)"
                    + " select ?, ?, v.id, 'active', '2020-01-01', 'mature' from crop_profile_versions v"
                    + " join crop_profiles p on p.id = v.crop_profile_id where p.code = ?"
                    + " and p.organization_id is null order by v.version limit 1", farm, zone, crop);
        }
    }

    private List<String> codes() {
        return rules.cues(new CueContext(farm, ZONE, NOW, CareCueConfig.from(Map.of("horizon_days", 14))))
                .stream().map(CareCueDto::code).toList();
    }

    @Test
    void twoYearOldPalm_isImmature() {
        block(TODAY.getYear() - 2, "OIL_PALM");

        assertEquals(List.of("TREE_IMMATURE_CARE"), codes());
    }

    @Test
    void fourYearOldPalm_isMature() {
        block(TODAY.getYear() - 4, "OIL_PALM");

        assertEquals(List.of("TREE_MATURE_CARE"), codes());
    }

    @Test
    void noBands_noPlantingYear_futureYearOrTwoTreeCrops_giveNone() {
        block(2023, "COCOA");
        block(null, "OIL_PALM");
        block(2028, "OIL_PALM");
        block(2023, "OIL_PALM", "COCOA");

        assertEquals(List.of(), codes());
    }
}
