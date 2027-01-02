package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.IotDtos.*;
import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.entity.DeviceAttachment;
import com.bumi.agropastura.mapper.DeviceAttachmentMapper;
import com.bumi.agropastura.mapper.DeviceMapper;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Device registry. Range logic on attachments is explicit SQL (tstzrange); the API never exposes key material after creation. */
@Service
@RequiredArgsConstructor
public class DeviceService {


    private final DeviceMapper devices;
    private final DeviceAttachmentMapper attachments;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<DeviceDto> list(UUID farmId) {
        return list(farmId, null);
    }

    @Transactional(readOnly = true)
    public List<DeviceDto> list(UUID farmId, OffsetDateTime updatedSince) {
        if (updatedSince == null) return query("d.farm_id = ?", farmId);
        Timestamp since = Timestamp.from(updatedSince.toInstant());
        return query("""
                d.farm_id = ?
                   and (d.created_at >= ?
                        or (d.key_rotated_at is not null and d.key_rotated_at >= ?)
                        or exists (select 1 from telemetry_readings tr
                                    where tr.device_id = d.id and tr.received_at >= ?))""",
                farmId, since, since, since);
    }

    /** The farm's devices that are not retired, for the health screen. */
    @Transactional(readOnly = true)
    public List<DeviceDto> listActive(UUID farmId) {
        return query("d.farm_id = ? and d.status <> 'retired'", farmId);
    }

    @Transactional
    public DeviceCreatedDto create(UUID farmId, DeviceCreateRequest r) {
        List<UUID> version = jdbc.queryForList("""
                select v.id from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = ? order by v.version desc limit 1""", UUID.class, r.deviceTypeCode());
        if (version.isEmpty()) throw new IllegalArgumentException("unknown device type: " + r.deviceTypeCode());
        String key = DeviceKeys.generate();
        Device d = new Device();
        d.setFarmId(farmId);
        d.setDeviceTypeVersionId(version.get(0));
        d.setSerial(r.serial());
        d.setName(r.name());
        d.setStatus("active");
        d.setIsSimulated(r.simulated());
        d.setKeyHash(DeviceKeys.hash(key));
        devices.insert(d);   // duplicate serial -> DuplicateKeyException -> 409
        return new DeviceCreatedDto(query("d.id = ?", d.getId()).get(0), key);
    }

    @Transactional
    public ApiKeyDto rotateKey(UUID farmId, UUID deviceId) {
        Device d = inFarm(farmId, deviceId);
        String key = DeviceKeys.generate();
        jdbc.update("update devices set key_hash = ?, key_rotated_at = now() where id = ?", DeviceKeys.hash(key), d.getId());
        return new ApiKeyDto(key);
    }

