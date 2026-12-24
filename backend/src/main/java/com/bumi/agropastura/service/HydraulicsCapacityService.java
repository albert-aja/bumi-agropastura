package com.bumi.agropastura.service;

import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule;
import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule.CapacityInput;
import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule.Line;
import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule.Plan;
import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule.Pump;
import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule.Supply;
import com.bumi.agropastura.service.ModuleRunRecorder.AlertScope;
import com.bumi.agropastura.service.ModuleRunRecorder.Day;
import com.bumi.agropastura.service.ModuleRunRecorder.Prepared;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/**
 * Runs hydraulics.capacity@1 for one farm and one planned day, today or later (a past day has nothing left to plan and is
 * skipped). Farm-level alerts, one per code and day (dedup {@code farmId:code:date}).
 */
@Service
@RequiredArgsConstructor
public class HydraulicsCapacityService implements ModuleRunner {

    private final ModuleRunRecorder recorder;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return CapacityModule.KEY.equals(moduleKey) ? "farm" : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID subjectId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        if (!farmId.equals(subjectId)) throw new IllegalStateException("subject of " + key + " must be the farm itself");
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, "farm", farmId, date, idempotencyKey, requestedBy, true),
                day -> date.isBefore(LocalDate.now(clock.withZone(day.tz()))) ? null : prepare(farmId, day));
    }

    private Prepared prepare(UUID farmId, Day day) {
        Date d = Date.valueOf(day.date());
        Map<UUID, Supply> supplies = supplies(farmId, d, day);
        Map<UUID, Line> lines = lines(farmId, pumps(farmId, d, supplies, day));
        List<Plan> plans = jdbc.query("""
                select p.id, p.zone_id, z.code, p.irrigation_line_id, p.plan_date, p.start_time, p.duration_min
                from irrigation_plans p join zones z on z.id = p.zone_id
                where p.farm_id = ? and p.status = 'planned' and p.planned_depth_mm > 0
                  and (p.plan_date = ? or p.plan_date = ?::date - 1 and p.start_time is not null
                       and extract(epoch from p.start_time) / 60 + p.duration_min > 1440)
                order by p.plan_date, p.start_time nulls last, z.code, p.id""", (rs, i) -> {
            day.ref("irrigation_plan", rs.getObject("id", UUID.class), Map.of());
            LocalTime start = rs.getObject("start_time", LocalTime.class);
            boolean before = rs.getObject("plan_date", LocalDate.class).isBefore(day.date());
            return new Plan("plan for zone " + rs.getString("code"), rs.getObject("zone_id", UUID.class),
                    start == null ? null : (Double) (start.toSecondOfDay() / 60.0 - (before ? 1440 : 0)),
                    start == null ? null : (Double) rs.getDouble("duration_min"),
                    lines.get(rs.getObject("irrigation_line_id", UUID.class)));
        }, farmId, d, d);
        return new Prepared(new CapacityModule(new CapacityInput(plans, !supplies.isEmpty())),
                new AlertScope(null, true, false, true, Set.of(), a -> a, code -> farmId + ":" + code + ":" + day.date()), null);
    }

    private Map<UUID, Supply> supplies(UUID farmId, Date d, Day day) {
        Map<UUID, Supply> out = new HashMap<>();
        jdbc.query("""
                select s.id, s.code, v.id as version_id, v.max_power_w from power_supplies s
                left join lateral (select id, max_power_w from power_supply_versions where power_supply_id = s.id
                                   and effective_from <= ? order by effective_from desc, seq desc limit 1) v on true
                where s.farm_id = ?""", rs -> {
            UUID version = rs.getObject("version_id", UUID.class);
            if (version != null) day.ref("power_supply_version", version, Map.of());
            out.put(rs.getObject("id", UUID.class), new Supply(rs.getString("code"),
                    version == null ? null : (Double) rs.getDouble("max_power_w")));
        }, d, farmId);
        return out;
    }

    private Map<UUID, Pump> pumps(UUID farmId, Date d, Map<UUID, Supply> supplies, Day day) {
        Map<UUID, Pump> out = new HashMap<>();
        jdbc.query("""
                select p.id, p.code, p.rated_flow_l_min, v.id as version_id, v.rated_power_w, v.power_supply_id from pumps p
                left join lateral (select id, rated_power_w, power_supply_id from pump_power_versions where pump_id = p.id
                                   and effective_from <= ? order by effective_from desc, seq desc limit 1) v on true
                where p.farm_id = ?""", rs -> {
            UUID version = rs.getObject("version_id", UUID.class);
            if (version != null) day.ref("pump_power_version", version, Map.of());
            java.math.BigDecimal flow = rs.getBigDecimal("rated_flow_l_min");
            out.put(rs.getObject("id", UUID.class), new Pump(rs.getString("code"), flow == null ? null : (Double) flow.doubleValue(),
                    version == null ? null : (Double) rs.getDouble("rated_power_w"),
                    supplies.get(rs.getObject("power_supply_id", UUID.class))));
        }, d, farmId);
        return out;
    }

    private Map<UUID, Line> lines(UUID farmId, Map<UUID, Pump> pumps) {
        Map<UUID, Map<UUID, Double>> shares = new HashMap<>();
        jdbc.query("select zl.irrigation_line_id, zl.zone_id, zl.allocation_fraction from zone_irrigation_lines zl "
                + "join irrigation_lines l on l.id = zl.irrigation_line_id where l.farm_id = ?", rs -> {
            shares.computeIfAbsent(rs.getObject(1, UUID.class), k -> new HashMap<>())
                    .put(rs.getObject(2, UUID.class), rs.getDouble(3));
        }, farmId);
        Map<UUID, List<Pump>> feeding = new HashMap<>();
        jdbc.query("""
                select distinct ml.irrigation_line_id, p.id, p.code from manifold_line_links ml
                join pump_manifold_links pm on pm.manifold_id = ml.manifold_id join pumps p on p.id = pm.pump_id
                where ml.farm_id = ? order by ml.irrigation_line_id, p.code""", rs -> {
            feeding.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>()).add(pumps.get(rs.getObject(2, UUID.class)));
        }, farmId);
        Map<UUID, Line> out = new HashMap<>();
        jdbc.query("select id, code, flow_rate_l_min from irrigation_lines where farm_id = ?", rs -> {
            UUID id = rs.getObject(1, UUID.class);
            out.put(id, new Line(rs.getString(2), rs.getDouble(3), Map.copyOf(shares.getOrDefault(id, Map.of())),
                    List.copyOf(feeding.getOrDefault(id, List.of()))));
        }, farmId);
        return out;
    }
}
