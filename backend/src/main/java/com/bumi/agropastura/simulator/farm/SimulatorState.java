package com.bumi.agropastura.simulator.farm;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Opt-in JSON snapshot of simulator physics state (tank levels, soil moisture, battery voltage,
 * motor/cold-room temperatures, recipe drift, and last collar/tracker positions).
 * Uses atomic temp-file writes so a crash never leaves a half-written state file.
 */
public record SimulatorState(int version, Instant savedAt, Map<String, DeviceState> devices) {
    public static final int CURRENT_VERSION = 1;

    private static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(SerializationFeature.INDENT_OUTPUT);

    public record PositionState(double lat, double lon, Double accuracyM, Instant ts) {}

    public record DeviceState(Double batteryV,
                              Instant lastTs,
                              Instant emptySince,
                              PositionState lastPosition,
                              Instant nextSlot,
                              Map<String, Object> sensor) {
        public DeviceState {
            sensor = sensor == null ? Map.of() : Map.copyOf(sensor);
        }
    }

    public SimulatorState {
        devices = devices == null ? Map.of() : Map.copyOf(devices);
    }

    public static SimulatorState empty() {
        return new SimulatorState(CURRENT_VERSION, null, Map.of());
    }

    /** Loads state from disk; returns {@link #empty()} if the file is missing or corrupt. */
    public static SimulatorState load(Path file, Consumer<String> log) {
        if (file == null || !Files.exists(file)) {
            return empty();
        }
        try {
            SimulatorState state = JSON.readValue(file.toFile(), SimulatorState.class);
            if (state == null || state.version() != CURRENT_VERSION) {
                log.accept("ignoring simulator state " + file + ": unsupported version "
                        + (state == null ? "null" : state.version()));
                return empty();
            }
            return new SimulatorState(state.version(), state.savedAt(),
                    state.devices() == null ? Map.of() : new LinkedHashMap<>(state.devices()));
        } catch (IOException | RuntimeException e) {
            log.accept("ignoring corrupt simulator state " + file + ": " + e.getMessage());
            return empty();
        }
    }

    /** Writes state atomically via a temp file in the same directory. */
    public static void save(Path file, SimulatorState state) throws IOException {
        if (file == null) return;
        Path absolute = file.toAbsolutePath();
        Path parent = absolute.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path tmp = Files.createTempFile(parent, absolute.getFileName().toString() + ".", ".tmp");
        try {
            JSON.writeValue(tmp.toFile(), state);
            try {
                Files.move(tmp, absolute, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
                // best effort cleanup
            }
            throw e;
        }
    }

    static Double asDouble(Object value) {
        return value instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
    }

    static Instant asInstant(Object value) {
        if (value instanceof Instant i) return i;
        if (value instanceof String s && !s.isBlank()) return Instant.parse(s);
        return null;
    }
}

