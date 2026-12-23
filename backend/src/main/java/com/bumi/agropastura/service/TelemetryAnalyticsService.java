package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Action;
import com.bumi.agropastura.engine.alert.AlertLifecycle.LiveAlert;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Transition;
import com.bumi.agropastura.engine.modules.telemetry.DewPointModule;
import com.bumi.agropastura.engine.modules.telemetry.DewPointModule.DewPointConfig;
import com.bumi.agropastura.engine.modules.telemetry.DewPointModule.HourSample;
import com.bumi.agropastura.engine.modules.telemetry.SensorResidualModule;
import com.bumi.agropastura.engine.modules.telemetry.SensorResidualModule.DayPair;
import com.bumi.agropastura.engine.modules.telemetry.SensorResidualModule.ResidualConfig;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryHealthModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryHealthModule.BatteryPoint;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryHealthModule.HealthConfig;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Runs the F3 telemetry modules for one subject and farm-local day: resolve inputs -> pure module -> persist one
 * calculation_runs row + one calculation_results row (the DB trigger keeps is_latest_accepted) -> alert actions.
 *
 * <p>Alerts always live on a ZONE. telemetry.health is a device subject: its alerts go to the zone the device is
 * attached to at evaluation time (dedup {@code zoneId:code:deviceId}); an unattached device (or one attached to a
 * line/pump) gets results only. Zone modules use dedup {@code zoneId:code}. A run only ever plans over live alerts
 * that its own module raised for its own subject, and only for codes it actually evaluated, so one device's run
 * never resolves another device's alert and a skipped battery fit never resolves BATTERY_SERVICE_DUE.
 */
@Service
public class TelemetryAnalyticsService {

    public static final String HEALTH = TelemetryHealthModule.KEY;
    public static final String DEWPOINT = DewPointModule.KEY;
    public static final String RESIDUAL = SensorResidualModule.KEY;
    private static final Map<String, String> SUBJECT = Map.of(HEALTH, "device", DEWPOINT, "zone", RESIDUAL, "zone");
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    public record Outcome(UUID runId, String status, boolean replayed, UUID resultId) {}

    private final FarmMapper farms;
    private final ZoneMapper zones;
    private final DeviceMapper devices;
    private final DeviceTypeVersionMapper typeVersions;
    private final ConfigResolver configResolver;
    private final ModuleRegistry registry;
    private final CalculationRunMapper runs;
    private final CalculationResultMapper results;
    private final RunInputRefMapper refs;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier alertApplier;
    private final LockMapper locks;
    private final CalculationEngine engine;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;

    public TelemetryAnalyticsService(FarmMapper farms, ZoneMapper zones, DeviceMapper devices,
                                     DeviceTypeVersionMapper typeVersions, ConfigResolver configResolver,
                                     ModuleRegistry registry, CalculationRunMapper runs, CalculationResultMapper results,
                                     RunInputRefMapper refs, AnomalyAlertMapper alerts, AlertPlanApplier alertApplier,
                                     LockMapper locks, CalculationEngine engine, JdbcTemplate jdbc, ObjectMapper json,
                                     Clock clock, PlatformTransactionManager txm) {
        this.farms = farms;
        this.zones = zones;
        this.devices = devices;
        this.typeVersions = typeVersions;
        this.configResolver = configResolver;
        this.registry = registry;
        this.runs = runs;
        this.results = results;
        this.refs = refs;
        this.alerts = alerts;
        this.alertApplier = alertApplier;
        this.locks = locks;
        this.engine = engine;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.tx = new TransactionTemplate(txm);
    }

    public static boolean handles(String moduleKey) {
        return SUBJECT.containsKey(moduleKey);
    }

    public static String subjectTypeOf(String moduleKey) {
        String s = SUBJECT.get(moduleKey);
        if (s == null) throw new IllegalArgumentException("not a telemetry module: " + moduleKey);
        return s;
    }

