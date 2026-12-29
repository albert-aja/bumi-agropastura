package com.bumi.agropastura.mqtt;

import com.bumi.agropastura.simulator.IngestException;
import com.bumi.agropastura.simulator.IngestResultDto;
import com.bumi.agropastura.simulator.IngestSink;
import com.bumi.agropastura.simulator.SimPosition;
import com.bumi.agropastura.simulator.SimReading;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MqttBridgeTest {
    private final List<String> sent = new ArrayList<>();
    private final List<SimReading> readings = new ArrayList<>();
    private final List<Duration> waits = new ArrayList<>();
    private final List<String> log = new ArrayList<>();
    private final Deque<IngestException> failures = new ArrayDeque<>();

    private final IngestSink sink = (serial, key, batch) -> {
        sent.add(serial + ":" + key);
        if (!failures.isEmpty()) throw failures.poll();
        readings.addAll(batch);
        return new IngestResultDto(batch.size(), 0, List.of());
    };
    private final MqttBridge bridge = new MqttBridge(Map.of("DEV-1", "k1"), sink, waits::add, log::add);

    private void handle(String topic, String payload) throws InterruptedException {
        bridge.handle(topic, payload.getBytes(StandardCharsets.UTF_8));
    }

    private static final String ONE =
            "{\"readings\":[{\"channel\":\"soil\",\"ts\":\"2026-12-25T10:00:00+07:00\",\"value\":21.5,\"unit\":\"%\",\"seq\":3}]}";

    @Test
    void forwardsWithTheDeviceKeyAndTakesTheSerialFromTheTopic() throws Exception {
        handle("bumi/DEV-1/readings", ONE);

        assertThat(sent).containsExactly("DEV-1:k1");
        assertThat(readings).containsExactly(new SimReading("DEV-1", "soil",
                Instant.parse("2026-12-25T03:00:00Z"), 21.5, "%", 3, null));
    }

    @Test
    void keepsAMissingValueMissingAndAForeignSerialForTheServerToReject() throws Exception {
        handle("bumi/DEV-1/readings", "{\"readings\":[{\"deviceSerial\":\"OTHER\",\"channel\":\"soil\",\"value\":null}]}");

        assertThat(readings).containsExactly(new SimReading("OTHER", "soil", null, null, null, 0, null));
    }

    @Test
    void dropsWhatCanNeverBeDelivered() throws Exception {
        handle("bumi/DEV-9/readings", ONE);
        handle("bumi/DEV-1/other", ONE);
        handle("bumi/DEV-1/readings", "not json");
        handle("bumi/DEV-1/readings", "{\"readings\":[]}");
        handle("bumi/DEV-1/readings", "{\"readings\":[{\"value\":\"abc\"}]}");
        handle("bumi/DEV-1/readings", "{\"readings\":[{\"ts\":\"yesterday\"}]}");

        handle("bumi/DEV-1/readings", "{\"readings\":[{\"value\":1e999}]}");

        assertThat(sent).isEmpty();
        assertThat(log).hasSize(7);
    }

    @Test
    void retriesWhileTheServerIsDownWithAGrowingCappedWait() throws Exception {
        for (int i = 0; i < 8; i++) failures.add(new IngestException(i % 2 == 0 ? 0 : 503, "down"));

        handle("bumi/DEV-1/readings", ONE);

        assertThat(sent).hasSize(9);
        assertThat(readings).hasSize(1);
        assertThat(waits).extracting(Duration::toSeconds).containsExactly(1L, 2L, 4L, 8L, 16L, 32L, 60L, 60L);
    }

    @Test
    void doesNotRetryARefusal() throws Exception {
        failures.add(new IngestException(401, "bad key"));

        handle("bumi/DEV-1/readings", ONE);

        assertThat(sent).hasSize(1);
        assertThat(waits).isEmpty();
        assertThat(log).anyMatch(l -> l.contains("401"));
    }

    @Test
    void forwardsGpsPositionsOnLegacyAndV1TopicsAndPreservesNullAccuracy() throws Exception {
        handle("bumi/DEV-1/positions",
                "{\"source\":\"simulated\",\"positions\":[{\"ts\":\"2026-12-25T10:00:00+07:00\",\"lat\":-6.9134,\"lon\":107.6075,\"accuracyM\":null}]}");
        handle("bumi/v1/DEV-1/positions",
                "{\"positions\":[{\"ts\":\"2026-12-25T10:01:00+07:00\",\"lat\":-6.9135,\"lon\":107.6076,\"accuracyM\":4.5,\"source\":\"iot_sensor\"}]}");

        assertThat(sent).containsExactly("DEV-1:k1", "DEV-1:k1");
        assertThat(readings).containsExactly(
                new SimReading("DEV-1", "position", Instant.parse("2026-12-25T03:00:00Z"), null, null, 0, null,
                        new SimPosition(-6.9134, 107.6075, null)),
                new SimReading("DEV-1", "position", Instant.parse("2026-12-25T03:01:00Z"), null, null, 0, null,
                        new SimPosition(-6.9135, 107.6076, 4.5)));
        assertThat(bridge.metricsFor("DEV-1").accepted()).isEqualTo(2);
    }

    @Test
    void rejectsMalformedOrInvalidPositionsWithoutCrashing() throws Exception {
        handle("bumi/DEV-1/positions", "{\"positions\":[]}");
        handle("bumi/DEV-1/positions", "{\"positions\":[{\"ts\":\"2026-12-25T03:00:00Z\",\"lat\":91,\"lon\":107}]}");
        handle("bumi/DEV-1/positions", "{\"positions\":[{\"ts\":\"2026-12-25T03:00:00Z\",\"lat\":-6,\"lon\":181}]}");
        handle("bumi/DEV-1/positions", "{\"positions\":[{\"ts\":\"2026-12-25T03:00:00Z\",\"lat\":-6,\"lon\":107,\"accuracyM\":-1}]}");
        handle("bumi/DEV-1/positions", "{\"positions\":[{\"lat\":-6,\"lon\":107}]}");
        handle("bumi/DEV-1/positions", "{\"source\":\"bogus\",\"positions\":[{\"ts\":\"2026-12-25T03:00:00Z\",\"lat\":-6,\"lon\":107}]}");

        assertThat(sent).isEmpty();
        assertThat(bridge.metrics().dropped()).isEqualTo(6);
        assertThat(bridge.metricsFor("DEV-1").dropped()).isEqualTo(6);
    }

    @Test
    void isolatesUnexpectedSinkErrorsAndStopsAfterBoundedRetries() throws Exception {
        MqttBridge bounded = new MqttBridge(Map.of("BAD", "kbad", "OK", "kok"),
                (serial, key, batch) -> {
                    if ("BAD".equals(serial)) throw new IngestException(503, "down");
                    readings.addAll(batch);
                    return new IngestResultDto(batch.size(), 0, List.of());
                },
                waits::add, log::add, 2);

        bounded.handle("bumi/BAD/readings", ONE.getBytes(StandardCharsets.UTF_8));
        bounded.handle("bumi/OK/readings", ONE.getBytes(StandardCharsets.UTF_8));

        assertThat(bounded.metricsFor("BAD").failures()).isEqualTo(3);
        assertThat(bounded.metricsFor("BAD").retried()).isEqualTo(2);
        assertThat(bounded.metricsFor("BAD").dropped()).isEqualTo(1);
        assertThat(bounded.metricsFor("OK").accepted()).isEqualTo(1);
        assertThat(readings).hasSize(1);
        assertThat(readings.get(0).deviceSerial()).isEqualTo("OK");
    }
}
