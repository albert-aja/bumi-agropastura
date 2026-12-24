package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Input;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Input.Line;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Input.Reading;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.LineAttributeService;
import com.bumi.agropastura.platform.ZoneAttributeService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Resolves the inputs only water_balance@2 reads: versioned water parameters, zone and line attributes, the carried
 * surface depletion and telemetry features. Nothing is defaulted: what is not known stays null and the module decides.
 */
@Component
@RequiredArgsConstructor
class WaterBalanceV2Resolver {

    /** Records one run_input_refs row. */
    interface Refs {
        void add(String type, UUID id, Map<String, Object> detail);
    }

    /**
     * @param checkedLines lines with irrigation the zone meter checks, because hydraulics.line does not judge it
     * @param coveredLines lines of the day whose irrigation was checked here or judged by hydraulics.line
     * @param soleLine     the one line whose whole flow the zone meter measured (HydraulicsLineService.Coverage), or null
     */
    record Resolved(WaterBalanceV2Input input, Map<String, Object> provenance, Set<UUID> checkedLines,
                    Set<UUID> coveredLines, UUID soleLine) {}

    private record LinkedLine(IrrigationLine line, double share, IrrigationLineAttributeVersion attributes) {
        /** @param flowMinutes minutes of full line flow the zone got: minutes times its running share (LineDayResolver) */
        double litres(double flowMinutes) {
            return line.getFlowRateLMin().doubleValue() * flowMinutes;
        }
    }

    private record Feature(long id, Double sum, Double mean, boolean measured) {}

    private final FarmMapper farms;
    private final FieldReadingMapper readings;
    private final IrrigationLineMapper lines;
    private final ZoneIrrigationLineMapper zoneLines;
    private final CropWaterParamVersionMapper cropParams;
    private final SoilWaterParamVersionMapper soilParams;
    private final ZoneAttributeService zoneAttributes;
    private final LineAttributeService lineAttributes;
    private final HydraulicsLineService hydraulics;
    private final LineDayResolver lineDays;
    private final JdbcTemplate jdbc;