    /** Idempotent: the same (farm, key) returns the original run and creates nothing new. */
    public Outcome run(String moduleKey, UUID farmId, UUID subjectId, LocalDate date, String idempotencyKey,
                       UUID requestedBy) {
        try {
            return tx.execute(s -> doRun(moduleKey, farmId, subjectId, date, idempotencyKey, requestedBy));
        } catch (DuplicateKeyException race) {
            CalculationRun existing = findByKey(farmId, idempotencyKey);
            if (existing == null) throw race;
            return replay(existing);
        }
    }

    // ------------------------------------------------------------------ run

    private Outcome doRun(String key, UUID farmId, UUID subjectId, LocalDate date, String idemKey, UUID requestedBy) {
        String subjectType = subjectTypeOf(key);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new IllegalStateException("farm " + farmId + " not found");
        Device device = null;
        Zone zone = null;
        if ("device".equals(subjectType)) {
            device = devices.selectById(subjectId);
            if (device == null || !farmId.equals(device.getFarmId()))
                throw new IllegalStateException("device " + subjectId + " is not on farm " + farmId);
        } else {
            zone = zones.selectById(subjectId);
            if (zone == null || !farmId.equals(zone.getFarmId()))
                throw new IllegalStateException("zone " + subjectId + " is not on farm " + farmId);
        }

        // zone subjects share the water_balance lock key, so residual never reads a half-written water day
        locks.lock(subjectId.toString());

        CalculationRun existing = findByKey(farmId, idemKey);
        if (existing != null) {
            if (!key.equals(existing.getModule()) || !subjectId.equals(existing.getSubjectId())
                    || !date.equals(existing.getCalcDate())) {
                throw new IllegalArgumentException("idempotency key already used for a different module/subject/date");
            }
            return replay(existing);
        }

        CalcConfigVersion cfg = configResolver.resolve(key, date);
        if (registry.find(key, cfg.getModuleVersion()).isEmpty()) {
            throw new IllegalStateException("unregistered module version: " + key + "@" + cfg.getModuleVersion());
        }

        ZoneId tz = ZoneId.of(farm.getTimezone());
        Instant dayStart = date.atStartOfDay(tz).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(tz).toInstant();
        Instant now = clock.instant();
        if (!dayStart.isBefore(now)) throw new IllegalArgumentException(key + ": " + date + " has not started yet");
        Instant evalAt = now.isBefore(dayEnd) ? now : dayEnd;

        Map<String, Object> provenance = new LinkedHashMap<>();
        TelemetryModule module;
        UUID alertZone;
        switch (key) {
            case HEALTH -> {
                module = healthModule(device, cfg, evalAt, provenance);
                alertZone = attachedZone(device.getId(), evalAt);
                provenance.put("attachedZoneId", alertZone == null ? null : alertZone.toString());
            }
            case DEWPOINT -> {
                module = dewPointModule(zone, cfg, dayStart, dayEnd, evalAt, provenance);
                alertZone = zone.getId();
            }
            case RESIDUAL -> {
                if (!hasSoilMoisture(zone, date, tz, ResidualConfig.from(cfg.getConfig()).windowDays())) {
                    // every water_balance change queues residual for its zone; without a probe there is nothing
                    // to compare, so no run is recorded (a 'skipped' outcome, the job still completes)
                    return new Outcome(null, "skipped", false, null);
                }
                module = residualModule(zone, cfg, date, tz, provenance);
                alertZone = zone.getId();
            }
            default -> throw new IllegalArgumentException(key);
        }

        CalculationContext ctx = engine.run(module, module.newContext());
        TelemetryResult res = module.resultOf(ctx);

        CalculationRun run = new CalculationRun();
        run.setFarmId(farmId);
        run.setZoneId(zone == null ? null : zone.getId());
        run.setSubjectType(subjectType);
        run.setSubjectId(subjectId);
        run.setCalcDate(date);
        run.setModule(key);
        run.setModuleVersion(cfg.getModuleVersion());
        run.setCalcConfigVersionId(cfg.getId());
        run.setIdempotencyKey(idemKey);
        run.setSupersedesRunId(chainHead(key, subjectType, subjectId, date));
        run.setRequestedBy(requestedBy);
        run.setStatus(res.accepted() ? "completed" : "incomplete");
        runs.insert(run);

        RunInputRef ref = new RunInputRef();
        ref.setRunId(run.getId());
        ref.setRefType("calc_config_version");
        ref.setRefId(cfg.getId());
        ref.setDetail(Map.of("version", cfg.getVersion(), "moduleVersion", cfg.getModuleVersion()));
        refs.insert(ref);

        Map<String, Object> outputs = new LinkedHashMap<>(res.outputs());
        outputs.put("provenance", provenance);
        CalculationResult row = new CalculationResult();
        row.setRunId(run.getId());
        row.setFarmId(farmId);
        row.setModuleKey(key);
        row.setSubjectType(subjectType);
        row.setSubjectId(subjectId);
        row.setPeriodStart(dayStart.atOffset(ZoneOffset.UTC));
        row.setPeriodEnd(dayEnd.atOffset(ZoneOffset.UTC));
        row.setAcceptanceStatus(res.acceptance());
        row.setOutputs(outputs);
        Map<String, Object> flags = new LinkedHashMap<>(res.flags());
        flags.put("evaluatedCodes", List.copyOf(res.evaluatedCodes()));
        boolean periodClosed = !evalAt.isBefore(dayEnd);
        flags.put("periodClosed", periodClosed);
        row.setFlags(flags);
        row.setCompleteness(res.completeness());
        row.setCalculationTraceJson(ctx.traceV2().stream().map(t -> json.convertValue(t, MAP)).toList());
        results.insert(row); // DB trigger decides is_latest_accepted

        applyAlerts(key, farmId, subjectId, device, alertZone, date, dayStart, periodClosed, run.getId(), ctx.alerts(),
                res);
        return new Outcome(run.getId(), run.getStatus(), false, row.getId());
    }

