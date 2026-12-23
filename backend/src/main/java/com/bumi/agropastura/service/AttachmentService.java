package com.bumi.agropastura.service;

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
 * Bytes go to local disk under a server-generated id; the client file name is only a label.
 */
@Service
public class AttachmentService {

    static final int CHUNK_SIZE = 256 * 1024;
    static final long MAX_BYTES = 10 * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final Path root;

    public AttachmentService(JdbcTemplate jdbc,
                             @Value("${bumi.attachments.dir:data/attachments}") String dir) {
        this.jdbc = jdbc;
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
        String table = r.subjectType().equals("work_order") ? "work_orders" : "field_reports";
        Integer subject = jdbc.queryForObject("select count(*) from " + table + " where id = ? and farm_id = ?",
                Integer.class, r.subjectId(), farmId);
        if (subject == null || subject == 0) throw new AccessDeniedException("access denied");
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
            jdbc.update("update attachments set received_bytes = 0 where id = ?", id);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "checksum mismatch; upload again");
        }
        jdbc.update("update attachments set status = 'complete', completed_at = now() where id = ?", id);
        return find("id = ?", id).dto();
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
