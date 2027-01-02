package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto;
import com.bumi.agropastura.dto.PageResponse;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AlertTransition;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.mapper.AlertTransitionMapper;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.notify.OperationalAlertNotificationHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * User-driven alert state changes, plus system alerts that no calculation run raises (e.g. the cascade cap).
 * The DB trigger re-validates and applies each transition.
 */
@Service
public class AlertService {

    private final AnomalyAlertMapper alerts;
    private final AlertTransitionMapper transitions;
    private final DomainEventPublisher events;

    public AlertService(AnomalyAlertMapper alerts, AlertTransitionMapper transitions) {
        this(alerts, transitions, null);
    }

    @Autowired
    public AlertService(AnomalyAlertMapper alerts, AlertTransitionMapper transitions, DomainEventPublisher events) {
        this.alerts = alerts;
        this.transitions = transitions;
        this.events = events;
    }

    public AnomalyAlert get(UUID id) {
        AnomalyAlert a = alerts.selectById(id);
        if (a == null) throw new org.springframework.security.access.AccessDeniedException("access denied");
        return a;
    }

    private static final Set<String> VALID_STATUSES = Set.of("OPEN", "ACKNOWLEDGED", "RESOLVED");
    private static final Set<String> VALID_SEVERITIES = Set.of("INFO", "WARNING", "CRITICAL");

    public record AlertFilter(UUID zoneId, boolean includeResolved, OffsetDateTime updatedSince,
                              boolean includeHarvest, String status, String severity, LocalDate from, LocalDate to,
                              int limit, int offset, String q) {
        public AlertFilter(UUID zoneId, boolean includeResolved, OffsetDateTime updatedSince,
                           boolean includeHarvest, String status, String severity, LocalDate from, LocalDate to,
                           int limit, int offset) {
            this(zoneId, includeResolved, updatedSince, includeHarvest, status, severity, from, to, limit, offset, null);
        }
    }

    public List<AnomalyAlertDto> list(Collection<UUID> farmIds, UUID zoneId, boolean includeResolved) {
        return list(farmIds, zoneId, includeResolved, null, true);
    }

    public List<AnomalyAlertDto> list(Collection<UUID> farmIds, UUID zoneId, boolean includeResolved,
                                      OffsetDateTime updatedSince) {
        return list(farmIds, zoneId, includeResolved, updatedSince, true);
    }

    public List<AnomalyAlertDto> list(Collection<UUID> farmIds, UUID zoneId, boolean includeResolved,
                                      OffsetDateTime updatedSince, boolean includeHarvest) {
        return list(farmIds, new AlertFilter(zoneId, includeResolved, updatedSince, includeHarvest,
                null, null, null, null, PageResponse.MAX_LIMIT, 0, null));
    }

    public List<AnomalyAlertDto> list(Collection<UUID> farmIds, AlertFilter f) {
        return listPage(farmIds, f).items();
    }

    public PageResponse<AnomalyAlertDto> listPage(Collection<UUID> farmIds, AlertFilter f) {
        int limit = PageResponse.clampLimit(f.limit());
        int offset = PageResponse.clampOffset(f.offset());
        if (farmIds.isEmpty()) return PageResponse.of(List.of(), limit, offset, 0);
        String status = f.status() == null || f.status().isBlank() ? null : f.status().trim().toUpperCase();
        String severity = f.severity() == null || f.severity().isBlank() ? null : f.severity().trim().toUpperCase();
        if (status != null && !VALID_STATUSES.contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown alert status");
        }
        if (severity != null && !VALID_SEVERITIES.contains(severity)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown alert severity");
        }
        String qText = f.q() == null || f.q().isBlank() ? null : f.q().trim();
        LambdaQueryWrapper<AnomalyAlert> countQ = buildQuery(farmIds, f, status, severity, qText);
        Long totalObj = alerts.selectCount(countQ);
        long total = totalObj == null ? 0L : totalObj;
        LambdaQueryWrapper<AnomalyAlert> dataQ = buildQuery(farmIds, f, status, severity, qText)
                .orderByDesc(AnomalyAlert::getLastSeenDate)
                .orderByDesc(AnomalyAlert::getCreatedAt)
                .orderByDesc(AnomalyAlert::getId)
                .last("limit " + limit + " offset " + offset);
        List<AnomalyAlertDto> items = alerts.selectList(dataQ).stream().map(RunService::toDto).toList();
        return PageResponse.of(items, limit, offset, total);
    }

    private LambdaQueryWrapper<AnomalyAlert> buildQuery(Collection<UUID> farmIds, AlertFilter f,
                                                        String status, String severity, String qText) {
        LambdaQueryWrapper<AnomalyAlert> q = new LambdaQueryWrapper<AnomalyAlert>()
                .in(AnomalyAlert::getFarmId, farmIds);
        if (f.zoneId() != null) q.eq(AnomalyAlert::getZoneId, f.zoneId());
        if (status != null) {
            q.eq(AnomalyAlert::getStatus, status);
        } else if (!f.includeResolved()) {
            q.in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED");
        }
        if (!f.includeHarvest()) q.apply("code not like 'HARVEST\\_%'");
        if (severity != null) q.eq(AnomalyAlert::getSeverity, severity);
        if (f.from() != null) q.ge(AnomalyAlert::getLastSeenDate, f.from());
        if (f.to() != null) q.le(AnomalyAlert::getFirstSeenDate, f.to());
        if (f.updatedSince() != null) {
            LocalDate sinceDate = f.updatedSince().toLocalDate();
            q.and(w -> w.ge(AnomalyAlert::getCreatedAt, f.updatedSince())
                    .or().ge(AnomalyAlert::getResolvedAt, f.updatedSince())
                    .or().ge(AnomalyAlert::getLastSeenDate, sinceDate));
        }
        if (qText != null) {
            String pattern = "%" + PageResponse.escapeLike(qText) + "%";
            q.and(w -> w.apply("code ilike {0} escape '\\'", pattern)
                    .or().apply("message ilike {0} escape '\\'", pattern)
                    .or().apply("zone_id in (select z.id from zones z where z.farm_id = anomaly_alerts.farm_id"
                            + " and (z.code ilike {0} escape '\\' or z.name ilike {0} escape '\\'))", pattern));
        }
        return q;
    }

