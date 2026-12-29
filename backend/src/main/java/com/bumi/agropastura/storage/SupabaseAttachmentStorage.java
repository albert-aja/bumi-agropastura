package com.bumi.agropastura.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Private Supabase Storage REST client using Java 21 {@link HttpClient}.
 * Objects are always written and streamed server-side with the service-role key; never exposed publicly.
 */
public class SupabaseAttachmentStorage implements AttachmentStorage {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient http;
    private final String baseUrl;
    private final String serviceKey;
    private final String bucket;

    public SupabaseAttachmentStorage(String supabaseUrl, String serviceKey, String bucket) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(), supabaseUrl, serviceKey, bucket);
    }

    SupabaseAttachmentStorage(HttpClient http, String supabaseUrl, String serviceKey, String bucket) {
        if (supabaseUrl == null || supabaseUrl.isBlank()) {
            throw new IllegalStateException("supabase attachment storage requires non-blank supabaseUrl");
        }
        if (serviceKey == null || serviceKey.isBlank()) {
            throw new IllegalStateException("supabase attachment storage requires non-blank serviceKey");
        }
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("supabase attachment storage requires non-blank bucket");
        }
        this.http = http;
        this.baseUrl = supabaseUrl.strip().replaceAll("/+$", "");
        this.serviceKey = serviceKey.strip();
        this.bucket = AttachmentStorage.sanitizeKey(bucket);
    }

    @Override
    public String provider() {
        return "supabase";
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        HttpRequest req = baseRequest(key)
                .header("Content-Type", contentType == null || contentType.isBlank()
                        ? "application/octet-stream" : contentType)
                .header("x-upsert", "true")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
                .build();
        HttpResponse<byte[]> resp = send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("supabase storage put failed with status " + resp.statusCode());
        }
    }

    @Override
    public Optional<InputStream> open(String key) {
        HttpRequest req = baseRequest(key).GET().build();
        HttpResponse<InputStream> resp = send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() == 404) {
            closeQuietly(resp.body());
            return Optional.empty();
        }
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            closeQuietly(resp.body());
            throw new IllegalStateException("supabase storage get failed with status " + resp.statusCode());
        }
        return Optional.of(resp.body());
    }

    @Override
    public boolean delete(String key) {
        HttpRequest req = baseRequest(key).DELETE().build();
        HttpResponse<byte[]> resp = send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() == 404) return false;
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("supabase storage delete failed with status " + resp.statusCode());
        }
        return true;
    }

    @Override
    public boolean exists(String key) {
        HttpRequest req = baseRequest(key).method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
        HttpResponse<Void> resp = send(req, HttpResponse.BodyHandlers.discarding());
        if (resp.statusCode() == 404) return false;
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("supabase storage head failed with status " + resp.statusCode());
        }
        return true;
    }

    private HttpRequest.Builder baseRequest(String key) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(objectUri(key))
                .timeout(REQUEST_TIMEOUT)
                .header("apikey", serviceKey);
        if (!serviceKey.startsWith("sb_secret_")) {
            builder.header("Authorization", "Bearer " + serviceKey);
        }
        return builder;
    }

    private URI objectUri(String key) {
        String clean = AttachmentStorage.sanitizeKey(key);
        String encodedPath = Arrays.stream(clean.split("/"))
                .map(s -> URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"))
                .collect(Collectors.joining("/"));
        String encodedBucket = URLEncoder.encode(bucket, StandardCharsets.UTF_8).replace("+", "%20");
        return URI.create(baseUrl + "/storage/v1/object/" + encodedBucket + "/" + encodedPath);
    }

    private <T> HttpResponse<T> send(HttpRequest req, HttpResponse.BodyHandler<T> handler) {
        try {
            return http.send(req, handler);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("supabase storage request interrupted", e);
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in == null) return;
        try {
            in.close();
        } catch (IOException ignored) {
        }
    }
}
