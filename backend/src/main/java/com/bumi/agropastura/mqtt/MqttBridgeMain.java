package com.bumi.agropastura.mqtt;

import com.bumi.agropastura.simulator.HttpIngestSink;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Standalone MQTT to HTTP ingest bridge (no Spring).
 *
 * <pre>--keys=mqtt-keys.properties [--broker=tcp://localhost:1883] [--ingest=http://localhost:8080/api/v1/ingest]
 * [--client-id=bumi-mqtt-bridge]</pre>
 * A broker login comes from the {@code MQTT_USERNAME} / {@code MQTT_PASSWORD} environment variables.
 */
public final class MqttBridgeMain {
    private static final long CONNECT_TIMEOUT_MS = 30_000;

    private MqttBridgeMain() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new HashMap<>(Map.of("broker", "tcp://localhost:1883",
                "ingest", "http://localhost:8080/api/v1/ingest", "client-id", "bumi-mqtt-bridge"));
        for (String arg : args) {
            int eq = arg.indexOf('=');
            if (!arg.startsWith("--") || eq < 0) throw new IllegalArgumentException("expected --name=value: " + arg);
            opts.put(arg.substring(2, eq), arg.substring(eq + 1));
        }
        if (!opts.containsKey("keys")) throw new IllegalArgumentException("--keys=<serial=key file> is required");

        MqttBridge bridge = new MqttBridge(readKeys(Path.of(opts.get("keys"))),
                new HttpIngestSink(URI.create(opts.get("ingest"))), Thread::sleep, System.out::println);
        start(opts.get("broker"), opts.get("client-id"), System.getenv("MQTT_USERNAME"),
                System.getenv("MQTT_PASSWORD"), bridge);
        System.out.println("bridging " + opts.get("broker") + " -> " + opts.get("ingest"));
        Thread.currentThread().join();   // until the process is stopped; unacknowledged messages are sent again
    }

    static Map<String, String> readKeys(Path file) throws IOException {
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        }
        Map<String, String> keys = new HashMap<>();
        p.stringPropertyNames().forEach(serial -> keys.put(serial, p.getProperty(serial).trim()));
        return keys;
    }

    /**
     * Connects and subscribes. Messages are handled one at a time off the MQTT thread and acknowledged afterwards, so
     * the broker holds what has not reached the server yet.
     */
    static AutoCloseable start(String broker, String clientId, String user, String password, MqttBridge bridge)
            throws MqttException {
        MqttAsyncClient client = new MqttAsyncClient(broker, clientId, new MemoryPersistence());
        ExecutorService worker = Executors.newSingleThreadExecutor();
        client.setManualAcks(true);
        client.setCallback(new MqttCallbackExtended() {
            @Override
            public void connectComplete(boolean reconnect, String serverUri) {
                try {
                    String[] filters = MqttBridge.TOPIC_FILTERS.toArray(String[]::new);
                    int[] qos = new int[filters.length];
                    java.util.Arrays.fill(qos, 1);
                    client.subscribe(filters, qos);
                } catch (MqttException e) {
                    System.out.println("subscribe failed: " + e.getMessage());
                }
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                worker.execute(() -> {
                    try {
                        bridge.handle(topic, message.getPayload());
                        client.messageArrivedComplete(message.getId(), message.getQos());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();   // shutting down: leave it unacknowledged
                    } catch (Exception e) {
                        System.out.println("failed on " + topic + ": " + e);
                        try {
                            client.messageArrivedComplete(message.getId(), message.getQos());
                        } catch (MqttException ackErr) {
                            System.out.println("ack failed on " + topic + ": " + ackErr.getMessage());
                        }
                    }
                });
            }

            @Override
            public void connectionLost(Throwable cause) {
                System.out.println("broker connection lost: " + cause.getMessage());
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
            }
        });

        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(false);   // the broker keeps messages for us while we are away
        options.setAutomaticReconnect(true);
        if (user != null) options.setUserName(user);
        if (password != null) options.setPassword(password.toCharArray());
        client.connect(options).waitForCompletion(CONNECT_TIMEOUT_MS);

        return () -> {
            worker.shutdownNow();
            worker.awaitTermination(5, TimeUnit.SECONDS);
            client.disconnectForcibly(0, 1000);
            client.close();
        };
    }
}
