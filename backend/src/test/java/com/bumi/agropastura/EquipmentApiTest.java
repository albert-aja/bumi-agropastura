package com.bumi.agropastura;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Mobile Phase 4: equipment logs, hour meter and repair status. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class EquipmentApiTest {

    static final String ALPHA = "/api/v1/farms/c0000000-0000-0000-0000-000000000001";
    static final String BRAVO = "/api/v1/farms/c0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String TRACTOR_ID = "00000000-0000-0000-0020-000000000001";
    static final String TRACTOR = "/equipment/" + TRACTOR_ID;
    static final String STORE = "/equipment/00000000-0000-0000-0020-000000000002";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions log(String unit, String type, String day, String extra) throws Exception {
        return send(OPERATOR, ALPHA + unit + "/logs",
                "{\"id\":\"%s\",\"type\":\"%s\",\"observedAt\":\"2026-04-%sT08:00:00Z\"%s}"
                        .formatted(UUID.randomUUID(), type, day, extra));
    }

    ResultActions list() throws Exception {
        return mvc.perform(get(ALPHA + "/equipment").with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    private java.util.Map<String, Object> tractor() throws Exception {
        String json = list().andReturn().getResponse().getContentAsString();
        java.util.List<java.util.Map<String, Object>> matches = JsonPath.read(
                json, "$[?(@.id=='" + TRACTOR_ID + "')]");
        assertEquals(1, matches.size(), "expected TR-01 in equipment list");
        return matches.get(0);
    }

    ResultActions setServiceInterval(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void hourMeterOnlyCountsUp_evenForLateEntries() throws Exception {
        log(TRACTOR, "hours", "01", ",\"engineHours\":1199").andExpect(status().isConflict());
        log(TRACTOR, "hours", "02", ",\"engineHours\":1210").andExpect(status().isCreated());
        log(TRACTOR, "hours", "05", ",\"engineHours\":1230").andExpect(status().isCreated());
        log(TRACTOR, "hours", "03", ",\"engineHours\":1240").andExpect(status().isConflict());
        log(TRACTOR, "hours", "03", ",\"engineHours\":1220").andExpect(status().isCreated());
        assertEquals(1230.0, ((Number) tractor().get("engineHours")).doubleValue(), 0.001);
    }

    @Test
    void breakdownStaysUntilRepairSaysBackInService() throws Exception {
        log(TRACTOR, "breakdown", "02", ",\"description\":\"Flat tyre\"").andExpect(status().isCreated());
        log(TRACTOR, "repair", "03", ",\"description\":\"Waiting for part\"").andExpect(status().isCreated());
        assertEquals("under_repair", tractor().get("status"));
        log(TRACTOR, "repair", "04", ",\"description\":\"Tyre changed\",\"backInService\":true")
                .andExpect(status().isCreated());
        assertEquals("operational", tractor().get("status"));
    }

    @Test
    void facilityHasNoFuel_andRolesAndFarmsAreChecked() throws Exception {
        log(STORE, "fuel", "01", ",\"fuelLitres\":5").andExpect(status().isBadRequest());
        log(TRACTOR, "fuel", "01", ",\"fuelLitres\":0").andExpect(status().isBadRequest());
        log(TRACTOR, "fuel", "01", ",\"fuelLitres\":35.5").andExpect(status().isCreated());
        send(OPERATOR, ALPHA + "/equipment", "{\"code\":\"X\",\"name\":\"X\",\"category\":\"pump\"}")
                .andExpect(status().isForbidden());
        mvc.perform(get(BRAVO + "/equipment").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isForbidden());
    }

    @Test
    void create_requiresStartHours_exceptFacility() throws Exception {
        String unit = "{\"code\":\"%s\",\"name\":\"U\",\"category\":\"%s\"%s}";
        send(SUPERVISOR, ALPHA + "/equipment", unit.formatted("PU-8", "pump", "")).andExpect(status().isBadRequest());
        send(SUPERVISOR, ALPHA + "/equipment", unit.formatted("PU-9", "pump", ",\"initialHours\":0"))
                .andExpect(status().isCreated());
        send(SUPERVISOR, ALPHA + "/equipment", unit.formatted("FC-9", "facility", "")).andExpect(status().isCreated());
    }

    @Test
    void retire_isSupervisorOnly_andOneWay() throws Exception {
        send(OPERATOR, ALPHA + TRACTOR + "/retire", "").andExpect(status().isForbidden());
        send(SUPERVISOR, BRAVO + TRACTOR + "/retire", "").andExpect(status().isForbidden());
        send(SUPERVISOR, ALPHA + TRACTOR + "/retire", "").andExpect(status().isOk());
        assertEquals("retired", tractor().get("status"));
        send(SUPERVISOR, ALPHA + TRACTOR + "/retire", "").andExpect(status().isConflict());
    }

    @Test
    void serviceInterval_isSupervisorOnlyAndIdempotent_andMaintenanceResetsBaseline() throws Exception {
        String key = UUID.randomUUID().toString();
        String url = ALPHA + TRACTOR + "/service-interval";
        String observedAt = OffsetDateTime.now(ZoneOffset.UTC).toString();
        String body = "{\"intervalHours\":100,\"observedAt\":\"" + observedAt + "\"}";
        setServiceInterval(OPERATOR, url, body)
                .andExpect(status().isForbidden());

        mvc.perform(post(url).with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        String beforeRetry = list().andReturn().getResponse().getContentAsString();
        mvc.perform(post(url).with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        String afterRetry = list().andReturn().getResponse().getContentAsString();
        assertEquals(tractor().get("serviceBaselineAt"),
                ((java.util.List<?>) JsonPath.read(afterRetry, "$[?(@.id=='" + TRACTOR_ID + "')].serviceBaselineAt")).get(0));
        assertEquals(100, ((Number) tractor().get("serviceIntervalHours")).intValue());

        String maintainedAt = OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(1).toString();
        send(OPERATOR, ALPHA + TRACTOR + "/logs",
                "{\"id\":\"%s\",\"type\":\"maintenance\",\"engineHours\":1235,"
                        .formatted(UUID.randomUUID())
                        + "\"description\":\"Scheduled service\",\"observedAt\":\"" + maintainedAt + "\"}")
                .andExpect(status().isCreated());
        assertEquals(1235.0, ((Number) tractor().get("serviceBaselineHours")).doubleValue(), 0.001);
    }

    @Test
    void serviceInterval_rejectsMultipleCadencesFacilityHoursAndCrossFarmWrites() throws Exception {
        String observedAt = OffsetDateTime.now(ZoneOffset.UTC).toString();
        setServiceInterval(SUPERVISOR, ALPHA + TRACTOR + "/service-interval",
                "{\"intervalHours\":100,\"intervalDays\":30,\"observedAt\":\"" + observedAt + "\"}")
                .andExpect(status().isBadRequest());
        setServiceInterval(SUPERVISOR, BRAVO + TRACTOR + "/service-interval",
                "{\"intervalDays\":30,\"observedAt\":\"" + observedAt + "\"}").andExpect(status().isForbidden());
        setServiceInterval(SUPERVISOR, ALPHA + STORE + "/service-interval",
                "{\"intervalHours\":100,\"observedAt\":\"" + observedAt + "\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void serviceInterval_canBeCleared() throws Exception {
        String observedAt = OffsetDateTime.now(ZoneOffset.UTC).toString();
        setServiceInterval(SUPERVISOR, ALPHA + TRACTOR + "/service-interval",
                "{\"intervalDays\":30,\"observedAt\":\"" + observedAt + "\"}")
                .andExpect(status().isOk());
        assertEquals(30, ((Number) tractor().get("serviceIntervalDays")).intValue());

        String clearedAt = OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(1).toString();
        setServiceInterval(SUPERVISOR, ALPHA + TRACTOR + "/service-interval",
                "{\"intervalHours\":null,\"intervalDays\":null,\"observedAt\":\"" + clearedAt + "\"}")
                .andExpect(status().isOk());
        java.util.Map<String, Object> cleared = tractor();
        assertNull(cleared.get("serviceIntervalDays"));
        assertNull(cleared.get("serviceBaselineAt"));
        assertNull(cleared.get("serviceBaselineHours"));
    }
}
