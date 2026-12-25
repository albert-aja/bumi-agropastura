package com.bumi.agropastura.mqtt;

import com.bumi.agropastura.simulator.IngestException;
import com.bumi.agropastura.simulator.IngestResultDto;
import com.bumi.agropastura.simulator.IngestSink;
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
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns one MQTT message on {@code bumi/<serial>/readings} into one ingest call. Knows nothing about MQTT itself. */
public class MqttBridge {
    public static final String TOPIC_FILTER = "bumi/+/readings";
    private static final Pattern TOPIC = Pattern.compile("bumi/([^/]+)/readings");
    private static final Duration MAX_WAIT = Duration.ofSeconds(60);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** How the bridge waits between retries; a test replaces it. */
    public interface Sleeper {
        void sleep(Duration wait) throws InterruptedException;
    }

    private final Map<String, String> keys;
    private final IngestSink sink;
    private final Sleeper sleeper;
    private final Consumer<String> log;

    public MqttBridge(Map<String, String> keys, IngestSink sink, Sleeper sleeper, Consumer<String> log) {
        this.keys = Map.copyOf(keys);
        this.sink = sink;
        this.sleeper = sleeper;
        this.log = log;
    }

    /**
     * Returns when the message is finished with: stored by the server, or dropped because it never can be. While the
     * server is unreachable it keeps retrying, so the caller must not acknowledge the message before this returns.
     */
    public void handle(String topic, byte[] payload) throws InterruptedException {
        Matcher m = TOPIC.matcher(topic);
        if (!m.matches()) {
            log.accept("dropped " + topic + ": not a readings topic");
            return;
        }
        String serial = m.group(1);
        String key = keys.get(serial);
        if (key == null) {
            log.accept("dropped " + topic + ": no key for device " + serial);
            return;
        }
        List<SimReading> batch;
        try {
            batch = parse(serial, payload);
        } catch (IOException | IllegalArgumentException | DateTimeParseException e) {
            log.accept("dropped " + topic + ": bad payload: " + e.getMessage());
            return;
        }
        for (Duration wait = Duration.ofSeconds(1); ; wait = min(wait.multipliedBy(2), MAX_WAIT)) {
            try {
                IngestResultDto res = sink.send(serial, key, batch);
                if (!res.rejected().isEmpty()) log.accept(serial + " rejected: " + res.rejected());
                return;
            } catch (IngestException e) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                if (!retryable(e.status())) {
                    log.accept("dropped " + topic + ": " + e.getMessage());
                    return;
                }
                log.accept(serial + " retrying in " + wait.toSeconds() + "s: " + e.getMessage());
                sleeper.sleep(wait);
            }
        }
    }

    private static boolean retryable(int status) {   // 0 = the server was not reached
        return status == 0 || status >= 500 || status == 408 || status == 429;
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) < 0 ? a : b;
    }

    private static List<SimReading> parse(String serial, byte[] payload) throws IOException {
        JsonNode list = JSON.readTree(payload).path("readings");
        if (!list.isArray() || list.isEmpty()) throw new IllegalArgumentException("no readings");
        List<SimReading> batch = new ArrayList<>(list.size());
        for (JsonNode r : list) {
            if (!r.isObject()) throw new IllegalArgumentException("a reading is not an object");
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
}
