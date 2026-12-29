package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.EquipmentDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
        if (unit.retired()) throw new ConflictException("EQUIPMENT_RETIRED", "retired equipment cannot have a service interval");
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
        return log(farmId, equipmentId, r, user, true);
    }

    @Transactional
    public UUID log(UUID farmId, UUID equipmentId, LogRequest r, UUID user, boolean canRecordCost) {
        boolean hasCostFields = r.costIdr() != null || r.unitFuelPriceIdr() != null
                || (r.vendorName() != null && !r.vendorName().isBlank())
                || r.invLedgerId() != null;
        if (!canRecordCost && hasCostFields) {
            throw new AccessDeniedException("only supervisors and above may record equipment costs");
        }
        if (r.unitFuelPriceIdr() != null && !"fuel".equals(r.type())) {
            throw new IllegalArgumentException("unitFuelPriceIdr is only allowed on fuel logs");
        }
        // the row lock serializes readings of one unit
        Unit unit = jdbc.query("select category, initial_hours, retired from equipment"
                                + " where id = ? and farm_id = ? for update",
                        (rs, i) -> new Unit(rs.getString(1), rs.getBigDecimal(2), rs.getBoolean(3)),
                        equipmentId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (unit.retired()) {
            throw new ConflictException("EQUIPMENT_RETIRED", "equipment is retired");
        }
        List<Boolean> existing = jdbc.queryForList(
                "select equipment_id = ? and log_type = ? and recorded_by = ? from equipment_logs where id = ?",
                Boolean.class, equipmentId, r.type(), user, r.id());
        if (!existing.isEmpty()) {
            if (existing.get(0)) return r.id();
            throw new ConflictException("log id already used");
        }
        if (r.invLedgerId() != null) {
            Integer valid = jdbc.queryForObject(
                    "select count(*) from inv_ledger where id = ? and farm_id = ? and movement_type = 'issue'",
                    Integer.class, r.invLedgerId(), farmId);
            if (valid == null || valid == 0) {
                throw new AccessDeniedException("access denied");
            }
        }
        Timestamp at = WorkOrderService.deviceTime(r.observedAt());
        validate(unit.category(), r);
        if (r.engineHours() != null) requireMeterFits(equipmentId, unit.initialHours(), r.engineHours(), at);

        BigDecimal unitFuelPrice = r.unitFuelPriceIdr() == null ? null : r.unitFuelPriceIdr().setScale(2, RoundingMode.HALF_UP);
        BigDecimal effectiveCost = r.costIdr() != null
                ? r.costIdr().setScale(2, RoundingMode.HALF_UP)
                : (unitFuelPrice != null && r.fuelLitres() != null
                    ? r.fuelLitres().multiply(unitFuelPrice).setScale(2, RoundingMode.HALF_UP)
                    : null);
        String vendor = r.vendorName() == null || r.vendorName().isBlank() ? null : r.vendorName().trim();

        jdbc.update("insert into equipment_logs (id, farm_id, equipment_id, log_type, engine_hours, fuel_litres,"
                        + " description, back_in_service, observed_at, recorded_by,"
                        + " cost_idr, unit_fuel_price_idr, vendor_name, inv_ledger_id)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, equipmentId, r.type(), r.engineHours(), r.fuelLitres(), r.description(),
                r.type().equals("repair") && r.backInService(), at, user,
                effectiveCost, unitFuelPrice, vendor, r.invLedgerId());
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
        return logs(farmId, equipmentId, true);
    }

    public List<LogDto> logs(UUID farmId, UUID equipmentId, boolean includeCost) {
        return jdbc.query("select * from equipment_logs where farm_id = ? and equipment_id = ?"
                        + " order by observed_at desc limit 100",
                (rs, i) -> new LogDto(rs.getObject("id", UUID.class), rs.getString("log_type"),
                        rs.getBigDecimal("engine_hours"), rs.getBigDecimal("fuel_litres"),
                        rs.getString("description"), rs.getBoolean("back_in_service"),
                        rs.getTimestamp("observed_at").toInstant().atOffset(ZoneOffset.UTC),
                        includeCost ? rs.getBigDecimal("cost_idr") : null,
                        includeCost ? rs.getBigDecimal("unit_fuel_price_idr") : null,
                        includeCost ? rs.getString("currency") : null,
                        includeCost ? rs.getString("vendor_name") : null,
                        includeCost ? rs.getObject("inv_ledger_id", UUID.class) : null),
                farmId, equipmentId);
    }

    /** Per-machine fuel, maintenance/repair, and unlinked inventory issue cost for [from, to] (farm local date). */
    public EquipmentCostSummaryDto costSummary(UUID farmId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
        }
        record LogAgg(BigDecimal fuelLitres, BigDecimal hoursLogged, BigDecimal fuelCost,
                      BigDecimal repairCost, int unpricedLogs) {}
        record IssueAgg(BigDecimal fuelCost, BigDecimal partsCost, int unpricedIssues) {}

        Map<UUID, LogAgg> logAggs = new HashMap<>();
        jdbc.query("select l.equipment_id,"
                        + " coalesce(sum(l.fuel_litres) filter (where l.log_type = 'fuel'), 0) fuel_l,"
                        + " case when count(l.engine_hours) >= 2 then max(l.engine_hours) - min(l.engine_hours) else null end hours_logged,"
                        + " coalesce(sum(l.cost_idr) filter (where l.log_type = 'fuel'), 0) fuel_cost,"
                        + " coalesce(sum(l.cost_idr) filter (where l.log_type in ('maintenance', 'repair', 'breakdown')), 0) repair_cost,"
                        + " count(*) filter (where l.log_type in ('fuel', 'maintenance', 'repair') and l.cost_idr is null) unpriced_logs"
                        + " from equipment_logs l join farms f on f.id = l.farm_id"
                        + " where l.farm_id = ? and (l.observed_at at time zone f.timezone)::date between ? and ?"
                        + " group by l.equipment_id",
                rs -> {
                    logAggs.put(rs.getObject("equipment_id", UUID.class), new LogAgg(
                            rs.getBigDecimal("fuel_l"),
                            rs.getBigDecimal("hours_logged"),
                            rs.getBigDecimal("fuel_cost"),
                            rs.getBigDecimal("repair_cost"),
                            rs.getInt("unpriced_logs")));
                }, farmId, from, to);

        Map<UUID, IssueAgg> issueAggs = new HashMap<>();
        jdbc.query("select l.reference_id as equipment_id,"
                        + " coalesce(sum(l.total_cost_idr) filter (where i.category = 'fuel'), 0) fuel_cost,"
                        + " coalesce(sum(l.total_cost_idr) filter (where i.category <> 'fuel'), 0) parts_cost,"
                        + " count(*) filter (where l.total_cost_idr is null) unpriced_issues"
                        + " from inv_ledger l join farms f on f.id = l.farm_id"
                        + " join inv_items i on i.id = l.item_id"
                        + " where l.farm_id = ? and l.reference_type = 'equipment' and l.movement_type = 'issue'"
                        + " and (l.created_at at time zone f.timezone)::date between ? and ?"
                        + " and not exists (select 1 from equipment_logs el"
                        + "   where el.farm_id = l.farm_id and el.inv_ledger_id = l.id)"
                        + " group by l.reference_id",
                rs -> {
                    issueAggs.put(rs.getObject("equipment_id", UUID.class), new IssueAgg(
                            rs.getBigDecimal("fuel_cost"),
                            rs.getBigDecimal("parts_cost"),
                            rs.getInt("unpriced_issues")));
                }, farmId, from, to);

        List<EquipmentUnitCostDto> units = new ArrayList<>();
        BigDecimal totalFuel = BigDecimal.ZERO;
        BigDecimal totalRepair = BigDecimal.ZERO;
        BigDecimal totalParts = BigDecimal.ZERO;
        BigDecimal totalKnown = BigDecimal.ZERO;
        int incompleteCount = 0;

        for (EquipmentDto eq : list(farmId)) {
            LogAgg la = logAggs.getOrDefault(eq.id(), new LogAgg(BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, 0));
            IssueAgg ia = issueAggs.getOrDefault(eq.id(), new IssueAgg(BigDecimal.ZERO, BigDecimal.ZERO, 0));
            BigDecimal fuelCost = la.fuelCost().add(ia.fuelCost());
            BigDecimal repairCost = la.repairCost();
            BigDecimal partsCost = ia.partsCost();
            BigDecimal knownTotal = fuelCost.add(repairCost).add(partsCost);
            boolean incomplete = la.unpricedLogs() > 0 || ia.unpricedIssues() > 0;
            if (incomplete) incompleteCount++;
            BigDecimal hoursLogged = eq.category().equals("facility") ? null : la.hoursLogged();
            BigDecimal costPerHour = (!incomplete && hoursLogged != null && hoursLogged.signum() > 0)
                    ? knownTotal.divide(hoursLogged, 2, RoundingMode.HALF_UP) : null;
            totalFuel = totalFuel.add(fuelCost);
            totalRepair = totalRepair.add(repairCost);
            totalParts = totalParts.add(partsCost);
            totalKnown = totalKnown.add(knownTotal);
            units.add(new EquipmentUnitCostDto(
                    eq.id(), eq.code(), eq.name(), eq.category(),
                    la.fuelLitres(), hoursLogged,
                    fuelCost, repairCost, partsCost, knownTotal,
                    incomplete ? null : knownTotal, costPerHour,
                    la.unpricedLogs(), ia.unpricedIssues(), incomplete));
        }

        return new EquipmentCostSummaryDto(from, to, "IDR", units.size(), incompleteCount,
                totalFuel, totalRepair, totalParts, totalKnown, units);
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
