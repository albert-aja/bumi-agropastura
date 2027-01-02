package com.bumi.agropastura.sandbox;

import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.iot.PaddockAlarmService;
import com.bumi.agropastura.iot.agg.AggregationService;
import com.bumi.agropastura.iot.ingest.IngestReading;
import com.bumi.agropastura.iot.ingest.IngestResult;
import com.bumi.agropastura.iot.ingest.IngestService;
import com.bumi.agropastura.iot.ingest.PositionFix;
import com.bumi.agropastura.iot.ingest.PositionIngestService;
import com.bumi.agropastura.mapper.DeviceMapper;
import com.bumi.agropastura.platform.jobs.JobWorker;
import com.bumi.agropastura.sandbox.SandboxDtos.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Dev-only sandbox service for interactive IoT telemetry/position injection and synchronous evaluation.
 * Never commands actuators; delegates to the real IngestService and PositionIngestService with source='simulated'.
 */
@Service
@ConditionalOnProperty(name = "bumi.sandbox.enabled", havingValue = "true")
@RequiredArgsConstructor
public class SandboxService {

    private static final int MAX_REPEAT = 500;
    private static final int MAX_JOB_DRAIN_PASSES = 15;
    private static final long JOB_DRAIN_TIMEOUT_NS = 5_000_000_000L;

    private static final List<Map.Entry<String, String>> DOMAIN_ORDER = List.of(
            Map.entry("weather", "Weather & Climate"),
            Map.entry("soil_hydraulics", "Soil & Hydraulics"),
            Map.entry("livestock", "Livestock & Barn"),
            Map.entry("aquaculture", "Aquaculture"),
            Map.entry("cold_chain", "Cold Chain & Storage"),
            Map.entry("gps", "GPS & Geofencing"),
            Map.entry("energy", "Energy, Fuel & Biogas")
    );

    private static final Map<String, String> TYPE_TO_DOMAIN = Map.ofEntries(
            Map.entry("WEATHER_STATION", "weather"),
            Map.entry("RAIN_GAUGE", "weather"),
            Map.entry("WIND_SENSOR", "weather"),
            Map.entry("SUNLIGHT_SENSOR", "weather"),
            Map.entry("SOIL_PROBE", "soil_hydraulics"),
            Map.entry("FLOW_METER", "soil_hydraulics"),
            Map.entry("WATER_METER", "soil_hydraulics"),
            Map.entry("PUMP_MONITOR", "soil_hydraulics"),
            Map.entry("TANK_LEVEL", "soil_hydraulics"),
            Map.entry("PEN_CLIMATE", "livestock"),
            Map.entry("ANIMAL_SCALE", "livestock"),
            Map.entry("EGG_COUNTER", "livestock"),
            Map.entry("WATER_QUALITY", "aquaculture"),
            Map.entry("COLD_ROOM_SENSOR", "cold_chain"),
            Map.entry("SILO_SENSOR", "cold_chain"),
            Map.entry("ANIMAL_COLLAR", "gps"),
            Map.entry("TRACTOR_TRACKER", "gps"),
            Map.entry("FUEL_TANK", "energy"),
            Map.entry("BIOGAS_METER", "energy")
    );

    private final JdbcTemplate jdbc;
    private final DeviceMapper devices;
    private final IngestService ingestService;
    private final PositionIngestService positionIngestService;
    private final AggregationService aggregationService;
    private final PaddockAlarmService paddockAlarmService;
    private final JobWorker jobWorker;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CatalogResponse catalog(UUID farmId) {
        Map<String, Object> farm = jdbc.query(
                "select id, name, timezone from farms where id = ?",
                rs -> rs.next() ? Map.of(
                        "name", rs.getString("name"),
                        "timezone", rs.getString("timezone")
                ) : null,
                farmId);
        if (farm == null) throw new AccessDeniedException("access denied");

        List<SandboxDeviceDto> allDevices = loadDevices(farmId);
        Map<String, List<SandboxDeviceDto>> grouped = new LinkedHashMap<>();
        for (var entry : DOMAIN_ORDER) {
            grouped.put(entry.getKey(), new ArrayList<>());
        }
        for (SandboxDeviceDto d : allDevices) {
            String domain = TYPE_TO_DOMAIN.getOrDefault(d.deviceTypeCode(), "weather");
            grouped.computeIfAbsent(domain, k -> new ArrayList<>()).add(d);
        }

        List<DomainGroup> domainGroups = DOMAIN_ORDER.stream()
                .map(e -> new DomainGroup(e.getKey(), e.getValue(), List.copyOf(grouped.get(e.getKey()))))
                .toList();

        return new CatalogResponse(
                farmId,
                String.valueOf(farm.get("name")),
                String.valueOf(farm.get("timezone")),
                domainGroups,
                loadPaddocks(farmId),
                builtInPresets()
        );
    }

