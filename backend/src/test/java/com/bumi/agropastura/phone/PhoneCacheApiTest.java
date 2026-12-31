package com.bumi.agropastura.phone;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /farms/{farmId}/phone-cache: the phone's per-zone, per-herd and per-trip data in one answer. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class PhoneCacheApiTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private UUID org, farm1, farm2, zoneA, zoneB, owner, mapOnly, waterOnly, farm2Operator, outsider, herd1, herd2;
    private final LocalDate today = LocalDate.now(ZONE);

    @BeforeEach
    void fixtures() {
        org = UUID.randomUUID();
        UUID otherOrg = UUID.randomUUID();
        farm1 = UUID.randomUUID();
        farm2 = UUID.randomUUID();
        zoneA = UUID.randomUUID();
        zoneB = UUID.randomUUID();
        owner = UUID.randomUUID();
        mapOnly = UUID.randomUUID();
        waterOnly = UUID.randomUUID();
        farm2Operator = UUID.randomUUID();
        outsider = UUID.randomUUID();
        for (UUID u : new UUID[]{owner, mapOnly, waterOnly, farm2Operator, outsider}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')", org, otherOrg);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone) values"
                + " (?, ?, 'F1', 'Farm 1', 'Asia/Jakarta'), (?, ?, 'F2', 'Farm 2', 'Asia/Jakarta')", farm1, org, farm2, org);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", org, owner);
        for (UUID u : new UUID[]{mapOnly, waterOnly, farm2Operator}) {
            jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", org, u);
        }
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrg, outsider);
        String member = "insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array[?])";
        jdbc.update(member, farm1, mapOnly, "map");
        jdbc.update(member, farm1, waterOnly, "water");
        jdbc.update(member, farm2, farm2Operator, "all");
        module(true);

        UUID soil = UUID.randomUUID();
        UUID soilVersion = UUID.randomUUID();
        jdbc.update("insert into soil_profiles (id, code, name) values (?, ?, 'Test soil')", soil, "T-" + soil);
        jdbc.update("insert into soil_profile_versions (id, soil_profile_id, version, field_capacity_mm, wilting_point_mm,"
                + " max_daily_drainage_rate_mm, readily_available_fraction, runoff_factor)"
                + " values (?, ?, 1, 200, 80, 10, 0.5, 0.2)", soilVersion, soil);
        String zone = "insert into zones (id, farm_id, code, name, area_m2, soil_profile_version_id, is_active)"
                + " values (?, ?, ?, ?, 100, ?, ?)";
        jdbc.update(zone, zoneA, farm1, "A", "Block A", soilVersion, true);
        jdbc.update(zone, zoneB, farm1, "B", "Block B", soilVersion, true);
        jdbc.update(zone, UUID.randomUUID(), farm1, "C", "Retired", soilVersion, false);

        UUID pen = UUID.randomUUID();
        jdbc.update("insert into livestock_pens (id, farm_id, code, name) values (?, ?, 'P1', 'Pen 1')", pen, farm1);
        herd1 = herd("H1", pen);
        herd2 = herd("H2", pen);
    }

    private UUID herd(String code, UUID pen) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)"
                + " values (?, ?, ?, ?, 'cattle', ?, 10)", id, farm1, code, code, pen);
        return id;
    }

    private void module(boolean enabled) {
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'livestock', ?)"
                + " on conflict (organization_id, module_key) do update set enabled = excluded.enabled", org, enabled);
    }

    private void event(UUID herd, String type, LocalDate day, int hour, int minute) {
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, observed_at, recorded_by)"
                        + " values (gen_random_uuid(), ?, ?, ?, ?, ?)", farm1, herd, type,
                Timestamp.from(day.atTime(hour, minute).atZone(ZONE).toInstant()), owner);
    }

    private void snapshot(UUID zone, LocalDate day, boolean accepted) {
        UUID run = jdbc.queryForObject("insert into calculation_runs (farm_id, zone_id, calc_date, module,"
                + " calc_config_version_id, idempotency_key, status) select ?, ?, ?, 'water_balance', id, ?, ?"
                + " from calc_config_versions limit 1 returning id", UUID.class,
                farm1, zone, day, "pc-" + zone + day, accepted ? "completed" : "incomplete");
        jdbc.update("insert into water_balance_snapshots (run_id, farm_id, zone_id, snapshot_date, acceptance_status,"
                        + " is_latest_accepted, closing_mm, inputs, outputs, calculation_trace_json)"
                        + " values (?, ?, ?, ?, ?, ?, ?,"
                        + " '{\"soilMoistureMm\": 90, \"soilMoistureQuality\": \"measured\", \"rainfallMm\": 3}'::jsonb,"
                        + " '{\"recommendedIrrigationMm\": 8, \"recommendations\": [], \"drainageMm\": 1}'::jsonb,"
                        + " '[{\"step\": 1}]'::jsonb)",
                run, farm1, zone, day, accepted ? "accepted" : "incomplete", accepted, accepted ? 100 : null);
    }

    private void reading(UUID zone, int moisture) {
        jdbc.update("insert into field_readings (farm_id, zone_id, reading_date, rainfall_source, rainfall_quality,"
                + " temp_max_source, temp_max_quality, et0_source, et0_quality, soil_moisture_mm, soil_moisture_source,"
                + " soil_moisture_quality) values (?, ?, ?, 'manual', 'missing', 'manual', 'missing', 'manual', 'missing',"
                + " ?, 'manual', 'measured')", farm1, zone, today, moisture);
    }

    private ResultActions cache(UUID farm, UUID user) throws Exception {
        return mvc.perform(get("/api/v1/farms/" + farm + "/phone-cache").with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    @Test
    void returnsEveryActiveZoneOnceWithItsNewestAcceptedDay() throws Exception {
        LocalDate accepted = today.minusDays(10);
        snapshot(zoneA, accepted, true);
        for (int i = 1; i <= 6; i++) snapshot(zoneA, today.minusDays(i), false);
        reading(zoneA, 120);

        cache(farm1, owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value(today.toString()))
                .andExpect(jsonPath("$.water.length()").value(2))
                .andExpect(jsonPath("$.water[0].zoneId").value(zoneA.toString()))
                .andExpect(jsonPath("$.water[0].reading.soilMoistureMm").value(120.0))
                .andExpect(jsonPath("$.water[0].snapshot.snapshotDate").value(accepted.toString()))
                .andExpect(jsonPath("$.water[0].snapshot.latestAccepted").value(true))
                .andExpect(jsonPath("$.water[0].snapshot.inputs.soilMoistureMm").value(90))
                .andExpect(jsonPath("$.water[0].snapshot.inputs.rainfallMm").doesNotExist())
                .andExpect(jsonPath("$.water[0].snapshot.outputs.recommendedIrrigationMm").value(8))
                .andExpect(jsonPath("$.water[0].snapshot.outputs.drainageMm").doesNotExist())
                .andExpect(jsonPath("$.water[0].snapshot.trace").doesNotExist());
    }

    @Test
    void zoneWithoutDataIsNullNotZero() throws Exception {
        cache(farm1, owner)
                .andExpect(jsonPath("$.water[1].zoneId").value(zoneB.toString()))
                .andExpect(jsonPath("$.water[1].reading").value(nullValue()))
                .andExpect(jsonPath("$.water[1].snapshot").value(nullValue()));
    }

    @Test
    void fedHerdsUseTheFarmsOwnDay() throws Exception {
        event(herd1, "feeding", today, 0, 30);
        event(herd2, "feeding", today.minusDays(1), 23, 30);
        event(herd2, "weighing", today, 8, 0);

        cache(farm1, owner)
                .andExpect(jsonPath("$.fedHerdIds.length()").value(1))
                .andExpect(jsonPath("$.fedHerdIds[0]").value(herd1.toString()));
    }

    @Test
    void tripsCarryTheirDetail() throws Exception {
        UUID trip = UUID.randomUUID();
        String base = "/api/v1/farms/" + farm1 + "/livestock/trips";
        mvc.perform(post(base).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + trip + "\",\"purpose\":\"sale\",\"route\":\"within_regency\","
                                + "\"destName\":\"Market\",\"untagged\":[{\"groupId\":\"" + herd1 + "\",\"heads\":2}]}")
                        .with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().isCreated());
        mvc.perform(post(base + "/" + trip + "/papers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"type\":\"health_letter\"}")
                        .with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().is2xxSuccessful());

        JsonNode one = json.readTree(mvc.perform(get(base + "/" + trip).with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andReturn().getResponse().getContentAsString());
        JsonNode all = json.readTree(cache(farm1, owner)
                .andExpect(jsonPath("$.trips[0].papers.length()").value(1))
                .andReturn().getResponse().getContentAsString());
        assertEquals(one, all.get("trips").get(0));
    }

    @Test
    void partsOutsideScopeOrModuleAreNull() throws Exception {
        cache(farm1, waterOnly)
                .andExpect(jsonPath("$.water.length()").value(2))
                .andExpect(jsonPath("$.fedHerdIds").value(nullValue()))
                .andExpect(jsonPath("$.trips").value(nullValue()));
        cache(farm1, mapOnly)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.water").value(nullValue()))
                .andExpect(jsonPath("$.fedHerdIds").value(nullValue()))
                .andExpect(jsonPath("$.trips").value(nullValue()));
        module(false);
        cache(farm1, owner)
                .andExpect(jsonPath("$.water.length()").value(2))
                .andExpect(jsonPath("$.fedHerdIds").value(nullValue()))
                .andExpect(jsonPath("$.trips").value(nullValue()));
    }

    @Test
    void refusesAnotherFarmAndAnotherOrganization() throws Exception {
        cache(farm1, farm2Operator).andExpect(status().isForbidden());
        cache(farm1, outsider).andExpect(status().isForbidden());
    }
}
