package com.bumi.agropastura.simulator;

import org.yaml.snakeyaml.Yaml;

import com.bumi.agropastura.simulator.farm.DeviceType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

public final class ScenarioLoader {
    static final Set<String> DEVICE_TYPES = Set.of("WEATHER_STATION", "SOIL_PROBE", "FLOW_METER");
    /** event type -> required device type (null = any). */
    static final Map<String, String> EVENT_TYPES = Map.of(
            "heatwave", "WEATHER_STATION", "bias", "SOIL_PROBE", "clog", "FLOW_METER", "burst", "FLOW_METER",
            "silence", "", "battery_drain", "", "late", "");
    /** Events only the farm engine knows (any device type). */
    static final Set<String> FARM_EVENT_TYPES = Set.of("offline", "stuck", "spike", "drift", "escape");

    private ScenarioLoader() {
    }

    /** Loads from a file path if it exists, otherwise from the classpath ("classpath:" prefix optional). */
    public static ScenarioSpec load(String classpathOrFile) {
        String path = classpathOrFile.startsWith("classpath:") ? classpathOrFile.substring(10) : classpathOrFile;
        try {
            if (!classpathOrFile.startsWith("classpath:")) { // Path.of rejects "classpath:" (colon) on Windows
                Path file = Path.of(classpathOrFile);
                if (Files.isRegularFile(file)) return parse(Files.readString(file, StandardCharsets.UTF_8));
            }
            try (InputStream in = ScenarioLoader.class.getClassLoader().getResourceAsStream(path)) {
                if (in == null) throw new IllegalArgumentException("scenario not found: " + classpathOrFile);
                return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("invalid scenario path: " + classpathOrFile.replace('\0', '?'), e);
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot read scenario " + classpathOrFile, e);
        }
    }

    @SuppressWarnings("unchecked")
    static ScenarioSpec parse(String yaml) {
        Object root = new Yaml().load(yaml);
        if (!(root instanceof Map<?, ?> m)) throw new IllegalArgumentException("scenario must be a YAML mapping");
        Map<String, Object> map = (Map<String, Object>) m;
        String tz = str(map, "timezone", "Asia/Jakarta");
        try {
            ZoneId.of(tz);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("bad timezone " + tz);
        }
        String engine = str(map, "engine", "legacy");
        if (!engine.equals("legacy") && !engine.equals("farm")) throw new IllegalArgumentException("unknown engine " + engine);
        boolean farm = engine.equals("farm");
        List<ScenarioSpec.DeviceSpec> devices = new ArrayList<>();
        Set<String> serials = new HashSet<>();
        for (Object o : list(map, "devices")) {
            Map<String, Object> d = (Map<String, Object>) o;
            String type = str(d, "type", null);
            if (farm ? DeviceType.load(type).isEmpty() : !DEVICE_TYPES.contains(type)) {
                if (!farm && DeviceType.load(type).isPresent()) {
                    throw new IllegalArgumentException("device type " + type + " needs engine: farm");
                }
                throw new IllegalArgumentException("unknown device type " + type);
            }
            String serial = str(d, "serial", null);
            if (!serials.add(serial)) throw new IllegalArgumentException("duplicate device " + serial);
            Object p = d.get("params");
            devices.add(new ScenarioSpec.DeviceSpec(serial, str(d, "key", null), type,
                    p == null ? Map.of() : Map.copyOf((Map<String, Object>) p)));
        }
        List<ScenarioSpec.EventSpec> events = new ArrayList<>();
        for (Object o : list(map, "events")) {
            Map<String, Object> e = (Map<String, Object>) o;
            String type = str(e, "type", null);
            String need = EVENT_TYPES.get(type);
            if (FARM_EVENT_TYPES.contains(type)) {
                if (!farm) throw new IllegalArgumentException("event " + type + " needs engine: farm");
                need = "";
            }
            if (need == null) throw new IllegalArgumentException("unknown event type " + type);
            if (farm && !need.isEmpty()) throw new IllegalArgumentException("event " + type + " is not available with engine: farm");
            String dev = str(e, "device", null);
            ScenarioSpec.DeviceSpec ds = devices.stream().filter(x -> x.serial().equals(dev)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("event references unknown device " + dev));
            if (!need.isEmpty() && !need.equals(ds.type()))
                throw new IllegalArgumentException("event " + type + " needs a " + need + " device, got " + ds.type());
            if (type.equals("escape") && !ds.type().equals("ANIMAL_COLLAR"))
                throw new IllegalArgumentException("event escape needs an ANIMAL_COLLAR device, got " + ds.type());
            String from = str(e, "from", null), to = str(e, "to", null);
            try {
                if (!LocalDateTime.parse(from).isBefore(LocalDateTime.parse(to)))
                    throw new IllegalArgumentException("event window must have from < to");
            } catch (DateTimeException ex) {
                throw new IllegalArgumentException("bad event time: " + ex.getMessage());
            }
            Object mag = e.get("magnitude");
            events.add(new ScenarioSpec.EventSpec(type, dev, from, to, mag == null ? 1.0 : ((Number) mag).doubleValue()));
        }
        int days = ((Number) req(map, "days")).intValue();
        if (days < 1) throw new IllegalArgumentException("days must be >= 1");
        return new ScenarioSpec(str(map, "name", null), ((Number) req(map, "seed")).longValue(),
                startDate(req(map, "start")), days, tz, List.copyOf(devices), List.copyOf(events), farm);
    }

    /** SnakeYAML turns an unquoted date into a java.util.Date at 00:00 UTC. */
    private static LocalDate startDate(Object v) {
        if (v instanceof java.util.Date d) return d.toInstant().atZone(java.time.ZoneOffset.UTC).toLocalDate();
        return LocalDate.parse(v.toString());
    }

    private static Object req(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) throw new IllegalArgumentException("missing field " + k);
        return v;
    }

    private static String str(Map<String, Object> m, String k, String def) {
        Object v = m.get(k);
        if (v == null) {
            if (def == null) throw new IllegalArgumentException("missing field " + k);
            return def;
        }
        return v.toString();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? List.of() : (List<Object>) v;
    }
}
