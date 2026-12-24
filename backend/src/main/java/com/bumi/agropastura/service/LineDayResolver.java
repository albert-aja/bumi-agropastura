package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule.LineConfig;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule.LineInput;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule.Window;
import com.bumi.agropastura.entity.IrrigationEvent;
import com.bumi.agropastura.entity.IrrigationLine;
import com.bumi.agropastura.entity.IrrigationLineAttributeVersion;
import com.bumi.agropastura.entity.ZoneIrrigationLine;
import com.bumi.agropastura.mapper.IrrigationEventMapper;
import com.bumi.agropastura.mapper.ZoneIrrigationLineMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.LineAttributeService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * What hydraulics.line@1 can say about one line on one farm-local day. Used by the module itself and by
 * water_balance@2, which checks its zone meter only for what is not covered here, so exactly one of them judges an
 * irrigation. It depends on stored inputs only, never on whether the other module has run.
 *
 * <p>Windows come from the logged events. Overlapping or adjacent events form one window, cut at local midnight. Events
 * without a start time are compared over the whole day, which needs a single zone on the line that day.
 *
 * <p>Raw readings are read, not hourly features: an irrigation rarely fills whole hours, and an hourly mean mixes
 * running and idle minutes.
 */
@Component
@RequiredArgsConstructor
class LineDayResolver {

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * @param covered litres delivered to the event's zone, for each event in a window that can be judged
     * @param attributes the line attribute version in force, or null
     */
    record LineDay(LineInput input, Map<UUID, Double> covered, List<IrrigationEvent> events,
                   IrrigationLineAttributeVersion attributes) {
        /** Nothing ran and the meter saw no flow. */
        boolean idle() {
            return input.windows().isEmpty() && !input.unloggedFlow();
        }

        String fault() {
            return LineModule.fault(input);
        }
    }

    private record Run(IrrigationEvent event, Instant start, Instant end) {}

    private record Segment(double minutes, List<Run> running) {}

    /** One device's measured samples of a channel. */
    private record Series(int intervalS, NavigableMap<Instant, Double> samples) {
        /** Mean over [from, to), or null when it covers less than the required share. */
        Double mean(Instant from, Instant to, double minCompleteness) {
            Collection<Double> v = samples.subMap(from, true, to, false).values();
            double expected = Duration.between(from, to).toSeconds() / (double) intervalS;
            if (v.isEmpty() || v.size() < minCompleteness * expected) return null;
            return v.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        }
    }

    private final IrrigationEventMapper events;
    private final ZoneIrrigationLineMapper zoneLines;
    private final LineAttributeService attributes;
    private final ConfigResolver configs;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    LineDay resolve(IrrigationLine line, LocalDate date, ZoneId tz) {
        LineConfig cfg = LineConfig.from(configs.resolve(LineModule.KEY, date).getConfig());
        Instant from = date.atStartOfDay(tz).toInstant(), to = date.plusDays(1).atStartOfDay(tz).toInstant();
        Instant now = clock.instant();

        // yesterday's events count only for the part that runs past midnight
        List<IrrigationEvent> rows = events.selectList(new LambdaQueryWrapper<IrrigationEvent>()
                .eq(IrrigationEvent::getIrrigationLineId, line.getId()).eq(IrrigationEvent::getIsVoided, false)
                .in(IrrigationEvent::getEventDate, date.minusDays(1), date).gt(IrrigationEvent::getDurationMin, 0)
                .orderByAsc(IrrigationEvent::getStartedAt).orderByAsc(IrrigationEvent::getId));
        List<Run> timed = new ArrayList<>();
        List<IrrigationEvent> untimed = new ArrayList<>(), used = new ArrayList<>();
        for (IrrigationEvent e : rows) {
            if (e.getStartedAt() == null) {
                if (date.equals(e.getEventDate())) untimed.add(e);
                continue;
            }
            Instant s = e.getStartedAt().toInstant();
            Instant end = s.plusSeconds(Math.round(e.getDurationMin().doubleValue() * 60));
            Instant cs = s.isBefore(from) ? from : s, ce = end.isAfter(to) ? to : end;
            if (cs.isBefore(ce)) timed.add(new Run(e, cs, ce));
        }
        timed.sort(Comparator.comparing(Run::start).thenComparing(r -> r.event().getId()));
        timed.forEach(r -> used.add(r.event()));
        used.addAll(untimed);

        List<Series> flow = series(line, "flow_l_min", from, to), pressure = series(line, "pressure_kpa", from, to);
        List<Window> windows = new ArrayList<>();
        Map<UUID, Double> covered = new LinkedHashMap<>();
        if (untimed.isEmpty()) {
            Map<UUID, Double> shares = zoneLines.selectList(new LambdaQueryWrapper<ZoneIrrigationLine>()
                    .eq(ZoneIrrigationLine::getIrrigationLineId, line.getId())).stream()
                    .collect(Collectors.toMap(ZoneIrrigationLine::getZoneId, z -> z.getAllocationFraction().doubleValue()));
            for (List<Run> block : blocks(timed)) windows.add(timedWindow(block, shares, flow, pressure, cfg, tz, now, covered));
        } else {
            windows.add(dayWindow(line, untimed, timed, from, to, now, flow, pressure, cfg, covered));
        }
        boolean unlogged = windows.isEmpty() && flow.stream().flatMap(s -> s.samples().values().stream())
                .anyMatch(v -> v > cfg.runningFlowFraction() * line.getFlowRateLMin().doubleValue());
        IrrigationLineAttributeVersion la = attributes.resolve(line.getId(), date).orElse(null);
        Double nominal = la == null || la.getNominalPressureKpa() == null ? null : la.getNominalPressureKpa().doubleValue();
        return new LineDay(new LineInput(line.getFlowRateLMin().doubleValue(), nominal, windows, unlogged, cfg), covered,
                used, la);
    }