    public InjectResponse injectTelemetry(UUID farmId, InjectTelemetryRequest req) {
        if (req == null || req.deviceId() == null) {
            throw new IllegalArgumentException("deviceId is required");
        }
        if (req.channels() == null || req.channels().isEmpty()) {
            throw new IllegalArgumentException("channels map must not be empty");
        }
        Device device = requireFarmDevice(farmId, req.deviceId());
        Instant now = clock.instant();
        OffsetDateTime baseTs = req.timestamp() != null ? req.timestamp() : OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        int repeat = req.repeatCount() == null ? 1 : req.repeatCount();
        if (repeat < 1 || repeat > MAX_REPEAT) {
            throw new IllegalArgumentException("repeatCount must be between 1 and " + MAX_REPEAT);
        }
        int stepMin = req.timeStepMinutes() == null ? (repeat > 1 ? 60 : 0) : req.timeStepMinutes();
        if (stepMin < 0) {
            throw new IllegalArgumentException("timeStepMinutes must be >= 0");
        }

        Map<String, String> canonicalUnits = loadChannelUnits(device.getDeviceTypeVersionId());
        List<IngestReading> readings = new ArrayList<>(repeat * req.channels().size());
        for (int i = 0; i < repeat; i++) {
            OffsetDateTime ts = stepMin == 0
                    ? baseTs
                    : baseTs.minusMinutes((long) (repeat - 1 - i) * stepMin);
            for (Map.Entry<String, BigDecimal> entry : req.channels().entrySet()) {
                String ch = entry.getKey();
                String unit = req.units() != null && req.units().containsKey(ch)
                        ? req.units().get(ch)
                        : canonicalUnits.get(ch);
                readings.add(new IngestReading(device.getSerial(), ch, ts, entry.getValue(), unit, req.seq()));
            }
        }

        IngestResult result = ingestService.ingestWithSource(device, readings, now, "simulated");
        List<String> notes = new ArrayList<>();
        notes.add("Tagged source='simulated' via IngestService");
        if (repeat > 1) {
            notes.add("Sent " + repeat + " time steps (" + stepMin + " min apart)");
        }
        ImpactSummary impact = req.evaluateNow() ? evaluate(farmId) : null;
        return new InjectResponse(result, readings.size(), notes, impact);
    }

