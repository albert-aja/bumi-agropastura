package com.bumi.agropastura.iot.agg;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.bumi.agropastura.aquaculture.ProbeReadings;
import com.bumi.agropastura.weather.RainGaugeLookup;
import com.bumi.agropastura.entity.DeviceTypeVersion;
import com.bumi.agropastura.entity.TelemetryFeature;
import com.bumi.agropastura.iot.agg.FeatureMath.ChannelSpec;
import com.bumi.agropastura.iot.agg.FeatureMath.FeatureValues;
import com.bumi.agropastura.iot.agg.FeatureMath.Sample;
import com.bumi.agropastura.mapper.DeviceTypeVersionMapper;
import com.bumi.agropastura.mapper.TelemetryFeatureMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.LineRecalcService;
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
 * A run covers (b) every already aggregated hour and farm-local day touched by readings received since
 * {@code last_received_at} (late data), then in chunks (a) every hour that closed since {@code last_hour_end} and (c)
 * every farm-local day that closed since the previous chunk. Readings are attributed to the attachment valid at the
 * reading's {@code ts}. A feature row is appended (new revision, old row demoted) only when its values differ from the
 * current row; a changed daily feature (new or revised) enqueues {@code late_data} jobs for the channel's consumer
 * modules.
 *
 * <p>First pass ({@code last_hour_end} null): starts at the earliest finite attachment lower bound, else the earliest
 * reading, truncated to the hour. Open periods (hour not ended, local day not ended at the current hour boundary) are
 * never written; they are picked up by (a)/(c) once closed.
 *
 * <p>(b) Late data runs first in every run, also while catching up, so a period closed before its readings arrived is
 * fixed on the next run, not only once catch-up reaches the current hour. It reads M = max(received_at) once and walks
 * the readings with received_at in ({@code last_received_at} - {@link #OVERLAP}, M] (no lower bound when the
 * watermark is null) in keyset order (received_at, id), in slices of at most {@link #LATE_SLICE} readings. Each slice
 * is one transaction: it takes the watermark row lock, reads {@code last_hour_end}, recomputes the hours and farm-local
 * days touched by the slice's readings (attributed to the attachment valid at the reading's ts) that end at or before
 * {@code last_hour_end} (later periods are built by the chunks from all raw readings; with {@code last_hour_end} null
 * there is nothing to recompute), and advances the watermark. Memory is bounded to one slice; the time budget is
 * checked between slices (at least one slice runs).
 *
 * <p>Watermark invariant: every reading with received_at &lt;= {@code last_received_at - OVERLAP}, including readings
 * still to be committed, has been aggregated (so each run starts at {@code last_received_at - OVERLAP}). Ingest
 * transactions time out after 30 s and received_at is the transaction start, so a reading not yet visible when M was
 * read (at database time T) has received_at &gt; T - 30 s &gt; T - OVERLAP. Hence:
 * <ul>
 *   <li>a slice takes up to {@link #LATE_SLICE} readings and then the rest of the last reading's received_at tie
 *       group (one ingest transaction, bounded by the ingest body limit), so all readings with received_at &lt;= b,
 *       its last received_at, are done. When b &lt;= T - OVERLAP the slice's transaction sets the watermark to
 *       b + OVERLAP, and the next run starts exactly after b. Completed slices are never redone, and at least one
 *       slice runs per run, so a backlog larger than one run's budget converges over runs. Bounding by T rather than M
 *       keeps this true for a burst ingested within two minutes, e.g. a backfill;</li>
 *   <li>when the walk reaches M the watermark becomes M, as before (the 2-minute rescan below M covers readings
 *       committing late); if a slice boundary already moved it past M, it becomes min(M, T - OVERLAP) + OVERLAP.</li>
 * </ul>
 * The watermark never moves backwards ({@code greatest}). A run whose budget runs out keeps the last committed slice's
 * value. A failing slice is logged, keeps the earlier slices committed, and does not stop the chunks.
 *
 * <p>Catch-up is chunked: one chunk covers at most {@link #MAX_CHUNK} past {@code last_hour_end} and commits in its own
 * transaction, advancing {@code last_hour_end}. {@link #runOnce(Instant)} loops chunks until caught up or
 * {@code time-budget} is spent (shared with (b)), so a long backlog never holds one huge transaction or the scheduler
 * thread for long.
 *
 * <p>Recent hours first: while the backlog is longer than one chunk (new farm with old attachments, long outage), each
 * run also aggregates the last {@link #MAX_CHUNK} before the oldest-first chunks, so current charts are not empty until
 * catch-up finishes. It does not move {@code last_hour_end}; the chunks reach those hours later and find them unchanged.
 *
 * <p>(d) Re-aggregation requests ({@code aggregation_requests}, recorded by a back-dated attachment change): each chunk
 * recomputes up to {@link #MAX_CHUNK} of requested closed hours (and the closed local days touching them) for the
 * request's subject, advancing or deleting the request in the same transaction. A channel that has a current feature
 * but no attached device any more gets a new {@code missing} revision with no devices.
 *
 * <p>Expected sample count per channel uses the channel's own {@code interval_s} when the device type defines one,
 * else the type's {@code sample_interval_s}.
 */
@Slf4j
@Service
public class AggregationService {

    static final String CONFIG = "telemetry_aggregation";
    private static final Duration HOUR = Duration.ofHours(1);
    /** Rescan window below last_received_at; must exceed the ingest transaction timeout (30 s). */
    static final Duration OVERLAP = Duration.ofMinutes(2);
    /** Largest span of hours (past last_hour_end, and of requested re-aggregation) handled in one transaction. */
    static final Duration MAX_CHUNK = Duration.ofHours(72);
    /**
     * Most readings per late-data slice (one transaction). A slice touches at most two targets (hour, local day) per
     * reading and attachment: sparse readings stay near a 72 h chunk's work, dense ones touch few periods.
     */
    static final int LATE_SLICE = 1000;

    private final JdbcTemplate jdbc;
    private final TelemetryFeatureMapper features;
    private final DeviceTypeVersionMapper typeVersions;
    private final ModuleRegistry registry;
    private final JobQueue queue;
    private final ConfigResolver configs;
    private final LineRecalcService lineRecalc;
    private final ProbeReadings probeReadings;
    private final RainGaugeLookup rainGaugeLookup;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final boolean enabled;
    private final Duration timeBudget;
    private int lateSlice = LATE_SLICE;
    /** Readings read by late-data slices since startup (tests assert that completed slices are not redone). */
    private final java.util.concurrent.atomic.AtomicLong lateScanned = new java.util.concurrent.atomic.AtomicLong();

    public AggregationService(JdbcTemplate jdbc, TelemetryFeatureMapper features, DeviceTypeVersionMapper typeVersions,
                              ModuleRegistry registry, JobQueue queue, ConfigResolver configs, LineRecalcService lineRecalc,
                              ProbeReadings probeReadings, RainGaugeLookup rainGaugeLookup, Clock clock,
                              PlatformTransactionManager txm, @Value("${bumi.jobs.enabled:true}") boolean enabled,
                              @Value("${bumi.aggregation.time-budget:PT60S}") Duration timeBudget) {
        this.jdbc = jdbc;
        this.features = features;
        this.typeVersions = typeVersions;
        this.registry = registry;
        this.queue = queue;
        this.configs = configs;
        this.lineRecalc = lineRecalc;
        this.probeReadings = probeReadings;
        this.rainGaugeLookup = rainGaugeLookup;
        this.clock = clock;
        // explicit template, not @Transactional: scheduled() -> runOnce() are self-calls that bypass the proxy
        this.tx = new TransactionTemplate(txm);
        this.enabled = enabled;
        this.timeBudget = timeBudget;
    }

    /** One subject and period to (re)aggregate; {@code localDate} is the farm-local date of the period start. */
    record Target(UUID farmId, String subjectType, UUID subjectId, String periodType, Instant start, Instant end,
                  LocalDate localDate) {}

    private record Attachment(UUID deviceId, UUID typeVersionId, double overlapSeconds) {}

    /** One chunk's outcome; {@code more}: not caught up yet, or re-aggregation requests remain. */
    private record Chunk(int written, boolean more) {}

    @Scheduled(fixedDelayString = "PT5M")
    public void scheduled() {
        if (enabled) runOnce();
    }

    /** @return number of feature rows written */
    public int runOnce() {
        return runOnce(clock.instant());
    }

    /** Tests only: a small slice exercises multi-slice late data without thousands of readings. */
    void lateSliceForTest(int readings) {
        this.lateSlice = readings;
    }

    long lateReadingsScanned() {
        return lateScanned.get();
    }

    /** Chunks until caught up (and no requests remain) or the configured time budget is spent. */
    public int runOnce(Instant now) {
        return runOnce(now, timeBudget);
    }

    /**
     * Runs the late-data pass (b), then chunks, each slice and chunk in its own transaction (the watermark row lock,
     * every demote + insert, enqueued jobs and the watermark update commit together or not at all), until caught up
     * or {@code budget} is spent; at least one late slice (when there are late readings) and one chunk always run. A
     * failing late slice is logged and does not stop the chunks; a failing chunk throws. Earlier slices and chunks stay
     * committed.
     *
     * @return number of feature rows written
     */
    public int runOnce(Instant now, Duration budget) {
        int[] late = {0};
        try {
            late[0] += tx.execute(status -> recentFirst(now));
        } catch (RuntimeException e) {
            WorkerRun.failed(e);
            log.error("aggregation: recent hours failed; running late data and chunks anyway", e);
        }
        // after the recent hours, so repeating them does not slow down catching up
        long deadline = System.nanoTime() + budget.toNanos();
        try {
            lateData(now, deadline, late);
        } catch (RuntimeException e) {
            WorkerRun.failed(e);
            log.error("aggregation: late-data slice failed; watermark kept at the last committed slice, "
                    + "running chunks anyway", e);
        }
        int written = late[0];
        while (true) {
            Chunk c = tx.execute(status -> pass(now));
            if (c == null) return written;
            written += c.written();
            if (!c.more()) return written;
            if (System.nanoTime() - deadline >= 0) {
                log.info("aggregation: time budget {} spent, not caught up yet; continuing next pass", budget);
                return written;
            }
        }
    }

    private Map<UUID, ZoneId> zones() {
        Map<UUID, ZoneId> zones = new HashMap<>();
        jdbc.query("""
                select f.id, f.timezone,
                       exists (select 1 from pg_timezone_names t where t.name = f.timezone) as pg_ok
                from farms f""", rs -> {
            UUID id = rs.getObject("id", UUID.class);
            String tz = rs.getString("timezone");
            if (!rs.getBoolean("pg_ok") || tz == null) {
                log.error("aggregation: skipping farm {} with invalid timezone {}", id, tz);
                return;
            }
            try {
                zones.put(id, ZoneId.of(tz));
            } catch (DateTimeException e) {
                log.error("aggregation: skipping farm {} with invalid timezone {}", id, tz, e);
            }
        });
        return zones;
    }

    /** Row lock on the watermark row: serialises chunks and late batches of concurrent runs (several instances). */
    private Map<String, Object> lockState() {
        return jdbc.queryForMap("select last_received_at, last_hour_end from aggregation_state where id = 1 for update");
    }

    /** @return rows written for the last {@link #MAX_CHUNK}; 0 when the next chunk reaches them anyway */
    private int recentFirst(Instant now) {
        Instant lastHourEnd = instant(lockState().get("last_hour_end"));
        Instant hourEnd = now.truncatedTo(ChronoUnit.HOURS);
        Instant recent = hourEnd.minus(MAX_CHUNK);
        Instant from = lastHourEnd != null ? lastHourEnd : firstStart(hourEnd);
        if (!from.isBefore(recent)) return 0;
        Map<UUID, ZoneId> zones = zones();
        Set<Target> targets = new LinkedHashSet<>();
        closedHours(recent, hourEnd, zones, targets);
        closedDays(recent, hourEnd, zones, targets);
        return aggregateAll(targets, Set.of());
    }

    private Chunk pass(Instant now) {
        Map<String, Object> state = lockState();
        Instant lastHourEnd = instant(state.get("last_hour_end"));
        Instant hourEnd = now.truncatedTo(ChronoUnit.HOURS);
        Map<UUID, ZoneId> zones = zones();

        Instant from = lastHourEnd != null ? lastHourEnd : firstStart(hourEnd);
        Instant chunkEnd = from.plus(MAX_CHUNK).isBefore(hourEnd) ? from.plus(MAX_CHUNK) : hourEnd;
        boolean caughtUp = !chunkEnd.isBefore(hourEnd);
        Set<Target> targets = new LinkedHashSet<>();
        if (from.isBefore(chunkEnd)) {
            closedHours(from, chunkEnd, zones, targets);                             // (a)
        }
        if (from.isBefore(chunkEnd)) {
            closedDays(from, chunkEnd, zones, targets);                              // (c)
        }
        Set<Target> requested = new HashSet<>();
        boolean moreRequests = requests(hourEnd, zones, requested);                 // (d)
        targets.addAll(requested);

        int written = aggregateAll(targets, requested);

        Instant newHourEnd = lastHourEnd != null && lastHourEnd.isAfter(chunkEnd) ? lastHourEnd : chunkEnd;
        jdbc.update("update aggregation_state set last_hour_end = ? where id = 1", Timestamp.from(newHourEnd));
        if (written > 0) {
            log.info("aggregation: hours up to {}, {} targets, {} features written", newHourEnd, targets.size(), written);
        }
        return new Chunk(written, !caughtUp || moreRequests);
    }

    private int aggregateAll(Collection<Target> targets, Set<Target> reattributed) {
        Map<List<Object>, Double> minCompleteness = new HashMap<>();   // (farm, day): orgs may differ
        Map<UUID, DeviceTypeVersion> versions = new HashMap<>();
        int written = 0;
        for (Target t : targets) {
            double minC = minCompleteness.computeIfAbsent(List.of(t.farmId(), t.localDate()), k -> ((Number) configs.resolveForFarm(CONFIG, t.localDate(), t.farmId())
                    .getConfig().get("min_completeness")).doubleValue());
            written += aggregate(t, minC, versions, reattributed.contains(t));
        }
        return written;
    }

    /**
     * (d) Consumes up to {@link #MAX_CHUNK} of requested hours (oldest request first): every closed hour of the slice
     * and every closed local day touching it, for the request's subject. A fully covered request is deleted, a partly
     * covered one advanced to the end of the slice.
     *
     * @return true when requests remain after this chunk
     */
    private boolean requests(Instant hourEnd, Map<UUID, ZoneId> zones, Set<Target> out) {
        long budgetHours = MAX_CHUNK.toHours();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, farm_id, subject_type, subject_id, from_ts, to_ts from aggregation_requests
                order by id limit 100 for update""");
        int done = 0;
        int skipped = 0;
        for (Map<String, Object> r : rows) {
            if (budgetHours <= 0) break;
            long id = ((Number) r.get("id")).longValue();
            UUID farm = (UUID) r.get("farm_id");
            ZoneId zone = zones.get(farm);
            if (zone == null) {
                skipped++;
                continue;
            }
            Instant from = instant(r.get("from_ts")).truncatedTo(ChronoUnit.HOURS);
            Instant to = instant(r.get("to_ts"));
            if (to.isAfter(hourEnd)) to = hourEnd;   // open hours are handled by (a) once closed
            Instant sliceEnd = from.plus(Duration.ofHours(budgetHours));
            if (!sliceEnd.isBefore(to)) sliceEnd = to;
            String type = (String) r.get("subject_type");
            UUID subject = (UUID) r.get("subject_id");
            for (Instant h = from; h.isBefore(sliceEnd); h = h.plus(HOUR)) {
                out.add(new Target(farm, type, subject, "hour", h, h.plus(HOUR), h.atZone(zone).toLocalDate()));
                budgetHours--;
            }
            if (from.isBefore(sliceEnd)) {
                LocalDate last = sliceEnd.minusNanos(1).atZone(zone).toLocalDate();
                for (LocalDate d = from.atZone(zone).toLocalDate(); !d.isAfter(last); d = d.plusDays(1)) {
                    Instant ds = d.atStartOfDay(zone).toInstant(), de = d.plusDays(1).atStartOfDay(zone).toInstant();
                    if (!de.isAfter(hourEnd)) out.add(new Target(farm, type, subject, "day", ds, de, d));
                }
            }
            if (sliceEnd.isBefore(to)) {
                jdbc.update("update aggregation_requests set from_ts = ? where id = ?", Timestamp.from(sliceEnd), id);
            } else {
                jdbc.update("delete from aggregation_requests where id = ?", id);
                done++;
            }
        }
        return rows.size() > done + skipped || (rows.size() == 100 && done > 0);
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
            UUID farm = rs.getObject("farm_id", UUID.class);
            if (!zones.containsKey(farm)) return;
            out.add(hourTarget(rs, rs.getTimestamp("period_start").toInstant(), zones));
        }, Timestamp.from(from), Timestamp.from(hourEnd));
    }

    /**
     * (b) Walks readings received in (watermark - {@link #OVERLAP}, M] in slices of {@link #lateSlice} readings, one
     * transaction each, recomputing the already aggregated periods they touch and advancing the watermark (see the
     * class comment for the invariant). Rescans are harmless: unchanged features write nothing and enqueue nothing.
     *
     * @param written incremented by the feature rows written, also when a later slice throws
     */
    void lateData(Instant now, long deadline, int[] written) {
        // read without the lock: a concurrent run can only have raised the watermark since (greatest() below), and a
        // lower start just rescans; last_hour_end is re-read under the lock in every slice
        Instant lastReceived = instant(jdbc.queryForObject(
                "select last_received_at from aggregation_state where id = 1", Timestamp.class));
        Timestamp after = lastReceived == null ? null : Timestamp.from(lastReceived.minus(OVERLAP));
        // M and the database time T of reading it: a reading not visible yet has received_at > T - 30 s
        Map<String, Object> mt = after == null
                ? jdbc.queryForMap("select max(received_at) as m, now() as t from telemetry_readings")
                : jdbc.queryForMap("select max(received_at) as m, now() as t from telemetry_readings "
                        + "where received_at > ?", after);
        Timestamp max = mt.get("m") == null ? null : Timestamp.from(instant(mt.get("m")));
        if (max == null) return;
        Instant safe = instant(mt.get("t")).minus(OVERLAP);
        Instant hourEnd = now.truncatedTo(ChronoUnit.HOURS);

        // keyset cursor (received_at, id); id Long.MAX_VALUE: strictly after `after`
        Timestamp curTs = after;
        long curId = Long.MAX_VALUE;
        int slices = 0;
        while (true) {
            if (slices > 0 && System.nanoTime() - deadline >= 0) {
                log.info("aggregation: time budget spent after {} late-data slices; continuing next pass", slices);
                return;
            }
            Timestamp fromTs = curTs;
            long fromId = curId;
            Slice sl = tx.execute(status -> lateSlice(fromTs, fromId, max, safe, hourEnd));
            slices++;
            if (sl == null) return;
            written[0] += sl.written();
            if (sl.done()) return;
            curTs = sl.lastTs();
            curId = sl.lastId();
        }
    }

    /** One late-data slice's outcome; {@code done}: the walk reached M and the watermark is M. */
    private record Slice(int written, boolean done, Timestamp lastTs, long lastId) {}

    private Slice lateSlice(Timestamp fromTs, long fromId, Timestamp max, Instant safe, Instant hourEnd) {
        Map<String, Object> state = lockState();
        Instant lastHourEnd = instant(state.get("last_hour_end"));
        String lower = fromTs == null ? "" : "(r.received_at, r.id) > (?, ?) and ";
        List<Object> args = new ArrayList<>();
        if (fromTs != null) { args.add(fromTs); args.add(fromId); }
        args.add(max);
        args.add(lateSlice);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select r.received_at, r.id from telemetry_readings r
                where %s r.received_at <= ? order by r.received_at, r.id limit ?""".formatted(lower), args.toArray());
        lateScanned.addAndGet(rows.size());
        if (rows.isEmpty()) {
            finish(instant(state.get("last_received_at")), max.toInstant(), safe);
            return new Slice(0, true, null, 0);
        }
        Map<String, Object> last = rows.get(rows.size() - 1);
        Timestamp lastTs = (Timestamp) last.get("received_at");
        long lastId = ((Number) last.get("id")).longValue();
        boolean full = rows.size() >= lateSlice;
        if (full) {
            // never split a tie group (one ingest transaction): the slice ends after every reading at lastTs
            Map<String, Object> tail = jdbc.queryForMap("""
                    select count(*) as n, max(id) as id from telemetry_readings where received_at = ? and id > ?""",
                    lastTs, lastId);
            if (tail.get("id") != null) {
                lateScanned.addAndGet(((Number) tail.get("n")).longValue());
                lastId = ((Number) tail.get("id")).longValue();
            }
        }

        int written = 0;
        if (lastHourEnd != null) {
            Instant bound = lastHourEnd.isAfter(hourEnd) ? hourEnd : lastHourEnd;
            written = aggregateAll(lateTargets(fromTs, fromId, lastTs, lastId, bound, zones()), Set.of());
        }

        if (!full) {   // reached M: every reading in (start, M] is done
            finish(instant(state.get("last_received_at")), max.toInstant(), safe);
            return new Slice(written, true, lastTs, lastId);
        }
        // all readings with received_at <= b are done (the slice ends with a whole tie group)
        Instant b = lastTs.toInstant();
        if (!b.isAfter(safe)) {
            jdbc.update("update aggregation_state set last_received_at = greatest(last_received_at, ?) where id = 1",
                    Timestamp.from(b.plus(OVERLAP)));
        }
        return new Slice(written, false, lastTs, lastId);
    }

    /**
     * The walk reached M: the watermark becomes M (the 2-minute rescan below M covers readings committing late). When
     * a slice boundary already moved it past M, it becomes min(M, T - OVERLAP) + OVERLAP instead, so the next run
     * starts at M, or at T - OVERLAP while M is that recent, rather than redoing the last slices.
     */
    private void finish(Instant current, Instant m, Instant safe) {
        Instant value = m;
        if (current != null && current.isAfter(m)) value = (m.isAfter(safe) ? safe : m).plus(OVERLAP);
        jdbc.update("update aggregation_state set last_received_at = greatest(last_received_at, ?) where id = 1",
                Timestamp.from(value));
    }

    /**
     * Closed hours and local days ending at or before {@code bound}, touched by the readings in the keyset range
     * ((fromTs, fromId), (toTs, toId)].
     */
    private List<Target> lateTargets(Timestamp fromTs, long fromId, Timestamp toTs, long toId, Instant bound,
                                     Map<UUID, ZoneId> zones) {
        if (zones.isEmpty()) return List.of();
        Set<Target> out = new LinkedHashSet<>();
        String lower = fromTs == null ? "" : "(r.received_at, r.id) > (?, ?) and ";
        String sql = """
                select distinct a.farm_id, a.target_type, a.target_id,
                       date_trunc('hour', r.ts, 'UTC') as hour_start, date_trunc('day', r.ts, f.timezone) as day_start
                from telemetry_readings r
                join device_attachments a on a.device_id = r.device_id and a.valid_during @> r.ts
                join farms f on f.id = a.farm_id
                where %s (r.received_at, r.id) <= (?, ?) and r.ts < ? and f.id = any(?)
                order by hour_start""".formatted(lower);
        UUID[] validFarmIds = zones.keySet().toArray(UUID[]::new);
        jdbc.query(con -> {
            var ps = con.prepareStatement(sql);
            int idx = 1;
            if (fromTs != null) {
                ps.setTimestamp(idx++, fromTs);
                ps.setLong(idx++, fromId);
            }
            ps.setTimestamp(idx++, toTs);
            ps.setLong(idx++, toId);
            ps.setTimestamp(idx++, Timestamp.from(bound));
            ps.setArray(idx, con.createArrayOf("uuid", validFarmIds));
            return ps;
        }, rs -> {
            Instant hour = rs.getTimestamp("hour_start").toInstant();
            if (!hour.plus(HOUR).isAfter(bound)) out.add(hourTarget(rs, hour, zones));
            UUID farm = rs.getObject("farm_id", UUID.class);
            Target day = dayTarget(rs, farm, zones.get(farm),
                    rs.getTimestamp("day_start").toInstant().atZone(zones.get(farm)).toLocalDate());
            if (!day.end().isAfter(bound)) out.add(day);
        });
        return new ArrayList<>(out);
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
    private int aggregate(Target t, double minCompleteness, Map<UUID, DeviceTypeVersion> versions,
                          boolean reattributed) {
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
        // after a back-dated move a channel may have a current feature but no attached device any more
        List<String> orphaned = reattributed ? jdbc.queryForList("""
                select channel from telemetry_features where farm_id = ? and subject_type = ? and subject_id = ?
                and period_type = ? and period_start = ? and is_current order by channel""", String.class,
                t.farmId(), t.subjectType(), t.subjectId(), t.periodType(), start) : List.of();
        if (atts.isEmpty() && orphaned.isEmpty()) return 0;

        // channel -> spec (first attached device type defining it), expected samples, contributing devices
        Map<String, ChannelSpec> specs = new LinkedHashMap<>();
        Map<String, Double> expected = new HashMap<>();
        Map<String, SortedSet<UUID>> devices = new HashMap<>();
        for (Attachment a : atts) {
            DeviceTypeVersion v = versions.computeIfAbsent(a.typeVersionId(), typeVersions::selectById);
            if (v == null || v.getChannels() == null) continue;
            for (Map<String, Object> ch : v.getChannels()) {
                String name = String.valueOf(ch.get("channel"));
                int interval = intervalS(ch, v.getSampleIntervalS());
                specs.putIfAbsent(name, spec(ch, interval));
                expected.merge(name, Math.max(0, a.overlapSeconds()) / interval, Double::sum);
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
        for (String channel : orphaned) {
            if (specs.containsKey(channel)) continue;
            ChannelSpec none = new ChannelSpec(channel, null, Set.of(), null, 1);
            FeatureValues fv = FeatureMath.compute(List.of(), none, 0, minCompleteness);   // missing, nothing expected
            if (write(row(t, channel, fv, List.of(), List.of()))) {
                written++;
                if ("day".equals(t.periodType())) enqueueConsumers(t, channel);
            }
        }
        if (written > 0 && "hour".equals(t.periodType()) && "water_unit".equals(t.subjectType())) {
            probeReadings.fromHour(t.farmId(), t.subjectId(), t.start().atOffset(ZoneOffset.UTC));
        }
        return written;
    }

    /** The channel's own {@code interval_s} (e.g. hourly battery on a 900 s probe), else the type's interval. */
    static int intervalS(Map<String, Object> ch, int typeIntervalS) {
        return ch.get("interval_s") instanceof Number n && n.intValue() > 0 ? n.intValue() : typeIntervalS;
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
                .eq(TelemetryFeature::getFarmId, row.getFarmId())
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
     * of the wrong kind (line telemetry reaches water through LineRecalcService). A module version not
     * in force on the period's date does not read the channel on that date: no job.
     */
    private void enqueueConsumers(Target t, String channel) {
        for (ModuleDescriptor m : registry.consumersOf(channel)) {
            if (!m.subjectType().equals(t.subjectType())) {
                log.debug("aggregation: {}@{} consumes {} but runs on {}, feature subject is {} {}; no job enqueued",
                        m.key(), m.version(), channel, m.subjectType(), t.subjectType(), t.subjectId());
                continue;
            }
            if (registry.isVersioned(m.key()) && configs.resolveForFarm(m.key(), t.localDate(), t.farmId()).getModuleVersion() != m.version())
                continue;
            if ("water_balance".equals(m.key()) && !waterCalculatedFrom(t.subjectId(), t.localDate())) continue;
            queue.enqueue(new JobRequest(t.farmId(), m.key(), t.subjectType(), t.subjectId(), t.localDate(),
                    t.localDate(), "late_data"));
        }
        // what hydraulics.line can judge decides what water_balance@2 still checks with its zone meter
        if ("irrigation_line".equals(t.subjectType()) && ("flow_l_min".equals(channel) || "pressure_kpa".equals(channel)))
            lineRecalc.telemetryChanged(t.farmId(), t.subjectId(), t.localDate());
        // block-level RAIN_GAUGE daily total supersedes weather_api rainfall on zones in that block
        if ("block".equals(t.subjectType()) && "gauge_rain_mm".equals(channel))
            rainGaugeLookup.applyBlockGaugeToZones(t.farmId(), t.subjectId(), t.localDate());
    }

    /**
     * A zone-day feature makes water stale only where water was, or is being, calculated; otherwise the nightly job
     * reads the feature anyway. Jobs count as well as runs: a claimed job may already have read the old features.
     */
    private boolean waterCalculatedFrom(UUID zoneId, LocalDate date) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from calculation_runs where zone_id = ? and module = 'water_balance' and calc_date >= ?)
                    or exists (select 1 from calc_jobs where module_key = 'water_balance' and subject_type = 'zone'
                               and subject_id = ? and period_date >= ? and status in ('pending', 'running'))""",
                Boolean.class, zoneId, date, zoneId, date));
    }

    private static Instant instant(Object o) {
        if (o == null) return null;
        if (o instanceof Timestamp ts) return ts.toInstant();
        if (o instanceof OffsetDateTime odt) return odt.toInstant();
        throw new IllegalStateException("unexpected timestamp type " + o.getClass());
    }
}
