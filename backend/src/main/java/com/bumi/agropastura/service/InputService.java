package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.bumi.agropastura.dto.ApiDtos.*;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.LineRecalcService;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/** Actual operational state (readings, events, plans, baselines). Never touches calculated state. */
@Service
@RequiredArgsConstructor
public class InputService {

    private final FieldReadingMapper readings;
    private final IrrigationEventMapper events;
    private final IrrigationPlanMapper plans;
    private final IrrigationLineMapper lines;
    private final StorageBaselineMapper baselines;
    private final CalculationRunMapper runs;
    private final JobQueue jobQueue;
    private final FarmMapper farms;
    private final LineRecalcService lineRecalc;
    private final LineDayResolver lineDays;
    private final ZoneMapper zones;
    private final ConfigResolver configs;
    private final IrrigationPlannerService planner;
    private final Clock clock;

    /** A correction creates a new revision; the old one stays (is_current=false) so past runs stay explainable. */
    @Transactional
    public UUID saveReading(Zone zone, ReadingRequest r, UUID userId) {
        consistent("rainfall", r.rainfallMm(), r.rainfallQuality());
        consistent("temp_max", r.tempMaxC(), r.tempMaxQuality());
        consistent("et0", r.et0Mm(), r.et0Quality());
        if (r.soilMoistureQuality() != null) consistent("soil_moisture", r.soilMoistureMm(), r.soilMoistureQuality());
        else if (r.soilMoistureMm() != null) throw new IllegalArgumentException("soil_moisture value needs a quality");
        if (r.soilMoistureMm() != null && r.soilMoistureSource() == null)
            throw new IllegalArgumentException("soil_moisture value needs a source");
        optional("temp_min", r.tempMinC(), r.tempMinSource(), r.tempMinQuality());
        optional("rh_mean", r.rhMeanPct(), r.rhMeanSource(), r.rhMeanQuality());
        optional("et0_forecast", r.et0ForecastMm(), r.et0ForecastSource(), r.et0ForecastQuality());

        readings.lock(lockKey(zone.getId(), r.readingDate()));
        FieldReading old = current(zone.getId(), r.readingDate());
        int revision = 1;
        if (old != null) {
            revision = old.getRevision() + 1;
            readings.update(null, new LambdaUpdateWrapper<FieldReading>()
                    .set(FieldReading::getIsCurrent, false).eq(FieldReading::getId, old.getId()));
        }
        FieldReading n = new FieldReading();
        n.setFarmId(zone.getFarmId());
        n.setZoneId(zone.getId());
        n.setReadingDate(r.readingDate());
        n.setRevision(revision);
        n.setIsCurrent(true);
        // a field left empty does not erase an imported weather value: it can only be replaced
        boolean imported = old != null && imported(r.rainfallQuality(), old.getRainfallSource(), old.getRainfallQuality());
        n.setRainfallMm(imported ? old.getRainfallMm() : r.rainfallMm());
        n.setRainfallSource(imported ? old.getRainfallSource() : r.rainfallSource());
        n.setRainfallQuality(imported ? old.getRainfallQuality() : r.rainfallQuality());
        imported = old != null && imported(r.tempMaxQuality(), old.getTempMaxSource(), old.getTempMaxQuality());
        n.setTempMaxC(imported ? old.getTempMaxC() : r.tempMaxC());
        n.setTempMaxSource(imported ? old.getTempMaxSource() : r.tempMaxSource());
        n.setTempMaxQuality(imported ? old.getTempMaxQuality() : r.tempMaxQuality());
        imported = old != null && imported(r.et0Quality(), old.getEt0Source(), old.getEt0Quality());
        n.setEt0Mm(imported ? old.getEt0Mm() : r.et0Mm());
        n.setEt0Source(imported ? old.getEt0Source() : r.et0Source());
        n.setEt0Quality(imported ? old.getEt0Quality() : r.et0Quality());
        n.setSoilMoistureMm(r.soilMoistureMm());
        n.setSoilMoistureSource(r.soilMoistureSource());
        n.setSoilMoistureQuality(r.soilMoistureQuality());
        // a group the client did not send keeps the previous revision's values
        boolean keep = r.tempMinQuality() == null && old != null;
        n.setTempMinC(keep ? old.getTempMinC() : r.tempMinC());
        n.setTempMinSource(keep ? old.getTempMinSource() : r.tempMinSource());
        n.setTempMinQuality(keep ? old.getTempMinQuality() : r.tempMinQuality());
        keep = r.rhMeanQuality() == null && old != null;
        n.setRhMeanPct(keep ? old.getRhMeanPct() : r.rhMeanPct());
        n.setRhMeanSource(keep ? old.getRhMeanSource() : r.rhMeanSource());
        n.setRhMeanQuality(keep ? old.getRhMeanQuality() : r.rhMeanQuality());
        keep = r.et0ForecastQuality() == null && old != null;
        n.setEt0ForecastMm(keep ? old.getEt0ForecastMm() : r.et0ForecastMm());
        n.setEt0ForecastSource(keep ? old.getEt0ForecastSource() : r.et0ForecastSource());
        n.setEt0ForecastQuality(keep ? old.getEt0ForecastQuality() : r.et0ForecastQuality());
        if (n.getTempMinC() != null && n.getTempMaxC() != null && n.getTempMinC().compareTo(n.getTempMaxC()) > 0)
            throw new IllegalArgumentException(r.tempMinQuality() == null
                    ? "temp_max is below the temp_min already stored for this day (" + n.getTempMinC()
                            + "); correct or clear temp_min too"
                    : "temp_min must not be above temp_max");
        n.setRecordedBy(userId);
        readings.insert(n);
        lateData(zone, r.readingDate());
        return n.getId();
    }

