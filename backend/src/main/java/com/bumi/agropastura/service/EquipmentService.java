package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.EquipmentDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** Equipment and facilities. Hour meter and status are derived from the append-only log. */
@Service
@RequiredArgsConstructor
public class EquipmentService {

    private final JdbcTemplate jdbc;

    public List<EquipmentDto> list(UUID farmId) {
        return jdbc.query("select e.*,"
                        + " greatest(e.initial_hours, (select max(l.engine_hours) from equipment_logs l"
                        + "   where l.equipment_id = e.id)) as hours,"
                        + " exists (select 1 from equipment_logs b where b.equipment_id = e.id"
                        + "   and b.log_type = 'breakdown' and not exists (select 1 from equipment_logs r"
                        + "   where r.equipment_id = e.id and r.back_in_service"
                        + "   and r.observed_at >= b.observed_at)) as down"
                        + " from equipment e where e.farm_id = ? order by e.code",
                (rs, i) -> {
                    Timestamp baselineAt = rs.getTimestamp("service_baseline_at");
                    return new EquipmentDto(rs.getObject("id", UUID.class), rs.getString("code"),
                            rs.getString("name"), rs.getString("category"), rs.getString("location"),
                            rs.getString("category").equals("facility") ? null : rs.getBigDecimal("hours"),
                            rs.getBoolean("retired") ? "retired"
                                    : rs.getBoolean("down") ? "under_repair" : "operational",
                            rs.getBigDecimal("service_interval_hours"), (Integer) rs.getObject("service_interval_days"),
                            baselineAt == null ? null : baselineAt.toInstant().atOffset(ZoneOffset.UTC),
                            rs.getBigDecimal("service_baseline_hours"));
                },
                farmId);
    }

    public UUID create(UUID farmId, EquipmentRequest r) {
        if (r.initialHours() == null && !r.category().equals("facility")) {
            throw new IllegalArgumentException("initialHours is required");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into equipment (id, farm_id, code, name, category, location, initial_hours)"
                        + " values (?,?,?,?,?,?,?)", id, farmId, r.code(), r.name(), r.category(), r.location(),
                r.initialHours() == null ? BigDecimal.ZERO : r.initialHours());
        return id;
    }

