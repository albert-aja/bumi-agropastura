package com.bumi.agropastura.commerce.partnership;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for Kemitraan (inti-plasma & titip ternak / gaduhan).
 * Requires live Postgres with migrations 001-125 (set BUMI_IT_DB_URL / USER / PASSWORD).
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class PartnershipApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID manager, supervisor, noScopeUser, stranger, orgId, otherOrgId, farmId, otherFarmId, blockId;

    @BeforeEach
    void fixtures() {
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        noScopeUser = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(manager, supervisor, noScopeUser, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Kemitraan Test') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT Other Kmt') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, noScopeUser);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm Kmt', 'UTC') returning id",
                UUID.class, orgId, "FK-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other Kmt', 'UTC') returning id",
                UUID.class, otherOrgId, "FX-" + UUID.randomUUID().toString().substring(0, 6));
        blockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name, area_m2) values (?, 'BLK-K1', 'Block K1', 10000) returning id",
                UUID.class, farmId);

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", farmId, manager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['commerce'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop'])", farmId, noScopeUser);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);
    }

    private void enableCommerce() {
        jdbc.update("""
                update org_module_configs set enabled = true
                 where organization_id = ? and module_key = 'commerce_b2b'
                """, orgId);
    }

    private ResultActions postJson(UUID user, String path, String idemKey, String body) throws Exception {
        var req = post("/api/v1/farms/" + farmId + path)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (idemKey != null) req.header("Idempotency-Key", idemKey);
        return mvc.perform(req);
    }

    @Test
    void disabledModuleMissingScopeAndCrossFarm_return403() throws Exception {
        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/partnerships/summary")
                        .with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(status().isForbidden());

        enableCommerce();

        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/partnerships/summary")
                        .with(jwt().jwt(j -> j.subject(noScopeUser.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/partnerships/summary")
                        .with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void fullIntiPlasmaLifecycle_syncsAsset_masksSupervisor_andEnforcesImmutability() throws Exception {
        enableCommerce();

        String cpBody = postJson(manager, "/commerce/counterparties", "kmt-cp-1", """
                {"code":"PTN-01","name":"Kelompok Plasma","partyKind":"partner"}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.partyKind").value("partner"))
                .andReturn().getResponse().getContentAsString();
        String partnerId = json.readTree(cpBody).get("id").asText();

        String pBody = postJson(manager, "/commerce/partnerships", "kmt-ag-1", """
                {
                  "agreementCode":"KMT-01",
                  "scheme":"inti_plasma",
                  "partnerId":"%s",
                  "assetType":"block",
                  "assetId":"%s",
                  "commodityCode":"CORN_DRY",
                  "startDate":"2026-01-01",
                  "buybackUnitPriceIdr":5000,
                  "buybackUomCode":"kg",
                  "status":"active"
                }
                """.formatted(partnerId, blockId))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String partnershipId = json.readTree(pBody).get("id").asText();

        String mode = jdbc.queryForObject("select ownership_mode from blocks where id = ?", String.class, blockId);
        UUID linked = jdbc.queryForObject("select partner_id from blocks where id = ?", UUID.class, blockId);
        assertThat(mode).isEqualTo("inti_plasma");
        assertThat(linked).isEqualTo(UUID.fromString(partnerId));

        String advBody = postJson(manager, "/commerce/partnerships/" + partnershipId + "/advances", "kmt-adv-1", """
                {
                  "advanceCode":"ADV-01",
                  "category":"saprodi",
                  "itemName":"NPK",
                  "quantity":100,
                  "uomCode":"kg",
                  "unitValueIdr":3000,
                  "issuedOn":"2026-01-15"
                }
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalValueIdr").value(300000.00))
                .andReturn().getResponse().getContentAsString();
        String advId = json.readTree(advBody).get("id").asText();

        String retBody = postJson(manager, "/commerce/partnerships/" + partnershipId + "/returns", "kmt-ret-1", """
                {
                  "returnCode":"RET-01",
                  "returnKind":"harvest_buyback",
                  "recordedOn":"2026-03-10",
                  "productCode":"CORN_DRY",
                  "quantity":1000,
                  "uomCode":"kg",
                  "unitPriceIdr":5000
                }
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.grossValueIdr").value(5000000.00))
                .andReturn().getResponse().getContentAsString();
        String retId = json.readTree(retBody).get("id").asText();

        // Supervisor sees masked prices and cannot access settlements
        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/partnerships/" + partnershipId + "/advances")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].unitValueIdr").doesNotExist())
                .andExpect(jsonPath("$[0].totalValueIdr").doesNotExist());

        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/partnerships/" + partnershipId + "/settlements")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isForbidden());

        // Manager creates settlement
        String stlBody = postJson(manager, "/commerce/partnerships/" + partnershipId + "/settlements", "kmt-stl-1", """
                {
                  "settlementCode":"STL-01",
                  "periodStart":"2026-01-01",
                  "periodEnd":"2026-03-31"
                }
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.netPartnerEntitlementIdr").value(4700000.00))
                .andReturn().getResponse().getContentAsString();
        JsonNode stl = json.readTree(stlBody);
        String stlId = stl.get("id").asText();

        // Immutability triggers block UPDATE/DELETE
        assertThatThrownBy(() -> jdbc.update("update com_partnership_advances set item_name = 'x' where id = ?", UUID.fromString(advId)))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from com_partnership_returns where id = ?", UUID.fromString(retId)))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from com_partnership_settlements where id = ?", UUID.fromString(stlId)))
                .isInstanceOf(DataAccessException.class);
    }
}