    public InjectResponse injectPosition(UUID farmId, InjectPositionRequest req) {
        if (req == null || req.deviceId() == null) {
            throw new IllegalArgumentException("deviceId is required");
        }
        Device device = requireFarmDevice(farmId, req.deviceId());
        Instant now = clock.instant();
        List<String> notes = new ArrayList<>();
        IngestResult result;
        int sent;

        if ("paddock_escape".equals(req.preset())) {
            double[] inside = findInsidePoint(farmId, device.getId());
            double inLat = inside[0];
            double inLon = inside[1];
            double outLat = inLat + 0.005; // ~550 m north of paddock centroid (> 5 m margin)
            double outLon = inLon;

            OffsetDateTime base = req.timestamp() != null ? req.timestamp() : OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
            int totalAccepted = 0, totalDup = 0;
            List<IngestResult.Rejection> allRejected = new ArrayList<>();

            // Phase 1: arm inside (3 fixes, 5s apart so all are after fresh lvs_grazing.created_at)
            List<PositionFix> armFixes = List.of(
                    new PositionFix(device.getSerial(), base.minusSeconds(45), inLat, inLon, 4.0),
                    new PositionFix(device.getSerial(), base.minusSeconds(40), inLat, inLon, 4.0),
                    new PositionFix(device.getSerial(), base.minusSeconds(35), inLat, inLon, 4.0)
            );
            IngestResult r1 = positionIngestService.ingestWithSource(device, armFixes, now, "simulated");
            totalAccepted += r1.accepted();
            totalDup += r1.duplicates();
            allRejected.addAll(r1.rejected());
            paddockAlarmService.evaluate(device, base.minusSeconds(35).toInstant());

            // Phase 2: exit > 5m (3 fixes) -> opens PADDOCK_EXIT
            List<PositionFix> exitFixes = List.of(
                    new PositionFix(device.getSerial(), base.minusSeconds(30), outLat, outLon, 4.0),
                    new PositionFix(device.getSerial(), base.minusSeconds(25), outLat, outLon, 4.0),
                    new PositionFix(device.getSerial(), base.minusSeconds(20), outLat, outLon, 4.0)
            );
            IngestResult r2 = positionIngestService.ingestWithSource(device, exitFixes, now, "simulated");
            totalAccepted += r2.accepted();
            totalDup += r2.duplicates();
            allRejected.addAll(r2.rejected());
            paddockAlarmService.evaluate(device, base.minusSeconds(20).toInstant());

            // Phase 3: return inside (3 fixes) -> auto-resolves PADDOCK_EXIT
            List<PositionFix> returnFixes = List.of(
                    new PositionFix(device.getSerial(), base.minusSeconds(15), inLat, inLon, 4.0),
                    new PositionFix(device.getSerial(), base.minusSeconds(10), inLat, inLon, 4.0),
                    new PositionFix(device.getSerial(), base.minusSeconds(5), inLat, inLon, 4.0)
            );
            IngestResult r3 = positionIngestService.ingestWithSource(device, returnFixes, now, "simulated");
            totalAccepted += r3.accepted();
            totalDup += r3.duplicates();
            allRejected.addAll(r3.rejected());
            paddockAlarmService.evaluate(device, base.minusSeconds(5).toInstant());

            result = new IngestResult(totalAccepted, totalDup, allRejected);
            sent = 9;
            notes.add("Executed paddock_escape sequence: 3 inside (arm) -> 3 outside (open PADDOCK_EXIT) -> 3 inside (auto-resolve)");
        } else {
            if (req.lat() == null || req.lon() == null) {
                throw new IllegalArgumentException("lat and lon are required when preset is not paddock_escape");
            }
            OffsetDateTime ts = req.timestamp() != null ? req.timestamp() : OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
            PositionFix fix = new PositionFix(device.getSerial(), ts, req.lat(), req.lon(), req.accuracyM());
            result = positionIngestService.ingestWithSource(device, List.of(fix), now, "simulated");
            sent = 1;
            notes.add("Tagged source='simulated' via PositionIngestService");
            if (result.accepted() > 0) {
                paddockAlarmService.evaluate(device, ts.toInstant());
            }
        }

        ImpactSummary impact = req.evaluateNow() ? evaluate(farmId) : null;
        return new InjectResponse(result, sent, notes, impact);
    }

    public ImpactSummary evaluate(UUID farmId) {
        Instant now = clock.instant();
        // Bound aggregation to 3 s so recentFirst(now) aggregates the last 72 h without blocking on months of empty backfill
        int aggregated = aggregationService.runOnce(now, java.time.Duration.ofSeconds(3));

        List<Device> collars = jdbc.query(
                """
                select d.* from devices d
                join device_type_versions v on v.id = d.device_type_version_id
                join device_types t on t.id = v.device_type_id
                where d.farm_id = ? and d.status = 'active' and t.code = 'ANIMAL_COLLAR'
                """,
                (rs, i) -> {
                    Device d = new Device();
                    d.setId(rs.getObject("id", UUID.class));
                    d.setFarmId(rs.getObject("farm_id", UUID.class));
                    d.setDeviceTypeVersionId(rs.getObject("device_type_version_id", UUID.class));
                    d.setSerial(rs.getString("serial"));
                    d.setName(rs.getString("name"));
                    d.setStatus(rs.getString("status"));
                    d.setIsSimulated(rs.getBoolean("is_simulated"));
                    return d;
                },
                farmId);
        for (Device collar : collars) {
            paddockAlarmService.evaluate(collar, now);
        }

        int jobsProcessed = 0;
        boolean capped = false;
        long deadline = System.nanoTime() + JOB_DRAIN_TIMEOUT_NS;
        for (int pass = 0; pass < MAX_JOB_DRAIN_PASSES; pass++) {
            int pending = countPendingJobs(farmId);
            if (pending == 0) break;
            if (System.nanoTime() >= deadline) {
                capped = true;
                break;
            }
            int claimed = jobWorker.runOnce(50);
            jobsProcessed += claimed;
            if (claimed == 0) {
                capped = countPendingJobs(farmId) > 0;
                break;
            }
            if (pass == MAX_JOB_DRAIN_PASSES - 1 && countPendingJobs(farmId) > 0) {
                capped = true;
            }
        }
        int remaining = countPendingJobs(farmId);

        return new ImpactSummary(
                aggregated,
                jobsProcessed,
                remaining,
                capped,
                loadAlerts(farmId, true),
                loadAlerts(farmId, false),
                loadIrrigationPlans(farmId),
                loadLatestCalcResults(farmId),
                loadPaddockAlarms(farmId)
        );
    }

