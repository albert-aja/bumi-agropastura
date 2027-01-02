package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import com.bumi.agropastura.storage.AttachmentStorage;
import com.bumi.agropastura.storage.AttachmentStorageException;
import com.bumi.agropastura.storage.AttachmentStores;
import lombok.extern.slf4j.Slf4j;
import com.bumi.agropastura.dto.FieldOpsDtos.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Resumable photo upload: init, then chunks at the offset the server reports, then complete.
 * Local storage stages chunks on local disk; remote stores ({@code supabase}, {@code s3}) stage
 * chunks under the object's remote {@code /parts} prefix so no in-flight part data is pinned to
 * local server disk. The client file name is only a label.
 */
@Slf4j
@Service
public class AttachmentService {

    static final int CHUNK_SIZE = 256 * 1024;
    static final long MAX_BYTES = 10 * 1024 * 1024;
    private static final Set<String> LOSS_SUBJECTS =
            Set.of("livestock_event", "aqua_event", "harvest_write_off", "cold_movement");

    private final JdbcTemplate jdbc;
    private final AttachmentStores stores;
    private final Path root;
    private final int dailyMaxCount;
    private final long dailyMaxBytes;

    public AttachmentService(JdbcTemplate jdbc, AttachmentStores stores, String dir) {
        this(jdbc, stores, dir, 300, 1024L * 1024L * 1024L);
    }

    @Autowired
    public AttachmentService(JdbcTemplate jdbc, AttachmentStores stores,
                             @Value("${bumi.attachments.dir:data/attachments}") String dir,
                             @Value("${bumi.attachments.daily-max-count:300}") int dailyMaxCount,
                             @Value("${bumi.attachments.daily-max-bytes:1073741824}") long dailyMaxBytes) {
        this.jdbc = jdbc;
        this.stores = stores;
        this.root = Path.of(dir);
        this.dailyMaxCount = dailyMaxCount;
        this.dailyMaxBytes = dailyMaxBytes;
    }

