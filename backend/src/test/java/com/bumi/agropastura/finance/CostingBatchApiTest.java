package com.bumi.agropastura.finance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Integration tests for Slice 5B (095_costing_batch_calc.sql, strictly MANAGER+). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CostingBatchApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/finance/costing";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void costingEndpoints_strictlyManagerOnly_andRunsWithQuoteGuardrail() throws Exception {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?::uuid, 'ag_business', true)"
                + " on conflict (organization_id, module_key) do update set enabled = true", ORG);

        UUID lotId = jdbc.queryForObject("""
                insert into trace_lots (organization_id, farm_id, lot_code, lot_kind,
                    origin_domain, origin_entity_id, quantity, uom_code, status, created_by)
                values (?::uuid, ?::uuid, ?, 'bulk_processed', 'cold_chain', ?, 100, 'kg', 'active', ?::uuid)
                returning id
                """, UUID.class, ORG, FARM, "COST-IT-5B-" + UUID.randomUUID().toString().substring(0, 6),
                UUID.randomUUID(), MANAGER);

        // Lower roles MUST get 403.
        mvc.perform(get(BASE + "/lot/" + lotId)
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/lot/" + lotId)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isForbidden());

        LocalDate today = LocalDate.now();
        mvc.perform(get(BASE + "/lot/" + lotId + "?from=" + today.minusDays(7) + "&to=" + today + "&quotedPricePerKg=5000")
                        .with(jwt().jwt(j -> j.subject(MANAGER))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subjectType").value("lot"))
                .andExpect(jsonPath("$.placeholder").value(true));

        mvc.perform(post(BASE + "/lot/" + lotId + "/run?from=" + today.minusDays(7) + "&to=" + today)
                        .with(jwt().jwt(j -> j.subject(MANAGER))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("completed"));
    }
}