    @Transactional
    public AttachmentDto attach(UUID farmId, UUID deviceId, AttachRequest r) {
        Device d = inFarm(farmId, deviceId);
        if ("retired".equals(d.getStatus())) throw new IllegalArgumentException("device is retired");
        String table = switch (r.targetType()) {
            case "zone" -> "zones";
            case "block" -> "blocks";
            case "irrigation_line" -> "irrigation_lines";
            case "pump" -> "pumps";
            case "tank" -> "tanks";
            case "cold_room" -> "cold_rooms";
            case "herd_pen" -> "livestock_pens";
            case "warehouse" -> "inv_warehouses";
            case "animal" -> "lvs_animals";
            case "equipment" -> "equipment";
            case "water_unit" -> "water_units";
            case "biogas_digester" -> "biogas_digesters";
            default -> throw new IllegalArgumentException("unknown attachment target");
        };
        if (r.meterRole() != null && !r.targetType().equals("zone") && !r.targetType().equals("irrigation_line")) {
            throw new IllegalArgumentException("meterRole is only allowed for irrigation_line/zone");
        }
        // not found and foreign farm look identical, so tenants cannot probe ids
        Integer n = jdbc.queryForObject("select count(*) from " + table + " where id = ? and farm_id = ?", Integer.class, r.targetId(), farmId);
        if (n == null || n == 0) throw new AccessDeniedException("access denied");
        if ("equipment".equals(r.targetType())) {
            Boolean eqRetired = jdbc.queryForObject(
                    "select retired from equipment where id = ? and farm_id = ?",
                    Boolean.class, r.targetId(), farmId);
            if (Boolean.TRUE.equals(eqRetired)) {
                throw new ConflictException("EQUIPMENT_RETIRED", "equipment is retired");
            }
        }

        requirePairing(d, r);
        validatePin(r.installLat(), r.installLon());
        String landmark = (r.landmarkNote() == null || r.landmarkNote().isBlank()) ? null : r.landmarkNote().trim();

        Timestamp from = Timestamp.from(r.from().toInstant());
        Map<String, Object> open = jdbc.queryForList(
                "select id, lower(valid_during) as lo from device_attachments where device_id = ? and upper_inf(valid_during)", deviceId)
                .stream().findFirst().orElse(null);
        if (open != null && !((Timestamp) open.get("lo")).before(from)) {
            throw new IllegalArgumentException("attachment start must be after the current attachment's start");
        }
        requestReaggregation(farmId, deviceId, r, from);
        jdbc.update("update device_attachments set valid_during = tstzrange(lower(valid_during), ?) where device_id = ? and upper_inf(valid_during)",
                from, deviceId);
        DeviceAttachment a = new DeviceAttachment();
        a.setFarmId(farmId);
        a.setDeviceId(deviceId);
        a.setTargetType(r.targetType());
        a.setTargetId(r.targetId());
        a.setMeterRole(r.meterRole());
        jdbc.update("insert into device_attachments (id, farm_id, device_id, target_type, target_id, meter_role, valid_during, install_lat, install_lon, landmark_note) " +
                        "values (?, ?, ?, ?, ?, ?, tstzrange(?, null), ?, ?, ?)",
                a.getId(), farmId, deviceId, r.targetType(), r.targetId(), r.meterRole(), from,
                r.installLat(), r.installLon(), landmark);
        // the row just written, which is not the current one when it starts in the future
        return jdbc.queryForObject("""
                select a.target_type, a.target_id, a.meter_role, lower(a.valid_during) as from_ts,
                       a.install_lat, a.install_lon, a.landmark_note,
                """ + TARGET_NAME + " as target_name from device_attachments a where a.id = ?",
                (rs, i) -> attachment(rs), a.getId());
    }

    @Transactional
    public AttachmentDto updatePin(UUID farmId, UUID deviceId, PinUpdateRequest r) {
        inFarm(farmId, deviceId);
        validatePin(r.installLat(), r.installLon());
        String landmark = (r.landmarkNote() == null || r.landmarkNote().isBlank()) ? null : r.landmarkNote().trim();
        int updated = jdbc.update("""
                update device_attachments
                   set install_lat = ?, install_lon = ?, landmark_note = ?
                 where farm_id = ? and device_id = ? and valid_during @> now()""",
                r.installLat(), r.installLon(), landmark, farmId, deviceId);
        if (updated == 0) {
            throw new IllegalArgumentException("device has no active attachment to pin");
        }
        return jdbc.queryForObject("""
                select a.target_type, a.target_id, a.meter_role, lower(a.valid_during) as from_ts,
                       a.install_lat, a.install_lon, a.landmark_note,
                """ + TARGET_NAME + """
                 as target_name from device_attachments a
                where a.farm_id = ? and a.device_id = ? and a.valid_during @> now()""",
                (rs, i) -> attachment(rs), farmId, deviceId);
    }

    private static void validatePin(Double lat, Double lon) {
        if ((lat == null) != (lon == null)) {
            throw new IllegalArgumentException("installLat and installLon must both be provided or both null");
        }
        if (lat != null && (lat < -90.0 || lat > 90.0)) {
            throw new IllegalArgumentException("installLat must be between -90 and 90");
        }
        if (lon != null && (lon < -180.0 || lon > 180.0)) {
            throw new IllegalArgumentException("installLon must be between -180 and 180");
        }
    }