    Resolved resolve(RunService.ZoneDay day, Map<String, Object> c, Refs refs) {
        Zone zone = day.zone();
        LocalDate date = day.date();
        FieldReading rd = day.reading();
        Farm farm = farms.selectById(zone.getFarmId());
        ZoneId tz = ZoneId.of(farm.getTimezone());
        Instant from = date.atStartOfDay(tz).toInstant(), to = date.plusDays(1).atStartOfDay(tz).toInstant();
        SortedSet<Long> featureIds = new TreeSet<>();

        // ---- versioned parameters
        CropWaterParamVersion cp = cropParams.selectOne(new LambdaQueryWrapper<CropWaterParamVersion>()
                .eq(CropWaterParamVersion::getCropProfileId, day.crop().getCropProfileId())
                .le(CropWaterParamVersion::getEffectiveFrom, date)
                .orderByDesc(CropWaterParamVersion::getEffectiveFrom).last("limit 1"));
        if (cp != null) refs.add("crop_water_param_version", cp.getId(), Map.of("effectiveFrom", cp.getEffectiveFrom().toString()));
        Map<?, ?> crop = cp == null ? Map.of() : cp.getParams();
        Map<?, ?> stage = crop.get("stages") instanceof Map<?, ?> s && s.get(day.stage()) instanceof Map<?, ?> m ? m : Map.of();

        SoilWaterParamVersion sp = soilParams.selectOne(new LambdaQueryWrapper<SoilWaterParamVersion>()
                .eq(SoilWaterParamVersion::getSoilProfileId, day.soil().getSoilProfileId())
                .le(SoilWaterParamVersion::getEffectiveFrom, date)
                .orderByDesc(SoilWaterParamVersion::getEffectiveFrom).last("limit 1"));
        if (sp != null) refs.add("soil_water_param_version", sp.getId(), Map.of("effectiveFrom", sp.getEffectiveFrom().toString()));

        ZoneAttributeVersion za = zoneAttributes.resolve(zone.getId(), date).orElse(null);
        if (za != null) refs.add("zone_attribute_version", za.getId(), Map.of("effectiveFrom", za.getEffectiveFrom().toString()));

        Map<UUID, LinkedLine> linked = new LinkedHashMap<>();
        for (ZoneIrrigationLine zl : zoneLines.selectList(new LambdaQueryWrapper<ZoneIrrigationLine>()
                .eq(ZoneIrrigationLine::getZoneId, zone.getId()).orderByAsc(ZoneIrrigationLine::getIrrigationLineId))) {
            IrrigationLineAttributeVersion la = lineAttributes.resolve(zl.getIrrigationLineId(), date).orElse(null);
            if (la != null) refs.add("irrigation_line_attribute_version", la.getId(),
                    Map.of("effectiveFrom", la.getEffectiveFrom().toString()));
            linked.put(zl.getIrrigationLineId(), new LinkedLine(lines.selectById(zl.getIrrigationLineId()),
                    zl.getAllocationFraction().doubleValue(), la));
        }

        // ---- irrigation: a zone meter wins over event volumes, which win over line flow * minutes * running share
        List<IrrigationEvent> events = day.events();
        Feature volume = zoneMeterFeature(zone, "volume_l", from, to);
        Feature flow = zoneMeterFeature(zone, "flow_l_min", from, to);
        Double meterL = null;
        if (volume != null && volume.measured() && volume.sum() != null) {
            meterL = volume.sum();
            featureIds.add(volume.id());
        } else if (flow != null && flow.measured() && flow.mean() != null) {
            meterL = flow.mean() * Duration.between(from, to).toMinutes();
            featureIds.add(flow.id());
        }
        double eventL = 0;
        Map<UUID, IrrigationEvent> others = new TreeMap<>(); // of other zones on the same line: they decide the running share
        if (meterL == null) for (IrrigationEvent e : events) {
            LinkedLine l = linked.get(e.getIrrigationLineId());
            if (e.getVolumeL() != null) eventL += e.getVolumeL().doubleValue();
            else if (l != null) eventL += l.litres(flowMinutes(l, e, date, tz, others));
            else throw new RunFailure("irrigation event " + e.getId()
                    + " uses a line that is not linked to the zone and has no metered volume");
        }
        Double actualL = meterL != null ? meterL : events.isEmpty() ? null : (Double) eventL;

        // the clog/leak check: hydraulics.line judges what it can, the zone meter checks the rest
        // (both with the minutes that ran on this day: a zone meter's volume ends at midnight too)
        List<HydraulicsLineService.ZoneRun> ran = meterL == null ? List.of() : hydraulics.zoneRuns(zone.getId(), date, tz);
        boolean checkable = !ran.isEmpty() && ran.stream().allMatch(r -> linked.containsKey(r.event().getIrrigationLineId()));
        boolean deferred = false;
        double byLineL = 0, restL = 0, faultyL = 0;
        Set<UUID> checkedLines = Set.of(), coveredLines = Set.of();
        UUID soleLine = null;
        if (checkable) {
            HydraulicsLineService.Coverage cover = hydraulics.coverage(zone.getId(), ran, date, tz);
            byLineL = cover.litres();
            cover.others().forEach(e -> others.put(e.getId(), e));
            // an open irrigation on a line with a diagnosed fault is not checked: a second alert would report the same fault
            for (HydraulicsLineService.ZoneRun r : cover.open()) {
                UUID line = r.event().getIrrigationLineId();
                double litres = linked.get(line).litres(r.minutes());
                if (cover.faulty().contains(line)) faultyL += litres;
                else restL += litres;
            }
            checkedLines = new TreeSet<>(cover.openLines());
            checkedLines.removeAll(cover.faulty());
            coveredLines = cover.coveredLines();
            soleLine = cover.soleLine();
            deferred = restL <= 0;
            for (HydraulicsLineService.ZoneRun r : ran) if (!date.equals(r.event().getEventDate()))
                refs.add("irrigation_event", r.event().getId(), Map.of("role", "runs_past_midnight"));
        }

        others.keySet().forEach(id -> refs.add("irrigation_event", id, Map.of("role", "same_line_other_zone")));

        // lines that ran: those of the logged events, else (meter only) any line of the zone
        Set<UUID> used = new LinkedHashSet<>();
        events.forEach(e -> used.add(e.getIrrigationLineId()));
        if (used.isEmpty()) used.addAll(linked.keySet());

        // ---- soil moisture at the end of the day and of the day before
        double window = RunService.num(c, "sensor_eod_window_h");
        Reading sensor = sensor(zone, rd, to, window, featureIds);
        LocalDate before = date.minusDays(1);
        FieldReading rdBefore = readings.selectOne(new LambdaQueryWrapper<FieldReading>()
                .eq(FieldReading::getZoneId, zone.getId()).eq(FieldReading::getReadingDate, before)
                .eq(FieldReading::getIsCurrent, true));
        Reading sensorBefore = sensor(zone, rdBefore, from, window, featureIds);
        if (rdBefore != null && sensorBefore != null && rdBefore.getSoilMoistureMm() != null) {
            refs.add("field_reading", rdBefore.getId(), Map.of("revision", rdBefore.getRevision(), "role", "previous_day_soil_moisture"));
        }

        // ---- opening: De and its f_w only carry over from yesterday itself; after a gap they are unknown
        WaterBalanceSnapshot prev = day.previous();
        boolean yesterday = prev != null && prev.getSnapshotDate().equals(before);
        Double deOpen = yesterday ? d(prev.getSurfaceDepletionCloseMm()) : null;
        if (deOpen != null && "baseline".equals(day.openingBasis())) {
            refs.add("prior_snapshot", prev.getId(), Map.of("snapshotDate", before.toString(), "role", "surface_depletion"));
        }
        String basis = "previous_snapshot".equals(day.openingBasis()) && prev != null
                && !Integer.valueOf(2).equals(prev.getModuleVersion()) ? "v1_snapshot" : day.openingBasis();

        WaterBalanceV2Input in = WaterBalanceV2Input.builder()
                .calcDate(date).stage(day.stage()).irrigationCutoff(day.cutoff())
                .areaM2(zone.getAreaM2().doubleValue()).latitudeDeg(d(farm.getLatitude()))
                .rainfall(rd == null ? null : new Reading(d(rd.getRainfallMm()), rd.getRainfallQuality(), rd.getRainfallSource()))
                .et0(rd == null ? null : new Reading(d(rd.getEt0Mm()), rd.getEt0Quality(), rd.getEt0Source()))
                .tempMax(rd == null ? null : new Reading(d(rd.getTempMaxC()), rd.getTempMaxQuality(), rd.getTempMaxSource()))
                .tempMin(rd == null ? null : new Reading(d(rd.getTempMinC()), rd.getTempMinQuality(), rd.getTempMinSource()))
                .rhMean(rd == null ? null : new Reading(d(rd.getRhMeanPct()), rd.getRhMeanQuality(), rd.getRhMeanSource()))
                .et0Forecast(rd == null ? null
                        : new Reading(d(rd.getEt0ForecastMm()), rd.getEt0ForecastQuality(), rd.getEt0ForecastSource()))
                .sensor(sensor).sensorPrevious(sensorBefore)
                .openingMm(day.openingMm()).openingBasis(basis).openingGapDays(day.openingGapDays())
                .surfaceDepletionOpenMm(deOpen)
                .wettedFractionOpen(yesterday ? d(prev.getSurfaceWettedFraction()) : null)
                .fieldCapacityMm(day.soil().getFieldCapacityMm().doubleValue())
                .wiltingPointMm(day.soil().getWiltingPointMm().doubleValue())
                .maxDailyDrainageMm(day.soil().getMaxDailyDrainageRateMm().doubleValue())
                .depletionFraction(day.soil().getReadilyAvailableFraction().doubleValue())
                .runoffFactor(day.soil().getRunoffFactor().doubleValue())
                .rewMm(sp == null ? null : d(sp.getRewMm())).tewMm(sp == null ? null : d(sp.getTewMm()))
                .kc(day.kc()).kcb(number(stage, "kcb")).kcMax(number(crop, "kc_max"))
                .heatThresholdC(day.heatThresholdC())
                .alphaHeat(cropOrConfig(crop, c, "alpha_heat")).alphaExp(cropOrConfig(crop, c, "alpha_exp"))
                .interceptionCapacityMm(number(crop, "interception_capacity_mm"))
                .ksCritical(cropOrConfig(stage, c, "ks_critical")).targetFraction(cropOrConfig(stage, c, "target_fraction"))
                .ecThresholdDsM(number(crop, "ec_e_threshold_ds_m"))
                .exposureIndex(za == null ? null : d(za.getExposureIndex())).fCover(za == null ? null : d(za.getFCover()))
                .plannedIrrigationMm(day.plannedMm())
                .actualIrrigationMm(actualL == null ? null : actualL / zone.getAreaM2().doubleValue()) // L/m2 = mm
                .actualIrrigationSource(meterL != null ? "zone_meter" : events.isEmpty() ? null : "irrigation_events")
                .zoneMeterDataMissing(meterL == null && (volume != null || flow != null || zoneMeterAttached(zone, from, to)))
                .wettedFraction(wettedFraction(used, linked)).waterEcDsM(waterEc(linked))
                .lines(linked.values().stream().map(l -> new Line(l.line().getId(), l.line().getCode(),
                        l.line().getFlowRateLMin().doubleValue())).toList())
                .meteredVolumeL(meterL) // only a zone meter: a typed event volume is no measurement to check against
                .lineCoveredVolumeL(checkable ? (Double) byLineL : null)
                .expectedVolumeL(checkable ? (Double) restL : null).faultyLineVolumeL(checkable ? (Double) faultyL : null).deferredToLine(deferred)
                .irrigationEfficiency(RunService.num(c, "irrigation_application_efficiency"))
                .planDeviationFraction(RunService.num(c, "plan_deviation_fraction"))
                .maxOpeningGapDays((int) RunService.num(c, "max_opening_gap_days"))
                .qLow(RunService.num(c, "q_low")).qHigh(RunService.num(c, "q_high"))
                .dropToleranceMm(RunService.num(c, "drop_tolerance_mm"))
                .build();
        return new Resolved(in, Map.of("telemetryFeatureIds", List.copyOf(featureIds)), checkedLines, coveredLines, soleLine);
    }