    private static boolean imported(String incoming, String oldSource, String oldQuality) {
        return "missing".equals(incoming) && "weather_api".equals(oldSource) && "imported".equals(oldQuality);
    }

    /** The current revision of that day for every zone of the farm that has one. */
    public List<FieldReading> currentForFarm(UUID farmId, LocalDate date) {
        return readings.selectList(new LambdaQueryWrapper<FieldReading>()
                .apply("zone_id in (select id from zones where farm_id = {0})", farmId)
                .eq(FieldReading::getReadingDate, date)
                .eq(FieldReading::getIsCurrent, true));
    }

    /** The zone's current revision of that day, or null. */
    public FieldReading current(UUID zoneId, LocalDate date) {
        return readings.selectOne(new LambdaQueryWrapper<FieldReading>()
                .eq(FieldReading::getZoneId, zoneId).eq(FieldReading::getReadingDate, date)
                .eq(FieldReading::getIsCurrent, true));
    }

    public List<IrrigationPlanDto> plans(UUID farmId, boolean upcoming) {
        return plans(farmId, upcoming, null);
    }

    public List<IrrigationPlanDto> plans(UUID farmId, boolean upcoming, String status) {
        return plansPage(farmId, upcoming, status,
                com.bumi.agropastura.dto.PageResponse.MAX_LIMIT, 0).items();
    }

    /** Fetch plans matching any of the given statuses in one list query (no separate count query). */
    public List<IrrigationPlanDto> plansByStatuses(UUID farmId, boolean upcoming, List<String> statuses) {
        if (statuses == null || statuses.isEmpty()) return List.of();
        var query = new LambdaQueryWrapper<IrrigationPlan>()
                .eq(IrrigationPlan::getFarmId, farmId)
                .in(IrrigationPlan::getStatus, statuses);
        if (upcoming) {
            LocalDate day = today(farmId);
            query.ge(IrrigationPlan::getPlanDate, day)
                    .orderByAsc(IrrigationPlan::getPlanDate, IrrigationPlan::getStartTime);
        } else {
            query.orderByDesc(IrrigationPlan::getPlanDate);
        }
        List<IrrigationPlan> rows = plans.selectList(query
                .orderByDesc(IrrigationPlan::getCreatedAt)
                .orderByDesc(IrrigationPlan::getId)
                .last("limit " + com.bumi.agropastura.dto.PageResponse.MAX_LIMIT));
        return toPlanDtos(farmId, rows);
    }

