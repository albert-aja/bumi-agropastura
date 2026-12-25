package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.iot.DeviceKeys;
import com.bumi.agropastura.simulator.ScenarioLoader;
import com.bumi.agropastura.simulator.ScenarioSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.HashSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class FullFarmTest {
    static ScenarioSpec spec() {
        return ScenarioLoader.load("sim/scenarios/full_farm.yaml");
    }

    @Test
    void scenarioLoadsWithEveryType() {
        var types = spec().devices().stream().map(ScenarioSpec.DeviceSpec::type).collect(Collectors.toSet());
        var expected = new HashSet<>(SensorsTest.ALL);
        expected.add("ANIMAL_COLLAR");   // the trackers need an area, so SensorsTest leaves them to MoverTest
        expected.add("TRACTOR_TRACKER");
        assertEquals(expected, types);
    }

    @Test
    void eggCountersSitOnPoultryAndScalesOnCattle() {
        assertEquals(java.util.List.of("SIM-EGG-P2"), serials("EGG_COUNTER"));
        assertEquals(java.util.List.of("SIM-AS-P1"), serials("ANIMAL_SCALE"));
    }

    private static java.util.List<String> serials(String type) {
        return spec().devices().stream().filter(d -> d.type().equals(type)).map(ScenarioSpec.DeviceSpec::serial).toList();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
    void scenarioMatchesSeed() throws Exception {
        try (Connection c = DriverManager.getConnection(System.getenv("BUMI_IT_DB_URL"),
                System.getenv("BUMI_IT_DB_USER"), System.getenv("BUMI_IT_DB_PASSWORD"))) {
            // the farm seed is opt-in in the scratch DB: apply it here and roll it back
            c.setAutoCommit(false);
            try (Statement s = c.createStatement()) {
                s.execute(Files.readString(Path.of("../supabase/seed/011_iot_devices_seed.sql")));
                s.execute(Files.readString(Path.of("../supabase/seed/012_gps_iot_devices_seed.sql")));
            }
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("select count(*) from "
                    + "spatial_feature_versions where subject_type = 'block' and is_current "
                    + "and subject_id = 'd0000000-0000-0000-0000-000000000011'")) {
                r.next();
                assertEquals(1, r.getInt(1), "the pasture paddock has no map shape");
            }
            try (PreparedStatement q = c.prepareStatement("""
                     select d.key_hash, t.code, (select count(*) from device_attachments a
                                                 where a.device_id = d.id and upper_inf(a.valid_during)) as open
                     from devices d join device_type_versions v on v.id = d.device_type_version_id
                     join device_types t on t.id = v.device_type_id where d.serial = ?""")) {
            for (ScenarioSpec.DeviceSpec d : spec().devices()) {
                q.setString(1, d.serial());
                try (ResultSet r = q.executeQuery()) {
                    assertTrue(r.next(), "not seeded: " + d.serial());
                    assertEquals(DeviceKeys.hash(d.key()), r.getString("key_hash"), d.serial());
                    assertEquals(d.type(), r.getString("code"), d.serial());
                    assertEquals(1, r.getInt("open"), d.serial());
                }
            }
            } finally {
                c.rollback();
            }
        }
    }
}
