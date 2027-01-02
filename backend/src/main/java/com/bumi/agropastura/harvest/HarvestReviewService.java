package com.bumi.agropastura.harvest;

import com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto;
import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.harvest.HarvestDtos.HarvestWriteOffDto;
import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.loss.LossReviewService;
import com.bumi.agropastura.service.AlertService;
import com.bumi.agropastura.service.AttachmentService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.*;

/**
 * Closing harvest alerts requires a reason. Reviewed gap/overload facts stay closed until the facts change;
 * closing HARVEST_NOT_COLLECTED writes off the overdue bunches the supervisor saw.
 */
@Service
@RequiredArgsConstructor
public class HarvestReviewService {

    public static final Set<String> REASONS = Set.of("miscount", "spill", "rotten", "theft_suspected", "other");
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final AlertService alertService;
    private final HarvestJobs harvestJobs;
    private final ObjectMapper json;
    private final Clock clock;
    private final LossReviewService losses;
    private final AttachmentService attachments;

    public record ParsedReason(String code, String note, String stored) {}

    public static ParsedReason parseReason(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("reason is required to resolve a harvest alert");
        }
        String trimmed = raw.strip();
        int colon = trimmed.indexOf(':');
        if (colon > 0) {
            String prefix = trimmed.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String note = trimmed.substring(colon + 1).strip();
            if (REASONS.contains(prefix)) {
                String stored = note.isEmpty() ? prefix : prefix + ": " + note;
                return new ParsedReason(prefix, note.isEmpty() ? null : note, stored);
            }
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (REASONS.contains(lower)) {
            return new ParsedReason(lower, null, lower);
        }
        return new ParsedReason("other", trimmed, "other: " + trimmed);
    }

    @Transactional
    public AnomalyAlertDto resolve(AnomalyAlert alert, UUID user, String reason) {
        ParsedReason parsed = parseReason(reason);
        AnomalyAlertDto dto = alertService.transition(alert.getId(), "RESOLVED", user, parsed.stored());
        if ("HARVEST_NOT_COLLECTED".equals(alert.getCode()) && alert.getZoneId() != null) {
            BigDecimal overdue = overdueBunches(alert.getDetails());
            if (overdue != null && overdue.signum() > 0) {
                UUID writeOff = UUID.randomUUID();
                Timestamp now = Timestamp.from(clock.instant());
                int written = jdbc.update(
                        "insert into harvest_write_offs (id, farm_id, zone_id, bunches, reason, note, alert_id, recorded_by, created_at)"
                                + " values (?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict (alert_id) do nothing",
                        writeOff, alert.getFarmId(), alert.getZoneId(), overdue,
                        parsed.code(), parsed.note(), alert.getId(), user, now);
                if (written == 1) {
                    losses.onRecorded(alert.getFarmId(), LossType.HARVEST_WRITEOFF, writeOff, alert.getZoneId(),
                            losses.farmDay(alert.getFarmId(), now), overdue, null, user);
                }
                harvestJobs.block(alert.getFarmId(), alert.getZoneId());
            }
        }
        return dto;
    }

    /**
     * Codes already reviewed with the same (or broader) facts by a user, and with no live alert right now.
     * An alert whose write-off was rejected counts as not reviewed. A live alert is never blocked so its numbers stay up to date.
     */
    public Set<String> reviewedCodes(UUID subjectId, Map<String, Set<String>> signatureByCode) {
        if (signatureByCode == null || signatureByCode.isEmpty()) return Set.of();
        Set<String> blocked = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> entry : signatureByCode.entrySet()) {
            String code = entry.getKey();
            Set<String> current = entry.getValue();
            if (current == null || current.isEmpty()) continue;
            String dedupKey = subjectId + ":" + code;
            Integer live = jdbc.queryForObject(
                    "select count(*) from anomaly_alerts where dedup_key = ? and status in ('OPEN', 'ACKNOWLEDGED')",
                    Integer.class, dedupKey);
            if (live != null && live > 0) continue;

            List<String> detailTexts = jdbc.queryForList("""
                    select a.details::text
                      from anomaly_alerts a
                      join alert_transitions t on t.alert_id = a.id
                     where a.dedup_key = ?
                       and a.status = 'RESOLVED'
                       and t.to_status = 'RESOLVED'
                       and t.actor_type = 'user'
                       and not exists (select 1 from harvest_write_offs w where w.alert_id = a.id and %s)"""
                    .formatted(LossReviewService.rejected(LossType.HARVEST_WRITEOFF, "w")), String.class, dedupKey);
            for (String raw : detailTexts) {
                Set<String> prev = extractSignature(raw);
                if (!prev.isEmpty() && prev.containsAll(current)) {
                    blocked.add(code);
                    break;
                }
            }
        }
        return blocked;
    }

    /** Lists all harvest write-offs for the farm (including unflagged ones) with loss status and photos. */
    @Transactional(readOnly = true)
    public List<HarvestWriteOffDto> writeOffs(UUID farmId) {
        Map<UUID, List<AttachmentRefDto>> photos = attachments.refs(farmId, LossType.HARVEST_WRITEOFF.photoSubject());
        return jdbc.query("""
                select w.id, w.zone_id, z.code as zone_code, z.name as zone_name, w.bunches,
                       w.reason, w.note, w.alert_id, w.recorded_by, up.display_name as recorded_by_name,
                       w.created_at, lr.status as loss_status
                  from harvest_write_offs w
                  join zones z on z.id = w.zone_id
                  left join user_profiles up on up.user_id = w.recorded_by
                  left join lateral (
                      select coalesce(d.decision, 'pending') as status
                        from loss_reviews r
                        left join loss_decisions d on d.review_id = r.id
                       where r.farm_id = w.farm_id
                         and r.loss_type = 'harvest_writeoff'
                         and r.record_id = w.id
                       order by r.created_at desc
                       limit 1
                  ) lr on true
                 where w.farm_id = ?
                 order by w.created_at desc, w.id
                 limit 200""",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new HarvestWriteOffDto(
                            id,
                            rs.getObject("zone_id", UUID.class),
                            rs.getString("zone_code"),
                            rs.getString("zone_name"),
                            rs.getBigDecimal("bunches"),
                            rs.getString("reason"),
                            rs.getString("note"),
                            rs.getObject("alert_id", UUID.class),
                            rs.getObject("recorded_by", UUID.class),
                            rs.getString("recorded_by_name"),
                            rs.getObject("created_at", java.time.OffsetDateTime.class),
                            rs.getString("loss_status"),
                            photos.getOrDefault(id, List.of()));
                },
                farmId);
    }

    private Set<String> extractSignature(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) return Set.of();
        try {
            Map<String, Object> map = json.readValue(rawJson, MAP);
            Object sig = map.get("signature");
            if (sig instanceof Collection<?> col) {
                Set<String> out = new LinkedHashSet<>();
                for (Object item : col) {
                    if (item != null) out.add(item.toString());
                }
                return out;
            }
        } catch (Exception ignored) {
            return Set.of();
        }
        return Set.of();
    }

    private static BigDecimal overdueBunches(Map<String, Object> details) {
        if (details == null) return null;
        Object raw = details.get("overdueBunches");
        if (raw == null) return null;
        if (raw instanceof BigDecimal bd) return bd;
        if (raw instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try {
            return new BigDecimal(raw.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