    public com.bumi.agropastura.dto.PageResponse<IrrigationPlanDto> plansPage(
            UUID farmId, boolean upcoming, String status, int limit, int offset) {
        int safeLimit = com.bumi.agropastura.dto.PageResponse.clampLimit(limit);
        int safeOffset = com.bumi.agropastura.dto.PageResponse.clampOffset(offset);
        var countQuery = new LambdaQueryWrapper<IrrigationPlan>().eq(IrrigationPlan::getFarmId, farmId);
        var query = new LambdaQueryWrapper<IrrigationPlan>().eq(IrrigationPlan::getFarmId, farmId);
        if (status != null && !status.isBlank()) {
            countQuery.eq(IrrigationPlan::getStatus, status.trim());
            query.eq(IrrigationPlan::getStatus, status.trim());
        }
        if (upcoming) {
            LocalDate day = today(farmId);
            if (status == null || status.isBlank()) {
                countQuery.eq(IrrigationPlan::getStatus, "planned");
                query.eq(IrrigationPlan::getStatus, "planned");
            }
            countQuery.ge(IrrigationPlan::getPlanDate, day);
            query.ge(IrrigationPlan::getPlanDate, day)
                    .orderByAsc(IrrigationPlan::getPlanDate, IrrigationPlan::getStartTime);
        } else {
            query.orderByDesc(IrrigationPlan::getPlanDate);
        }
        Long totalObj = plans.selectCount(countQuery);
        long total = totalObj == null ? 0L : totalObj;
        List<IrrigationPlan> rows = plans.selectList(query
                .orderByDesc(IrrigationPlan::getCreatedAt)
                .orderByDesc(IrrigationPlan::getId)
                .last("limit " + safeLimit + " offset " + safeOffset));
        return com.bumi.agropastura.dto.PageResponse.of(toPlanDtos(farmId, rows), safeLimit, safeOffset, total);
    }

    private List<IrrigationPlanDto> toPlanDtos(UUID farmId, List<IrrigationPlan> rows) {
        Map<UUID, BigDecimal> zoneAreas = new java.util.HashMap<>();
        if (!rows.isEmpty()) {
            zones.selectList(new LambdaQueryWrapper<Zone>().eq(Zone::getFarmId, farmId))
                    .forEach(z -> zoneAreas.put(z.getId(), z.getAreaM2()));
        }
        return rows.stream().map(p -> {
            BigDecimal area = zoneAreas.computeIfAbsent(p.getZoneId(), id -> {
                Zone z = zones.selectById(id);
                return z == null ? null : z.getAreaM2();
            });
            List<CandidateLineDto> candidates = ("suggested".equals(p.getStatus()) || "pending_approval".equals(p.getStatus()))
                    ? planner.candidateLines(farmId, p.getZoneId(), p.getPlanDate(), area, p.getPlannedDepthMm())
                    : List.of();
            return new IrrigationPlanDto(
                    p.getId(), p.getZoneId(), p.getIrrigationLineId(), p.getPlanDate(),
                    p.getPlannedDepthMm(), p.getStartTime(), p.getDurationMin(), p.getStatus(),
                    p.getSource() == null ? "manual" : p.getSource(), p.getSourceSnapshotId(),
                    p.getNote(), p.getApprovedBy(), p.getApprovedAt(),
                    p.getRejectedBy(), p.getRejectedAt(), p.getRejectReason(),
                    p.getCancelledBy(), p.getCancelledAt(), p.getCancelReason(),
                    p.getSupersededByPlanId(), p.getSupersededBy(), p.getSupersededAt(),
                    p.getReplaceReason(), candidates);
        }).toList();
    }

    public List<IrrigationEventDto> events(UUID farmId) {
        return events.selectList(new LambdaQueryWrapper<IrrigationEvent>()
                        .eq(IrrigationEvent::getFarmId, farmId)
                        .eq(IrrigationEvent::getIsVoided, false)
                        .orderByDesc(IrrigationEvent::getEventDate)
                        .orderByDesc(IrrigationEvent::getCreatedAt))
                .stream()
                .map(e -> new IrrigationEventDto(e.getId(), e.getZoneId(), e.getIrrigationLineId(), e.getPlanId(),
                        e.getEventDate(), e.getDurationMin(), e.getVolumeL(), e.getSource(), e.getQuality(),
                        Boolean.TRUE.equals(e.getIsVoided())))
                .toList();
    }

    public static String lockKey(UUID zoneId, LocalDate date) {
        return "reading:" + zoneId + ":" + date;
    }

