package com.bumi.agropastura.iot.agg;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.bumi.agropastura.entity.DeviceTypeVersion;
import com.bumi.agropastura.entity.TelemetryFeature;
import com.bumi.agropastura.iot.agg.FeatureMath.ChannelSpec;
import com.bumi.agropastura.iot.agg.FeatureMath.FeatureValues;
import com.bumi.agropastura.iot.agg.FeatureMath.Sample;
import com.bumi.agropastura.mapper.DeviceTypeVersionMapper;
import com.bumi.agropastura.mapper.TelemetryFeatureMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.ModuleDescriptor;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Builds hourly (UTC hour) and daily (farm-local day) features per attachment subject and channel from raw readings.
 * Each pass covers (a) every hour that closed since {@code last_hour_end}, (b) every closed hour and farm-local day
 * touched by readings received since {@code last_received_at} (late data), and (c) every farm-local day that closed
 * since the previous pass. Readings are attributed to the attachment valid at the reading's {@code ts}. A feature row
 * is appended (new revision, old row demoted) only when its values differ from the current row; a changed daily
 * feature (new or revised) enqueues {@code late_data} jobs for the channel's consumer modules.
 *
 * <p>First pass ({@code last_hour_end} null): starts at the earliest finite attachment lower bound, else the earliest
 * reading, truncated to the hour. Open periods (hour not ended, local day not ended at the current hour boundary) are
 * never written; they are picked up by (a)/(c) once closed.
 */
@Slf4j
@Service
public class AggregationService {

    static final String CONFIG = "telemetry_aggregation";
    private static final Duration HOUR = Duration.ofHours(1);
    /** Rescan window below last_received_at; must exceed the ingest transaction timeout (30 s). */
    static final Duration OVERLAP = Duration.ofMinutes(2);

    private final JdbcTemplate jdbc;
    private final TelemetryFeatureMapper features;
    private final DeviceTypeVersionMapper typeVersions;
    private final ModuleRegistry registry;
    private final JobQueue queue;
    private final ConfigResolver configs;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public AggregationService(JdbcTemplate jdbc, TelemetryFeatureMapper features, DeviceTypeVersionMapper typeVersions,
                              ModuleRegistry registry, JobQueue queue, ConfigResolver configs, Clock clock,
                              PlatformTransactionManager txm, @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.features = features;
        this.typeVersions = typeVersions;
        this.registry = registry;
        this.queue = queue;
        this.configs = configs;
        this.clock = clock;
        // explicit template, not @Transactional: scheduled() -> runOnce() are self-calls that bypass the proxy
        this.tx = new TransactionTemplate(txm);
        this.enabled = enabled;
    }

    /** One subject and period to (re)aggregate; {@code localDate} is the farm-local date of the period start. */
    record Target(UUID farmId, String subjectType, UUID subjectId, String periodType, Instant start, Instant end,
                  LocalDate localDate) {}

    private record Attachment(UUID deviceId, UUID typeVersionId, double overlapSeconds) {}

    @Scheduled(fixedDelayString = "PT5M")
    public void scheduled() {
        if (enabled) runOnce();
    }

    /** @return number of feature rows written */
    public int runOnce() {
        return runOnce(clock.instant());
    }

    /**
     * One pass in one transaction: the watermark row lock, every demote + insert, enqueued jobs and the watermark
     * update commit together or not at all.
     *
     * @return number of feature rows written
     */
    public int runOnce(Instant now) {
        Integer written = tx.execute(status -> pass(now));
        return written == null ? 0 : written;
    }

