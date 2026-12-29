package com.bumi.agropastura.storage;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SupabaseAttachmentStorageTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(AttachmentStorageConfig.class);

    @Test
    void putGetExistsDelete_sendsAuthHeadersAndHandlesResponses() throws IOException {
        Map<String, byte[]> objects = new ConcurrentHashMap<>();
        Map<String, String> lastHeaders = new ConcurrentHashMap<>();
        AtomicInteger upsertCount = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/storage/v1/object/bumi-attachments/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String key = path.substring("/storage/v1/object/bumi-attachments/".length());
            exchange.getRequestHeaders().forEach((k, v) -> lastHeaders.put(k.toLowerCase(), v.get(0)));
            String method = exchange.getRequestMethod();
            switch (method) {
                case "POST" -> {
                    if ("true".equals(exchange.getRequestHeaders().getFirst("x-upsert"))) {
                        upsertCount.incrementAndGet();
                    }
                    byte[] body = exchange.getRequestBody().readAllBytes();
                    objects.put(key, body);
                    byte[] ok = "{\"Key\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, ok.length);
                    exchange.getResponseBody().write(ok);
                }
                case "GET" -> {
                    byte[] body = objects.get(key);
                    if (body == null) {
                        exchange.sendResponseHeaders(404, -1);
                    } else {
                        exchange.sendResponseHeaders(200, body.length);
                        exchange.getResponseBody().write(body);
                    }
                }
                case "HEAD" -> {
                    exchange.sendResponseHeaders(objects.containsKey(key) ? 200 : 404, -1);
                }
                case "DELETE" -> {
                    byte[] removed = objects.remove(key);
                    exchange.sendResponseHeaders(removed != null ? 200 : 404, -1);
                }
                default -> exchange.sendResponseHeaders(405, -1);
            }
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            String legacyJwt = "eyJhbGciOiJIUzI1NiJ9.legacy-service-role";
            SupabaseAttachmentStorage store = new SupabaseAttachmentStorage(
                    baseUrl, legacyJwt, "bumi-attachments");

            String key = "org-1/farm-1/att-1";
            byte[] payload = "jpeg-bytes".getBytes(StandardCharsets.UTF_8);
            store.put(key, payload, "image/jpeg");

            assertEquals("supabase", store.provider());
            assertEquals(1, upsertCount.get());
            assertEquals("Bearer " + legacyJwt, lastHeaders.get("authorization"));
            assertEquals(legacyJwt, lastHeaders.get("apikey"));
            assertEquals("image/jpeg", lastHeaders.get("content-type"));
            assertTrue(store.exists(key));

            try (InputStream in = store.getStream(key).orElseThrow()) {
                assertArrayEquals(payload, in.readAllBytes());
            }

            assertTrue(store.delete(key));
            assertFalse(store.exists(key));
            assertEquals(Optional.empty(), store.getStream(key));
            assertFalse(store.delete(key));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void secretKeyPrefix_sendsApikeyOnlyAndOmitsAuthorizationHeader() throws IOException {
        Map<String, String> capturedHeaders = new ConcurrentHashMap<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/storage/v1/object/bumi-attachments/", exchange -> {
            capturedHeaders.clear();
            exchange.getRequestHeaders().forEach((k, v) -> capturedHeaders.put(k.toLowerCase(), v.get(0)));
            exchange.getRequestBody().readAllBytes();
            if ("GET".equals(exchange.getRequestMethod())) {
                byte[] body = new byte[]{1, 2};
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } else {
                exchange.sendResponseHeaders(200, -1);
            }
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            String secretKey = "sb_secret_test_123456";
            SupabaseAttachmentStorage store = new SupabaseAttachmentStorage(
                    baseUrl, secretKey, "bumi-attachments");

            store.put("org/farm/id", new byte[]{1, 2}, "image/png");
            assertEquals(secretKey, capturedHeaders.get("apikey"));
            assertFalse(capturedHeaders.containsKey("authorization"));

            assertTrue(store.exists("org/farm/id"));
            assertEquals(secretKey, capturedHeaders.get("apikey"));
            assertFalse(capturedHeaders.containsKey("authorization"));

            try (InputStream in = store.getStream("org/farm/id").orElseThrow()) {
                assertArrayEquals(new byte[]{1, 2}, in.readAllBytes());
            }
            assertEquals(secretKey, capturedHeaders.get("apikey"));
            assertFalse(capturedHeaders.containsKey("authorization"));

            assertTrue(store.delete("org/farm/id"));
            assertEquals(secretKey, capturedHeaders.get("apikey"));
            assertFalse(capturedHeaders.containsKey("authorization"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void non2xxResponse_throwsIllegalStateException() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            SupabaseAttachmentStorage store = new SupabaseAttachmentStorage(baseUrl, "secret", "bumi-attachments");
            assertThrows(IllegalStateException.class,
                    () -> store.put("org/farm/id", new byte[]{1, 2}, "image/png"));
            assertThrows(IllegalStateException.class, () -> store.open("org/farm/id"));
            assertThrows(IllegalStateException.class, () -> store.exists("org/farm/id"));
            assertThrows(IllegalStateException.class, () -> store.delete("org/farm/id"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void pathTraversalKey_isRejected() {
        SupabaseAttachmentStorage store = new SupabaseAttachmentStorage(
                "http://127.0.0.1:9999", "secret", "bumi-attachments");
        assertThrows(IllegalArgumentException.class, () -> store.put("../escape", new byte[]{1}, "image/png"));
        assertThrows(IllegalArgumentException.class, () -> store.open("/leading/slash"));
        assertThrows(IllegalArgumentException.class, () -> store.delete("a\\b"));
    }

    @Test
    void config_failsFastWhenSupabaseSelectedWithMissingCredentials() {
        context.withPropertyValues("bumi.attachments.backend=supabase")
                .run(c -> {
                    assertNotNull(c.getStartupFailure());
                    Throwable cause = c.getStartupFailure();
                    while (cause.getCause() != null) cause = cause.getCause();
                    assertTrue(cause.getMessage().contains("bumi.attachments.supabase-url"), cause.getMessage());
                });

        context.withPropertyValues(
                        "bumi.attachments.backend=supabase",
                        "bumi.attachments.supabase-url=https://example.supabase.co")
                .run(c -> {
                    assertNotNull(c.getStartupFailure());
                    Throwable cause = c.getStartupFailure();
                    while (cause.getCause() != null) cause = cause.getCause();
                    assertTrue(cause.getMessage().contains("bumi.attachments.supabase-service-key"), cause.getMessage());
                });
    }

    @Test
    void config_supabaseSelectedWithValidConfig_keepsLocalReadable() {
        context.withPropertyValues(
                        "bumi.attachments.backend=supabase",
                        "bumi.attachments.supabase-url=https://example.supabase.co",
                        "bumi.attachments.supabase-service-key=svc-key",
                        "bumi.attachments.supabase-bucket=bumi-attachments")
                .run(c -> {
                    AttachmentStores stores = c.getBean(AttachmentStores.class);
                    assertEquals("supabase", stores.active().provider());
                    assertEquals("local", stores.of("local").provider());
                });
    }
}
