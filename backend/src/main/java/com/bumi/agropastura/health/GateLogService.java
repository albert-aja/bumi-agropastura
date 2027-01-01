package com.bumi.agropastura.health;

import com.bumi.agropastura.dto.PageResponse;
import com.bumi.agropastura.health.GateLogDtos.*;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.WorkOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Append-only: a check-in is one row, the departure a second row in another table. */
@Service
@RequiredArgsConstructor
public class GateLogService {

    private static final String SELECT = "select l.id, l.gate_code, l.gate_name, l.visitor_category, l.visitor_name,"
            + " l.organization_name, l.vehicle_plate, l.wheel_dip_verified, l.disinfection_method, l.notes,"
            + " l.prior_farm_visited, l.risk_focus, l.qr_payload_ref, l.checked_in_at, o.checked_out_at,"
            + " o.notes as check_out_notes, l.recorded_by, l.source_client";
    private static final String FROM = " from biosecurity_gate_logs l"
            + " left join biosecurity_gate_checkouts o on o.gate_log_id = l.id";

    private final JdbcTemplate jdbc;

    public PageResponse<GateLogDto> list(UUID farmId, String category, String vehiclePlate, LocalDate from,
                                         LocalDate to, Boolean onSite, Integer limit, Integer offset) {
        StringBuilder where = new StringBuilder(" where l.farm_id = ?");
        List<Object> args = new ArrayList<>(List.of(farmId));
        if (blankToNull(category) != null) {
            where.append(" and l.visitor_category = ?");
            args.add(category);
        }
        String plate = normalizePlate(vehiclePlate);
        if (plate != null) {
            where.append(" and position(? in l.vehicle_plate) > 0");
            args.add(plate);
        }
        // The dates are days on the farm, not on the server.
        if (from != null || to != null) {
            ZoneId zone = ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
            if (from != null) {
                where.append(" and l.checked_in_at >= ?");
                args.add(Timestamp.from(from.atStartOfDay(zone).toInstant()));
            }
            if (to != null) {
                where.append(" and l.checked_in_at < ?");
                args.add(Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant()));
            }
        }
        if (Boolean.TRUE.equals(onSite)) where.append(" and o.id is null");

        long total = jdbc.queryForObject("select count(*)" + FROM + where, Long.class, args.toArray());
        int size = PageResponse.clampLimit(limit);
        int skip = PageResponse.clampOffset(offset);
        args.add(size);
        args.add(skip);
        List<GateLogDto> items = jdbc.query(SELECT + FROM + where
                + " order by l.checked_in_at desc, l.id limit ? offset ?", (rs, i) -> map(rs), args.toArray());
        return PageResponse.of(items, size, skip, total);
    }

    @Transactional
    public GateLogDto checkIn(UUID farmId, GateLogRequest request, UUID user) {
        String visitor = blankToNull(request.visitorName());
        String plate = normalizePlate(request.vehiclePlate());
        if (visitor == null && plate == null) {
            throw new IllegalArgumentException("a visitor name or a vehicle plate is required");
        }
        UUID id = request.id() == null ? UUID.randomUUID() : request.id();
        String[] risks = request.riskFocus() == null || request.riskFocus().isEmpty()
                ? null : request.riskFocus().stream().distinct().toArray(String[]::new);
        Timestamp at = request.checkedInAt() == null
                ? Timestamp.from(Instant.now()) : WorkOrderService.deviceTime(request.checkedInAt());
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                    "insert into biosecurity_gate_logs (id, organization_id, farm_id, gate_code, gate_name,"
                            + " visitor_category, visitor_name, organization_name, vehicle_plate, wheel_dip_verified,"
                            + " disinfection_method, notes, prior_farm_visited, risk_focus, qr_payload_ref,"
                            + " checked_in_at, recorded_by, source_client)"
                            + " select ?, f.organization_id, f.id, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?"
                            + " from farms f where f.id = ?");
            Object[] values = {id, blankToNull(request.gateCode()), blankToNull(request.gateName()),
                    request.visitorCategory(), visitor, blankToNull(request.organizationName()), plate,
                    Boolean.TRUE.equals(request.wheelDipVerified()), blankToNull(request.disinfectionMethod()),
                    blankToNull(request.notes()), blankToNull(request.priorFarmVisited()),
                    risks == null ? null : connection.createArrayOf("text", risks),
                    blankToNull(request.qrPayloadRef()), at, user, source(request.sourceClient()), farmId};
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            return statement;
        });
        return get(farmId, id);
    }

    @Transactional
    public GateLogDto checkOut(UUID farmId, UUID logId, GateCheckOutRequest request, UUID user) {
        List<Timestamp> arrived = jdbc.queryForList(
                "select checked_in_at from biosecurity_gate_logs where id = ? and farm_id = ?",
                Timestamp.class, logId, farmId);
        if (arrived.isEmpty()) throw new AccessDeniedException("access denied");
        Timestamp at = request.checkedOutAt() == null
                ? Timestamp.from(Instant.now()) : WorkOrderService.deviceTime(request.checkedOutAt());
        if (at.before(arrived.get(0))) {
            throw new IllegalArgumentException("check-out cannot be earlier than check-in");
        }
        int added = jdbc.update("insert into biosecurity_gate_checkouts"
                        + " (farm_id, gate_log_id, checked_out_at, notes, recorded_by, source_client)"
                        + " values (?,?,?,?,?,?) on conflict (gate_log_id) do nothing",
                farmId, logId, at, blankToNull(request.notes()), user, source(request.sourceClient()));
        if (added == 0) throw new ConflictException("this visitor has already checked out");
        return get(farmId, logId);
    }

    private GateLogDto get(UUID farmId, UUID id) {
        return jdbc.queryForObject(SELECT + FROM + " where l.farm_id = ? and l.id = ?", (rs, i) -> map(rs), farmId, id);
    }

    private static String source(String sourceClient) {
        return sourceClient == null ? "web" : sourceClient;
    }

    static String normalizePlate(String plate) {
        String text = blankToNull(plate);
        return text == null ? null : text.replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static GateLogDto map(ResultSet rs) throws SQLException {
        Array risks = rs.getArray("risk_focus");
        return new GateLogDto(
                rs.getObject("id", UUID.class),
                rs.getString("gate_code"),
                rs.getString("gate_name"),
                rs.getString("visitor_category"),
                rs.getString("visitor_name"),
                rs.getString("organization_name"),
                rs.getString("vehicle_plate"),
                rs.getBoolean("wheel_dip_verified"),
                rs.getString("disinfection_method"),
                rs.getString("notes"),
                rs.getString("prior_farm_visited"),
                risks == null ? null : List.of((String[]) risks.getArray()),
                rs.getString("qr_payload_ref"),
                rs.getObject("checked_in_at", OffsetDateTime.class),
                rs.getObject("checked_out_at", OffsetDateTime.class),
                rs.getString("check_out_notes"),
                rs.getObject("recorded_by", UUID.class),
                rs.getString("source_client"));
    }
}
