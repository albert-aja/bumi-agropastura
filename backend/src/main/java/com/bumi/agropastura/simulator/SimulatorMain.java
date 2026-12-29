package com.bumi.agropastura.simulator;

import com.bumi.agropastura.simulator.farm.FarmEngine;
import com.bumi.agropastura.simulator.farm.LiveRunner;

import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;

/**
 * Command-line simulator: plain Java, no Spring context (the backend's wiring needs a database; the simulator must
 * not). It only talks HTTP to {@code POST /api/v1/ingest} with each device's key, exactly like a real gateway, and
 * never commands any actuator.
 *
 * <pre>
 * mvn -q exec:java -Dexec.mainClass=com.bumi.agropastura.simulator.SimulatorMain \
 *     -Dexec.args="--scenario=sim/scenarios/normal_week.yaml [--ingest-url=http://localhost:8080/api/v1/ingest]
 *                  [--mode=fast|realtime|live] [--replay=readings.csv] [--backfill-days=N] [--fault-rate=0.05]"
 * </pre>
 * {@code --scenario} is a file path or a classpath resource; with {@code --replay} the readings come from the CSV
 * (see {@link CsvReplay}) and only the scenario's device keys are used. Exit code: 0 all accepted, 1 something was
 * rejected (including readings stored as missing), 2 usage error, unreadable input file or the endpoint failed, 3 some readings were
 * duplicates (already stored: scenarios share devices and dates, so re-running one without resetting the scratch DB
 * with {@code bash scripts/scratch-db.sh} sends keys that exist; a retry after a lost response also counts). 3 takes
 * precedence over 1.
 */
public final class SimulatorMain {
    static final int MAX_BATCH = 500;
    static final String DEFAULT_URL = "http://localhost:8080/api/v1/ingest";
    private static final Set<String> OPTIONS = Set.of("scenario", "ingest-url", "mode", "replay",
            "backfill-days", "fault-rate", "escape", "state-file");

    public enum Mode { FAST, REALTIME, LIVE }

    public record Summary(int batches, int accepted, int duplicates, int rejected) {}

    /** Waits until {@code sinceScenarioStart} has elapsed since the run began (realtime mode). */
    @FunctionalInterface
    interface Pacer {
        void awaitOffset(Duration sinceScenarioStart);
    }

    private SimulatorMain() {
    }

    public static void main(String[] args) {
        System.exit(exec(args, HttpIngestSink::new, System.out));
    }

