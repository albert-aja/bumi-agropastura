package com.bumi.agropastura.audit;

import com.bumi.agropastura.audit.AuditLogDtos.AuditLogEntryDto;
import com.bumi.agropastura.audit.AuditLogDtos.AuditLogPageDto;
import com.bumi.agropastura.audit.AuditLogDtos.DiagnosticRunDto;
import com.bumi.agropastura.audit.AuditLogDtos.ZoneDiagnosticsDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only, append-only audit stream unioned from existing history tables:
 * alert_transitions, fertilizer_lot_transitions, inv_ledger, inv_lot_hold_events,
 * aqua_cohort_profile_changes, loss_decisions, calculation_runs, irrigation_plans decisions and
 * access_change_logs (module and team changes). Also exposes latest zone diagnostics for
 * flora.salinity@1, hydraulics.line@1, and hydraulics.capacity@1.
 */
@Service
@RequiredArgsConstructor
public class AuditLogService {

    public static final Set<String> ENTITY_TYPES = Set.of(
            "alert_transition",
            "fertilizer_transition",
            "inventory_ledger",
            "lot_hold",
            "aqua_profile_change",
            "loss_decision",
            "calculation_run",
            "irrigation_approval",
            "module_change",
            "team_change");

    private static final String BASE_UNION = """
            select t.id,
                   'alert_transition' as entity_type,
                   t.alert_id as entity_id,
                   coalesce(t.from_status, 'NEW') || ' -> ' || t.to_status as action,
                   t.from_status as from_value,
                   t.to_status as to_value,
                   t.actor_user_id,
                   t.actor_type,
                   t.reason,
                   a.code as detail,
                   t.created_at as occurred_at
              from alert_transitions t
              join anomaly_alerts a on a.id = t.alert_id
             where a.farm_id = ?
            union all
            select ft.id,
                   'fertilizer_transition' as entity_type,
                   ft.batch_id as entity_id,
                   coalesce(ft.from_disposition, 'NEW') || ' -> ' || ft.to_disposition as action,
                   ft.from_disposition as from_value,
                   ft.to_disposition as to_value,
                   ft.changed_by as actor_user_id,
                   'user' as actor_type,
                   ft.reason,
                   b.batch_code as detail,
                   ft.changed_at as occurred_at
              from fertilizer_lot_transitions ft
              left join fertilizer_batches b on b.id = ft.batch_id
             where ft.farm_id = ?
            union all
            select l.id,
                   'inventory_ledger' as entity_type,
                   l.lot_id as entity_id,
                   l.movement_type as action,
                   null::text as from_value,
                   l.quantity::text as to_value,
                   l.recorded_by as actor_user_id,
                   'user' as actor_type,
                   l.reason,
                   i.code as detail,
                   l.created_at as occurred_at
              from inv_ledger l
              left join inv_items i on i.id = l.item_id
             where l.farm_id = ?
            union all
            select h.id,
                   'lot_hold' as entity_type,
                   h.lot_id as entity_id,
                   h.action as action,
                   null::text as from_value,
                   h.action as to_value,
                   h.recorded_by as actor_user_id,
                   'user' as actor_type,
                   h.reason,
                   lot.lot_code as detail,
                   h.created_at as occurred_at
              from inv_lot_hold_events h
              left join inv_lots lot on lot.id = h.lot_id
             where h.farm_id = ?
            union all
            select ac.id,
                   'aqua_profile_change' as entity_type,
                   ac.cohort_id as entity_id,
                   'profile_changed' as action,
                   ac.from_version_id::text as from_value,
                   ac.to_version_id::text as to_value,
                   ac.changed_by as actor_user_id,
                   'user' as actor_type,
                   ac.reason,
                   c.code as detail,
                   ac.created_at as occurred_at
              from aqua_cohort_profile_changes ac
              left join aqua_cohorts c on c.id = ac.cohort_id
             where ac.farm_id = ?
            union all
            select ld.id,
                   'loss_decision' as entity_type,
                   lr.record_id as entity_id,
                   ld.decision as action,
                   'pending' as from_value,
                   ld.decision as to_value,
                   ld.decided_by as actor_user_id,
                   'user' as actor_type,
                   coalesce(ld.note, ld.no_photo_reason) as reason,
                   lr.loss_type as detail,
                   ld.decided_at as occurred_at
              from loss_decisions ld
              join loss_reviews lr on lr.id = ld.review_id
             where ld.farm_id = ?
            union all
            select cr.id,
                   'calculation_run' as entity_type,
                   cr.id as entity_id,
                   cr.status as action,
                   null::text as from_value,
                   cr.status as to_value,
                   cr.requested_by as actor_user_id,
                   case when cr.requested_by is null then 'system' else 'user' end as actor_type,
                   cr.error_detail as reason,
                   cr.module as detail,
                   cr.finished_at as occurred_at
              from calculation_runs cr
             where cr.farm_id = ?
            union all
            select md5(p.id::text || 'approved')::uuid,
                   'irrigation_approval' as entity_type,
                   p.id as entity_id,
                   'approved' as action,
                   null::text as from_value,
                   'approved' as to_value,
                   p.approved_by as actor_user_id,
                   'user' as actor_type,
                   null::text as reason,
                   z.code as detail,
                   p.approved_at as occurred_at
              from irrigation_plans p
              left join zones z on z.id = p.zone_id
             where p.farm_id = ? and p.approved_at is not null
            union all
            select md5(p.id::text || 'rejected')::uuid,
                   'irrigation_approval' as entity_type,
                   p.id as entity_id,
                   'rejected' as action,
                   null::text as from_value,
                   'rejected' as to_value,
                   p.rejected_by as actor_user_id,
                   'user' as actor_type,
                   p.reject_reason as reason,
                   z.code as detail,
                   p.rejected_at as occurred_at
              from irrigation_plans p
              left join zones z on z.id = p.zone_id
             where p.farm_id = ? and p.rejected_at is not null
            union all
            select md5(p.id::text || 'cancelled')::uuid,
                   'irrigation_approval' as entity_type,
                   p.id as entity_id,
                   'cancelled' as action,
                   null::text as from_value,
                   'cancelled' as to_value,
                   p.cancelled_by as actor_user_id,
                   'user' as actor_type,
                   p.cancel_reason as reason,
                   z.code as detail,
                   p.cancelled_at as occurred_at
              from irrigation_plans p
              left join zones z on z.id = p.zone_id
             where p.farm_id = ? and p.cancelled_at is not null
            union all
            select ch.id,
                   ch.entry_type as entity_type,
                   ch.subject_id as entity_id,
                   ch.action,
                   ch.old_value as from_value,
                   ch.new_value as to_value,
                   ch.actor_user_id,
                   case when ch.actor_user_id is null then 'system' else 'user' end as actor_type,
                   null::text as reason,
                   ch.subject as detail,
                   ch.created_at as occurred_at
              from access_change_logs ch
             where ch.farm_id = ?
                or (ch.farm_id is null and ch.organization_id = (select organization_id from farms where id = ?))
            """;

