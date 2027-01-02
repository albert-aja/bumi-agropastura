package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.SensorDtos.*;
import com.bumi.agropastura.iot.SensorLimits.Level;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Read side of the sensor screens: what each place measures now. A fixed number of queries whatever the farm size. */
@Service
@RequiredArgsConstructor
public class SensorViewService {

    /** A reading older than this is not shown at all. */
    private static final Duration WINDOW = Duration.ofDays(7);
    /** Shown on the Devices screen instead. */
    private static final String BATTERY = "battery_v";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    private record Key(String type, UUID id) {}

    private record Channel(String unit, String kind) {}

    private record Sensor(Key place, int staleAfterMin, Map<String, Channel> channels) {}

    private record Name(Key place, String name) {}

    /**
     * One row per channel of each sensor attached to a place now, each joined to its own readings so that the
     * (device_id, channel, ts) index bounds the work. Readings count only since the sensor was attached there: a moved
     * sensor must not carry its old place's values with it.
     */
    private static final String ATTACHED_CHANNELS = """
            from device_attachments a
            join devices d on d.id = a.device_id and d.status <> 'retired'
            join device_type_versions v on v.id = d.device_type_version_id
            cross join lateral jsonb_array_elements(v.channels) c
            """;

    private static final String CHANNEL_READINGS = """
            from telemetry_readings t
            where t.device_id = a.device_id and t.channel = c ->> 'channel' and t.farm_id = a.farm_id
              and t.quality = 'measured' and t.ts >= greatest(?::timestamptz, lower(a.valid_during))
              and t.ts <= ?::timestamptz
            """;

