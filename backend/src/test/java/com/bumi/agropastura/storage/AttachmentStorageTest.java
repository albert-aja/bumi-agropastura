package com.bumi.agropastura.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

class AttachmentStorageTest {

    private static final String[] S3_SETTINGS = {
            "bumi.attachments.storage=s3", "bumi.attachments.s3.endpoint=http://localhost:9000",
            "bumi.attachments.s3.region=us-east-1", "bumi.attachments.s3.access-key=k",
            "bumi.attachments.s3.secret-key=s"};

    @TempDir Path dir;

    @Test
    void local_putThenOpen_returnsSameBytes() throws IOException {
        LocalAttachmentStorage local = new LocalAttachmentStorage(dir.resolve("root"));
        Path staged = Files.write(dir.resolve("staged"), new byte[]{1, 2, 3});
        local.put("a", staged, "image/png");
        try (InputStream in = local.open("a").orElseThrow()) {
            assertArrayEquals(new byte[]{1, 2, 3}, in.readAllBytes());
        }
    }

    @Test
    void local_putOfTheStagedFileItself_keepsIt() throws IOException {
        Path staged = Files.write(dir.resolve("a"), new byte[]{1});
        new LocalAttachmentStorage(dir).put("a", staged, "image/png");
        assertTrue(Files.exists(staged));
    }

    @Test
    void local_openMissing_isEmpty() {
        assertTrue(new LocalAttachmentStorage(dir).open("nothing").isEmpty());
    }

    @Test
    void s3_putSendsBucketKeyAndType() throws IOException {
        S3Client client = mock(S3Client.class);
        Path staged = Files.write(dir.resolve("staged"), new byte[]{1});
        new S3AttachmentStorage(client, "photos").put("farm/id", staged, "image/jpeg");
        ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(client).putObject(request.capture(), any(Path.class));
        assertEquals("photos", request.getValue().bucket());
        assertEquals("farm/id", request.getValue().key());
        assertEquals("image/jpeg", request.getValue().contentType());
        assertTrue(Files.exists(staged));
    }

    @Test
    void s3_openMissingKey_isEmpty() {
        S3Client client = mock(S3Client.class);
        when(client.getObject(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().build());
        assertTrue(new S3AttachmentStorage(client, "photos").open("gone").isEmpty());
    }

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(AttachmentStorageConfig.class);

    @Test
    void config_defaultsToLocalOnly() {
        context.run(c -> {
            AttachmentStores stores = c.getBean(AttachmentStores.class);
            assertEquals("local", stores.active().provider());
            assertEquals(java.util.Set.of("local"), stores.providers());
        });
    }

    @Test
    void config_s3Complete_keepsLocalReadable() {
        context.withPropertyValues(S3_SETTINGS).withPropertyValues("bumi.attachments.s3.bucket=photos").run(c -> {
            AttachmentStores stores = c.getBean(AttachmentStores.class);
            assertEquals("s3", stores.active().provider());
            assertEquals("local", stores.of("local").provider());
        });
    }

    @Test
    void config_s3SelectedWithBlankBucket_fails() {
        context.withPropertyValues(S3_SETTINGS).run(c -> {
            assertTrue(c.getStartupFailure() != null);
            Throwable cause = c.getStartupFailure();
            while (cause.getCause() != null) cause = cause.getCause();
            assertTrue(cause.getMessage().contains("bumi.attachments.s3.bucket"), cause.getMessage());
        });
    }

    /** Supabase Storage and several other S3-compatible services refuse the SDK's optional checksum headers. */
    @Test
    void s3_uploadSendsNoOptionalChecksum() throws IOException {
        java.util.Map<String, String> sent = new java.util.concurrent.ConcurrentHashMap<>();
        com.sun.net.httpserver.HttpServer server =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestHeaders().forEach((k, v) -> sent.put(k.toLowerCase(), v.get(0)));
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("ETag", "\"x\"");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        Path staged = Files.write(dir.resolve("staged"), new byte[]{1, 2, 3});
        try {
            context.withPropertyValues(S3_SETTINGS).withPropertyValues("bumi.attachments.s3.bucket=photos",
                            "bumi.attachments.s3.endpoint=http://127.0.0.1:" + server.getAddress().getPort())
                    .run(c -> c.getBean(AttachmentStores.class).active().put("farm/id", staged, "image/jpeg"));
        } finally {
            server.stop(0);
        }
        assertEquals("image/jpeg", sent.get("content-type"));
        assertTrue(sent.keySet().stream().noneMatch(h -> h.startsWith("x-amz-checksum")
                || h.equals("x-amz-sdk-checksum-algorithm") || h.equals("x-amz-trailer")), sent.keySet().toString());
    }
}