    /** Minutes of full line flow of the whole event, which is booked on its own date; it may run into the next day. */
    private double flowMinutes(LinkedLine l, IrrigationEvent e, LocalDate date, ZoneId tz, Map<UUID, IrrigationEvent> others) {
        Double sum = null;
        for (LocalDate d : List.of(date, date.plusDays(1))) {
            LineDayResolver.FlowDay day = lineDays.flowMinutes(l.line(), d, tz);
            Double minutes = day.minutes().get(e.getId());
            if (minutes == null) continue;
            sum = sum == null ? minutes : (Double) (sum + minutes);
            day.events().stream().filter(o -> !o.getZoneId().equals(e.getZoneId())).forEach(o -> others.put(o.getId(), o));
        }
        return sum != null ? sum : e.getDurationMin().doubleValue() * l.share();
    }

    /** f_w of the widest wetting line that ran; unknown as soon as one of them is unknown. */
    private static Double wettedFraction(Set<UUID> used, Map<UUID, LinkedLine> linked) {
        Double widest = null;
        for (UUID id : used) {
            LinkedLine l = linked.get(id);
            if (l == null || l.attributes() == null || l.attributes().getWettedFraction() == null) return null;
            double f = l.attributes().getWettedFraction().doubleValue();
            widest = widest == null ? f : Math.max(widest, f);
        }
        return widest;
    }

