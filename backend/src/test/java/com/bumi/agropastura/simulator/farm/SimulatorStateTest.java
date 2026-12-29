package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.IngestResultDto;
import com.bumi.agropastura.simulator.ScenarioSpec;
import com.bumi.agropastura.simulator.SimReading;
import com.bumi.agropastura.simulator.farm.sensors.ColdRoomSensor;
import com.bumi.agropastura.simulator.farm.sensors.PumpSensor;
import com.bumi.agropastura.simulator.farm.sensors.SoilSensor;
import com.bumi.agropastura.simulator.farm.sensors.TankSensor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SimulatorStateTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    private static final Instant T0 = Instant.parse("2026-12-24T00:00:00Z");

    @TempDir
    Path tempDir;

    @Test
    void missingAndCorruptStateFilesFallBackCleanly() throws Exception {
        List<String> logs = new ArrayList<>();
        assertThat(SimulatorState.load(tempDir.resolve("missing.json"), logs::add).devices()).isEmpty();
        assertThat(logs).isEmpty();

        Path corrupt = tempDir.resolve("corrupt.json");
        Files.writeString(corrupt, "{not-valid-json");
        assertThat(SimulatorState.load(corrupt, logs::add).devices()).isEmpty();
        assertThat(logs).anyMatch(l -> l.contains("corrupt"));

        Path badVersion = tempDir.resolve("bad-version.json");
        Files.writeString(badVersion, "{\"version\":999,\"devices\":{}}");
        assertThat(SimulatorState.load(badVersion, logs::add).devices()).isEmpty();
        assertThat(logs).anyMatch(l -> l.contains("unsupported version"));
    }

    @Test
    void persistsAndRestoresTankSoilColdRoomPumpAndRecipeStateAtomically() throws Exception {
        World world = new World(42L, ZONE, 0.2);

        TankSensor tank1 = new TankSensor(Map.of("level_pct", 65));
        tank1.sample(T0, world);
        tank1.sample(T0.plus(Duration.ofMinutes(30)), world);
        double tankLevel = tank1.sample(T0.plus(Duration.ofMinutes(60)), world).get("level_pct");

        SoilSensor soil1 = new SoilSensor(Map.of("m0", 110, "et_mm_day", 6, "fc", 150), 7L, ZONE);
        soil1.sample(T0, world);
        soil1.sample(T0.plus(Duration.ofMinutes(60)), world);

        ColdRoomSensor cold1 = new ColdRoomSensor(9L, ZONE);
        cold1.sample(T0, world);
        cold1.sample(T0.plus(Duration.ofMinutes(10)), world);

        PumpSensor pump1 = new PumpSensor(Map.of("rated_kw", 7.5), 11L);
        pump1.sample(T0, world);
        pump1.sample(T0.plus(Duration.ofMinutes(20)), world);

        DeviceType driftType = new DeviceType("DRIFT", 60,
                Map.of("ph", new DeviceType.Channel("pH", 0, 14, Map.of("base", 7.0, "drift_per_hour", -0.5))));
        RecipeSensor recipe1 = new RecipeSensor(driftType, 13L, ZONE);
        recipe1.sample(T0, world);
        recipe1.sample(T0.plus(Duration.ofHours(2)), world);

        Path stateFile = tempDir.resolve("nested/state.json");
        SimulatorState saved = new SimulatorState(SimulatorState.CURRENT_VERSION, T0.plus(Duration.ofHours(2)), Map.of(
                "TANK-1", new SimulatorState.DeviceState(3.95, T0.plus(Duration.ofMinutes(60)), null,
                        null, T0.plus(Duration.ofMinutes(65)), tank1.snapshotState()),
                "SOIL-1", new SimulatorState.DeviceState(4.01, T0.plus(Duration.ofMinutes(60)), null,
                        null, T0.plus(Duration.ofMinutes(65)), soil1.snapshotState()),
                "COLD-1", new SimulatorState.DeviceState(4.10, T0.plus(Duration.ofMinutes(10)), null,
                        null, T0.plus(Duration.ofMinutes(15)), cold1.snapshotState()),
                "PUMP-1", new SimulatorState.DeviceState(3.88, T0.plus(Duration.ofMinutes(20)), null,
                        null, T0.plus(Duration.ofMinutes(25)), pump1.snapshotState()),
                "RECIPE-1", new SimulatorState.DeviceState(3.90, T0.plus(Duration.ofHours(2)), null,
                        null, T0.plus(Duration.ofHours(2)).plusSeconds(60), recipe1.snapshotState()),
                "COL-1", new SimulatorState.DeviceState(4.05, T0.plus(Duration.ofMinutes(5)), null,
                        new SimulatorState.PositionState(-6.9134, 107.6075, 4.2, T0.plus(Duration.ofMinutes(5))),
                        T0.plus(Duration.ofMinutes(6)), Map.of())
        ));
        SimulatorState.save(stateFile, saved);

        // No leftover .tmp files
        try (var stream = Files.list(stateFile.getParent())) {
            assertThat(stream.map(p -> p.getFileName().toString()).toList()).containsExactly("state.json");
        }

        SimulatorState loaded = SimulatorState.load(stateFile, msg -> { throw new AssertionError(msg); });
        assertThat(loaded.devices()).containsKeys("TANK-1", "SOIL-1", "COLD-1", "PUMP-1", "RECIPE-1", "COL-1");

        TankSensor tank2 = new TankSensor(Map.of("level_pct", 10)); // cold default differs
        tank2.restoreState(loaded.devices().get("TANK-1").sensor());
        assertThat(tank2.snapshotState().get("level")).isEqualTo(tankLevel);

        SoilSensor soil2 = new SoilSensor(Map.of("m0", 10, "et_mm_day", 6, "fc", 150), 7L, ZONE);
        soil2.restoreState(loaded.devices().get("SOIL-1").sensor());
        assertThat(soil2.snapshotState().get("moisture")).isEqualTo(soil1.snapshotState().get("moisture"));

        ColdRoomSensor cold2 = new ColdRoomSensor(9L, ZONE);
        cold2.restoreState(loaded.devices().get("COLD-1").sensor());
        assertThat(cold2.snapshotState().get("temp")).isEqualTo(cold1.snapshotState().get("temp"));

        PumpSensor pump2 = new PumpSensor(Map.of("rated_kw", 7.5), 11L);
        pump2.restoreState(loaded.devices().get("PUMP-1").sensor());
        assertThat(pump2.snapshotState().get("motorTemp")).isEqualTo(pump1.snapshotState().get("motorTemp"));

        RecipeSensor recipe2 = new RecipeSensor(driftType, 13L, ZONE);
        recipe2.restoreState(loaded.devices().get("RECIPE-1").sensor());
        assertThat(recipe2.snapshotState().get("drifted")).isEqualTo(recipe1.snapshotState().get("drifted"));

        assertThat(loaded.devices().get("COL-1").lastPosition())
                .isEqualTo(new SimulatorState.PositionState(-6.9134, 107.6075, 4.2, T0.plus(Duration.ofMinutes(5))));
    }

    @Test
    void liveRunnerSavesAndRestoresBatteryAndNextSlotAcrossRestart() throws Exception {
        Path stateFile = tempDir.resolve("live-state.json");
        DeviceType type = new DeviceType("T", 60, Map.of("v", new DeviceType.Channel("u", 0, 100, Map.of())));
        List<SimReading> received = new ArrayList<>();
        Instant[] now = {T0};
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now[0]; }
        };

        VirtualDevice d1 = new VirtualDevice(
                new ScenarioSpec.DeviceSpec("DEV-1", "k1", "T", Map.of("battery_v0", 4.1, "drain_v_per_h", 0.5)),
                type, (ts, w) -> Map.of("v", 10.0), List.of(), ZONE, 0, 1L);
        LiveRunner r1 = new LiveRunner(List.of(d1), new World(1L, ZONE, 0),
                (s, k, batch) -> {
                    received.addAll(batch);
                    return new IngestResultDto(batch.size(), 0, List.of());
                },
                clock, d -> now[0] = now[0].plus(d), new java.io.PrintStream(new java.io.ByteArrayOutputStream()),
                stateFile);
        r1.run(0, () -> !now[0].isAfter(T0.plus(Duration.ofMinutes(5))));
        assertThat(Files.exists(stateFile)).isTrue();
        double batteryAfterRun1 = d1.snapshotState(null).batteryV();
        assertThat(batteryAfterRun1).isLessThan(4.1);

        // Restart with a brand new VirtualDevice starting from cold default 4.2V
        VirtualDevice d2 = new VirtualDevice(
                new ScenarioSpec.DeviceSpec("DEV-1", "k1", "T", Map.of("battery_v0", 4.2, "drain_v_per_h", 0.5)),
                type, (ts, w) -> Map.of("v", 10.0), List.of(), ZONE, 0, 1L);
        Instant resumeStart = T0.plus(Duration.ofMinutes(6));
        now[0] = resumeStart;
        LiveRunner r2 = new LiveRunner(List.of(d2), new World(1L, ZONE, 0),
                (s, k, batch) -> new IngestResultDto(batch.size(), 0, List.of()),
                clock, d -> now[0] = now[0].plus(d), new java.io.PrintStream(new java.io.ByteArrayOutputStream()),
                stateFile);
        r2.run(0, () -> now[0].equals(resumeStart));
        // Battery resumed from batteryAfterRun1 rather than resetting to cold 4.2V
        assertThat(d2.snapshotState(null).batteryV()).isLessThan(batteryAfterRun1 + 0.001);
    }
}

