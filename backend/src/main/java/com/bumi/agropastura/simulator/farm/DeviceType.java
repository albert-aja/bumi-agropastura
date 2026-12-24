package com.bumi.agropastura.simulator.farm;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** One device type as the simulator knows it ({@code sim/types/<CODE>.yaml}); battery_v is implicit. */
public record DeviceType(String code, int intervalS, Map<String, Channel> channels) {

    public record Channel(String unit, double min, double max, Map<String, Object> recipe) {
        public double clamp(double v) {
            return Math.min(max, Math.max(min, v));
        }
    }

    @SuppressWarnings("unchecked")
    public static Optional<DeviceType> load(String code) {
        if (code == null || !code.matches("[A-Z_]+")) return Optional.empty();   // never a path
        try (InputStream in = DeviceType.class.getClassLoader().getResourceAsStream("sim/types/" + code + ".yaml")) {
            if (in == null) return Optional.empty();
            Map<String, Object> root = new Yaml().load(new InputStreamReader(in, StandardCharsets.UTF_8));
            Map<String, Channel> channels = new LinkedHashMap<>();
            ((Map<String, Map<String, Object>>) root.get("channels")).forEach((name, c) -> channels.put(name,
                    new Channel((String) c.get("unit"), ((Number) c.get("min")).doubleValue(),
                            ((Number) c.get("max")).doubleValue(), c)));
            return Optional.of(new DeviceType(code, ((Number) root.get("interval_s")).intValue(), channels));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