    @Transactional
    public UUID saveEvent(Zone zone, IrrigationEventRequest r, UUID userId) {
        IrrigationLine line = lines.selectById(r.irrigationLineId());
        if (line == null || !line.getFarmId().equals(zone.getFarmId()))
            throw new IllegalArgumentException("irrigation line does not belong to the zone's farm");
        if (r.planId() != null) {
            IrrigationPlan p = plans.selectById(r.planId());
            if (p == null || !p.getZoneId().equals(zone.getId()))
                throw new IllegalArgumentException("plan does not belong to this zone");
            if ("cancelled".equals(p.getStatus()) || "rejected".equals(p.getStatus()) || "superseded".equals(p.getStatus()))
                throw new ConflictException("plan is " + p.getStatus());
        }
        ZoneId tz = ZoneId.of(farms.selectById(zone.getFarmId()).getTimezone());
        OffsetDateTime startedAt = eventStart(r, tz);
        IrrigationEvent e = new IrrigationEvent();
        e.setFarmId(zone.getFarmId());
        e.setZoneId(zone.getId());
        e.setIrrigationLineId(r.irrigationLineId());
        e.setPlanId(r.planId());
        e.setEventDate(r.eventDate());
        e.setStartedAt(startedAt);
        e.setDurationMin(r.durationMin());
        e.setVolumeL(r.volumeL());
        e.setSource(r.source());
        e.setQuality(r.quality());
        e.setIsVoided(false);
        e.setRecordedBy(userId);
        events.insert(e);
        lateData(zone, r.eventDate());
        Instant end = startedAt == null ? null : LineDayResolver.end(e);
        if (end != null && end.isAfter(r.eventDate().plusDays(1).atStartOfDay(tz).toInstant()))
            lateData(zone, r.eventDate().plusDays(1)); // the zone meter of the next day saw the part after midnight
        if (r.durationMin().signum() > 0) sharingZones(zone, line, tz, r.eventDate(), end);
        if (r.durationMin().signum() > 0) lineRecalc.eventSaved(zone.getFarmId(), tz, r.irrigationLineId(), r.eventDate(), end);
        return e.getId();
    }

    static OffsetDateTime eventStart(IrrigationEventRequest r, ZoneId tz) {
        if (r.startTime() != null) {
            if (r.startedAt() != null)
                throw new IllegalArgumentException("provide startTime or startedAt, not both");
            var local = r.eventDate().atTime(r.startTime());
            var offsets = tz.getRules().getValidOffsets(local);
            if (offsets.size() != 1)
                throw new IllegalArgumentException("startTime does not identify one instant in the farm's time zone");
            return local.atOffset(offsets.getFirst());
        }
        if (r.startedAt() != null && !r.eventDate().equals(r.startedAt().atZoneSameInstant(tz).toLocalDate()))
            throw new IllegalArgumentException("startedAt must fall on eventDate in the farm's time zone");
        return r.startedAt();
    }

    @Transactional
    public UUID savePlan(Zone zone, IrrigationPlanRequest r, UUID userId, boolean approvalRequired) {
        if (r.irrigationLineId() != null) {
            IrrigationLine line = lines.selectById(r.irrigationLineId());
            if (line == null || !line.getFarmId().equals(zone.getFarmId()))
                throw new IllegalArgumentException("irrigation line does not belong to the zone's farm");
        }
        if ((r.startTime() == null) != (r.durationMin() == null))
            throw new IllegalArgumentException("startTime and durationMin must be given together");
        if (r.startTime() != null && r.irrigationLineId() == null)
            throw new IllegalArgumentException("a plan with a start time needs an irrigation line");
        IrrigationPlan p = new IrrigationPlan();
        p.setFarmId(zone.getFarmId());
        p.setZoneId(zone.getId());
        p.setIrrigationLineId(r.irrigationLineId());
        p.setPlanDate(r.planDate());
        p.setPlannedDepthMm(r.plannedDepthMm());
        p.setStartTime(r.startTime());
        p.setDurationMin(r.durationMin());
        p.setStatus(approvalRequired ? "pending_approval" : "planned");
        p.setSource("manual");
        p.setNote(r.note());
        p.setCreatedBy(userId);
        plans.insert(p);
        if (!approvalRequired) {
            lateData(zone, r.planDate());
            if (r.plannedDepthMm().signum() > 0) checkCapacity(zone.getFarmId(), r);
        }
        return p.getId();
    }

