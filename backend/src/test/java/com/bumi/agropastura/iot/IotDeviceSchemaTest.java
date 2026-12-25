package com.bumi.agropastura.iot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DB-gated schema test for 023_iot_devices.sql. One expected failure per method (a failed statement aborts the tx). */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class IotDeviceSchemaTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    private UUID tank(String contents) {
        return jdbc.queryForObject("insert into tanks (farm_id, code, name, contents, capacity_l) values (?, ?, 't', ?, 1000) returning id",
                UUID.class, FARM, "T-" + UUID.randomUUID(), contents);
    }

    @Test
    void eighteenDeviceTypes() {
        assertEquals(18, jdbc.queryForObject("select count(*) from device_types", Integer.class));
    }

    @Test
    void tankHoldsWaterOrFuel() {
        assertNotNull(tank("water"));
        assertNotNull(tank("fuel"));
        assertThrows(DataAccessException.class, () -> tank("milk"));
    }

    @Test
    void warehouseIsAnAttachmentTarget() {
        UUID device = jdbc.queryForObject("""
                insert into devices (farm_id, device_type_version_id, serial, name, is_simulated, key_hash)
                select ?, id, ?, 't', true, 'h' from device_type_versions limit 1 returning id""",
                UUID.class, FARM, "T-" + UUID.randomUUID());
        assertEquals(1, jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'warehouse', ?, tstzrange(now(), null))""", FARM, device, UUID.randomUUID()));
    }

    @Test
    void tanksCannotBeDeleted() {
        UUID id = tank("water");
        assertThrows(DataAccessException.class, () -> jdbc.update("delete from tanks where id = ?", id));
    }

    @Test
    void coldRoomsCannotBeDeleted() {
        UUID id = jdbc.queryForObject("insert into cold_rooms (farm_id, code, name) values (?, ?, 'c') returning id",
                UUID.class, FARM, "C-" + UUID.randomUUID());
        assertThrows(DataAccessException.class, () -> jdbc.update("delete from cold_rooms where id = ?", id));
    }

    @Test
    void newTablesHaveRlsPolicies() {
        assertEquals(2, jdbc.queryForObject(
                "select count(distinct tablename) from pg_policies where tablename in ('tanks', 'cold_rooms')", Integer.class));
    }
}
