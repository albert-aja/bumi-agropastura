package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.*;
import org.junit.jupiter.api.Test;

import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class FarmEngineTest {

    static ScenarioSpec load(String yaml) throws Exception {
        Path f = Files.createTempFile("scenario", ".yaml");
        try {
            Files.writeString(f, yaml);
            return ScenarioLoader.load(f.toString());
        } finally {
            Files.delete(f);
        }
    }

    static String scenario(boolean farm, String type, String event) {
        return "name: t\nseed: 1\nstart: 2026-03-01\ndays: 1\n" + (farm ? "engine: farm\n" : "")
                + "devices:\n  - {serial: D1, key: k, type: " + type + "}\n"
                + (event == null ? "" : "events:\n  - {type: " + event
                + ", device: D1, from: \"2026-03-01T01:00\", to: \"2026-03-01T02:00\"}\n");
    }

    static String rejection(String yaml) {
        return assertThrows(IllegalArgumentException.class, () -> load(yaml)).getMessage();
    }

    @Test
    void farmScenarioProducesAllTypes() throws Exception {
        StringBuilder y = new StringBuilder("name: t\nseed: 1\nstart: 2026-03-01\ndays: 1\nengine: farm\ndevices:\n");
        for (String type : SensorsTest.ALL) y.append("  - {serial: D-").append(type).append(", key: k, type: ").append(type).append("}\n");
        ScenarioSpec s = load(y.toString());
        List<SimReading> readings = Simulation.run(s);
        Set<String> serials = readings.stream().map(SimReading::deviceSerial).collect(Collectors.toSet());
        assertEquals(16, serials.size());
        assertEquals(readings, Simulation.run(s));
    }

    @Test
    void newTypeWithoutFarmEngineRejected() {
        assertTrue(rejection(scenario(false, "TANK_LEVEL", null)).contains("engine: farm"));
    }

    @Test
    void unknownTypeRejected() {
        assertTrue(rejection(scenario(true, "TANK_LEVL", null)).contains("TANK_LEVL"));
    }

    @Test
    void newEventTypesNeedFarmEngine() throws Exception {
        assertTrue(rejection(scenario(false, "SOIL_PROBE", "stuck")).contains("engine: farm"));
        assertNotNull(load(scenario(true, "SOIL_PROBE", "stuck")));
    }

    @Test
    void legacyOnlyEventsRejectedOnFarmEngine() {
        assertTrue(rejection(scenario(true, "FLOW_METER", "clog")).contains("clog"));
    }

    @Test
    void unknownEngineRejected() {
        assertTrue(rejection("name: t\nseed: 1\nstart: 2026-03-01\ndays: 1\nengine: famr\ndevices: []\n").contains("famr"));
    }
}
