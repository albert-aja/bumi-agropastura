package com.bumi.agropastura.mqtt;

import com.bumi.agropastura.simulator.IngestException;
import com.bumi.agropastura.simulator.IngestResultDto;
import com.bumi.agropastura.simulator.IngestSink;
import com.bumi.agropastura.simulator.SimPosition;
import com.bumi.agropastura.simulator.SimReading;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns one MQTT message on {@code bumi/<serial>/readings}, {@code bumi/<serial>/positions},
 * {@code bumi/v1/<serial>/readings}, or {@code bumi/v1/<serial>/positions} into one ingest call.
 * Strictly telemetry/position-only: never publishes downward actuator commands.
 * Knows nothing about MQTT itself.
 */
public class MqttBridge {
    public static final String TOPIC_FILTER = "bumi/+/readings";
    public static final String POSITIONS_TOPIC_FILTER = "bumi/+/positions";
    public static final String V1_READINGS_TOPIC_FILTER = "bumi/v1/+/readings";
    public static final String V1_POSITIONS_TOPIC_FILTER = "bumi/v1/+/positions";
    public static final List<String> TOPIC_FILTERS = List.of(
            TOPIC_FILTER, POSITIONS_TOPIC_FILTER, V1_READINGS_TOPIC_FILTER, V1_POSITIONS_TOPIC_FILTER);

    public static final int DEFAULT_MAX_RETRIES = 8;

    private static final Pattern TOPIC = Pattern.compile("bumi/(?:v1/)?([^/]+)/(readings|positions)");
    private static final Duration MAX_WAIT = Duration.ofSeconds(60);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> ALLOWED_SOURCES = Set.of("iot_sensor", "simulated");

    /** How the bridge waits between retries; a test replaces it. */
    public interface Sleeper {
        void sleep(Duration wait) throws InterruptedException;
    }

    /** Per-device and global counters for structured observability. */
    public record DeviceMetrics(long accepted, long dropped, long retried, long failures) {}

    private static final class MutableCounters {
        final LongAdder accepted = new LongAdder();
        final LongAdder dropped = new LongAdder();
        final LongAdder retried = new LongAdder();
        final LongAdder failures = new LongAdder();

        DeviceMetrics snapshot() {
            return new DeviceMetrics(accepted.sum(), dropped.sum(), retried.sum(), failures.sum());
        }
    }

    private final Map<String, String> keys;
    private final IngestSink sink;
    private final Sleeper sleeper;
    private final Consumer<String> log;
    private final int maxRetries;
    private final MutableCounters global = new MutableCounters();
    private final ConcurrentHashMap<String, MutableCounters> perDevice = new ConcurrentHashMap<>();

    public MqttBridge(Map<String, String> keys, IngestSink sink, Sleeper sleeper, Consumer<String> log) {
        this(keys, sink, sleeper, log, DEFAULT_MAX_RETRIES);
    }

    public MqttBridge(Map<String, String> keys, IngestSink sink, Sleeper sleeper, Consumer<String> log, int maxRetries) {
        this.keys = Map.copyOf(keys);
        this.sink = sink;
        this.sleeper = sleeper;
        this.log = log;
        this.maxRetries = Math.max(0, maxRetries);
    }

    public DeviceMetrics metrics() {
        return global.snapshot();
    }

    public DeviceMetrics metricsFor(String serial) {
        MutableCounters c = perDevice.get(serial);
        return c == null ? new DeviceMetrics(0, 0, 0, 0) : c.snapshot();
    }

    /**
     * Returns when the message is finished with: stored by the server, dropped because it is invalid/unauthorized,
     * or exhausted bounded retries. Per-message and per-device errors are isolated so one bad device or payload
     * never throws out of the bridge loop or starves other devices.
     */
    public void handle(String topic, byte[] payload) throws InterruptedException {
        if (topic == null) {
            recordDrop(null, "null", "null topic");
            return;
        }
        Matcher m = TOPIC.matcher(topic);
        if (!m.matches()) {
            recordDrop(null, topic, "not a readings or positions topic");
            return;
        }
        String serial = m.group(1);
        String kind = m.group(2);
        String key = keys.get(serial);
        if (key == null || key.isBlank()) {
            recordDrop(serial, topic, "no key for device " + serial);
            return;
        }
        if (payload == null || payload.length == 0) {
            recordDrop(serial, topic, "empty payload");
            return;
        }

        List<SimReading> batch;
        try {
            batch = "positions".equals(kind) ? parsePositions(serial, payload) : parseReadings(serial, payload);
        } catch (IOException | IllegalArgumentException | DateTimeParseException e) {
            recordDrop(serial, topic, "bad payload: " + e.getMessage());
            return;
        }

        sendWithRetry(serial, topic, key, batch);
    }

