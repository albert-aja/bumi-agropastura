package com.bumi.agropastura.strata;

import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaCohortRequest;
import com.bumi.agropastura.aquaculture.AquacultureService;
import com.bumi.agropastura.cropprotection.CropProtectionCatalogService;
import com.bumi.agropastura.cycles.CycleCloseService;
import com.bumi.agropastura.dto.CoreOpsDtos.HarvestRequest;
import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.finance.CostingBatchService;
import com.bumi.agropastura.finance.CostingBatchTrigger;
import com.bumi.agropastura.lots.ProductionLotService;
import com.bumi.agropastura.service.CropOpsService;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.push.fcm.project-id=",
        "bumi.push.fcm.credentials-file="
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class StrataApiTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID OTHER_FARM = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String WORKER = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate DAY = LocalDate.now().minusDays(2);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CropProtectionCatalogService protection;
    @Autowired CycleCloseService cycles;
    @Autowired CostingBatchTrigger costingTrigger;
    @Autowired CropOpsService cropOps;
    @Autowired CostingBatchService costing;
    @Autowired AquacultureService aqua;

    private final String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    private UUID blockId;
    private UUID zoneId;
    private UUID emptyZoneId;
    private UUID mainProfileVersionId;
    private UUID secondaryProfileVersionId;
    private UUID mainBatchId;

    @BeforeEach
    void setUp() {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'field_ops', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG);
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'aquaculture', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG);

        List<UUID> profiles = jdbc.queryForList(
                "select cpv.id from crop_profile_versions cpv join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where cp.organization_id is null order by cp.code asc limit 2",
                UUID.class);
        mainProfileVersionId = profiles.get(0);
        secondaryProfileVersionId = profiles.size() > 1 ? profiles.get(1) : profiles.get(0);

        blockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name, area_m2) values (?, ?, ?, 1000) returning id",
                UUID.class, FARM, "BLK-ST-" + tag, "Strata Block " + tag);
        UUID soilId = jdbc.queryForObject("select id from soil_profile_versions limit 1", UUID.class);
        zoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, ?, ?, 500, ?) returning id",
                UUID.class, FARM, blockId, "ZN-ST-" + tag, "Strata Zone " + tag, soilId);
        emptyZoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, ?, ?, 500, ?) returning id",
                UUID.class, FARM, blockId, "ZN-EM-" + tag, "Empty Zone " + tag, soilId);
        mainBatchId = jdbc.queryForObject(
                "insert into batches (farm_id, zone_id, subarea_key, crop_profile_version_id, status, start_date, stage, stage_updated_on)"
                        + " values (?, ?, '', ?, 'active', ?, 'vegetative', ?) returning id",
                UUID.class, FARM, zoneId, mainProfileVersionId, Date.valueOf(DAY.minusDays(30)), Date.valueOf(DAY.minusDays(30)));
    }

    // ---------------------------------------------------------------- Task C1

    @Test
    void secondLayerIsAcceptedAndListed() throws Exception {
        var res = plant(zoneId, "middle", secondaryProfileVersionId, DAY, null, "k1-" + tag, MANAGER);
        assertThat(res.getStatus()).isEqualTo(201);
        String body = res.getContentAsString();
        assertThat(JsonPath.<String>read(body, "$.stratum")).isEqualTo("middle");
        assertThat(JsonPath.<Boolean>read(body, "$.mainCrop")).isFalse();

        var listRes = mvc.perform(MockMvcRequestBuilders.get("/api/v1/farms/{f}/zones/{z}/layers", FARM, zoneId)
                        .with(jwt().jwt(j -> j.subject(MANAGER))))
                .andReturn().getResponse();
        assertThat(listRes.getStatus()).isEqualTo(200);
        List<String> strata = JsonPath.read(listRes.getContentAsString(), "$[*].stratum");
        assertThat(strata).containsExactly(null, "middle");
    }

    @Test
    void sameLayerTwiceConflicts() throws Exception {
        assertThat(plant(zoneId, "ground", secondaryProfileVersionId, DAY, null, "k2a-" + tag, MANAGER).getStatus())
                .isEqualTo(201);
        assertThat(plant(zoneId, "ground", secondaryProfileVersionId, DAY, null, "k2b-" + tag, MANAGER).getStatus())
                .isEqualTo(409);
    }

    @Test
    void layerWithoutMainCropIsRefused() throws Exception {
        var res = plant(emptyZoneId, "ground", secondaryProfileVersionId, DAY, null, "k3-" + tag, MANAGER);
        assertThat(res.getStatus()).isEqualTo(409);
        assertThat(res.getContentAsString()).contains("NO_MAIN_CROP");
    }

    @Test
    void unknownStageIsRefused() throws Exception {
        var res = plant(zoneId, "ground", secondaryProfileVersionId, DAY, "nonexistent_stage", "k4-" + tag, MANAGER);
        assertThat(res.getStatus()).isEqualTo(400);
    }

    @Test
    void sameKeyReplaysAndOtherBodyConflicts() throws Exception {
        var first = plant(zoneId, "ground", secondaryProfileVersionId, DAY, null, "k5-" + tag, MANAGER);
        var replay = plant(zoneId, "ground", secondaryProfileVersionId, DAY, null, "k5-" + tag, MANAGER);
        assertThat(JsonPath.<String>read(replay.getContentAsString(), "$.batchId"))
                .isEqualTo(JsonPath.<String>read(first.getContentAsString(), "$.batchId"));

        var conflict = plant(zoneId, "middle", secondaryProfileVersionId, DAY, null, "k5-" + tag, MANAGER);
        assertThat(conflict.getStatus()).isEqualTo(409);
    }

    @Test
    void otherFarmAndWorkerRoleRefused() throws Exception {
        assertThat(plant(zoneId, "ground", secondaryProfileVersionId, DAY, null, "k6a-" + tag, WORKER).getStatus())
                .isEqualTo(403);
        var otherRes = mvc.perform(MockMvcRequestBuilders.post("/api/v1/farms/{f}/zones/{z}/layers", OTHER_FARM, zoneId)
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .header("Idempotency-Key", "k6b-" + tag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"stratum":"ground","cropProfileVersionId":"%s","startDate":"%s"}
                                """.formatted(secondaryProfileVersionId, DAY)))
                .andReturn().getResponse();
        assertThat(otherRes.getStatus()).isEqualTo(403);
    }

    @Test
    void protectionChecksEveryLayer() throws Exception {
        var res = plant(zoneId, "middle", secondaryProfileVersionId, DAY, null, "k7-" + tag, MANAGER);
        assertThat(res.getStatus()).isEqualTo(201);

        String secondCode = jdbc.queryForObject(
                "select cp.code from crop_profile_versions cpv join crop_profiles cp on cp.id = cpv.crop_profile_id where cpv.id = ?",
                String.class, secondaryProfileVersionId);
        String mainCode = jdbc.queryForObject(
                "select cp.code from crop_profile_versions cpv join crop_profiles cp on cp.id = cpv.crop_profile_id where cpv.id = ?",
                String.class, mainProfileVersionId);
        assertThat(secondCode).isNotEqualTo(mainCode);

        UUID productId = jdbc.queryForObject(
                "insert into crop_protection_products (organization_id, code, name, active_ingredient, category, is_active)"
                        + " values (?, ?, ?, 'test_ai', 'fungicide', true) returning id",
                UUID.class, ORG, "PROD-ST-" + tag, "Strata Product " + tag);
        jdbc.update("insert into crop_protection_product_versions (product_id, organization_id, version_no, effective_from,"
                        + " default_phi_days, crop_phi_overrides) values (?, ?, 1, ?, 3, ?::jsonb)",
                productId, ORG, Date.valueOf(DAY.minusDays(60)),
                "{\"" + secondCode + "\": 21}");

        var resolved = protection.resolveLatestVersionForProduct(FARM, productId, zoneId, DAY);
        assertThat(resolved.waitingDays().phiDays()).isEqualTo(21);
        assertThat(resolved.waitingDays().matchedCropOverride()).isTrue();
    }

    @Test
    void closingOneLayerKeepsTheOther() throws Exception {
        var res = plant(zoneId, "ground", secondaryProfileVersionId, DAY.minusDays(5), null, "k8-" + tag, MANAGER);
        UUID groundBatchId = UUID.fromString(JsonPath.read(res.getContentAsString(), "$.batchId"));

        var before = cycles.cropBatches(FARM, zoneId);
        assertThat(before).hasSize(2);
        assertThat(before).anyMatch(b -> b.id().equals(groundBatchId) && "ground".equals(b.stratum()));

        cycles.closeCrop(FARM, groundBatchId, DAY.minusDays(1), UUID.fromString(MANAGER));

        var after = cycles.cropBatches(FARM, zoneId);
        assertThat(after).anyMatch(b -> b.id().equals(mainBatchId) && "active".equals(b.status()));
        assertThat(after).anyMatch(b -> b.id().equals(groundBatchId) && "closed".equals(b.status()));
    }

    @Test
    void costingTriggerQueuesEveryLayer() throws Exception {
        var res = plant(zoneId, "ground", secondaryProfileVersionId, DAY, null, "k9-" + tag, MANAGER);
        UUID groundBatchId = UUID.fromString(JsonPath.read(res.getContentAsString(), "$.batchId"));

        costingTrigger.handle(new DomainEvent(
                UUID.randomUUID(), ORG, FARM, DomainEventPublisher.HARVEST_RECORDED, "zone", zoneId,
                Map.of("zoneId", zoneId.toString())));

        List<UUID> queued = jdbc.queryForList(
                "select subject_id from calc_jobs where farm_id = ? and module_key = 'costing.batch'"
                        + " and subject_type = 'batch' and subject_id in (?, ?)",
                UUID.class, FARM, mainBatchId, groundBatchId);
        assertThat(queued).contains(mainBatchId, groundBatchId);
    }

    // ---------------------------------------------------------------- Task C2

    @Test
    void harvestNamesItsLayerAndWithoutLayerGoesToMainCrop() throws Exception {
        var res = plant(zoneId, "middle", secondaryProfileVersionId, DAY.minusDays(10), null, "k10-" + tag, MANAGER);
        UUID middleBatchId = UUID.fromString(JsonPath.read(res.getContentAsString(), "$.batchId"));

        OffsetDateTime at = DAY.atTime(10, 0).atOffset(ZoneOffset.UTC);
        var layerHarvest = cropOps.harvestWithLot(FARM, new HarvestRequest(
                UUID.randomUUID(), zoneId, new BigDecimal("25.000"), "kg", "A", "middle harvest",
                at, null, false, null, middleBatchId), UUID.fromString(MANAGER), false);
        UUID layerLotSource = jdbc.queryForObject(
                "select source_batch_id from trace_lots where id = ?", UUID.class, layerHarvest.lotId());
        assertThat(layerLotSource).isEqualTo(middleBatchId);

        var mainHarvest = cropOps.harvestWithLot(FARM, new HarvestRequest(
                UUID.randomUUID(), zoneId, new BigDecimal("40.000"), "kg", "A", "main harvest",
                at.plusHours(1), null, false, null, null), UUID.fromString(MANAGER), false);
        UUID mainLotSource = jdbc.queryForObject(
                "select source_batch_id from trace_lots where id = ?", UUID.class, mainHarvest.lotId());
        assertThat(mainLotSource).isEqualTo(mainBatchId);
    }

    @Test
    void harvestOfAnotherZonesLayerAndOutsideDatesRefused() throws Exception {
        UUID otherZoneBatch = jdbc.queryForObject(
                "insert into batches (farm_id, zone_id, subarea_key, crop_profile_version_id, status, start_date, stage, stage_updated_on)"
                        + " values (?, ?, '', ?, 'active', ?, 'vegetative', ?) returning id",
                UUID.class, FARM, emptyZoneId, mainProfileVersionId, Date.valueOf(DAY.minusDays(10)), Date.valueOf(DAY.minusDays(10)));

        OffsetDateTime at = DAY.atTime(10, 0).atOffset(ZoneOffset.UTC);
        assertThatThrownBy(() -> cropOps.harvestWithLot(FARM, new HarvestRequest(
                UUID.randomUUID(), zoneId, new BigDecimal("10.000"), "kg", null, null,
                at, null, false, null, otherZoneBatch), UUID.fromString(MANAGER), false))
                .hasMessageContaining("zone");

        OffsetDateTime beforeStart = DAY.minusDays(20).atTime(10, 0).atOffset(ZoneOffset.UTC);
        assertThatThrownBy(() -> cropOps.harvestWithLot(FARM, new HarvestRequest(
                UUID.randomUUID(), emptyZoneId, new BigDecimal("10.000"), "kg", null, null,
                beforeStart, null, false, null, otherZoneBatch), UUID.fromString(MANAGER), false))
                .hasMessageContaining("outside");
    }

    @Test
    void costPerKgUsesOnlyTheLayersOwnHarvest() throws Exception {
        var res = plant(zoneId, "middle", secondaryProfileVersionId, DAY.minusDays(10), null, "k11-" + tag, MANAGER);
        UUID middleBatchId = UUID.fromString(JsonPath.read(res.getContentAsString(), "$.batchId"));

        OffsetDateTime at = DAY.atTime(10, 0).atOffset(ZoneOffset.UTC);
        cropOps.harvestWithLot(FARM, new HarvestRequest(
                UUID.randomUUID(), zoneId, new BigDecimal("100.000"), "kg", null, null,
                at, null, false, null, mainBatchId), UUID.fromString(MANAGER), false);
        cropOps.harvestWithLot(FARM, new HarvestRequest(
                UUID.randomUUID(), zoneId, new BigDecimal("20.000"), "kg", null, null,
                at.plusHours(1), null, false, null, middleBatchId), UUID.fromString(MANAGER), false);

        jdbc.update("insert into farm_expenses (id, farm_id, expense_date, category, target_type, batch_id, description, amount_idr, currency, recorded_by)"
                        + " values (?, ?, ?, 'other', 'batch', ?, 'layer input', 200000, 'IDR', ?)",
                UUID.randomUUID(), FARM, Date.valueOf(DAY), middleBatchId, UUID.fromString(MANAGER));

        var analysis = costing.analyze(FARM, "batch", middleBatchId, DAY.minusDays(15), DAY, null, null);
        assertThat(analysis.outputKg()).isEqualByComparingTo("20.0");
        assertThat(analysis.unitCostPerKg()).isEqualByComparingTo("10000.00");
    }

    // ---------------------------------------------------------------- Task C3

    @Test
    void waterLayerNeedsPolycultureAndTwoCohortsMayShareAWaterLayer() {
        UUID unitId = jdbc.queryForObject(
                "insert into water_units (farm_id, code, name, unit_type, water_type, volume_m3)"
                        + " values (?, ?, ?, 'earthen_pond', 'freshwater', 50) returning id",
                UUID.class, FARM, "POND-ST-" + tag, "Strata Pond " + tag);
        UUID profileVersionId = jdbc.queryForObject(
                "select id from aqua_profile_versions limit 1", UUID.class);

        assertThatThrownBy(() -> aqua.createCohort(FARM, new AquaCohortRequest(
                "COH-M-" + tag, unitId, profileVersionId, "active", "monoculture", "default",
                DAY, null, 100L, null, null, "surface"), UUID.fromString(MANAGER)))
                .isInstanceOf(IllegalArgumentException.class);

        var first = aqua.createCohort(FARM, new AquaCohortRequest(
                "COH-P1-" + tag, unitId, profileVersionId, "active", "polyculture", "slot_a",
                DAY, null, 100L, null, null, "bottom"), UUID.fromString(MANAGER));
        var second = aqua.createCohort(FARM, new AquaCohortRequest(
                "COH-P2-" + tag, unitId, profileVersionId, "active", "polyculture", "slot_b",
                DAY, null, 100L, null, null, "bottom"), UUID.fromString(MANAGER));

        assertThat(first.waterLayer()).isEqualTo("bottom");
        assertThat(second.waterLayer()).isEqualTo("bottom");
    }

    private MockHttpServletResponse plant(UUID z, String stratum, UUID profileVersionId, LocalDate startDate,
                                        String stage, String key, String user) throws Exception {
        String stageJson = stage == null ? "" : ",\"stage\":\"" + stage + "\"";
        return mvc.perform(MockMvcRequestBuilders.post("/api/v1/farms/{f}/zones/{z}/layers", FARM, z)
                        .with(jwt().jwt(j -> j.subject(user)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"stratum":"%s","cropProfileVersionId":"%s","startDate":"%s"%s}
                                """.formatted(stratum, profileVersionId, startDate, stageJson)))
                .andReturn().getResponse();
    }
}