    public List<AlertTransition> transitions(UUID alertId) {
        return transitions.selectList(new LambdaQueryWrapper<AlertTransition>()
                .eq(AlertTransition::getAlertId, alertId)
                .orderByAsc(AlertTransition::getCreatedAt));
    }

    /**
     * Raises a run-less system alert for {@code zone:code}. A live (OPEN/ACKNOWLEDGED) alert with that key is
     * reused: severity and message are replaced, the occurrence count goes up by one and last_seen_date moves
     * forward. Details are merged key by key: new values replace old ones, <b>except</b> the
     * {@link #EARLIEST_DATE_KEYS} (ISO dates such as {@code staleFrom}), which keep the earliest of old and new.
     * A live alert may be the only record of a window that still needs recalculation, so a later sighting must
     * never shrink it (over-reporting is safe, under-reporting is not); keys missing from the new details are kept.
     * Without a live alert a new one is created with a {@code null -> OPEN} system transition and no run id.
     * Callers serialise per zone (the job transaction holds the zone's advisory lock).
     */
    @Transactional
    public UUID raiseSystemAlert(Zone zone, String code, String severity, String message,
                                 Map<String, Object> details, LocalDate date) {
        return raiseSystemAlert(zone.getFarmId(), zone.getId(), zone.getId() + ":" + code, code, severity, message,
                details, date);
    }

    /** As above with an explicit dedup key; {@code zoneId} null raises a farm-level alert. */
    @Transactional
    public UUID raiseSystemAlert(UUID farmId, UUID zoneId, String dedupKey, String code, String severity, String message,
                                 Map<String, Object> details, LocalDate date) {
        AnomalyAlert cur = alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getDedupKey, dedupKey).in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED"));
        if (cur != null) {
            cur.setSeverity(severity);
            cur.setMessage(message);
            cur.setDetails(mergeDetails(cur.getDetails(), details));
            cur.setLastSeenDate(date.isAfter(cur.getLastSeenDate()) ? date : cur.getLastSeenDate());
            cur.setOccurrenceCount((cur.getOccurrenceCount() == null ? 1 : cur.getOccurrenceCount()) + 1);
            alerts.updateById(cur);
            return cur.getId();
        }
        AnomalyAlert n = new AnomalyAlert();
        n.setFarmId(farmId);
        n.setZoneId(zoneId);
        n.setDedupKey(dedupKey);
        n.setCode(code);
        n.setSeverity(severity);
        n.setMessage(message);
        n.setDetails(details);
        n.setFirstSeenDate(date);
        n.setLastSeenDate(date);
        alerts.insert(n);
        AlertTransition t = new AlertTransition();
        t.setAlertId(n.getId());
        t.setToStatus("OPEN");
        t.setActorType("system");
        t.setReason("raised by system");
        transitions.insert(t);
        if (events != null && OperationalAlertNotificationHandler.shouldNotify(code, severity)) {
            events.publish(farmId, DomainEventPublisher.OPERATIONAL_ALERT_RAISED, "anomaly_alert", n.getId(),
                    Map.of("code", code, "severity", severity, "message", message == null ? code : message));
        }
        return n.getId();
    }

    /** Detail keys holding ISO dates where a repeat sighting keeps the earliest value (see raiseSystemAlert). */
    public static final Set<String> EARLIEST_DATE_KEYS = Set.of("staleFrom", "originDate");

    static Map<String, Object> mergeDetails(Map<String, Object> old, Map<String, Object> fresh) {
        Map<String, Object> merged = new LinkedHashMap<>(old == null ? Map.of() : old);
        if (fresh != null) merged.putAll(fresh);
        for (String k : EARLIEST_DATE_KEYS) {
            LocalDate a = isoDate(old == null ? null : old.get(k));
            LocalDate b = isoDate(fresh == null ? null : fresh.get(k));
            if (a != null && (b == null || a.isBefore(b))) merged.put(k, a.toString());
        }
        return merged;
    }

    private static LocalDate isoDate(Object v) {
        if (v == null) return null;
        try {
            return LocalDate.parse(v.toString());
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    /** target: ACKNOWLEDGED or RESOLVED. */
    @Transactional
    public AnomalyAlertDto transition(UUID alertId, String target, UUID userId, String reason) {
        AnomalyAlert a = alerts.selectById(alertId);
        if (!AlertLifecycle.isAllowed(a.getStatus(), target, "user")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "alert is " + a.getStatus() + "; cannot move to " + target);
        }
        if ("RESOLVED".equals(target) && ComplianceAlerts.CODES.contains(a.getCode())
                && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("say why this compliance alert is resolved");
        }
        AlertTransition t = new AlertTransition();
        t.setAlertId(alertId);
        t.setFromStatus(a.getStatus());
        t.setToStatus(target);
        t.setActorType("user");
        t.setActorUserId(userId);
        t.setReason(reason);
        transitions.insert(t);
        return RunService.toDto(alerts.selectById(alertId));
    }
}