    @Transactional
    public void approvePlan(UUID farmId, UUID planId, UUID userId) {
        int changed = plans.update(null, new LambdaUpdateWrapper<IrrigationPlan>()
                .set(IrrigationPlan::getStatus, "planned")
                .set(IrrigationPlan::getApprovedBy, userId)
                .set(IrrigationPlan::getApprovedAt, clock.instant().atOffset(ZoneOffset.UTC))
                .eq(IrrigationPlan::getId, planId)
                .eq(IrrigationPlan::getFarmId, farmId)
                .in(IrrigationPlan::getStatus, "suggested", "pending_approval"));
        IrrigationPlan p = plans.selectById(planId);
        if (p == null || !p.getFarmId().equals(farmId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "irrigation plan not found in this farm");
        if (changed == 0) throw new ConflictException("irrigation plan is already " + p.getStatus());
        Zone zone = zones.selectById(p.getZoneId());
        if (zone != null) lateData(zone, p.getPlanDate());
        LocalDate today = today(farmId);
        enqueueCapacity(farmId, plannedDays(p.getPlanDate(), p.getStartTime(), p.getDurationMin()).stream()
                .filter(d -> !d.isBefore(today)).toList());
    }

    /** suggested | pending_approval -> rejected, once: a second request gets 409. */
    @Transactional
    public void rejectPlan(UUID farmId, UUID planId, String reason, UUID userId) {
        if (reason == null || reason.isBlank())
            throw new IllegalArgumentException("reason is required to reject an irrigation plan");
        int changed = plans.update(null, new LambdaUpdateWrapper<IrrigationPlan>()
                .set(IrrigationPlan::getStatus, "rejected")
                .set(IrrigationPlan::getRejectedBy, userId)
                .set(IrrigationPlan::getRejectedAt, clock.instant().atOffset(ZoneOffset.UTC))
                .set(IrrigationPlan::getRejectReason, reason.strip())
                .eq(IrrigationPlan::getId, planId)
                .eq(IrrigationPlan::getFarmId, farmId)
                .in(IrrigationPlan::getStatus, "suggested", "pending_approval"));
        IrrigationPlan p = plans.selectById(planId);
        if (p == null || !p.getFarmId().equals(farmId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "irrigation plan not found in this farm");
        if (changed == 0) throw new ConflictException("irrigation plan is already " + p.getStatus());
    }

    /**
     * suggested | pending_approval | planned -> superseded, atomically creating a new 'planned' row linked by
     * superseded_by_plan_id. Transitions the old row first so ux_irrigation_plans_live_suggestion never collides.
     */
    @Transactional
    public UUID replacePlan(UUID farmId, UUID planId, IrrigationPlanReplaceRequest r, UUID userId) {
        if (r.reason() == null || r.reason().isBlank())
            throw new IllegalArgumentException("reason is required to replace an irrigation plan");
        if (r.irrigationLineId() != null) {
            IrrigationLine line = lines.selectById(r.irrigationLineId());
            if (line == null || !line.getFarmId().equals(farmId))
                throw new IllegalArgumentException("irrigation line does not belong to the zone's farm");
        }
        if ((r.startTime() == null) != (r.durationMin() == null))
            throw new IllegalArgumentException("startTime and durationMin must be given together");
        if (r.startTime() != null && r.irrigationLineId() == null)
            throw new IllegalArgumentException("a plan with a start time needs an irrigation line");

        IrrigationPlan existing = plans.selectById(planId);
        if (existing == null || !existing.getFarmId().equals(farmId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "irrigation plan not found in this farm");
        String oldStatus = existing.getStatus();

        OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
        // 1. Mark old row 'superseded' FIRST (frees ux_irrigation_plans_live_suggestion and locks the row).
        int changed = plans.update(null, new LambdaUpdateWrapper<IrrigationPlan>()
                .set(IrrigationPlan::getStatus, "superseded")
                .set(IrrigationPlan::getSupersededBy, userId)
                .set(IrrigationPlan::getSupersededAt, now)
                .set(IrrigationPlan::getReplaceReason, r.reason().strip())
                .eq(IrrigationPlan::getId, planId)
                .eq(IrrigationPlan::getFarmId, farmId)
                .in(IrrigationPlan::getStatus, "suggested", "pending_approval", "planned"));
        if (changed == 0) {
            IrrigationPlan latest = plans.selectById(planId);
            throw new ConflictException("irrigation plan is already " + (latest == null ? oldStatus : latest.getStatus()));
        }

        // 2. Insert the replacement 'planned' row (approved by the supervisor replacing it).
        IrrigationPlan replacement = new IrrigationPlan();
        replacement.setFarmId(farmId);
        replacement.setZoneId(existing.getZoneId());
        replacement.setIrrigationLineId(r.irrigationLineId());
        replacement.setPlanDate(r.planDate());
        replacement.setPlannedDepthMm(r.plannedDepthMm());
        replacement.setStartTime(r.startTime());
        replacement.setDurationMin(r.durationMin());
        replacement.setStatus("planned");
        replacement.setSource("manual");
        replacement.setNote(r.note());
        replacement.setCreatedBy(userId);
        replacement.setApprovedBy(userId);
        replacement.setApprovedAt(now);
        plans.insert(replacement);

        // 3. Backfill superseded_by_plan_id in the same transaction.
        plans.update(null, new LambdaUpdateWrapper<IrrigationPlan>()
                .set(IrrigationPlan::getSupersededByPlanId, replacement.getId())
                .eq(IrrigationPlan::getId, planId)
                .eq(IrrigationPlan::getStatus, "superseded")
                .isNull(IrrigationPlan::getSupersededByPlanId));

        // Recalculate water balance & capacity across union of old and new dates.
        Zone zone = zones.selectById(existing.getZoneId());
        if (zone != null) {
            lateData(zone, existing.getPlanDate());
            if (!existing.getPlanDate().equals(r.planDate())) lateData(zone, r.planDate());
        }
        LocalDate today = today(farmId);
        java.util.Set<LocalDate> capDays = new java.util.TreeSet<>();
        if ("planned".equals(oldStatus)) {
            capDays.addAll(cancelRecalcDays(plannedDays(existing.getPlanDate(), existing.getStartTime(), existing.getDurationMin()), today));
        }
        if (r.plannedDepthMm().signum() > 0) {
            plannedDays(r.planDate(), r.startTime(), r.durationMin()).stream()
                    .filter(d -> !d.isBefore(today))
                    .forEach(capDays::add);
        }
        enqueueCapacity(farmId, List.copyOf(capDays));
        return replacement.getId();
    }

    /**
     * planned -> cancelled. The conditional update makes concurrent requests safe: the second one waits for the row and then
     * matches nothing. The status change and the recalculation jobs commit together.
     */
    @Transactional
    public void cancelPlan(UUID farmId, UUID planId, String reason, UUID userId) {
        int changed = plans.update(null, new LambdaUpdateWrapper<IrrigationPlan>()
                .set(IrrigationPlan::getStatus, "cancelled")
                .set(IrrigationPlan::getCancelledBy, userId)
                .set(IrrigationPlan::getCancelledAt, clock.instant().atOffset(ZoneOffset.UTC))
                .set(IrrigationPlan::getCancelReason, reason == null || reason.isBlank() ? null : reason.strip())
                .eq(IrrigationPlan::getId, planId).eq(IrrigationPlan::getFarmId, farmId)
                .in(IrrigationPlan::getStatus, "planned", "pending_approval"));
        IrrigationPlan p = plans.selectById(planId);
        if (p == null || !p.getFarmId().equals(farmId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "irrigation plan not found in this farm");
        if (changed == 0) throw new ConflictException("irrigation plan is already " + p.getStatus());

        LocalDate today = today(farmId);
        enqueueCapacity(farmId, cancelRecalcDays(plannedDays(p.getPlanDate(), p.getStartTime(), p.getDurationMin()), today));
        boolean hasWaterRun = runs.selectCount(new LambdaQueryWrapper<CalculationRun>()
                .eq(CalculationRun::getZoneId, p.getZoneId()).eq(CalculationRun::getModule, "water_balance")
                .eq(CalculationRun::getCalcDate, p.getPlanDate())) > 0;
        if (hasWaterRun)
            jobQueue.enqueue(new JobRequest(farmId, "water_balance", "zone", p.getZoneId(), p.getPlanDate(), p.getPlanDate(),
                    "late_data"));
    }

    /** The farm's planned day changed, and the next one when the plan runs past midnight. A past day is not checked. */
    private void checkCapacity(UUID farmId, IrrigationPlanRequest r) {
        LocalDate today = today(farmId);
        enqueueCapacity(farmId, plannedDays(r.planDate(), r.startTime(), r.durationMin()).stream()
                .filter(d -> !d.isBefore(today)).toList());
    }

    private void enqueueCapacity(UUID farmId, List<LocalDate> days) {
        for (LocalDate d : days) jobQueue.enqueue(new JobRequest(farmId, "hydraulics.capacity", "farm", farmId, d, d, "late_data"));
    }

    private LocalDate today(UUID farmId) {
        return LocalDate.now(clock.withZone(ZoneId.of(farms.selectById(farmId).getTimezone())));
    }

    /** The farm-local days the plan occupies: its own, and the next when it runs past midnight. */
    static List<LocalDate> plannedDays(LocalDate planDate, LocalTime start, BigDecimal durationMin) {
        boolean overnight = start != null && start.toSecondOfDay() / 60.0 + durationMin.doubleValue() > 1440;
        return overnight ? List.of(planDate, planDate.plusDays(1)) : List.of(planDate);
    }

    /**
     * hydraulics.capacity skips a passed day, so a cancel recalculates today in its place: that run closes the alerts of
     * passed days.
     */
    static List<LocalDate> cancelRecalcDays(List<LocalDate> days, LocalDate today) {
        return days.stream().map(d -> d.isBefore(today) ? today : d).distinct().toList();
    }

    @Transactional
    public UUID saveBaseline(Zone zone, StorageBaselineRequest r, UUID userId) {
        StorageBaseline b = new StorageBaseline();
        b.setFarmId(zone.getFarmId());
        b.setZoneId(zone.getId());
        b.setAsOfDate(r.asOfDate());
        b.setStorageMm(r.storageMm());
        b.setSource(r.source());
        b.setQuality(r.quality());
        b.setRecordedBy(userId);
        baselines.insert(b);
        lateData(zone, r.asOfDate());
        return b.getId();
    }

    /** The running share of the other zones that used the line on these days changed, so their irrigation did too (version 2). */
    private void sharingZones(Zone zone, IrrigationLine line, ZoneId tz, LocalDate date, Instant endsAt) {
        LocalDate last = endsAt == null ? date : endsAt.minusNanos(1).atZone(tz).toLocalDate();
        for (LocalDate d = date; !d.isAfter(last); d = d.plusDays(1)) {
            for (IrrigationEvent o : lineDays.flowMinutes(line, d, tz).events()) {
                if (o.getZoneId().equals(zone.getId())) continue;
                Zone other = zones.selectById(o.getZoneId());
                // the day a zone meter saw it, and the day its volume is booked on
                for (LocalDate day : new TreeSet<>(List.of(d, o.getEventDate())))
                    if (configs.resolveForFarm("water_balance", day, zone.getFarmId()).getModuleVersion() == 2) lateData(other, day);
            }
        }
    }

    /** Input at or before a date that already has a run makes that run stale: queue a late_data recalculation. */
    private void lateData(Zone zone, LocalDate date) {
        boolean hasLaterRun = runs.selectCount(new LambdaQueryWrapper<CalculationRun>()
                .eq(CalculationRun::getZoneId, zone.getId()).eq(CalculationRun::getModule, "water_balance")
                .ge(CalculationRun::getCalcDate, date)) > 0;
        if (hasLaterRun)
            jobQueue.enqueue(new JobRequest(zone.getFarmId(), "water_balance", "zone", zone.getId(), date, date, "late_data"));
    }

    private static void optional(String name, BigDecimal value, String source, String quality) {
        if (quality == null) {
            if (value != null) throw new IllegalArgumentException(name + " value needs a quality");
            return;
        }
        consistent(name, value, quality);
        if (value != null && source == null) throw new IllegalArgumentException(name + " value needs a source");
    }

    private static void consistent(String name, BigDecimal value, String quality) {
        boolean missing = "missing".equals(quality);
        if (missing && value != null)
            throw new IllegalArgumentException(name + ": quality 'missing' must come with no value (send null, not 0)");
        if (!missing && value == null)
            throw new IllegalArgumentException(name + ": value is null so quality must be 'missing'");
    }
}