    @Transactional(readOnly = true)
    public List<AttachmentHistoryDto> attachmentHistory(UUID farmId, UUID deviceId) {
        inFarm(farmId, deviceId);
        return jdbc.query("""
                select a.id, a.target_type, a.target_id, a.meter_role,
                       case when isempty(a.valid_during) then null else lower(a.valid_during) end as from_ts,
                       case when isempty(a.valid_during) or upper_inf(a.valid_during) then null else upper(a.valid_during) end as to_ts,
                       a.install_lat, a.install_lon, a.landmark_note,
                       case
                         when isempty(a.valid_during) then 'cancelled'
                         when a.valid_during @> now() or upper_inf(a.valid_during) then 'active'
                         else 'ended'
                       end as status,
                """ + TARGET_NAME + """
                 as target_name
                from device_attachments a
                where a.farm_id = ? and a.device_id = ?
                order by a.valid_during desc nulls last, a.created_at desc, a.id desc""",
                (rs, i) -> {
                    OffsetDateTime from = rs.getObject("from_ts", OffsetDateTime.class);
                    OffsetDateTime to = rs.getObject("to_ts", OffsetDateTime.class);
                    return new AttachmentHistoryDto(
                            rs.getObject("id", UUID.class),
                            rs.getString("target_type"),
                            rs.getObject("target_id", UUID.class),
                            rs.getString("target_name"),
                            rs.getString("meter_role"),
                            from == null ? null : from.withOffsetSameInstant(ZoneOffset.UTC),
                            to == null ? null : to.withOffsetSameInstant(ZoneOffset.UTC),
                            rs.getString("status"),
                            (Double) rs.getObject("install_lat"),
                            (Double) rs.getObject("install_lon"),
                            rs.getString("landmark_note"));
                }, farmId, deviceId);
    }