    // ------------------------------------------------------------------ inputs

    private TelemetryModule healthModule(Device device, CalcConfigVersion cfg, Instant evalAt,
                                         Map<String, Object> provenance) {
        HealthConfig hc = HealthConfig.from(cfg.getConfig());
        int windowDays = HealthConfig.windowDays(cfg.getConfig());
        DeviceTypeVersion v = typeVersions.selectById(device.getDeviceTypeVersionId());
        if (v == null) throw new IllegalStateException("device type version " + device.getDeviceTypeVersionId() + " not found");
        Double vMin = v.getBattery() != null && v.getBattery().get("v_min") instanceof Number n ? n.doubleValue() : null;

        // last time anything arrived from the device (a 'missing'-quality reading still proves it is alive)
        Timestamp lastTs = jdbc.queryForObject("""
                select max(received_at) from telemetry_readings where device_id = ? and received_at <= ?""",
                Timestamp.class, device.getId(), Timestamp.from(evalAt));
        Instant last = lastTs == null ? null : lastTs.toInstant();

        // hourly battery_v per device (device-level features do not exist: features are per attachment subject)
        Instant from = evalAt.minus(Duration.ofDays(windowDays));
        List<BatteryPoint> pts = jdbc.query("""
                select date_trunc('hour', ts, 'UTC') as h, avg(value) as v from telemetry_readings
                where device_id = ? and channel = 'battery_v' and quality = 'measured'
                  and ts >= ? and ts < ? and received_at <= ?
                group by 1 order by 1""",
                (rs, i) -> new BatteryPoint(rs.getTimestamp("h").toInstant(), rs.getDouble("v")),
                device.getId(), Timestamp.from(from), Timestamp.from(evalAt), Timestamp.from(evalAt));

        provenance.put("deviceTypeVersionId", v.getId().toString());
        provenance.put("batteryWindow", Map.of("from", from.toString(), "to", evalAt.toString()));
        return new TelemetryHealthModule(new TelemetryHealthModule.HealthInput(evalAt, last, v.getStaleAfterMin(),
                pts, vMin, hc));
    }

