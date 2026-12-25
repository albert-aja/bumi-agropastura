package com.bumi.agropastura.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Finds produce and head movements that were accepted before anyone knew the herd was inside a withdrawal
 * period. Follows moved heads into receiving herds. Only raises alerts: no event is changed or removed.
 */
@Service
@RequiredArgsConstructor
public class WithdrawalAuditService {

    private final JdbcTemplate jdbc;
    private final AlertService alerts;
    private final ObjectMapper json;

    private record Treatment(UUID id, UUID groupId, Timestamp at, int days) {
    }

    private record Event(UUID id, String type, Timestamp at, UUID reference) {
    }

    private record Step(UUID groupId, LocalDate from) {
    }

    /** A treatment was just recorded, possibly long after it was given. */
    @Transactional
    public void onTreatment(UUID farmId, UUID treatmentId) {
        lock(farmId);
        treatments("id = ?", treatmentId).forEach(t -> scan(farmId, t, zone(farmId)));
    }

    /** Produce, a sale, a cull or a move was just recorded: it may sit in an earlier treatment's period. */
    @Transactional
    public void onLedgerEvent(UUID farmId, Timestamp at) {
        lock(farmId);
        ZoneId tz = zone(farmId);
        LocalDate day = day(at, tz);
        for (Treatment t : treatments("farm_id = ? and observed_at < ?"
                        + " and observed_at + make_interval(days => withdrawal_days + 1) >= ?",
                farmId, start(day.plusDays(1), tz), start(day, tz))) {
            scan(farmId, t, tz);
        }
    }

    private List<Treatment> treatments(String where, Object... args) {
        return jdbc.query("select id, group_id, observed_at, withdrawal_days from livestock_events"
                        + " where withdrawal_days > 0 and " + where + " order by observed_at, id",
                (rs, i) -> new Treatment(rs.getObject("id", UUID.class), rs.getObject("group_id", UUID.class),
                        rs.getTimestamp("observed_at"), rs.getInt("withdrawal_days")), args);
    }

    private void scan(UUID farmId, Treatment t, ZoneId tz) {
        LocalDate from = day(t.at(), tz);
        LocalDate until = from.plusDays(t.days());
        Set<String> found = new LinkedHashSet<>();
        Set<String> downstream = new LinkedHashSet<>();
        Map<UUID, LocalDate> visited = new HashMap<>();
        ArrayDeque<Step> queue = new ArrayDeque<>(List.of(new Step(t.groupId(), from)));
        while (!queue.isEmpty()) {
            Step step = queue.pop();
            LocalDate seen = visited.get(step.groupId());
            if (seen != null && !step.from().isBefore(seen)) continue;
            visited.put(step.groupId(), step.from());
            List<Event> events = jdbc.query("select id, event_type, observed_at, reference_id from livestock_events"
                            + " where farm_id = ? and group_id = ? and observed_at >= ? and observed_at < ?"
                            + " and event_type in ('output', 'sale', 'cull', 'transfer_out') order by observed_at, id",
                    (rs, i) -> new Event(rs.getObject("id", UUID.class), rs.getString("event_type"),
                            rs.getTimestamp("observed_at"), rs.getObject("reference_id", UUID.class)),
                    farmId, step.groupId(), start(step.from(), tz), start(until.plusDays(1), tz));
            for (Event e : events) {
                found.add(e.id().toString());
                if (!e.type().equals("transfer_out")) continue;
                jdbc.query("select group_id from livestock_events where farm_id = ? and reference_id = ?"
                        + " and event_type = 'transfer_in'", rs -> {
                    UUID to = rs.getObject("group_id", UUID.class);
                    if (!to.equals(t.groupId())) downstream.add(to.toString());
                    queue.add(new Step(to, day(e.at(), tz)));
                }, farmId, e.reference());
            }
        }
        if (found.isEmpty()) return;

        String key = "herd:" + t.groupId() + ":" + ComplianceAlerts.RETRO_WITHDRAWAL + ":" + t.id();
        // a resolved alert stays resolved unless something new turns up
        for (String details : jdbc.queryForList("select details::text from anomaly_alerts where dedup_key = ?",
                String.class, key)) {
            if (eventIds(details).containsAll(found)) return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("treatmentId", t.id().toString());
        details.put("groupId", t.groupId().toString());
        details.put("withdrawalUntilDate", until.toString());
        details.put("eventIds", new ArrayList<>(found));
        details.put("downstreamGroupIds", new ArrayList<>(downstream));
        alerts.raiseSystemAlert(farmId, null, key, ComplianceAlerts.RETRO_WITHDRAWAL, "CRITICAL",
                "Produce or animals left the herd inside a withdrawal period recorded later (advisory)",
                details, LocalDate.now(tz));
    }

    @SuppressWarnings("unchecked")
    private List<String> eventIds(String details) {
        try {
            Object ids = json.readValue(details, new TypeReference<Map<String, Object>>() {
            }).get("eventIds");
            return ids == null ? List.of() : (List<String>) ids;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("unreadable alert details", e);
        }
    }

    private void lock(UUID farmId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {
        }, "withdrawal:" + farmId);
    }

    private ZoneId zone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    private static LocalDate day(Timestamp at, ZoneId tz) {
        return LocalDate.ofInstant(at.toInstant(), tz);
    }

    private static Timestamp start(LocalDate day, ZoneId tz) {
        return Timestamp.from(day.atStartOfDay(tz).toInstant());
    }
}
