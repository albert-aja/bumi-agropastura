package com.bumi.agropastura;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import com.bumi.agropastura.storage.AttachmentStorageException;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentInitRequest;
import com.bumi.agropastura.service.AttachmentService;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.storage.AttachmentStorage;
import com.bumi.agropastura.storage.AttachmentStores;

/** Completing an upload into a remote store: a refused put can be retried, the staged copy is then removed. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class AttachmentCompleteTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final UUID ORDER = UUID.fromString("00000000-0000-0000-0010-000000000101");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @TempDir Path dir;

    static class Remote implements AttachmentStorage {
        boolean finalPutDown = true;
        String key;
        final Map<String, byte[]> objects = new java.util.concurrent.ConcurrentHashMap<>();

        public String provider() { return "s3"; }

        public void put(String key, byte[] bytes, String contentType) {
            if (!key.contains("/parts/") && finalPutDown) {
                throw new IllegalStateException("unreachable");
            }
            objects.put(key, bytes.clone());
            if (!key.contains("/parts/")) {
                this.key = key;
            }
        }

        public void put(String key, Path staged, String contentType) {
            throw new AssertionError("remote upload must not stage on local disk");
        }

        public Optional<InputStream> open(String key) {
            byte[] data = objects.get(key);
            return data == null ? Optional.empty() : Optional.of(new java.io.ByteArrayInputStream(data));
        }

        public boolean delete(String key) {
            return objects.remove(key) != null;
        }

        public boolean exists(String key) {
            return objects.containsKey(key);
        }
    }

    @Test
    void failedPutStaysPending_thenRetryRecordsWhereTheFileIs() {
        Remote remote = new Remote();
        AttachmentService service = new AttachmentService(jdbc, new AttachmentStores(remote, Map.of("s3", remote)),
                dir.toString());
        byte[] file = TestPhotos.jpeg();
        UUID id = service.init(FARM, new AttachmentInitRequest(UUID.randomUUID(), "work_order", ORDER, "a.jpg",
                "image/jpeg", file.length, IdempotencyService.sha256Hex(file)), OPERATOR).id();
        service.chunk(FARM, id, 0, file, OPERATOR);

        String baseKey = FARM + "/" + id;
        assertFalse(Files.exists(dir.resolve(id.toString())), "remote upload must not write local staged file");
        assertTrue(remote.exists(baseKey + "/parts/0"));
        assertTrue(remote.exists(baseKey + "/parts/manifest"));

        AttachmentStorageException refused = assertThrows(AttachmentStorageException.class,
                () -> service.complete(FARM, id, OPERATOR));
        assertEquals(503, refused.status().value());
        assertEquals("STORAGE_UNAVAILABLE", refused.code());
        assertEquals("pending", jdbc.queryForObject("select status from attachments where id = ?", String.class, id));
        assertTrue(remote.exists(baseKey + "/parts/0"), "staged part must stay for retry");

        remote.finalPutDown = false;
        assertEquals("complete", service.complete(FARM, id, OPERATOR).status());
        assertEquals(baseKey, remote.key);
        assertEquals("s3 " + baseKey, jdbc.queryForObject(
                "select storage_provider || ' ' || storage_key from attachments where id = ?", String.class, id));
        assertFalse(Files.exists(dir.resolve(id.toString())));
        assertFalse(remote.exists(baseKey + "/parts/0"), "staged part must be cleaned after complete");
        assertFalse(remote.exists(baseKey + "/parts/manifest"), "staging manifest must be cleaned after complete");
        assertTrue(remote.exists(baseKey));
    }

    @Test
    void cleanupPendingReapsStaleRemotePartsAndManifestIdempotently() {
        Remote remote = new Remote();
        AttachmentService service = new AttachmentService(jdbc, new AttachmentStores(remote, Map.of("s3", remote)),
                dir.toString());
        byte[] file = TestPhotos.jpeg();
        int split = file.length / 2;
        byte[] part1 = java.util.Arrays.copyOfRange(file, 0, split);
        byte[] part2 = java.util.Arrays.copyOfRange(file, split, file.length);
        UUID id = service.init(FARM, new AttachmentInitRequest(UUID.randomUUID(), "work_order", ORDER, "stale.jpg",
                "image/jpeg", file.length, IdempotencyService.sha256Hex(file)), OPERATOR).id();
        service.chunk(FARM, id, 0, part1, OPERATOR);
        service.chunk(FARM, id, split, part2, OPERATOR);

        String baseKey = FARM + "/" + id;
        assertTrue(remote.exists(baseKey + "/parts/0"));
        assertTrue(remote.exists(baseKey + "/parts/" + split));
        assertTrue(remote.exists(baseKey + "/parts/manifest"));

        jdbc.update("update attachments set created_at = now() - interval '10 days' where id = ?", id);
        int removed = service.cleanupPending(7);
        assertTrue(removed >= 1);
        assertFalse(remote.exists(baseKey + "/parts/0"));
        assertFalse(remote.exists(baseKey + "/parts/" + split));
        assertFalse(remote.exists(baseKey + "/parts/manifest"));
        assertEquals(0, service.cleanupPending(7));
    }
}
