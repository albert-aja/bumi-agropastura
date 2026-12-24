package com.bumi.agropastura.service;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Action;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Transition;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule;
import com.bumi.agropastura.entity.IrrigationEvent;
import com.bumi.agropastura.entity.IrrigationLine;
import com.bumi.agropastura.mapper.IrrigationLineMapper;
import com.bumi.agropastura.service.LineDayResolver.LineDay;
import com.bumi.agropastura.service.ModuleRunRecorder.AlertScope;
import com.bumi.agropastura.service.ModuleRunRecorder.Day;
import com.bumi.agropastura.service.ModuleRunRecorder.Prepared;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/**
 * Runs hydraulics.line@1. A line serves several zones, so its alerts are farm-level (zone null, dedup
 * {@code lineId:code}). A day on which nothing ran and no flow was seen is skipped: it proves nothing about the line.
 *
 * <p>Hand-over with water_balance@2: an accepted run closes the zone's live SUSPECT_CLOG_OR_LEAK when every irrigation
 * of that zone-day is judged by hydraulics.line ({@link #coverage}). The reverse is in {@link #closeLineAlerts}.
 */
@Service
@RequiredArgsConstructor
public class HydraulicsLineService implements ModuleRunner {

    private static final Set<String> CODES = Set.of(LineModule.BURST, LineModule.CLOGGED, LineModule.SUSPECT);
    static final String HANDED_TO_LINE = "now evaluated by hydraulics.line";
    static final String HANDED_TO_ZONE = "now evaluated by the zone meter (water_balance)";

    private final ModuleRunRecorder recorder;
    private final LineDayResolver resolver;
    private final IrrigationLineMapper lines;
    private final AlertPlanApplier alertApplier;
    private final JdbcTemplate jdbc;

