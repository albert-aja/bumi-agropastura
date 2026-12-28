package com.bumi.agropastura.fertilizer;

import static org.junit.jupiter.api.Assertions.*;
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

/** Integration tests for Slice 5A (094_circular_compost_calc.sql). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CircularCompostApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/fertilizer";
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
    void circularCompostAnalysis_andRun_neverPostsSecondNutrientCredit() throws Exception {
        String code = "CMP-IT-5A-" + UUID.randomUUID().toString().substring(0, 6);
        UUID traceLotId = jdbc.queryForObject("""
                insert into trace_lots (organization_id, farm_id, lot_code, lot_kind,
                    origin_domain, origin_entity_id, quantity, uom_code, status, created_by)
                values (?::uuid, ?::uuid, ?, 'bulk_processed', 'fertilizer', ?, 1000, 'kg', 'quarantined', ?::uuid)
                returning id
                """, UUID.class, ORG, FARM, code, UUID.randomUUID(), SUPERVISOR);

        UUID batchId = jdbc.queryForObject("""
                insert into fertilizer_batches (organization_id, farm_id, batch_code, form, uom_code,
                    started_on, input_quantity, output_quantity, est_n_pct, est_p_pct, est_k_pct,
                    input_cost, unit_cost, disposition, trace_lot_id, created_by)
                values (?::uuid, ?::uuid, ?, 'solid', 'kg',
                    ?, 1000, 800, 0, 0, 0,
                    0, 0, 'CURING', ?, ?::uuid)
                returning id
                """, UUID.class, ORG, FARM, code, java.sql.Date.valueOf(LocalDate.now()), traceLotId, SUPERVISOR);

        jdbc.update("""
                insert into fertilizer_bom_lines (batch_id, farm_id, source_kind, item_label,
                    feedstock_type, quantity, n_pct, p_pct, k_pct, cn_ratio, moisture_pct)
                values (?, ?::uuid, 'internal_manure', 'Cattle manure',
                    'cattle_manure', 1000, 0, 0, 0, null, 52.0)
                """, batchId, FARM);

        LocalDate d = LocalDate.now();
        for (int i = 0; i < 3; i++) {
            jdbc.update("""
                    insert into fertilizer_qa_logs (batch_id, farm_id, logged_on, curing_days,
                        temperature_c, moisture_pct, logged_by)
                    values (?, ?::uuid, ?, ?, 58.0, 50.0, ?::uuid)
                    """, batchId, FARM, java.sql.Date.valueOf(d.minusDays(i)), i + 1, SUPERVISOR);
        }

        Integer creditsBefore = jdbc.queryForObject(
                "select count(*) from fertilizer_nutrient_credits where farm_id = ?::uuid",
                Integer.class, FARM);

        mvc.perform(get(BASE + "/batches/" + batchId + "/compost-analysis")
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimated").value(true))
                .andExpect(jsonPath("$.placeholder").value(true))
                .andExpect(jsonPath("$.thermophilicOk").value(true))
                .andExpect(jsonPath("$.curedNKg").value(4.125));

        mvc.perform(post(BASE + "/batches/" + batchId + "/compost-analysis/run")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("completed"));

        Integer creditsAfter = jdbc.queryForObject(
                "select count(*) from fertilizer_nutrient_credits where farm_id = ?::uuid",
                Integer.class, FARM);
        assertEquals(creditsBefore, creditsAfter, "circular.compost@1 must not double-count nutrient credits");
    }
}