    @Transactional
    public void retire(UUID farmId, UUID deviceId) {
        inFarm(farmId, deviceId);
        jdbc.update("update devices set status = 'retired' where id = ?", deviceId);
        // Nothing may stay attached past now: what has started is closed now; a future-dated attachment never took
        // effect, so it becomes the empty range (the row is kept, and empty matches no @> or && lookup).
        jdbc.update("update device_attachments set valid_during = tstzrange(lower(valid_during), now()) " +
                "where device_id = ? and lower(valid_during) < now() and (upper_inf(valid_during) or upper(valid_during) > now())",
                deviceId);
        jdbc.update("update device_attachments set valid_during = 'empty' where device_id = ? and lower(valid_during) >= now()",
                deviceId);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * A move starting before the end of what is already summarised changes the attribution of already aggregated
     * hours: record [from, that end) for every subject the device was attached to in that range and for the new
     * subject; the next aggregation pass recomputes them (AggregationService (d)). The share lock waits for a running
     * aggregation chunk, so its last_hour_end is the one this move is compared against.
     */
    private void requestReaggregation(UUID farmId, UUID deviceId, AttachRequest r, Timestamp from) {
        Timestamp lastHourEnd = jdbc.queryForObject(
                "select last_hour_end from aggregation_state where id = 1 for share", Timestamp.class);
        // during a backlog the recent hours are summarised ahead of last_hour_end, so look at what really exists
        Timestamp summarised = jdbc.queryForObject("""
                select greatest(?::timestamptz, (select max(period_end) from telemetry_features
                where farm_id = ? and period_type = 'hour'))""", Timestamp.class, lastHourEnd, farmId);
        if (summarised == null || !from.before(summarised)) return;
        jdbc.update("""
                insert into aggregation_requests (farm_id, subject_type, subject_id, from_ts, to_ts)
                select distinct farm_id, target_type, target_id, ?::timestamptz, ?::timestamptz from device_attachments
                where device_id = ? and valid_during && tstzrange(?, ?)""",
                from, summarised, deviceId, from, summarised);
        jdbc.update("""
                insert into aggregation_requests (farm_id, subject_type, subject_id, from_ts, to_ts)
                values (?, ?, ?, ?, ?)""", farmId, r.targetType(), r.targetId(), from, summarised);
    }

    /** A collar goes on an animal, a tractor tracker on a tractor or vehicle, every other sensor on a place. */
    private void requirePairing(Device d, AttachRequest r) {
        String type = jdbc.queryForObject("select t.code from device_type_versions v join device_types t"
                + " on t.id = v.device_type_id where v.id = ?", String.class, d.getDeviceTypeVersionId());
        String wanted = switch (type) {
            case "ANIMAL_COLLAR" -> "animal";
            case "TRACTOR_TRACKER" -> "equipment";
            case "BIOGAS_METER" -> "biogas_digester";
            default -> null;
        };
        // targets only one device type may use
        boolean tracked = List.of("animal", "equipment", "biogas_digester").contains(r.targetType());
        if (wanted == null ? tracked : !wanted.equals(r.targetType())) {
            throw new IllegalArgumentException(type + " cannot be attached to " + r.targetType());
        }
        if ("equipment".equals(wanted) && jdbc.queryForObject("select count(*) from equipment where id = ?"
                + " and category in ('tractor', 'vehicle')", Integer.class, r.targetId()) == 0) {
            throw new IllegalArgumentException("a tracker needs a tractor or vehicle");
        }
    }

    private Device inFarm(UUID farmId, UUID deviceId) {
        Device d = devices.selectById(deviceId);
        if (d == null || !farmId.equals(d.getFarmId())) throw new AccessDeniedException("access denied");
        return d;
    }

    private static final String TARGET_NAME = """
            case a.target_type
              when 'zone' then (select name from zones where id = a.target_id)
              when 'irrigation_line' then (select name from irrigation_lines where id = a.target_id)
              when 'pump' then (select name from pumps where id = a.target_id)
              when 'tank' then (select name from tanks where id = a.target_id)
              when 'cold_room' then (select name from cold_rooms where id = a.target_id)
              when 'block' then (select name from blocks where id = a.target_id)
              when 'herd_pen' then (select name from livestock_pens where id = a.target_id)
              when 'warehouse' then (select name from inv_warehouses where id = a.target_id)
              when 'animal' then (select tag from lvs_animals where id = a.target_id)
              when 'equipment' then (select name from equipment where id = a.target_id)
              when 'water_unit' then (select name from water_units where id = a.target_id)
              when 'biogas_digester' then (select name from biogas_digesters where id = a.target_id) end""";

    private static AttachmentDto attachment(ResultSet rs) throws SQLException {
        return new AttachmentDto(
                rs.getString("target_type"),
                rs.getObject("target_id", UUID.class),
                rs.getString("target_name"),
                rs.getString("meter_role"),
                rs.getObject("from_ts", OffsetDateTime.class),
                (Double) rs.getObject("install_lat"),
                (Double) rs.getObject("install_lon"),
                rs.getString("landmark_note"));
    }

    /** Devices matching {@code where} (over alias d) with type, last seen, battery and current attachment, in one query. */
    private List<DeviceDto> query(String where, Object... args) {
        return jdbc.query("""
                select d.id, d.serial, d.name, t.code as type_code, d.status, d.is_simulated, seen.last_seen,
                       bat.value as battery_v, att.*
                from devices d
                join device_type_versions v on v.id = d.device_type_version_id
                join device_types t on t.id = v.device_type_id
                left join lateral (
                    select max(received_at) as last_seen from telemetry_readings
                    where device_id = d.id and farm_id = d.farm_id) seen on true
                left join lateral (
                    select value from telemetry_readings
                    where device_id = d.id and farm_id = d.farm_id and channel = 'battery_v' and quality = 'measured'
                    order by ts desc, seq desc limit 1) bat on true
                left join lateral (
                    select a.target_type, a.target_id, a.meter_role, lower(a.valid_during) as from_ts,
                           a.install_lat, a.install_lon, a.landmark_note,
                    """ + TARGET_NAME + """
                     as target_name
                    from device_attachments a
                    where a.device_id = d.id and a.valid_during @> now()) att on true
                where\s""" + where + " order by d.created_at, d.serial",
                (rs, i) -> {
                    OffsetDateTime lastSeen = rs.getObject("last_seen", OffsetDateTime.class);
                    return new DeviceDto(rs.getObject("id", UUID.class), rs.getString("serial"), rs.getString("name"),
                            rs.getString("type_code"), rs.getString("status"), rs.getBoolean("is_simulated"),
                            rs.getString("target_type") == null ? null : attachment(rs),
                            lastSeen == null ? null : lastSeen.withOffsetSameInstant(ZoneOffset.UTC),
                            rs.getBigDecimal("battery_v"));
                }, args);
    }
}
