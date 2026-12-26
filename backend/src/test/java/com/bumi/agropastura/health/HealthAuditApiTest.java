package com.bumi.agropastura.health;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** H2 Slice 5: pest scouting, vet visits, stock-lot treatment links, and audit evidence pack (advisory only). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HealthAuditApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID manager, supervisor, operator, stranger, orgId, otherOrgId, farmId, otherFarmId;
    UUID blockId, zoneId, otherZoneId, penId, herdId, otherHerdId, invItemId, invLotId, invLedgerId, otherLotId;

    @BeforeEach
    void fixtures() {
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(manager, supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Health') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherHealth') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm Health', 'UTC') returning id",
                UUID.class, orgId, "FH-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other Farm', 'UTC') returning id",
                UUID.class, otherOrgId, "FO-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", farmId, manager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop','livestock','compliance','inventory'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['crop','livestock','compliance','inventory'])", farmId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        blockId = jdbc.queryForObject("insert into blocks (farm_id, code, name) values (?, 'B1', 'Block 1') returning id", UUID.class, farmId);
        UUID otherBlockId = jdbc.queryForObject("insert into blocks (farm_id, code, name) values (?, 'OB1', 'Other Block') returning id", UUID.class, otherFarmId);
        zoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, 'Z1', 'Zone 1', 10000, (select id from soil_profile_versions limit 1)) returning id",
                UUID.class, farmId, blockId);
        otherZoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, 'OZ1', 'Other Zone', 10000, (select id from soil_profile_versions limit 1)) returning id",
                UUID.class, otherFarmId, otherBlockId);

        penId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name, is_quarantine) values (?, 'P1', 'Pen 1', false) returning id", UUID.class, farmId);
        UUID otherPenId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name, is_quarantine) values (?, 'OP1', 'Other Pen', false) returning id", UUID.class, otherFarmId);
        herdId = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head) values (?, 'H1', 'Herd 1', 'cattle', ?, 12) returning id", UUID.class, farmId, penId);
        otherHerdId = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head) values (?, 'OH1', 'Other Herd', 'cattle', ?, 5) returning id", UUID.class, otherFarmId, otherPenId);

        UUID whId = jdbc.queryForObject("insert into inv_warehouses (organization_id, farm_id, code, name, created_by) values (?, ?, 'W1', 'WH', ?) returning id", UUID.class, orgId, farmId, manager);
        UUID binId = jdbc.queryForObject("insert into inv_bins (warehouse_id, farm_id, code, created_by) values (?, ?, 'BN1', ?) returning id", UUID.class, whId, farmId, manager);
        invItemId = jdbc.queryForObject("insert into inv_items (organization_id, code, name, category, uom_code, created_by) values (?, 'SPR1', 'Bio Spray', 'crop_protection', 'L', ?) returning id", UUID.class, orgId, manager);
        invLotId = jdbc.queryForObject("insert into inv_lots (organization_id, farm_id, item_id, lot_code, created_by) values (?, ?, ?, 'LOT-CHEM-01', ?) returning id", UUID.class, orgId, farmId, invItemId, manager);
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by) values (?, ?, ?, ?, 'receipt', 50, ?)", farmId, invItemId, invLotId, binId, manager);
        invLedgerId = jdbc.queryForObject("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, reference_type, reference_id, recorded_by) values (?, ?, ?, ?, 'issue', -5, 'zone', ?, ?) returning id", UUID.class, farmId, invItemId, invLotId, binId, zoneId, manager);

        UUID oWhId = jdbc.queryForObject("insert into inv_warehouses (organization_id, farm_id, code, name, created_by) values (?, ?, 'OW1', 'OWH', ?) returning id", UUID.class, otherOrgId, otherFarmId, stranger);
        UUID oItemId = jdbc.queryForObject("insert into inv_items (organization_id, code, name, category, uom_code, created_by) values (?, 'OSPR', 'Other Spray', 'crop_protection', 'L', ?) returning id", UUID.class, otherOrgId, stranger);
        otherLotId = jdbc.queryForObject("insert into inv_lots (organization_id, farm_id, item_id, lot_code, created_by) values (?, ?, ?, 'OTHER-LOT', ?) returning id", UUID.class, otherOrgId, otherFarmId, oItemId, stranger);
        assertThat(oWhId).isNotNull();
    }

    private ResultActions postJson(UUID user, String path, String body, String key) throws Exception {
        return mvc.perform(post("/api/v1/farms/" + farmId + path)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .header("Idempotency-Key", key == null ? UUID.randomUUID().toString() : key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions getPath(UUID user, String path) throws Exception {
        return mvc.perform(get("/api/v1/farms/" + farmId + path)
                .with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    @Test
    void pestScouting_createReplayVoid_andCrossFarmRefusal() throws Exception {
        UUID id1 = UUID.randomUUID();
        String now = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10).toString();
        String key = UUID.randomUUID().toString();
        String body = """
                {"id":"%s","zoneId":"%s","scoutedAt":"%s","category":"pest","agentName":"Bagworm","severity":"high","affectedPct":15.5,"sampleCount":20,"observedSigns":"Chewed fronds","advisoryAction":"Escalate to agronomist"}
                """.formatted(id1, zoneId, now);

        postJson(operator, "/health/scouting", body, key)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agentName").value("Bagworm"))
                .andExpect(jsonPath("$.zoneCode").value("Z1"));
        // Idempotent replay
        postJson(operator, "/health/scouting", body, key)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id1.toString()));

        // Operator cannot void
        postJson(operator, "/health/scouting", """
                {"id":"%s","zoneId":"%s","scoutedAt":"%s","category":"pest","agentName":"Bagworm","severity":"high","correctsId":"%s","voided":true}
                """.formatted(UUID.randomUUID(), zoneId, now, id1), null)
                .andExpect(status().isForbidden());

        // Cross-farm zone refused
        postJson(supervisor, "/health/scouting", """
                {"id":"%s","zoneId":"%s","scoutedAt":"%s","category":"pest","agentName":"Mite","severity":"low"}
                """.formatted(UUID.randomUUID(), otherZoneId, now), null)
                .andExpect(status().isForbidden());

        // Supervisor voids original -> disappears from current list
        postJson(supervisor, "/health/scouting", """
                {"id":"%s","zoneId":"%s","scoutedAt":"%s","category":"pest","agentName":"Bagworm","severity":"high","correctsId":"%s","voided":true}
                """.formatted(UUID.randomUUID(), zoneId, now, id1), null)
                .andExpect(status().isCreated());
        getPath(operator, "/health/scouting")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void treatmentsLinkToStockLots_andRejectCrossFarmLots() throws Exception {
        String now = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5).toString();
        postJson(supervisor, "/zones/" + zoneId + "/treatments", """
                {"productName":"Bio Spray","inventoryItemId":"%s","appliedAt":"%s","phiDays":7,"invLotId":"%s","invLedgerId":"%s","quantityUsed":5,"uomCode":"L"}
                """.formatted(invItemId, now, invLotId, invLedgerId), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.invLotCode").value("LOT-CHEM-01"))
                .andExpect(jsonPath("$.quantityUsed").value(5));

        postJson(supervisor, "/zones/" + zoneId + "/treatments", """
                {"productName":"Bad Spray","appliedAt":"%s","phiDays":7,"invLotId":"%s"}
                """.formatted(now, otherLotId), null)
                .andExpect(status().isForbidden());

        postJson(supervisor, "/animal-groups/" + herdId + "/events", """
                {"id":"%s","type":"treatment","item":"Dewormer","withdrawalDays":14,"observedAt":"%s","invLotId":"%s"}
                """.formatted(UUID.randomUUID(), now, invLotId), null)
                .andExpect(status().isCreated());

        getPath(supervisor, "/animal-groups/" + herdId + "/events")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].invLotId").value(invLotId.toString()));
    }

    @Test
    void vetVisitsAndAuditPack_maskCostsAndReturnDisclaimer() throws Exception {
        String now = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5).toString();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        postJson(operator, "/health/scouting", """
                {"id":"%s","zoneId":"%s","scoutedAt":"%s","category":"disease","agentName":"Leaf spot","severity":"medium"}
                """.formatted(UUID.randomUUID(), zoneId, now), null)
                .andExpect(status().isCreated());
        postJson(supervisor, "/zones/" + zoneId + "/treatments", """
                {"productName":"Bio Spray","inventoryItemId":"%s","appliedAt":"%s","phiDays":5,"invLotId":"%s","invLedgerId":"%s","quantityUsed":2,"uomCode":"L"}
                """.formatted(invItemId, now, invLotId, invLedgerId), null)
                .andExpect(status().isCreated());
        postJson(supervisor, "/animal-groups/" + herdId + "/events", """
                {"id":"%s","type":"treatment","item":"Vitamin","withdrawalDays":3,"observedAt":"%s","invLotId":"%s"}
                """.formatted(UUID.randomUUID(), now, invLotId), null)
                .andExpect(status().isCreated());

        // One priced vet visit, one unpriced vet visit
        postJson(supervisor, "/health/vet-visits", """
                {"id":"%s","groupId":"%s","observedAt":"%s","vetName":"Dr. Budi","vetLicense":"VET-01","reason":"Routine check","advisoryNote":"Observe appetite","visitCostIdr":250000,"invLotId":"%s","withdrawalDays":3}
                """.formatted(UUID.randomUUID(), herdId, now, invLotId), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.visitCostIdr").value(250000.0))
                .andExpect(jsonPath("$.invLotCode").value("LOT-CHEM-01"));
        postJson(supervisor, "/health/vet-visits", """
                {"id":"%s","groupId":"%s","observedAt":"%s","vetName":"Dr. Sari","reason":"Follow-up"}
                """.formatted(UUID.randomUUID(), herdId, now), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.visitCostIdr").doesNotExist());

        // Cross-farm herd refused
        postJson(supervisor, "/health/vet-visits", """
                {"id":"%s","groupId":"%s","observedAt":"%s","vetName":"Dr. X","reason":"Check"}
                """.formatted(UUID.randomUUID(), otherHerdId, now), null)
                .andExpect(status().isForbidden());

        // Operator sees masked vet cost
        getPath(operator, "/health/vet-visits")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].visitCostIdr").doesNotExist())
                .andExpect(jsonPath("$[1].visitCostIdr").doesNotExist());

        // Quarantine hold + quarantined production lot included in audit pack
        postJson(supervisor, "/animal-groups/" + herdId + "/quarantine",
                "{\"reason\":\"Observation hold\",\"at\":\"%s\"}".formatted(now), null)
                .andExpect(status().isOk());
        jdbc.update("insert into trace_lots (organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code, status, quarantine_reason, harvested_on, created_by)"
                        + " values (?, ?, 'PALM-Q-01', 'crop_harvest', 'palm_harvest', 10, 'bunch', 'quarantined', 'PHI_HOLD', ?, ?)",
                orgId, farmId, java.sql.Date.valueOf(today), supervisor);

        // Role enforcement on audit pack
        getPath(operator, "/health/audit-pack?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        getPath(supervisor, "/health/audit-pack?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        getPath(stranger, "/health/audit-pack?from=" + today + "&to=" + today).andExpect(status().isForbidden());

        String body = getPath(manager, "/health/audit-pack?from=" + today + "&to=" + today)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scoutingCount").value(1))
                .andExpect(jsonPath("$.cropTreatmentCount").value(1))
                .andExpect(jsonPath("$.livestockTreatmentCount").value(1))
                .andExpect(jsonPath("$.vetVisitCount").value(2))
                .andExpect(jsonPath("$.quarantineCount").value(2))
                .andExpect(jsonPath("$.knownVetCostIdr").value(250000.0))
                .andExpect(jsonPath("$.unpricedVetVisitCount").value(1))
                .andExpect(jsonPath("$.vetCostIncomplete").value(true))
                .andReturn().getResponse().getContentAsString();
        JsonNode pack = json.readTree(body);
        assertThat(pack.get("advisoryDisclaimer").asText()).contains("does not diagnose");
    }
}