    @Transactional(readOnly = true)
    public List<SensorPlaceDto> places(UUID farmId) {
        Instant now = clock.instant();
        Map<UUID, Sensor> sensors = sensors(farmId, now);
        Map<Key, Map<String, List<SensorReadingDto>>> found = new HashMap<>();
        latest(farmId, now, sensors, found);
        totals(farmId, now, sensors, found);

        Map<Key, Integer> counts = new HashMap<>();
        sensors.values().forEach(s -> counts.merge(s.place(), 1, Integer::sum));

        List<SensorPlaceDto> out = new ArrayList<>();
        for (Name n : names(farmId)) {
            Key k = n.place();
            boolean alwaysListed = k.type().equals("tank") || k.type().equals("cold_room");
            if (!alwaysListed && !counts.containsKey(k)) continue;
            List<SensorReadingDto> readings = found.getOrDefault(k, Map.of()).values().stream()
                    .map(SensorViewService::shown).sorted(Comparator.comparing(SensorReadingDto::channel)).toList();
            Level level = readings.stream().map(r -> Level.valueOf(r.level().toUpperCase(Locale.ROOT)))
                    .max(Comparator.naturalOrder()).orElse(Level.NONE);
            boolean missing = sensors.values().stream().filter(s -> s.place().equals(k))
                    .flatMap(s -> s.channels().keySet().stream())
                    .filter(channel -> SensorLimits.watched(k.type(), channel))
                    .anyMatch(channel -> readings.stream().noneMatch(r -> r.channel().equals(channel) && !r.stale()));
            // "OK" is a claim about everything watched here; a warning stands on its own
            if (missing && level == Level.OK) level = Level.NONE;
            out.add(new SensorPlaceDto(k.type(), k.id(), n.name(), level.wire(), counts.getOrDefault(k, 0), missing,
                    readings));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<RainEventDto> rainEvents(UUID farmId, int days, int dryGapMinutes, boolean includeSimulated) {
        int clampedDays = Math.max(1, Math.min(days, 30));
        int clampedGap = Math.max(5, Math.min(dryGapMinutes, 720));
        OffsetDateTime since = clock.instant().minus(Duration.ofDays(clampedDays)).atOffset(ZoneOffset.UTC);
        List<RainEventSegmenter.RainInterval> rows = jdbc.query("""
                select t.ts, t.value, d.is_simulated
                  from telemetry_readings t
                  join devices d on d.id = t.device_id
                  join device_type_versions v on v.id = d.device_type_version_id
                  join device_types dt on dt.id = v.device_type_id
                 where t.farm_id = ?
                   and dt.code in ('RAIN_GAUGE', 'WEATHER_STATION')
                   and t.channel in ('rain_mm', 'rainfall_mm', 'gauge_rain_mm')
                   and t.quality = 'measured'
                   and t.ts >= ?
                 order by t.ts asc
                 limit 2000
                """, (rs, i) -> {
            OffsetDateTime ts = rs.getObject("ts", OffsetDateTime.class);
            BigDecimal val = rs.getBigDecimal("value");
            boolean sim = rs.getBoolean("is_simulated");
            return new RainEventSegmenter.RainInterval(
                    ts,
                    ts == null ? null : ts.plusMinutes(RainEventSegmenter.DEFAULT_INTERVAL_MINUTES),
                    val == null ? null : val.doubleValue(),
                    sim ? "simulated" : "iot_sensor"
            );
        }, farmId, since);
        return RainEventSegmenter.segment(rows, clampedGap, includeSimulated);
    }

    /**
     * Closed periods only, oldest first, one point each: hours for 24h and 7d, the farm's days for 30d. A target of
     * another farm answers like an unknown one.
     */
    @Transactional(readOnly = true)
    public SensorHistoryDto history(UUID farmId, String targetType, UUID targetId, String channel, String range) {
        Key place = new Key(targetType, targetId);
        if (names(farmId).stream().noneMatch(n -> n.place().equals(place)))
            throw new AccessDeniedException("access denied");
        boolean daily = "30d".equals(range);
        int count = switch (range) {
            case "24h" -> 24;
            case "7d" -> 7 * 24;
            case "30d" -> 30;
            default -> throw new IllegalArgumentException("unknown range: " + range);
        };
        Channel c = BATTERY.equals(channel) ? null : jdbc.queryForList("""
                        select v.channels::text from device_attachments a
                        join devices d on d.id = a.device_id
                        join device_type_versions v on v.id = d.device_type_version_id
                        where a.farm_id = ? and a.target_type = ? and a.target_id = ?""", String.class,
                        farmId, targetType, targetId).stream()
                .map(definition -> channels(definition).get(channel)).filter(Objects::nonNull).findFirst().orElse(null);
        if (c == null) throw new IllegalArgumentException("no such channel here: " + channel);

        ZoneId zone = zone(farmId);
        Instant now = clock.instant();
        List<Instant> starts = new ArrayList<>(count);
        if (daily) {
            LocalDate today = LocalDate.ofInstant(now, zone);
            for (int i = count; i > 0; i--) starts.add(today.minusDays(i).atStartOfDay(zone).toInstant());
        } else {
            Instant open = now.truncatedTo(ChronoUnit.HOURS);
            for (int i = count; i > 0; i--) starts.add(open.minus(Duration.ofHours(i)));
        }

        Map<Instant, SensorPointDto> stored = new HashMap<>();
        jdbc.query("""
                select period_start, mean_value, min_value, max_value, sum_value, time_above_min
                from telemetry_features
                where farm_id = ? and subject_type = ? and subject_id = ? and channel = ? and period_type = ?
                  and is_current and quality = 'measured' and period_start >= ?::timestamptz""", rs -> {
            OffsetDateTime start = rs.getObject(1, OffsetDateTime.class);
            boolean total = c.kind().equals("total"), flag = c.kind().equals("flag"), value = !total && !flag;
            stored.put(start.toInstant(), new SensorPointDto(start,
                    value ? rs.getBigDecimal(2) : null, value ? rs.getBigDecimal(3) : null,
                    value ? rs.getBigDecimal(4) : null, total ? rs.getBigDecimal(5) : null,
                    flag ? rs.getBigDecimal(6) : null));
        }, farmId, targetType, targetId, channel, daily ? "day" : "hour", starts.get(0).toString());

        List<SensorPointDto> points = starts.stream().map(start -> stored.getOrDefault(start,
                new SensorPointDto(start.atOffset(ZoneOffset.UTC), null, null, null, null, null))).toList();
        return new SensorHistoryDto(channel, c.unit(), c.kind(), daily ? "day" : "hour", points);
    }

    /** Latest stored telemetry.dewpoint and telemetry.residual diagnostic series for a zone. */
    @Transactional(readOnly = true)
    public ZoneTelemetryDiagnosticsDto telemetryDiagnostics(UUID farmId, UUID zoneId) {
        Integer owns = jdbc.queryForObject(
                "select count(*) from zones where id = ? and farm_id = ?", Integer.class, zoneId, farmId);
        if (owns == null || owns == 0) throw new AccessDeniedException("access denied");
        ZoneId zone = zone(farmId);
        DewPointDiagnosticDto dew = loadDewPoint(farmId, zoneId, zone);
        ResidualDiagnosticDto res = loadResidual(farmId, zoneId, zone);
        return new ZoneTelemetryDiagnosticsDto(dew, res);
    }

    private DewPointDiagnosticDto loadDewPoint(UUID farmId, UUID zoneId, ZoneId zone) {
        List<DewPointDiagnosticDto> rows = jdbc.query("""
                select period_start, acceptance_status, outputs::text
                from calculation_results
                where farm_id = ? and module_key = 'telemetry.dewpoint' and subject_type = 'zone' and subject_id = ?
                order by period_start desc, created_at desc limit 1""",
                (rs, i) -> parseDewPoint(rs.getObject(1, OffsetDateTime.class), zone, rs.getString(2), rs.getString(3)),
                farmId, zoneId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private ResidualDiagnosticDto loadResidual(UUID farmId, UUID zoneId, ZoneId zone) {
        List<ResidualDiagnosticDto> rows = jdbc.query("""
                select period_start, acceptance_status, outputs::text
                from calculation_results
                where farm_id = ? and module_key = 'telemetry.residual' and subject_type = 'zone' and subject_id = ?
                order by period_start desc, created_at desc limit 1""",
                (rs, i) -> parseResidual(rs.getObject(1, OffsetDateTime.class), zone, rs.getString(2), rs.getString(3)),
                farmId, zoneId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private DewPointDiagnosticDto parseDewPoint(OffsetDateTime periodStart, ZoneId zone, String status, String outputsJson) {
        try {
            JsonNode o = json.readTree(outputsJson);
            List<DewPointHourDto> hours = new ArrayList<>();
            for (JsonNode h : o.path("hours")) {
                String hs = h.hasNonNull("hourStart") ? h.get("hourStart").asText() : null;
                hours.add(new DewPointHourDto(
                        hs == null ? null : OffsetDateTime.parse(hs),
                        optDouble(h, "tempC"), optDouble(h, "rhPct"), optDouble(h, "minTempC"),
                        optDouble(h, "dewPointC"), optDouble(h, "depressionC"),
                        h.hasNonNull("risk") ? h.get("risk").asBoolean() : null,
                        h.hasNonNull("skipped") ? h.get("skipped").asText() : null));
            }
            String calcDate = periodStart == null ? null : periodStart.atZoneSameInstant(zone).toLocalDate().toString();
            return new DewPointDiagnosticDto(calcDate, status, optDouble(o, "minDepressionC"),
                    optInt(o, "riskHours"), optDouble(o, "marginC"), hours);
        } catch (Exception e) {
            return null;
        }
    }

    private ResidualDiagnosticDto parseResidual(OffsetDateTime periodStart, ZoneId zone, String status, String outputsJson) {
        try {
            JsonNode o = json.readTree(outputsJson);
            List<ResidualDayDto> days = new ArrayList<>();
            for (JsonNode d : o.path("days")) {
                days.add(new ResidualDayDto(
                        d.hasNonNull("date") ? d.get("date").asText() : null,
                        optDouble(d, "measuredMm"), optDouble(d, "predictedMm"), optDouble(d, "residualMm")));
            }
            String calcDate = periodStart == null ? null : periodStart.atZoneSameInstant(zone).toLocalDate().toString();
            return new ResidualDiagnosticDto(calcDate, status, optInt(o, "pairedDays"), optInt(o, "windowDays"),
                    optDouble(o, "biasMm"), optDouble(o, "noiseMm"), optDouble(o, "persistenceThresholdMm"), days);
        } catch (Exception e) {
            return null;
        }
    }

    private static Double optDouble(JsonNode n, String field) {
        return n.hasNonNull(field) ? n.get(field).asDouble() : null;
    }

    private static Integer optInt(JsonNode n, String field) {
        return n.hasNonNull(field) ? n.get(field).asInt() : null;
    }

    private ZoneId zone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    /** Of several sensors on one place: a fresh reading over a stale one, then the worst level, then the newest. */
    private static SensorReadingDto shown(List<SensorReadingDto> all) {
        return all.stream().max(Comparator.<SensorReadingDto, Boolean>comparing(r -> !r.stale())
                .thenComparing(r -> Level.valueOf(r.level().toUpperCase(Locale.ROOT)))
                .thenComparing(SensorReadingDto::ts)).orElseThrow();
    }

    private Map<UUID, Sensor> sensors(UUID farmId, Instant now) {
        Map<UUID, Sensor> out = new HashMap<>();
        jdbc.query("""
                select d.id, a.target_type, a.target_id, v.stale_after_min, v.channels::text
                from device_attachments a
                join devices d on d.id = a.device_id and d.status <> 'retired'
                join device_type_versions v on v.id = d.device_type_version_id
                where a.farm_id = ? and a.valid_during @> ?::timestamptz
                and a.target_type not in ('animal', 'equipment')""", rs -> {
            out.put(rs.getObject(1, UUID.class), new Sensor(new Key(rs.getString(2), rs.getObject(3, UUID.class)),
                    rs.getInt(4), channels(rs.getString(5))));
        }, farmId, now.toString());
        return out;
    }

    private Map<String, Channel> channels(String definition) {
        try {
            Map<String, Channel> out = new HashMap<>();
            for (JsonNode c : json.readTree(definition)) {
                String unit = c.path("unit").asText();
                boolean summed = false;
                for (JsonNode agg : c.path("agg")) summed |= "sum".equals(agg.asText());
                out.put(c.path("channel").asText(),
                        new Channel(unit, summed ? "total" : "flag".equals(unit) ? "flag" : "value"));
            }
            return out;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("unreadable channel definition", e);
        }
    }

    private void latest(UUID farmId, Instant now, Map<UUID, Sensor> sensors,
                        Map<Key, Map<String, List<SensorReadingDto>>> found) {
        var rawLimits = com.bumi.agropastura.settings.RuntimeCalcConfig.forFarm(
                jdbc, "iot.sensor_limits", now.atZone(java.time.ZoneOffset.UTC).toLocalDate(), farmId).orElse(null);
        var resolvedLimits = com.bumi.agropastura.settings.RuntimeCalcConfig.parseSensorLimits(
                rawLimits, SensorLimits.defaultLimits());
        jdbc.query("select a.device_id, c ->> 'channel', r.value, r.ts " + ATTACHED_CHANNELS
                + "cross join lateral (select t.value, t.ts " + CHANNEL_READINGS + "order by t.ts desc, t.seq desc limit 1) r "
                + "where a.farm_id = ? and a.valid_during @> ?::timestamptz", rs -> {
            Sensor s = sensors.get(rs.getObject(1, UUID.class));
            String name = rs.getString(2);
            if (s == null || BATTERY.equals(name)) return;
            Channel c = s.channels().get(name);
            if (c == null || c.kind().equals("total")) return;
            BigDecimal value = rs.getBigDecimal(3);
            OffsetDateTime ts = rs.getObject(4, OffsetDateTime.class);
            boolean stale = stale(ts, now, s);
            Level level = stale ? Level.NONE : SensorLimits.level(s.place().type(), name, value.doubleValue(), resolvedLimits);
            add(found, s.place(), new SensorReadingDto(name, c.unit(), value, ts, stale, level.wire(), c.kind()));
        }, now.minus(WINDOW).toString(), now.toString(), farmId, now.toString());
    }

    /** One 5-minute slice of rain or eggs means nothing, so summed channels show the farm's day so far. */
    private void totals(UUID farmId, Instant now, Map<UUID, Sensor> sensors,
                        Map<Key, Map<String, List<SensorReadingDto>>> found) {
        ZoneId zone = zone(farmId);
        Instant midnight = LocalDate.ofInstant(now, zone).atStartOfDay(zone).toInstant();
        Map<Key, Map<String, SensorReadingDto>> sums = new HashMap<>();
        jdbc.query("select a.device_id, c ->> 'channel', r.total, r.newest " + ATTACHED_CHANNELS
                + "cross join lateral (select sum(t.value) as total, max(t.ts) as newest " + CHANNEL_READINGS + ") r "
                + "where a.farm_id = ? and a.valid_during @> ?::timestamptz and c -> 'agg' @> '[\"sum\"]'::jsonb "
                + "and r.total is not null", rs -> {
            Sensor s = sensors.get(rs.getObject(1, UUID.class));
            String name = rs.getString(2);
            if (s == null) return;
            Channel c = s.channels().get(name);
            if (c == null || !c.kind().equals("total")) return;
            OffsetDateTime ts = rs.getObject(4, OffsetDateTime.class);
            SensorReadingDto one = new SensorReadingDto(name, c.unit(), rs.getBigDecimal(3), ts, stale(ts, now, s),
                    Level.NONE.wire(), c.kind());
            sums.computeIfAbsent(s.place(), k -> new HashMap<>()).merge(name, one, (a, b) -> {
                OffsetDateTime newest = a.ts().isAfter(b.ts()) ? a.ts() : b.ts();
                return new SensorReadingDto(name, a.unit(), a.value().add(b.value()), newest,
                        a.stale() && b.stale(), a.level(), a.kind());
            });
        }, midnight.toString(), now.toString(), farmId, now.toString());
        sums.forEach((place, byChannel) -> byChannel.values().forEach(r -> add(found, place, r)));
    }

    private static boolean stale(OffsetDateTime ts, Instant now, Sensor s) {
        return Duration.between(ts.toInstant(), now).compareTo(Duration.ofMinutes(s.staleAfterMin())) > 0;
    }

    private static void add(Map<Key, Map<String, List<SensorReadingDto>>> found, Key place, SensorReadingDto r) {
        found.computeIfAbsent(place, k -> new HashMap<>()).computeIfAbsent(r.channel(), c -> new ArrayList<>()).add(r);
    }

    private List<Name> names(UUID farmId) {
        StringJoiner sql = new StringJoiner(" union all ", "", " order by 1, 3, 2");
        for (String[] t : new String[][]{{"zone", "zones"}, {"irrigation_line", "irrigation_lines"}, {"pump", "pumps"},
                {"cold_room", "cold_rooms"}, {"tank", "tanks"}, {"herd_pen", "livestock_pens"}, {"warehouse", "inv_warehouses"}}) {
            sql.add("select '" + t[0] + "' as type, id, name from " + t[1] + " where farm_id = ?");
        }
        Object[] args = Collections.nCopies(7, farmId).toArray();
        return jdbc.query(sql.toString(), (rs, i) -> new Name(
                new Key(rs.getString(1), rs.getObject(2, UUID.class)), rs.getString(3)), args);
    }
}