    /** One way: a retired unit keeps its history and is never brought back. */
    @Transactional
    public void retire(UUID farmId, UUID equipmentId) {
        Boolean retired = jdbc.query("select retired from equipment where id = ? and farm_id = ? for update",
                        (rs, i) -> rs.getBoolean(1), equipmentId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (retired) throw new ConflictException("equipment is already retired");
        jdbc.update("update equipment set retired = true where id = ?", equipmentId);
    }

    @Transactional
    public UUID setServiceInterval(UUID farmId, UUID equipmentId, ServiceIntervalRequest r) {
        if (r.intervalHours() != null && r.intervalDays() != null) {
            throw new IllegalArgumentException("only one service interval may be set");
        }
        Unit unit = jdbc.query("select category, initial_hours, retired from equipment"
                                + " where id = ? and farm_id = ? for update",
                        (rs, i) -> new Unit(rs.getString("category"), rs.getBigDecimal("initial_hours"),
                                rs.getBoolean("retired")), equipmentId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (unit.retired()) throw new ConflictException("retired equipment cannot have a service interval");
        if (r.intervalHours() != null && unit.category().equals("facility")) {
            throw new IllegalArgumentException("a facility has no hour meter");
        }
        Timestamp baselineAt = WorkOrderService.deviceTime(r.observedAt());
        BigDecimal currentHours = jdbc.queryForObject(
                "select greatest(?, max(engine_hours)) from equipment_logs"
                        + " where equipment_id = ? and observed_at <= ?",
                BigDecimal.class, unit.initialHours(), equipmentId, baselineAt);
        jdbc.update("update equipment set service_interval_hours = ?, service_interval_days = ?,"
                        + " service_baseline_at = case when ? or ? then ?::timestamptz else null end,"
                        + " service_baseline_hours = case when ? or ? then ?::numeric else null end"
                        + " where id = ? and farm_id = ?",
                r.intervalHours(), r.intervalDays(), r.intervalHours() != null, r.intervalDays() != null,
                baselineAt, r.intervalHours() != null, r.intervalDays() != null,
                currentHours, equipmentId, farmId);
        return equipmentId;
    }

    private record Unit(String category, BigDecimal initialHours, boolean retired) {
    }

    @Transactional
    public UUID log(UUID farmId, UUID equipmentId, LogRequest r, UUID user) {
        // the row lock serializes readings of one unit
        Unit unit = jdbc.query("select category, initial_hours, retired from equipment"
                                + " where id = ? and farm_id = ? for update",
                        (rs, i) -> new Unit(rs.getString(1), rs.getBigDecimal(2), rs.getBoolean(3)),
                        equipmentId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        List<Boolean> existing = jdbc.queryForList(
                "select equipment_id = ? and log_type = ? and recorded_by = ? from equipment_logs where id = ?",
                Boolean.class, equipmentId, r.type(), user, r.id());
        if (!existing.isEmpty()) {
            if (existing.get(0)) return r.id();
            throw new ConflictException("log id already used");
        }
        Timestamp at = WorkOrderService.deviceTime(r.observedAt());
        validate(unit.category(), r);
        if (r.engineHours() != null) requireMeterFits(equipmentId, unit.initialHours(), r.engineHours(), at);

        jdbc.update("insert into equipment_logs (id, farm_id, equipment_id, log_type, engine_hours, fuel_litres,"
                        + " description, back_in_service, observed_at, recorded_by) values (?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, equipmentId, r.type(), r.engineHours(), r.fuelLitres(), r.description(),
                r.type().equals("repair") && r.backInService(), at, user);
        if (r.type().equals("maintenance")) {
            BigDecimal baselineHours = r.engineHours() != null ? r.engineHours()
                    : jdbc.queryForObject("select greatest(?, max(engine_hours)) from equipment_logs"
                            + " where equipment_id = ? and observed_at <= ?",
                    BigDecimal.class, unit.initialHours(), equipmentId, at);
            jdbc.update("update equipment set service_baseline_at = ?, service_baseline_hours = ?"
                            + " where id = ? and farm_id = ?"
                            + " and (service_interval_hours is not null or service_interval_days is not null)"
                            + " and (service_baseline_at is null or service_baseline_at <= ?)",
                    at, baselineHours, equipmentId, farmId, at);
        }
        return r.id();
    }

    public List<LogDto> logs(UUID farmId, UUID equipmentId) {
        return jdbc.query("select * from equipment_logs where farm_id = ? and equipment_id = ?"
                        + " order by observed_at desc limit 100",
                (rs, i) -> new LogDto(rs.getObject("id", UUID.class), rs.getString("log_type"),
                        rs.getBigDecimal("engine_hours"), rs.getBigDecimal("fuel_litres"),
                        rs.getString("description"), rs.getBoolean("back_in_service"),
                        rs.getTimestamp("observed_at").toInstant().atOffset(ZoneOffset.UTC)),
                farmId, equipmentId);
    }

    static void validate(String category, LogRequest r) {
        if (category.equals("facility") && (r.engineHours() != null || r.fuelLitres() != null
                || r.type().equals("hours") || r.type().equals("fuel"))) {
            throw new IllegalArgumentException("a facility has no hour meter or fuel");
        }
        String missing = switch (r.type()) {
            case "hours" -> r.engineHours() == null ? "engineHours" : null;
            case "fuel" -> r.fuelLitres() == null ? "fuelLitres" : null;
            default -> r.description() == null || r.description().isBlank() ? "description" : null;
        };
        if (missing != null) throw new IllegalArgumentException(r.type() + " needs: " + missing);
    }

    /** A meter only counts up: compare with the readings before and after this one in time. */
    private void requireMeterFits(UUID equipmentId, BigDecimal initial, BigDecimal hours, Timestamp at) {
        BigDecimal before = jdbc.queryForObject("select greatest(?, max(engine_hours)) from equipment_logs"
                + " where equipment_id = ? and observed_at <= ?", BigDecimal.class, initial, equipmentId, at);
        BigDecimal after = jdbc.queryForObject("select min(engine_hours) from equipment_logs"
                + " where equipment_id = ? and observed_at > ?", BigDecimal.class, equipmentId, at);
        if (hours.compareTo(before) < 0) {
            throw new ConflictException("hour meter is below the earlier reading " + before.toPlainString());
        }
        if (after != null && hours.compareTo(after) > 0) {
            throw new ConflictException("hour meter is above the later reading " + after.toPlainString());
        }
    }
}
