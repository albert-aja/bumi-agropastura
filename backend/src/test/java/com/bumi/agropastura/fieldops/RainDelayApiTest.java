package com.bumi.agropastura.fieldops;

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

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class RainDelayApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BLOCK = "d0000000-0000-0000-0000-000000000001";
    static final String ZONE = "e0000000-0000-0000-0000-000000000001";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String OUTSIDER = "b0000000-0000-0000-0000-000000000099";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void enableModules() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('field_ops', 'crop_plantation')", ORG);
    }

    @Test
    void workOrder_rainDelay_stampsNullWhenMissing_andValueWhenPresent() throws Exception {
        UUID woId = UUID.randomUUID();
        jdbc.update("insert into work_orders (id, farm_id, zone_id, title, status, priority, created_by)"
                        + " values (?::uuid, ?::uuid, ?::uuid, 'Spray block', 'assigned', 'normal', ?::uuid)",
                woId, FARM, ZONE, SUPERVISOR);

        String tzStr = jdbc.queryForObject("select timezone from farms where id = ?::uuid", String.class, FARM);
        ZoneId tz = ZoneId.of(tzStr);
        LocalDate day = LocalDate.of(2026, 12, 15);
        OffsetDateTime at = day.atTime(9, 30).atZone(tz).toOffsetDateTime();

        // Missing rainfall -> NULL (never coerced to 0)
        mvc.perform(post("/api/v1/farms/" + FARM + "/work-orders/" + woId + "/rain-delay")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", "wo-rain-missing-" + woId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\":\"" + at + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delayReason").value("rain_delayed"))
                .andExpect(jsonPath("$.delayRainfallMm").value(nullValue()))
                .andExpect(jsonPath("$.delayedAt").isNotEmpty())
                .andExpect(jsonPath("$.delayedBy").value(OPERATOR));

        // Seed a measured 1d gauge_rain_mm telemetry_feature row for the zone on that farm-local day
        Timestamp dayStart = Timestamp.from(day.atStartOfDay(tz).toInstant());
        Timestamp dayEnd = Timestamp.from(day.plusDays(1).atStartOfDay(tz).toInstant());
        jdbc.update("insert into telemetry_features ("
                        + "farm_id, subject_type, subject_id, channel, period_type, period_start, period_end,"
                        + " sum_value, quality, is_current, device_ids"
                        + ") values (?::uuid, 'zone', ?::uuid, 'gauge_rain_mm', 'day', ?, ?,"
                        + " 12.50, 'measured', true, array[]::uuid[])",
                FARM, ZONE, dayStart, dayEnd);

        // Stamp again (different idempotency key) -> stamps 12.50 mm
        mvc.perform(post("/api/v1/farms/" + FARM + "/work-orders/" + woId + "/rain-delay")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", "wo-rain-present-" + woId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\":\"" + at + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delayReason").value("rain_delayed"))
                .andExpect(jsonPath("$.delayRainfallMm").value(12.5));

        // Outsider forbidden
        mvc.perform(post("/api/v1/farms/" + FARM + "/work-orders/" + woId + "/rain-delay")
                        .with(jwt().jwt(j -> j.subject(OUTSIDER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\":\"" + at + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void palmHarvest_rainDelay_stampsNullWhenMissing_andBlockValueWhenPresent() throws Exception {
        UUID entryId = UUID.randomUUID();
        LocalDate harvestDate = LocalDate.of(2026, 12, 16);
        String tzStr = jdbc.queryForObject("select timezone from farms where id = ?::uuid", String.class, FARM);
        ZoneId tz = ZoneId.of(tzStr);
        OffsetDateTime at = harvestDate.atTime(8, 0).atZone(tz).toOffsetDateTime();

        jdbc.update("insert into palm_harvest_entries ("
                        + "id, farm_id, block_id, harvest_date, bunch_count, observed_at, recorded_by"
                        + ") values (?::uuid, ?::uuid, ?::uuid, ?, 42, ?, ?::uuid)",
                entryId, FARM, BLOCK, java.sql.Date.valueOf(harvestDate), Timestamp.from(at.toInstant()), OPERATOR);

        // Missing rainfall -> NULL
        mvc.perform(post("/api/v1/farms/" + FARM + "/palm-harvest/entries/" + entryId + "/rain-delay")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", "palm-rain-missing-" + entryId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\":\"" + at + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delayReason").value("rain_delayed"))
                .andExpect(jsonPath("$.delayRainfallMm").value(nullValue()));

        // Seed block-level gauge_rain_mm feature row
        Timestamp dayStart = Timestamp.from(harvestDate.atStartOfDay(tz).toInstant());
        Timestamp dayEnd = Timestamp.from(harvestDate.plusDays(1).atStartOfDay(tz).toInstant());
        jdbc.update("insert into telemetry_features ("
                        + "farm_id, subject_type, subject_id, channel, period_type, period_start, period_end,"
                        + " sum_value, quality, is_current, device_ids"
                        + ") values (?::uuid, 'block', ?::uuid, 'gauge_rain_mm', 'day', ?, ?,"
                        + " 24.75, 'measured', true, array[]::uuid[])",
                FARM, BLOCK, dayStart, dayEnd);

        // Stamp again -> stamps 24.75 mm
        mvc.perform(post("/api/v1/farms/" + FARM + "/palm-harvest/entries/" + entryId + "/rain-delay")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", "palm-rain-present-" + entryId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\":\"" + at + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delayReason").value("rain_delayed"))
                .andExpect(jsonPath("$.delayRainfallMm").value(24.75));
    }
}
