package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.IotDtos.*;
import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.entity.DeviceAttachment;
import com.bumi.agropastura.mapper.DeviceAttachmentMapper;
import com.bumi.agropastura.mapper.DeviceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private static final String NOT_AVAILABLE = "attachment target not available yet";

    private final DeviceMapper devices;
    private final DeviceAttachmentMapper attachments;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<DeviceDto> list(UUID farmId) {
        return list(farmId, null);
    }

    @Transactional(readOnly = true)
    public List<DeviceDto> list(UUID farmId, OffsetDateTime updatedSince) {
        List<UUID> ids;
        if (updatedSince == null) {
            ids = jdbc.queryForList("select id from devices where farm_id = ? order by created_at, serial",
                    UUID.class, farmId);
        } else {
            Timestamp since = Timestamp.from(updatedSince.toInstant());
            ids = jdbc.queryForList("""
                    select d.id from devices d
                     where d.farm_id = ?
                       and (d.created_at >= ?
                            or (d.key_rotated_at is not null and d.key_rotated_at >= ?)
                            or exists (select 1 from telemetry_readings tr
                                        where tr.device_id = d.id and tr.received_at >= ?))
                     order by d.created_at, d.serial""",
                    UUID.class, farmId, since, since, since);
        }
        return ids.stream().map(this::toDto).toList();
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
        return new DeviceCreatedDto(toDto(d.getId()), key);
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
        switch (r.targetType()) {
            case "zone", "irrigation_line" -> { }
            case "pump" -> { if (r.meterRole() != null) throw new IllegalArgumentException("meterRole is only allowed for irrigation_line/zone"); }
            case "cold_room", "tank", "herd_pen" -> throw new IllegalArgumentException(NOT_AVAILABLE);
            default -> throw new IllegalArgumentException(NOT_AVAILABLE);
        }
        String table = switch (r.targetType()) {
            case "zone" -> "zones";
            case "irrigation_line" -> "irrigation_lines";
            default -> "pumps";
        };
        // not found and foreign farm look identical, so tenants cannot probe ids
        Integer n = jdbc.queryForObject("select count(*) from " + table + " where id = ? and farm_id = ?", Integer.class, r.targetId(), farmId);
        if (n == null || n == 0) throw new AccessDeniedException("access denied");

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
        jdbc.update("insert into device_attachments (id, farm_id, device_id, target_type, target_id, meter_role, valid_during) " +
                        "values (?, ?, ?, ?, ?, ?, tstzrange(?, null))",
                a.getId(), farmId, deviceId, r.targetType(), r.targetId(), r.meterRole(), from);
        return currentAttachment(deviceId);
    }

    @Transactional
    public void retire(UUID farmId, UUID deviceId) {
        inFarm(farmId, deviceId);
        jdbc.update("update devices set status = 'retired' where id = ?", deviceId);
        // close the open attachment now (if it started in the past; a future-dated one is dropped to an empty-safe no-op)
        jdbc.update("update device_attachments set valid_during = tstzrange(lower(valid_during), now()) " +
                "where device_id = ? and upper_inf(valid_during) and lower(valid_during) < now()", deviceId);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * A move starting before {@code aggregation_state.last_hour_end} changes the attribution of already aggregated
     * hours: record [from, last_hour_end) for every subject the device was attached to in that range and for the new
     * subject; the next aggregation pass recomputes them (AggregationService (d)). The share lock waits for a running
     * aggregation chunk, so its last_hour_end is the one this move is compared against.
     */
    private void requestReaggregation(UUID farmId, UUID deviceId, AttachRequest r, Timestamp from) {
        Timestamp lastHourEnd = jdbc.queryForObject(
                "select last_hour_end from aggregation_state where id = 1 for share", Timestamp.class);
        if (lastHourEnd == null || !from.before(lastHourEnd)) return;
        jdbc.update("""
                insert into aggregation_requests (farm_id, subject_type, subject_id, from_ts, to_ts)
                select distinct farm_id, target_type, target_id, ?::timestamptz, ?::timestamptz from device_attachments
                where device_id = ? and valid_during && tstzrange(?, ?)""",
                from, lastHourEnd, deviceId, from, lastHourEnd);
        jdbc.update("""
                insert into aggregation_requests (farm_id, subject_type, subject_id, from_ts, to_ts)
                values (?, ?, ?, ?, ?)""", farmId, r.targetType(), r.targetId(), from, lastHourEnd);
    }

    private Device inFarm(UUID farmId, UUID deviceId) {
        Device d = devices.selectById(deviceId);
        if (d == null || !farmId.equals(d.getFarmId())) throw new AccessDeniedException("access denied");
        return d;
    }

    private AttachmentDto currentAttachment(UUID deviceId) {
        List<AttachmentDto> out = jdbc.query("""
                select a.target_type, a.target_id, a.meter_role, lower(a.valid_during) as from_ts,
                       case a.target_type
                         when 'zone' then (select name from zones where id = a.target_id)
                         when 'irrigation_line' then (select name from irrigation_lines where id = a.target_id)
                         when 'pump' then (select name from pumps where id = a.target_id) end as target_name
                from device_attachments a
                where a.device_id = ? and (a.valid_during @> now() or upper_inf(a.valid_during))
                order by lower(a.valid_during) desc limit 1""",
                (rs, i) -> new AttachmentDto(rs.getString("target_type"), rs.getObject("target_id", UUID.class),
                        rs.getString("target_name"), rs.getString("meter_role"),
                        rs.getObject("from_ts", OffsetDateTime.class)),
                deviceId);
        return out.isEmpty() ? null : out.get(0);
    }

    private DeviceDto toDto(UUID id) {
        Device d = devices.selectById(id);
        String typeCode = jdbc.queryForObject("""
                select t.code from device_type_versions v join device_types t on t.id = v.device_type_id where v.id = ?""",
                String.class, d.getDeviceTypeVersionId());
        OffsetDateTime lastSeen = jdbc.queryForObject("select max(received_at) from telemetry_readings where device_id = ?",
                OffsetDateTime.class, id);
        List<java.math.BigDecimal> battery = jdbc.queryForList("""
                select value from telemetry_readings where device_id = ? and channel = 'battery_v' and quality = 'measured'
                order by ts desc, seq desc limit 1""", java.math.BigDecimal.class, id);
        return new DeviceDto(d.getId(), d.getSerial(), d.getName(), typeCode, d.getStatus(), Boolean.TRUE.equals(d.getIsSimulated()),
                currentAttachment(id), lastSeen == null ? null : lastSeen.withOffsetSameInstant(ZoneOffset.UTC),
                battery.isEmpty() ? null : battery.get(0));
    }
}
