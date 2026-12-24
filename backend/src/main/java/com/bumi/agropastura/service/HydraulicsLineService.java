package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Action;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Transition;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule;
import com.bumi.agropastura.entity.IrrigationEvent;
import com.bumi.agropastura.entity.IrrigationLine;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.mapper.IrrigationEventMapper;
import com.bumi.agropastura.mapper.IrrigationLineMapper;
import com.bumi.agropastura.service.LineDayResolver.LineDay;
import com.bumi.agropastura.service.ModuleRunRecorder.AlertScope;
import com.bumi.agropastura.service.ModuleRunRecorder.Day;
import com.bumi.agropastura.service.ModuleRunRecorder.Prepared;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Runs hydraulics.line@1. A line serves several zones, so its alerts are farm-level (zone null, dedup
 * {@code lineId:code}). A day on which nothing ran and no flow was seen is skipped: it proves nothing about the line.
 *
 * <p>Hand-over with water_balance@2: an accepted run closes the zone's live SUSPECT_CLOG_OR_LEAK when every irrigation
 * of that zone-day is judged by hydraulics.line ({@link #coverage}). The reverse is in {@link #closeLineSuspicion}.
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
    private final IrrigationEventMapper events;
    private final AnomalyAlertMapper alerts;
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

    /** An irrigation of a zone and the minutes of it that ran on the day (an event may start the day before). */
    record ZoneRun(IrrigationEvent event, double minutes) {}

    /**
     * How the irrigations of one zone-day are split.
     *
     * @param litres    litres the line meters attribute to the zone in the windows hydraulics.line judges
     * @param open      the irrigations it does not judge, with the minutes of full line flow the zone got: the zone meter
     *                  checks these
     * @param faulty    lines with a diagnosed fault that day
     * @param openLines lines with at least one open irrigation
     * @param soleLine  the line, when hydraulics.line judged nothing on it that day, it serves only this zone and the zone
     *                  used no other line: then the zone meter measured the line's whole flow. Else null
     * @param others    irrigations of other zones on the same lines: they decide the zone's running share
     */
    record Coverage(double litres, List<ZoneRun> open, Set<UUID> faulty, Set<UUID> openLines, UUID soleLine,
                    List<IrrigationEvent> others, Set<UUID> usedLines) {

        /** Lines whose irrigation that day is decided: judged by hydraulics.line, or left to the zone meter without a fault. */
        Set<UUID> coveredLines() {
            Set<UUID> out = new HashSet<>(usedLines);
            out.removeIf(l -> openLines.contains(l) && faulty.contains(l));
            return out;
        }
    }

    /** The lines a zone's {@code SUSPECT_CLOG_OR_LEAK} is about, in the alert's details. */
    static final String LINE_IDS = "lineIds";

    /** A suspicion ends only on a day that covers every line it is about. Alerts from before {@link #LINE_IDS} have none. */
    static boolean covers(Set<UUID> lines, Object details) {
        return !(details instanceof Map<?, ?> d) || !(d.get(LINE_IDS) instanceof Collection<?> ids)
                || ids.stream().allMatch(id -> lines.contains(UUID.fromString(id.toString())));
    }

    Coverage coverage(UUID zone, List<ZoneRun> runs, LocalDate date, ZoneId tz) {
        double litres = 0;
        List<ZoneRun> open = new ArrayList<>();
        List<IrrigationEvent> others = new ArrayList<>();
        Set<UUID> faulty = new HashSet<>(), openLines = new HashSet<>();
        UUID soleLine = null;
        Set<UUID> used = new TreeSet<>(runs.stream().map(r -> r.event().getIrrigationLineId()).toList());
        for (UUID id : used) {
            LineDay ld = resolver.resolve(lines.selectById(id), date, tz);
            for (ZoneRun r : runs) {
                if (!id.equals(r.event().getIrrigationLineId())) continue;
                litres += ld.covered().getOrDefault(r.event().getId(), 0.0);
                Double minutes = ld.open().get(r.event().getId());
                if (minutes == null) continue;
                open.add(new ZoneRun(r.event(), minutes));
                openLines.add(id);
            }
            ld.events().stream().filter(e -> !zone.equals(e.getZoneId())).forEach(others::add);
            if (ld.fault() != null) faulty.add(id);
            if (used.size() == 1 && !ld.input().decidable() && servesOnly(id, zone, ld)) soleLine = id;
        }
        return new Coverage(litres, open, faulty, openLines, soleLine, others, used);
    }

    private boolean servesOnly(UUID line, UUID zone, LineDay ld) {
        return ld.events().stream().allMatch(e -> zone.equals(e.getZoneId())) && Boolean.TRUE.equals(jdbc.queryForObject(
                "select not exists (select 1 from zone_irrigation_lines where irrigation_line_id = ? and zone_id <> ?)",
                Boolean.class, line, zone));
    }

    private void closeZoneAlerts(LineDay ld, Day day, UUID runId) {
        for (UUID zone : new TreeSet<>(ld.events().stream().map(IrrigationEvent::getZoneId).toList())) {
            List<Map<String, Object>> live = liveAlerts("water_balance", zone, Set.of(LineModule.SUSPECT), day.date());
            if (live.isEmpty()) continue;
            Coverage c = coverage(zone, zoneRuns(zone, day.date(), day.tz()), day.date(), day.tz());
            if (!c.open().isEmpty()) continue;
            close(day.farm().getId(), zone, day.date(), runId, live.stream()
                    .filter(a -> covers(c.coveredLines(), alerts.selectById((UUID) a.get("id")).getDetails())).toList(), HANDED_TO_LINE);
        }
    }

    /**
     * The zone meter judged a line hydraulics.line could not ({@link Coverage#soleLine}): its older suspicion is closed.
     * A diagnosed clog or burst stays until the line's own meter shows it is over.
     */
    void closeLineSuspicion(UUID farmId, UUID line, LocalDate date, UUID runId) {
        close(farmId, null, date, runId, liveAlerts(LineModule.KEY, line, Set.of(LineModule.SUSPECT), date), HANDED_TO_ZONE);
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

    List<ZoneRun> zoneRuns(UUID zone, LocalDate date, ZoneId tz) {
        Instant from = date.atStartOfDay(tz).toInstant(), to = date.plusDays(1).atStartOfDay(tz).toInstant();
        return events.selectList(new LambdaQueryWrapper<IrrigationEvent>().eq(IrrigationEvent::getZoneId, zone)
                .eq(IrrigationEvent::getIsVoided, false).in(IrrigationEvent::getEventDate, date.minusDays(1), date)
                .gt(IrrigationEvent::getDurationMin, 0).orderByAsc(IrrigationEvent::getId)).stream()
                .map(e -> new ZoneRun(e, LineDayResolver.minutesOn(e, date, from, to))).filter(r -> r.minutes() > 0).toList();
    }
}
