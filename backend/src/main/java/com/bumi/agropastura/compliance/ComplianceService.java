package com.bumi.agropastura.compliance;

import com.bumi.agropastura.compliance.ComplianceDtos.ComplianceConflictDto;
import com.bumi.agropastura.compliance.ComplianceDtos.ComplianceConflictsResponseDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only aggregator uniting PHI harvest conflicts, retroactive PHI/withdrawal holds,
 * veterinary/aquaculture withdrawal windows, quarantined trace lots, and inventory lot holds.
 * Never mutates records or auto-releases any hold.
 */
@Service
@RequiredArgsConstructor
public class ComplianceService {

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final ModuleConfigService modules;

    public ComplianceConflictsResponseDto listConflicts(
            UUID farmId,
            Set<String> effectiveScopes,
            String type,
            String status,
            LocalDate from,
            LocalDate to,
            int limit,
            int offset
    ) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        int safeOffset = Math.max(0, offset);

        ZoneId tz = farmZone(farmId);
        LocalDate today = LocalDate.now(tz);

        Farm farm = farms.selectById(farmId);
        UUID orgId = farm == null ? null : farm.getOrganizationId();
        boolean modCrop = orgId == null || modules.isEnabled(orgId, "crop_plantation");
        boolean modLivestock = orgId == null || modules.isEnabled(orgId, "livestock");
        boolean modAqua = orgId == null || modules.isEnabled(orgId, "aquaculture");
        boolean modInventory = orgId == null || modules.isEnabled(orgId, "inventory");

        boolean allowAll = effectiveScopes.contains("all") || effectiveScopes.contains("compliance");
        boolean allowCrop = modCrop && (allowAll || effectiveScopes.contains("crop"));
        boolean allowLivestock = modLivestock && (allowAll || effectiveScopes.contains("livestock"));
        boolean allowAqua = modAqua && (allowAll || effectiveScopes.contains("aquaculture"));
        boolean allowInventory = modInventory && (allowAll || effectiveScopes.contains("inventory"));
        boolean allowLots = allowAll || allowCrop || allowLivestock || allowAqua
                || effectiveScopes.contains("post_production") || effectiveScopes.contains("commerce");

        List<ComplianceConflictDto> all = new ArrayList<>();

        if (allowCrop) {
            all.addAll(loadPhiConflicts(farmId));
        }
        if (allowLivestock) {
            all.addAll(loadHerdQuarantines(farmId));
            all.addAll(loadLivestockWithdrawals(farmId, today));
        }
        if (allowAqua) {
            all.addAll(loadAquaWithdrawals(farmId, today));
        }
        if (allowLots) {
            all.addAll(loadQuarantinedTraceLots(farmId, allowAqua));
        }
        if (allowInventory) {
            all.addAll(loadInventoryLotHolds(farmId));
        }

        String typeFilter = blankToNull(type);
        String statusFilter = blankToNull(status);