    private int pass(Instant now) {
        // row lock serialises concurrent passes (several backend instances)
        Map<String, Object> state = jdbc.queryForMap(
                "select last_received_at, last_hour_end from aggregation_state where id = 1 for update");
        Instant lastHourEnd = instant(state.get("last_hour_end"));
        Instant lastReceived = instant(state.get("last_received_at"));
        Instant hourEnd = now.truncatedTo(ChronoUnit.HOURS);
        Map<UUID, ZoneId> zones = new HashMap<>();
        jdbc.query("select id, timezone from farms", rs -> {
            zones.put(rs.getObject("id", UUID.class), ZoneId.of(rs.getString("timezone")));
        });

        Instant from = lastHourEnd != null ? lastHourEnd : firstStart(hourEnd);
        Set<Target> targets = new LinkedHashSet<>();
        if (from.isBefore(hourEnd)) {
            closedHours(from, hourEnd, zones, targets);                              // (a)
        }
        Instant maxReceived = lateData(lastReceived, hourEnd, zones, targets);      // (b)
        if (from.isBefore(hourEnd)) {
            closedDays(from, hourEnd, zones, targets);                               // (c)
        }

        Map<LocalDate, Double> minCompleteness = new HashMap<>();
        Map<UUID, DeviceTypeVersion> versions = new HashMap<>();
        int written = 0;
        for (Target t : targets) {
            double minC = minCompleteness.computeIfAbsent(t.localDate(), d -> ((Number) configs.resolve(CONFIG, d)
                    .getConfig().get("min_completeness")).doubleValue());
            written += aggregate(t, minC, versions);
        }

        Instant newHourEnd = lastHourEnd != null && lastHourEnd.isAfter(hourEnd) ? lastHourEnd : hourEnd;
        Instant newReceived = maxReceived == null ? lastReceived
                : lastReceived != null && lastReceived.isAfter(maxReceived) ? lastReceived : maxReceived;
        jdbc.update("update aggregation_state set last_hour_end = ?, last_received_at = ? where id = 1",
                Timestamp.from(newHourEnd), newReceived == null ? null : Timestamp.from(newReceived));
        if (written > 0) log.info("aggregation: {} targets, {} features written", targets.size(), written);
        return written;
    }

    private Instant firstStart(Instant hourEnd) {
        Timestamp first = jdbc.queryForObject("""
                select coalesce((select min(lower(valid_during)) from device_attachments where not lower_inf(valid_during)),
                                (select min(ts) from telemetry_readings))""", Timestamp.class);
        if (first == null) return hourEnd;
        Instant start = first.toInstant().truncatedTo(ChronoUnit.HOURS);
        return start.isAfter(hourEnd) ? hourEnd : start;
    }

    /** (a) every hour in [from, hourEnd) for every attachment active in it. */
    private void closedHours(Instant from, Instant hourEnd, Map<UUID, ZoneId> zones, Set<Target> out) {
        jdbc.query("""
                select distinct a.farm_id, a.target_type, a.target_id, h.h as period_start
                from generate_series(?::timestamptz, ?::timestamptz - interval '1 hour', interval '1 hour') as h(h)
                join device_attachments a on a.valid_during && tstzrange(h.h, h.h + interval '1 hour')
                order by period_start""", rs -> {
            out.add(hourTarget(rs, rs.getTimestamp("period_start").toInstant(), zones));
        }, Timestamp.from(from), Timestamp.from(hourEnd));
    }

    /**
     * (b) closed hours and local days touched by readings received after the watermark minus {@link #OVERLAP}.
     * received_at defaults to the ingest transaction's start, so a batch committing after a pass can carry a
     * received_at below that pass's max; ingest transactions time out after 30 s, and the overlap rescans that window.
     * Rescans are harmless: unchanged features write nothing and enqueue nothing. M is read once and bounds the scan.
     *
     * @return M, the max received_at seen (null when there are no readings in the window)
     */
    private Instant lateData(Instant lastReceived, Instant hourEnd, Map<UUID, ZoneId> zones, Set<Target> out) {
        Timestamp after = Timestamp.from(lastReceived == null ? Instant.EPOCH : lastReceived.minus(OVERLAP));
        Timestamp max = jdbc.queryForObject("select max(received_at) from telemetry_readings where received_at > ?",
                Timestamp.class, after);
        if (max == null) return null;
        jdbc.query("""
                select distinct a.farm_id, a.target_type, a.target_id,
                       date_trunc('hour', r.ts, 'UTC') as hour_start, date_trunc('day', r.ts, f.timezone) as day_start
                from telemetry_readings r
                join device_attachments a on a.device_id = r.device_id and a.valid_during @> r.ts
                join farms f on f.id = a.farm_id
                where r.received_at > ? and r.received_at <= ?""", rs -> {
            Instant hour = rs.getTimestamp("hour_start").toInstant();
            if (!hour.plus(HOUR).isAfter(hourEnd)) out.add(hourTarget(rs, hour, zones));
            UUID farm = rs.getObject("farm_id", UUID.class);
            Target day = dayTarget(rs, farm, zones.get(farm),
                    rs.getTimestamp("day_start").toInstant().atZone(zones.get(farm)).toLocalDate());
            if (!day.end().isAfter(hourEnd)) out.add(day);
        }, after, max);
        return max.toInstant();
    }

