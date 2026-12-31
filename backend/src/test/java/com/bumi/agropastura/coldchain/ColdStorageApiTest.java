package com.bumi.agropastura.coldchain;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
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

/** Integration tests for Slice 4B (093_cold_storage_physics.sql). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ColdStorageApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/cold-chain";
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
    void coldRoomSpecs_heatLoad_storageIdempotentShrink_andUnitCostMasking() throws Exception {
        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key in ('post_production', 'water_iot')", ORG);

        UUID roomId = jdbc.queryForObject(
                "insert into cold_rooms (farm_id, code, name) values (?::uuid, ?, ?) returning id",
                UUID.class, FARM, "CR-IT-4B", "IT Cold Room");

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        mvc.perform(post(BASE + "/rooms/" + roomId + "/specs")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"effectiveFrom\":\"" + today.minusDays(10) + "\",\"volumeM3\":80,"
                                + "\"surfaces\":[{\"surface\":\"wall\",\"uWM2K\":0.35,\"areaM2\":100}],"
                                + "\"designTempC\":2.0,\"designRhPct\":88,\"installedCapacityW\":5000,"
                                + "\"compressorRunTimeH\":18,\"achPerDay\":6,\"equipLoadW\":250,"
                                + "\"pulldownHours\":16,\"defrostWindows\":[{\"startTime\":\"03:00\",\"durationMin\":60}],"
                                + "\"defrostHeatKwhDay\":2.5,\"notes\":\"PLACEHOLDER test\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.placeholder").value(true));

        mvc.perform(post(BASE + "/rooms/" + roomId + "/rates")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"effectiveFrom\":\"" + today.minusDays(10) + "\","
                                + "\"tariffPerKwh\":1500,\"maintenancePerDay\":50000,\"laborPerDay\":100000,\"currency\":\"IDR\"}"))
                .andExpect(status().isCreated());

        mvc.perform(post(BASE + "/rooms/" + roomId + "/energy-logs")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"logDate\":\"" + today + "\",\"kwh\":40}"))
                .andExpect(status().isCreated());

        // Create a lot entered 2 days ago so daily shrink applies on `today`.
        String profilesJson = mvc.perform(get(BASE + "/product-profiles")
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String beefVersionId = JsonPath.read(profilesJson, "$[?(@.code == 'BEEF_CARCASS')].versionId")
                .toString().replaceAll("[\\[\\]\"]", "");

        UUID lotId = UUID.randomUUID();
        mvc.perform(post(BASE + "/lots")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + lotId + "\",\"productProfileVersionId\":\"" + beefVersionId
                                + "\",\"slaughteredOrPackedOn\":\"" + today.minusDays(2) + "\",\"liveWeightKg\":500}"))
                .andExpect(status().isCreated());

        mvc.perform(post(BASE + "/lots/" + lotId + "/movements")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"coldRoomId\":\"" + roomId
                                + "\",\"movementType\":\"CHILL_IN\",\"movedAt\":\""
                                + OffsetDateTime.now(ZoneOffset.UTC).minusDays(2)
                                + "\",\"calcDate\":\"" + today.minusDays(2) + "\",\"quantityKg\":200}"))
                .andExpect(status().isCreated());

        // Heat load analysis + run
        mvc.perform(get(BASE + "/rooms/" + roomId + "/heat-load?date=" + today)
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qTransW").isNumber());

        mvc.perform(post(BASE + "/rooms/" + roomId + "/heat-load/run?date=" + today)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isCreated());

        // Storage run twice -> only 1 SHRINK_ADJ row due to ux_cold_shrink_per_day
        mvc.perform(post(BASE + "/rooms/" + roomId + "/storage/run?date=" + today)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isCreated());
        mvc.perform(post(BASE + "/rooms/" + roomId + "/storage/run?date=" + today)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isCreated());

        Integer shrinkRows = jdbc.queryForObject(
                "select count(*) from cold_lot_movements where lot_id = ? and calc_date = ? and movement_type = 'SHRINK_ADJ'",
                Integer.class, lotId, java.sql.Date.valueOf(today));
        assertEquals(1, shrinkRows);

        // Unit cost masked below MANAGER, visible to MANAGER
        mvc.perform(get(BASE + "/rooms/" + roomId + "/unit-cost?date=" + today)
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalDailyCost").doesNotExist());

        mvc.perform(get(BASE + "/rooms/" + roomId + "/unit-cost?date=" + today)
                        .with(jwt().jwt(j -> j.subject(MANAGER))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalDailyCost").value(210000.0))
                .andExpect(jsonPath("$.lotAllocations.length()").value(1));

        // D28: Heat-load analysis links back to its persisted runId under farm timezone (Asia/Jakarta)
        mvc.perform(get(BASE + "/rooms/" + roomId + "/heat-load?date=" + today)
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").isNotEmpty());

        // D13: Blank heat/maintenance/labor inputs are preserved as NULL (not coerced to 0)
        LocalDate tomorrow = today.plusDays(1);
        mvc.perform(post(BASE + "/rooms/" + roomId + "/specs")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"effectiveFrom\":\"" + tomorrow + "\",\"volumeM3\":40,"
                                + "\"designTempC\":4,\"surfaces\":[{\"surface\":\"wall\",\"uWM2K\":0.3,\"areaM2\":20}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.achPerDay").doesNotExist())
                .andExpect(jsonPath("$.equipLoadW").doesNotExist())
                .andExpect(jsonPath("$.defrostHeatKwhDay").doesNotExist());

        mvc.perform(post(BASE + "/rooms/" + roomId + "/rates")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"effectiveFrom\":\"" + tomorrow + "\",\"tariffPerKwh\":1500,\"currency\":\"IDR\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.maintenancePerDay").doesNotExist())
                .andExpect(jsonPath("$.laborPerDay").doesNotExist());
    }
}
