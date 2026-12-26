package com.bumi.agropastura.fire;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.fire.FireDtos.*;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.AlertPlanApplier;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Patrol writes. Ids come from the phone, so everything here is safe to send twice. */
@Service
@RequiredArgsConstructor
public class PatrolService {

    static final String SMOKE_CODE = "FIRE_PATROL_SMOKE";
    static final Set<String> QUESTIONS =
            Set.of("smoke_or_fire", "dry_fuel", "firebreak_clear", "water_usable", "burning_nearby");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AlertPlanApplier applier;
    private final DomainEventPublisher events;
    private final Clock clock;

    private record Patrol(UUID farmId, UUID startedBy, OffsetDateTime finishedAt) {
    }

    private record PointCoords(double lat, double lon) {
    }

    @Transactional
    public void start(UUID farmId, StartPatrolRequest r, UUID user) {
        jdbc.update("insert into fire_patrols (id, farm_id, started_by, started_at) values (?,?,?,?)"
                + " on conflict (id) do nothing", r.id(), farmId, user, r.startedAt());
        Patrol p = find(r.id());
        if (!p.farmId().equals(farmId) || !p.startedBy().equals(user)) {
            throw new AccessDeniedException("access denied");
        }
    }

    @Transactional
    public void addStop(UUID farmId, UUID patrolId, StopRequest r, UUID user, Role role) {
        Patrol p = owned(farmId, patrolId, user, role);
        if (p.finishedAt() != null && r.at().isAfter(p.finishedAt())) {
            throw new ConflictException("the patrol is already finished");
        }
        if (!QUESTIONS.containsAll(r.answers().keySet()) || r.answers().values().stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("unknown or empty answer");
        }
        if ((r.lat() == null) != (r.lon() == null)) {
            throw new IllegalArgumentException("latitude and longitude go together");
        }
        boolean smoke = Boolean.TRUE.equals(r.answers().get("smoke_or_fire"));
        String note = r.note() == null || r.note().isBlank() ? null : r.note().strip();
        if (smoke && note == null && r.photoCount() == 0) {
            throw new IllegalArgumentException("smoke or fire needs a photo or a note");
        }
        Double pointDistanceM = null;
        if (r.pointId() != null) {
            // Allow retired points so offline stops synced later still attach cleanly, but reject foreign farms.
            PointCoords pt = jdbc.query(
                    "select latitude, longitude from fire_patrol_points where id = ? and farm_id = ?",
                    (rs, i) -> new PointCoords(rs.getDouble(1), rs.getDouble(2)),
                    r.pointId(), farmId)
                    .stream().findFirst()
                    .orElseThrow(() -> new AccessDeniedException("access denied"));
            if (r.lat() != null && r.lon() != null) {
                pointDistanceM = Geo.distanceKm(r.lat(), r.lon(), pt.lat(), pt.lon()) * 1000.0;
            }
        }
        int added = jdbc.update("insert into fire_patrol_stops (id, patrol_id, farm_id, at, latitude, longitude,"
                        + " accuracy_m, answers, note, point_id, point_distance_m)"
                        + " values (?,?,?,?,?,?,?,?::jsonb,?,?,?) on conflict (id) do nothing",
                r.id(), patrolId, farmId, r.at(), r.lat(), r.lon(), r.accuracyM(), write(r.answers()), note,
                r.pointId(), pointDistanceM);
        if (added == 0) {
            Integer same = jdbc.queryForObject("select count(*) from fire_patrol_stops where id = ?"
                    + " and patrol_id = ?", Integer.class, r.id(), patrolId);
            if (same == null || same == 0) throw new AccessDeniedException("access denied");
            return;
        }
        if (smoke) raiseSmoke(farmId, r, user, note);
    }

    @Transactional
    public void finish(UUID farmId, UUID patrolId, FinishRequest r, UUID user, Role role) {
        owned(farmId, patrolId, user, role);
        jdbc.update("update fire_patrols set finished_at = ? where id = ? and finished_at is null", r.at(), patrolId);
    }

    private void raiseSmoke(UUID farmId, StopRequest r, UUID user, String note) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        AlertDraft draft = new AlertDraft(SMOKE_CODE, AlertDraft.CRITICAL,
                "Patrol reports smoke or fire" + (note == null ? "" : ": " + note),
                note == null ? Map.of("stopId", r.id().toString()) : Map.of("stopId", r.id().toString(), "note", note));
        applier.apply(farmId, null, r.at().atZoneSameInstant(ZoneId.of(zone)).toLocalDate(), null,
                AlertLifecycle.plan(List.of(), List.of(draft), true),
                code -> farmId + ":" + SMOKE_CODE + ":" + r.id());
        // a stop synced a day late is history, not news: the alert stays, the message does not go out
        if (r.at().isBefore(OffsetDateTime.now(clock).minusHours(24))) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("seenAt", r.at().toString());
        payload.put("reportedBy", user.toString());
        if (note != null) payload.put("note", note);
        events.publish(farmId, DomainEventPublisher.FIRE_SMOKE_REPORTED, "fire_patrol_stop", r.id(), payload);
    }

    private Patrol owned(UUID farmId, UUID patrolId, UUID user, Role role) {
        Patrol p = find(patrolId);
        if (!p.farmId().equals(farmId)
                || (!p.startedBy().equals(user) && role == Role.FIELD_OPERATOR)) {
            throw new AccessDeniedException("access denied");
        }
        return p;
    }

    private Patrol find(UUID id) {
        return jdbc.query("select farm_id, started_by, finished_at from fire_patrols where id = ? for update",
                        (rs, i) -> new Patrol(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                                rs.getObject(3, OffsetDateTime.class)), id)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private String write(Map<String, Boolean> answers) {
        try {
            return json.writeValueAsString(answers);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
