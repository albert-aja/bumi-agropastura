package com.bumi.agropastura.simulator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Plain-HTTP sink for {@code POST /api/v1/ingest} (no Spring). A 5xx answer or an I/O failure is retried up to
 * {@link #RETRIES} times with the exact same body: ingest is idempotent on (device, channel, ts, seq), so a resend
 * after a lost response is counted as duplicates, never stored twice. Any other non-200 status fails at once.
 */
public class HttpIngestSink implements IngestSink {
    static final int RETRIES = 3;
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);   // newer servers may add response fields

    private final URI ingestUrl;
    private final Duration backoff;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public HttpIngestSink(URI ingestUrl) {
        this(ingestUrl, Duration.ofSeconds(1));
    }

    /** @param backoff wait before retry n is n x backoff */
    HttpIngestSink(URI ingestUrl, Duration backoff) {
        this.ingestUrl = ingestUrl;
        this.backoff = backoff;
    }

    @Override
    public IngestResultDto send(String serial, String key, List<SimReading> batch) {
        List<SimReading> readings = batch.stream().filter(r -> r.position() == null).toList();
        List<SimReading> fixes = batch.stream().filter(r -> r.position() != null).toList();
        if (fixes.isEmpty()) return post(ingestUrl, serial, key, body(readings));
        URI positionsUrl = URI.create(ingestUrl + "/positions");
        if (readings.isEmpty()) return post(positionsUrl, serial, key, positionsBody(fixes));
        IngestResultDto first = post(ingestUrl, serial, key, body(readings));
        IngestResultDto then = post(positionsUrl, serial, key, positionsBody(fixes));
        return new IngestResultDto(first.accepted() + then.accepted(), first.duplicates() + then.duplicates(),
                Stream.concat(first.rejected().stream(), then.rejected().stream()).toList());
    }

    private IngestResultDto post(URI url, String serial, String key, String body) {
        HttpRequest req = HttpRequest.newBuilder(url)
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .header("X-Device-Serial", serial)
                .header("X-Device-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        for (int attempt = 0; ; attempt++) {
            try {
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() == 200) return parse(res.body());
                if (res.statusCode() < 500 || attempt >= RETRIES) throw new IngestException(res.statusCode(), res.body());
            } catch (IOException e) {
                if (attempt >= RETRIES) throw new IngestException(e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IngestException("interrupted", e);
            }
            pause(backoff.multipliedBy(attempt + 1));
        }
    }

    /** The ingest request body: {@code {"readings":[{deviceSerial, channel, ts, value, unit, seq}]}}, ts as ISO-8601. */
    public static String body(List<SimReading> batch) {
        List<Map<String, Object>> readings = new ArrayList<>(batch.size());
        for (SimReading r : batch) {
            if (r.value() != null && !Double.isFinite(r.value())) {   // missing stays missing: never send NaN/Infinity
                throw new IllegalArgumentException("non-finite value in " + r);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deviceSerial", r.deviceSerial());
            m.put("channel", r.channel());
            m.put("ts", r.ts());
            m.put("value", r.value());
            m.put("unit", r.unit());
            m.put("seq", r.seq());
            readings.add(m);
        }
        try {
            return JSON.writeValueAsString(Map.of("readings", readings));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static String positionsBody(List<SimReading> fixes) {
        List<Map<String, Object>> positions = new ArrayList<>(fixes.size());
        for (SimReading r : fixes) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deviceSerial", r.deviceSerial());
            m.put("ts", r.ts());
            m.put("lat", r.position().lat());
            m.put("lon", r.position().lon());
            m.put("accuracyM", r.position().accuracyM());
            positions.add(m);
        }
        try {
            return JSON.writeValueAsString(Map.of("positions", positions));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public static IngestResultDto parse(String body) {
        try {
            return JSON.readValue(body, IngestResultDto.class);
        } catch (JsonProcessingException e) {
            throw new IngestException(200, "unreadable response: " + body);
        }
    }

    private static void pause(Duration d) {
        if (d.isZero()) return;
        try {
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IngestException("interrupted", e);
        }
    }
}
