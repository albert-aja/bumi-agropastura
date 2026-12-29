package com.bumi.agropastura.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** HttpIngestSink against a local stub server. */
class HttpIngestSinkTest {

    HttpServer server;
    final List<String> bodies = new ArrayList<>();
    final List<String> serials = new ArrayList<>();
    final List<String> keys = new ArrayList<>();
    final List<String> paths = new ArrayList<>();

    /** Responds with the given statuses in turn (the last one repeats); 200 returns a result body. */
    URI serve(int... statuses) throws IOException {
        AtomicInteger n = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/ingest", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            paths.add(ex.getRequestURI().getPath());
            serials.add(ex.getRequestHeaders().getFirst("X-Device-Serial"));
            keys.add(ex.getRequestHeaders().getFirst("X-Device-Key"));
            int status = statuses[Math.min(n.getAndIncrement(), statuses.length - 1)];
            byte[] out = (status == 200
                    ? "{\"accepted\":1,\"duplicates\":1,\"rejected\":[{\"index\":1,\"reason\":\"null_value\"}]}"
                    : "{\"detail\":\"nope\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1/ingest");
    }

    @Test
    void positionsGoToTheirOwnDoorAndResultsAreSummed() throws IOException {
        List<SimReading> mixed = new ArrayList<>(BATCH);
        mixed.add(FIX);
        IngestResultDto result = new HttpIngestSink(serve(200), Duration.ZERO).send("SN-1", "k", mixed);
        assertEquals(2, bodies.size());
        assertFalse(bodies.get(0).contains("position"));
        assertEquals("{\"positions\":[{\"deviceSerial\":\"SN-1\",\"ts\":\"2026-03-01T00:00:00Z\",\"lat\":-6.2,"
                + "\"lon\":106.8,\"accuracyM\":4.0}]}", bodies.get(1));
        assertEquals("/api/v1/ingest/positions", paths.get(1));
        assertEquals(2, result.accepted());
        assertEquals(2, result.rejected().size());
    }

    @Test
    void aBatchOfOneKindIsOneRequest() throws IOException {
        HttpIngestSink sink = new HttpIngestSink(serve(200), Duration.ZERO);
        sink.send("SN-1", "k", BATCH);
        sink.send("SN-1", "k", List.of(FIX));
        assertEquals(List.of("/api/v1/ingest", "/api/v1/ingest/positions"), paths);
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    static final Instant T = Instant.parse("2026-03-01T00:00:00Z");
    static final SimReading FIX = new SimReading("SN-1", "position", T, null, null, 0, T, new SimPosition(-6.2, 106.8, 4.0));
    static final List<SimReading> BATCH = List.of(
            new SimReading("SN-1", "soil_moisture_mm", T, 120.5, "mm", 0, T.plusSeconds(60)),
            new SimReading("SN-1", "soil_moisture_mm", T.plusSeconds(900), null, "mm", 1, T.plusSeconds(960)));

    @Test
    void body_hasIngestFields_isoTimestamps_nullValue_noDeliverAt() throws Exception {
        JsonNode root = new ObjectMapper().readTree(HttpIngestSink.body(BATCH));
        JsonNode r0 = root.get("readings").get(0);
        assertEquals("SN-1", r0.get("deviceSerial").asText());
        assertEquals("soil_moisture_mm", r0.get("channel").asText());
        assertEquals("2026-03-01T00:00:00Z", r0.get("ts").asText());
        assertEquals(120.5, r0.get("value").asDouble());
        assertEquals("mm", r0.get("unit").asText());
        assertEquals(0, r0.get("seq").asInt());
        assertNull(r0.get("deliverAt"));
        assertTrue(root.get("readings").get(1).get("value").isNull());
    }

    @Test
    void success_parsesResult_andSendsDeviceHeaders() throws Exception {
        URI url = serve(200);
        IngestResultDto r = new HttpIngestSink(url, Duration.ZERO).send("SN-1", "bk_key", BATCH);
        assertEquals(1, r.accepted());
        assertEquals(1, r.duplicates());
        assertEquals("null_value", r.rejected().get(0).get("reason"));
        assertEquals(List.of("SN-1"), serials);
        assertEquals(List.of("bk_key"), keys);
    }

    @Test
    void parse_ignoresUnknownResponseFields() {
        IngestResultDto r = HttpIngestSink.parse(
                "{\"accepted\":2,\"duplicates\":0,\"rejected\":[],\"batchId\":\"x\",\"serverTime\":\"2026-03-01T00:00:00Z\"}");
        assertEquals(2, r.accepted());
        assertEquals(0, r.duplicates());
    }

    @Test
    void serverError_isRetriedWithTheSameBatch() throws Exception {
        URI url = serve(503, 500, 200);
        IngestResultDto r = new HttpIngestSink(url, Duration.ZERO).send("SN-1", "bk_key", BATCH);
        assertEquals(1, r.accepted());
        assertEquals(3, bodies.size());
        assertEquals(bodies.get(0), bodies.get(1));
        assertEquals(bodies.get(0), bodies.get(2));
    }

    @Test
    void serverError_givesUpAfterThreeRetries() throws Exception {
        URI url = serve(503);
        IngestException e = assertThrows(IngestException.class,
                () -> new HttpIngestSink(url, Duration.ZERO).send("SN-1", "bk_key", BATCH));
        assertEquals(503, e.status());
        assertEquals(4, bodies.size());   // first attempt + 3 retries
    }

    @Test
    void clientError_isNotRetried() throws Exception {
        URI url = serve(401);
        IngestException e = assertThrows(IngestException.class,
                () -> new HttpIngestSink(url, Duration.ZERO).send("SN-1", "bk_wrong", BATCH));
        assertEquals(401, e.status());
        assertEquals(1, bodies.size());
    }
}
