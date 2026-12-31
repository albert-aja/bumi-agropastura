package com.bumi.agropastura.events;

import com.bumi.agropastura.events.OutboxAdminDtos.OutboxEventDto;
import com.bumi.agropastura.events.OutboxAdminDtos.OutboxPageDto;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Manager-facing viewer and safe retry for {@code domain_events_outbox}.
 * Rows are never deleted; retrying a failed event resets it to {@code pending}
 * while preserving the prior error message in {@code last_error} as an audit trail.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxAdminService {

    static final Set<String> STATUSES = Set.of("pending", "published", "failed");
    private static final int MAX_ERROR_LEN = 4000;

    private final JdbcTemplate jdbc;

    public OutboxPageDto list(UUID farmId, String status, String eventType, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        int safeOffset = Math.max(0, offset);

        StringBuilder where = new StringBuilder("where farm_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(farmId);

        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toLowerCase(Locale.ROOT);
            if (!"all".equals(normalized)) {
                if (!STATUSES.contains(normalized)) {
                    throw new IllegalArgumentException("invalid status filter: " + status);
                }
                where.append(" and status = ?");
                args.add(normalized);
            }
        }
        if (eventType != null && !eventType.isBlank()) {
            where.append(" and event_type = ?");
            args.add(eventType.trim());
        }

        Integer total = jdbc.queryForObject(
                "select count(*) from domain_events_outbox " + where,
                Integer.class, args.toArray());

        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeLimit);
        pageArgs.add(safeOffset);

        List<OutboxEventDto> items = jdbc.query(
                "select id, event_type, aggregate_type, aggregate_id, status, attempt_count,"
                        + " last_error, next_attempt_at, created_at, published_at"
                        + " from domain_events_outbox " + where
                        + " order by created_at desc, id desc"
                        + " limit ? offset ?",
                OutboxAdminService::mapRow, pageArgs.toArray());

        return new OutboxPageDto(items, total == null ? 0 : total, safeLimit, safeOffset);
    }

    @Transactional
    public OutboxEventDto retry(UUID farmId, UUID eventId, UUID actorUserId) {
        record Locked(String status, int attempts, String lastError, String eventType) {}
        Locked locked = jdbc.query("""
                select status, attempt_count, last_error, event_type
                  from domain_events_outbox
                 where id = ? and farm_id = ?
                   for update""",
                (rs, i) -> new Locked(
                        rs.getString("status"),
                        rs.getInt("attempt_count"),
                        rs.getString("last_error"),
                        rs.getString("event_type")),
                eventId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));

        if (!"failed".equals(locked.status())) {
            throw new ConflictException(
                    "INVALID_STATE_TRANSITION",
                    "only failed outbox events can be retried; current status is " + locked.status());
        }

        String note = "[RETRY " + Instant.now() + " by " + actorUserId
                + "; prev_attempts=" + locked.attempts() + "]";
        String preserved = (locked.lastError() == null || locked.lastError().isBlank())
                ? note
                : note + " " + locked.lastError();
        if (preserved.length() > MAX_ERROR_LEN) {
            preserved = preserved.substring(0, MAX_ERROR_LEN);
        }

        jdbc.update("""
                update domain_events_outbox
                   set status = 'pending',
                       attempt_count = 0,
                       next_attempt_at = now(),
                       last_error = ?
                 where id = ? and farm_id = ?""",
                preserved, eventId, farmId);

        log.info("outbox event {} ({}) on farm {} queued for retry by {} (prev_attempts={})",
                eventId, locked.eventType(), farmId, actorUserId, locked.attempts());

        return jdbc.queryForObject("""
                select id, event_type, aggregate_type, aggregate_id, status, attempt_count,
                       last_error, next_attempt_at, created_at, published_at
                  from domain_events_outbox
                 where id = ? and farm_id = ?""",
                OutboxAdminService::mapRow, eventId, farmId);
    }

    private static OutboxEventDto mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new OutboxEventDto(
                rs.getObject("id", UUID.class),
                rs.getString("event_type"),
                rs.getString("aggregate_type"),
                rs.getObject("aggregate_id", UUID.class),
                rs.getString("status"),
                rs.getInt("attempt_count"),
                rs.getString("last_error"),
                toOffset(rs.getTimestamp("next_attempt_at")),
                toOffset(rs.getTimestamp("created_at")),
                toOffset(rs.getTimestamp("published_at")));
    }

    private static OffsetDateTime toOffset(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }
}
