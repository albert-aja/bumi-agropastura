package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FieldOpsDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.weather.RainGaugeLookup;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.stream.Stream;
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

    private static final String SELECT = "select w.*, coalesce(z.name, e.name, g.name) as target_name"
            + " from work_orders w left join zones z on z.id = w.zone_id"
            + " left join equipment e on e.id = w.equipment_id left join animal_groups g on g.id = w.group_id";

    private final JdbcTemplate jdbc;
    private final MemberService members;
    private final AttachmentService attachments;
    private final FarmMapper farms;
    private final ZoneMapper zones;
    private final RainGaugeLookup rainGaugeLookup;

    public List<WorkOrderDto> list(UUID farmId, OffsetDateTime updatedSince) {
        return listPage(farmId, updatedSince,
                com.bumi.agropastura.dto.PageResponse.MAX_LIMIT, 0).items();
    }

    public com.bumi.agropastura.dto.PageResponse<WorkOrderDto> listPage(
            UUID farmId, OffsetDateTime updatedSince, int limit, int offset) {
        int safeLimit = com.bumi.agropastura.dto.PageResponse.clampLimit(limit);
        int safeOffset = com.bumi.agropastura.dto.PageResponse.clampOffset(offset);
        String where = "w.farm_id = ?" + (updatedSince == null ? "" : " and w.updated_at > ?");
        Object[] countArgs = updatedSince == null
                ? new Object[]{farmId}
                : new Object[]{farmId, Timestamp.from(updatedSince.toInstant())};
        Long totalObj = jdbc.queryForObject("select count(*) from work_orders w where " + where, Long.class, countArgs);
        long total = totalObj == null ? 0L : totalObj;
        Object[] args = updatedSince == null
                ? new Object[]{farmId, safeLimit, safeOffset}
                : new Object[]{farmId, Timestamp.from(updatedSince.toInstant()), safeLimit, safeOffset};
        List<WorkOrderDto> headers = jdbc.query(
                SELECT + " where " + where
                        + " order by case when w.status in ('completed', 'cancelled') then 1 else 0 end,"
                        + " w.due_date nulls last, w.created_at, w.id limit ? offset ?",
                (rs, i) -> order(rs, List.of(), List.of()), args);
        if (headers.isEmpty()) {
            return com.bumi.agropastura.dto.PageResponse.of(List.of(), safeLimit, safeOffset, total);
        }
        UUID[] ids = headers.stream().map(WorkOrderDto::id).toArray(UUID[]::new);
        Map<UUID, List<ChecklistItemDto>> items = new HashMap<>();
        jdbc.query(con -> {
            var ps = con.prepareStatement(
                    "select * from work_order_checklist_items where farm_id = ? and work_order_id = any(?) order by position");
            ps.setObject(1, farmId);
            ps.setArray(2, con.createArrayOf("uuid", ids));
            return ps;
        }, rs -> {
            items.computeIfAbsent(rs.getObject("work_order_id", UUID.class), k -> new ArrayList<>()).add(item(rs));
        });
        Map<UUID, List<AttachmentRefDto>> photos = attachments.refs(farmId, "work_order");
        List<WorkOrderDto> rows = headers.stream()
                .map(h -> new WorkOrderDto(
                        h.id(), h.zoneId(), h.equipmentId(), h.groupId(), h.targetName(),
                        h.title(), h.description(), h.status(), h.priority(),
                        h.assignedTo(), h.dueDate(), h.createdAt(), h.startedAt(), h.completedAt(),
                        h.completionNote(), h.updatedAt(),
                        items.getOrDefault(h.id(), List.of()),
                        photos.getOrDefault(h.id(), List.of()),
                        h.delayReason(), h.delayRainfallMm(), h.delayedAt(), h.delayedBy()))
                .toList();
        return com.bumi.agropastura.dto.PageResponse.of(rows, safeLimit, safeOffset, total);
    }

    public WorkOrderDto get(UUID farmId, UUID id) {
        List<ChecklistItemDto> items = jdbc.query(
                "select * from work_order_checklist_items where work_order_id = ? and farm_id = ? order by position",
                (rs, i) -> item(rs), id, farmId);
        List<AttachmentRefDto> photos = attachments.refs(farmId, "work_order").getOrDefault(id, List.of());
        return jdbc.query(SELECT + " where w.id = ? and w.farm_id = ?",
                        (rs, i) -> order(rs, items, photos), id, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    @Transactional
    public UUID create(UUID farmId, WorkOrderRequest r, UUID user) {
        if (Stream.of(r.zoneId(), r.equipmentId(), r.groupId()).filter(Objects::nonNull).count() > 1) {
            throw new IllegalArgumentException("a work order has at most one target");
        }
        requireOnFarm("equipment", r.equipmentId(), farmId);
        if (r.equipmentId() != null) {
            Boolean eqRetired = jdbc.queryForObject(
                    "select retired from equipment where id = ? and farm_id = ?",
                    Boolean.class, r.equipmentId(), farmId);
            if (Boolean.TRUE.equals(eqRetired)) {
                throw new ConflictException("EQUIPMENT_RETIRED", "equipment is retired");
            }
        }
        requireOnFarm("animal_groups", r.groupId(), farmId);
        if (r.assignedTo() != null && !members.isMember(farmId, r.assignedTo())) {
            throw new IllegalArgumentException("assignee is not a member of this farm");
        }
        List<UUID> attachmentIds = r.attachmentIds() == null ? List.of() : r.attachmentIds();
        for (UUID attachmentId : attachmentIds) {
            String attStatus = jdbc.queryForList(
                            "select status from attachments where id = ? and farm_id = ?",
                            String.class, attachmentId, farmId)
                    .stream().findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("attachment not found on this farm: " + attachmentId));
            if (!"complete".equals(attStatus)) {
                throw new ConflictException("INVALID_STATE_TRANSITION",
                        "attachment is not complete: " + attachmentId);
            }
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into work_orders (id, farm_id, zone_id, equipment_id, group_id, title, description,"
                        + " priority, assigned_to, due_date, created_by) values (?,?,?,?,?,?,?,?,?,?,?)",
                id, farmId, r.zoneId(), r.equipmentId(), r.groupId(), r.title().trim(), r.description(),
                r.priority() == null ? "normal" : r.priority(), r.assignedTo(), r.dueDate(), user);
        List<ChecklistItemRequest> checklist = r.checklist() == null ? List.of() : r.checklist();
        for (int i = 0; i < checklist.size(); i++) {
            ChecklistItemRequest c = checklist.get(i);
            String watchOut = c.watchOut() == null || c.watchOut().isBlank() ? null : c.watchOut().trim();
            jdbc.update("insert into work_order_checklist_items"
                            + " (work_order_id, farm_id, position, label, required, watch_out) values (?,?,?,?,?,?)",
                    id, farmId, i + 1, c.label().trim(), c.required() == null || c.required(), watchOut);
        }
        for (UUID attachmentId : attachmentIds) {
            int linked = jdbc.update(
                    "update attachments set subject_type = 'work_order', subject_id = ?"
                            + " where id = ? and farm_id = ? and status = 'complete'",
                    id, attachmentId, farmId);
            if (linked != 1) {
                throw new ConflictException("INVALID_STATE_TRANSITION",
                        "failed to link attachment: " + attachmentId);
            }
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
            throw new ConflictException("work order is " + o.status);
        }
        return get(farmId, id);
    }

    @Transactional
    public WorkOrderDto complete(UUID farmId, UUID id, CompleteRequest r, UUID user, Role role) {
        Locked o = lock(farmId, id, user, role);
        if (o.status.equals("completed")) return get(farmId, id);
        if (!o.status.equals("in_progress")) throw new ConflictException("work order is " + o.status);
        Integer open = jdbc.queryForObject("select count(*) from work_order_checklist_items"
                + " where work_order_id = ? and required and not done", Integer.class, id);
        if (open != null && open > 0) throw new ConflictException("required checklist items are not done");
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
        if (!o.status.equals("in_progress")) throw new ConflictException("work order is " + o.status);
        jdbc.update("update work_order_checklist_items set done = ?, done_at = ?, done_by = ? where id = ?",
                r.done(), r.done() ? deviceTime(r.at()) : null, r.done() ? user : null, itemId);
        jdbc.update("update work_orders set updated_at = now() where id = ?", id);
        return get(farmId, id);
    }

    /** Marks an active work order as rain-delayed, stamping that farm-local day's gauge rainfall (NULL if missing). */
    @Transactional
    public WorkOrderDto markRainDelayed(UUID farmId, UUID id, OffsetDateTime at, UUID user, Role role) {
        Locked o = lock(farmId, id, user, role);
        if (!o.status.equals("assigned") && !o.status.equals("in_progress")) {
            throw new ConflictException("work order is " + o.status);
        }
        Timestamp delayedAt = at == null ? Timestamp.from(Instant.now()) : deviceTime(at);
        Farm farm = farms.selectById(farmId);
        ZoneId tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                ? ZoneId.of(farm.getTimezone())
                : ZoneId.of("Asia/Jakarta");
        LocalDate day = delayedAt.toInstant().atZone(tz).toLocalDate();
        BigDecimal rainMm = lookupRainMm(farmId, o.zoneId, day, tz);
        jdbc.update("update work_orders set delay_reason = 'rain_delayed', delay_rainfall_mm = ?,"
                        + " delayed_at = ?, delayed_by = ?, updated_at = now() where id = ? and farm_id = ?",
                rainMm, delayedAt, user, id, farmId);
        return get(farmId, id);
    }

    private BigDecimal lookupRainMm(UUID farmId, UUID zoneId, LocalDate day, ZoneId tz) {
        if (zoneId == null) {
            return null;
        }
        Optional<BigDecimal> zoneRain = rainGaugeLookup.zoneDailyRainMm(farmId, zoneId, day, tz);
        if (zoneRain.isPresent()) {
            return zoneRain.get();
        }
        Zone zone = zones.selectById(zoneId);
        if (zone != null && zone.getBlockId() != null) {
            return rainGaugeLookup.blockDailyRainMm(farmId, zone.getBlockId(), day, tz).orElse(null);
        }
        return null;
    }

    /** Supervisor's one-way close of an order that will not be done. */
    @Transactional
    public WorkOrderDto cancel(UUID farmId, UUID id) {
        String status = jdbc.queryForList("select status from work_orders where id = ? and farm_id = ? for update",
                        String.class, id, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (!status.equals("assigned") && !status.equals("in_progress")) {
            throw new ConflictException("work order is " + status);
        }
        jdbc.update("update work_orders set status = 'cancelled', updated_at = now() where id = ?", id);
        return get(farmId, id);
    }

    /** {@code table} is a constant from this class, never input. */
    private void requireOnFarm(String table, UUID id, UUID farmId) {
        if (id != null && jdbc.queryForList("select 1 from " + table + " where id = ? and farm_id = ?", id, farmId)
                .isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private record Locked(String status, Timestamp startedAt, UUID zoneId) {
    }

    /** Row lock so concurrent devices serialize; operators may only act on their own or unassigned orders. */
    private Locked lock(UUID farmId, UUID id, UUID user, Role role) {
        return jdbc.query("select status, assigned_to, started_at, zone_id from work_orders"
                        + " where id = ? and farm_id = ? for update",
                (rs, i) -> {
                    UUID assignee = rs.getObject("assigned_to", UUID.class);
                    if (role == Role.FIELD_OPERATOR && assignee != null && !assignee.equals(user)) {
                        throw new AccessDeniedException("work order is assigned to someone else");
                    }
                    return new Locked(rs.getString("status"), rs.getTimestamp("started_at"),
                            rs.getObject("zone_id", UUID.class));
                }, id, farmId).stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    public static Timestamp deviceTime(OffsetDateTime at) {
        if (at.toInstant().isAfter(java.time.Instant.now().plusSeconds(MAX_CLOCK_SKEW_SECONDS))) {
            throw new IllegalArgumentException("timestamp is in the future; check the device clock");
        }
        return Timestamp.from(at.toInstant());
    }


    private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant().atOffset(ZoneOffset.UTC);
    }

    private static ChecklistItemDto item(ResultSet rs) throws SQLException {
        return new ChecklistItemDto(rs.getObject("id", UUID.class), rs.getInt("position"), rs.getString("label"),
                rs.getBoolean("required"), rs.getBoolean("done"), time(rs, "done_at"),
                rs.getString("watch_out"));
    }

    private static WorkOrderDto order(ResultSet rs, List<ChecklistItemDto> items, List<AttachmentRefDto> photos)
            throws SQLException {
        return new WorkOrderDto(rs.getObject("id", UUID.class), rs.getObject("zone_id", UUID.class),
                rs.getObject("equipment_id", UUID.class), rs.getObject("group_id", UUID.class),
                rs.getString("target_name"), rs.getString("title"), rs.getString("description"), rs.getString("status"),
                rs.getString("priority"), rs.getObject("assigned_to", UUID.class),
                rs.getObject("due_date", LocalDate.class), time(rs, "created_at"), time(rs, "started_at"), time(rs, "completed_at"),
                rs.getString("completion_note"), time(rs, "updated_at"), items, photos,
                rs.getString("delay_reason"), rs.getBigDecimal("delay_rainfall_mm"),
                time(rs, "delayed_at"), rs.getObject("delayed_by", UUID.class));
    }
}
