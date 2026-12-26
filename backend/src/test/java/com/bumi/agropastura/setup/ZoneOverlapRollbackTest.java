package com.bumi.agropastura.setup;

import org.junit.jupiter.api.AfterEach;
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

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** No @Transactional on the class so we verify real PostgreSQL rollback leaves zero orphan zones or idempotency keys. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class ZoneOverlapRollbackTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    private static final String POLY_A = "{\"type\":\"Polygon\",\"coordinates\":[[[115.0,-2.0],[115.001,-2.0],[115.001,-2.001],[115.0,-2.001],[115.0,-2.0]]]}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;

    UUID owner, orgId, farmId, soilVerId;

    @BeforeEach
    void setup() {
        owner = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", owner);
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT OvRollback') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, owner);
        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'OV-1', 'Ov Farm', 'Asia/Jakarta') returning id",
                UUID.class, orgId);
        soilVerId = jdbc.queryForObject(
                "select spv.id from soil_profile_versions spv join soil_profiles sp on sp.id = spv.soil_profile_id"
                        + " where sp.organization_id is null order by sp.code, spv.version desc limit 1", UUID.class);
    }

    @AfterEach
    void cleanup() {
        tx.executeWithoutResult(status -> {
            jdbc.execute("set local session_replication_role = replica");
            jdbc.update("delete from api_idempotency_keys where farm_id = ?", farmId);
            jdbc.update("delete from spatial_feature_versions where farm_id = ?", farmId);
            jdbc.update("delete from zones where farm_id = ?", farmId);
            jdbc.update("delete from spatial_layers where farm_id = ?", farmId);
            jdbc.update("delete from farms where id = ?", farmId);
            jdbc.update("delete from org_module_configs where organization_id = ?", orgId);
            jdbc.update("delete from organization_memberships where organization_id = ?", orgId);
            jdbc.update("delete from organizations where id = ?", orgId);
            jdbc.update("delete from auth.users where id = ?", owner);
        });
    }

    @Test
    void overlap_rollsBackZoneAndIdempotencyKey() throws Exception {
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .header("Idempotency-Key", "ov-ok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-A\",\"name\":\"A\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"boundary\":" + POLY_A + "}"))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .header("Idempotency-Key", "ov-fail")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-OV\",\"name\":\"Overlap\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"boundary\":" + POLY_A + "}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ZONE_OVERLAP"));

        assertEquals(1, jdbc.queryForObject("select count(*) from zones where farm_id = ?", Integer.class, farmId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from api_idempotency_keys where farm_id = ? and idempotency_key = 'ov-fail'",
                Integer.class, farmId));
    }
}