        List<ComplianceConflictDto> filtered = all.stream()
                .filter(item -> typeFilter == null || item.conflictType().equalsIgnoreCase(typeFilter))
                .filter(item -> statusFilter == null || item.status().equalsIgnoreCase(statusFilter))
                .filter(item -> matchesDateRange(item, from, to, tz))
                .sorted(Comparator.comparing(ComplianceConflictDto::recordedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        int total = filtered.size();
        int start = Math.min(safeOffset, total);
        int end = Math.min(start + safeLimit, total);
        return new ComplianceConflictsResponseDto(filtered.subList(start, end), total, safeLimit, safeOffset);
    }

    private List<ComplianceConflictDto> loadPhiConflicts(UUID farmId) {
        return jdbc.query(
                "select c.id, c.zone_id, z.code as zone_code, c.detected_on, c.created_at,"
                        + " t.product_name, t.phi_until_date,"
                        + " tl.lot_code as trace_lot_code, tl.quarantine_released_at,"
                        + " il.lot_code as inv_lot_code"
                        + " from compliance_conflicts c"
                        + " join zones z on z.id = c.zone_id and z.farm_id = c.farm_id"
                        + " join crop_treatments t on t.id = c.treatment_id and t.farm_id = c.farm_id"
                        + " left join trace_lots tl on tl.farm_id = c.farm_id"
                        + "   and tl.origin_domain = 'crop' and tl.origin_entity_id = c.harvest_report_id"
                        + " left join lateral ("
                        + "   select l.lot_code from inv_lot_trace_links x"
                        + "   join inv_lots l on l.id = x.inv_lot_id"
                        + "   where x.trace_lot_id = tl.id and x.farm_id = c.farm_id"
                        + "   order by x.created_at desc limit 1"
                        + " ) il on true"
                        + " where c.farm_id = ?"
                        + " order by c.created_at desc",
                (rs, i) -> {
                    String detectedOnMode = rs.getString("detected_on");
                    String conflictType = "treatment".equals(detectedOnMode)
                            ? "RETROACTIVE_PHI_CONFLICT"
                            : "PHI_CONFLICT_ON_HARVEST";
                    OffsetDateTime releasedAt = rs.getObject("quarantine_released_at", OffsetDateTime.class);
                    OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
                    return new ComplianceConflictDto(
                            rs.getObject("id", UUID.class),
                            conflictType,
                            "compliance_conflicts",
                            "crop",
                            releasedAt != null ? "resolved" : "active",
                            "zone",
                            rs.getObject("zone_id", UUID.class),
                            rs.getString("zone_code"),
                            conflictType,
                            rs.getString("product_name"),
                            createdAt != null ? createdAt.toLocalDate() : null,
                            rs.getObject("phi_until_date", LocalDate.class),
                            releasedAt,
                            rs.getString("trace_lot_code"),
                            rs.getString("inv_lot_code"),
                            createdAt);
                },
                farmId);
    }

    private List<ComplianceConflictDto> loadHerdQuarantines(UUID farmId) {
        return jdbc.query(
                "select q.id, q.group_id, g.code as group_code, q.reason, q.starts_at, q.released_at"
                        + " from quarantine_holds q"
                        + " join animal_groups g on g.id = q.group_id and g.farm_id = q.farm_id"
                        + " where q.farm_id = ?"
                        + " order by q.starts_at desc",
                (rs, i) -> {
                    OffsetDateTime startsAt = rs.getObject("starts_at", OffsetDateTime.class);
                    OffsetDateTime releasedAt = rs.getObject("released_at", OffsetDateTime.class);
                    return new ComplianceConflictDto(
                            rs.getObject("id", UUID.class),
                            "QUARANTINE_HOLD",
                            "quarantine_holds",
                            "livestock",
                            releasedAt != null ? "resolved" : "active",
                            "animal_group",
                            rs.getObject("group_id", UUID.class),
                            rs.getString("group_code"),
                            "QUARANTINE_HOLD",
                            rs.getString("reason"),
                            startsAt != null ? startsAt.toLocalDate() : null,
                            null,
                            releasedAt,
                            null,
                            null,
                            startsAt);
                },
                farmId);
    }

    private List<ComplianceConflictDto> loadLivestockWithdrawals(UUID farmId, LocalDate today) {
        return jdbc.query(
                "select e.id, e.group_id, g.code as group_code, e.item, e.withdrawal_days,"
                        + " (e.observed_at at time zone f.timezone)::date as applied_date,"
                        + " e.observed_at"
                        + " from livestock_events e"
                        + " join farms f on f.id = e.farm_id"
                        + " join animal_groups g on g.id = e.group_id and g.farm_id = e.farm_id"
                        + " where e.farm_id = ?"
                        + "   and e.event_type in ('treatment', 'vaccination')"
                        + "   and coalesce(e.withdrawal_days, 0) > 0"
                        + " order by e.observed_at desc",
                (rs, i) -> {
                    LocalDate applied = rs.getObject("applied_date", LocalDate.class);
                    int days = rs.getInt("withdrawal_days");
                    LocalDate holdUntil = applied != null ? applied.plusDays(days) : null;
                    boolean active = holdUntil != null && !holdUntil.isBefore(today);
                    OffsetDateTime observedAt = rs.getObject("observed_at", OffsetDateTime.class);
                    return new ComplianceConflictDto(
                            rs.getObject("id", UUID.class),
                            "WITHDRAWAL_HOLD_ACTIVE",
                            "livestock_events",
                            "livestock",
                            active ? "active" : "resolved",
                            "animal_group",
                            rs.getObject("group_id", UUID.class),
                            rs.getString("group_code"),
                            "WITHDRAWAL_HOLD_ACTIVE",
                            rs.getString("item"),
                            applied,
                            holdUntil,
                            null,
                            null,
                            null,
                            observedAt);
                },
                farmId);
    }

    private List<ComplianceConflictDto> loadAquaWithdrawals(UUID farmId, LocalDate today) {
        return jdbc.query(
                "select c.id, c.code, c.status, c.withdrawal_until_date, c.created_at,"
                        + " tl.lot_code as trace_lot_code"
                        + " from aqua_cohorts c"
                        + " left join trace_lots tl on tl.id = c.origin_lot_id and tl.farm_id = c.farm_id"
                        + " where c.farm_id = ?"
                        + "   and (c.withdrawal_until_date is not null or c.status = 'quarantined')"
                        + " order by c.created_at desc",
                (rs, i) -> {
                    String cohortStatus = rs.getString("status");
                    LocalDate until = rs.getObject("withdrawal_until_date", LocalDate.class);
                    boolean active = "quarantined".equals(cohortStatus)
                            || (until != null && !until.isBefore(today));
                    OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
                    String reasonCode = "quarantined".equals(cohortStatus)
                            ? "QUARANTINE_HOLD"
                            : "WITHDRAWAL_HOLD_ACTIVE";
                    return new ComplianceConflictDto(
                            rs.getObject("id", UUID.class),
                            reasonCode,
                            "aqua_cohorts",
                            "aquaculture",
                            active ? "active" : "resolved",
                            "aqua_cohort",
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            reasonCode,
                            null,
                            createdAt != null ? createdAt.toLocalDate() : null,
                            until,
                            null,
                            rs.getString("trace_lot_code"),
                            null,
                            createdAt);
                },
                farmId);
    }

    private List<ComplianceConflictDto> loadQuarantinedTraceLots(UUID farmId, boolean allowAqua) {
        return jdbc.query(
                "select tl.id, tl.lot_code, tl.origin_domain, tl.status,"
                        + " tl.quarantine_reason, tl.quarantine_release_reason,"
                        + " tl.quarantine_released_at, tl.harvested_on, tl.created_at,"
                        + " il.lot_code as inv_lot_code"
                        + " from trace_lots tl"
                        + " left join lateral ("
                        + "   select l.lot_code from inv_lot_trace_links x"
                        + "   join inv_lots l on l.id = x.inv_lot_id"
                        + "   where x.trace_lot_id = tl.id and x.farm_id = tl.farm_id"
                        + "   order by x.created_at desc limit 1"
                        + " ) il on true"
                        + " where tl.farm_id = ?"
                        + "   and (tl.status = 'quarantined' or tl.quarantine_reason is not null)"
                        + (allowAqua ? "" : " and tl.origin_domain <> 'aquaculture'")
                        + " order by tl.created_at desc",
                (rs, i) -> {
                    String status = rs.getString("status");
                    String reason = rs.getString("quarantine_reason");
                    String code = (reason != null && !reason.isBlank()) ? reason : "QUARANTINE_HOLD";
                    OffsetDateTime releasedAt = rs.getObject("quarantine_released_at", OffsetDateTime.class);
                    OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
                    LocalDate harvestedOn = rs.getObject("harvested_on", LocalDate.class);
                    return new ComplianceConflictDto(
                            rs.getObject("id", UUID.class),
                            code,
                            "trace_lots",
                            rs.getString("origin_domain"),
                            "quarantined".equals(status) ? "active" : "resolved",
                            "trace_lot",
                            rs.getObject("id", UUID.class),
                            rs.getString("lot_code"),
                            code,
                            rs.getString("quarantine_release_reason"),
                            harvestedOn != null ? harvestedOn : (createdAt != null ? createdAt.toLocalDate() : null),
                            null,
                            releasedAt,
                            rs.getString("lot_code"),
                            rs.getString("inv_lot_code"),
                            createdAt);
                },
                farmId);
    }

    private List<ComplianceConflictDto> loadInventoryLotHolds(UUID farmId) {
        return jdbc.query(
                "select h.id, h.lot_id, l.lot_code, h.reason, h.reason_code, h.created_at,"
                        + " (select h2.action from inv_lot_hold_events h2"
                        + "  where h2.lot_id = h.lot_id and h2.farm_id = h.farm_id"
                        + "  order by h2.created_at desc, h2.id desc limit 1) as latest_action,"
                        + " (select h2.created_at from inv_lot_hold_events h2"
                        + "  where h2.lot_id = h.lot_id and h2.farm_id = h.farm_id and h2.action = 'release'"
                        + "    and h2.created_at >= h.created_at"
                        + "  order by h2.created_at asc, h2.id asc limit 1) as released_at,"
                        + " tl.lot_code as trace_lot_code"
                        + " from inv_lot_hold_events h"
                        + " join inv_lots l on l.id = h.lot_id and l.farm_id = h.farm_id"
                        + " left join lateral ("
                        + "   select t.lot_code from inv_lot_trace_links x"
                        + "   join trace_lots t on t.id = x.trace_lot_id"
                        + "   where x.inv_lot_id = h.lot_id and x.farm_id = h.farm_id"
                        + "   order by x.created_at desc limit 1"
                        + " ) tl on true"
                        + " where h.farm_id = ? and h.action = 'hold'"
                        + " order by h.created_at desc",
                (rs, i) -> {
                    String reasonCode = rs.getString("reason_code");
                    String code = (reasonCode != null && !reasonCode.isBlank()) ? reasonCode : "MANUAL_HOLD";
                    String latestAction = rs.getString("latest_action");
                    OffsetDateTime releasedAt = rs.getObject("released_at", OffsetDateTime.class);
                    OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
                    boolean active = "hold".equals(latestAction) && releasedAt == null;
                    return new ComplianceConflictDto(
                            rs.getObject("id", UUID.class),
                            code,
                            "inv_lot_hold_events",
                            "inventory",
                            active ? "active" : "resolved",
                            "inv_lot",
                            rs.getObject("lot_id", UUID.class),
                            rs.getString("lot_code"),
                            code,
                            rs.getString("reason"),
                            createdAt != null ? createdAt.toLocalDate() : null,
                            null,
                            releasedAt,
                            rs.getString("trace_lot_code"),
                            rs.getString("lot_code"),
                            createdAt);
                },
                farmId);
    }

    private static boolean matchesDateRange(ComplianceConflictDto item, LocalDate from, LocalDate to, ZoneId tz) {
        if (from == null && to == null) return true;
        LocalDate ref = item.detectedOn() != null
                ? item.detectedOn()
                : (item.recordedAt() != null ? item.recordedAt().atZoneSameInstant(tz).toLocalDate() : null);
        if (ref == null) return false;
        if (from != null && ref.isBefore(from)) return false;
        if (to != null && ref.isAfter(to)) return false;
        return true;
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ZoneId farmZone(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null || farm.getTimezone() == null || farm.getTimezone().isBlank()) {
            return ZoneId.of("UTC");
        }
        return ZoneId.of(farm.getTimezone());
    }
}