    /** The number of farm id placeholders in {@link #BASE_UNION}. */
    private static final int FARM_BINDS = 12;

    private final JdbcTemplate jdbc;

    public AuditLogPageDto list(UUID farmId, LocalDate from, LocalDate to, UUID actorId,
                                String entityType, String action, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        int safeOffset = Math.max(0, offset);

        List<Object> params = new ArrayList<>();
        for (int i = 0; i < FARM_BINDS; i++) params.add(farmId);

        StringBuilder where = new StringBuilder(" where 1=1");
        if (from != null) {
            where.append(" and e.occurred_at >= ?");
            params.add(from.atStartOfDay().atOffset(ZoneOffset.UTC));
        }
        if (to != null) {
            where.append(" and e.occurred_at < ?");
            params.add(to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC));
        }
        if (actorId != null) {
            where.append(" and e.actor_user_id = ?");
            params.add(actorId);
        }
        if (entityType != null && !entityType.isBlank() && ENTITY_TYPES.contains(entityType.trim())) {
            where.append(" and e.entity_type = ?");
            params.add(entityType.trim());
        }
        if (action != null && !action.isBlank()) {
            where.append(" and lower(e.action) like ?");
            params.add("%" + action.trim().toLowerCase() + "%");
        }

        String countSql = "select count(*) from (" + BASE_UNION + ") e" + where;
        Integer totalVal = jdbc.queryForObject(countSql, Integer.class, params.toArray());
        int total = totalVal == null ? 0 : totalVal;

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(safeLimit);
        pageParams.add(safeOffset);