    /** Parses args, runs, prints; returns the process exit code. */
    static int exec(String[] args, Function<URI, IngestSink> sinks, PrintStream out) {
        Map<String, String> opts = new HashMap<>();
        for (String a : args) {
            int eq = a.indexOf('=');
            String k = a.startsWith("--") && eq > 2 ? a.substring(2, eq) : null;
            if (k == null || !OPTIONS.contains(k)) return usage(out, "unknown argument " + a);
            opts.put(k, a.substring(eq + 1));
        }
        if (opts.get("scenario") == null || opts.get("scenario").isBlank()) return usage(out, "--scenario is required");
        Mode mode;
        try {
            mode = Mode.valueOf(opts.getOrDefault("mode", "fast").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return usage(out, "--mode must be fast, realtime or live");
        }
        if (mode != Mode.LIVE && (opts.containsKey("backfill-days") || opts.containsKey("fault-rate"))) {
            return usage(out, "--backfill-days and --fault-rate need --mode=live");
        }
        if (mode != Mode.LIVE && opts.containsKey("escape")) return usage(out, "--escape needs --mode=live");
        if (mode != Mode.LIVE && opts.containsKey("state-file")) return usage(out, "--state-file needs --mode=live");
        int backfill;
        double faultRate;
        try {
            backfill = Integer.parseInt(opts.getOrDefault("backfill-days", "0"));
            faultRate = Double.parseDouble(opts.getOrDefault("fault-rate", "0.05"));
        } catch (NumberFormatException e) {
            return usage(out, "--backfill-days and --fault-rate must be numbers");
        }
        if (backfill < 0 || backfill > 365) return usage(out, "--backfill-days must be 0..365");
        if (!(faultRate >= 0 && faultRate <= 1)) return usage(out, "--fault-rate must be 0..1");
        try {
            URI url = URI.create(opts.getOrDefault("ingest-url", DEFAULT_URL));
            ScenarioSpec spec = ScenarioLoader.load(opts.get("scenario"));
            if (mode == Mode.LIVE) {
                if (!spec.farm() || opts.containsKey("replay")) {
                    return usage(out, "--mode=live needs an engine: farm scenario and no --replay");
                }
                if (opts.containsKey("escape")) spec = withEscape(spec, opts.get("escape"), Instant.now());
                Path stateFile = opts.containsKey("state-file") && !opts.get("state-file").isBlank()
                        ? Path.of(opts.get("state-file")) : null;
                out.printf("live: %s, %d devices, backfill %d days, ingest %s%s (Ctrl+C to stop)%n", spec.name(),
                        spec.devices().size(), backfill, url,
                        stateFile != null ? ", state " + stateFile : "");
                LiveRunner live = new LiveRunner(FarmEngine.devices(spec, faultRate), FarmEngine.world(spec),
                        sinks.apply(url), Clock.systemUTC(), Thread::sleep, out, stateFile);
                live.run(backfill, () -> true);
                return live.alive() == 0 ? 2 : 0;
            }
            List<SimReading> readings = opts.containsKey("replay")
                    ? CsvReplay.read(Path.of(opts.get("replay"))) : Simulation.run(spec);
            out.printf("scenario %s: %d readings, %d devices, mode %s, ingest %s%n", spec.name(), readings.size(),
                    spec.devices().size(), mode.name().toLowerCase(Locale.ROOT), url);
            Summary s = run(spec, readings, sinks.apply(url), mode, realtimePacer(), out);
            out.printf("done: %d batches, accepted: %d, duplicates: %d, rejected: %d%n",
                    s.batches(), s.accepted(), s.duplicates(), s.rejected());
            if (s.duplicates() > 0) {
                out.printf("warning: %d readings were duplicates (already stored, not changed). Scenarios share devices"
                        + " and dates; reset the scratch DB with: bash scripts/scratch-db.sh%n", s.duplicates());
                return 3;
            }
            return s.rejected() > 0 ? 1 : 0;
        } catch (IllegalArgumentException e) {
            return usage(out, e.getMessage());
        } catch (IngestException e) {
            out.println("error: " + e.getMessage());
            return 2;
        } catch (UncheckedIOException e) {   // missing or unreadable --replay file
            out.println("error: " + e.getMessage() + " (" + e.getCause().getClass().getSimpleName() + ")");
            return 2;
        }
    }

    /** A demo switch: this cow walks out in 5 minutes (by then the alarm has seen it inside) and is back 20 later. */
    static ScenarioSpec withEscape(ScenarioSpec s, String serial, Instant now) {
        if (s.devices().stream().noneMatch(d -> d.serial().equals(serial) && d.type().equals("ANIMAL_COLLAR"))) {
            throw new IllegalArgumentException("--escape needs the serial of a collar in the scenario");
        }
        LocalDateTime from = LocalDateTime.ofInstant(now, ZoneId.of(s.timezone())).plusMinutes(5);
        List<ScenarioSpec.EventSpec> events = new ArrayList<>(s.events());
        events.add(new ScenarioSpec.EventSpec("escape", serial, from.toString(), from.plusMinutes(20).toString(), 1.0));
        return new ScenarioSpec(s.name(), s.seed(), s.start(), s.days(), s.timezone(), s.devices(), events, s.farm());
    }

    private static int usage(PrintStream out, String error) {
        out.println("error: " + error);
        out.println("usage: --scenario=<classpath or file> [--ingest-url=" + DEFAULT_URL + "] [--mode=fast|realtime|live]"
                + " [--escape=<collar serial>] [--state-file=<json>] [--replay=<csv>] [--backfill-days=0..365] [--fault-rate=0..1]");
        return 2;
    }

    /** Simulates the scenario and sends every reading. */
    public static Summary run(ScenarioSpec spec, IngestSink sink, Mode mode) {
        return run(spec, Simulation.run(spec), sink, mode);
    }

    /** Sends the given readings (simulated or replayed) with the scenario's device keys. */
    public static Summary run(ScenarioSpec spec, List<SimReading> readings, IngestSink sink, Mode mode) {
        return run(spec, readings, sink, mode, realtimePacer(), new PrintStream(System.out, true));
    }

    /**
     * Sends readings in {@code deliverAt} order (stable for equal instants), at most {@link #MAX_BATCH} per batch and
     * one device per batch. Fast: a device's batch goes out when full, the rest at the end. Realtime: waits for each
     * distinct {@code deliverAt} (relative to the scenario start) and then sends everything due at it.
     */
    static Summary run(ScenarioSpec spec, List<SimReading> readings, IngestSink sink, Mode mode, Pacer pacer,
                       PrintStream out) {
        Map<String, String> keys = new LinkedHashMap<>();
        for (ScenarioSpec.DeviceSpec d : spec.devices()) keys.put(d.serial(), d.key());
        for (SimReading r : readings) {
            if (!keys.containsKey(r.deviceSerial())) {
                throw new IllegalArgumentException("reading for device " + r.deviceSerial() + " not in scenario "
                        + spec.name() + " (no key)");
            }
        }
        Instant start = spec.start().atStartOfDay(ZoneId.of(spec.timezone())).toInstant();
        List<SimReading> sorted = new ArrayList<>(readings);
        sorted.sort(Comparator.comparing(SimReading::deliverAt));   // List.sort is stable

        Sender sender = new Sender(keys, sink, out);
        Instant due = null;
        for (SimReading r : sorted) {
            if (mode == Mode.REALTIME && !r.deliverAt().equals(due)) {
                sender.flushAll();
                due = r.deliverAt();
                pacer.awaitOffset(Duration.between(start, due));
            }
            sender.add(r);
        }
        sender.flushAll();
        return sender.summary();
    }

    private static Pacer realtimePacer() {
        long began = System.nanoTime();
        return offset -> {
            long waitNanos = offset.toNanos() - (System.nanoTime() - began);
            if (waitNanos <= 0) return;
            try {
                Thread.sleep(Duration.ofNanos(waitNanos));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IngestException("interrupted", e);
            }
        };
    }

    /** Per-device buffers; prints one line per batch. */
    private static final class Sender {
        private final Map<String, String> keys;
        private final IngestSink sink;
        private final PrintStream out;
        private final Map<String, List<SimReading>> buffers = new LinkedHashMap<>();
        private final Map<String, Integer> batchNo = new HashMap<>();
        private int batches, accepted, duplicates, rejected;

        Sender(Map<String, String> keys, IngestSink sink, PrintStream out) {
            this.keys = keys;
            this.sink = sink;
            this.out = out;
            keys.keySet().forEach(k -> buffers.put(k, new ArrayList<>()));
        }

        void add(SimReading r) {
            List<SimReading> buf = buffers.get(r.deviceSerial());
            buf.add(r);
            if (buf.size() == MAX_BATCH) flush(r.deviceSerial());
        }

        void flushAll() {
            for (String serial : buffers.keySet()) flush(serial);
        }

        private void flush(String serial) {
            List<SimReading> buf = buffers.get(serial);
            if (buf.isEmpty()) return;
            List<SimReading> batch = List.copyOf(buf);
            buf.clear();
            IngestResultDto res = sink.send(serial, keys.get(serial), batch);
            int n = batchNo.merge(serial, 1, Integer::sum);
            batches++;
            accepted += res.accepted();
            duplicates += res.duplicates();
            rejected += res.rejected().size();
            out.printf("%s batch %d (%d readings, deliverAt %s..%s): accepted: %d, duplicates: %d, rejected: %s%n",
                    serial, n, batch.size(), batch.get(0).deliverAt(), batch.get(batch.size() - 1).deliverAt(),
                    res.accepted(), res.duplicates(), res.rejected());
        }

        Summary summary() {
            return new Summary(batches, accepted, duplicates, rejected);
        }
    }
}
