package com.bumi.agropastura.livestock;

import com.bumi.agropastura.inventory.InventoryDtos.BinRequest;
import com.bumi.agropastura.inventory.InventoryDtos.IssueRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ItemRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.inventory.InventoryDtos.WarehouseRequest;
import com.bumi.agropastura.inventory.InventoryService;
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

/** PR 1 HTTP API tests: idempotency, free-text phone events, settle workflows, and role/farm checks. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class FeedingApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryService inventory;
    @Autowired ObjectMapper json;

    UUID supervisor, operator, stranger, orgId, otherOrgId, farmId, otherFarmId, groupId, otherGroupId, binId, otherBinId, itemId, otherItemId;

    @BeforeEach
    void fixtures() {
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Feed API') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT Other Feed') returning id", UUID.class);
        for (UUID o : List.of(orgId, otherOrgId)) {
            jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'livestock', true) on conflict (organization_id, module_key) do update set enabled = true", o);
            jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'inventory', true) on conflict (organization_id, module_key) do update set enabled = true", o);
        }
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject("insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm F', 'UTC') returning id",
                UUID.class, orgId, "FF-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject("insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other F', 'UTC') returning id",
                UUID.class, otherOrgId, "OF-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['all'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['all'])", farmId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        UUID penId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name) values (?, 'P1', 'Pen 1') returning id", UUID.class, farmId);
        UUID otherPen = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name) values (?, 'P2', 'Pen 2') returning id", UUID.class, otherFarmId);
        groupId = jdbc.queryForObject("insert into animal_groups (farm_id, pen_id, code, name, species, initial_head) values (?, ?, 'G1', 'Group 1', 'cattle', 10) returning id",
                UUID.class, farmId, penId);
        otherGroupId = jdbc.queryForObject("insert into animal_groups (farm_id, pen_id, code, name, species, initial_head) values (?, ?, 'G2', 'Group 2', 'cattle', 5) returning id",
                UUID.class, otherFarmId, otherPen);

        UUID wh1 = inventory.createWarehouse(farmId, orgId, supervisor, new WarehouseRequest("W1", "WH 1"));
        binId = inventory.createBin(farmId, supervisor, new BinRequest(wh1, "B1"));
        itemId = inventory.createItem(orgId, supervisor, new ItemRequest("CORN-" + UUID.randomUUID().toString().substring(0, 5), "Corn", "feed", "kg"));
        inventory.receive(farmId, orgId, supervisor, new ReceiptRequest(
                itemId, binId, "L1", LocalDate.now().plusDays(30), new BigDecimal("20"), new BigDecimal("4000")));

        UUID wh2 = inventory.createWarehouse(otherFarmId, otherOrgId, stranger, new WarehouseRequest("W2", "WH 2"));
        otherBinId = inventory.createBin(otherFarmId, stranger, new BinRequest(wh2, "B2"));
        otherItemId = inventory.createItem(otherOrgId, stranger, new ItemRequest("OT-" + UUID.randomUUID().toString().substring(0, 5), "Other", "feed", "kg"));
        inventory.receive(otherFarmId, otherOrgId, stranger, new ReceiptRequest(
                otherItemId, otherBinId, "L2", LocalDate.now().plusDays(30), new BigDecimal("20"), new BigDecimal("4000")));
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select coalesce(sum(quantity), 0) from inv_ledger where farm_id = ? and item_id = ?",
                BigDecimal.class, farmId, itemId);
    }

    @Test
    void freeTextFromOldPhone_isUnlinked_andSameEventIdTwice_drawsOnce() throws Exception {
        UUID evId = UUID.randomUUID();
        String body = """
                {"id":"%s","type":"feeding","quantity":5,"uom":"piece","item":"jagung","observedAt":"%s"}
                """.formatted(evId, OffsetDateTime.now(ZoneOffset.UTC));

        mvc.perform(post("/api/v1/farms/" + farmId + "/animal-groups/" + groupId + "/events")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(evId.toString()));

        String status = jdbc.queryForObject("select status from current_lvs_feeding_stock where event_id = ?",
                String.class, evId);
        assertThat(status).isEqualTo("unlinked");

        // Same event id sent with itemId: returns same id, draws only once
        UUID ev2 = UUID.randomUUID();
        String linkedBody = """
                {"id":"%s","type":"feeding","itemId":"%s","quantity":10,"uom":"kg","observedAt":"%s"}
                """.formatted(ev2, itemId, OffsetDateTime.now(ZoneOffset.UTC));
        mvc.perform(post("/api/v1/farms/" + farmId + "/animal-groups/" + groupId + "/events")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(linkedBody))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/" + farmId + "/animal-groups/" + groupId + "/events")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(linkedBody))
                .andExpect(status().isCreated());
        assertThat(onHand()).isEqualByComparingTo("10");
    }

    @Test
    void sameIdempotencyKeyTwice_drawsOnce() throws Exception {
        String idem = "feed-idem-" + UUID.randomUUID();
        String body = """
                {"groupId":"%s","itemId":"%s","quantity":10,"fedOn":"%s"}
                """.formatted(groupId, itemId, LocalDate.now(ZoneOffset.UTC));

        mvc.perform(post("/api/v1/farms/" + farmId + "/livestock/feedings")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .header("Idempotency-Key", idem)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("posted"));

        mvc.perform(post("/api/v1/farms/" + farmId + "/livestock/feedings")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .header("Idempotency-Key", idem)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockStatus").value("posted"));

        assertThat(onHand()).isEqualByComparingTo("10");
    }

    @Test
    void settleLinkExisting_roleAndCrossFarmEnforcement() throws Exception {
        // Issue 10 kg directly to herd first
        inventory.issue(farmId, orgId, supervisor, new IssueRequest(itemId, new BigDecimal("10"), "herd", groupId, null));
        UUID herdLedgerId = jdbc.queryForObject(
                "select id from inv_ledger where farm_id = ? and reference_type = 'herd' and reference_id = ?",
                UUID.class, farmId, groupId);
        inventory.issue(otherFarmId, otherOrgId, stranger, new IssueRequest(otherItemId, new BigDecimal("5"), "herd", otherGroupId, null));
        UUID otherLedgerId = jdbc.queryForObject(
                "select id from inv_ledger where farm_id = ? and reference_type = 'herd' and reference_id = ?",
                UUID.class, otherFarmId, otherGroupId);

        // Unlinked feeding from phone
        UUID evId = UUID.randomUUID();
        mvc.perform(post("/api/v1/farms/" + farmId + "/animal-groups/" + groupId + "/events")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"%s","type":"feeding","quantity":10,"uom":"kg","item":"Corn","observedAt":"%s"}
                                """.formatted(evId, OffsetDateTime.now(ZoneOffset.UTC))))
                .andExpect(status().isCreated());

        // Operator forbidden to settle
        mvc.perform(post("/api/v1/farms/" + farmId + "/livestock/feedings/" + evId + "/settle")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mode":"link_existing","ledgerIds":["%s"]}
                                """.formatted(herdLedgerId)))
                .andExpect(status().isForbidden());

        // Cross-farm ledger line refused
        mvc.perform(post("/api/v1/farms/" + farmId + "/livestock/feedings/" + evId + "/settle")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mode":"link_existing","ledgerIds":["%s"]}
                                """.formatted(otherLedgerId)))
                .andExpect(status().isForbidden());

        BigDecimal before = onHand();
        mvc.perform(post("/api/v1/farms/" + farmId + "/livestock/feedings/" + evId + "/settle")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mode":"link_existing","ledgerIds":["%s"]}
                                """.formatted(herdLedgerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockStatus").value("settled"));

        assertThat(onHand()).isEqualByComparingTo(before);

        mvc.perform(get("/api/v1/farms/" + farmId + "/livestock/feedings/unsettled")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedings.length()").value(0));
    }

    @Test
    void feedNutrients_supervisorAppends_operatorAndStrangerAreRefused() throws Exception {
        String url = "/api/v1/farms/" + farmId + "/inventory/feed-nutrients";
        String body = """
                {"itemId":"%s","effectiveFrom":"2026-01-01","dryMatterPct":88}""".formatted(itemId);
        for (UUID refused : List.of(operator, stranger)) {
            mvc.perform(post(url).with(jwt().jwt(j -> j.subject(refused.toString())))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(url).with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dryMatterPct").value(88))
                .andExpect(jsonPath("$.crudeProteinPct").value(org.hamcrest.Matchers.nullValue()));
        // one spec per item and date: a correction needs a later date
        mvc.perform(post(url).with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void feedMill_refusesAFieldOperatorAndAnotherOrg() throws Exception {
        for (UUID refused : List.of(operator, stranger)) {
            mvc.perform(get("/api/v1/farms/" + farmId + "/livestock/feed-mill/runs")
                            .with(jwt().jwt(j -> j.subject(refused.toString()))))
                    .andExpect(status().isForbidden());
        }
    }
}