    // ------------------------------------------------------------------ windows

    private static List<List<Run>> blocks(List<Run> sorted) {
        List<List<Run>> out = new ArrayList<>();
        Instant end = null;
        for (Run r : sorted) {
            if (end == null || r.start().isAfter(end)) {
                out.add(new ArrayList<>());
                end = r.end();
            } else if (r.end().isAfter(end)) {
                end = r.end();
            }
            out.get(out.size() - 1).add(r);
        }
        return out;
    }

    private static Window timedWindow(List<Run> block, Map<UUID, Double> shares, List<Series> flow, List<Series> pressure,
                                      LineConfig cfg, ZoneId tz, Instant now, Map<UUID, Double> covered) {
        Instant start = block.get(0).start(), end = block.stream().map(Run::end).max(Comparator.naturalOrder()).orElseThrow();
        String label = HM.format(start.atZone(tz)) + "-" + HM.format(end.atZone(tz));
        double minutes = minutes(start, end), weighted = 0;
        Map<UUID, Double> weightOf = new LinkedHashMap<>();
        String problem = null;
        for (Segment s : segments(block)) {
            Map<UUID, List<Run>> byZone = s.running().stream()
                    .collect(Collectors.groupingBy(r -> r.event().getZoneId(), LinkedHashMap::new, Collectors.toList()));
            for (Map.Entry<UUID, List<Run>> z : byZone.entrySet()) {
                // the whole line flow goes to a zone that runs alone, else each zone gets its share
                Double share = byZone.size() == 1 ? (Double) 1.0 : shares.get(z.getKey());
                if (share == null) {
                    problem = "a zone that is not linked to the line ran together with another zone";
                    continue;
                }
                weighted += share * s.minutes();
                for (Run r : z.getValue()) weightOf.merge(r.event().getId(), share * s.minutes() / z.getValue().size(), Double::sum);
            }
        }
        if (problem == null && end.isAfter(now)) problem = "the irrigation has not finished yet";
        if (problem == null && minutes < cfg.minWindowMin()) problem = "shorter than " + cfg.minWindowMin() + " minutes";
        Double mean = problem == null ? mean(flow, start, end, cfg) : null;
        if (problem == null && mean == null) problem = noFlow(cfg);
        Double p = problem == null ? mean(pressure, start, end, cfg) : null;
        if (problem == null) {
            double litres = mean * minutes, all = weighted;
            weightOf.forEach((event, w) -> covered.put(event, litres * w / all));
        }
        return new Window(label, minutes, weighted, mean, minutes, p, problem);
    }

