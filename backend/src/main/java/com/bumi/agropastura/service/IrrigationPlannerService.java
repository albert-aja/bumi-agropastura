package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.bumi.agropastura.dto.ApiDtos.CandidateLineDto;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.entity.IrrigationLine;
import com.bumi.agropastura.entity.IrrigationPlan;
import com.bumi.agropastura.entity.WaterBalanceSnapshot;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.entity.ZoneIrrigationLine;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.IrrigationLineMapper;
import com.bumi.agropastura.mapper.IrrigationPlanMapper;
import com.bumi.agropastura.mapper.LockMapper;
import com.bumi.agropastura.mapper.ZoneIrrigationLineMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Generates and refreshes advisory 'suggested' irrigation plans from accepted water balance snapshots,
 * and computes candidate line durations for display. Never commands pumps or valves.
 */
@Service
@RequiredArgsConstructor
public class IrrigationPlannerService {

    static final String STATUS_SUGGESTED = "suggested";
    static final String STATUS_PENDING = "pending_approval";
    static final String STATUS_PLANNED = "planned";
    static final String STATUS_REJECTED = "rejected";
    static final String STATUS_SUPERSEDED = "superseded";
    static final String SOURCE_SYSTEM = "system_suggested";

    private final IrrigationPlanMapper plans;
    private final IrrigationLineMapper lines;
    private final ZoneIrrigationLineMapper zoneLines;
    private final FarmMapper farms;
    private final ConfigResolver configs;
    private final LockMapper locks;
    private final Clock clock;

    /**
     * Suggest or refresh an advisory irrigation plan for {@code snap.snapshotDate + 1 day}.
     * Must run inside the same transaction as the accepted snapshot insert.
     */
    @Transactional
    public UUID suggestFromSnapshot(Zone zone, WaterBalanceSnapshot snap) {
        if (snap == null || !"accepted".equals(snap.getAcceptanceStatus())) return null;
        LocalDate farmToday = LocalDate.now(clock.withZone(ZoneId.of(farms.selectById(zone.getFarmId()).getTimezone())));
        LocalDate planDate = snap.getSnapshotDate().plusDays(1);
        if (planDate.isBefore(farmToday)) return null;

        locks.lock("plan:" + zone.getId() + ":" + planDate);

        BigDecimal recommendedMm = readDecimal(snap.getOutputs(), "recommendedIrrigationMm");
        boolean cutoff = snap.getActiveFlagsJson() != null
                && Boolean.TRUE.equals(snap.getActiveFlagsJson().get("irrigationCutoff"));

        List<IrrigationPlan> existing = plans.selectList(new LambdaQueryWrapper<IrrigationPlan>()
                .eq(IrrigationPlan::getZoneId, zone.getId())
                .eq(IrrigationPlan::getPlanDate, planDate));

        IrrigationPlan liveSuggestion = existing.stream()
                .filter(p -> STATUS_SUGGESTED.equals(p.getStatus()))
                .findFirst().orElse(null);

        OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);

        // Deficit cleared or zone entered harvest cutoff: retire untouched suggestion without replacement.
        if (cutoff || recommendedMm == null || recommendedMm.signum() <= 0) {
            if (liveSuggestion != null) {
                plans.update(null, new LambdaUpdateWrapper<IrrigationPlan>()
                        .set(IrrigationPlan::getStatus, STATUS_SUPERSEDED)
                        .set(IrrigationPlan::getSupersededAt, now)
                        .set(IrrigationPlan::getReplaceReason, cutoff ? "harvest_cutoff" : "deficit_cleared")
                        .eq(IrrigationPlan::getId, liveSuggestion.getId())
                        .eq(IrrigationPlan::getStatus, STATUS_SUGGESTED));
            }
            return null;
        }

        BigDecimal depth = recommendedMm.setScale(2, RoundingMode.HALF_UP);
        if (depth.signum() <= 0) return null;

        // Do not suggest on top of an active or pending plan.
        boolean hasPlannedOrPending = existing.stream()
                .anyMatch(p -> STATUS_PLANNED.equals(p.getStatus()) || STATUS_PENDING.equals(p.getStatus()));
        if (hasPlannedOrPending) return null;

        // Do not recreate a suggestion already rejected for this snapshot or with >= recommended depth on this date.
        boolean alreadyRejected = existing.stream().anyMatch(p ->
                STATUS_REJECTED.equals(p.getStatus())
                        && (snap.getId().equals(p.getSourceSnapshotId())
                        || (p.getPlannedDepthMm() != null && p.getPlannedDepthMm().compareTo(depth) >= 0)));
        if (alreadyRejected) return null;

        List<ZoneIrrigationLine> linked = zoneLines.selectList(new LambdaQueryWrapper<ZoneIrrigationLine>()
                .eq(ZoneIrrigationLine::getZoneId, zone.getId()));
        UUID defaultLineId = linked.size() == 1 ? linked.getFirst().getIrrigationLineId() : null;

