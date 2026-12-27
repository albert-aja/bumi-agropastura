package com.bumi.agropastura.handover;

import com.bumi.agropastura.handover.ShiftHandoverDtos.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/** Append-only shift handover notes with server-computed operational snapshot counts. */
@Service
@RequiredArgsConstructor
public class ShiftHandoverService {

    public static final Set<String> SHIFTS = Set.of("morning", "afternoon", "night", "daily");
    public static final Set<String> DOMAINS = Set.of("all", "crop", "livestock", "aquaculture", "water", "equipment", "inventory");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public List<ShiftHandoverDto> list(UUID farmId, int limit) {
        int capped = Math.min(Math.max(limit, 1), 100);
        return jdbc.query(
                "select h.id, h.farm_id, h.shift_label, h.domain, h.note, h.recorded_by,"
                        + " p.display_name, h.created_at,"
                        + " coalesce((h.snapshot_json ->> 'openCriticalAlerts')::int, 0) as open_critical_alerts,"
                        + " coalesce((h.snapshot_json ->> 'unsettledFeedings')::int, 0) as unsettled_feedings,"
                        + " coalesce((h.snapshot_json ->> 'pendingIrrigationPlans')::int, 0) as pending_irrigation_plans"
                        + " from shift_handovers h"
                        + " left join user_profiles p on p.user_id = h.recorded_by"
                        + " where h.farm_id = ?"
                        + " order by h.created_at desc"
                        + " limit ?",
                (rs, i) -> new ShiftHandoverDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("farm_id", UUID.class),
                        rs.getString("shift_label"),
                        rs.getString("domain"),
                        rs.getString("note"),
                        rs.getObject("recorded_by", UUID.class),
                        rs.getString("display_name"),
                        toOffsetDateTime(rs.getObject("created_at")),
                        rs.getInt("open_critical_alerts"),
                        rs.getInt("unsettled_feedings"),
                        rs.getInt("pending_irrigation_plans")),
                farmId, capped);
    }

    @Transactional
    public ShiftHandoverDto create(UUID farmId, UUID userId, CreateShiftHandoverRequest req) {
        String shift = req.shiftLabel() == null ? "" : req.shiftLabel().trim().toLowerCase(Locale.ROOT);
        if (!SHIFTS.contains(shift)) throw new IllegalArgumentException("invalid shiftLabel: " + shift);
        String domain = (req.domain() == null || req.domain().isBlank()) ? "all" : req.domain().trim().toLowerCase(Locale.ROOT);
        if (!DOMAINS.contains(domain)) throw new IllegalArgumentException("invalid domain: " + domain);
        String note = req.note() == null ? "" : req.note().trim();
        if (note.isEmpty()) throw new IllegalArgumentException("note must not be blank");

        int criticalAlerts = countOrZero(
                "select count(*) from anomaly_alerts where farm_id = ? and status in ('OPEN', 'ACK') and severity = 'CRITICAL'",
                farmId);
        int unsettledFeedings = countOrZero(
                "select count(*) from livestock_feedings where farm_id = ? and settled_at is null",
                farmId);
        int pendingPlans = countOrZero(
                "select count(*) from irrigation_plans where farm_id = ? and status = 'proposed'",
                farmId);

        String snapJson = toJson(Map.of(
                "openCriticalAlerts", criticalAlerts,
                "unsettledFeedings", unsettledFeedings,
                "pendingIrrigationPlans", pendingPlans));

        return jdbc.queryForObject(
                "insert into shift_handovers (farm_id, shift_label, domain, note, snapshot_json, recorded_by)"
                        + " values (?, ?, ?, ?, ?::jsonb, ?)"
                        + " returning id, created_at",
                (rs, i) -> new ShiftHandoverDto(
                        rs.getObject("id", UUID.class),
                        farmId, shift, domain, note, userId, null,
                        toOffsetDateTime(rs.getObject("created_at")),
                        criticalAlerts, unsettledFeedings, pendingPlans),
                farmId, shift, domain, note, snapJson, userId);
    }

    private int countOrZero(String sql, UUID farmId) {
        try {
            Integer c = jdbc.queryForObject(sql, Integer.class, farmId);
            return c == null ? 0 : c;
        } catch (Exception e) {
            return 0;
        }
    }

    private String toJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static OffsetDateTime toOffsetDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof OffsetDateTime odt) return odt;
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }
}
