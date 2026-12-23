package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Herds and flocks. Head count is derived from an append-only event ledger. Quarantine and
 * withdrawal periods are enforced here, at the time the event happened on the device.
 */
@Service
@RequiredArgsConstructor
public class LivestockService {

    private static final String HEAD_COUNT = "g.initial_head + coalesce((select sum(case"
            + " when e.event_type = 'birth' then e.head"
            + " when e.event_type = 'mortality' or e.product = 'live_animal' then -e.head end)"
            + " from livestock_events e where e.group_id = g.id), 0)";

    private final JdbcTemplate jdbc;

    public List<PenDto> pens(UUID farmId) {
        return jdbc.query("select * from livestock_pens where farm_id = ? order by code",
                (rs, i) -> new PenDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                        rs.getBoolean("is_quarantine")),
                farmId);
    }

    public UUID createPen(UUID farmId, PenRequest r) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into livestock_pens (id, farm_id, code, name, is_quarantine) values (?,?,?,?,?)",
                id, farmId, r.code(), r.name(), r.quarantine());
        return id;
    }

    public UUID createGroup(UUID farmId, GroupRequest r) {
        requirePen(farmId, r.penId());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)"
                + " values (?,?,?,?,?,?,?)", id, farmId, r.code(), r.name(), r.species(), r.penId(), r.initialHead());
        return id;
    }

    public List<GroupDto> groups(UUID farmId) {
        return jdbc.query("select g.*, " + HEAD_COUNT + " as head_count,"
                        + " exists (select 1 from quarantine_holds q where q.group_id = g.id"
                        + "   and q.released_at is null) as quarantined,"
                        + " (select max(e.observed_at + make_interval(days => e.withdrawal_days))"
                        + "   from livestock_events e where e.group_id = g.id and e.withdrawal_days > 0"
                        + "   and e.observed_at + make_interval(days => e.withdrawal_days) > now()) as withdrawal_until"
                        + " from animal_groups g where g.farm_id = ? order by g.code",
                (rs, i) -> {
                    Timestamp until = rs.getTimestamp("withdrawal_until");
                    return new GroupDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                            rs.getString("species"), rs.getObject("pen_id", UUID.class), rs.getLong("head_count"),
                            rs.getBoolean("quarantined"),
                            until == null ? null : until.toInstant().atOffset(ZoneOffset.UTC));
                }, farmId);
    }

    @Transactional
    public UUID record(UUID farmId, UUID groupId, LivestockEventRequest r, UUID user) {
        UUID pen = lockGroup(farmId, groupId);
        // checked after the lock, so a concurrent retry of the same event is seen here
        List<Boolean> existing = jdbc.queryForList(
                "select group_id = ? and event_type = ? and recorded_by = ? from livestock_events where id = ?",
                Boolean.class, groupId, r.type(), user, r.id());
        if (!existing.isEmpty()) {
            if (existing.get(0)) return r.id();
            throw new ConflictException("event id already used");
        }
        Timestamp at = WorkOrderService.deviceTime(r.observedAt());
        validate(r);

        if (r.type().equals("output")) {
            requireNotQuarantined(groupId, at);
            requireNoWithdrawal(groupId, at);
        }
        UUID toPen = null;
        if (r.type().equals("movement")) {
            boolean toQuarantine = requirePen(farmId, r.toPenId());
            if (!toQuarantine) requireNotQuarantined(groupId, at);
            toPen = r.toPenId();
        }
        if (r.type().equals("mortality") || "live_animal".equals(r.product())) {
            Long head = jdbc.queryForObject("select " + HEAD_COUNT + " from animal_groups g where g.id = ?",
                    Long.class, groupId);
            if (head == null || r.head() > head) throw new ConflictException("only " + head + " head in this group");
        }

        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, item,"
                        + " product, from_pen_id, to_pen_id, withdrawal_days, note, observed_at, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, groupId, r.type(), r.head(), r.quantity(), r.uom(), r.item(), r.product(),
                toPen == null ? null : pen, toPen, r.withdrawalDays(), r.note(), at, user);
        if (toPen != null) jdbc.update("update animal_groups set pen_id = ? where id = ?", toPen, groupId);
        return r.id();
    }

    @Transactional
    public void quarantine(UUID farmId, UUID groupId, QuarantineRequest r, UUID user) {
        lockGroup(farmId, groupId);
        jdbc.update("insert into quarantine_holds (farm_id, group_id, reason, starts_at, created_by)"
                        + " values (?,?,?,?,?) on conflict (group_id) where released_at is null do nothing",
                farmId, groupId, r.reason().trim(), WorkOrderService.deviceTime(r.at()), user);
    }

    @Transactional
    public void release(UUID farmId, UUID groupId, ReleaseRequest r, UUID user) {
        lockGroup(farmId, groupId);
        jdbc.update("update quarantine_holds set released_at = ?, released_by = ?"
                + " where group_id = ? and released_at is null", WorkOrderService.deviceTime(r.at()), user, groupId);
    }

    static void validate(LivestockEventRequest r) {
        String missing = switch (r.type()) {
            case "feeding" -> r.quantity() == null || r.uom() == null || r.item() == null ? "item, quantity, uom" : null;
            case "weighing" -> r.quantity() == null ? "quantity" : null;
            case "health" -> r.note() == null || r.note().isBlank() ? "note" : null;
            case "treatment" -> r.item() == null || r.withdrawalDays() == null ? "item, withdrawalDays" : null;
            case "vaccination" -> r.item() == null ? "item" : null;
            case "birth", "mortality" -> r.head() == null ? "head" : null;
            case "movement" -> r.toPenId() == null ? "toPenId" : null;
            case "output" -> r.product() == null ? "product"
                    : r.product().equals("live_animal") ? (r.head() == null ? "head" : null)
                    : (r.quantity() == null || r.uom() == null ? "quantity, uom" : null);
            default -> "type";
        };
        if (missing != null) throw new IllegalArgumentException(r.type() + " needs: " + missing);
        if (!r.type().equals("output") && r.product() != null) {
            throw new IllegalArgumentException("product is only valid for output");
        }
    }

    /** Returns the group's current pen; the row lock serializes events of one group. */
    private UUID lockGroup(UUID farmId, UUID groupId) {
        return jdbc.query("select pen_id from animal_groups where id = ? and farm_id = ? for update",
                        (rs, i) -> rs.getObject("pen_id", UUID.class), groupId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    /** Returns whether the pen is a quarantine pen. */
    private boolean requirePen(UUID farmId, UUID penId) {
        return jdbc.queryForList("select is_quarantine from livestock_pens where id = ? and farm_id = ?",
                        Boolean.class, penId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private void requireNotQuarantined(UUID groupId, Timestamp at) {
        List<String> reason = jdbc.queryForList("select reason from quarantine_holds where group_id = ?"
                        + " and starts_at <= ? and (released_at is null or released_at > ?)",
                String.class, groupId, at, at);
        if (!reason.isEmpty()) throw new ConflictException("group is under quarantine: " + reason.get(0));
    }

    private void requireNoWithdrawal(UUID groupId, Timestamp at) {
        List<String> item = jdbc.queryForList("select item from livestock_events where group_id = ?"
                        + " and withdrawal_days > 0 and observed_at <= ?"
                        + " and observed_at + make_interval(days => withdrawal_days) > ?",
                String.class, groupId, at, at);
        if (!item.isEmpty()) throw new ConflictException("withdrawal period after treatment: " + item.get(0));
    }
}
