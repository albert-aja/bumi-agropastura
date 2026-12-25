package com.bumi.agropastura.service;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationEngine;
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
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.bumi.agropastura.service.ModuleRunRecorder.AlertScope;
import com.bumi.agropastura.service.ModuleRunRecorder.Day;
import com.bumi.agropastura.service.ModuleRunRecorder.Prepared;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Resolves the inputs of the F3 telemetry modules for one subject and farm-local day; {@link ModuleRunRecorder} runs the
 * module, stores the result and applies the alerts.
 *
 * <p>Alerts always live on a ZONE. telemetry.health is a device subject: its alerts go to the zone the device is
 * attached to at evaluation time (dedup {@code zoneId:code:deviceId}); an unattached device (or one attached to a
 * line/pump) gets results only. Zone modules use dedup {@code zoneId:code}. A run only ever plans over live alerts
 * that its own module raised for its own subject, and only for codes it actually evaluated, so one device's run
 * never resolves another device's alert and a skipped battery fit never resolves BATTERY_SERVICE_DUE.
 */
@Service
public class TelemetryAnalyticsService implements ModuleRunner {

    public static final String HEALTH = TelemetryHealthModule.KEY;
    public static final String DEWPOINT = DewPointModule.KEY;
    public static final String RESIDUAL = SensorResidualModule.KEY;
    private static final Map<String, String> SUBJECT = Map.of(HEALTH, "device", DEWPOINT, "zone", RESIDUAL, "zone");

    private final ZoneMapper zones;
    private final DeviceMapper devices;
    private final DeviceTypeVersionMapper typeVersions;
    private final JdbcTemplate jdbc;
    private final ModuleRunRecorder recorder;

    public TelemetryAnalyticsService(FarmMapper farms, ZoneMapper zones, DeviceMapper devices,
                                     DeviceTypeVersionMapper typeVersions, ConfigResolver configResolver,
                                     ModuleRegistry registry, CalculationRunMapper runs, CalculationResultMapper results,
                                     RunInputRefMapper refs, AnomalyAlertMapper alerts, AlertPlanApplier alertApplier,
                                     LockMapper locks, CalculationEngine engine, JdbcTemplate jdbc, ObjectMapper json,
                                     Clock clock, PlatformTransactionManager txm) {
        this.zones = zones;
        this.devices = devices;
        this.typeVersions = typeVersions;
        this.jdbc = jdbc;
        // built here, not injected, so that it uses this service's clock (tests fix it)
        this.recorder = new ModuleRunRecorder(farms, configResolver, registry, runs, results, refs, alerts, alertApplier,
                locks, engine, jdbc, json, clock, txm);
    }

    @Override
    public String subjectType(String moduleKey) {
        return SUBJECT.get(moduleKey);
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
    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID subjectId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        String subjectType = subjectTypeOf(key);
        // the 15-minute jobs re-run a day whose result rarely changes; an asked-for run is always stored
        boolean skipUnchanged = requestedBy == null && idempotencyKey.startsWith("job:") && !RESIDUAL.equals(key);
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, subjectType, subjectId, date, idempotencyKey,
                requestedBy, false), day -> prepare(key, farmId, subjectId, day), skipUnchanged);
    }

    private Prepared prepare(String key, UUID farmId, UUID subjectId, Day day) {
        CalcConfigVersion cfg = day.config();
        if (HEALTH.equals(key)) {
            Device device = devices.selectById(subjectId);
            if (device == null || !farmId.equals(device.getFarmId()))
                throw new IllegalStateException("device " + subjectId + " is not on farm " + farmId);
            TelemetryModule module = healthModule(device, cfg, day.evalAt(), day.provenance());
            UUID zone = attachedZone(device.getId(), day.evalAt());
            day.provenance().put("attachedZoneId", zone == null ? null : zone.toString());
            return new Prepared(module, new AlertScope(zone, zone != null, false, false, Set.of(), d -> withDevice(d, device),
                    code -> zone + ":" + code + ":" + device.getId()), null);
        }
        Zone zone = zones.selectById(subjectId);
        if (zone == null || !farmId.equals(zone.getFarmId()))
            throw new IllegalStateException("zone " + subjectId + " is not on farm " + farmId);
        if (DEWPOINT.equals(key)) {
            return new Prepared(dewPointModule(zone, cfg, day.start(), day.end(), day.evalAt(), day.provenance()),
                    AlertScope.zone(zone.getId(), true), null);
        }
        // every water_balance change queues residual for its zone; without a probe there is nothing to compare, so no
        // run is recorded (a 'skipped' outcome, the job still completes)
        if (!hasSoilMoisture(zone, day.date(), day.tz(), ResidualConfig.from(cfg.getConfig()).windowDays())) return null;
        return new Prepared(residualModule(zone, cfg, day.date(), day.tz(), day.provenance()),
                AlertScope.zone(zone.getId(), false), null);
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
}