    private TelemetryModule dewPointModule(Zone zone, CalcConfigVersion cfg, Instant dayStart, Instant dayEnd,
                                           Instant evalAt, Map<String, Object> provenance) {
        DewPointConfig dc = DewPointConfig.from(cfg.getConfig());
        Map<Instant, double[]> temp = new HashMap<>();   // hour -> {mean, min}
        Map<Instant, Double> rh = new HashMap<>();
        List<Long> featureIds = new ArrayList<>();
        jdbc.query("""
                select id, channel, period_start, mean_value, min_value from telemetry_features
                where farm_id = ? and subject_type = 'zone' and subject_id = ? and channel in ('temp_c', 'rh_pct')
                  and period_type = 'hour' and is_current and quality = 'measured'
                  and period_start >= ? and period_start < ? and period_end <= ?""", rs -> {
            Instant h = rs.getTimestamp("period_start").toInstant();
            BigDecimal mean = rs.getBigDecimal("mean_value");
            BigDecimal min = rs.getBigDecimal("min_value");
            featureIds.add(rs.getLong("id"));
            if ("temp_c".equals(rs.getString("channel"))) {
                if (mean != null && min != null) temp.put(h, new double[] {mean.doubleValue(), min.doubleValue()});
            } else if (mean != null) {
                rh.put(h, mean.doubleValue());
            }
        }, zone.getFarmId(), zone.getId(), Timestamp.from(dayStart), Timestamp.from(dayEnd), Timestamp.from(evalAt));

        // every closed UTC hour of the local day is listed; an hour without features is skipped and counted.
        // Assumes a whole-hour UTC offset (true for WIB/WITA/WIT): hourly features are UTC-hour aligned, so with a
        // :30/:45 offset the first partial hour is dropped and the last one straddles local midnight.
        List<HourSample> hours = new ArrayList<>();
        Instant h = dayStart.truncatedTo(ChronoUnit.HOURS);
        if (h.isBefore(dayStart)) h = h.plus(Duration.ofHours(1));
        for (; h.isBefore(dayEnd) && !h.plus(Duration.ofHours(1)).isAfter(evalAt); h = h.plus(Duration.ofHours(1))) {
            double[] t = temp.get(h);
            hours.add(new HourSample(h, t == null ? null : t[0], rh.get(h), t == null ? null : t[1]));
        }
        Collections.sort(featureIds);
        provenance.put("featureIds", featureIds);
        provenance.put("closedHoursUntil", evalAt.toString());
        return new DewPointModule(new DewPointModule.DewPointInput(hours, dc));
    }