        if (liveSuggestion != null) {
            if (liveSuggestion.getPlannedDepthMm() != null
                    && liveSuggestion.getPlannedDepthMm().compareTo(depth) == 0
                    && Objects.equals(liveSuggestion.getIrrigationLineId(), defaultLineId)) {
                return liveSuggestion.getId();
            }
            // Postgres partial unique index ux_irrigation_plans_live_suggestion is not DEFERRABLE:
            // 1. Mark old untouched 'suggested' row as 'superseded' first (clears the unique index slot).
            plans.update(null, new LambdaUpdateWrapper<IrrigationPlan>()
                    .set(IrrigationPlan::getStatus, STATUS_SUPERSEDED)
                    .set(IrrigationPlan::getSupersededAt, now)
                    .set(IrrigationPlan::getReplaceReason, "recalculated_water_balance")
                    .eq(IrrigationPlan::getId, liveSuggestion.getId())
                    .eq(IrrigationPlan::getStatus, STATUS_SUGGESTED));
        }

        // 2. Insert the new 'suggested' row (start_time & duration_min stay null to satisfy irrigation_plans_schedule_check).
        IrrigationPlan next = new IrrigationPlan();
        next.setFarmId(zone.getFarmId());
        next.setZoneId(zone.getId());
        next.setIrrigationLineId(defaultLineId);
        next.setPlanDate(planDate);
        next.setPlannedDepthMm(depth);
        next.setStatus(STATUS_SUGGESTED);
        next.setSource(SOURCE_SYSTEM);
        next.setSourceSnapshotId(snap.getId());
        next.setNote("Suggested from water balance " + snap.getSnapshotDate());
        plans.insert(next);

        // 3. Backfill superseded_by_plan_id on the old row within the same transaction.
        if (liveSuggestion != null) {
            plans.update(null, new LambdaUpdateWrapper<IrrigationPlan>()
                    .set(IrrigationPlan::getSupersededByPlanId, next.getId())
                    .eq(IrrigationPlan::getId, liveSuggestion.getId())
                    .eq(IrrigationPlan::getStatus, STATUS_SUPERSEDED)
                    .isNull(IrrigationPlan::getSupersededByPlanId));
        }

        return next.getId();
    }

    /** Candidate irrigation lines linked to the zone with standalone estimated duration (min) for {@code depthMm}. */
    public List<CandidateLineDto> candidateLines(UUID farmId, UUID zoneId, LocalDate planDate,
                                                 BigDecimal areaM2, BigDecimal depthMm) {
        List<ZoneIrrigationLine> linked = zoneLines.selectList(new LambdaQueryWrapper<ZoneIrrigationLine>()
                .eq(ZoneIrrigationLine::getZoneId, zoneId));
        if (linked.isEmpty()) return List.of();

        BigDecimal efficiency = resolveEfficiency(farmId, planDate);
        List<CandidateLineDto> result = new ArrayList<>();
        for (ZoneIrrigationLine zl : linked) {
            IrrigationLine line = lines.selectById(zl.getIrrigationLineId());
            if (line == null || !farmId.equals(line.getFarmId())) continue;
            BigDecimal flow = line.getFlowRateLMin();
            BigDecimal estimatedMin = null;
            if (flow != null && flow.signum() > 0 && areaM2 != null && areaM2.signum() > 0
                    && depthMm != null && depthMm.signum() > 0 && efficiency != null && efficiency.signum() > 0) {
                // volume_L = depth_mm * area_m2; duration_min = volume_L / (flow_L_min * eta)
                estimatedMin = depthMm.multiply(areaM2)
                        .divide(flow.multiply(efficiency), 1, RoundingMode.HALF_UP);
            }
            result.add(new CandidateLineDto(line.getId(), line.getCode(), flow, estimatedMin));
        }
        return result;
    }

    private BigDecimal resolveEfficiency(UUID farmId, LocalDate planDate) {
        try {
            CalcConfigVersion cfg = configs.resolveForFarm("water_balance", planDate, farmId);
            if (cfg != null && cfg.getConfig() != null
                    && cfg.getConfig().get("irrigation_application_efficiency") instanceof Number n) {
                return BigDecimal.valueOf(n.doubleValue());
            }
        } catch (RuntimeException ignored) {
            // Missing config leaves duration null rather than guessing an efficiency.
        }
        return null;
    }

    private static BigDecimal readDecimal(Map<String, Object> outputs, String key) {
        if (outputs == null) return null;
        Object raw = outputs.get(key);
        if (raw instanceof BigDecimal bd) return bd;
        if (raw instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) ? BigDecimal.valueOf(d) : null;
        }
        return null;
    }
}
