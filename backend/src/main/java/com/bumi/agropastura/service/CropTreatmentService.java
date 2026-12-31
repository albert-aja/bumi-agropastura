package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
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

    private static final TypeReference<Map<String, Boolean>> PPE_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final AlertService alerts;
    private final IdempotencyService idempotency;
    private final com.bumi.agropastura.lots.ProductionLotService lots;
    private final com.bumi.agropastura.cropprotection.CropProtectionCatalogService catalog;
    private final com.bumi.agropastura.cropprotection.ResistanceRotationService rotation;
    private final com.bumi.agropastura.inventory.InventoryService inventory;
    private final ObjectMapper objectMapper;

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
        Integer effectivePhiDays = r.phiDays();
        BigDecimal effectiveReiHours = r.reiHours();
        UUID effectiveProductVersionId = r.productVersionId();
        UUID farmOrgId = null;
        String effectiveUomCode = r.uomCode() == null || r.uomCode().isBlank() ? null : r.uomCode().trim();
        UUID linkedCropProtectionProductId = null;
        if (r.inventoryItemId() != null) {
            List<Map<String, Object>> itemRows = jdbc.queryForList(
                    "select f.organization_id as farm_org_id, i.uom_code, i.crop_protection_product_id"
                            + " from inv_items i join farms f on f.organization_id = i.organization_id"
                            + " where i.id = ? and f.id = ?",
                    r.inventoryItemId(), farmId);
            if (itemRows.isEmpty()) {
                throw new IllegalArgumentException("unknown inventory item");
            }
            farmOrgId = (UUID) itemRows.get(0).get("farm_org_id");
            if (effectiveUomCode == null) {
                effectiveUomCode = (String) itemRows.get(0).get("uom_code");
            }
            linkedCropProtectionProductId = (UUID) itemRows.get(0).get("crop_protection_product_id");
        }
        if (effectiveProductVersionId != null) {
            var resolved = catalog.resolveVersionForTreatment(farmId, effectiveProductVersionId, zoneId, applied);
            if (effectivePhiDays == null) {
                effectivePhiDays = resolved.phiDays();
            }
            if (effectiveReiHours == null && resolved.reiHours() != null) {
                effectiveReiHours = BigDecimal.valueOf(resolved.reiHours());
            }
        } else if (linkedCropProtectionProductId != null) {
            var resolved = catalog.resolveLatestVersionForProduct(farmId, linkedCropProtectionProductId, zoneId, applied);
            effectiveProductVersionId = resolved.versionId();
            if (effectivePhiDays == null) {
                effectivePhiDays = resolved.waitingDays().phiDays();
            }
            if (effectiveReiHours == null && resolved.waitingDays().reiHours() != null) {
                effectiveReiHours = BigDecimal.valueOf(resolved.waitingDays().reiHours());
            }
        }
        if (effectivePhiDays == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY, "phiDays is required when no catalog product version is selected");
        }
        LocalDate until = applied.plusDays(effectivePhiDays);
        UUID effectiveInvLotId = r.invLotId();
        UUID effectiveInvLedgerId = r.invLedgerId();
        String invLotCode = null;
        if (effectiveInvLotId != null) {
            List<Map<String, Object>> lotRows = jdbc.queryForList(
                    "select item_id, lot_code, expires_on, inv_lot_block_reason(id) as block_reason"
                            + " from inv_lots where id = ? and farm_id = ?", effectiveInvLotId, farmId);
            if (lotRows.isEmpty()) {
                throw new org.springframework.security.access.AccessDeniedException("access denied");
            }
            if (r.inventoryItemId() != null && !r.inventoryItemId().equals(lotRows.get(0).get("item_id"))) {
                throw new IllegalArgumentException("inventory lot does not match inventory item");
            }
            if (Boolean.TRUE.equals(r.deductStock())) {
                String blockReason = (String) lotRows.get(0).get("block_reason");
                if (blockReason != null) {
                    throw new org.springframework.web.server.ResponseStatusException(
                            HttpStatus.CONFLICT, "LOT_HELD: selected lot is blocked (" + blockReason + ")");
                }
                Object expObj = lotRows.get(0).get("expires_on");
                LocalDate expiresOn = expObj instanceof Date d ? d.toLocalDate()
                        : expObj instanceof LocalDate ld ? ld : null;
                if (expiresOn != null && expiresOn.isBefore(applied)) {
                    throw new org.springframework.web.server.ResponseStatusException(
                            HttpStatus.CONFLICT, "selected lot is expired (" + expiresOn + ")");
                }
            }
            invLotCode = (String) lotRows.get(0).get("lot_code");
        }
        if (effectiveInvLedgerId != null && jdbc.queryForObject(
                "select count(*) from inv_ledger where id = ? and farm_id = ? and movement_type = 'issue'",
                Integer.class, effectiveInvLedgerId, farmId) == 0) {
            throw new org.springframework.security.access.AccessDeniedException("access denied");
        }
        if (Boolean.TRUE.equals(r.deductStock()) && effectiveInvLedgerId == null) {
            if (r.inventoryItemId() == null) {
                throw new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "inventoryItemId is required when deductStock is true");
            }
            if (r.quantityUsed() == null || r.quantityUsed().signum() <= 0) {
                throw new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "quantityUsed must be > 0 when deductStock is true");
            }
            var issued = inventory.issueWithLedger(
                    farmId, farmOrgId, user,
                    new com.bumi.agropastura.inventory.InventoryDtos.IssueRequest(
                            r.inventoryItemId(), r.quantityUsed(), "zone", zoneId, null),
                    false);
            effectiveInvLedgerId = issued.firstLedgerId();
            if (effectiveInvLotId == null && !issued.result().allocations().isEmpty()) {
                effectiveInvLotId = issued.result().allocations().get(0).lotId();
                invLotCode = jdbc.queryForObject(
                        "select lot_code from inv_lots where id = ?", String.class, effectiveInvLotId);
            }
        }
        String ppeJson = writePpeJson(r.ppeChecklist());
        Timestamp reentryAllowedTs = computeReentryAllowedAt(appliedAt, effectiveReiHours);
        UUID id = jdbc.queryForObject("insert into crop_treatments (farm_id, zone_id, applied_at, applied_date,"
                        + " product_name, inventory_item_id, phi_days, phi_until_date, operator_id, notes,"
                        + " idempotency_key, inv_lot_id, inv_ledger_id, quantity_used, uom_code,"
                        + " ppe_checklist_json, rei_hours, reentry_allowed_at, product_version_id)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?,?) returning id",
                UUID.class, farmId, zoneId, appliedAt, Date.valueOf(applied), r.productName().trim(),
                r.inventoryItemId(), effectivePhiDays, Date.valueOf(until), user, r.notes(), key,
                effectiveInvLotId, effectiveInvLedgerId, r.quantityUsed(),
                effectiveUomCode,
                ppeJson, effectiveReiHours, reentryAllowedTs, effectiveProductVersionId);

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
        lots.quarantineLotsForRetroactiveTreatment(farmId, zoneId, applied, until, id, user);
        var rotationWarning = rotation.evaluateAndAlertForZoneTreatment(farmId, zoneId, applied);
        String moa = rotationWarning != null ? rotationWarning.modeOfActionGroup() : null;
        OffsetDateTime reentryOffset = reentryAllowedTs == null ? null : reentryAllowedTs.toInstant().atOffset(ZoneOffset.UTC);
        boolean reiActive = isReiActive(reentryOffset, Instant.now());
        return new TreatmentDto(id, zoneId, r.productName().trim(), appliedAt.toInstant()
                .atOffset(ZoneOffset.UTC), applied, effectivePhiDays, until, r.notes(),
                effectiveInvLotId, invLotCode, effectiveInvLedgerId, r.quantityUsed(),
                effectiveUomCode,
                r.ppeChecklist(), effectiveReiHours, reentryOffset, reiActive, effectiveProductVersionId,
                moa, rotationWarning);
    }

    public TreatmentListDto list(UUID farmId, UUID zoneId) {
        Instant now = Instant.now();
        List<TreatmentDto> all = jdbc.query("select t.*, t.ppe_checklist_json::text as ppe_json_text, l.lot_code as inv_lot_code,"
                        + " coalesce(cp_ver.mode_of_action_group, cp_item.mode_of_action_group,"
                        + "          ii_direct.mode_of_action_group, ii_lot.mode_of_action_group) as moa_group"
                        + " from crop_treatments t"
                        + " left join inv_lots l on l.id = t.inv_lot_id"
                        + " left join inv_items ii_lot on ii_lot.id = l.item_id"
                        + " left join inv_items ii_direct on ii_direct.id = t.inventory_item_id"
                        + " left join crop_protection_products cp_item on cp_item.id = ii_direct.crop_protection_product_id"
                        + " left join crop_protection_product_versions cpv on cpv.id = t.product_version_id"
                        + " left join crop_protection_products cp_ver on cp_ver.id = cpv.product_id"
                        + " where t.farm_id = ? and t.zone_id = ?"
                        + " order by t.applied_at desc limit 200",
                (rs, i) -> {
                    Timestamp reentryTs = rs.getTimestamp("reentry_allowed_at");
                    OffsetDateTime reentryOffset = reentryTs == null ? null : reentryTs.toInstant().atOffset(ZoneOffset.UTC);
                    return new TreatmentDto(rs.getObject("id", UUID.class), zoneId, rs.getString("product_name"),
                            rs.getTimestamp("applied_at").toInstant().atOffset(ZoneOffset.UTC),
                            rs.getObject("applied_date", LocalDate.class), rs.getInt("phi_days"),
                            rs.getObject("phi_until_date", LocalDate.class), rs.getString("notes"),
                            rs.getObject("inv_lot_id", UUID.class), rs.getString("inv_lot_code"),
                            rs.getObject("inv_ledger_id", UUID.class), rs.getBigDecimal("quantity_used"),
                            rs.getString("uom_code"),
                            readPpeJson(rs.getString("ppe_json_text")),
                            rs.getBigDecimal("rei_hours"),
                            reentryOffset,
                            isReiActive(reentryOffset, now),
                            rs.getObject("product_version_id", UUID.class),
                            rs.getString("moa_group"),
                            null);
                },
                farmId, zoneId);
        LocalDate today = LocalDate.now(zone(farmId));
        return new TreatmentListDto(holdOn(farmId, zoneId, today).map(Hold::phiUntilDate).orElse(null), all);
    }

    public static Timestamp computeReentryAllowedAt(Timestamp appliedAt, BigDecimal reiHours) {
        if (appliedAt == null || reiHours == null) return null;
        long seconds = reiHours.multiply(BigDecimal.valueOf(3600)).setScale(0, java.math.RoundingMode.CEILING).longValue();
        return Timestamp.from(appliedAt.toInstant().plusSeconds(seconds));
    }

    public static boolean isReiActive(OffsetDateTime reentryAllowedAt, Instant now) {
        return reentryAllowedAt != null && now.isBefore(reentryAllowedAt.toInstant());
    }

    private String writePpeJson(Map<String, Boolean> ppe) {
        if (ppe == null) return null;
        try {
            return objectMapper.writeValueAsString(ppe);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid ppeChecklist");
        }
    }

    private Map<String, Boolean> readPpeJson(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, PPE_TYPE);
        } catch (Exception e) {
            return null;
        }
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