    @Override
    public String subjectType(String moduleKey) {
        return LineModule.KEY.equals(moduleKey) ? "irrigation_line" : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID lineId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, "irrigation_line", lineId, date, idempotencyKey,
                requestedBy, false), day -> prepare(farmId, lineId, day));
    }

    private Prepared prepare(UUID farmId, UUID lineId, Day day) {
        IrrigationLine line = lines.selectById(lineId);
        if (line == null || !farmId.equals(line.getFarmId()))
            throw new IllegalStateException("irrigation line " + lineId + " is not on farm " + farmId);
        LineDay ld = resolver.resolve(line, day.date(), day.tz());
        if (ld.idle()) return null;
        if (ld.attributes() != null) day.ref("irrigation_line_attribute_version", ld.attributes().getId(),
                Map.of("effectiveFrom", ld.attributes().getEffectiveFrom().toString()));
        ld.events().forEach(e -> day.ref("irrigation_event", e.getId(), Map.of()));
        day.provenance().put("lineCode", line.getCode());
        Set<String> blocked = newerZoneAlert(line, day.date()) ? CODES : Set.of();
        return new Prepared(new LineModule(ld.input()), new AlertScope(null, true, true, false, blocked, d -> withLine(d, line),
                code -> lineId + ":" + code), stored -> {
            if (stored.result().accepted()) closeZoneAlerts(ld, day, stored.runId());
        });
    }

    private static AlertDraft withLine(AlertDraft d, IrrigationLine line) {
        Map<String, Object> details = new LinkedHashMap<>(d.details());
        details.put("lineId", line.getId().toString());
        details.put("lineCode", line.getCode());
        return new AlertDraft(d.code(), d.severity(), "Line " + line.getCode() + ": " + d.message(), details);
    }

    // ------------------------------------------------------------------ hand-over with water_balance@2

    /**
     * How far hydraulics.line judges the irrigations of one zone-day.
     *
     * @param litres    litres the line meters attribute to the zone, per judged event
     * @param faulty    lines with a diagnosed fault that day
     * @param unjudged  lines of the events with not a single judged window that day
     */
    record Coverage(Map<UUID, Double> litres, Set<UUID> faulty, Set<UUID> unjudged) {}

    Coverage coverage(List<IrrigationEvent> zoneEvents, LocalDate date, java.time.ZoneId tz) {
        Map<UUID, Double> litres = new HashMap<>();
        Set<UUID> faulty = new HashSet<>(), unjudged = new HashSet<>();
        for (UUID id : new TreeSet<>(zoneEvents.stream().map(IrrigationEvent::getIrrigationLineId).toList())) {
            LineDay ld = resolver.resolve(lines.selectById(id), date, tz);
            for (IrrigationEvent e : zoneEvents) {
                Double l = ld.covered().get(e.getId());
                if (l != null) litres.put(e.getId(), l);
            }
            if (ld.fault() != null) faulty.add(id);
            if (!ld.input().decidable()) unjudged.add(id);
        }
        return new Coverage(litres, faulty, unjudged);
    }

    private void closeZoneAlerts(LineDay ld, Day day, UUID runId) {
        Set<UUID> zones = new TreeSet<>();
        for (IrrigationEvent e : ld.events()) if (day.date().equals(e.getEventDate())) zones.add(e.getZoneId());
        for (UUID zone : zones) {
            List<Map<String, Object>> live = liveAlerts("water_balance", zone, Set.of(LineModule.SUSPECT), day.date());
            if (live.isEmpty()) continue;
            Coverage c = coverage(eventsOf(zone, day.date()), day.date(), day.tz());
            if (c.litres().keySet().containsAll(eventsOf(zone, day.date()).stream().map(IrrigationEvent::getId).toList()))
                close(day.farm().getId(), zone, day.date(), runId, live, HANDED_TO_LINE);
        }
    }

    /** The zone meter judged lines hydraulics.line cannot judge that day: their older line alerts are closed. */
    void closeLineAlerts(UUID farmId, Collection<UUID> lineIds, LocalDate date, UUID runId) {
        for (UUID line : lineIds) {
            close(farmId, null, date, runId, liveAlerts(LineModule.KEY, line, CODES, date), HANDED_TO_ZONE);
        }
    }

    /** A zone that used the line on a later day has a live zone-meter alert: that day describes the newer state. */
    private boolean newerZoneAlert(IrrigationLine line, LocalDate date) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                               join irrigation_events e on e.zone_id = a.zone_id and e.event_date = a.last_seen_date
                                    and e.irrigation_line_id = ? and not e.is_voided
                               where r.module = 'water_balance' and a.code = ? and a.status in ('OPEN', 'ACKNOWLEDGED')
                                 and a.last_seen_date > ?)""", Boolean.class, line.getId(), LineModule.SUSPECT,
                Date.valueOf(date)));
    }

    /** The reverse: a line has a live alert from a later day than {@code date}. */
    boolean newerLineAlert(Collection<UUID> lineIds, LocalDate date) {
        return lineIds.stream().anyMatch(line -> Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                               where r.module = ? and r.subject_id = ? and a.status in ('OPEN', 'ACKNOWLEDGED')
                                 and a.last_seen_date > ?)""", Boolean.class, LineModule.KEY, line, Date.valueOf(date))));
    }

    private void close(UUID farmId, UUID zone, LocalDate date, UUID runId, List<Map<String, Object>> live, String reason) {
        List<Action> actions = new ArrayList<>();
        for (Map<String, Object> a : live) actions.add(new Transition((UUID) a.get("id"), (String) a.get("status"),
                AlertLifecycle.RESOLVED, "system", reason));
        alertApplier.apply(farmId, zone, date, runId, actions, code -> code);
    }

    /** Live alerts of a module for a subject, last seen on or before {@code date}: a newer day's alert is never touched. */
    private List<Map<String, Object>> liveAlerts(String module, UUID subject, Set<String> codes, LocalDate date) {
        return jdbc.queryForList("""
                select a.id, a.status from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                where r.module = ? and r.subject_id = ? and a.status in ('OPEN', 'ACKNOWLEDGED')
                  and a.code = any(string_to_array(?, ',')) and a.last_seen_date <= ?
                order by a.id""", module, subject, String.join(",", codes), Date.valueOf(date));
    }

    private List<IrrigationEvent> eventsOf(UUID zone, LocalDate date) {
        return jdbc.query("select id, zone_id, irrigation_line_id from irrigation_events "
                + "where zone_id = ? and event_date = ? and not is_voided and duration_min > 0", (rs, i) -> {
            IrrigationEvent e = new IrrigationEvent();
            e.setId(rs.getObject("id", UUID.class));
            e.setZoneId(rs.getObject("zone_id", UUID.class));
            e.setIrrigationLineId(rs.getObject("irrigation_line_id", UUID.class));
            return e;
        }, zone, Date.valueOf(date));
    }
}