    private void sendWithRetry(String serial, String topic, String key, List<SimReading> batch)
            throws InterruptedException {
        Duration wait = Duration.ofSeconds(1);
        for (int attempt = 0; ; attempt++) {
            try {
                IngestResultDto res = sink.send(serial, key, batch);
                global.accepted.add(res.accepted());
                counters(serial).accepted.add(res.accepted());
                if (!res.rejected().isEmpty()) {
                    global.dropped.add(res.rejected().size());
                    counters(serial).dropped.add(res.rejected().size());
                    log.accept(serial + " rejected on " + topic + ": " + res.rejected());
                }
                return;
            } catch (IngestException e) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                global.failures.increment();
                counters(serial).failures.increment();
                if (!retryable(e.status())) {
                    recordDrop(serial, topic, e.getMessage());
                    return;
                }
                if (attempt >= maxRetries) {
                    recordDrop(serial, topic, "max retries (" + maxRetries + ") exhausted: " + e.getMessage());
                    return;
                }
                global.retried.increment();
                counters(serial).retried.increment();
                log.accept(serial + " retrying (" + (attempt + 1) + "/" + maxRetries + ") in "
                        + wait.toSeconds() + "s: " + e.getMessage());
                sleeper.sleep(wait);
                wait = min(wait.multipliedBy(2), MAX_WAIT);
            } catch (RuntimeException e) {
                global.failures.increment();
                counters(serial).failures.increment();
                recordDrop(serial, topic, "unexpected error: " + e.getMessage());
                return;
            }
        }
    }

    private MutableCounters counters(String serial) {
        return perDevice.computeIfAbsent(serial, k -> new MutableCounters());
    }

    private void recordDrop(String serial, String topic, String reason) {
        global.dropped.increment();
        if (serial != null) counters(serial).dropped.increment();
        log.accept("dropped " + topic + (serial != null ? " [device=" + serial + "]" : "") + ": " + reason);
    }

    private static boolean retryable(int status) {   // 0 = the server was not reached
        return status == 0 || status >= 500 || status == 408 || status == 429;
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) < 0 ? a : b;
    }

    private static List<SimReading> parseReadings(String serial, byte[] payload) throws IOException {
        JsonNode root = JSON.readTree(payload);
        if (root == null || !root.isObject()) throw new IllegalArgumentException("payload must be a JSON object");
        validateSource(root);
        JsonNode list = root.path("readings");
        if (!list.isArray() || list.isEmpty()) throw new IllegalArgumentException("no readings");
        List<SimReading> batch = new ArrayList<>(list.size());
        for (JsonNode r : list) {
            if (!r.isObject()) throw new IllegalArgumentException("a reading is not an object");
            validateSource(r);
            JsonNode value = r.path("value");
            if (!value.isMissingNode() && !value.isNull()
                    && !(value.isNumber() && Double.isFinite(value.doubleValue()))) {
                throw new IllegalArgumentException("value is not a number");
            }
            String ts = r.path("ts").asText(null);
            batch.add(new SimReading(
                    r.hasNonNull("deviceSerial") ? r.get("deviceSerial").asText() : serial,
                    r.hasNonNull("channel") ? r.get("channel").asText() : null,
                    ts == null || r.get("ts").isNull() ? null : Instant.parse(ts),
                    value.isNumber() ? value.doubleValue() : null,
                    r.hasNonNull("unit") ? r.get("unit").asText() : null,
                    r.path("seq").asInt(0),
                    null));
        }
        return batch;
    }

    private static List<SimReading> parsePositions(String serial, byte[] payload) throws IOException {
        JsonNode root = JSON.readTree(payload);
        if (root == null || !root.isObject()) throw new IllegalArgumentException("payload must be a JSON object");
        validateSource(root);
        JsonNode list = root.path("positions");
        if (!list.isArray() || list.isEmpty()) throw new IllegalArgumentException("no positions");
        List<SimReading> batch = new ArrayList<>(list.size());
        for (JsonNode p : list) {
            if (!p.isObject()) throw new IllegalArgumentException("a position is not an object");
            validateSource(p);
            double lat = requiredFinite(p, "lat");
            double lon = requiredFinite(p, "lon");
            if (Math.abs(lat) > 90) throw new IllegalArgumentException("lat out of range: " + lat);
            if (Math.abs(lon) > 180) throw new IllegalArgumentException("lon out of range: " + lon);
            Double accuracyM = optionalFinite(p, "accuracyM");
            if (accuracyM != null && accuracyM < 0) {
                throw new IllegalArgumentException("accuracyM must be >= 0: " + accuracyM);
            }
            String ts = p.path("ts").asText(null);
            if (ts == null || ts.isBlank() || p.get("ts").isNull()) {
                throw new IllegalArgumentException("missing timestamp");
            }
            Instant parsedTs = Instant.parse(ts);
            String fixSerial = p.hasNonNull("deviceSerial") ? p.get("deviceSerial").asText() : serial;
            batch.add(new SimReading(fixSerial, "position", parsedTs, null, null, 0, null,
                    new SimPosition(lat, lon, accuracyM)));
        }
        return batch;
    }

    private static void validateSource(JsonNode node) {
        if (node.hasNonNull("source")) {
            String src = node.get("source").asText();
            if (!ALLOWED_SOURCES.contains(src)) {
                throw new IllegalArgumentException("invalid source: " + src);
            }
        }
    }

    private static double requiredFinite(JsonNode node, String field) {
        JsonNode v = node.path(field);
        if (!v.isNumber() || !Double.isFinite(v.doubleValue())) {
            throw new IllegalArgumentException(field + " must be a finite number");
        }
        return v.doubleValue();
    }

    private static Double optionalFinite(JsonNode node, String field) {
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull()) return null;
        if (!v.isNumber() || !Double.isFinite(v.doubleValue())) {
            throw new IllegalArgumentException(field + " must be a finite number");
        }
        return v.doubleValue();
    }
}
