package com.bumi.agropastura.transfers;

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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** H2 Slice 4: circular internal transfers with atomic stock moves, manure draws, and trace lot lineage. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class TransfersApiTest {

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
    UUID warehouseId, binId, blockId, zoneId, penId, herdId, harvestLotId;

    @BeforeEach
    void fixtures() {
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(manager, supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Transfers') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherXfer') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm Xfer', 'UTC') returning id",
                UUID.class, orgId, "FX-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other Farm', 'UTC') returning id",
                UUID.class, otherOrgId, "FO-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", farmId, manager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['inventory','crop','livestock','post_production','fertilizer'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['inventory','crop','livestock','post_production','fertilizer'])", farmId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        warehouseId = jdbc.queryForObject(
                "insert into inv_warehouses (organization_id, farm_id, code, name, created_by) values (?, ?, 'WH1', 'Main', ?) returning id",
                UUID.class, orgId, farmId, manager);
        binId = jdbc.queryForObject(
                "insert into inv_bins (warehouse_id, farm_id, code, created_by) values (?, ?, 'B1', ?) returning id",
                UUID.class, warehouseId, farmId, manager);
        blockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name) values (?, 'BLK1', 'Block 1') returning id",
                UUID.class, farmId);
        zoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, 'Z1', 'Zone 1', 10000, (select id from soil_profile_versions limit 1)) returning id",
                UUID.class, farmId, blockId);
        penId = jdbc.queryForObject(
                "insert into livestock_pens (farm_id, code, name, is_quarantine) values (?, 'PEN1', 'Pen 1', false) returning id",
                UUID.class, farmId);
        herdId = jdbc.queryForObject(
                "insert into animal_groups (farm_id, code, name, species, pen_id, initial_head)"
                        + " values (?, 'HRD1', 'Cattle Herd', 'cattle', ?, 10) returning id",
                UUID.class, farmId, penId);
        harvestLotId = jdbc.queryForObject(
                "insert into trace_lots (organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code, status, created_by)"
                        + " values (?, ?, 'HARV-SRC-1', 'crop_harvest', 'harvest_report', 500, 'kg', 'active', ?) returning id",
                UUID.class, orgId, farmId, supervisor);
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

    private UUID createItem(String code, String category, String uom) throws Exception {
        String res = postJson(supervisor, "/inventory/items",
                "{\"code\":\"%s\",\"name\":\"%s\",\"category\":\"%s\",\"uomCode\":\"%s\"}"
                        .formatted(code, code, category, uom), null)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(res).get("id").asText());
    }

    @Test
    void residueToFeed_receivesStock_createsTraceEdge_andPublishesOutbox() throws Exception {
        UUID feedItem = createItem("SILAGE-RES", "feed", "kg");
        String today = LocalDate.now().toString();
        String key = UUID.randomUUID().toString();
        String body = """
                {
                  "transferDate": "%s",
                  "originDomain": "crop",
                  "originEntityId": "%s",
                  "destDomain": "livestock",
                  "destEntityId": "%s",
                  "transferKind": "residue_to_feed",
                  "itemLabel": "Maize stover",
                  "quantity": 100,
                  "uomCode": "kg",
                  "unitCost": 1500,
                  "sourceTraceLotId": "%s",
                  "stockAction": "receive",
                  "invItemId": "%s",
                  "invBinId": "%s"
                }
                """.formatted(today, blockId, herdId, harvestLotId, feedItem, binId);

        String resp = postJson(supervisor, "/transfers", body, key)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalCost").value(150000.0))
                .andExpect(jsonPath("$.traceLotCode").isNotEmpty())
                .andExpect(jsonPath("$.sourceTraceLotCode").value("HARV-SRC-1"))
                .andExpect(jsonPath("$.invLedgerId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        JsonNode created = json.readTree(resp);
        UUID xferId = UUID.fromString(created.get("id").asText());
        UUID childLotId = UUID.fromString(created.get("traceLotId").asText());

        // Idempotent replay returns same transfer id without duplicating rows
        String replay = postJson(supervisor, "/transfers", body, key)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(replay).get("id").asText()).isEqualTo(xferId.toString());
        assertThat(jdbc.queryForObject("select count(*) from internal_transfers where farm_id = ?", Integer.class, farmId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from inv_ledger where farm_id = ? and item_id = ?", Integer.class, farmId, feedItem)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from trace_lot_edges where parent_lot_id = ? and child_lot_id = ? and relation_type = 'internal_transfer'",
                Integer.class, harvestLotId, childLotId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from domain_events_outbox where farm_id = ? and event_type = 'INTERNAL_TRANSFER_RECORDED' and aggregate_id = ?",
                Integer.class, farmId, xferId)).isEqualTo(1);

        // Downstream trace visible from production lots detail endpoint
        getPath(supervisor, "/lots/" + harvestLotId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.downstream[0].childLotId").value(childLotId.toString()))
                .andExpect(jsonPath("$.downstream[0].relationType").value("internal_transfer"));
    }

    @Test
    void manureToSoil_blocksQuarantinedLot_andDrawsUnheldLotToConsumed() throws Exception {
        LocalDate today = LocalDate.now();
        UUID qPen = jdbc.queryForObject(
                "insert into livestock_pens (farm_id, code, name, is_quarantine) values (?, 'PENQ', 'Q Pen', true) returning id",
                UUID.class, farmId);
        UUID heldManureId = UUID.randomUUID();
        postJson(supervisor, "/manure/lots", """
                {"id":"%s","penId":"%s","collectedOn":"%s","form":"solid","quantity":50,"basis":"estimated"}
                """.formatted(heldManureId, qPen, today), null)
                .andExpect(status().isCreated());

        // Quarantined manure lot must be refused (409) and write nothing
        postJson(supervisor, "/transfers", """
                {
                  "transferDate": "%s",
                  "originDomain": "livestock",
                  "destDomain": "crop",
                  "destEntityId": "%s",
                  "transferKind": "manure_to_soil",
                  "itemLabel": "Held manure",
                  "quantity": 20,
                  "uomCode": "kg",
                  "manureLotId": "%s"
                }
                """.formatted(today, blockId, heldManureId), null)
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from internal_transfers where farm_id = ?", Integer.class, farmId)).isZero();

        // Clean manure lot drawn in full -> marks trace lot consumed and writes to_soil movement
        UUID cleanManureId = UUID.randomUUID();
        postJson(supervisor, "/manure/lots", """
                {"id":"%s","penId":"%s","collectedOn":"%s","form":"solid","quantity":80,"basis":"estimated"}
                """.formatted(cleanManureId, penId, today), null)
                .andExpect(status().isCreated());

        String resp = postJson(supervisor, "/transfers", """
                {
                  "transferDate": "%s",
                  "originDomain": "livestock",
                  "originEntityId": "%s",
                  "destDomain": "crop",
                  "destEntityId": "%s",
                  "transferKind": "manure_to_soil",
                  "itemLabel": "Raw pen manure",
                  "quantity": 80,
                  "uomCode": "kg",
                  "manureLotId": "%s"
                }
                """.formatted(today, penId, blockId, cleanManureId), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sourceTraceLotId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        UUID srcTrace = UUID.fromString(json.readTree(resp).get("sourceTraceLotId").asText());
        assertThat(jdbc.queryForObject("select status from trace_lots where id = ?", String.class, srcTrace)).isEqualTo("consumed");
        assertThat(jdbc.queryForObject(
                "select count(*) from manure_movements where lot_id = ? and kind = 'to_soil'", Integer.class, cleanManureId)).isEqualTo(1);
    }

    @Test
    void byproductToFeed_inheritsIssuedCost_andFlagsUnpricedSummaryIncomplete() throws Exception {
        UUID priced = createItem("BRAN-P", "feed", "kg");
        UUID unpriced = createItem("BRAN-U", "feed", "kg");
        postJson(supervisor, "/inventory/receipts",
                "{\"itemId\":\"%s\",\"binId\":\"%s\",\"lotCode\":\"BP1\",\"quantity\":50,\"unitCostIdr\":2000}"
                        .formatted(priced, binId), null)
                .andExpect(status().isCreated());
        postJson(supervisor, "/inventory/receipts",
                "{\"itemId\":\"%s\",\"binId\":\"%s\",\"lotCode\":\"BU1\",\"quantity\":50}"
                        .formatted(unpriced, binId), null)
                .andExpect(status().isCreated());

        LocalDate today = LocalDate.now();
        postJson(supervisor, "/transfers", """
                {
                  "transferDate": "%s",
                  "originDomain": "inventory",
                  "destDomain": "livestock",
                  "destEntityId": "%s",
                  "transferKind": "byproduct_to_feed",
                  "itemLabel": "Priced rice bran",
                  "quantity": 10,
                  "uomCode": "kg",
                  "stockAction": "issue",
                  "invItemId": "%s",
                  "issueReferenceType": "herd",
                  "issueReferenceId": "%s"
                }
                """.formatted(today, herdId, priced, herdId), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalCost").value(20000.0))
                .andExpect(jsonPath("$.unitCost").value(2000.0));

        postJson(supervisor, "/transfers", """
                {
                  "transferDate": "%s",
                  "originDomain": "inventory",
                  "destDomain": "livestock",
                  "destEntityId": "%s",
                  "transferKind": "byproduct_to_feed",
                  "itemLabel": "Unpriced rice bran",
                  "quantity": 5,
                  "uomCode": "kg",
                  "stockAction": "issue",
                  "invItemId": "%s",
                  "issueReferenceType": "herd",
                  "issueReferenceId": "%s"
                }
                """.formatted(today, herdId, unpriced, herdId), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalCost").doesNotExist());

        // Manager summary shows incomplete = true, knownTotalCostIdr = 20000, totalCostIdr = null
        getPath(manager, "/transfers/summary?from=" + today + "&to=" + today)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transferCount").value(2))
                .andExpect(jsonPath("$.unpricedCount").value(1))
                .andExpect(jsonPath("$.incomplete").value(true))
                .andExpect(jsonPath("$.knownTotalCostIdr").value(20000.0))
                .andExpect(jsonPath("$.totalCostIdr").doesNotExist());

        // Roles & cross-farm
        getPath(operator, "/transfers")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].totalCost").doesNotExist())
                .andExpect(jsonPath("$[1].totalCost").doesNotExist());
        postJson(operator, "/transfers", """
                {"transferDate":"%s","originDomain":"crop","destDomain":"livestock","transferKind":"other","itemLabel":"X","quantity":1,"uomCode":"kg"}
                """.formatted(today), null).andExpect(status().isForbidden());
        getPath(operator, "/transfers/summary?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        getPath(supervisor, "/transfers/summary?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        getPath(stranger, "/transfers").andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from current_internal_transfers where farm_id = ?", Integer.class, farmId)).isEqualTo(2);
    }
}