    private record Row(UUID id, UUID uploadedBy, long byteSize, long received, String sha256, String status,
                       String provider, String key) {
        AttachmentDto dto() {
            return new AttachmentDto(id, received, byteSize, status, CHUNK_SIZE);
        }

        boolean isRemoteStaged() {
            return provider != null && !provider.equals("local") && key != null && !key.isBlank();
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
            case "trip_paper" -> "lvs_trip_papers";
            case "livestock_event" -> "livestock_events";
            case "aqua_event" -> "aqua_cohort_events";
            case "harvest_write_off" -> "harvest_write_offs";
            case "cold_movement" -> "cold_lot_movements";
            case "contractor_progress" -> "contractor_job_progress";
            case "goods_receipt" -> "prc_goods_receipts";
            case "loading_sheet" -> "com_loading_sheets";
            case "handover_receipt" -> "com_handover_receipts";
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
        if (r.subjectType().equals("trip_paper")) {
            // lock the paper so two uploads cannot both take the last place
            jdbc.query("select id from lvs_trip_papers where id = ? for update", rs -> { }, r.subjectId());
            Integer others = jdbc.queryForObject("select count(*) from attachments where farm_id = ?"
                            + " and subject_type = 'trip_paper' and subject_id = ? and client_id <> ?",
                    Integer.class, farmId, r.subjectId(), r.clientId());
            if (others != null && others >= 5) throw new ConflictException("a trip paper takes at most 5 photos");
        }
        if (LOSS_SUBJECTS.contains(r.subjectType())) {
            // lock the record so two uploads cannot both take the last place
            jdbc.query("select id from " + table + " where id = ? for update", rs -> { }, r.subjectId());
            Integer others = jdbc.queryForObject("select count(*) from attachments where farm_id = ?"
                            + " and subject_type = ? and subject_id = ? and client_id <> ?",
                    Integer.class, farmId, r.subjectType(), r.subjectId(), r.clientId());
            if (others != null && others >= 5) throw new ConflictException("a loss record takes at most 5 photos");
        }
        if (r.subjectType().equals("contractor_progress")) {
            // lock the progress entry so concurrent uploads cannot exceed the photo cap or hit a closed job
            String jobStatus = jdbc.queryForObject(
                    "select j.status from contractor_job_progress p"
                            + " join contractor_jobs j on j.id = p.job_id and j.farm_id = p.farm_id"
                            + " where p.id = ? and p.farm_id = ? for update of p",
                    String.class, r.subjectId(), farmId);
            if ("signed_off".equals(jobStatus) || "cancelled".equals(jobStatus)) {
                throw new ConflictException("cannot attach photo to a closed contractor job");
            }
            Integer others = jdbc.queryForObject("select count(*) from attachments where farm_id = ?"
                            + " and subject_type = 'contractor_progress' and subject_id = ? and client_id <> ?",
                    Integer.class, farmId, r.subjectId(), r.clientId());
            if (others != null && others >= 5) throw new ConflictException("a progress entry takes at most 5 photos");
        }
        if (r.subjectType().equals("goods_receipt")) {
            jdbc.query("select id from prc_goods_receipts where id = ? for update", rs -> { }, r.subjectId());
            Integer others = jdbc.queryForObject("select count(*) from attachments where farm_id = ?"
                            + " and subject_type = 'goods_receipt' and subject_id = ? and client_id <> ?",
                    Integer.class, farmId, r.subjectId(), r.clientId());
            if (others != null && others >= 5) throw new ConflictException("a delivery takes at most 5 photos");
        }
        if (r.subjectType().equals("loading_sheet")) {
            // lock the sheet so concurrent uploads cannot exceed the photo cap
            String state = jdbc.queryForObject("select status from com_loading_sheets where id = ? for update",
                    String.class, r.subjectId());
            if ("cancelled".equals(state)) throw new ConflictException("cannot attach a photo to a cancelled sheet");
            Integer others = jdbc.queryForObject("select count(*) from attachments where farm_id = ?"
                            + " and subject_type = 'loading_sheet' and subject_id = ? and client_id <> ?",
                    Integer.class, farmId, r.subjectId(), r.clientId());
            if (others != null && others >= 5) throw new ConflictException("a loading sheet takes at most 5 photos");
        }
        if (r.subjectType().equals("handover_receipt")) {
            // a signed receipt is closed: only the files it was created with may arrive
            Boolean promised = jdbc.queryForObject("select exists (select 1 from com_handover_receipts where id = ?"
                            + " and farm_id = ? and (signature_client_id = ? or photo_client_id = ?))",
                    Boolean.class, r.subjectId(), farmId, r.clientId(), r.clientId());
            if (!Boolean.TRUE.equals(promised)) {
                throw new ConflictException("this file is not part of the handover receipt");
            }
        }
        // Idempotent retry for an already-created clientId must not be blocked by daily limits.
        List<Row> existing = jdbc.query(
                "select id, uploaded_by, byte_size, received_bytes, sha256, status, storage_provider, storage_key"
                        + " from attachments where farm_id = ? and client_id = ?",
                (rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("uploaded_by", UUID.class),
                        rs.getLong("byte_size"), rs.getLong("received_bytes"), rs.getString("sha256"),
                        rs.getString("status"), rs.getString("storage_provider"), rs.getString("storage_key")),
                farmId, r.clientId());
        if (existing.isEmpty() && (dailyMaxCount > 0 || dailyMaxBytes > 0)) {
            Integer usedCount = jdbc.queryForObject(
                    "select count(*) from attachments where uploaded_by = ? and created_at >= now() - interval '24 hours'",
                    Integer.class, user);
            Long usedBytes = jdbc.queryForObject(
                    "select coalesce(sum(byte_size), 0) from attachments where uploaded_by = ? and created_at >= now() - interval '24 hours'",
                    Long.class, user);
            if (dailyMaxCount > 0 && usedCount != null && usedCount >= dailyMaxCount) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "daily photo upload count limit reached");
            }
            if (dailyMaxBytes > 0 && usedBytes != null && usedBytes + r.byteSize() > dailyMaxBytes) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "daily photo upload byte limit reached");
            }
        }
        jdbc.update("insert into attachments (client_id, farm_id, subject_type, subject_id, file_name, content_type,"
                        + " byte_size, sha256, uploaded_by) values (?,?,?,?,?,?,?,?,?)"
                        + " on conflict (farm_id, client_id) do nothing",
                r.clientId(), farmId, r.subjectType(), r.subjectId(), r.fileName(), r.contentType(),
                r.byteSize(), r.sha256(), user);
        Row row = find("farm_id = ? and client_id = ?", farmId, r.clientId());
        if (r.subjectType().equals("handover_receipt")) {
            // Arrived proof is final. An upload that stalled may be started again, by anyone and with
            // another file, or the receipt would wait for a device that never comes back.
            if (row.status.equals("complete")) return row.dto();
            if (!row.uploadedBy.equals(user) || row.byteSize != r.byteSize() || !row.sha256.equals(r.sha256())) {
                jdbc.update("update attachments set uploaded_by = ?, file_name = ?, content_type = ?, byte_size = ?,"
                                + " sha256 = ?, received_bytes = 0, storage_provider = 'local', storage_key = null"
                                + " where id = ? and status <> 'complete'",
                        user, r.fileName(), r.contentType(), r.byteSize(), r.sha256(), row.id);
                return find("id = ?", row.id).dto();
            }
        }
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
        AttachmentStorage store = row.isRemoteStaged() ? stores.of(row.provider) : stores.active();
        boolean remote = !store.provider().equals("local");
        if (remote) {
            String baseKey = row.isRemoteStaged() ? row.key : storageKey(farmId, id, store);
            try {
                List<PartEntry> parts = offset == 0 ? new ArrayList<>() : readManifest(store, baseKey);
                parts.removeIf(p -> p.offset() >= offset);
                store.put(partKey(baseKey, offset), bytes, "application/octet-stream");
                parts.add(new PartEntry(offset, bytes.length));
                store.put(manifestKey(baseKey), encodeManifest(parts), "text/plain");
            } catch (RuntimeException e) {
                log.warn("attachment {} chunk at offset {} not staged remotely: {}", id, offset, e.toString());
                throw mapStorageFailure("photo storage is not reachable; try again", e);
            }
            jdbc.update("update attachments set received_bytes = ?, storage_provider = ?, storage_key = ? where id = ?",
                    offset + bytes.length, store.provider(), baseKey, id);
            return find("id = ?", id).dto();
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
        if (row.isRemoteStaged()) {
            return completeRemote(id, row, stores.of(row.provider), row.key);
        }
        String actual;
        try {
            actual = sha256OfFile(path(id));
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
        String contentType = jdbc.queryForObject("select content_type from attachments where id = ?",
                String.class, id);
        try {
            PhotoCheck.require(path(id), contentType);
        } catch (NotAPhotoException e) {
            jdbc.update("delete from attachments where id = ? and status = 'pending'", id);
            removeStaged(id);
            throw e;
        }
        AttachmentStorage store = stores.active();
        boolean remote = !store.provider().equals("local");
        String key = storageKey(farmId, id, store);
        try {
            store.put(key, path(id), contentType);
        } catch (RuntimeException e) {
            log.warn("attachment {} not stored: {}", id, e.toString());
            throw mapStorageFailure("photo storage is not reachable; try again", e);
        }
        jdbc.update("update attachments set status = 'complete', completed_at = now(), storage_provider = ?,"
                + " storage_key = ? where id = ?", store.provider(), key, id);
        if (remote) removeStaged(id);
        // incremental sync lists orders by updated_at, so a new photo has to move it
        jdbc.update("update work_orders set updated_at = now() where id = (select subject_id from attachments"
                + " where id = ? and subject_type = 'work_order')", id);
        return find("id = ?", id).dto();
    }

    /** Hashes through a small buffer, so concurrent uploads do not each hold a whole file in memory. */
    private static String sha256OfFile(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private AttachmentDto completeRemote(UUID id, Row row, AttachmentStorage store, String baseKey) {
        byte[] assembled;
        try {
            assembled = assembleRemoteParts(store, baseKey, row.byteSize);
        } catch (RuntimeException e) {
            log.warn("attachment {} remote parts could not be read: {}", id, e.toString());
            throw mapStorageFailure("photo storage is not reachable; try again", e);
        }
        String actual = assembled == null ? "" : IdempotencyService.sha256Hex(assembled);
        if (!actual.equals(row.sha256)) {
            Row now = find("id = ?", id);
            if (now.status.equals("complete")) return now.dto();
            jdbc.update("update attachments set received_bytes = 0 where id = ? and status = 'pending'", id);
            cleanupRemoteParts(store, baseKey);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "checksum mismatch; upload again");
        }
        String contentType = jdbc.queryForObject("select content_type from attachments where id = ?",
                String.class, id);
        try {
            PhotoCheck.require(assembled, contentType);
        } catch (NotAPhotoException e) {
            jdbc.update("delete from attachments where id = ? and status = 'pending'", id);
            cleanupRemoteParts(store, baseKey);
            throw e;
        }
        try {
            store.put(baseKey, assembled, contentType);
        } catch (RuntimeException e) {
            log.warn("attachment {} not stored: {}", id, e.toString());
            throw mapStorageFailure("photo storage is not reachable; try again", e);
        }
        jdbc.update("update attachments set status = 'complete', completed_at = now(), storage_provider = ?,"
                + " storage_key = ? where id = ?", store.provider(), baseKey, id);
        cleanupRemoteParts(store, baseKey);
        removeStaged(id);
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
            throw mapStorageFailure("photo storage is not reachable; try again", e);
        }
        return new Content(file.contentType, file.byteSize,
                body.orElseThrow(() -> AttachmentStorageException.notFound("photo file is missing")));
    }

    static AttachmentStorageException mapStorageFailure(String defaultMessage, RuntimeException e) {
        if (e instanceof AttachmentStorageException ase) {
            return ase;
        }
        if (isUnavailable(e)) {
            return AttachmentStorageException.unavailable("photo storage is unavailable; try again", e);
        }
        return AttachmentStorageException.upstreamError(defaultMessage, e);
    }

    private static boolean isUnavailable(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof UncheckedIOException || t instanceof IOException) {
                return true;
            }
            String className = t.getClass().getName();
            if (className.endsWith("SdkClientException") || className.endsWith("HttpTimeoutException")) {
                return true;
            }
            String msg = t.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains("status 5") || lower.contains("timeout") || lower.contains("timed out")
                        || lower.contains("unreachable") || lower.contains("connection refused")
                        || lower.contains("connection reset")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Deletes stale pending uploads (row first, then staged file and any remote object) older than {@code maxAgeDays}. */
    public int cleanupPending(int maxAgeDays) {
        record Stale(UUID id, String provider, String key) {}
        List<Stale> stale = jdbc.query(
                "select id, storage_provider, storage_key from attachments where status = 'pending' and created_at < now() - make_interval(days => ?)",
                (rs, i) -> new Stale(rs.getObject("id", UUID.class),
                        rs.getString("storage_provider"), rs.getString("storage_key")),
                maxAgeDays);
        int removed = 0;
        for (Stale item : stale) {
            int deleted = jdbc.update("delete from attachments where id = ? and status = 'pending'", item.id());
            if (deleted > 0) {
                removeStaged(item.id());
                if (item.provider() != null && item.key() != null && !item.provider().equals("local")) {
                    try {
                        AttachmentStorage store = stores.of(item.provider());
                        cleanupRemoteParts(store, item.key());
                        store.delete(item.key());
                    } catch (RuntimeException e) {
                        log.warn("remote pending attachment {} not removed: {}", item.id(), e.toString());
                    }
                }
                removed++;
            }
        }
        return removed;
    }

    private record PartEntry(long offset, int length) {}

    String storageKey(UUID farmId, UUID id, AttachmentStorage store) {
        if (store.provider().equals("supabase")) {
            UUID orgId = jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, farmId);
            return AttachmentStorage.sanitizeKey(orgId + "/" + farmId + "/" + id);
        }
        boolean remote = !store.provider().equals("local");
        return AttachmentStorage.sanitizeKey(remote ? farmId + "/" + id : id.toString());
    }

    static String manifestKey(String baseKey) {
        return AttachmentStorage.sanitizeKey(baseKey + "/parts/manifest");
    }

    static String partKey(String baseKey, long offset) {
        return AttachmentStorage.sanitizeKey(baseKey + "/parts/" + offset);
    }

    private List<PartEntry> readManifest(AttachmentStorage store, String baseKey) {
        Optional<InputStream> in = store.open(manifestKey(baseKey));
        if (in.isEmpty()) return new ArrayList<>();
        try (InputStream stream = in.get()) {
            String raw = new String(stream.readAllBytes(), StandardCharsets.UTF_8).trim();
            if (raw.isEmpty()) return new ArrayList<>();
            List<PartEntry> entries = new ArrayList<>();
            for (String line : raw.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] pair = trimmed.split(":");
                if (pair.length == 2) {
                    entries.add(new PartEntry(Long.parseLong(pair[0]), Integer.parseInt(pair[1])));
                }
            }
            return entries;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] encodeManifest(List<PartEntry> parts) {
        StringBuilder sb = new StringBuilder();
        for (PartEntry part : parts) {
            sb.append(part.offset()).append(':').append(part.length()).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] assembleRemoteParts(AttachmentStorage store, String baseKey, long expectedBytes) {
        List<PartEntry> parts = readManifest(store, baseKey);
        if (parts.isEmpty()) return null;
        parts.sort(java.util.Comparator.comparingLong(PartEntry::offset));
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(expectedBytes, MAX_BYTES));
        long cursor = 0;
        for (PartEntry part : parts) {
            if (part.offset() != cursor) return null;
            Optional<InputStream> streamOpt = store.open(partKey(baseKey, part.offset()));
            if (streamOpt.isEmpty()) return null;
            try (InputStream in = streamOpt.get()) {
                byte[] chunk = in.readAllBytes();
                if (chunk.length != part.length() || out.size() + chunk.length > MAX_BYTES) return null;
                out.write(chunk);
                cursor += chunk.length;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return cursor == expectedBytes ? out.toByteArray() : null;
    }

    private void cleanupRemoteParts(AttachmentStorage store, String baseKey) {
        try {
            List<PartEntry> parts = readManifest(store, baseKey);
            for (PartEntry part : parts) {
                try {
                    store.delete(partKey(baseKey, part.offset()));
                } catch (RuntimeException e) {
                    log.warn("remote staged part {} not removed: {}", partKey(baseKey, part.offset()), e.toString());
                }
            }
            store.delete(manifestKey(baseKey));
        } catch (RuntimeException e) {
            log.warn("remote staged parts for {} not removed: {}", baseKey, e.toString());
        }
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
        return jdbc.query("select id, uploaded_by, byte_size, received_bytes, sha256, status, storage_provider,"
                                + " storage_key from attachments where " + where,
                        (rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("uploaded_by", UUID.class),
                                rs.getLong("byte_size"), rs.getLong("received_bytes"), rs.getString("sha256"),
                                rs.getString("status"), rs.getString("storage_provider"), rs.getString("storage_key")),
                        args)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }
}