        String dataSql = "select e.id, e.entity_type, e.entity_id, e.action, e.from_value, e.to_value,"
                + " e.actor_user_id, up.email as actor_email, e.actor_type, e.reason, e.detail, e.occurred_at"
                + " from (" + BASE_UNION + ") e"
                + " left join user_profiles up on up.user_id = e.actor_user_id"
                + where
                + " order by e.occurred_at desc, e.id desc"
                + " limit ? offset ?";

        List<AuditLogEntryDto> items = jdbc.query(dataSql, (rs, n) -> mapEntry(rs), pageParams.toArray());
        return new AuditLogPageDto(items, total, safeLimit, safeOffset);
    }

    public ZoneDiagnosticsDto zoneDiagnostics(UUID farmId, UUID zoneId) {
        DiagnosticRunDto salinity = latestForSubject(farmId, "flora.salinity", "zone", zoneId, null);
        List<DiagnosticRunDto> lines = jdbc.query(
                """
                select il.id, il.code, il.name
                  from zone_irrigation_lines zil
                  join irrigation_lines il on il.id = zil.irrigation_line_id
                 where zil.farm_id = ? and zil.zone_id = ?
                 order by il.code
                """,
                (rs, n) -> {
                    UUID lineId = rs.getObject("id", UUID.class);
                    String label = rs.getString("code") + " · " + rs.getString("name");
                    return latestForSubject(farmId, "hydraulics.line", "irrigation_line", lineId, label);
                },
                farmId, zoneId).stream().filter(java.util.Objects::nonNull).toList();
        DiagnosticRunDto capacity = latestForSubject(farmId, "hydraulics.capacity", "farm", farmId, null);
        return new ZoneDiagnosticsDto(salinity, lines, capacity);
    }

    private DiagnosticRunDto latestForSubject(UUID farmId, String moduleKey, String subjectType,
                                              UUID subjectId, String label) {
        List<DiagnosticRunDto> rows = jdbc.query(
                """
                select c.id as run_id,
                       r.module_key,
                       r.subject_type,
                       r.subject_id,
                       r.period_start::date::text as calc_date,
                       r.acceptance_status,
                       coalesce(cc.notes, '') ilike '%placeholder%'
                           or coalesce(r.flags::text, '') ilike '%placeholder%' as has_placeholders,
                       r.outputs::text as outputs_json,
                       r.flags::text as flags_json,
                       r.completeness::text as completeness_json
                  from calculation_results r
                  join calculation_runs c on c.id = r.run_id
                  left join calc_config_versions cc on cc.id = c.calc_config_version_id
                 where r.farm_id = ?
                   and r.module_key = ?
                   and r.subject_type = ?
                   and r.subject_id = ?
                 order by r.period_start desc, r.created_at desc
                 limit 1
                """,
                (rs, n) -> new DiagnosticRunDto(
                        rs.getObject("run_id", UUID.class),
                        rs.getString("module_key"),
                        rs.getString("subject_type"),
                        rs.getObject("subject_id", UUID.class),
                        label,
                        rs.getString("calc_date"),
                        rs.getString("acceptance_status"),
                        rs.getBoolean("has_placeholders"),
                        rs.getString("outputs_json"),
                        rs.getString("flags_json"),
                        rs.getString("completeness_json")),
                farmId, moduleKey, subjectType, subjectId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static AuditLogEntryDto mapEntry(ResultSet rs) throws SQLException {
        return new AuditLogEntryDto(
                rs.getObject("id", UUID.class),
                rs.getString("entity_type"),
                rs.getObject("entity_id", UUID.class),
                rs.getString("action"),
                rs.getString("from_value"),
                rs.getString("to_value"),
                rs.getObject("actor_user_id", UUID.class),
                rs.getString("actor_email"),
                rs.getString("actor_type"),
                rs.getString("reason"),
                rs.getString("detail"),
                rs.getObject("occurred_at", OffsetDateTime.class));
    }
}
