package com.bumi.agropastura.harvest;

import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HP Task 8: operators never see HARVEST_* alerts, runs, or ticket photos. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HarvestVisibilityTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final String BASE = "/api/v1/farms/" + FARM;

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SpatialQueryDao spatial;

    UUID harvestZoneAlert;
    UUID harvestFarmAlert;
    UUID harvestRun;
    UUID waterAlert;

    @BeforeEach
    void seed() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('crop_plantation', 'field_ops')", ORG);
        jdbc.update("insert into anomaly_alerts (id, farm_id, zone_id, dedup_key, code, severity, message,"
                + " first_seen_date, last_seen_date) values (?,?,?,?,?,?,?,?,?)",
                harvestZoneAlert = UUID.randomUUID(), FARM, ZONE, ZONE + ":HARVEST_OVERLOADED",
                "HARVEST_OVERLOADED", "WARNING", "over", java.sql.Date.valueOf("2026-04-01"),
                java.sql.Date.valueOf("2026-04-01"));
        harvestRun = jdbc.queryForObject("""
                insert into calculation_runs (farm_id, subject_type, subject_id, calc_date, module,
                                              calc_config_version_id, idempotency_key, status)
                select ?, 'truck_load', ?, '2026-04-01', 'harvest.trip', id, ?, 'completed'
                  from calc_config_versions where module = 'harvest.trip' and version = 1 and organization_id is null
                returning id""", UUID.class, FARM, UUID.randomUUID(), UUID.randomUUID().toString());
        jdbc.update("insert into anomaly_alerts (id, farm_id, zone_id, dedup_key, code, severity, message,"
                + " first_seen_date, last_seen_date, opened_by_run_id) values (?,?,?,?,?,?,?,?,?,?)",
                harvestFarmAlert = UUID.randomUUID(), FARM, null, UUID.randomUUID() + ":HARVEST_WEIGHT_GAP",
                "HARVEST_WEIGHT_GAP", "WARNING", "gap", java.sql.Date.valueOf("2026-04-01"),
                java.sql.Date.valueOf("2026-04-01"), harvestRun);
        jdbc.update("insert into anomaly_alerts (id, farm_id, zone_id, dedup_key, code, severity, message,"
                + " first_seen_date, last_seen_date) values (?,?,?,?,?,?,?,?,?)",
                waterAlert = UUID.randomUUID(), FARM, ZONE, ZONE + ":WATER_STRESS_TEST",
                "WATER_STRESS", "WARNING", "dry", java.sql.Date.valueOf("2026-04-01"),
                java.sql.Date.valueOf("2026-04-01"));
    }

    @Test
    void alertList_dependsOnRole() throws Exception {
        mvc.perform(get(BASE + "/alerts?includeResolved=true")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", not(hasItem(startsWith("HARVEST_")))))
                .andExpect(jsonPath("$[*].id", hasItem(waterAlert.toString())));

        mvc.perform(get(BASE + "/alerts?includeResolved=true")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItems(
                        harvestZoneAlert.toString(), harvestFarmAlert.toString(), waterAlert.toString())));
    }

    @Test
    void transitionsAndRunsOfHarvest_areForbiddenToOperator() throws Exception {
        mvc.perform(get(BASE + "/alerts/" + harvestZoneAlert + "/transitions")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get(BASE + "/alerts/" + waterAlert + "/transitions")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isOk());

        mvc.perform(get(BASE + "/calculations/runs/" + harvestRun)
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get(BASE + "/calculations/runs/" + harvestRun)
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk());
    }

    @Test
    void countsLeaveHarvestOut() throws Exception {
        assertTrue(spatial.queryDigitalTwinTimeline(FARM).stream()
                .noneMatch(e -> e.eventCode() != null && e.eventCode().startsWith("HARVEST_")));
        mvc.perform(get(BASE + "/zones").with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk());
    }

    @Test
    void ticketPhoto_operatorUploadsButOnlySupervisorReads() throws Exception {
        UUID mill = UUID.randomUUID();
        UUID load = UUID.randomUUID();
        UUID ticket = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?, ?, 'M-Vis', ?)", mill, FARM, SUPERVISOR);
        jdbc.update("insert into truck_loads (id, farm_id, root_id, plate, driver_name, loaded_at, recorded_by)"
                + " values (?, ?, ?, 'B 1', 'D', now(), ?)", load, FARM, load, OPERATOR);
        jdbc.update("insert into mill_tickets (id, farm_id, root_id, load_root_id, mill_id, ticket_no, gross_kg,"
                + " tare_kg, weighed_at, recorded_by) values (?, ?, ?, ?, ?, 'T-V', 8000, 3000, now(), ?)",
                ticket, FARM, ticket, load, mill, OPERATOR);

        byte[] bytes = com.bumi.agropastura.TestPhotos.jpeg();
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        String initJson = ("{\"clientId\":\"%s\",\"subjectType\":\"mill_ticket\",\"subjectId\":\"%s\","
                + "\"fileName\":\"ticket.jpg\",\"contentType\":\"image/jpeg\",\"byteSize\":%d,\"sha256\":\"%s\"}")
                .formatted(UUID.randomUUID(), ticket, bytes.length, sha);

        String resp = mvc.perform(post(BASE + "/attachments/init")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initJson))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String attId = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp).get("id").asText();

        mvc.perform(put(BASE + "/attachments/" + attId + "/chunks?offset=0")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString())))
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content(bytes))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/attachments/" + attId + "/complete")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isOk());

        mvc.perform(get(BASE + "/attachments/" + attId + "/content")
                        .with(jwt().jwt(j -> j.subject(OPERATOR.toString()))))
                .andExpect(status().isForbidden());

        mvc.perform(get(BASE + "/attachments/" + attId + "/content")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR.toString()))))
                .andExpect(status().isOk());
    }
}