    /** (c) every farm-local day whose end lies in (from, hourEnd], for every attachment active in it. */
    private void closedDays(Instant from, Instant hourEnd, Map<UUID, ZoneId> zones, Set<Target> out) {
        for (Map.Entry<UUID, ZoneId> farm : zones.entrySet()) {
            ZoneId zone = farm.getValue();
            for (LocalDate d = from.atZone(zone).toLocalDate().minusDays(1); ; d = d.plusDays(1)) {
                Instant start = d.atStartOfDay(zone).toInstant();
                Instant end = d.plusDays(1).atStartOfDay(zone).toInstant();
                if (end.isAfter(hourEnd)) break;
                if (!end.isAfter(from)) continue;
                LocalDate date = d;
                jdbc.query("""
                        select distinct farm_id, target_type, target_id from device_attachments
                        where farm_id = ? and valid_during && tstzrange(?, ?)""", rs -> {
                    out.add(new Target(farm.getKey(), rs.getString("target_type"), rs.getObject("target_id", UUID.class),
                            "day", start, end, date));
                }, farm.getKey(), Timestamp.from(start), Timestamp.from(end));
            }
        }
    }

    private static Target hourTarget(ResultSet rs, Instant hour, Map<UUID, ZoneId> zones) throws SQLException {
        UUID farm = rs.getObject("farm_id", UUID.class);
        return new Target(farm, rs.getString("target_type"), rs.getObject("target_id", UUID.class), "hour",
                hour, hour.plus(HOUR), hour.atZone(zones.get(farm)).toLocalDate());
    }

    private static Target dayTarget(ResultSet rs, UUID farm, ZoneId zone, LocalDate date) throws SQLException {
        return new Target(farm, rs.getString("target_type"), rs.getObject("target_id", UUID.class), "day",
                date.atStartOfDay(zone).toInstant(), date.plusDays(1).atStartOfDay(zone).toInstant(), date);
    }