    private TelemetryModule residualModule(Zone zone, CalcConfigVersion cfg, LocalDate date, ZoneId tz,
                                           Map<String, Object> provenance) {
        ResidualConfig rc = ResidualConfig.from(cfg.getConfig());
        LocalDate first = date.minusDays(rc.windowDays() - 1L);
        Map<LocalDate, Double> measured = new HashMap<>();
        List<Long> featureIds = new ArrayList<>();
        jdbc.query("""
                select id, period_start, mean_value from telemetry_features
                where farm_id = ? and subject_type = 'zone' and subject_id = ? and channel = 'soil_moisture_mm'
                  and period_type = 'day' and is_current and quality = 'measured' and mean_value is not null
                  and period_start >= ? and period_start < ?""", rs -> {
            LocalDate d = rs.getTimestamp("period_start").toInstant().atZone(tz).toLocalDate();
            measured.put(d, rs.getBigDecimal("mean_value").doubleValue());
            featureIds.add(rs.getLong("id"));
        }, zone.getFarmId(), zone.getId(), Timestamp.from(first.atStartOfDay(tz).toInstant()),
                Timestamp.from(date.plusDays(1).atStartOfDay(tz).toInstant()));

        Map<LocalDate, Double> predicted = new HashMap<>();
        List<String> snapshotIds = new ArrayList<>();
        jdbc.query("""
                select id, snapshot_date, closing_mm from water_balance_snapshots
                where zone_id = ? and is_latest_accepted and closing_mm is not null
                  and snapshot_date between ? and ?""", rs -> {
            predicted.put(rs.getDate("snapshot_date").toLocalDate(), rs.getBigDecimal("closing_mm").doubleValue());
            snapshotIds.add(rs.getObject("id", UUID.class).toString());
        }, zone.getId(), java.sql.Date.valueOf(first), java.sql.Date.valueOf(date));

        List<DayPair> days = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(date); d = d.plusDays(1)) {
            days.add(new DayPair(d, measured.get(d), predicted.get(d)));
        }
        Collections.sort(featureIds);
        Collections.sort(snapshotIds);
        provenance.put("featureIds", featureIds);
        provenance.put("waterSnapshotIds", snapshotIds);
        return new SensorResidualModule(new SensorResidualModule.ResidualInput(days, rc));
    }

    /** The zone the device is attached to at {@code at}; null when unattached or attached to a non-zone target. */
    private UUID attachedZone(UUID deviceId, Instant at) {
        List<UUID> z = jdbc.queryForList("""
                select target_id from device_attachments
                where device_id = ? and target_type = 'zone' and valid_during @> ?::timestamptz""",
                UUID.class, deviceId, Timestamp.from(at));
        return z.isEmpty() ? null : z.get(0);
    }

    // ------------------------------------------------------------------ alerts

    /**
     * Date rules (a run for day D):
     * <ul>
     *   <li>a live alert last seen on a day after D belongs to a newer day: D's run neither updates, resolves,
     *       re-opens nor duplicates it;</li>
     *   <li>when a newer, fully closed day already has the latest accepted result that evaluated a code, D's run
     *       does not raise or touch that code at all (the newer day decides the current state);</li>
     *   <li>auto-resolve needs an accepted run, and for dewpoint additionally a closed day: a partial "today" run
     *       (possibly one hour) cannot prove that a night-time condensation risk has cleared.</li>
     * </ul>
     */
    private void applyAlerts(String key, UUID farmId, UUID subjectId, Device device, UUID alertZone, LocalDate date,
                             Instant periodStart, boolean periodClosed, UUID runId, List<AlertDraft> fired,
                             TelemetryResult res) {
        Set<String> decidedByNewerDay = newerClosedEvaluatedCodes(key, subjectId, periodStart);
        boolean mayResolve = res.accepted() && (periodClosed || !DEWPOINT.equals(key));
        List<AnomalyAlert> own = ownLiveAlerts(key, farmId, subjectId);
        Set<String> blocked = new HashSet<>(decidedByNewerDay);
        List<LiveAlert> here = new ArrayList<>();
        List<Action> actions = new ArrayList<>();
        for (AnomalyAlert a : own) {
            if (a.getLastSeenDate().isAfter(date) || decidedByNewerDay.contains(a.getCode())) {
                blocked.add(a.getCode());      // a newer day owns it: leave it exactly as it is
                continue;
            }
            if (alertZone != null && alertZone.equals(a.getZoneId())) {
                // only codes this run decided may be updated or auto-resolved
                if (res.evaluatedCodes().contains(a.getCode()))
                    here.add(new LiveAlert(a.getId(), a.getCode(), a.getSeverity(), a.getStatus()));
            } else if (res.accepted()) {
                // a device moved away (or was detached): its alert on the old zone no longer describes that zone
                actions.add(new Transition(a.getId(), a.getStatus(), AlertLifecycle.RESOLVED, "system",
                        "device no longer attached to this zone"));
            }
        }
        if (alertZone != null) {
            List<AlertDraft> drafts = fired.stream().filter(d -> !blocked.contains(d.code()))
                    .map(d -> device == null ? d : withDevice(d, device)).toList();
            actions.addAll(0, AlertLifecycle.plan(here, drafts, mayResolve));
            String suffix = device == null ? "" : ":" + device.getId();
            alertApplier.apply(farmId, alertZone, date, runId, actions, code -> alertZone + ":" + code + suffix);
        } else {
            alertApplier.apply(farmId, null, date, runId, actions, code -> {
                throw new IllegalStateException("no zone to raise " + code + " on");
            });
        }
    }

    /** Codes evaluated by the latest accepted result of a later, fully closed day of this module and subject. */
    private Set<String> newerClosedEvaluatedCodes(String key, UUID subjectId, Instant periodStart) {
        return new HashSet<>(jdbc.queryForList("""
                select distinct c.code from calculation_results r
                cross join lateral jsonb_array_elements_text(coalesce(r.flags->'evaluatedCodes', '[]'::jsonb)) c(code)
                where r.module_key = ? and r.subject_type = ? and r.subject_id = ? and r.is_latest_accepted
                  and r.period_start > ? and coalesce((r.flags->>'periodClosed')::boolean, false)""", String.class,
                key, subjectTypeOf(key), subjectId, Timestamp.from(periodStart)));
    }

    /** A soil_moisture_mm channel attached to the zone, or soil features, anywhere in the residual window. */
    private boolean hasSoilMoisture(Zone zone, LocalDate date, ZoneId tz, int windowDays) {
        Timestamp from = Timestamp.from(date.minusDays(windowDays - 1L).atStartOfDay(tz).toInstant());
        Timestamp to = Timestamp.from(date.plusDays(1).atStartOfDay(tz).toInstant());
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from device_attachments a
                               join devices d on d.id = a.device_id
                               join device_type_versions v on v.id = d.device_type_version_id
                               cross join lateral jsonb_array_elements(v.channels) ch
                               where a.target_type = 'zone' and a.target_id = ? and a.valid_during && tstzrange(?, ?)
                                 and ch->>'channel' = 'soil_moisture_mm')
                    or exists (select 1 from telemetry_features f
                               where f.subject_type = 'zone' and f.subject_id = ? and f.channel = 'soil_moisture_mm'
                                 and f.period_start >= ? and f.period_start < ?)""", Boolean.class,
                zone.getId(), from, to, zone.getId(), from, to));
    }

    private static AlertDraft withDevice(AlertDraft d, Device device) {
        Map<String, Object> details = new LinkedHashMap<>(d.details() == null ? Map.of() : d.details());
        details.put("deviceId", device.getId().toString());
        details.put("deviceSerial", device.getSerial());
        details.put("deviceName", device.getName());
        return new AlertDraft(d.code(), d.severity(), device.getName() + ": " + d.message(), details);
    }

    /**
     * Live alerts raised by runs of this module for this subject: a device's own alerts (dedup suffix
     * {@code :deviceId}) for health, the zone's for zone modules. Other modules' and system alerts are never touched.
     */
    private List<AnomalyAlert> ownLiveAlerts(String key, UUID farmId, UUID subjectId) {
        boolean device = "device".equals(subjectTypeOf(key));
        List<UUID> ids = jdbc.queryForList("""
                select a.id from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                where a.farm_id = ? and a.status in ('OPEN', 'ACKNOWLEDGED') and r.module = ?
                  and r.subject_id = ? and (? or a.zone_id = ?)
                  and (not ? or a.dedup_key like ('%:' || ?::text))
                order by a.created_at, a.id""", UUID.class,
                farmId, key, subjectId, device, subjectId, device, subjectId.toString());
        return ids.isEmpty() ? List.of() : alerts.selectBatchIds(ids).stream()
                .sorted(Comparator.comparing(a -> ids.indexOf(a.getId()))).toList();
    }

    // ------------------------------------------------------------------ helpers

    /** The run of this module/subject/date that nothing supersedes yet (rows of one transaction share now()). */
    private UUID chainHead(String key, String subjectType, UUID subjectId, LocalDate date) {
        List<UUID> head = jdbc.queryForList("""
                select r.id from calculation_runs r
                where r.module = ? and r.subject_type = ? and r.subject_id = ? and r.calc_date = ?
                  and not exists (select 1 from calculation_runs s where s.supersedes_run_id = r.id)
                order by r.finished_at desc, r.started_at desc limit 1""", UUID.class,
                key, subjectType, subjectId, java.sql.Date.valueOf(date));
        return head.isEmpty() ? null : head.get(0);
    }

    private CalculationRun findByKey(UUID farmId, String key) {
        return runs.selectOne(new LambdaQueryWrapper<CalculationRun>()
                .eq(CalculationRun::getFarmId, farmId).eq(CalculationRun::getIdempotencyKey, key));
    }

    private Outcome replay(CalculationRun r) {
        CalculationResult res = results.selectOne(new LambdaQueryWrapper<CalculationResult>()
                .eq(CalculationResult::getRunId, r.getId()));
        return new Outcome(r.getId(), r.getStatus(), true, res == null ? null : res.getId());
    }
}
