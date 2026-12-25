package com.bumi.agropastura.service;

import java.util.Map;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.dto.CoreOpsDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Append-only crop observations and harvest reports. The device-made id makes retries no-ops. */
@Service
@RequiredArgsConstructor
public class CropOpsService {

    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;
    private final CropTreatmentService treatments;

    @Transactional
    public UUID observe(UUID farmId, ObservationRequest r, UUID user) {
        if (r.ecMsCm() == null && r.ph() == null && r.doMgL() == null && r.waterTempC() == null
                && blank(r.problem()) && blank(r.note())) {
            throw new IllegalArgumentException("record at least one measurement or note");
        }
        int inserted = jdbc.update("insert into crop_observations (id, farm_id, zone_id, ec_ms_cm, ph, do_mg_l,"
                        + " water_temp_c, problem, severity, note, observed_at, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?) on conflict (id) do nothing",
                r.id(), farmId, r.zoneId(), r.ecMsCm(), r.ph(), r.doMgL(), r.waterTempC(), r.problem(), r.severity(),
                r.note(), WorkOrderService.deviceTime(r.observedAt()), user);
        if (inserted == 0) requireSameRecord("crop_observations", r.id(), farmId, user);
        return r.id();
    }

    @Transactional
    public UUID harvest(UUID farmId, HarvestRequest r, UUID user, boolean offlineSync) {
        java.sql.Timestamp at = WorkOrderService.deviceTime(r.observedAt());
        // a retry of a stored harvest must succeed, whatever was sprayed or recorded since
        if (jdbc.queryForObject("select count(*) from harvest_reports where id = ?", Integer.class, r.id()) > 0) {
            requireSameRecord("harvest_reports", r.id(), farmId, user);
            return r.id();
        }
        var holds = treatments.gate(farmId, r.zoneId(), at, offlineSync);
        int inserted = jdbc.update("insert into harvest_reports (id, farm_id, zone_id, quantity, uom, grade, note,"
                        + " observed_at, recorded_by) values (?,?,?,?,?,?,?,?,?) on conflict (id) do nothing",
                r.id(), farmId, r.zoneId(), r.quantity(), r.uom(), r.grade(), r.note(), at, user);
        if (inserted == 0) {
            requireSameRecord("harvest_reports", r.id(), farmId, user);
            return r.id();
        }
        treatments.hold(farmId, r.zoneId(), r.id(), holds);
        events.publish(farmId, DomainEventPublisher.HARVEST_RECORDED, "harvest_report", r.id(),
                Map.of("zoneId", r.zoneId(), "quantity", r.quantity(), "uom", r.uom(), "phiHold", !holds.isEmpty()));
        return r.id();
    }

    public List<IrrigationLineDto> irrigationLines(UUID farmId) {
        return jdbc.query("select z.zone_id, l.id, l.code, l.name from zone_irrigation_lines z"
                        + " join irrigation_lines l on l.id = z.irrigation_line_id"
                        + " where z.farm_id = ? order by l.code",
                (rs, i) -> new IrrigationLineDto(rs.getString("zone_id") + ":" + rs.getString("id"),
                        rs.getObject("zone_id", UUID.class), rs.getObject("id", UUID.class),
                        rs.getString("code"), rs.getString("name")),
                farmId);
    }

    private void requireSameRecord(String table, UUID id, UUID farmId, UUID user) {
        Integer same = jdbc.queryForObject("select count(*) from " + table
                + " where id = ? and farm_id = ? and recorded_by = ?", Integer.class, id, farmId, user);
        if (same == null || same == 0) throw new ConflictException("record id already used");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
