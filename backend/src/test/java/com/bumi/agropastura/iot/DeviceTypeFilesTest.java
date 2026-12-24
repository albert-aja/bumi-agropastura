package com.bumi.agropastura.iot;

import com.bumi.agropastura.entity.DeviceType;
import com.bumi.agropastura.entity.DeviceTypeVersion;
import com.bumi.agropastura.mapper.DeviceTypeMapper;
import com.bumi.agropastura.mapper.DeviceTypeVersionMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** The simulator has no database, so its type files must be kept equal to device_type_versions. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class DeviceTypeFilesTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired DeviceTypeMapper types;
    @Autowired DeviceTypeVersionMapper versions;

    @Test
    void filesMatchDatabase() {
        for (DeviceType t : types.selectList(null)) {
            var file = com.bumi.agropastura.simulator.farm.DeviceType.load(t.getCode()).orElseThrow(
                    () -> new AssertionError("no type file for " + t.getCode()));
            DeviceTypeVersion v = versions.selectList(null).stream()
                    .filter(x -> x.getDeviceTypeId().equals(t.getId())).findFirst().orElseThrow();
            assertEquals(v.getSampleIntervalS(), file.intervalS(), t.getCode());
            Map<String, String> db = v.getChannels().stream().filter(c -> !"battery_v".equals(c.get("channel")))
                    .collect(Collectors.toMap(c -> (String) c.get("channel"), c -> c.get("unit") + " "
                            + ((Number) c.get("min")).doubleValue() + " " + ((Number) c.get("max")).doubleValue()));
            Map<String, String> yaml = file.channels().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                    e -> e.getValue().unit() + " " + e.getValue().min() + " " + e.getValue().max()));
            assertEquals(db, yaml, t.getCode());
        }
    }
}
