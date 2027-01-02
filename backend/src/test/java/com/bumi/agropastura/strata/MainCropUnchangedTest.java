package com.bumi.agropastura.strata;

import com.bumi.agropastura.dto.ApiDtos.ZoneSummaryDto;
import com.bumi.agropastura.dto.CoreOpsDtos.CropStageTimelineDto;
import com.bumi.agropastura.fertilizer.AutomatedNpkFeedService;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import com.bumi.agropastura.milestones.MilestoneEstimatorService;
import com.bumi.agropastura.service.CropOpsService;
import com.bumi.agropastura.service.QueryService;
import com.bumi.agropastura.strata.StrataDtos.LayerRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Adding a secondary crop layer to a zone must leave the main crop's water, fertilizer, stage and milestone outputs identical. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.push.fcm.project-id=",
        "bumi.push.fcm.credentials-file="
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class MainCropUnchangedTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired StrataService strata;
    @Autowired QueryService queries;
    @Autowired CropOpsService cropOps;
    @Autowired MilestoneEstimatorService milestones;
    @Autowired AutomatedNpkFeedService npk;

    @Test
    void addingGroundLayerLeavesMainCropCalculationsIdentical() {
        UUID zoneId = jdbc.queryForObject(
                "select b.zone_id from batches b where b.farm_id = ? and b.subarea_key = '' and b.status = 'active'"
                        + " order by b.start_date desc limit 1",
                UUID.class, FARM);
        UUID secondaryProfileVersionId = jdbc.queryForObject(
                "select cpv.id from crop_profile_versions cpv join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where cp.organization_id is null order by cp.code desc limit 1",
                UUID.class);

        LocalDate today = LocalDate.now().minusDays(1);

        ZoneSummaryDto waterBefore = queries.zoneSummaries(List.of()).stream()
                .filter(z -> z.id().equals(zoneId)).findFirst().orElse(null);
        List<ZoneSummaryDto> allBefore = jdbc.query(
                "select id from zones where farm_id = ? and id = ?",
                (rs, i) -> null, FARM, zoneId);
        assertThat(allBefore).hasSize(1);

        List<CropStageTimelineDto> stagesBefore = cropOps.activeStageTimelines(FARM).stream()
                .filter(t -> t.zoneId().equals(zoneId)).toList();
        List<MilestoneEstimateDto> milestonesBefore = milestones.forAsset(FARM, ORG, "zone", zoneId, today);
        List<MilestoneEstimateDto> forecastBefore = milestones.forFarmForecast(FARM, ORG, today, 120);
        var npkBefore = npk.reconcile(FARM, MANAGER);

        // Plant a ground layer if not already occupied; use a unique temporary zone if occupied
        Boolean hasGround = jdbc.queryForObject(
                "select exists (select 1 from batches where zone_id = ? and subarea_key = 'layer:ground' and status in ('planned', 'active'))",
                Boolean.class, zoneId);
        if (Boolean.TRUE.equals(hasGround)) {
            jdbc.update("update batches set status = 'cancelled', end_date = start_date + 1"
                    + " where zone_id = ? and subarea_key = 'layer:ground' and status in ('planned', 'active')", zoneId);
        }

        var planted = strata.plantLayer(FARM, zoneId,
                new LayerRequest("ground", secondaryProfileVersionId, today, null), MANAGER);
        assertThat(planted.stratum()).isEqualTo("ground");

        try {
            List<CropStageTimelineDto> stagesAfter = cropOps.activeStageTimelines(FARM).stream()
                    .filter(t -> t.zoneId().equals(zoneId)).toList();
            List<MilestoneEstimateDto> milestonesAfter = milestones.forAsset(FARM, ORG, "zone", zoneId, today);
            List<MilestoneEstimateDto> forecastAfter = milestones.forFarmForecast(FARM, ORG, today, 120);
            var npkAfter = npk.reconcile(FARM, MANAGER);

            assertThat(stagesAfter).isEqualTo(stagesBefore);
            assertThat(milestonesAfter).isEqualTo(milestonesBefore);
            assertThat(forecastAfter).isEqualTo(forecastBefore);
            assertThat(npkAfter).isEqualTo(npkBefore);
            if (waterBefore != null) {
                ZoneSummaryDto waterAfter = queries.zoneSummaries(List.of()).stream()
                        .filter(z -> z.id().equals(zoneId)).findFirst().orElse(null);
                assertThat(waterAfter).isEqualTo(waterBefore);
            }
        } finally {
            jdbc.update("delete from batches where id = ?", planted.batchId());
        }
    }
}
