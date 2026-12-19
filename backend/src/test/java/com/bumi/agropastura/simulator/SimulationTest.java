package com.bumi.agropastura.simulator;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class SimulationTest {
    static final List<String> NAMES = List.of("normal_week", "heatwave", "clogged_line", "pipe_burst",
            "battery_drain", "sensor_silent", "sensor_bias", "late_data");
    static final ZoneId JKT = ZoneId.of("Asia/Jakarta");

    static ScenarioSpec load(String n) {
        return ScenarioLoader.load("sim/scenarios/" + n + ".yaml");
    }

    static ScenarioSpec withoutEvents(ScenarioSpec s) {
        return new ScenarioSpec(s.name(), s.seed(), s.start(), s.days(), s.timezone(), s.devices(), List.of());
    }

    static Instant at(String local) {
        return LocalDateTime.parse(local).atZone(JKT).toInstant();
    }

    static List<SimReading> of(List<SimReading> all, String serial, String channel) {
        return all.stream().filter(r -> r.deviceSerial().equals(serial) && r.channel().equals(channel)).toList();
    }

    static double mean(List<SimReading> l) {
        return l.stream().mapToDouble(SimReading::value).average().orElseThrow();
    }

    @Test
    void sameSeed_sameOutput_differentSeed_differentOutput() {
        ScenarioSpec s = load("normal_week");
        assertEquals(Simulation.run(s), Simulation.run(s));
        ScenarioSpec other = new ScenarioSpec(s.name(), s.seed() + 1, s.start(), s.days(), s.timezone(), s.devices(), s.events());
        assertNotEquals(Simulation.run(s), Simulation.run(other));
    }

    @Test
    void allScenarioFilesLoad() {
        for (String n : NAMES) {
            ScenarioSpec s = load(n);
            assertEquals(n, s.name());
            assertFalse(Simulation.run(s).isEmpty(), n);
        }
    }

    @Test
    void loaderRejectsUnknownEventTypeAndDevice() {
        String base = "name: x\nseed: 1\nstart: 2026-03-01\ndays: 1\ndevices:\n  - {serial: A, key: k, type: SOIL_PROBE}\nevents:\n";
        assertThrows(IllegalArgumentException.class, () -> ScenarioLoader.parse(
                base + "  - {type: nope, device: A, from: \"2026-03-01T00:00\", to: \"2026-03-01T01:00\"}"));
        assertThrows(IllegalArgumentException.class, () -> ScenarioLoader.parse(
                base + "  - {type: silence, device: B, from: \"2026-03-01T00:00\", to: \"2026-03-01T01:00\"}"));
    }

    /** channel -> {unit, min, max} parsed from the seeded device types. */
    static Map<String, String[]> seededChannels() throws IOException {
        String sql = Files.readString(Path.of("../supabase/migrations/003_iot.sql"), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\\{\"channel\":\"(\\w+)\",\"unit\":\"([^\"]*)\",\"min\":(-?[\\d.]+),\"max\":(-?[\\d.]+)").matcher(sql);
        Map<String, String[]> out = new HashMap<>();
        while (m.find()) out.put(m.group(1), new String[]{m.group(2), m.group(3), m.group(4)});
        assertEquals(10, out.size(), "expected 10 distinct channels in seed");
        return out;
    }

    @Test
    void unitsMatchDeviceTypeSeeds() throws IOException {
        Map<String, String[]> ch = seededChannels();
        for (String n : NAMES) {
            for (SimReading r : Simulation.run(load(n))) {
                assertNotNull(ch.get(r.channel()), r.channel());
                assertEquals(ch.get(r.channel())[0], r.unit(), r.channel());
            }
        }
    }

    @Test
    void valuesAlwaysFinite_andInRange() throws IOException {
        Map<String, String[]> ch = seededChannels();
        for (String n : NAMES) {
            for (SimReading r : Simulation.run(load(n))) {
                assertNotNull(r.value());
                assertTrue(Double.isFinite(r.value()), n + " " + r);
                String[] c = ch.get(r.channel());
                assertTrue(r.value() >= Double.parseDouble(c[1]) && r.value() <= Double.parseDouble(c[2]), n + " " + r);
            }
        }
    }

    @Test
    void outputIsSortedByDeliverAtSerialChannelTs() {
        List<SimReading> l = Simulation.run(load("late_data"));
        Comparator<SimReading> c = Comparator.comparing(SimReading::deliverAt).thenComparing(SimReading::deviceSerial)
                .thenComparing(SimReading::channel).thenComparing(SimReading::ts);
        for (int i = 1; i < l.size(); i++) assertTrue(c.compare(l.get(i - 1), l.get(i)) <= 0);
    }

    @Test
    void clog_lowersFlowRaisesPressure_onlyInWindow() {
        ScenarioSpec s = load("clogged_line");
        ScenarioSpec.EventSpec e = s.events().get(0);
        Instant from = at(e.from()), to = at(e.to());
        List<SimReading> all = Simulation.run(s);
        List<SimReading> flow = of(all, e.device(), "flow_l_min").stream().filter(r -> r.value() > 0).toList();
        List<SimReading> press = of(all, e.device(), "pressure_kpa").stream().filter(r -> r.value() > 0).toList();
        double m = e.magnitude();
        List<SimReading> fIn = flow.stream().filter(r -> !r.ts().isBefore(from) && r.ts().isBefore(to)).toList();
        List<SimReading> fOut = flow.stream().filter(r -> r.ts().isBefore(from) || !r.ts().isBefore(to)).toList();
        assertFalse(fIn.isEmpty());
        assertEquals(100 * (1 - m), mean(fIn), 100 * (1 - m) * 0.03);
        assertEquals(100, mean(fOut), 3);
        double pIn = mean(press.stream().filter(r -> !r.ts().isBefore(from) && r.ts().isBefore(to)).toList());
        double pOut = mean(press.stream().filter(r -> r.ts().isBefore(from) || !r.ts().isBefore(to)).toList());
        assertEquals(250 * (1 + m), pIn, 250 * (1 + m) * 0.03);
        assertEquals(250, pOut, 7.5);
    }

    @Test
    void burst_raisesFlowLowersPressure() {
        ScenarioSpec s = load("pipe_burst");
        ScenarioSpec.EventSpec e = s.events().get(0);
        Instant from = at(e.from()), to = at(e.to());
        List<SimReading> all = Simulation.run(s);
        List<SimReading> fIn = of(all, e.device(), "flow_l_min").stream()
                .filter(r -> r.value() > 0 && !r.ts().isBefore(from) && r.ts().isBefore(to)).toList();
        List<SimReading> pIn = of(all, e.device(), "pressure_kpa").stream()
                .filter(r -> r.value() > 0 && !r.ts().isBefore(from) && r.ts().isBefore(to)).toList();
        assertEquals(100 * (1 + e.magnitude()), mean(fIn), 150 * 0.03);
        assertEquals(250 * (1 - e.magnitude()), mean(pIn), 125 * 0.03);
    }

    /**
     * seq is part of the ingest dedupe key (device, channel, ts, seq): it must depend only on the reading itself, so
     * that a silence window cannot shift later readings onto new keys and scenarios sharing devices and dates produce
     * identical keys for identical readings (re-runs are reported as duplicates, never stored twice).
     */
    @Test
    void seq_isIndexWithinSameChannelAndTs_notARunningCounter() {
        for (String n : NAMES) {
            List<SimReading> all = Simulation.run(load(n));
            Map<String, List<SimReading>> byKey = all.stream().collect(Collectors.groupingBy(
                    r -> r.deviceSerial() + "|" + r.channel() + "|" + r.ts(), LinkedHashMap::new, Collectors.toList()));
            for (List<SimReading> same : byKey.values()) {
                List<Integer> seqs = same.stream().map(SimReading::seq).sorted().toList();
                List<Integer> expected = new ArrayList<>();
                for (int i = 0; i < same.size(); i++) expected.add(i);
                assertEquals(expected, seqs, n + " " + same.get(0));
            }
        }
        // the same reading has the same key with and without an earlier silence window
        Map<String, Integer> silent = keys(Simulation.run(load("sensor_silent")));
        Map<String, Integer> normal = keys(Simulation.run(withoutEvents(load("sensor_silent"))));
        silent.forEach((k, seq) -> assertEquals(normal.get(k), seq, k));
    }

    private static Map<String, Integer> keys(List<SimReading> all) {
        Map<String, Integer> m = new HashMap<>();
        for (SimReading r : all) m.put(r.deviceSerial() + "|" + r.channel() + "|" + r.ts() + "|" + r.value(), r.seq());
        return m;
    }

    @Test
    void silence_emitsNothingInWindow() {
        ScenarioSpec s = load("sensor_silent");
        ScenarioSpec.EventSpec e = s.events().get(0);
        Instant from = at(e.from()), to = at(e.to());
        List<SimReading> all = Simulation.run(s);
        assertTrue(all.stream().filter(r -> r.deviceSerial().equals(e.device()))
                .noneMatch(r -> !r.ts().isBefore(from) && r.ts().isBefore(to)));
        assertTrue(all.stream().filter(r -> r.deviceSerial().equals(e.device())).anyMatch(r -> r.ts().isBefore(from)));
        assertTrue(all.stream().filter(r -> !r.deviceSerial().equals(e.device()))
                .anyMatch(r -> !r.ts().isBefore(from) && r.ts().isBefore(to)));
    }

    @Test
    void bias_offsetsSoilMoisture() {
        ScenarioSpec s = load("sensor_bias");
        ScenarioSpec.EventSpec e = s.events().get(0);
        Instant from = at(e.from()), to = at(e.to());
        Map<Instant, Double> base = of(Simulation.run(withoutEvents(s)), e.device(), "soil_moisture_mm").stream()
                .collect(Collectors.toMap(SimReading::ts, SimReading::value));
        double sum = 0;
        int n = 0;
        for (SimReading r : of(Simulation.run(s), e.device(), "soil_moisture_mm")) {
            if (!r.ts().isBefore(from) && r.ts().isBefore(to)) {
                sum += r.value() - base.get(r.ts());
                n++;
            }
        }
        assertEquals(e.magnitude(), sum / n, 0.5);
    }

    @Test
    void late_deliversWindowAtItsEnd() {
        ScenarioSpec s = load("late_data");
        ScenarioSpec.EventSpec e = s.events().get(0);
        Instant from = at(e.from()), to = at(e.to());
        int inWindow = 0;
        for (SimReading r : Simulation.run(s)) {
            if (r.deviceSerial().equals(e.device()) && !r.ts().isBefore(from) && r.ts().isBefore(to)) {
                assertEquals(to, r.deliverAt());
                inWindow++;
            } else {
                assertEquals(r.ts(), r.deliverAt());
            }
        }
        assertTrue(inWindow > 0);
    }

    @Test
    void heatwave_raisesDailyMax() {
        ScenarioSpec s = load("heatwave");
        ScenarioSpec.EventSpec e = s.events().get(0);
        Instant from = at(e.from()), to = at(e.to());
        Map<LocalDate, Double> hot = dailyMax(Simulation.run(s), e.device()), base = dailyMax(Simulation.run(withoutEvents(s)), e.device());
        LocalDate d = from.atZone(JKT).toLocalDate();
        assertTrue(to.atZone(JKT).toLocalDate().isAfter(d));
        assertEquals(e.magnitude(), hot.get(d) - base.get(d), 0.5);
        assertEquals(base.get(d.minusDays(1)), hot.get(d.minusDays(1)), 1e-9);
    }

    static Map<LocalDate, Double> dailyMax(List<SimReading> all, String serial) {
        return of(all, serial, "temp_c").stream().collect(Collectors.toMap(r -> r.ts().atZone(JKT).toLocalDate(),
                SimReading::value, Math::max));
    }

    @Test
    void weatherShapeAndBattery() {
        List<SimReading> all = Simulation.run(load("normal_week"));
        List<SimReading> t = of(all, "SIM-WS-01", "temp_c");
        SimReading min = t.stream().min(Comparator.comparingDouble(SimReading::value)).get();
        SimReading max = t.stream().max(Comparator.comparingDouble(SimReading::value)).get();
        assertEquals(6, min.ts().atZone(JKT).getHour(), 1);
        assertEquals(14, max.ts().atZone(JKT).getHour(), 1);
        assertEquals(7 * 24 * 12, of(all, "SIM-WS-01", "rh_pct").size(), "7 days at 5 min");
        assertEquals(7 * 24, of(all, "SIM-WS-01", "battery_v").size());
        assertEquals(4.2, of(all, "SIM-WS-01", "battery_v").get(0).value(), 1e-9);
    }

    static ScenarioSpec withRainP(ScenarioSpec s, double p) {
        List<ScenarioSpec.DeviceSpec> ds = s.devices().stream().map(d -> {
            if (!d.type().equals("WEATHER_STATION")) return d;
            Map<String, Object> m = new HashMap<>(d.params());
            m.put("rain_p", p);
            return new ScenarioSpec.DeviceSpec(d.serial(), d.key(), d.type(), m);
        }).toList();
        return new ScenarioSpec(s.name(), s.seed(), s.start(), s.days(), s.timezone(), ds, List.of());
    }

    @Test
    void soilMoistureRisesWithWeatherRain() {
        ScenarioSpec s = load("normal_week");
        List<SimReading> dry = Simulation.run(withRainP(s, 0)), wet = Simulation.run(withRainP(s, 1));
        assertEquals(0.0, of(dry, "SIM-WS-01", "rain_mm").stream().mapToDouble(SimReading::value).sum());
        assertTrue(of(wet, "SIM-WS-01", "rain_mm").stream().mapToDouble(SimReading::value).sum() > 0);
        List<SimReading> d = of(dry, "SIM-SP-CORN-01", "soil_moisture_mm"), w = of(wet, "SIM-SP-CORN-01", "soil_moisture_mm");
        double maxRise = 0;
        for (int i = 0; i < d.size(); i++) maxRise = Math.max(maxRise, w.get(i).value() - d.get(i).value());
        assertTrue(maxRise > 10, "rain should raise soil moisture, max rise " + maxRise);
        assertTrue(mean(w) > mean(d) + 5);
        assertTrue(d.get(d.size() - 1).value() < 120, "dry run loses water to ET");
    }

    @Test
    void batteryDrain_endsLowerThanUndrained_andStaysNonNegative() {
        ScenarioSpec s = load("battery_drain");
        String dev = s.events().get(0).device();
        List<SimReading> drained = of(Simulation.run(s), dev, "battery_v"), base = of(Simulation.run(withoutEvents(s)), dev, "battery_v");
        assertEquals(base.size(), drained.size());
        assertTrue(drained.get(drained.size() - 1).value() < base.get(base.size() - 1).value() - 1.0);
        assertTrue(drained.stream().allMatch(r -> r.value() >= 0));
        assertEquals(base.get(0).value(), drained.get(0).value(), 1e-9);
    }

    @Test
    void classpathPrefixLoads() {
        assertEquals("normal_week", ScenarioLoader.load("classpath:sim/scenarios/normal_week.yaml").name());
    }
}
