package com.bumi.agropastura.simulator;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** SimulatorMain without a backend: batching, ordering, pacing, exit codes. */
class SimulatorMainTest {

    record Sent(String serial, String key, List<SimReading> batch) {}

    static class RecordingSink implements IngestSink {
        final List<Sent> sent = new ArrayList<>();
        final List<Object> events;
        final boolean rejectFirst;
        boolean duplicateAll;

        RecordingSink(List<Object> events, boolean rejectFirst) {
            this.events = events;
            this.rejectFirst = rejectFirst;
        }

        @Override
        public IngestResultDto send(String serial, String key, List<SimReading> batch) {
            sent.add(new Sent(serial, key, List.copyOf(batch)));
            events.add("send");
            List<Map<String, Object>> rejected = rejectFirst && sent.size() == 1
                    ? List.of(Map.of("index", 0, "reason", "null_value")) : List.of();
            return duplicateAll ? new IngestResultDto(0, batch.size(), rejected)
                    : new IngestResultDto(batch.size(), 0, rejected);
        }
    }

    static ScenarioSpec spec(int days) {
        ScenarioSpec s = ScenarioLoader.load("sim/scenarios/late_data.yaml");
        return new ScenarioSpec(s.name(), s.seed(), s.start(), days, s.timezone(), s.devices(), s.events());
    }

    @Test
    void fast_sendsEveryReadingOnce_inBatchesOfAtMost500PerDevice() {
        ScenarioSpec spec = spec(3);
        List<SimReading> all = Simulation.run(spec);
        RecordingSink sink = new RecordingSink(new ArrayList<>(), false);

        SimulatorMain.Summary sum = SimulatorMain.run(spec, all, sink, SimulatorMain.Mode.FAST, o -> {}, nullOut());

        Map<String, String> keys = new HashMap<>();
        spec.devices().forEach(d -> keys.put(d.serial(), d.key()));
        List<SimReading> sentAll = new ArrayList<>();
        for (Sent s : sink.sent) {
            assertTrue(s.batch().size() >= 1 && s.batch().size() <= 500);
            assertEquals(keys.get(s.serial()), s.key());
            assertTrue(s.batch().stream().allMatch(r -> r.deviceSerial().equals(s.serial())));
            sentAll.addAll(s.batch());
        }
        assertEquals(all.size(), sentAll.size());
        assertEquals(new HashSet<>(all), new HashSet<>(sentAll));
        assertEquals(sink.sent.size(), sum.batches());
        assertEquals(all.size(), sum.accepted());
        assertEquals(0, sum.rejected());
        // per device, readings go out in deliverAt order (late readings after on-time ones delivered earlier)
        Map<String, Instant> last = new HashMap<>();
        for (SimReading r : sentAll) {
            Instant prev = last.put(r.deviceSerial(), r.deliverAt());
            assertTrue(prev == null || !r.deliverAt().isBefore(prev), r.toString());
        }
    }

    @Test
    void realtime_waitsForEachDeliverAt_relativeToScenarioStart() {
        ScenarioSpec spec = spec(1);
        Instant start = spec.start().atStartOfDay(java.time.ZoneId.of(spec.timezone())).toInstant();
        List<SimReading> all = Simulation.run(spec).subList(0, 40);
        List<Object> events = new ArrayList<>();
        RecordingSink sink = new RecordingSink(events, false);

        SimulatorMain.run(spec, all, sink, SimulatorMain.Mode.REALTIME, events::add, nullOut());

        // every distinct deliverAt is awaited once, in order, before the readings due at it are sent
        List<Duration> waits = events.stream().filter(e -> e instanceof Duration).map(e -> (Duration) e).toList();
        List<Duration> expected = all.stream().map(r -> Duration.between(start, r.deliverAt())).distinct().toList();
        assertEquals(expected, waits);
        int sendIdx = 0;
        Duration current = null;
        for (Object e : events) {
            if (e instanceof Duration d) current = d;
            else {
                Sent s = sink.sent.get(sendIdx++);
                Duration due = current;
                assertTrue(s.batch().stream().allMatch(r -> Duration.between(start, r.deliverAt()).equals(due)));
            }
        }
        assertEquals(sink.sent.size(), sendIdx);
    }

    @Test
    void printsEachBatch_andExitCodeReflectsRejections() {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(buf, true, StandardCharsets.UTF_8);
        String[] args = {"--scenario=sim/scenarios/normal_week.yaml", "--mode=fast"};

        int ok = SimulatorMain.exec(args, url -> new RecordingSink(new ArrayList<>(), false), out);
        assertEquals(0, ok);
        String text = buf.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("rejected: []"), text);
        assertFalse(text.contains("reason"));

