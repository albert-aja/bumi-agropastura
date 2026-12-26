package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Crop treatments and their pre-harvest interval. Days are the farm's calendar days, both ends included.
 * Harvests and treatments of one zone are serialised, so neither can miss the other.
 */
@Service
@RequiredArgsConstructor
public class CropTreatmentService {

    private final JdbcTemplate jdbc;
    private final AlertService alerts;
    private final IdempotencyService idempotency;
    private final com.bumi.agropastura.lots.ProductionLotService lots;

    public record Hold(UUID treatmentId, LocalDate phiUntilDate) {
    }

    @Transactional
    public TreatmentDto record(UUID farmId, UUID zoneId, TreatmentRequest r, UUID user, String key) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("zoneId", zoneId);
        payload.put("request", r);
        return idempotency.executeAtomic(farmId, user, "crop-treatments", key, payload, 201,
                () -> insert(farmId, zoneId, r, user, key == null ? null : key.trim()), TreatmentDto.class);
    }

    private TreatmentDto insert(UUID farmId, UUID zoneId, TreatmentRequest r, UUID user, String key) {
        lockZone(zoneId);
        ZoneId tz = zone(farmId);
        Timestamp appliedAt = WorkOrderService.deviceTime(r.appliedAt());
        LocalDate applied = LocalDate.ofInstant(appliedAt.toInstant(), tz);
        LocalDate until = applied.plusDays(r.phiDays());
        if (r.inventoryItemId() != null && jdbc.queryForObject("select count(*) from inv_items i"
                + " join farms f on f.organization_id = i.organization_id where i.id = ? and f.id = ?",
                Integer.class, r.inventoryItemId(), farmId) == 0) {
            throw new IllegalArgumentException("unknown inventory item");
        }
        UUID id = jdbc.queryForObject("insert into crop_treatments (farm_id, zone_id, applied_at, applied_date,"
                        + " product_name, inventory_item_id, phi_days, phi_until_date, operator_id, notes,"
                        + " idempotency_key) values (?,?,?,?,?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, zoneId, appliedAt, Date.valueOf(applied), r.productName().trim(),
                r.inventoryItemId(), r.phiDays(), Date.valueOf(until), user, r.notes(), key);

        // harvests that reached the server first are kept as they are and flagged
        List<UUID> harvested = jdbc.queryForList("select id from harvest_reports where farm_id = ? and zone_id = ?"
                        + " and observed_at >= ? and observed_at < ? order by observed_at",
                UUID.class, farmId, zoneId, Timestamp.from(applied.atStartOfDay(tz).toInstant()),
                Timestamp.from(until.plusDays(1).atStartOfDay(tz).toInstant()));
        harvested.forEach(h -> mark(farmId, zoneId, h, id, "treatment"));
        if (!harvested.isEmpty()) {
            raise(farmId, zoneId, ComplianceAlerts.RETRO_PHI, id, until,
                    "Treatment recorded after harvest inside its pre-harvest interval (advisory)", tz);
        }
        lots.quarantineLotsForRetroactiveTreatment(farmId, zoneId, applied, until);
        return new TreatmentDto(id, zoneId, r.productName().trim(), appliedAt.toInstant()
                .atOffset(java.time.ZoneOffset.UTC), applied, r.phiDays(), until, r.notes());
    }

    public TreatmentListDto list(UUID farmId, UUID zoneId) {
        List<TreatmentDto> all = jdbc.query("select * from crop_treatments where farm_id = ? and zone_id = ?"
                        + " order by applied_at desc limit 200",
                (rs, i) -> new TreatmentDto(rs.getObject("id", UUID.class), zoneId, rs.getString("product_name"),
                        rs.getTimestamp("applied_at").toInstant().atOffset(java.time.ZoneOffset.UTC),
                        rs.getObject("applied_date", LocalDate.class), rs.getInt("phi_days"),
                        rs.getObject("phi_until_date", LocalDate.class), rs.getString("notes")),
                farmId, zoneId);
        LocalDate today = LocalDate.now(zone(farmId));
        return new TreatmentListDto(holdOn(farmId, zoneId, today).map(Hold::phiUntilDate).orElse(null), all);
    }

    /** The longest-running interval covering {@code day}. */
    public java.util.Optional<Hold> holdOn(UUID farmId, UUID zoneId, LocalDate day) {
        return holds(farmId, zoneId, day).stream().findFirst();
    }

    private List<Hold> holds(UUID farmId, UUID zoneId, LocalDate day) {
        return jdbc.query("select id, phi_until_date from crop_treatments where farm_id = ? and zone_id = ?"
                        + " and ? between applied_date and phi_until_date order by phi_until_date desc, id",
                (rs, i) -> new Hold(rs.getObject("id", UUID.class),
                        rs.getObject("phi_until_date", LocalDate.class)),
                farmId, zoneId, Date.valueOf(day));
    }

    /**
     * Call before storing a harvest. Returns the holds it falls in; a caller that may still be refused
     * gets {@link PhiHoldException} instead. A synced field record is never refused.
     */
    public List<Hold> gate(UUID farmId, UUID zoneId, Timestamp observedAt, boolean offlineSync) {
        lockZone(zoneId);
        List<Hold> holds = holds(farmId, zoneId, LocalDate.ofInstant(observedAt.toInstant(), zone(farmId)));
        if (!holds.isEmpty() && !offlineSync) {
            throw new PhiHoldException(holds.get(0).phiUntilDate(), holds.get(0).treatmentId());
        }
        return holds;
    }

    /** Call after storing a held harvest, in the same transaction. */
    public void hold(UUID farmId, UUID zoneId, UUID harvestId, List<Hold> holds) {
        ZoneId tz = zone(farmId);
        for (Hold h : holds) {
            mark(farmId, zoneId, harvestId, h.treatmentId(), "harvest");
            raise(farmId, zoneId, ComplianceAlerts.PHI_ON_HARVEST, h.treatmentId(), h.phiUntilDate(),
                    "Harvest inside a pre-harvest interval; hold the lot (advisory)", tz);
        }
    }

    private void mark(UUID farmId, UUID zoneId, UUID harvestId, UUID treatmentId, String detectedOn) {
        jdbc.update("insert into compliance_conflicts (farm_id, zone_id, harvest_report_id, treatment_id,"
                        + " detected_on) values (?,?,?,?,?) on conflict (harvest_report_id, treatment_id) do nothing",
                farmId, zoneId, harvestId, treatmentId, detectedOn);
    }

    /** One alert per treatment and code, always listing every harvest found so far. */
    private void raise(UUID farmId, UUID zoneId, String code, UUID treatmentId, LocalDate until, String message,
                       ZoneId tz) {
        List<String> harvestIds = jdbc.queryForList("select harvest_report_id::text from compliance_conflicts"
                        + " where treatment_id = ? and detected_on = ? order by created_at, harvest_report_id",
                String.class, treatmentId, code.equals(ComplianceAlerts.RETRO_PHI) ? "treatment" : "harvest");
        alerts.raiseSystemAlert(farmId, zoneId, "zone:" + zoneId + ":" + code + ":" + treatmentId, code, "CRITICAL",
                message, Map.of("treatmentId", treatmentId.toString(), "phiUntilDate", until.toString(),
                        "harvestReportIds", harvestIds), LocalDate.now(tz));
    }

    private void lockZone(UUID zoneId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {
        }, "compliance:" + zoneId);
    }

    private ZoneId zone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }
}