    /** The saltiest tested water among the zone's lines (conservative: one recommendation serves every line). */
    private static Double waterEc(Map<UUID, LinkedLine> linked) {
        return linked.values().stream().map(LinkedLine::attributes).filter(Objects::nonNull)
                .map(IrrigationLineAttributeVersion::getWaterEcDsM).filter(Objects::nonNull)
                .map(BigDecimal::doubleValue).max(Double::compare).orElse(null);
    }

    /** An entered value wins (it is a person's end-of-day reading or correction), else the probe's last hour(s). */
    private Reading sensor(Zone zone, FieldReading rd, Instant dayEnd, double windowHours, Set<Long> featureIds) {
        if (rd != null && rd.getSoilMoistureMm() != null) {
            return new Reading(d(rd.getSoilMoistureMm()), rd.getSoilMoistureQuality(), rd.getSoilMoistureSource());
        }
        return jdbc.query("""
                select id, mean_value from telemetry_features
                where farm_id = ? and subject_type = 'zone' and subject_id = ? and channel = 'soil_moisture_mm'
                  and period_type = 'hour' and is_current and quality = 'measured' and mean_value is not null
                  and period_start >= ? and period_end <= ?
                order by period_start desc limit 1""", (rs, i) -> {
            featureIds.add(rs.getLong("id"));
            return new Reading(rs.getBigDecimal("mean_value").doubleValue(), "measured", "telemetry_features");
        }, zone.getFarmId(), zone.getId(), Timestamp.from(dayEnd.minus(Duration.ofMinutes(Math.round(windowHours * 60)))),
                Timestamp.from(dayEnd)).stream().findFirst().orElse(null);
    }

