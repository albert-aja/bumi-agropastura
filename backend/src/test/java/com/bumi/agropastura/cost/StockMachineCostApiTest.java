package com.bumi.agropastura.cost;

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

/** H2 Slice 3: stock receipt unit cost carry-over and machine fuel/repair costing (D5, D9). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class StockMachineCostApiTest {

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
    UUID warehouseId, binId, zoneId, tractorId, pumpId;

    @BeforeEach
    void fixtures() {
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(manager, supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Cost') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherCost') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm Cost', 'UTC') returning id",
                UUID.class, orgId, "FC-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other Farm', 'UTC') returning id",
                UUID.class, otherOrgId, "FO-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", farmId, manager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['inventory','equipment','field_ops'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['inventory','equipment','field_ops'])", farmId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        warehouseId = jdbc.queryForObject(
                "insert into inv_warehouses (organization_id, farm_id, code, name, created_by) values (?, ?, 'WH1', 'Main', ?) returning id",
                UUID.class, orgId, farmId, manager);
        binId = jdbc.queryForObject(
                "insert into inv_bins (warehouse_id, farm_id, code, created_by) values (?, ?, 'B1', ?) returning id",
                UUID.class, warehouseId, farmId, manager);
        UUID blockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name) values (?, 'BLK1', 'Block 1') returning id",
                UUID.class, farmId);
        zoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, 'Z1', 'Zone 1', 10000, (select id from soil_profile_versions limit 1)) returning id",
                UUID.class, farmId, blockId);
        tractorId = jdbc.queryForObject(
                "insert into equipment (farm_id, code, name, category, initial_hours) values (?, 'TR-1', 'Tractor 1', 'tractor', 100) returning id",
                UUID.class, farmId);
        pumpId = jdbc.queryForObject(
                "insert into equipment (farm_id, code, name, category, initial_hours) values (?, 'PM-1', 'Pump 1', 'pump', 50) returning id",
                UUID.class, farmId);
    }

    private ResultActions postJson(UUID user, String path, String body) throws Exception {
        return mvc.perform(post("/api/v1/farms/" + farmId + path)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .header("Idempotency-Key", UUID.randomUUID().toString())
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
                        .formatted(code, code, category, uom))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(res).get("id").asText());
    }

    @Test
    void receiptWeightedAverage_andFefoCarryOver_marksUnpricedIncomplete() throws Exception {
        UUID diesel = createItem("DSL", "fuel", "L");

        // Lot L1: two receipts -> (10*10000 + 30*14000) / 40 = 520000 / 40 = 13000.00
        postJson(supervisor, "/inventory/receipts",
                "{\"itemId\":\"%s\",\"binId\":\"%s\",\"lotCode\":\"L1\",\"expiresOn\":\"2027-01-10\",\"quantity\":10,\"unitCostIdr\":10000}"
                        .formatted(diesel, binId))
                .andExpect(status().isCreated());
        postJson(supervisor, "/inventory/receipts",
                "{\"itemId\":\"%s\",\"binId\":\"%s\",\"lotCode\":\"L1\",\"expiresOn\":\"2027-01-10\",\"quantity\":30,\"unitCostIdr\":14000}"
                        .formatted(diesel, binId))
                .andExpect(status().isCreated());

        // Lot L2: unpriced receipt with later expiry
        postJson(supervisor, "/inventory/receipts",
                "{\"itemId\":\"%s\",\"binId\":\"%s\",\"lotCode\":\"L2\",\"expiresOn\":\"2027-06-10\",\"quantity\":20}"
                        .formatted(diesel, binId))
                .andExpect(status().isCreated());

        // Lots list shows 13000 for L1 and null for L2 to supervisor
        getPath(supervisor, "/inventory/items/" + diesel + "/lots")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].lotCode").value("L1"))
                .andExpect(jsonPath("$[0].unitCostIdr").value(13000.0))
                .andExpect(jsonPath("$[1].lotCode").value("L2"))
                .andExpect(jsonPath("$[1].unitCostIdr").doesNotExist());

        // Issue 25 L to zone -> takes all from L1 at 13000 = 325000, complete
        postJson(supervisor, "/inventory/issues",
                "{\"itemId\":\"%s\",\"quantity\":25,\"referenceType\":\"zone\",\"referenceId\":\"%s\"}"
                        .formatted(diesel, zoneId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.costIncomplete").value(false))
                .andExpect(jsonPath("$.totalCostIdr").value(325000.0))
                .andExpect(jsonPath("$.allocations[0].unitCostIdr").value(13000.0))
                .andExpect(jsonPath("$.allocations[0].totalCostIdr").value(325000.0));

        // Issue 20 L to tractor -> 15 from L1 (195000) + 5 from unpriced L2 (null) -> incomplete, totalCostIdr null
        postJson(supervisor, "/inventory/issues",
                "{\"itemId\":\"%s\",\"quantity\":20,\"referenceType\":\"equipment\",\"referenceId\":\"%s\"}"
                        .formatted(diesel, tractorId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.costIncomplete").value(true))
                .andExpect(jsonPath("$.totalCostIdr").doesNotExist())
                .andExpect(jsonPath("$.allocations[0].totalCostIdr").value(195000.0))
                .andExpect(jsonPath("$.allocations[1].totalCostIdr").doesNotExist());

        // Cost summary for today (UTC)
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String body = getPath(manager, "/inventory/cost-summary?from=" + today + "&to=" + today)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockIncomplete").value(true))
                .andExpect(jsonPath("$.unpricedLotCount").value(1))
                .andExpect(jsonPath("$.issuedIncomplete").value(true))
                .andExpect(jsonPath("$.unpricedIssueCount").value(1))
                .andExpect(jsonPath("$.knownIssuedCostIdr").value(520000.0))
                .andReturn().getResponse().getContentAsString();

        JsonNode root = json.readTree(body);
        assertThat(root.get("items")).hasSize(1);
        assertThat(root.get("items").get(0).get("incomplete").asBoolean()).isTrue();
        assertThat(root.get("items").get(0).get("totalValueIdr").isNull()).isTrue();
        assertThat(root.get("issuedByConsumer")).hasSize(2);
    }

    @Test
    void equipmentFuelAutoCalc_repairCost_noDoubleCountWithLinkedLedger_andIncomplete() throws Exception {
        UUID filter = createItem("OIL-FLT", "spare_part", "unit");
        postJson(supervisor, "/inventory/receipts",
                "{\"itemId\":\"%s\",\"binId\":\"%s\",\"lotCode\":\"F1\",\"quantity\":5,\"unitCostIdr\":50000}"
                        .formatted(filter, binId))
                .andExpect(status().isCreated());
        postJson(supervisor, "/inventory/issues",
                "{\"itemId\":\"%s\",\"quantity\":1,\"referenceType\":\"equipment\",\"referenceId\":\"%s\"}"
                        .formatted(filter, tractorId))
                .andExpect(status().isOk());
        UUID issueLedgerId = jdbc.queryForObject(
                "select id from inv_ledger where farm_id = ? and item_id = ? and movement_type = 'issue' limit 1",
                UUID.class, farmId, filter);

        String nowIso = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5).toString();
        String earlierIso = OffsetDateTime.now(ZoneOffset.UTC).minusHours(2).toString();
        // Tractor logs: hours 100 -> 110 (10h), fuel 20L * 12000 = 240000, repair 100000 linked to issueLedgerId (no double count!)
        postJson(supervisor, "/equipment/" + tractorId + "/logs",
                "{\"id\":\"%s\",\"type\":\"hours\",\"engineHours\":100,\"observedAt\":\"%s\"}"
                        .formatted(UUID.randomUUID(), earlierIso))
                .andExpect(status().isCreated());
        postJson(supervisor, "/equipment/" + tractorId + "/logs",
                "{\"id\":\"%s\",\"type\":\"hours\",\"engineHours\":110,\"observedAt\":\"%s\"}"
                        .formatted(UUID.randomUUID(), nowIso))
                .andExpect(status().isCreated());
        postJson(supervisor, "/equipment/" + tractorId + "/logs",
                "{\"id\":\"%s\",\"type\":\"fuel\",\"fuelLitres\":20,\"unitFuelPriceIdr\":12000,\"vendorName\":\"SPBU\",\"observedAt\":\"%s\"}"
                        .formatted(UUID.randomUUID(), nowIso))
                .andExpect(status().isCreated());
        postJson(supervisor, "/equipment/" + tractorId + "/logs",
                "{\"id\":\"%s\",\"type\":\"repair\",\"description\":\"Oil filter\",\"costIdr\":100000,\"vendorName\":\"Bengkel\",\"invLedgerId\":\"%s\",\"observedAt\":\"%s\"}"
                        .formatted(UUID.randomUUID(), issueLedgerId, nowIso))
                .andExpect(status().isCreated());

        // Pump log without cost -> incomplete, totalCostIdr null, costPerHourIdr null
        postJson(supervisor, "/equipment/" + pumpId + "/logs",
                "{\"id\":\"%s\",\"type\":\"repair\",\"description\":\"Seal check\",\"observedAt\":\"%s\"}"
                        .formatted(UUID.randomUUID(), nowIso))
                .andExpect(status().isCreated());

        // unitFuelPriceIdr rejected on non-fuel log
        postJson(supervisor, "/equipment/" + tractorId + "/logs",
                "{\"id\":\"%s\",\"type\":\"repair\",\"description\":\"Bad\",\"unitFuelPriceIdr\":12000,\"observedAt\":\"%s\"}"
                        .formatted(UUID.randomUUID(), nowIso))
                .andExpect(status().isBadRequest());

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String body = getPath(manager, "/equipment/cost-summary?from=" + today + "&to=" + today)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.equipmentCount").value(2))
                .andExpect(jsonPath("$.incompleteCount").value(1))
                .andExpect(jsonPath("$.knownFuelCostIdr").value(240000.0))
                .andExpect(jsonPath("$.knownRepairCostIdr").value(100000.0))
                .andExpect(jsonPath("$.knownPartsCostIdr").value(0.0))
                .andReturn().getResponse().getContentAsString();

        JsonNode units = json.readTree(body).get("units");
        JsonNode pump = units.get(0); // PM-1 sorts before TR-1
        JsonNode tractor = units.get(1);
        assertThat(pump.get("code").asText()).isEqualTo("PM-1");
        assertThat(pump.get("incomplete").asBoolean()).isTrue();
        assertThat(pump.get("totalCostIdr").isNull()).isTrue();
        assertThat(pump.get("costPerHourIdr").isNull()).isTrue();

        assertThat(tractor.get("code").asText()).isEqualTo("TR-1");
        assertThat(tractor.get("incomplete").asBoolean()).isFalse();
        assertThat(tractor.get("totalCostIdr").decimalValue()).isEqualByComparingTo(new BigDecimal("340000"));
        assertThat(tractor.get("costPerHourIdr").decimalValue()).isEqualByComparingTo(new BigDecimal("34000"));
    }

    @Test
    void rolesScopesAndCrossFarm_hideCostsFromOperators_andBlockCostEndpoints() throws Exception {
        UUID item = createItem("PART", "spare_part", "unit");
        postJson(supervisor, "/inventory/receipts",
                "{\"itemId\":\"%s\",\"binId\":\"%s\",\"lotCode\":\"P1\",\"quantity\":5,\"unitCostIdr\":20000}"
                        .formatted(item, binId))
                .andExpect(status().isCreated());
        String nowIso = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5).toString();
        postJson(supervisor, "/equipment/" + tractorId + "/logs",
                "{\"id\":\"%s\",\"type\":\"repair\",\"description\":\"Belt\",\"costIdr\":75000,\"vendorName\":\"Shop\",\"observedAt\":\"%s\"}"
                        .formatted(UUID.randomUUID(), nowIso))
                .andExpect(status().isCreated());

        // Field operator sees null cost fields on lots, movements, and equipment logs
        getPath(operator, "/inventory/items/" + item + "/lots")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].unitCostIdr").doesNotExist());
        getPath(operator, "/inventory/movements")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].unitCostIdr").doesNotExist())
                .andExpect(jsonPath("$[0].totalCostIdr").doesNotExist());
        getPath(operator, "/equipment/" + tractorId + "/logs")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].costIdr").doesNotExist())
                .andExpect(jsonPath("$[0].vendorName").doesNotExist());

        // Operator cannot record cost fields in equipment log
        postJson(operator, "/equipment/" + tractorId + "/logs",
                "{\"id\":\"%s\",\"type\":\"repair\",\"description\":\"Belt2\",\"costIdr\":50000,\"observedAt\":\"%s\"}"
                        .formatted(UUID.randomUUID(), nowIso))
                .andExpect(status().isForbidden());

        // Operator and supervisor cannot access cost summaries
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        getPath(operator, "/inventory/cost-summary?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        getPath(supervisor, "/inventory/cost-summary?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        getPath(operator, "/equipment/cost-summary?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        getPath(supervisor, "/equipment/cost-summary?from=" + today + "&to=" + today).andExpect(status().isForbidden());

        // Cross-farm refused
        getPath(stranger, "/inventory/cost-summary?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        getPath(stranger, "/equipment/cost-summary?from=" + today + "&to=" + today).andExpect(status().isForbidden());
        assertThat(otherFarmId).isNotEqualTo(farmId);
    }
}