    /** Computes every channel of one subject and period; returns the number of feature rows written. */
    private int aggregate(Target t, double minCompleteness, Map<UUID, DeviceTypeVersion> versions) {
        Timestamp start = Timestamp.from(t.start()), end = Timestamp.from(t.end());
        List<Attachment> atts = jdbc.query("""
                select a.device_id, d.device_type_version_id,
                       extract(epoch from (case when upper_inf(a.valid_during) then ?::timestamptz
                                                else least(upper(a.valid_during), ?::timestamptz) end)
                                        - (case when lower_inf(a.valid_during) then ?::timestamptz
                                                else greatest(lower(a.valid_during), ?::timestamptz) end)) as overlap_s
                from device_attachments a join devices d on d.id = a.device_id
                where a.farm_id = ? and a.target_type = ? and a.target_id = ? and a.valid_during && tstzrange(?, ?)
                order by a.device_id, lower(a.valid_during)""",
                (rs, i) -> new Attachment(rs.getObject("device_id", UUID.class),
                        rs.getObject("device_type_version_id", UUID.class), rs.getDouble("overlap_s")),
                end, end, start, start, t.farmId(), t.subjectType(), t.subjectId(), start, end);
        if (atts.isEmpty()) return 0;

        // channel -> spec (first attached device type defining it), expected samples, contributing devices
        Map<String, ChannelSpec> specs = new LinkedHashMap<>();
        Map<String, Double> expected = new HashMap<>();
        Map<String, SortedSet<UUID>> devices = new HashMap<>();
        for (Attachment a : atts) {
            DeviceTypeVersion v = versions.computeIfAbsent(a.typeVersionId(), typeVersions::selectById);
            if (v == null || v.getChannels() == null) continue;
            for (Map<String, Object> ch : v.getChannels()) {
                String name = String.valueOf(ch.get("channel"));
                specs.putIfAbsent(name, spec(ch, v.getSampleIntervalS()));
                expected.merge(name, Math.max(0, a.overlapSeconds()) / v.getSampleIntervalS(), Double::sum);
                devices.computeIfAbsent(name, k -> new TreeSet<>()).add(a.deviceId());
            }
        }

        Map<String, List<Sample>> samples = new HashMap<>();
        jdbc.query("""
                select r.id, r.device_id, r.channel, r.ts, r.value
                from telemetry_readings r
                join device_attachments a on a.device_id = r.device_id and a.valid_during @> r.ts
                where a.farm_id = ? and a.target_type = ? and a.target_id = ? and r.ts >= ? and r.ts < ?
                order by r.channel, r.ts, r.id""", rs -> {
            BigDecimal value = rs.getBigDecimal("value");
            samples.computeIfAbsent(rs.getString("channel"), k -> new ArrayList<>()).add(new Sample(rs.getLong("id"),
                    rs.getObject("device_id", UUID.class), rs.getTimestamp("ts").toInstant(),
                    value == null ? null : value.doubleValue()));
        }, t.farmId(), t.subjectType(), t.subjectId(), start, end);

        int written = 0;
        for (ChannelSpec spec : specs.values()) {
            List<Sample> s = samples.getOrDefault(spec.channel(), List.of());
            FeatureValues fv = FeatureMath.compute(s, spec, expected.get(spec.channel()), minCompleteness);
            TelemetryFeature row = row(t, spec.channel(), fv, new ArrayList<>(devices.get(spec.channel())), s);
            if (write(row)) {
                written++;
                if ("day".equals(t.periodType())) enqueueConsumers(t, spec.channel());
            }
        }
        return written;
    }

    @SuppressWarnings("unchecked")
    private static ChannelSpec spec(Map<String, Object> ch, int sampleIntervalS) {
        Object agg = ch.get("agg");
        Set<String> aggs = agg instanceof Collection<?> c ? new HashSet<>((Collection<String>) c) : Set.of();
        Double threshold = ch.get("threshold") instanceof Number n ? n.doubleValue() : null;
        return new ChannelSpec(String.valueOf(ch.get("channel")), (String) ch.get("unit"), aggs, threshold,
                sampleIntervalS);
    }

    private static TelemetryFeature row(Target t, String channel, FeatureValues fv, List<UUID> deviceIds,
                                        List<Sample> samples) {
        TelemetryFeature f = new TelemetryFeature();
        f.setFarmId(t.farmId());
        f.setSubjectType(t.subjectType());
        f.setSubjectId(t.subjectId());
        f.setChannel(channel);
        f.setPeriodType(t.periodType());
        f.setPeriodStart(t.start().atOffset(ZoneOffset.UTC));
        f.setPeriodEnd(t.end().atOffset(ZoneOffset.UTC));
        f.setMinValue(dec(fv.min()));
        f.setMaxValue(dec(fv.max()));
        f.setMeanValue(dec(fv.mean()));
        f.setSumValue(dec(fv.sum()));
        f.setTimeAboveMin(dec(fv.timeAboveMin()));
        f.setSampleCount(fv.sampleCount());
        f.setExpectedCount(BigDecimal.valueOf(fv.expectedCount()));
        f.setCompleteness(BigDecimal.valueOf(fv.completeness()).setScale(4, RoundingMode.HALF_UP));
        f.setQuality(fv.quality());
        f.setDeviceIds(deviceIds);
        f.setFirstReadingId(samples.stream().mapToLong(Sample::readingId).min().stream().boxed().findFirst().orElse(null));
        f.setLastReadingId(samples.stream().mapToLong(Sample::readingId).max().stream().boxed().findFirst().orElse(null));
        return f;
    }