    /** The zone's daily flow-meter feature; one that a device attached as line_meter contributed to is not a zone meter. */
    // expected_count = 0: a back-dated move took the device away; the row only voids the old value, there was no meter.
    private Feature zoneMeterFeature(Zone zone, String channel, Instant from, Instant to) {
        return jdbc.query("""
                select f.id, f.sum_value, f.mean_value, f.quality from telemetry_features f
                where f.farm_id = ? and f.subject_type = 'zone' and f.subject_id = ? and f.channel = ?
                  and f.period_type = 'day' and f.is_current and f.period_start = ? and f.expected_count > 0
                  and not exists (select 1 from device_attachments a where a.target_type = 'zone' and a.target_id = f.subject_id
                                  and a.meter_role = 'line_meter' and a.device_id = any(f.device_ids)
                                  and a.valid_during && tstzrange(?, ?))""",
                (rs, i) -> new Feature(rs.getLong("id"), d(rs.getBigDecimal("sum_value")), d(rs.getBigDecimal("mean_value")),
                        "measured".equals(rs.getString("quality"))),
                zone.getFarmId(), zone.getId(), channel, Timestamp.from(from), Timestamp.from(from), Timestamp.from(to))
                .stream().findFirst().orElse(null);
    }

    /** A working zone meter was mounted that day, also when its daily value is not aggregated yet. */
    private boolean zoneMeterAttached(Zone zone, Instant from, Instant to) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from device_attachments a join devices d on d.id = a.device_id
                  where a.target_type = 'zone' and a.target_id = ? and a.meter_role = 'zone_meter' and d.status = 'active'
                    and a.valid_during && tstzrange(?, ?))""", Boolean.class,
                zone.getId(), Timestamp.from(from), Timestamp.from(to)));
    }

    private static Double number(Map<?, ?> m, String key) {
        return m.get(key) instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
    }

    private static double cropOrConfig(Map<?, ?> crop, Map<String, Object> config, String key) {
        Double own = number(crop, key);
        return own != null ? own : RunService.num(config, key);
    }

    private static Double d(BigDecimal b) {
        return b == null ? null : b.doubleValue();
    }
}
