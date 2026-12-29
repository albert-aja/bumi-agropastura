package com.bumi.agropastura.mqtt;

import com.bumi.agropastura.simulator.IngestResultDto;
import com.bumi.agropastura.simulator.IngestSink;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** The Paho wiring against a tiny in-test broker, so no broker has to be installed. */
class MqttBridgeMainTest {

    @Test
    @Timeout(30)
    void subscribesAndAcknowledgesOnlyAfterTheReadingWasSent() throws Exception {
        List<String> events = new CopyOnWriteArrayList<>();
        IngestSink sink = (serial, key, batch) -> {
            events.add("sent " + serial);
            return new IngestResultDto(batch.size(), 0, List.of());
        };
        MqttBridge bridge = new MqttBridge(Map.of("DEV-1", "k1"), sink, d -> { }, line -> { });

        try (ServerSocket server = new ServerSocket(0)) {
            // start() waits for the broker's CONNACK, so it runs beside the broker side below
            CompletableFuture<AutoCloseable> starting = CompletableFuture.supplyAsync(
                    () -> start(server.getLocalPort(), bridge));
            Socket s = server.accept();
            DataInputStream in = new DataInputStream(s.getInputStream());
            DataOutputStream out = new DataOutputStream(s.getOutputStream());

            assertThat(read(in).type).isEqualTo(1);                      // CONNECT
            out.write(new byte[]{0x20, 2, 0, 0});                        // CONNACK
            Packet subscribe = read(in);
            assertThat(subscribe.type).isEqualTo(8);
            String subBody = new String(subscribe.body, StandardCharsets.UTF_8);
            assertThat(subBody).contains("bumi/+/readings", "bumi/+/positions",
                    "bumi/v1/+/readings", "bumi/v1/+/positions");
            out.write(new byte[]{(byte) 0x90, 6, subscribe.body[0], subscribe.body[1], 1, 1, 1, 1});

            out.write(publish("bumi/DEV-1/readings", "{\"readings\":[{\"channel\":\"soil\",\"value\":1}]}", 7));
            Packet ack = read(in);
            events.add("ack " + ack.body[1]);
            assertThat(ack.type).isEqualTo(4);                           // PUBACK
            starting.get().close();
            s.close();
        }
        assertThat(events).containsExactly("sent DEV-1", "ack 7");
    }

    private static AutoCloseable start(int port, MqttBridge bridge) {
        try {
            return MqttBridgeMain.start("tcp://localhost:" + port, "test", null, null, bridge);
        } catch (MqttException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Packet(int type, byte[] body) {}

    private static Packet read(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte() >> 4;
        int length = 0;
        for (int shift = 0; ; shift += 7) {
            int b = in.readUnsignedByte();
            length |= (b & 0x7f) << shift;
            if ((b & 0x80) == 0) break;
        }
        return new Packet(type, in.readNBytes(length));
    }

    /** A QoS 1 PUBLISH shorter than 128 bytes. */
    private static byte[] publish(String topic, String payload, int id) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(body);
        d.writeUTF(topic);
        d.writeShort(id);
        d.write(payload.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        packet.write(0x32);
        packet.write(body.size());
        body.writeTo(packet);
        return packet.toByteArray();
    }
}
