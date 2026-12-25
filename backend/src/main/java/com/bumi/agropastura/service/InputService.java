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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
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

    /** The zone's current revision of that day, or null. */
    public FieldReading current(UUID zoneId, LocalDate date) {
        return readings.selectOne(new LambdaQueryWrapper<FieldReading>()
                .eq(FieldReading::getZoneId, zoneId).eq(FieldReading::getReadingDate, date)
                .eq(FieldReading::getIsCurrent, true));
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
        }
        ZoneId tz = ZoneId.of(farms.selectById(zone.getFarmId()).getTimezone());
        if (r.startedAt() != null && !r.eventDate().equals(r.startedAt().atZoneSameInstant(tz).toLocalDate()))
            throw new IllegalArgumentException("startedAt must fall on eventDate in the farm's time zone");
        IrrigationEvent e = new IrrigationEvent();
        e.setFarmId(zone.getFarmId());
        e.setZoneId(zone.getId());
        e.setIrrigationLineId(r.irrigationLineId());
        e.setPlanId(r.planId());
        e.setEventDate(r.eventDate());
        e.setStartedAt(r.startedAt());
        e.setDurationMin(r.durationMin());
        e.setVolumeL(r.volumeL());
        e.setSource(r.source());
        e.setQuality(r.quality());
        e.setIsVoided(false);
        e.setRecordedBy(userId);
        events.insert(e);
        lateData(zone, r.eventDate());
        Instant end = r.startedAt() == null ? null : LineDayResolver.end(e);
        if (end != null && end.isAfter(r.eventDate().plusDays(1).atStartOfDay(tz).toInstant()))
            lateData(zone, r.eventDate().plusDays(1)); // the zone meter of the next day saw the part after midnight
        if (r.durationMin().signum() > 0) sharingZones(zone, line, tz, r.eventDate(), end);
        if (r.durationMin().signum() > 0) lineRecalc.eventSaved(zone.getFarmId(), tz, r.irrigationLineId(), r.eventDate(), end);
        return e.getId();
    }

    @Transactional
    public UUID savePlan(Zone zone, IrrigationPlanRequest r, UUID userId) {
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
        p.setStatus("planned");
        p.setNote(r.note());
        p.setCreatedBy(userId);
        plans.insert(p);
        lateData(zone, r.planDate());
        if (r.plannedDepthMm().signum() > 0) checkCapacity(zone.getFarmId(), r);
        return p.getId();
    }

    /** The farm's planned day changed, and the next one when the plan runs past midnight. A past day is not checked. */
    private void checkCapacity(UUID farmId, IrrigationPlanRequest r) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(farms.selectById(farmId).getTimezone())));
        boolean overnight = r.startTime() != null
                && r.startTime().toSecondOfDay() / 60.0 + r.durationMin().doubleValue() > 1440;
        for (LocalDate d = r.planDate(); !d.isAfter(overnight ? r.planDate().plusDays(1) : r.planDate()); d = d.plusDays(1)) {
            if (!d.isBefore(today))
                jobQueue.enqueue(new JobRequest(farmId, "hydraulics.capacity", "farm", farmId, d, d, "late_data"));
        }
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