    private int countPendingJobs(UUID farmId) {
        Integer n = jdbc.queryForObject(
                "select count(*) from calc_jobs where farm_id = ? and status in ('pending', 'running')",
                Integer.class, farmId);
        return n == null ? 0 : n;
    }

    private Device requireFarmDevice(UUID farmId, UUID deviceId) {
        Device d = devices.selectById(deviceId);
        if (d == null || !farmId.equals(d.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        return d;
    }

    private Map<String, String> loadChannelUnits(UUID typeVersionId) {
        String json = jdbc.queryForObject(
                "select channels::text from device_type_versions where id = ?",
                String.class, typeVersionId);
        Map<String, String> map = new HashMap<>();
        for (ChannelSchema ch : parseChannels(json)) {
            map.put(ch.channel(), ch.unit());
        }
        return map;
    }

    private List<SandboxDeviceDto> loadDevices(UUID farmId) {
        return jdbc.query(
                """
                select d.id, d.serial, d.name, d.status, d.is_simulated,
                       t.code as type_code, t.name as type_name,
                       v.version as type_version, v.sample_interval_s, v.stale_after_min,
                       v.channels::text as channels_json,
                       a.target_type, a.target_id, a.meter_role,
                       coalesce(
                           z.name, b.name, il.name, p.name, tk.name, cr.name,
                           hp.name, wh.name, an.tag, eq.name, wu.name, bd.name
                       ) as target_name
                from devices d
                join device_type_versions v on v.id = d.device_type_version_id
                join device_types t on t.id = v.device_type_id
                left join device_attachments a on a.device_id = d.id and a.valid_during @> now()
                left join zones z on a.target_type = 'zone' and z.id = a.target_id
                left join blocks b on a.target_type = 'block' and b.id = a.target_id
                left join irrigation_lines il on a.target_type = 'irrigation_line' and il.id = a.target_id
                left join pumps p on a.target_type = 'pump' and p.id = a.target_id
                left join tanks tk on a.target_type = 'tank' and tk.id = a.target_id
                left join cold_rooms cr on a.target_type = 'cold_room' and cr.id = a.target_id
                left join livestock_pens hp on a.target_type = 'herd_pen' and hp.id = a.target_id
                left join inv_warehouses wh on a.target_type = 'warehouse' and wh.id = a.target_id
                left join lvs_animals an on a.target_type = 'animal' and an.id = a.target_id
                left join equipment eq on a.target_type = 'equipment' and eq.id = a.target_id
                left join water_units wu on a.target_type = 'water_unit' and wu.id = a.target_id
                left join biogas_digesters bd on a.target_type = 'biogas_digester' and bd.id = a.target_id
                where d.farm_id = ? and d.status <> 'retired'
                order by t.code, d.serial
                """,
                (rs, i) -> {
                    String targetType = rs.getString("target_type");
                    UUID targetId = rs.getObject("target_id", UUID.class);
                    AttachmentInfo att = targetType == null ? null : new AttachmentInfo(
                            targetType, targetId, rs.getString("target_name"), rs.getString("meter_role"));
                    return new SandboxDeviceDto(
                            rs.getObject("id", UUID.class),
                            rs.getString("serial"),
                            rs.getString("name"),
                            rs.getString("status"),
                            rs.getBoolean("is_simulated"),
                            rs.getString("type_code"),
                            rs.getString("type_name"),
                            rs.getInt("type_version"),
                            rs.getInt("sample_interval_s"),
                            rs.getInt("stale_after_min"),
                            parseChannels(rs.getString("channels_json")),
                            att
                    );
                },
                farmId);
    }

    private List<ChannelSchema> parseChannels(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<Map<String, Object>> raw = objectMapper.readValue(json, new TypeReference<>() {});
            List<ChannelSchema> out = new ArrayList<>(raw.size());
            for (Map<String, Object> m : raw) {
                @SuppressWarnings("unchecked")
                List<String> agg = m.get("agg") instanceof List<?> l
                        ? l.stream().map(String::valueOf).toList() : List.of();
                out.add(new ChannelSchema(
                        String.valueOf(m.get("channel")),
                        m.get("unit") == null ? "" : String.valueOf(m.get("unit")),
                        toDecimal(m.get("min")),
                        toDecimal(m.get("max")),
                        agg,
                        toDecimal(m.get("threshold")),
                        m.get("interval_s") instanceof Number n ? n.intValue() : null
                ));
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("failed to parse channel schema", e);
        }
    }

    private static BigDecimal toDecimal(Object v) {
        return v instanceof Number n ? new BigDecimal(n.toString()) : null;
    }

    private List<PaddockPolygon> loadPaddocks(UUID farmId) {
        return jdbc.query(
                """
                select distinct b.id, b.code, b.name,
                       coalesce(sf.centroid_lat, ST_Y(ST_Centroid(sf.geom))) as c_lat,
                       coalesce(sf.centroid_lon, ST_X(ST_Centroid(sf.geom))) as c_lon,
                       ST_AsGeoJSON(sf.geom) as geojson
                from lvs_grazing g
                join blocks b on b.id = g.block_id
                join spatial_feature_versions sf on sf.subject_type = 'block' and sf.subject_id = b.id and sf.is_current
                where g.farm_id = ? and g.exited_on is null
                order by b.code
                """,
                (rs, i) -> new PaddockPolygon(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getDouble("c_lat"),
                        rs.getDouble("c_lon"),
                        parseGeoJsonRings(rs.getString("geojson"))
                ),
                farmId);
    }

    private List<List<double[]>> parseGeoJsonRings(String geojson) {
        if (geojson == null || geojson.isBlank()) return List.of();
        try {
            JsonNode root = objectMapper.readTree(geojson);
            String type = root.path("type").asText();
            JsonNode coords = root.path("coordinates");
            List<List<double[]>> rings = new ArrayList<>();
            if ("Polygon".equals(type)) {
                for (JsonNode ring : coords) {
                    rings.add(readRing(ring));
                }
            } else if ("MultiPolygon".equals(type) && coords.size() > 0) {
                for (JsonNode ring : coords.get(0)) {
                    rings.add(readRing(ring));
                }
            }
            return rings;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static List<double[]> readRing(JsonNode ring) {
        List<double[]> pts = new ArrayList<>();
        for (JsonNode pt : ring) {
            if (pt.size() >= 2) {
                pts.add(new double[]{pt.get(0).asDouble(), pt.get(1).asDouble()});
            }
        }
        return pts;
    }

    private double[] findInsidePoint(UUID farmId, UUID deviceId) {
        List<double[]> pts = jdbc.query(
                """
                select ST_Y(ST_PointOnSurface(sf.geom)) as lat, ST_X(ST_PointOnSurface(sf.geom)) as lon
                from device_attachments a
                join lvs_animals an on an.id = a.target_id
                join lvs_grazing g on g.group_id = an.group_id and g.exited_on is null
                join spatial_feature_versions sf on sf.subject_type = 'block' and sf.subject_id = g.block_id and sf.is_current
                where a.device_id = ? and a.target_type = 'animal' and a.valid_during @> now()
                limit 1
                """,
                (rs, i) -> new double[]{rs.getDouble("lat"), rs.getDouble("lon")},
                deviceId);
        if (!pts.isEmpty()) return pts.get(0);

        List<double[]> farmPts = jdbc.query(
                """
                select ST_Y(ST_PointOnSurface(sf.geom)) as lat, ST_X(ST_PointOnSurface(sf.geom)) as lon
                from lvs_grazing g
                join spatial_feature_versions sf on sf.subject_type = 'block' and sf.subject_id = g.block_id and sf.is_current
                where g.farm_id = ? and g.exited_on is null
                limit 1
                """,
                (rs, i) -> new double[]{rs.getDouble("lat"), rs.getDouble("lon")},
                farmId);
        if (!farmPts.isEmpty()) return farmPts.get(0);
        return new double[]{-6.9147, 107.6098};
    }

    private List<AlertSummary> loadAlerts(UUID farmId, boolean openOnly) {
        String sql = openOnly
                ? """
                  select id, zone_id, code, severity, status, message, created_at, resolved_at
                  from anomaly_alerts
                  where farm_id = ? and status in ('OPEN', 'ACKNOWLEDGED')
                  order by created_at desc limit 20
                  """
                : """
                  select id, zone_id, code, severity, status, message, created_at, resolved_at
                  from anomaly_alerts
                  where farm_id = ? and status = 'RESOLVED' and resolved_at >= now() - interval '15 minutes'
                  order by resolved_at desc limit 10
                  """;
        return jdbc.query(sql, (rs, i) -> new AlertSummary(
                rs.getObject("id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getString("code"),
                rs.getString("severity"),
                rs.getString("status"),
                rs.getString("message"),
                toOffset(rs.getTimestamp("created_at")),
                toOffset(rs.getTimestamp("resolved_at"))
        ), farmId);
    }

    private List<IrrigationPlanSummary> loadIrrigationPlans(UUID farmId) {
        return jdbc.query(
                """
                select id, zone_id, irrigation_line_id, plan_date, planned_depth_mm, status, source, note
                from irrigation_plans
                where farm_id = ? and status = 'planned' and plan_date >= current_date - 1
                order by plan_date desc, created_at desc limit 20
                """,
                (rs, i) -> new IrrigationPlanSummary(
                        rs.getObject("id", UUID.class),
                        rs.getObject("zone_id", UUID.class),
                        rs.getObject("irrigation_line_id", UUID.class),
                        rs.getString("plan_date"),
                        rs.getBigDecimal("planned_depth_mm"),
                        rs.getString("status"),
                        rs.getString("source"),
                        rs.getString("note")
                ),
                farmId);
    }

    private List<CalcResultSummary> loadLatestCalcResults(UUID farmId) {
        return jdbc.query(
                """
                select run_id, module_key, subject_type, subject_id, acceptance_status, flags::text as flags_json, created_at
                from calculation_results
                where farm_id = ? and is_latest_accepted = true
                order by created_at desc limit 20
                """,
                (rs, i) -> new CalcResultSummary(
                        rs.getObject("run_id", UUID.class),
                        rs.getString("module_key"),
                        rs.getString("subject_type"),
                        rs.getObject("subject_id", UUID.class),
                        rs.getString("acceptance_status"),
                        parseJsonMap(rs.getString("flags_json")),
                        toOffset(rs.getTimestamp("created_at"))
                ),
                farmId);
    }

    private List<PaddockAlarmState> loadPaddockAlarms(UUID farmId) {
        return jdbc.query(
                """
                select an.id as animal_id, an.tag as animal_tag, g.block_id, b.name as paddock_name,
                       (select al.status from anomaly_alerts al
                        where al.farm_id = an.farm_id and al.code = 'PADDOCK_EXIT'
                          and al.details ->> 'animalId' = an.id::text
                        order by al.created_at desc limit 1) as alert_status
                from lvs_animals an
                join lvs_grazing g on g.group_id = an.group_id and g.exited_on is null
                join blocks b on b.id = g.block_id
                where an.farm_id = ? and an.status = 'active'
                order by an.tag limit 30
                """,
                (rs, i) -> new PaddockAlarmState(
                        rs.getObject("animal_id", UUID.class),
                        rs.getString("animal_tag"),
                        rs.getObject("block_id", UUID.class),
                        rs.getString("paddock_name"),
                        rs.getString("alert_status")
                ),
                farmId);
    }

    private Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static OffsetDateTime toOffset(Timestamp ts) {
        return ts == null ? null : OffsetDateTime.ofInstant(ts.toInstant(), ZoneOffset.UTC);
    }

    private static List<ScenarioPreset> builtInPresets() {
        return List.of(
                new ScenarioPreset("heatwave-42c", "weather", "42 °C Heatwave",
                        "Triggers extreme heat stress conditions on weather station", "WEATHER_STATION",
                        Map.of("temp_c", 42.0, "rh_pct", 32.0, "rain_mm", 0.0, "leaf_wetness_pct", 5.0, "battery_v", 3.95), null),
                new ScenarioPreset("condensation-night", "weather", "Condensation Night",
                        "High humidity + prolonged leaf wetness", "WEATHER_STATION",
                        Map.of("temp_c", 19.0, "rh_pct", 96.0, "rain_mm", 0.0, "leaf_wetness_pct", 92.0, "battery_v", 3.90), null),
                new ScenarioPreset("dry-soil-deficit", "soil_hydraulics", "Dry Soil Deficit",
                        "Low soil moisture to trigger advisory irrigation plan", "SOIL_PROBE",
                        Map.of("soil_moisture_mm", 12.0, "soil_ec_ds_m", 1.2, "battery_v", 3.85), null),
                new ScenarioPreset("clogged-drip-line", "soil_hydraulics", "Clogged Drip Line",
                        "High line pressure with near-zero flow", "FLOW_METER",
                        Map.of("flow_l_min", 1.5, "volume_l", 15.0, "pressure_kpa", 420.0, "battery_v", 3.80), null),
                new ScenarioPreset("pipe-burst", "soil_hydraulics", "Pipe Burst",
                        "Excessive flow with pressure drop", "FLOW_METER",
                        Map.of("flow_l_min", 1800.0, "volume_l", 18000.0, "pressure_kpa", 25.0, "battery_v", 3.80), null),
                new ScenarioPreset("barn-thi-stress", "livestock", "42 °C Barn THI Stress",
                        "High barn temperature, humidity, and ammonia", "PEN_CLIMATE",
                        Map.of("temp_c", 42.0, "rh_pct", 78.0, "nh3_ppm", 32.0, "co2_ppm", 2800.0, "battery_v", 3.90), null),
                new ScenarioPreset("weight-egg-drop", "livestock", "Egg Count Drop",
                        "Low daily egg count sample", "EGG_COUNTER",
                        Map.of("egg_count", 12, "battery_v", 3.90), null),
                new ScenarioPreset("aqua-low-do", "aquaculture", "Low DO / Out-of-Band pH & Temp",
                        "Low dissolved oxygen (2.1 mg/L), high pH (9.4), high temp (34.5 °C) on WATER_QUALITY v2", "WATER_QUALITY",
                        Map.of("temp_c", 34.5, "do_mg_l", 2.1, "ph", 9.4, "salinity_psu", 18.0, "battery_v", 3.88), null),
                new ScenarioPreset("cold-door-open", "cold_chain", "Door Left Open Spike",
                        "Warm cold-room excursion with door_open=1", "COLD_ROOM_SENSOR",
                        Map.of("temp_c", 14.5, "rh_pct", 82.0, "door_open", 1, "battery_v", 3.85), null),
                new ScenarioPreset("cold-normal-defrost", "cold_chain", "Normal Defrost Window",
                        "Brief controlled defrost temperature rise, door closed", "COLD_ROOM_SENSOR",
                        Map.of("temp_c", 5.5, "rh_pct", 75.0, "door_open", 0, "battery_v", 3.95), null),
                new ScenarioPreset("paddock-escape", "gps", "Run Paddock Escape",
                        "Arm 3 inside -> exit > 5 m -> return inside", "ANIMAL_COLLAR",
                        Map.of(), "paddock_escape"),
                new ScenarioPreset("fuel-reserve-low", "energy", "Generator Reserve Low",
                        "Low diesel reserve at 12%", "FUEL_TANK",
                        Map.of("fuel_level_pct", 12.0, "battery_v", 3.80), null),
                new ScenarioPreset("digester-output-drop", "energy", "Digester Output Drop",
                        "Low biogas production rate", "BIOGAS_METER",
                        Map.of("gas_m3", 1.5, "battery_v", 3.85), null)
        );
    }
}
