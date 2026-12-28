package com.bumi.agropastura.aquaculture;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;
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

/** Integration tests for Slice 2 (aqua.water_quality@1 + 089_aqua_water_quality_calc.sql). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class AquacultureWaterQualityCalcTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate START = LocalDate.now(ZoneId.of("Asia/Jakarta")).minusDays(5);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void enable() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid and module_key = 'aquaculture'", ORG);
    }

    @Test
    void tanReading_computesEmersonNh3N_raisesSingleAlert_andPersistsTraceRun() throws Exception {
        String code = "U-" + UUID.randomUUID().toString().substring(0, 8);
        String unitJson = mvc.perform(post(BASE + "/water-units")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"name\":\"Emerson Pond\",\"unitType\":\"earthen_pond\",\"waterType\":\"freshwater\",\"volumeM3\":100}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String unitId = JsonPath.read(unitJson, "$.id");

        UUID profileId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String pCode = "P_" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("insert into aqua_profiles (id, organization_id, code, name, commodity_group, uses_feed)"
                        + " values (?, ?::uuid, ?, ?, 'finfish_fresh_brackish', true)",
                profileId, ORG, pCode, pCode);
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from, nh3_max_mg_l)"
                        + " values (?, ?, 1, ?, ?)",
                versionId, profileId, java.sql.Date.valueOf(START), new BigDecimal("0.05"));

        mvc.perform(post(BASE + "/cohorts")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"C-" + code + "\",\"waterUnitId\":\"" + unitId
                                + "\",\"profileVersionId\":\"" + versionId + "\",\"status\":\"active\",\"startDate\":\"" + START + "\"}"))
                .andExpect(status().isCreated());

        OffsetDateTime now = OffsetDateTime.now().minusMinutes(5);
        mvc.perform(post(BASE + "/water-units/" + unitId + "/water-quality")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"readingAt\":\"" + now + "\",\"tempC\":28,\"ph\":8.0,\"tanMgL\":2.0,\"source\":\"manual\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tanUnit").value("mg/L TAN"))
                .andExpect(jsonPath("$.nh3Unit").value("mg/L NH3-N"))
                .andExpect(jsonPath("$.computedNh3NMgL").exists());

        // Single alert path: exactly one open AQUA_WATER_LIMIT alert for nh3_mg_l.
        String dedup = FARM + ":AQUA_WATER_LIMIT:" + unitId + ":nh3_mg_l";
        Integer openCount = jdbc.queryForObject(
                "select count(*) from anomaly_alerts where dedup_key = ? and status = 'OPEN'", Integer.class, dedup);
        assertEquals(1, openCount);

        // Read-only analysis exposes explicit N-basis units & Emerson trace without duplicating alerts.
        mvc.perform(get(BASE + "/water-units/" + unitId + "/water-quality/analysis")
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tanUnit").value("mg/L TAN"))
                .andExpect(jsonPath("$.nh3Unit").value("mg/L NH3-N"))
                .andExpect(jsonPath("$.nh3Source").value("emerson_tan"))
                .andExpect(jsonPath("$.incomplete").value(false));

        // Persisted aqua.water_quality@1 run succeeds and still leaves exactly 1 open alert.
        mvc.perform(post(BASE + "/water-units/" + unitId + "/water-quality/run")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("completed"));

        Integer openAfter = jdbc.queryForObject(
                "select count(*) from anomaly_alerts where dedup_key = ? and status = 'OPEN'", Integer.class, dedup);
        assertEquals(1, openAfter);
    }
}
