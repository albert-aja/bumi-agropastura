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
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CropStageRulesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final Instant NOW = Instant.parse("2027-01-01T08:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    private static final LocalDate TODAY = LocalDate.parse("2027-01-01");

    @Autowired CropStageRules rules;
    @Autowired JdbcTemplate jdbc;

    private UUID org, farm;

    @BeforeEach
    void fixtures() {
        org = UUID.randomUUID();
        farm = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'Org')", org);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone)"
                + " values (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta')", farm, org);
    }

    private static final String MAPPED = "{\"stages\":{\"vegetative\":{\"kc\":0.8},\"silking\":{\"kc\":1.2}},"
            + "\"lifecycle\":[\"vegetative\",\"silking\"],"
            + "\"critical_stages\":{\"silking\":\"silking\",\"vegetative\":\"unknown_kind\"}}";

    /** A batch of a new organization profile; returns the profile version. */
    private UUID batch(String params, String status, String stage, LocalDate stageStarted) {
        UUID profile = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID zone = UUID.randomUUID();
        jdbc.update("insert into crop_profiles (id, code, name, category, organization_id)"
                + " values (?, ?, 'Corn', 'annual_row', ?)", profile, profile.toString().substring(0, 12), org);
        jdbc.update("insert into crop_profile_versions (id, crop_profile_id, version, params)"
                + " values (?, ?, 1, ?::jsonb)", version, profile, params);
        jdbc.update("insert into zones (id, farm_id, code, name, area_m2, soil_profile_version_id)"
                + " select ?, ?, ?, 'Zone', 100, id from soil_profile_versions limit 1",
                zone, farm, zone.toString().substring(0, 8));
        jdbc.update("insert into batches (farm_id, zone_id, crop_profile_version_id, status, start_date, stage,"
                        + " stage_updated_on) values (?, ?, ?, ?, ?::date, ?, ?::date)",
                farm, zone, version, status, stageStarted.toString(), stage, stageStarted.toString());
        return version;
    }

    private List<CareCueDto> cues() {
        return rules.cues(new CueContext(farm, ZONE, NOW, CareCueConfig.from(Map.of("horizon_days", 14))));
    }

    @Test
    void currentMappedStage_givesTheCue() {
        batch(MAPPED, "active", "silking", TODAY.minusDays(2));

        CareCueDto cue = cues().get(0);
        assertEquals("CRITICAL_STAGE", cue.code());
        assertEquals("silking", cue.params().get("kind"));
        assertNull(cue.params().get("expectedOn"));
    }

    @Test
    void expectedStage_startsThreeDaysBefore() {
        UUID version = batch(MAPPED, "active", "vegetative", TODAY.minusDays(5));
        jdbc.update("insert into farm_crop_stage_durations (farm_id, crop_profile_version_id, stage, duration_days,"
                + " updated_by) values (?, ?, 'vegetative', 10, ?)", farm, version, UUID.randomUUID());

        CareCueDto cue = cues().get(0);
        assertEquals(TODAY.plusDays(5).toString(), cue.params().get("expectedOn"));
        assertEquals(TODAY.plusDays(2).atStartOfDay(ZONE).toInstant(), cue.showFrom().toInstant());
    }

    @Test
    void noKey_emptyStagesOrAClosedBatch_givesNone() {
        batch("{\"stages\":{\"silking\":{\"kc\":1.2}}}", "active", "silking", TODAY);
        batch("{\"stages\":{}}", "active", "silking", TODAY);
        batch(MAPPED, "closed", "silking", TODAY);

        assertEquals(List.of(), cues());
    }
}
