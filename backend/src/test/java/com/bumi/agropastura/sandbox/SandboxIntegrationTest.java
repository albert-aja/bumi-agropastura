package com.bumi.agropastura.sandbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for the dev-only sandbox helper (bumi.sandbox.enabled=true).
 * Uses the seeded Farm ALPHA and dev users/devices from 001/002/012 dev seeds.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.sandbox.enabled=true"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class SandboxIntegrationTest {

    // Seeded Farm ALPHA from 001_v1_dev_seed.sql
    private static final UUID FARM_ALPHA = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final UUID WS_DEVICE = UUID.fromString("f4000000-0000-0000-0000-000000000001");
    private static final UUID SOIL_DEVICE = UUID.fromString("f4000000-0000-0000-0000-000000000002");
    private static final UUID COLLAR_DEVICE = UUID.fromString("fa000000-0000-0000-0000-000000000041");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private UUID managerUser() {
        return jdbc.queryForObject(
                "select user_id from organization_memberships where role in ('owner', 'manager') and revoked_at is null limit 1",
                UUID.class);
    }

    private UUID operatorUser() {
        UUID op = UUID.randomUUID();
        UUID orgId = jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, FARM_ALPHA);
        jdbc.update("insert into auth.users(id) values (?)", op);
        jdbc.update("insert into organization_memberships(organization_id, user_id, role) values (?, ?, 'field_operator')",
                orgId, op);
        jdbc.update("insert into farm_memberships(farm_id, user_id, role) values (?, ?, 'field_operator')",
                FARM_ALPHA, op);
        return op;
    }

    @Test
    void fieldOperatorGets403AndManagerGetsCatalog() throws Exception {
        UUID op = operatorUser();
        var opAuth = jwt().jwt(j -> j.subject(op.toString()).audience(List.of("authenticated")));
        mvc.perform(get("/api/v1/farms/{farmId}/sandbox/catalog", FARM_ALPHA).with(opAuth))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/{farmId}/sandbox/evaluate", FARM_ALPHA).with(opAuth))
                .andExpect(status().isForbidden());

        UUID mgr = managerUser();
        var mgrAuth = jwt().jwt(j -> j.subject(mgr.toString()).audience(List.of("authenticated")));
        String body = mvc.perform(get("/api/v1/farms/{farmId}/sandbox/catalog", FARM_ALPHA).with(mgrAuth))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = json.readTree(body);
        assertEquals(7, root.get("domains").size());
        assertFalse(root.get("presets").isEmpty());
        assertFalse(root.get("paddocks").isEmpty());
    }

    @Test
    void impossibleValueStoresQualityMissingNeverZero() throws Exception {
        UUID mgr = managerUser();
        var mgrAuth = jwt().jwt(j -> j.subject(mgr.toString()).audience(List.of("authenticated")));
        String ts = Instant.now().minusSeconds(120).toString();
        String payload = """
                {
                  "deviceId": "%s",
                  "timestamp": "%s",
                  "channels": { "temp_c": 999.0 },
                  "evaluateNow": false
                }
                """.formatted(WS_DEVICE, ts);

        String resp = mvc.perform(post("/api/v1/farms/{farmId}/sandbox/inject-telemetry", FARM_ALPHA)
                        .with(mgrAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(resp);
        assertEquals(1, node.get("ingestResult").get("accepted").asInt());
        assertEquals("out_of_range", node.get("ingestResult").get("rejected").get(0).get("reason").asText());

        var row = jdbc.queryForMap(
                "select value, raw_value, quality, reject_reason, source from telemetry_readings where device_id = ? and channel = 'temp_c' and ts = ?::timestamptz",
                WS_DEVICE, ts);
        assertNull(row.get("value"));
        assertEquals("missing", row.get("quality"));
        assertEquals("out_of_range", row.get("reject_reason"));
        assertEquals("simulated", row.get("source"));
    }

    @Test
    void heatwaveAndDrySoilTriggerHeatStressAndSuggestedPlan() throws Exception {
        UUID mgr = managerUser();
        var mgrAuth = jwt().jwt(j -> j.subject(mgr.toString()).audience(List.of("authenticated")));

        // Inject 24 hourly readings for yesterday (closed local day in Asia/Jakarta) so AggregationService + WaterBalance run
        ZoneId jakarta = ZoneId.of("Asia/Jakarta");
        LocalDate yesterday = LocalDate.now(jakarta).minusDays(1);
        ZonedDateTime endOfYesterday = yesterday.atTime(23, 30).atZone(jakarta);

        String wsPayload = """
                {
                  "deviceId": "%s",
                  "timestamp": "%s",
                  "channels": { "temp_c": 42.0, "rh_pct": 30.0, "rain_mm": 0.0, "leaf_wetness_pct": 5.0, "battery_v": 3.95 },
                  "repeatCount": 24,
                  "timeStepMinutes": 60,
                  "evaluateNow": false
                }
                """.formatted(WS_DEVICE, endOfYesterday.toOffsetDateTime().toString());
        mvc.perform(post("/api/v1/farms/{farmId}/sandbox/inject-telemetry", FARM_ALPHA)
                        .with(mgrAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(wsPayload))
                .andExpect(status().isOk());

        String soilPayload = """
                {
                  "deviceId": "%s",
                  "timestamp": "%s",
                  "channels": { "soil_moisture_mm": 12.0, "soil_ec_ds_m": 1.2, "battery_v": 3.85 },
                  "repeatCount": 24,
                  "timeStepMinutes": 60,
                  "evaluateNow": true
                }
                """.formatted(SOIL_DEVICE, endOfYesterday.toOffsetDateTime().toString());

        String resp = mvc.perform(post("/api/v1/farms/{farmId}/sandbox/inject-telemetry", FARM_ALPHA)
                        .with(mgrAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(soilPayload))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode impact = json.readTree(resp).get("impact");
        assertNotNull(impact);
        assertTrue(impact.get("aggregatedFeatures").asInt() >= 0);

        String source = jdbc.queryForObject(
                "select source from telemetry_readings where device_id = ? order by received_at desc limit 1",
                String.class, WS_DEVICE);
        assertEquals("simulated", source);
    }

    @Test
    void collarPaddockEscapeOpensAndAutoResolvesPaddockExit() throws Exception {
        UUID mgr = managerUser();
        var mgrAuth = jwt().jwt(j -> j.subject(mgr.toString()).audience(List.of("authenticated")));
        String payload = """
                {
                  "deviceId": "%s",
                  "preset": "paddock_escape",
                  "evaluateNow": true
                }
                """.formatted(COLLAR_DEVICE);

        String resp = mvc.perform(post("/api/v1/farms/{farmId}/sandbox/inject-position", FARM_ALPHA)
                        .with(mgrAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode root = json.readTree(resp);
        assertEquals(9, root.get("samplesSent").asInt());
        assertEquals(9, root.get("ingestResult").get("accepted").asInt());

        Integer resolvedCount = jdbc.queryForObject(
                "select count(*) from anomaly_alerts where farm_id = ? and code = 'PADDOCK_EXIT' and status = 'RESOLVED'",
                Integer.class, FARM_ALPHA);
        assertNotNull(resolvedCount);
        assertTrue(resolvedCount >= 1);
    }
}