    /** At least one event has no start time: compare the whole day, which needs one zone only. */
    private static Window dayWindow(IrrigationLine line, List<IrrigationEvent> untimed, List<Run> timed, Instant from,
                                    Instant to, Instant now, List<Series> flow, List<Series> pressure, LineConfig cfg,
                                    Map<UUID, Double> covered) {
        Map<UUID, Double> minutesOf = new LinkedHashMap<>();
        Set<UUID> zones = new HashSet<>();
        for (Run r : timed) {
            minutesOf.put(r.event().getId(), minutes(r.start(), r.end()));
            zones.add(r.event().getZoneId());
        }
        for (IrrigationEvent e : untimed) {
            minutesOf.put(e.getId(), e.getDurationMin().doubleValue());
            zones.add(e.getZoneId());
        }
        double minutes = minutesOf.values().stream().mapToDouble(Double::doubleValue).sum();
        double metered = minutes(from, to);
        String problem = zones.size() > 1 ? "several zones used the line and a start time is missing"
                : to.isAfter(now) ? "no start time, and the day has not finished yet"
                : minutes < cfg.minWindowMin() ? "shorter than " + cfg.minWindowMin() + " minutes" : null;
        Double mean = problem == null ? mean(flow, from, to, cfg) : null;
        if (problem == null && mean == null) problem = noFlow(cfg);
        Double p = problem == null ? runningPressure(line, flow, pressure, cfg) : null;
        if (problem == null) {
            double litres = mean * metered;
            minutesOf.forEach((event, m) -> covered.put(event, litres * m / minutes));
        }
        return new Window("day", minutes, minutes, mean, metered, p, problem);
    }

    /** Spans with a constant set of running events. */
    private static List<Segment> segments(List<Run> block) {
        TreeSet<Instant> cuts = new TreeSet<>();
        block.forEach(r -> { cuts.add(r.start()); cuts.add(r.end()); });
        List<Segment> out = new ArrayList<>();
        Instant prev = null;
        for (Instant cut : cuts) {
            if (prev != null) {
                Instant s = prev;
                List<Run> running = block.stream().filter(r -> !r.start().isAfter(s) && r.end().isAfter(s)).toList();
                if (!running.isEmpty()) out.add(new Segment(minutes(s, cut), running));
            }
            prev = cut;
        }
        return out;
    }

    // ------------------------------------------------------------------ telemetry

    /** Measured samples per device attached to the line at the time of the reading. */
    private List<Series> series(IrrigationLine line, String channel, Instant from, Instant to) {
        Map<UUID, Series> out = new LinkedHashMap<>();
        jdbc.query("""
                select r.device_id, r.ts, avg(r.value) as v, min(coalesce((ch->>'interval_s')::int, v.sample_interval_s)) as step
                from telemetry_readings r
                join device_attachments a on a.device_id = r.device_id and a.valid_during @> r.ts
                join devices d on d.id = r.device_id
                join device_type_versions v on v.id = d.device_type_version_id
                cross join lateral jsonb_array_elements(v.channels) ch
                where a.farm_id = ? and a.target_type = 'irrigation_line' and a.target_id = ? and r.channel = ?
                  and ch->>'channel' = r.channel and r.quality = 'measured' and r.ts >= ? and r.ts < ?
                group by r.device_id, r.ts order by r.device_id, r.ts""", rs -> {
            int step = rs.getInt("step");
            out.computeIfAbsent(rs.getObject("device_id", UUID.class), k -> new Series(step, new TreeMap<>()))
                    .samples().put(rs.getTimestamp("ts").toInstant(), rs.getDouble("v"));
        }, line.getFarmId(), line.getId(), channel, Timestamp.from(from), Timestamp.from(to));
        return List.copyOf(out.values());
    }

    /** Mean of the devices that cover the span well enough; null when none does. */
    private static Double mean(List<Series> devices, Instant from, Instant to, LineConfig cfg) {
        OptionalDouble m = devices.stream().map(s -> s.mean(from, to, cfg.minCompleteness())).filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue).average();
        return m.isPresent() ? (Double) m.getAsDouble() : null;
    }

    /** Without a start time: pressure at the moments the meter saw flow; null when it saw too little to tell. */
    private static Double runningPressure(IrrigationLine line, List<Series> flow, List<Series> pressure, LineConfig cfg) {
        double running = cfg.runningFlowFraction() * line.getFlowRateLMin().doubleValue();
        for (Series p : pressure) {
            List<Double> at = new ArrayList<>();
            p.samples().forEach((ts, value) -> {
                boolean on = flow.stream().anyMatch(f -> {
                    Map.Entry<Instant, Double> e = f.samples().floorEntry(ts);
                    return e != null && Duration.between(e.getKey(), ts).toSeconds() < f.intervalS() && e.getValue() > running;
                });
                if (on) at.add(value);
            });
            if (!at.isEmpty() && at.size() * p.intervalS() >= cfg.minWindowMin() * 60)
                return at.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        }
        return null;
    }

    private static String noFlow(LineConfig cfg) {
        return "no line meter flow for at least " + Math.round(cfg.minCompleteness() * 100) + "% of the window";
    }

    private static double minutes(Instant a, Instant b) {
        return Duration.between(a, b).toSeconds() / 60.0;
    }
}
