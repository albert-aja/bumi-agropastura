package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import com.bumi.agropastura.storage.AttachmentStorage;
import com.bumi.agropastura.storage.AttachmentStores;
import lombok.extern.slf4j.Slf4j;
import com.bumi.agropastura.dto.FieldOpsDtos.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Resumable photo upload: init, then chunks at the offset the server reports, then complete.
 * Chunks are staged on local disk under a server-generated id, then handed to the configured store.
 * The client file name is only a label.
 */
@Slf4j
@Service
public class AttachmentService {

    static final int CHUNK_SIZE = 256 * 1024;
    static final long MAX_BYTES = 10 * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final AttachmentStores stores;
    private final Path root;

    public AttachmentService(JdbcTemplate jdbc, AttachmentStores stores,
                             @Value("${bumi.attachments.dir:data/attachments}") String dir) {
        this.jdbc = jdbc;
        this.stores = stores;
        this.root = Path.of(dir);
    }

    private record Row(UUID id, UUID uploadedBy, long byteSize, long received, String sha256, String status) {
        AttachmentDto dto() {
            return new AttachmentDto(id, received, byteSize, status, CHUNK_SIZE);
        }
    }

    /** Idempotent on (farm, clientId): a retry reports how far the upload already got. */
    @Transactional
    public AttachmentDto init(UUID farmId, AttachmentInitRequest r, UUID user) {
        if (r.byteSize() > MAX_BYTES) throw new IllegalArgumentException("file is larger than 10 MB");
        String table = switch (r.subjectType()) {
            case "work_order" -> "work_orders";
            case "fire_stop" -> "fire_patrol_stops";
            case "mill_ticket" -> "mill_tickets";
            default -> "field_reports";
        };
        Integer subject = jdbc.queryForObject("select count(*) from " + table + " where id = ? and farm_id = ?",
                Integer.class, r.subjectId(), farmId);
        if (subject == null || subject == 0) throw new AccessDeniedException("access denied");
        if (r.subjectType().equals("fire_stop")) {
            // lock the stop so two uploads cannot both take the last place
            jdbc.query("select id from fire_patrol_stops where id = ? for update", rs -> { }, r.subjectId());
            Integer others = jdbc.queryForObject("select count(*) from attachments where farm_id = ?"
                            + " and subject_type = 'fire_stop' and subject_id = ? and client_id <> ?",
                    Integer.class, farmId, r.subjectId(), r.clientId());
            if (others != null && others >= 3) throw new ConflictException("a stop takes at most 3 photos");
        }
        jdbc.update("insert into attachments (client_id, farm_id, subject_type, subject_id, file_name, content_type,"
                        + " byte_size, sha256, uploaded_by) values (?,?,?,?,?,?,?,?,?)"
                        + " on conflict (farm_id, client_id) do nothing",
                r.clientId(), farmId, r.subjectType(), r.subjectId(), r.fileName(), r.contentType(),
                r.byteSize(), r.sha256(), user);
        Row row = find("farm_id = ? and client_id = ?", farmId, r.clientId());
        if (!row.uploadedBy.equals(user) || row.byteSize != r.byteSize() || !row.sha256.equals(r.sha256())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "clientId already used for another file");
        }
        return row.dto();
    }

    @Transactional
    public AttachmentDto chunk(UUID farmId, UUID id, long offset, byte[] bytes, UUID user) {
        Row row = owned(farmId, id, user);
        if (row.status.equals("complete")) return row.dto();
        if (offset != row.received) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "expected offset " + row.received);
        }
        if (bytes.length == 0 || bytes.length > CHUNK_SIZE || offset + bytes.length > row.byteSize) {
            throw new IllegalArgumentException("invalid chunk size");
        }
        try {
            Files.createDirectories(root);
            try (RandomAccessFile file = new RandomAccessFile(path(id).toFile(), "rw")) {
                file.seek(offset);
                file.write(bytes);
                file.setLength(offset + bytes.length);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        jdbc.update("update attachments set received_bytes = ? where id = ?", offset + bytes.length, id);
        return find("id = ?", id).dto();
    }

    /** Not transactional: a checksum failure must keep the reset to zero so the client can start over. */
    public AttachmentDto complete(UUID farmId, UUID id, UUID user) {
        Row row = owned(farmId, id, user);
        if (row.status.equals("complete")) return row.dto();
        if (row.received != row.byteSize) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "expected offset " + row.received);
        }
        String actual;
        try {
            actual = IdempotencyService.sha256Hex(Files.readAllBytes(path(id)));
        } catch (IOException e) {
            actual = "";
        }
        if (!actual.equals(row.sha256)) {
            // a concurrent complete may have finished and removed the staged file already
            Row now = find("id = ?", id);
            if (now.status.equals("complete")) return now.dto();
            jdbc.update("update attachments set received_bytes = 0 where id = ? and status = 'pending'", id);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "checksum mismatch; upload again");
        }
        AttachmentStorage store = stores.active();
        boolean remote = !store.provider().equals("local");
        String key = remote ? farmId + "/" + id : id.toString();
        try {
            store.put(key, path(id), jdbc.queryForObject("select content_type from attachments where id = ?",
                    String.class, id));
        } catch (RuntimeException e) {
            log.warn("attachment {} not stored: {}", id, e.toString());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "photo storage is not reachable; try again");
        }
        jdbc.update("update attachments set status = 'complete', completed_at = now(), storage_provider = ?,"
                + " storage_key = ? where id = ?", store.provider(), key, id);
        if (remote) removeStaged(id);
        // incremental sync lists orders by updated_at, so a new photo has to move it
        jdbc.update("update work_orders set updated_at = now() where id = (select subject_id from attachments"
                + " where id = ? and subject_type = 'work_order')", id);
        return find("id = ?", id).dto();
    }

    /** Finished photos of one farm's work orders or field reports, oldest first, by subject. */
    public Map<UUID, List<AttachmentRefDto>> refs(UUID farmId, String subjectType) {
        Map<UUID, List<AttachmentRefDto>> bySubject = new HashMap<>();
        jdbc.query("select id, subject_id, file_name, content_type, byte_size from attachments"
                + " where farm_id = ? and subject_type = ? and status = 'complete' order by completed_at, id", rs -> {
            bySubject.computeIfAbsent(rs.getObject("subject_id", UUID.class), k -> new ArrayList<>())
                    .add(new AttachmentRefDto(rs.getObject("id", UUID.class), rs.getString("file_name"),
                            rs.getString("content_type"), rs.getLong("byte_size")));
        }, farmId, subjectType);
        return bySubject;
    }

    public record Content(String contentType, long byteSize, InputStream body) {
    }

    private record Stored(String status, String contentType, long byteSize, String provider, String key) {
    }

    public String subjectType(UUID farmId, UUID id) {
        return jdbc.query("select subject_type from attachments where farm_id = ? and id = ?",
                        (rs, i) -> rs.getString(1), farmId, id)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    public Content content(UUID farmId, UUID id) {
        Stored file = jdbc.query("select status, content_type, byte_size, storage_provider, storage_key"
                        + " from attachments where farm_id = ? and id = ?",
                        (rs, i) -> new Stored(rs.getString("status"), rs.getString("content_type"),
                                rs.getLong("byte_size"), rs.getString("storage_provider"), rs.getString("storage_key")),
                        farmId, id)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (!file.status.equals("complete")) throw new ConflictException("upload is not complete");
        AttachmentStorage store = stores.of(file.provider);
        Optional<InputStream> body;
        try {
            body = store.open(file.key == null ? id.toString() : file.key);
        } catch (RuntimeException e) {
            log.warn("attachment {} not read: {}", id, e.toString());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "photo storage is not reachable; try again");
        }
        return new Content(file.contentType, file.byteSize,
                body.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "photo file is missing")));
    }

    private void removeStaged(UUID id) {
        try {
            Files.deleteIfExists(path(id));
        } catch (IOException e) {
            log.warn("staged upload {} not removed: {}", id, e.toString());
        }
    }

    Path path(UUID id) {
        return root.resolve(id.toString());
    }

    private Row owned(UUID farmId, UUID id, UUID user) {
        Row row = find("farm_id = ? and id = ? for update", farmId, id);
        if (!row.uploadedBy.equals(user)) throw new AccessDeniedException("access denied");
        return row;
    }

    private Row find(String where, Object... args) {
        return jdbc.query("select id, uploaded_by, byte_size, received_bytes, sha256, status from attachments where "
                                + where,
                        (rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("uploaded_by", UUID.class),
                                rs.getLong("byte_size"), rs.getLong("received_bytes"), rs.getString("sha256"),
                                rs.getString("status")), args)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }
}
