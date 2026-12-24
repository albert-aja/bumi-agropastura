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
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * What hydraulics.line@1 can say about one line on one farm-local day. Used by the module itself and by
 * water_balance@2, which checks its zone meter only for what is not covered here, so exactly one of them judges an
 * irrigation. It depends on stored inputs only, never on whether the other module has run.
 *
 * <p>Windows come from the logged events, cut at local midnight: one per span with a constant set of running zones, so a
 * fault in one zone's branch is not averaged away. A span too short to judge joins the next one. Events without a start
 * time are compared over the whole day, which needs a single zone on the line that day and a meter without gaps.
 *
 * <p>A window is judged by the line when its flow is usable and either the pressure is known or the flow is already out of
 * range. A normal flow without pressure leaves the zone meter its check (spec 5.1 step 13).
 *
 * <p>Raw readings are read, not hourly features: an irrigation rarely fills whole hours, and an hourly mean mixes
 * running and idle minutes.
 */
@Component
@RequiredArgsConstructor
class LineDayResolver {

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * @param covered litres delivered to the event's zone in the windows the line judges, per event
     * @param open    the event's {@link #flowMinutes} in windows the line does not judge; absent when there are none
     * @param attributes the line attribute version in force, or null
     */
    record LineDay(LineInput input, Map<UUID, Double> covered, Map<UUID, Double> open, List<IrrigationEvent> events,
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

    private record Segment(Instant start, Instant end, List<Run> running) {
        double minutes() {
            return LineDayResolver.minutes(start, end);
        }

        Set<UUID> zones() {
            return running.stream().map(r -> r.event().getZoneId()).collect(Collectors.toSet());
        }
    }

    /**
     * Irrigation of a line on one day.
     *
     * @param minutes minutes of full line flow per event, see {@link #flowMinutes(IrrigationLine, LocalDate, ZoneId)}
     * @param events  every event that counted, of all zones
     */
    record FlowDay(Map<UUID, Double> minutes, List<IrrigationEvent> events) {}

    /** The events that touch a day. {@code timed} is cut at local midnight and sorted by start. */
    private record DayEvents(List<Run> timed, List<IrrigationEvent> untimed) {
        List<IrrigationEvent> all() {
            List<IrrigationEvent> out = new ArrayList<>(timed.stream().map(Run::event).toList());
            out.addAll(untimed);
            return out;
        }
    }

    /** Splits each window between what the line judges (litres per event) and what stays open (flow minutes per event). */
    private record Judge(double lineFlowLMin, Double nominalPressureKpa, LineConfig cfg, Map<UUID, Double> covered,
                         Map<UUID, Double> open) {
        void add(Window w, Map<UUID, Double> weightOf, Map<UUID, Double> flowMinutes) {
            boolean judged = w.usable() && (w.pressureKpa() != null && nominalPressureKpa != null || LineModule.fault(
                    new LineInput(lineFlowLMin, nominalPressureKpa, List.of(w), false, cfg)) != null);
            if (judged) weightOf.forEach((event, x) -> covered.merge(event, w.actualL() * x / w.weightedMin(), Double::sum));
            else flowMinutes.forEach((event, m) -> open.merge(event, m, Double::sum));
        }
    }

    /** One device's measured samples of a channel. */
    private record Series(int intervalS, NavigableMap<Instant, Double> samples) {
        double minutes() {
            return samples.size() * intervalS / 60.0;
        }

        double litres() {
            return samples.values().stream().mapToDouble(Double::doubleValue).sum() * intervalS / 60.0;
        }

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

        DayEvents day = dayEvents(line, date, from, to);
        List<Run> timed = day.timed();
        List<IrrigationEvent> untimed = day.untimed();
        Map<UUID, Double> shares = shares(line);

        List<Series> flow = series(line, "flow_l_min", from, to), pressure = series(line, "pressure_kpa", from, to);
        List<Window> windows = new ArrayList<>();
        Map<UUID, Double> covered = new LinkedHashMap<>(), open = new LinkedHashMap<>();
        IrrigationLineAttributeVersion la = attributes.resolve(line.getId(), date).orElse(null);
        Double nominal = la == null || la.getNominalPressureKpa() == null ? null : la.getNominalPressureKpa().doubleValue();
        Judge judge = new Judge(line.getFlowRateLMin().doubleValue(), nominal, cfg, covered, open);
        if (untimed.isEmpty()) {
            for (List<Run> block : blocks(timed)) for (List<Segment> span : spans(segments(block), cfg.minWindowMin()))
                windows.add(timedWindow(span, shares, flow, pressure, cfg, tz, now, judge));
        } else {
            windows.add(dayWindow(line, untimed, timed, from, to, now, flow, pressure, cfg, judge, flowMinutes(day, shares)));
        }
        boolean unlogged = windows.isEmpty() && flow.stream().flatMap(s -> s.samples().values().stream())
                .anyMatch(v -> v > cfg.runningFlowFraction() * line.getFlowRateLMin().doubleValue());
        return new LineDay(new LineInput(line.getFlowRateLMin().doubleValue(), nominal, windows, unlogged, cfg), covered, open,
                day.all(), la);
    }

    // ------------------------------------------------------------------ the running share

    /**
     * How much of the line's flow each event got on the day, as minutes of full line flow: its minutes times the running
     * share of its zone. Needs no telemetry. Where a start time is missing nobody knows which zones ran together: a zone
     * that used the line alone that day still got the full flow, else every event counts at the fixed share of its zone.
     */
    FlowDay flowMinutes(IrrigationLine line, LocalDate date, ZoneId tz) {
        DayEvents day = dayEvents(line, date, date.atStartOfDay(tz).toInstant(), date.plusDays(1).atStartOfDay(tz).toInstant());
        return new FlowDay(flowMinutes(day, shares(line)), day.all());
    }

    private static Map<UUID, Double> flowMinutes(DayEvents day, Map<UUID, Double> shares) {
        Map<UUID, Double> out = new LinkedHashMap<>();
        if (day.untimed().isEmpty()) {
            for (Segment s : segments(day.timed())) addFlowMinutes(s, shares, out);
            return out;
        }
        boolean oneZone = day.all().stream().map(IrrigationEvent::getZoneId).distinct().count() == 1;
        ToDoubleFunction<IrrigationEvent> share = e -> oneZone ? 1 : shares.getOrDefault(e.getZoneId(), 1.0);
        for (Run r : day.timed()) out.put(r.event().getId(), minutes(r.start(), r.end()) * share.applyAsDouble(r.event()));
        for (IrrigationEvent e : day.untimed()) out.put(e.getId(), e.getDurationMin().doubleValue() * share.applyAsDouble(e));
        return out;
    }

    private static void addFlowMinutes(Segment s, Map<UUID, Double> shares, Map<UUID, Double> out) {
        Set<UUID> zones = s.zones();
        for (Run r : s.running()) {
            UUID zone = r.event().getZoneId();
            long sameZone = s.running().stream().filter(x -> x.event().getZoneId().equals(zone)).count();
            out.merge(r.event().getId(), s.minutes() * runningShare(zone, zones, shares) / sameZone, Double::sum);
        }
    }

    /**
     * Part of the line's flow that goes to {@code zone} while {@code running} zones run: all of it when it runs alone, else
     * its share among those running. When a zone that is not linked to the line runs too, the split is unknown and the fixed
     * share is kept.
     */
    static double runningShare(UUID zone, Set<UUID> running, Map<UUID, Double> shares) {
        if (running.size() == 1) return 1;
        double own = shares.getOrDefault(zone, 1.0);
        if (!shares.keySet().containsAll(running)) return own;
        return own / running.stream().mapToDouble(shares::get).sum(); // shares are above 0 (001)
    }

    private Map<UUID, Double> shares(IrrigationLine line) {
        return zoneLines.selectList(new LambdaQueryWrapper<ZoneIrrigationLine>()
                .eq(ZoneIrrigationLine::getIrrigationLineId, line.getId())).stream()
                .collect(Collectors.toMap(ZoneIrrigationLine::getZoneId, z -> z.getAllocationFraction().doubleValue()));
    }

    private DayEvents dayEvents(IrrigationLine line, LocalDate date, Instant from, Instant to) {
        // yesterday's events count only for the part that runs past midnight
        List<IrrigationEvent> rows = events.selectList(new LambdaQueryWrapper<IrrigationEvent>()
                .eq(IrrigationEvent::getIrrigationLineId, line.getId()).eq(IrrigationEvent::getIsVoided, false)
                .in(IrrigationEvent::getEventDate, date.minusDays(1), date).gt(IrrigationEvent::getDurationMin, 0)
                .orderByAsc(IrrigationEvent::getStartedAt).orderByAsc(IrrigationEvent::getId));
        List<Run> timed = new ArrayList<>();
        List<IrrigationEvent> untimed = new ArrayList<>();
        for (IrrigationEvent e : rows) {
            if (e.getStartedAt() == null) {
                if (date.equals(e.getEventDate())) untimed.add(e);
                continue;
            }
            Instant s = e.getStartedAt().toInstant(), end = end(e);
            Instant cs = s.isBefore(from) ? from : s, ce = end.isAfter(to) ? to : end;
            if (cs.isBefore(ce)) timed.add(new Run(e, cs, ce));
        }
        timed.sort(Comparator.comparing(Run::start).thenComparing(r -> r.event().getId()));
        return new DayEvents(timed, untimed);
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

    /** Joins neighbours with the same zones, and a span too short to judge with the next one (the last with the one before). */
    private static List<List<Segment>> spans(List<Segment> segments, double minMinutes) {
        List<List<Segment>> out = new ArrayList<>();
        for (Segment s : segments) {
            List<Segment> last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last == null || length(last) >= minMinutes && !last.get(last.size() - 1).zones().equals(s.zones()))
                out.add(last = new ArrayList<>());
            last.add(s);
        }
        if (out.size() > 1 && length(out.get(out.size() - 1)) < minMinutes) {
            List<Segment> tail = out.remove(out.size() - 1);
            out.get(out.size() - 1).addAll(tail);
        }
        return out;
    }

    private static double length(List<Segment> span) {
        return minutes(span.get(0).start(), span.get(span.size() - 1).end());
    }

    private static Window timedWindow(List<Segment> span, Map<UUID, Double> shares, List<Series> flow, List<Series> pressure,
                                      LineConfig cfg, ZoneId tz, Instant now, Judge judge) {
        Instant start = span.get(0).start(), end = span.get(span.size() - 1).end();
        String label = HM.format(start.atZone(tz)) + "-" + HM.format(end.atZone(tz));
        double minutes = minutes(start, end), weighted = 0;
        Map<UUID, Double> weightOf = new LinkedHashMap<>(), flowMinutes = new LinkedHashMap<>();
        String problem = null;
        for (Segment s : span) {
            addFlowMinutes(s, shares, flowMinutes);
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
        Window w = new Window(label, minutes, weighted, mean, minutes, p, problem);
        judge.add(w, weightOf, flowMinutes);
        return w;
    }

    /**
     * At least one event has no start time: compare the whole day, which needs one zone only. The irrigation may have run
     * in any gap of the meter, so gaps are neither read as no flow nor filled: they must be small against the irrigation.
     */
    private static Window dayWindow(IrrigationLine line, List<IrrigationEvent> untimed, List<Run> timed, Instant from,
                                    Instant to, Instant now, List<Series> flow, List<Series> pressure, LineConfig cfg,
                                    Judge judge, Map<UUID, Double> flowMinutes) {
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
        OptionalDouble litres = flow.stream().filter(s -> metered - s.minutes() <= cfg.maxGapShare() * minutes)
                .mapToDouble(Series::litres).average();
        if (problem == null && litres.isEmpty())
            problem = "no start time, and the line meter has gaps in which the irrigation may have run";
        Double p = problem == null ? runningPressure(line, flow, pressure, cfg) : null;
        Window w = new Window("day", minutes, minutes, problem == null ? (Double) (litres.getAsDouble() / metered) : null,
                metered, p, problem);
        judge.add(w, minutesOf, flowMinutes);
        return w;
    }

    static Instant end(IrrigationEvent timed) {
        return timed.getStartedAt().toInstant().plusSeconds(Math.round(timed.getDurationMin().doubleValue() * 60));
    }

    /** Minutes the event ran within [from, to), the farm-local day {@code date}. Without a start time: all on its own date. */
    static double minutesOn(IrrigationEvent e, LocalDate date, Instant from, Instant to) {
        if (e.getStartedAt() == null) return date.equals(e.getEventDate()) ? e.getDurationMin().doubleValue() : 0;
        Instant s = e.getStartedAt().toInstant(), end = end(e);
        Instant cs = s.isBefore(from) ? from : s, ce = end.isAfter(to) ? to : end;
        return cs.isBefore(ce) ? minutes(cs, ce) : 0;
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
                if (!running.isEmpty()) out.add(new Segment(s, cut, running));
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