    private static BigDecimal dec(Double d) {
        return d == null ? null : BigDecimal.valueOf(d);
    }

    /** Appends {@code row} as the new current revision unless the current row already has the same values. */
    private boolean write(TelemetryFeature row) {
        TelemetryFeature cur = features.selectOne(new LambdaQueryWrapper<TelemetryFeature>()
                .eq(TelemetryFeature::getSubjectType, row.getSubjectType())
                .eq(TelemetryFeature::getSubjectId, row.getSubjectId())
                .eq(TelemetryFeature::getChannel, row.getChannel())
                .eq(TelemetryFeature::getPeriodType, row.getPeriodType())
                .eq(TelemetryFeature::getPeriodStart, row.getPeriodStart())
                .eq(TelemetryFeature::getIsCurrent, true));
        if (cur != null && sameValues(cur, row)) return false;
        if (cur != null) {
            features.update(null, new LambdaUpdateWrapper<TelemetryFeature>()
                    .set(TelemetryFeature::getIsCurrent, false).eq(TelemetryFeature::getId, cur.getId()));
        }
        row.setRevision(cur == null ? 1 : cur.getRevision() + 1);
        row.setIsCurrent(true);
        features.insert(row);
        return true;
    }

    /** Compares the computed values (not reading-id provenance): a late missing reading alone changes nothing. */
    static boolean sameValues(TelemetryFeature a, TelemetryFeature b) {
        return eq(a.getMinValue(), b.getMinValue()) && eq(a.getMaxValue(), b.getMaxValue())
                && eq(a.getMeanValue(), b.getMeanValue()) && eq(a.getSumValue(), b.getSumValue())
                && eq(a.getTimeAboveMin(), b.getTimeAboveMin())
                && Objects.equals(a.getSampleCount(), b.getSampleCount())
                && eq(a.getExpectedCount(), b.getExpectedCount()) && eq(a.getCompleteness(), b.getCompleteness())
                && Objects.equals(a.getQuality(), b.getQuality())
                && Objects.equals(new HashSet<>(nullToEmpty(a.getDeviceIds())), new HashSet<>(nullToEmpty(b.getDeviceIds())));
    }

    private static boolean eq(BigDecimal x, BigDecimal y) {
        return x == null ? y == null : y != null && x.compareTo(y) == 0;
    }

    private static List<UUID> nullToEmpty(List<UUID> l) {
        return l == null ? List.of() : l;
    }

    /**
     * late_data job for every consumer module of the channel, on every written daily feature (the queue dedupes
     * pending jobs). A consumer of another subject type is skipped with a warning: the job's subject id would be
     * of the wrong kind, and mapping subjects across types (e.g. line -> zone) is not defined yet.
     */
    private void enqueueConsumers(Target t, String channel) {
        for (ModuleDescriptor m : registry.consumersOf(channel)) {
            if (!m.subjectType().equals(t.subjectType())) {
                log.warn("aggregation: {}@{} consumes {} but runs on {}, feature subject is {} {}; no job enqueued",
                        m.key(), m.version(), channel, m.subjectType(), t.subjectType(), t.subjectId());
                continue;
            }
            queue.enqueue(new JobRequest(t.farmId(), m.key(), t.subjectType(), t.subjectId(), t.localDate(),
                    t.localDate(), "late_data"));
        }
    }

    private static Instant instant(Object o) {
        if (o == null) return null;
        if (o instanceof Timestamp ts) return ts.toInstant();
        if (o instanceof OffsetDateTime odt) return odt.toInstant();
        throw new IllegalStateException("unexpected timestamp type " + o.getClass());
    }
}
