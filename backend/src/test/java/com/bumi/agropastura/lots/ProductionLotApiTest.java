package com.bumi.agropastura.lots;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ProductionLotApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID owner, farmManager, supervisor, operator, stranger;
    UUID orgId, otherOrgId, farmId, otherFarmId, blockId, zoneId, penId, groupId;

    @BeforeEach
    void fixtures() {
        owner = UUID.randomUUID();
        farmManager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(owner, farmManager, supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Lots') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherLots') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, owner);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, farmManager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'LOT-1', 'Lot Farm', 'Asia/Jakarta') returning id",
                UUID.class, orgId);
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'LOT-2', 'Other Farm', 'Asia/Jakarta') returning id",
                UUID.class, otherOrgId);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['crop','livestock'])", farmId, farmManager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role) values (?, ?, 'supervisor')", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role) values (?, ?, 'field_operator')", farmId, operator);

        blockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name) values (?, 'B-L1', 'Block L1') returning id", UUID.class, farmId);
        UUID soilVerId = jdbc.queryForObject(
                "select spv.id from soil_profile_versions spv join soil_profiles sp on sp.id = spv.soil_profile_id"
                        + " where sp.organization_id is null order by sp.code, spv.version desc limit 1", UUID.class);
        zoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, 'Z-L1', 'Zone L1', 10000, ?) returning id", UUID.class, farmId, blockId, soilVerId);
        UUID palmVerId = jdbc.queryForObject(
                "select cpv.id from crop_profile_versions cpv join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where cp.code = 'OIL_PALM' and cp.organization_id is null order by cpv.version desc limit 1", UUID.class);
        jdbc.update("insert into batches (farm_id, zone_id, crop_profile_version_id, status, start_date, stage)"
                + " values (?, ?, ?, 'active', date '2026-01-01', 'mature')", farmId, zoneId, palmVerId);

        penId = jdbc.queryForObject(
                "insert into livestock_pens (farm_id, code, name) values (?, 'P-1', 'Pen 1') returning id", UUID.class, farmId);
        groupId = jdbc.queryForObject(
                "insert into animal_groups (farm_id, code, name, species, pen_id, initial_head)"
                        + " values (?, 'G-1', 'Dairy Herd', 'cattle', ?, 12) returning id", UUID.class, farmId, penId);
    }

    @Test
    void palmHarvest_createsLot_andResendMakesOnlyOne() throws Exception {
        UUID entryId = UUID.randomUUID();
        String body = "{\"id\":\"" + entryId + "\",\"blockId\":\"" + blockId + "\",\"zoneId\":\"" + zoneId + "\","
                + "\"harvestDate\":\"2026-12-20\",\"bunchCount\":42,\"grade\":\"A\",\"rejectedQuantity\":2,"
                + "\"observedAt\":\"2026-12-20T08:00:00+07:00\"}";

        String r1 = mvc.perform(post("/api/v1/farms/" + farmId + "/palm-harvest/entries")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(entryId.toString()))
                .andExpect(jsonPath("$.lotCode").value("PALM-20261220-" + entryId.toString().substring(0, 8).toUpperCase()))
                .andExpect(jsonPath("$.lotStatus").value("active"))
                .andReturn().getResponse().getContentAsString();

        String r2 = mvc.perform(post("/api/v1/farms/" + farmId + "/palm-harvest/entries")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertEquals(json.readTree(r1).get("lotId").asText(), json.readTree(r2).get("lotId").asText());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from trace_lots where farm_id = ? and origin_domain = 'palm_harvest'",
                Integer.class, farmId));

        String lotId = json.readTree(r1).get("lotId").asText();
        mvc.perform(get("/api/v1/farms/" + farmId + "/lots/" + lotId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.uomCode").value("bunch"))
                .andExpect(jsonPath("$.lot.weightKg").doesNotExist())
                .andExpect(jsonPath("$.lot.grade").value("A"))
                .andExpect(jsonPath("$.lot.rejectedQuantity").value(2))
                .andExpect(jsonPath("$.lot.productCode").value("OIL_PALM"));
    }

    @Test
    void palmHarvest_insidePhi_startsQuarantined_andManagerReleases() throws Exception {
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones/" + zoneId + "/treatments")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productName\":\"Glyphosate\",\"appliedAt\":\"2026-12-10T08:00:00+07:00\",\"phiDays\":7}"))
                .andExpect(status().isCreated());

        UUID entryId = UUID.randomUUID();
        String res = mvc.perform(post("/api/v1/farms/" + farmId + "/palm-harvest/entries")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + entryId + "\",\"blockId\":\"" + blockId + "\",\"zoneId\":\"" + zoneId + "\","
                                + "\"harvestDate\":\"2026-12-14\",\"bunchCount\":15,"
                                + "\"observedAt\":\"2026-12-14T08:00:00+07:00\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lotStatus").value("quarantined"))
                .andReturn().getResponse().getContentAsString();
        String lotId = json.readTree(res).get("lotId").asText();

        mvc.perform(get("/api/v1/farms/" + farmId + "/lots/" + lotId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.quarantineReason").value("PHI_HOLD"));

        mvc.perform(post("/api/v1/farms/" + farmId + "/lots/" + lotId + "/release")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .header("Idempotency-Key", "rel-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Lab cleared residue below limit\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.quarantineReleaseReason").value("Lab cleared residue below limit"));
    }

    @Test
    void harvestReport_offlineInsidePhi_quarantined_andCorrectionLinksBothLots() throws Exception {
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones/" + zoneId + "/treatments")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productName\":\"Spray X\",\"appliedAt\":\"2026-12-01T08:00:00+07:00\",\"phiDays\":10}"))
                .andExpect(status().isCreated());

        UUID h1 = UUID.randomUUID();
        String r1 = mvc.perform(post("/api/v1/farms/" + farmId + "/harvest-reports")
                        .header("X-Client-Platform", "mobile")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + h1 + "\",\"zoneId\":\"" + zoneId + "\",\"quantity\":100,"
                                + "\"uom\":\"kg\",\"grade\":\"B\",\"observedAt\":\"2026-12-05T09:00:00+07:00\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lotStatus").value("quarantined"))
                .andReturn().getResponse().getContentAsString();
        String oldLotId = json.readTree(r1).get("lotId").asText();

        UUID h2 = UUID.randomUUID();
        String r2 = mvc.perform(post("/api/v1/farms/" + farmId + "/harvest-reports")
                        .header("X-Client-Platform", "mobile")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + h2 + "\",\"zoneId\":\"" + zoneId + "\",\"quantity\":120,"
                                + "\"uom\":\"kg\",\"grade\":\"A\",\"observedAt\":\"2026-12-05T09:00:00+07:00\","
                                + "\"correctsId\":\"" + h1 + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String newLotId = json.readTree(r2).get("lotId").asText();

        mvc.perform(get("/api/v1/farms/" + farmId + "/lots/" + oldLotId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.status").value("voided"))
                .andExpect(jsonPath("$.downstream[0].relationType").value("correction"))
                .andExpect(jsonPath("$.downstream[0].childLotId").value(newLotId));

        mvc.perform(get("/api/v1/farms/" + farmId + "/lots/" + newLotId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.correctsLotId").value(oldLotId))
                .andExpect(jsonPath("$.upstream[0].relationType").value("correction"))
                .andExpect(jsonPath("$.upstream[0].parentLotId").value(oldLotId));
    }

    @Test
    void lotInUse_cannotBeVoidedOrCorrected() throws Exception {
        UUID h1 = UUID.randomUUID();
        String r1 = mvc.perform(post("/api/v1/farms/" + farmId + "/harvest-reports")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + h1 + "\",\"zoneId\":\"" + zoneId + "\",\"quantity\":50,"
                                + "\"uom\":\"kg\",\"observedAt\":\"2026-12-18T09:00:00+07:00\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID oldLotId = UUID.fromString(json.readTree(r1).get("lotId").asText());

        UUID childLotId = UUID.randomUUID();
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " quantity, uom_code, status) values (?,?,?,'CHILD-1','internal_transfer','transfer',50,'kg','active')",
                childLotId, orgId, farmId);
        jdbc.update("insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id,"
                        + " relation_type, source_domain, quantity, uom_code)"
                        + " values (?,?,?,?,'internal_transfer','transfer',50,'kg')",
                orgId, farmId, oldLotId, childLotId);

        mvc.perform(post("/api/v1/farms/" + farmId + "/harvest-reports")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"zoneId\":\"" + zoneId + "\",\"quantity\":50,"
                                + "\"uom\":\"kg\",\"observedAt\":\"2026-12-18T09:00:00+07:00\","
                                + "\"correctsId\":\"" + h1 + "\",\"voided\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOT_IN_USE"));
    }

    @Test
    void livestockOutput_createsMilkAndWoolLots() throws Exception {
        UUID milkId = UUID.randomUUID();
        UUID woolId = UUID.randomUUID();
        mvc.perform(post("/api/v1/farms/" + farmId + "/animal-groups/" + groupId + "/events")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + milkId + "\",\"type\":\"output\",\"product\":\"milk\","
                                + "\"quantity\":80,\"uom\":\"l\",\"observedAt\":\"2026-12-21T06:00:00+07:00\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/" + farmId + "/animal-groups/" + groupId + "/events")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + woolId + "\",\"type\":\"output\",\"product\":\"wool\","
                                + "\"quantity\":12.5,\"uom\":\"kg\",\"observedAt\":\"2026-12-21T07:00:00+07:00\"}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/farms/" + farmId + "/lots?lotKind=livestock_output")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.productCode == 'milk')].uomCode").value("L"))
                .andExpect(jsonPath("$[?(@.productCode == 'wool')].weightKg").value(12.5));
    }

    @Test
    void retroactiveTreatment_quarantinesExistingHarvestLot() throws Exception {
        UUID h1 = UUID.randomUUID();
        String r1 = mvc.perform(post("/api/v1/farms/" + farmId + "/harvest-reports")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + h1 + "\",\"zoneId\":\"" + zoneId + "\",\"quantity\":75,"
                                + "\"uom\":\"kg\",\"observedAt\":\"2026-12-12T08:00:00+07:00\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lotStatus").value("active"))
                .andReturn().getResponse().getContentAsString();
        String lotId = json.readTree(r1).get("lotId").asText();

        mvc.perform(post("/api/v1/farms/" + farmId + "/zones/" + zoneId + "/treatments")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productName\":\"Late Spray\",\"appliedAt\":\"2026-12-10T08:00:00+07:00\",\"phiDays\":5}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/farms/" + farmId + "/lots/" + lotId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.status").value("quarantined"))
                .andExpect(jsonPath("$.lot.quarantineReason").value("RETRO_PHI_HOLD"));
    }

    @Test
    void backfill_createsMissingLotsIdempotently() throws Exception {
        UUID rawId = UUID.randomUUID();
        jdbc.update("insert into harvest_reports (id, farm_id, zone_id, quantity, uom, observed_at, recorded_by)"
                        + " values (?, ?, ?, 33, 'crate', ?, ?)",
                rawId, farmId, zoneId, OffsetDateTime.of(2026, 11, 15, 3, 0, 0, 0, ZoneOffset.UTC), operator);

        String body = "{\"from\":\"2026-11-01\",\"to\":\"2026-11-30\"}";
        String first = mvc.perform(post("/api/v1/farms/" + farmId + "/lots/backfill")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .header("Idempotency-Key", "bf-1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode f1 = json.readTree(first);
        assertEquals(1, f1.get("created").asInt());
        assertEquals(0, f1.get("skipped").asInt());

        String second = mvc.perform(post("/api/v1/farms/" + farmId + "/lots/backfill")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .header("Idempotency-Key", "bf-2")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode f2 = json.readTree(second);
        assertEquals(0, f2.get("created").asInt());
        assertEquals(1, f2.get("skipped").asInt());
    }

    @Test
    void crossFarm_role_andScopeRefusals() throws Exception {
        UUID h1 = UUID.randomUUID();
        String r1 = mvc.perform(post("/api/v1/farms/" + farmId + "/harvest-reports")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + h1 + "\",\"zoneId\":\"" + zoneId + "\",\"quantity\":10,"
                                + "\"uom\":\"kg\",\"observedAt\":\"2026-12-22T08:00:00+07:00\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String lotId = json.readTree(r1).get("lotId").asText();

        // Cross-farm refusals
        mvc.perform(get("/api/v1/farms/" + farmId + "/lots").with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmId + "/lots/" + lotId).with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/" + otherFarmId + "/lots/" + lotId + "/release")
                        .with(jwt().jwt(j -> j.subject(stranger.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"cross\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/" + farmId + "/lots/backfill")
                        .with(jwt().jwt(j -> j.subject(stranger.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"from\":\"2026-12-01\",\"to\":\"2026-12-31\"}"))
                .andExpect(status().isForbidden());

        // Supervisor cannot backfill or release
        mvc.perform(post("/api/v1/farms/" + farmId + "/lots/backfill")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"from\":\"2026-12-01\",\"to\":\"2026-12-31\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/" + farmId + "/lots/" + lotId + "/release")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"nope\"}"))
                .andExpect(status().isForbidden());

        // Scope refusal-then-grant for operator and farm manager
        jdbc.update("update farm_memberships set scopes = array['equipment'] where farm_id = ? and user_id = ?", farmId, operator);
        mvc.perform(get("/api/v1/farms/" + farmId + "/lots").with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isForbidden());
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?", farmId, operator);
        mvc.perform(get("/api/v1/farms/" + farmId + "/lots").with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk());

        jdbc.update("update farm_memberships set scopes = array['equipment'] where farm_id = ? and user_id = ?", farmId, farmManager);
        mvc.perform(post("/api/v1/farms/" + farmId + "/lots/backfill")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"from\":\"2026-12-01\",\"to\":\"2026-12-31\"}"))
                .andExpect(status().isForbidden());
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?", farmId, farmManager);
        mvc.perform(post("/api/v1/farms/" + farmId + "/lots/backfill")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"from\":\"2026-12-01\",\"to\":\"2026-12-31\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void immutabilityTrigger_blocksQuantityAndSourceEdit() throws Exception {
        UUID h1 = UUID.randomUUID();
        String r1 = mvc.perform(post("/api/v1/farms/" + farmId + "/harvest-reports")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + h1 + "\",\"zoneId\":\"" + zoneId + "\",\"quantity\":20,"
                                + "\"uom\":\"kg\",\"observedAt\":\"2026-12-23T08:00:00+07:00\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID lotId = UUID.fromString(json.readTree(r1).get("lotId").asText());

        assertThrows(DataAccessException.class, () ->
                jdbc.update("update trace_lots set quantity = 999 where id = ?", lotId));
    }
}
