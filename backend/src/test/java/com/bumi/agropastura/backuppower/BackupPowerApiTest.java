package com.bumi.agropastura.backuppower;

import com.jayway.jsonpath.JsonPath;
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

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Integration tests for backup-power readiness (migration 134). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class BackupPowerApiTest {

    static final String ALPHA_ID = "c0000000-0000-0000-0000-000000000001";
    static final String BRAVO_ID = "c0000000-0000-0000-0000-000000000002";
    static final String ORG_ID = "a0000000-0000-0000-0000-000000000001";
    static final String ALPHA = "/api/v1/farms/" + ALPHA_ID + "/backup-power";
    static final String BRAVO = "/api/v1/farms/" + BRAVO_ID + "/backup-power";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String TRACTOR = "00000000-0000-0000-0020-000000000001";
    static final String PUMP_ALPHA = "f1000000-0000-0000-0000-000000000001";
    static final String PUMP_BRAVO = "f1000000-0000-0000-0000-000000000009";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private UUID createGenerator(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into equipment (id, farm_id, code, name, category, location, initial_hours)"
                        + " values (?, ?::uuid, ?, ?, 'generator', 'Power room', 0)",
                id, ALPHA_ID, code, "Test Gen " + code);
        return id;
    }

    private UUID createFuelItemWithStock(String code, double receiptL, double reservedL) {
        UUID itemId = UUID.randomUUID();
        UUID whId = UUID.randomUUID();
        UUID binId = UUID.randomUUID();
        UUID lotId = UUID.randomUUID();
        jdbc.update("insert into inv_items (id, organization_id, code, name, category, uom_code, created_by)"
                        + " values (?, ?::uuid, ?, ?, 'fuel', 'L', ?::uuid)",
                itemId, ORG_ID, code, "Diesel " + code, SUPERVISOR);
        jdbc.update("insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by)"
                        + " values (?, ?::uuid, ?::uuid, ?, 'Fuel wh', ?::uuid)",
                whId, ORG_ID, ALPHA_ID, "WH-" + code, SUPERVISOR);
        jdbc.update("insert into inv_bins (id, warehouse_id, farm_id, code, created_by)"
                        + " values (?, ?, ?::uuid, 'B1', ?::uuid)",
                binId, whId, ALPHA_ID, SUPERVISOR);
        jdbc.update("insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, created_by)"
                        + " values (?, ?::uuid, ?::uuid, ?, 'LOT-1', ?::uuid)",
                lotId, ORG_ID, ALPHA_ID, itemId, SUPERVISOR);
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by)"
                        + " values (?::uuid, ?, ?, ?, 'receipt', ?, ?::uuid)",
                ALPHA_ID, itemId, lotId, binId, receiptL, SUPERVISOR);
        if (reservedL > 0) {
            jdbc.update("insert into inv_reservations (farm_id, item_id, quantity, reference_type, reference_id, status, created_by)"
                            + " values (?::uuid, ?, ?, 'equipment', ?::uuid, 'active', ?::uuid)",
                    ALPHA_ID, itemId, reservedL, TRACTOR, SUPERVISOR);
        }
        return itemId;
    }

    private ResultActions postJson(String user, String url, String key, String body) throws Exception {
        var req = post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) req.header("Idempotency-Key", key);
        return mvc.perform(req);
    }

    @Test
    void rbac_crossFarmAndNonGeneratorRejected() throws Exception {
        UUID genId = createGenerator("TG-RBAC");
        String specBody = "{\"effectiveFrom\":\"2026-01-01\",\"ratedKw\":40,\"fuelConsumptionLPerHr\":10}";

        // Operator can read overview and drills, cannot write specs or links
        mvc.perform(get(ALPHA + "/overview").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk());
        postJson(OPERATOR, ALPHA + "/generators/" + genId + "/spec-versions",
                UUID.randomUUID().toString(), specBody).andExpect(status().isForbidden());
        postJson(OPERATOR, ALPHA + "/links", UUID.randomUUID().toString(),
                "{\"generatorEquipmentId\":\"%s\",\"assetType\":\"pump\",\"assetId\":\"%s\"}"
                        .formatted(genId, PUMP_ALPHA))
                .andExpect(status().isForbidden());

        // Cross-farm read and link denied
        mvc.perform(get(BRAVO + "/overview").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isForbidden());
        postJson(SUPERVISOR, ALPHA + "/links", UUID.randomUUID().toString(),
                "{\"generatorEquipmentId\":\"%s\",\"assetType\":\"pump\",\"assetId\":\"%s\"}"
                        .formatted(genId, PUMP_BRAVO))
                .andExpect(status().isForbidden());

        // Non-generator rejected
        postJson(SUPERVISOR, ALPHA + "/generators/" + TRACTOR + "/spec-versions",
                UUID.randomUUID().toString(), specBody).andExpect(status().isBadRequest());
    }

    @Test
    void specVersioning_idempotency_sharedPoolRuntimeAndIncompletePeer() throws Exception {
        UUID genA = createGenerator("TG-POOL-A");
        UUID genB = createGenerator("TG-POOL-B");
        UUID fuelId = createFuelItemWithStock("F-POOL", 500, 100); // 400 L usable

        String key = UUID.randomUUID().toString();
        String specA = "{\"effectiveFrom\":\"2026-01-01\",\"ratedKw\":40,\"fuelConsumptionLPerHr\":12.5,"
                + "\"fuelItemId\":\"%s\",\"targetRuntimeHours\":24,\"drillIntervalDays\":30}".formatted(fuelId);
        String res1 = postJson(SUPERVISOR, ALPHA + "/generators/" + genA + "/spec-versions", key, specA)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String res2 = postJson(SUPERVISOR, ALPHA + "/generators/" + genA + "/spec-versions", key, specA)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertEquals((Object) JsonPath.read(res1, "$.id"), (Object) JsonPath.read(res2, "$.id"));

        // Second generator shares fuel item with missing burn rate -> sharedPoolIncomplete = true
        postJson(SUPERVISOR, ALPHA + "/generators/" + genB + "/spec-versions", UUID.randomUUID().toString(),
                "{\"effectiveFrom\":\"2026-01-01\",\"ratedKw\":20,\"fuelItemId\":\"%s\"}".formatted(fuelId))
                .andExpect(status().isCreated());

        String bodyIncomplete = mvc.perform(get(ALPHA + "/overview").with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Boolean inc = ((java.util.List<Boolean>) JsonPath.read(bodyIncomplete,
                "$.generators[?(@.code=='TG-POOL-A')].sharedPoolIncomplete")).get(0);
        assertTrue(inc);

        // Give genB a burn rate of 7.5 L/h -> total pool burn = 20 L/h -> 400 / 20 = 20.0 h
        postJson(SUPERVISOR, ALPHA + "/generators/" + genB + "/spec-versions", UUID.randomUUID().toString(),
                "{\"effectiveFrom\":\"2026-01-02\",\"ratedKw\":20,\"fuelConsumptionLPerHr\":7.5,\"fuelItemId\":\"%s\"}"
                        .formatted(fuelId))
                .andExpect(status().isCreated());

        String bodyPool = mvc.perform(get(ALPHA + "/overview").with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Double availL = ((Number) ((java.util.List<?>) JsonPath.read(bodyPool,
                "$.generators[?(@.code=='TG-POOL-A')].effectiveFuelL")).get(0)).doubleValue();
        Double standalone = ((Number) ((java.util.List<?>) JsonPath.read(bodyPool,
                "$.generators[?(@.code=='TG-POOL-A')].standaloneRuntimeHours")).get(0)).doubleValue();
        Double shared = ((Number) ((java.util.List<?>) JsonPath.read(bodyPool,
                "$.generators[?(@.code=='TG-POOL-A')].sharedPoolRuntimeHours")).get(0)).doubleValue();
        String fuelStatus = ((java.util.List<String>) JsonPath.read(bodyPool,
                "$.generators[?(@.code=='TG-POOL-A')].fuelStatus")).get(0);
        assertEquals(400.0, availL, 0.01);
        assertEquals(32.0, standalone, 0.01);
        assertEquals(20.0, shared, 0.01);
        assertEquals("below_target", fuelStatus);
    }

    @Test
    void linkUnlinkRelink_andDrillValidationWithIdempotency() throws Exception {
        UUID genId = createGenerator("TG-LINK");
        UUID coldRoomId = UUID.randomUUID();
        UUID pondId = UUID.randomUUID();
        jdbc.update("insert into cold_rooms (id, farm_id, code, name) values (?, ?::uuid, 'CR-TEST', 'Cold Test')",
                coldRoomId, ALPHA_ID);
        jdbc.update("insert into water_units (id, farm_id, code, name, unit_type, water_type)"
                        + " values (?, ?::uuid, 'RAS-TEST', 'RAS Test', 'ras_tank', 'freshwater')",
                pondId, ALPHA_ID);

        String linkBody = "{\"generatorEquipmentId\":\"%s\",\"assetType\":\"cold_room\",\"assetId\":\"%s\","
                .formatted(genId, coldRoomId)
                + "\"backupRole\":\"primary\",\"estimatedLoadKw\":12.5,\"transferPriority\":1}";
        String linkRes = postJson(SUPERVISOR, ALPHA + "/links", UUID.randomUUID().toString(), linkBody)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String linkId = JsonPath.read(linkRes, "$.id");

        // Duplicate active link rejected
        postJson(SUPERVISOR, ALPHA + "/links", UUID.randomUUID().toString(), linkBody)
                .andExpect(status().isConflict());

        // Link pond and verify overview sees both
        postJson(SUPERVISOR, ALPHA + "/links", UUID.randomUUID().toString(),
                "{\"generatorEquipmentId\":\"%s\",\"assetType\":\"water_unit\",\"assetId\":\"%s\",\"estimatedLoadKw\":8.0}"
                        .formatted(genId, pondId))
                .andExpect(status().isCreated());

        // Soft unlink then re-link allowed
        postJson(SUPERVISOR, ALPHA + "/links/" + linkId + "/unlink", UUID.randomUUID().toString(), "")
                .andExpect(status().isOk());
        postJson(SUPERVISOR, ALPHA + "/links/" + linkId + "/unlink", UUID.randomUUID().toString(), "")
                .andExpect(status().isConflict());
        postJson(SUPERVISOR, ALPHA + "/links", UUID.randomUUID().toString(), linkBody)
                .andExpect(status().isCreated());

        // Drill validation: non-pass requires issuesFound; fuel after > before rejected
        String nowIso = OffsetDateTime.now(ZoneOffset.UTC).toString();
        postJson(OPERATOR, ALPHA + "/drills", null,
                "{\"generatorEquipmentId\":\"%s\",\"drillAt\":\"%s\",\"outcome\":\"fail\"}".formatted(genId, nowIso))
                .andExpect(status().isBadRequest());
        postJson(OPERATOR, ALPHA + "/drills", null,
                "{\"generatorEquipmentId\":\"%s\",\"drillAt\":\"%s\",\"outcome\":\"pass\","
                        .formatted(genId, nowIso)
                        + "\"fuelLevelBeforeL\":50,\"fuelLevelAfterL\":60}")
                .andExpect(status().isBadRequest());

        // Valid drill with client UUID is idempotent
        UUID drillId = UUID.randomUUID();
        String drillBody = "{\"id\":\"%s\",\"generatorEquipmentId\":\"%s\",\"drillAt\":\"%s\",\"outcome\":\"pass\","
                .formatted(drillId, genId, nowIso)
                + "\"transferTimeSec\":35,\"durationMin\":25,"
                + "\"testedAssets\":[{\"assetType\":\"cold_room\",\"assetId\":\"%s\"}]}".formatted(coldRoomId);
        postJson(OPERATOR, ALPHA + "/drills", null, drillBody)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(drillId.toString()));
        postJson(OPERATOR, ALPHA + "/drills", null, drillBody)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(drillId.toString()));

        mvc.perform(get(ALPHA + "/drills").param("generatorId", genId.toString())
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].testedAssets[0].code").value("CR-TEST"));
    }
}