        int bad = SimulatorMain.exec(args, url -> new RecordingSink(new ArrayList<>(), true), nullOut());
        assertEquals(1, bad);
    }

    /** Duplicates mean the readings were already stored (e.g. a re-run without resetting the DB): warn, exit 3. */
    @Test
    void duplicates_printWarning_andExitThree() {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(buf, true, StandardCharsets.UTF_8);
        String[] args = {"--scenario=sim/scenarios/normal_week.yaml", "--mode=fast"};
        int code = SimulatorMain.exec(args, url -> {
            RecordingSink s = new RecordingSink(new ArrayList<>(), false);
            s.duplicateAll = true;
            return s;
        }, out);
        assertEquals(3, code);
        String text = buf.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("warning:"), text);
        assertTrue(text.contains("scratch-db.sh"), text);
    }

    @Test
    void exec_usesDefaultUrl_andParsesArgs() {
        List<String> urls = new ArrayList<>();
        SimulatorMain.exec(new String[]{"--scenario=sim/scenarios/normal_week.yaml"}, url -> {
            urls.add(url.toString());
            return new RecordingSink(new ArrayList<>(), false);
        }, nullOut());
        SimulatorMain.exec(new String[]{"--scenario=sim/scenarios/normal_week.yaml", "--ingest-url=http://h:1/x"}, url -> {
            urls.add(url.toString());
            return new RecordingSink(new ArrayList<>(), false);
        }, nullOut());
        assertEquals(List.of("http://localhost:8080/api/v1/ingest", "http://h:1/x"), urls);

        assertEquals(2, SimulatorMain.exec(new String[]{}, url -> null, nullOut()));                         // no scenario
        assertEquals(2, SimulatorMain.exec(new String[]{"--scenario=sim/scenarios/normal_week.yaml", "--mode=slow"},
                url -> null, nullOut()));
        assertEquals(2, SimulatorMain.exec(new String[]{"--scenario=sim/scenarios/normal_week.yaml", "--bogus=1"},
                url -> null, nullOut()));
    }

    @Test
    void replay_usesScenarioKeys_andRejectsUnknownSerial() throws Exception {
        Path csv = Path.of(getClass().getResource("/sim/replay_sample.csv").toURI());
        RecordingSink sink = new RecordingSink(new ArrayList<>(), false);
        int code = SimulatorMain.exec(new String[]{"--scenario=sim/scenarios/normal_week.yaml", "--replay=" + csv},
                url -> sink, nullOut());
        assertEquals(0, code);
        assertEquals(10, sink.sent.stream().mapToInt(s -> s.batch().size()).sum());
        assertTrue(sink.sent.stream().anyMatch(s -> s.serial().equals("SIM-WS-01") && s.key().equals("bk_dev_sim_ws_01")));

        ScenarioSpec onlyWs = ScenarioLoader.load("sim/scenarios/normal_week.yaml");
        onlyWs = new ScenarioSpec(onlyWs.name(), onlyWs.seed(), onlyWs.start(), onlyWs.days(), onlyWs.timezone(),
                onlyWs.devices().subList(0, 1), List.of());
        ScenarioSpec spec = onlyWs;
        List<SimReading> rows = CsvReplay.read(csv);
        assertThrows(IllegalArgumentException.class,
                () -> SimulatorMain.run(spec, rows, new RecordingSink(new ArrayList<>(), false), SimulatorMain.Mode.FAST));
    }

    static PrintStream nullOut() {
        return new PrintStream(java.io.OutputStream.nullOutputStream());
    }

    @Test
    void missingReplayFile_printsClearError_andExitsTwo() {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(buf, true, StandardCharsets.UTF_8);
        int code = SimulatorMain.exec(new String[]{"--scenario=sim/scenarios/normal_week.yaml",
                "--replay=no-such-dir/readings.csv"}, url -> null, out);
        assertEquals(2, code);
        String text = buf.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("error: cannot read") && text.contains("readings.csv"), text);
        assertFalse(text.contains("\tat "), text);
    }

    @Test
    void malformedScenarioPath_printsCleanError_andExitsTwo() {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(buf, true, StandardCharsets.UTF_8);
        String bad = "bad\u0000path.yaml";   // NUL is invalid in a path on every OS
        assertEquals(2, SimulatorMain.exec(new String[]{"--scenario=" + bad}, url -> null, out));
        String text = buf.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("error: invalid scenario path"), text);
    }

    @Test
    void liveOptions_areValidated() {
        for (String[] extra : new String[][]{{"--mode=live", "--backfill-days=-1"}, {"--mode=live", "--backfill-days=abc"},
                {"--mode=live", "--backfill-days=366"}, {"--mode=live", "--fault-rate=2"}, {"--backfill-days=1"}, {"--mode=live"}}) {
            String[] args = new String[extra.length + 1];
            args[0] = "--scenario=sim/scenarios/normal_week.yaml";
            System.arraycopy(extra, 0, args, 1, extra.length);
            int code = SimulatorMain.exec(args, url -> {
                throw new AssertionError("must not connect");
            }, nullOut());
            assertEquals(2, code, String.join(" ", args));
        }
    }

    @Test
    void escape_needsLiveModeAndACollar() {
        String farm = "--scenario=sim/scenarios/full_farm.yaml";
        for (String[] args : new String[][]{{"needs --mode=live", farm, "--escape=SIM-COL-01"},
                {"serial of a collar", farm, "--mode=live", "--escape=SIM-TRK-TR01"},
                {"serial of a collar", farm, "--mode=live", "--escape=NOPE"}}) {
            String why = args[0];
            args = java.util.Arrays.copyOfRange(args, 1, args.length);
            var bytes = new java.io.ByteArrayOutputStream();
            int code = SimulatorMain.exec(args, url -> {
                throw new AssertionError("must not connect");
            }, new java.io.PrintStream(bytes));
            assertEquals(2, code, String.join(" ", args));
            org.junit.jupiter.api.Assertions.assertTrue(bytes.toString().contains(why), bytes.toString());
        }
    }
}
