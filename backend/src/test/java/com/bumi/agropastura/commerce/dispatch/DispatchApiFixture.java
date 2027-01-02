package com.bumi.agropastura.commerce.dispatch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Shared fixtures for the dispatch document tests: one farm with commerce on, a manager, a dispatch
 * clerk (field operator with only the commerce scope), a worker without that scope, and a stranger.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@Transactional
abstract class DispatchApiFixture {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID manager, clerk, noScope, stranger, orgId, otherOrgId, farmId, otherFarmId, buyerId;

    void fixtures() {
        manager = UUID.randomUUID();
        clerk = UUID.randomUUID();
        noScope = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(manager, clerk, noScope, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Dispatch') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT Elsewhere') returning id", UUID.class);
        member(orgId, manager, "owner");
        member(orgId, clerk, "field_operator");
        member(orgId, noScope, "field_operator");
        member(otherOrgId, stranger, "owner");
        farmId = farm(orgId);
        otherFarmId = farm(otherOrgId);
        farmMember(farmId, manager, "manager", "all");
        farmMember(farmId, clerk, "field_operator", "commerce");
        farmMember(farmId, noScope, "field_operator", "crop");
        farmMember(otherFarmId, stranger, "manager", "all");
        jdbc.update("update org_module_configs set enabled = true where organization_id = ? and module_key = 'commerce_b2b'", orgId);
        buyerId = UUID.randomUUID();
        jdbc.update("insert into com_counterparties (id, organization_id, farm_id, code, name, party_kind, phone, address)"
                + " values (?, ?, ?, 'BUY-1', 'PT Buyer', 'customer', '0811', 'Jalan Pabrik 1')", buyerId, orgId, farmId);
    }

    private void member(UUID org, UUID user, String role) {
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, ?)", org, user, role);
    }

    private UUID farm(UUID org) {
        return jdbc.queryForObject("insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm', 'UTC') returning id",
                UUID.class, org, "FD-" + UUID.randomUUID().toString().substring(0, 6));
    }

    private void farmMember(UUID farm, UUID user, String role, String scope) {
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, ?, array[?])", farm, user, role, scope);
    }

    /** An order with one priced line. */
    UUID order(String direction, String state) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into com_orders (id, organization_id, farm_id, order_code, direction, counterparty_id, order_date, status)"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?)", id, orgId, farmId, "O-" + id.toString().substring(0, 8), direction,
                buyerId, java.sql.Date.valueOf(LocalDate.now()), state);
        jdbc.update("insert into com_order_lines (organization_id, farm_id, order_id, line_no, product_code, quantity, uom_code,"
                + " unit_price_idr, line_total_idr) values (?, ?, ?, 1, 'FFB', 100, 'kg', 2500, 250000)", orgId, farmId, id);
        return id;
    }

    UUID lot(String code, int quantity) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code, status)"
                + " values (?, ?, ?, ?, 'crop_harvest', 'crop', ?, 'kg', 'active')", id, orgId, farmId, code, quantity);
        return id;
    }

    String lotStatus(UUID lotId) {
        return jdbc.queryForObject("select status from trace_lots where id = ?", String.class, lotId);
    }

    static String lotLine(UUID lotId, int quantity) {
        return """
                {"traceLotId":"%s","quantity":%d,"uomCode":"kg"}""".formatted(lotId, quantity);
    }

    static String sheetBody(UUID id, UUID orderId, String... lines) {
        return """
                {"id":"%s","orderId":"%s","vehiclePlate":"BM 1 AA","driverName":"Budi","lines":[%s]}
                """.formatted(id, orderId, String.join(",", lines));
    }

    String base(UUID farm) {
        return "/api/v1/farms/" + farm + "/commerce";
    }

    ResultActions call(UUID user, String path) throws Exception {
        return mvc.perform(get(base(farmId) + path).with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    ResultActions send(UUID user, String path, String body) throws Exception {
        return sendKeyed(user, path, UUID.randomUUID().toString(), body);
    }

    ResultActions sendKeyed(UUID user, String path, String key, String body) throws Exception {
        return mvc.perform(post(base(farmId) + path).with(jwt().jwt(j -> j.subject(user.toString())))
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions replace(UUID user, String path, String body) throws Exception {
        return mvc.perform(put(base(farmId) + path).with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Creates a sheet as the clerk and returns its id. */
    UUID sheet(UUID orderId, String... lines) throws Exception {
        UUID id = UUID.randomUUID();
        send(clerk, "/loading-sheets", sheetBody(id, orderId, lines)).andExpect(status().isCreated());
        return id;
    }

    UUID checkedSheet(UUID orderId, String... lines) throws Exception {
        UUID id = sheet(orderId, lines);
        send(clerk, "/loading-sheets/" + id + "/check", "{}").andExpect(status().isOk());
        return id;
    }

    UUID herd() {
        UUID pen = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name) values (?, 'P1', 'Pen') returning id",
                UUID.class, farmId);
        return jdbc.queryForObject("insert into animal_groups (farm_id, pen_id, code, name, species, initial_head)"
                + " values (?, ?, 'G1', 'Herd', 'cattle', 10) returning id", UUID.class, farmId, pen);
    }

    UUID trip(String purpose, UUID group, int heads) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into lvs_trips (id, organization_id, farm_id, code, purpose, route, species, created_by)"
                        + " values (?, ?, ?, ?, ?, 'within_regency', 'cattle', ?)",
                id, orgId, farmId, "T-" + id.toString().substring(0, 6), purpose, manager);
        jdbc.update("insert into lvs_trip_heads (trip_id, farm_id, group_id, heads) values (?, ?, ?, ?)",
                id, farmId, group, heads);
        return id;
    }

    static String headsBody(UUID trip, UUID order, UUID group, int heads) {
        return """
                {"id":"%s","orderId":"%s","tripId":%s,"vehiclePlate":"BM 1 AA","driverName":"Budi",
                 "lines":[{"groupId":"%s","headCount":%d}]}
                """.formatted(UUID.randomUUID(), order, trip == null ? "null" : "\"" + trip + "\"", group, heads);
    }

    void holdLot(UUID lot) {
        jdbc.update("update trace_lots set status = 'quarantined', quarantine_reason = 'PHI_HOLD' where id = ?", lot);
    }

    UUID ticket(int gross, int tare, UUID orderId) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into com_weighbridge_tickets (id, organization_id, farm_id, ticket_no, order_id, vehicle_plate,"
                        + " gross_kg, tare_kg, weighed_at) values (?, ?, ?, ?, ?, 'BM 1 AA', ?, ?, now())",
                id, orgId, farmId, "T-" + id.toString().substring(0, 8), orderId, gross, tare);
        return id;
    }

    /** Issues the delivery note of a checked sheet and returns the response. */
    JsonNode note(UUID sheetId) throws Exception {
        ResultActions result = send(clerk, "/loading-sheets/" + sheetId + "/delivery-note", "{}");
        result.andExpect(status().isCreated());
        return read(result);
    }
}
