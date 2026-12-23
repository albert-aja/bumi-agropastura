package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FieldOpsDtos.*;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Work orders and checklists. State only moves forward (assigned -> in_progress -> completed).
 * Repeating a change that already happened is a no-op, so offline retries are safe; anything that
 * contradicts the server state is a 409 for the client to review, never an overwrite.
 */
@Service
@RequiredArgsConstructor
public class WorkOrderService {

    private static final long MAX_CLOCK_SKEW_SECONDS = 300;

    private final JdbcTemplate jdbc;

    public List<WorkOrderDto> list(UUID farmId, OffsetDateTime updatedSince) {
        String where = "farm_id = ?" + (updatedSince == null ? "" : " and updated_at > ?");
        Object[] args = updatedSince == null
                ? new Object[]{farmId}
                : new Object[]{farmId, Timestamp.from(updatedSince.toInstant())};
        Map<UUID, List<ChecklistItemDto>> items = new HashMap<>();
        jdbc.query("select * from work_order_checklist_items where farm_id = ? order by position", rs -> {
            items.computeIfAbsent(rs.getObject("work_order_id", UUID.class), k -> new ArrayList<>()).add(item(rs));
        }, farmId);
        return jdbc.query("select * from work_orders where " + where
                        + " order by due_date nulls last, created_at, id",
                (rs, i) -> order(rs, items.getOrDefault(rs.getObject("id", UUID.class), List.of())), args);
    }

    public WorkOrderDto get(UUID farmId, UUID id) {
        List<ChecklistItemDto> items = jdbc.query(
                "select * from work_order_checklist_items where work_order_id = ? and farm_id = ? order by position",
                (rs, i) -> item(rs), id, farmId);
        return jdbc.query("select * from work_orders where id = ? and farm_id = ?",
                        (rs, i) -> order(rs, items), id, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    @Transactional
    public UUID create(UUID farmId, WorkOrderRequest r, UUID user) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into work_orders (id, farm_id, zone_id, title, description, priority, assigned_to,"
                        + " due_date, created_by) values (?,?,?,?,?,?,?,?,?)",
                id, farmId, r.zoneId(), r.title().trim(), r.description(),
                r.priority() == null ? "normal" : r.priority(), r.assignedTo(), r.dueDate(), user);
        List<ChecklistItemRequest> checklist = r.checklist() == null ? List.of() : r.checklist();
        for (int i = 0; i < checklist.size(); i++) {
            ChecklistItemRequest c = checklist.get(i);
            jdbc.update("insert into work_order_checklist_items (work_order_id, farm_id, position, label, required)"
                            + " values (?,?,?,?,?)",
                    id, farmId, i + 1, c.label().trim(), c.required() == null || c.required());
        }
        return id;
    }

    @Transactional
    public WorkOrderDto start(UUID farmId, UUID id, OffsetDateTime at, UUID user, Role role) {
        Locked o = lock(farmId, id, user, role);
        if (o.status.equals("assigned")) {
            jdbc.update("update work_orders set status = 'in_progress', started_at = ?, started_by = ?,"
                    + " updated_at = now() where id = ?", deviceTime(at), user, id);
        } else if (!o.status.equals("in_progress")) {
            throw conflict("work order is " + o.status);
        }
        return get(farmId, id);
    }

    @Transactional
    public WorkOrderDto complete(UUID farmId, UUID id, CompleteRequest r, UUID user, Role role) {
        Locked o = lock(farmId, id, user, role);
        if (o.status.equals("completed")) return get(farmId, id);
        if (!o.status.equals("in_progress")) throw conflict("work order is " + o.status);
        Integer open = jdbc.queryForObject("select count(*) from work_order_checklist_items"
                + " where work_order_id = ? and required and not done", Integer.class, id);
        if (open != null && open > 0) throw conflict("required checklist items are not done");
        Timestamp at = deviceTime(r.at());
        if (at.before(o.startedAt)) throw new IllegalArgumentException("completion is before start");
        jdbc.update("update work_orders set status = 'completed', completed_at = ?, completed_by = ?,"
                + " completion_note = ?, updated_at = now() where id = ?", at, user, r.note(), id);
        return get(farmId, id);
    }

    @Transactional
    public WorkOrderDto setChecklistItem(UUID farmId, UUID id, UUID itemId, ChecklistRequest r, UUID user, Role role) {
        Locked o = lock(farmId, id, user, role);
        List<Boolean> current = jdbc.queryForList(
                "select done from work_order_checklist_items where id = ? and work_order_id = ?",
                Boolean.class, itemId, id);
        if (current.isEmpty()) throw new AccessDeniedException("access denied");
        if (current.get(0).equals(r.done())) return get(farmId, id);
        if (!o.status.equals("in_progress")) throw conflict("work order is " + o.status);
        jdbc.update("update work_order_checklist_items set done = ?, done_at = ?, done_by = ? where id = ?",
                r.done(), r.done() ? deviceTime(r.at()) : null, r.done() ? user : null, itemId);
        jdbc.update("update work_orders set updated_at = now() where id = ?", id);
        return get(farmId, id);
    }

    private record Locked(String status, Timestamp startedAt) {
    }

    /** Row lock so concurrent devices serialize; operators may only act on their own or unassigned orders. */
    private Locked lock(UUID farmId, UUID id, UUID user, Role role) {
        return jdbc.query("select status, assigned_to, started_at from work_orders"
                        + " where id = ? and farm_id = ? for update",
                (rs, i) -> {
                    UUID assignee = rs.getObject("assigned_to", UUID.class);
                    if (role == Role.FIELD_OPERATOR && assignee != null && !assignee.equals(user)) {
                        throw new AccessDeniedException("work order is assigned to someone else");
                    }
                    return new Locked(rs.getString("status"), rs.getTimestamp("started_at"));
                }, id, farmId).stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    static Timestamp deviceTime(OffsetDateTime at) {
        if (at.toInstant().isAfter(java.time.Instant.now().plusSeconds(MAX_CLOCK_SKEW_SECONDS))) {
            throw new IllegalArgumentException("timestamp is in the future; check the device clock");
        }
        return Timestamp.from(at.toInstant());
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }

    private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant().atOffset(ZoneOffset.UTC);
    }

    private static ChecklistItemDto item(ResultSet rs) throws SQLException {
        return new ChecklistItemDto(rs.getObject("id", UUID.class), rs.getInt("position"), rs.getString("label"),
                rs.getBoolean("required"), rs.getBoolean("done"), time(rs, "done_at"));
    }

    private static WorkOrderDto order(ResultSet rs, List<ChecklistItemDto> items) throws SQLException {
        return new WorkOrderDto(rs.getObject("id", UUID.class), rs.getObject("zone_id", UUID.class),
                rs.getString("title"), rs.getString("description"), rs.getString("status"),
                rs.getString("priority"), rs.getObject("assigned_to", UUID.class),
                rs.getObject("due_date", LocalDate.class), time(rs, "started_at"), time(rs, "completed_at"),
                rs.getString("completion_note"), time(rs, "updated_at"), items);
    }
}
