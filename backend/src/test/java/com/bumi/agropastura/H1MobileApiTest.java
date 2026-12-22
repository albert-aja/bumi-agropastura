package com.bumi.agropastura;

import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Integration tests for H1 mobile-readiness APIs: bootstrap, idempotency, alert reason/transitions, MVT ETag. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class H1MobileApiTest {

    static final UUID FARM_ALPHA = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID FARM_BRAVO = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final UUID ZONE_CORN = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID USER_SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID USER_OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AnomalyAlertMapper alerts;

    @Test
    void bootstrap_returnsScopesModulesAndRoleDefaultLocale() throws Exception {
        mvc.perform(get("/api/v1/me/bootstrap")
                        .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER_OPERATOR.toString()))
                .andExpect(jsonPath("$.defaultLocale").value("id"))
                .andExpect(jsonPath("$.serverTime").exists())
                .andExpect(jsonPath("$.farms[0].id").value(FARM_ALPHA.toString()))
                .andExpect(jsonPath("$.farms[0].role").value("field_operator"))
                .andExpect(jsonPath("$.farms[0].scopes[0]").value("all"))
                .andExpect(jsonPath("$.farms[0].enabledModules.crop_plantation").value(true))
                .andExpect(jsonPath("$.farms[0].enabledModules.commerce_b2b").value(false));

        mvc.perform(get("/api/v1/me/bootstrap")
                        .with(jwt().jwt(j -> j.subject(USER_SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultLocale").value("en"));
    }

    @Test
    void readings_idempotencyKeyReplaysSameResponseAndRejectsMismatch() throws Exception {
        String key = "mob-read-" + UUID.randomUUID();
        String payload = """
                {
                  "zoneId": "%s",
                  "readingDate": "2026-04-01",
                  "rainfallMm": null,
                  "rainfallSource": "manual",
                  "rainfallQuality": "missing",
                  "tempMaxC": 31.5,
                  "tempMaxSource": "manual",
                  "tempMaxQuality": "measured",
                  "et0Mm": null,
                  "et0Source": "manual",
                  "et0Quality": "missing"
                }
                """.formatted(ZONE_CORN);

        MvcResult first = mvc.perform(post("/api/v1/farms/" + FARM_ALPHA + "/readings")
                        .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString())))
                        .header("Idempotency-Key", key)
                        .header("X-Client-Platform", "mobile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult replay = mvc.perform(post("/api/v1/farms/" + FARM_ALPHA + "/readings")
                        .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString())))
                        .header("Idempotency-Key", key)
                        .header("X-Client-Platform", "mobile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn();

        assertEquals(first.getResponse().getContentAsString(), replay.getResponse().getContentAsString());

        String different = payload.replace("31.5", "33.0");
        mvc.perform(post("/api/v1/farms/" + FARM_ALPHA + "/readings")
                        .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString())))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(different))
                .andExpect(status().isConflict());
    }

    @Test
    void mobileAlertResolve_requiresReasonAndEnforcesOperator403AndExposesTransitions() throws Exception {
        AnomalyAlert alert = new AnomalyAlert();
        alert.setFarmId(FARM_ALPHA);
        alert.setZoneId(ZONE_CORN);
        alert.setDedupKey(ZONE_CORN + ":H1_TEST_" + UUID.randomUUID());
        alert.setCode("H1_TEST");
        alert.setSeverity("WARNING");
        alert.setStatus("OPEN");
        alert.setMessage("Test alert");
        alert.setFirstSeenDate(LocalDate.of(2026, 4, 1));
        alert.setLastSeenDate(LocalDate.of(2026, 4, 1));
        alert.setOccurrenceCount(1);
        alerts.insert(alert);

        // Field operator cannot acknowledge or resolve
        mvc.perform(post("/api/v1/farms/" + FARM_ALPHA + "/alerts/" + alert.getId() + "/acknowledge")
                        .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString()))))
                .andExpect(status().isForbidden());

        // Foreign farm access denied
        mvc.perform(get("/api/v1/farms/" + FARM_BRAVO + "/alerts/" + alert.getId() + "/transitions")
                        .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString()))))
                .andExpect(status().isForbidden());

        // Mobile resolve without reason -> 400
        mvc.perform(post("/api/v1/farms/" + FARM_ALPHA + "/alerts/" + alert.getId() + "/resolve")
                        .with(jwt().jwt(j -> j.subject(USER_SUPERVISOR.toString())))
                        .header("X-Client-Platform", "mobile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest());

        // Supervisor resolve with reason -> 200
        mvc.perform(post("/api/v1/farms/" + FARM_ALPHA + "/alerts/" + alert.getId() + "/resolve")
                        .with(jwt().jwt(j -> j.subject(USER_SUPERVISOR.toString())))
                        .header("X-Client-Platform", "mobile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Irrigated and verified\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));

        // Transitions audit timeline readable by farm member
        mvc.perform(get("/api/v1/farms/" + FARM_ALPHA + "/alerts/" + alert.getId() + "/transitions")
                        .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].toStatus").value("RESOLVED"))
                .andExpect(jsonPath("$[0].reason").value("Irrigated and verified"));
    }

    @Test
    void mvtTile_emitsEtagAndReturns304OnIfNoneMatch() throws Exception {
        // Tile covering Farm ALPHA in West Java (z=10, x=818, y=531)
        MvcResult res = mvc.perform(get("/api/v1/farms/" + FARM_ALPHA + "/gis/tiles/zones/10/818/531.mvt")
                        .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString()))))
                .andReturn();
        int status = res.getResponse().getStatus();
        if (status == 200) {
            String etag = res.getResponse().getHeader(HttpHeaders.ETAG);
            assertNotNull(etag);
            assertTrue(etag.startsWith("W/\""));
            mvc.perform(get("/api/v1/farms/" + FARM_ALPHA + "/gis/tiles/zones/10/818/531.mvt")
                            .with(jwt().jwt(j -> j.subject(USER_OPERATOR.toString())))
                            .header(HttpHeaders.IF_NONE_MATCH, etag))
                    .andExpect(status().isNotModified())
                    .andExpect(header().string(HttpHeaders.ETAG, etag));
        } else {
            assertEquals(204, status);
        }
    }
}
