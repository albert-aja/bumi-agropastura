package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.RunResultDto;
import com.bumi.agropastura.dto.ApiDtos.SnapshotDto;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.TraceEntry;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.engine.alert.AlertLifecycle.*;
import com.bumi.agropastura.engine.modules.water.WaterBalanceInput;
import com.bumi.agropastura.engine.modules.water.WaterBalanceModule;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Load -> resolve inputs -> run engine -> persist (append-only run + refs + snapshot + alert actions).
 * Authorization is the caller's job (controller uses FarmAccessGuard before calling).
 */
@Service
@RequiredArgsConstructor
public class RunService {

    static final String MODULE = "water_balance";
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final ZoneMapper zones;
    private final SoilProfileVersionMapper soilVersions;
    private final CropProfileVersionMapper cropVersions;
    private final ConfigResolver configResolver;
    private final ModuleRegistry registry;
    private final BatchMapper batches;
    private final FieldReadingMapper readings;
    private final IrrigationPlanMapper plans;
    private final IrrigationEventMapper events;
    private final IrrigationLineMapper lines;
    private final ZoneIrrigationLineMapper zoneLines;
    private final StorageBaselineMapper baselines;
    private final CalculationRunMapper runs;
    private final RunInputRefMapper refs;
    private final WaterBalanceSnapshotMapper snapshots;
    private final AnomalyAlertMapper alerts;
    private final AlertTransitionMapper transitions;
    private final LockMapper locks;
    private final SpatialQueryDao spatialDao;
    private final CalculationEngine engine;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    /** Idempotent: same (farm, key) returns the original outcome and creates nothing new. */
    public RunResultDto run(Zone zone, LocalDate date, String idempotencyKey, UUID requestedBy) {
        try {
            return tx.execute(s -> doRun(zone, date, idempotencyKey, requestedBy));
        } catch (DuplicateKeyException race) {
            // concurrent request with the same key committed first
            CalculationRun existing = findByKey(zone.getFarmId(), idempotencyKey);
            if (existing == null) throw race;
            return replay(existing, zone);
        }
    }

    private RunResultDto doRun(Zone zone, LocalDate date, String key, UUID requestedBy) {
        locks.lock(zone.getId().toString());

        CalculationRun existing = findByKey(zone.getFarmId(), key);
        if (existing != null) {
            if (!existing.getZoneId().equals(zone.getId()) || !existing.getCalcDate().equals(date)) {
                throw new IllegalArgumentException("idempotency key already used for a different zone/date");
            }
            return replay(existing, zone);
        }

        CalcConfigVersion cfg = configResolver.resolve(MODULE, date);
        if (registry.find(MODULE, cfg.getModuleVersion()).isEmpty()) {
            throw new IllegalStateException("unregistered module version: " + MODULE + "@" + cfg.getModuleVersion());
        }

        CalculationRun prevRun = runs.selectOne(new LambdaQueryWrapper<CalculationRun>()
                .eq(CalculationRun::getZoneId, zone.getId()).eq(CalculationRun::getCalcDate, date)
                .orderByDesc(CalculationRun::getFinishedAt).last("limit 1"));

        CalculationRun run = new CalculationRun();
        run.setFarmId(zone.getFarmId());
        run.setZoneId(zone.getId());
        run.setCalcDate(date);
        run.setModule(MODULE);
        run.setCalcConfigVersionId(cfg.getId());
        run.setModuleVersion(cfg.getModuleVersion());
        run.setSubjectType("zone");
        run.setSubjectId(zone.getId());
        run.setIdempotencyKey(key);
        run.setSupersedesRunId(prevRun == null ? null : prevRun.getId());
        run.setRequestedBy(requestedBy);

        List<RunInputRef> refList = new ArrayList<>();
        refList.add(ref(run, "calc_config_version", cfg.getId(), Map.of("version", cfg.getVersion())));

        WaterBalanceInput in;
        try {
            in = resolve(zone, date, cfg, run, refList);
        } catch (RunFailure f) {
            run.setStatus("failed");
            run.setErrorDetail(f.getMessage());
            runs.insert(run);
            refList.forEach(refs::insert);
            return new RunResultDto(run.getId(), "failed", false, f.getMessage(), run.getSupersedesRunId(), null,
                    openAlerts(zone.getId()));
        }

        WaterBalanceModule module = new WaterBalanceModule(in);
        CalculationContext ctx = engine.run(module, module.newContext());
        WaterBalanceModule.Result res = module.resultOf(ctx);

        run.setStatus(res.accepted() ? "completed" : "incomplete");
        runs.insert(run);
        refList.forEach(refs::insert);

        WaterBalanceSnapshot snap = new WaterBalanceSnapshot();
        snap.setRunId(run.getId());
        snap.setFarmId(zone.getFarmId());
        snap.setZoneId(zone.getId());
        snap.setSnapshotDate(date);
        snap.setAcceptanceStatus(res.acceptance());
        snap.setOpeningMm(bd(res.openingMm()));
        snap.setClosingMm(bd(res.closingMm()));
        snap.setWaterStatus(res.waterStatus());
        snap.setPlannedIrrigationMm(bd(res.plannedIrrigationMm()));
        snap.setActualIrrigationMm(bd(res.actualIrrigationMm()));
        snap.setEffectiveIrrigationMm(bd(res.effectiveIrrigationMm()));
        snap.setInputs(json.convertValue(in, MAP));
        snap.setOutputs(res.outputs());
        snap.setCompleteness(res.completeness());
        snap.setActiveFlagsJson(res.flags());
        snap.setCalculationTraceJson(ctx.trace().stream().map(t -> traceMap(t)).toList());
        snapshots.insert(snap); // DB trigger decides is_latest_accepted

        applyAlertPlan(zone, date, run, AlertLifecycle.plan(liveAlerts(zone.getId()), ctx.alerts(), res.accepted()));

        return new RunResultDto(run.getId(), run.getStatus(), false, null, run.getSupersedesRunId(),
                toDto(snapshots.selectById(snap.getId())), openAlerts(zone.getId()));
    }

    // ------------------------------------------------------------------ input resolution

    @SuppressWarnings("unchecked")
    private WaterBalanceInput resolve(Zone zone, LocalDate date, CalcConfigVersion cfg, CalculationRun run,
                                      List<RunInputRef> refList) {
        SoilProfileVersion soil = soilVersions.selectById(zone.getSoilProfileVersionId());
        refList.add(ref(run, "soil_profile_version", soil.getId(), Map.of("version", soil.getVersion())));
        spatialDao.findZoneVersionIdForDate(zone.getFarmId(), zone.getId(), date)
                .ifPresent(sfvId -> refList.add(ref(run, "spatial_feature_version", sfvId, Map.of())));

        Batch batch = batches.selectOne(new LambdaQueryWrapper<Batch>()
                .eq(Batch::getZoneId, zone.getId()).eq(Batch::getSubareaKey, "").eq(Batch::getStatus, "active")
                .le(Batch::getStartDate, date).and(w -> w.isNull(Batch::getEndDate).or().gt(Batch::getEndDate, date)));
        if (batch == null) throw new RunFailure("no active whole-zone batch on " + date);
        refList.add(ref(run, "batch", batch.getId(), Map.of("stage", batch.getStage())));

        CropProfileVersion crop = cropVersions.selectById(batch.getCropProfileVersionId());
        refList.add(ref(run, "crop_profile_version", crop.getId(), Map.of("version", crop.getVersion())));
        Object stages = crop.getParams().get("stages");
        Object stageObj = stages instanceof Map<?, ?> m ? m.get(batch.getStage()) : null;
        if (!(stageObj instanceof Map<?, ?> stage) || !(stage.get("kc") instanceof Number kc)) {
            throw new RunFailure("crop profile version has no kc for stage '" + batch.getStage() + "'");
        }
        boolean cutoff = Boolean.TRUE.equals(stage.get("irrigation_cutoff"));
        Double heat = crop.getParams().get("heat_threshold_c") instanceof Number n ? n.doubleValue() : null;

        Map<String, Object> c = cfg.getConfig();
        Set<String> required = new HashSet<>();
        if (c.get("required_inputs") instanceof List<?> l) l.forEach(o -> required.add(String.valueOf(o)));

        FieldReading rd = readings.selectOne(new LambdaQueryWrapper<FieldReading>()
                .eq(FieldReading::getZoneId, zone.getId()).eq(FieldReading::getReadingDate, date)
                .eq(FieldReading::getIsCurrent, true));
        if (rd != null) refList.add(ref(run, "field_reading", rd.getId(), Map.of("revision", rd.getRevision())));

        // planned irrigation (reference only)
        List<IrrigationPlan> planRows = plans.selectList(new LambdaQueryWrapper<IrrigationPlan>()
                .eq(IrrigationPlan::getZoneId, zone.getId()).eq(IrrigationPlan::getPlanDate, date)
                .eq(IrrigationPlan::getStatus, "planned"));
        Double plannedMm = null;
        if (!planRows.isEmpty()) {
            plannedMm = planRows.stream().map(IrrigationPlan::getPlannedDepthMm).reduce(BigDecimal.ZERO, BigDecimal::add)
                    .doubleValue();
            planRows.forEach(p -> refList.add(ref(run, "irrigation_plan", p.getId(), Map.of())));
        }

        // actual irrigation (logged events). metered volume wins; otherwise line flow * minutes * zone share.
        List<IrrigationEvent> ev = events.selectList(new LambdaQueryWrapper<IrrigationEvent>()
                .eq(IrrigationEvent::getZoneId, zone.getId()).eq(IrrigationEvent::getEventDate, date)
                .eq(IrrigationEvent::getIsVoided, false));
        Double actualMm = null;
        if (!ev.isEmpty()) {
            double litres = 0;
            for (IrrigationEvent e : ev) {
                if (e.getVolumeL() != null) {
                    litres += e.getVolumeL().doubleValue();
                } else {
                    IrrigationLine line = lines.selectById(e.getIrrigationLineId());
                    ZoneIrrigationLine zl = zoneLines.selectOne(new LambdaQueryWrapper<ZoneIrrigationLine>()
                            .eq(ZoneIrrigationLine::getZoneId, zone.getId())
                            .eq(ZoneIrrigationLine::getIrrigationLineId, e.getIrrigationLineId()));
                    if (zl == null) throw new RunFailure("irrigation event " + e.getId()
                            + " uses a line that is not linked to the zone and has no metered volume");
                    litres += line.getFlowRateLMin().doubleValue() * e.getDurationMin().doubleValue()
                            * zl.getAllocationFraction().doubleValue();
                }
                refList.add(ref(run, "irrigation_event", e.getId(), Map.of()));
            }
            actualMm = litres / zone.getAreaM2().doubleValue(); // L/m2 = mm
        }

        // opening storage: later of (latest accepted snapshot + 1 day) and latest baseline
        WaterBalanceSnapshot prev = snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getZoneId, zone.getId()).eq(WaterBalanceSnapshot::getIsLatestAccepted, true)
                .lt(WaterBalanceSnapshot::getSnapshotDate, date)
                .orderByDesc(WaterBalanceSnapshot::getSnapshotDate).last("limit 1"));
        StorageBaseline base = baselines.selectOne(new LambdaQueryWrapper<StorageBaseline>()
                .eq(StorageBaseline::getZoneId, zone.getId()).le(StorageBaseline::getAsOfDate, date)
                .orderByDesc(StorageBaseline::getAsOfDate).last("limit 1"));
        LocalDate prevEff = prev == null ? null : prev.getSnapshotDate().plusDays(1);
        Double opening = null;
        String basis = null;
        LocalDate effective = null;
        if (base != null && (prevEff == null || !base.getAsOfDate().isBefore(prevEff))) {
            opening = base.getStorageMm().doubleValue();
            basis = "baseline";
            effective = base.getAsOfDate();
            refList.add(ref(run, "storage_baseline", base.getId(), Map.of("asOfDate", base.getAsOfDate().toString())));
        } else if (prev != null) {
            opening = prev.getClosingMm().doubleValue();
            basis = "previous_snapshot";
            effective = prevEff;
            refList.add(ref(run, "prior_snapshot", prev.getId(), Map.of("snapshotDate", prev.getSnapshotDate().toString())));
        }
        Integer gap = effective == null ? null : (int) ChronoUnit.DAYS.between(effective, date);

        return WaterBalanceInput.builder()
                .calcDate(date).stage(batch.getStage()).kc(kc.doubleValue()).irrigationCutoff(cutoff)
                .heatThresholdC(heat).areaM2(zone.getAreaM2().doubleValue())
                .rainfallMm(d(rd == null ? null : rd.getRainfallMm())).rainfallQuality(rd == null ? "missing" : rd.getRainfallQuality())
                .et0Mm(d(rd == null ? null : rd.getEt0Mm())).et0Quality(rd == null ? "missing" : rd.getEt0Quality())
                .tempMaxC(d(rd == null ? null : rd.getTempMaxC())).tempMaxQuality(rd == null ? "missing" : rd.getTempMaxQuality())
                .soilMoistureMm(d(rd == null ? null : rd.getSoilMoistureMm()))
                .soilMoistureQuality(rd == null ? null : rd.getSoilMoistureQuality())
                .plannedIrrigationMm(plannedMm).actualIrrigationMm(actualMm)
                .openingMm(opening).openingBasis(basis).openingGapDays(gap)
                .fieldCapacityMm(soil.getFieldCapacityMm().doubleValue()).wiltingPointMm(soil.getWiltingPointMm().doubleValue())
                .maxDailyDrainageMm(soil.getMaxDailyDrainageRateMm().doubleValue())
                .readilyAvailableFraction(soil.getReadilyAvailableFraction().doubleValue())
                .runoffFactor(soil.getRunoffFactor().doubleValue())
                .requiredInputs(required)
                .sensorDriftMm(num(c, "sensor_drift_mm"))
                .irrigationApplicationEfficiency(num(c, "irrigation_application_efficiency"))
                .planDeviationFraction(num(c, "plan_deviation_fraction"))
                .maxOpeningGapDays((int) num(c, "max_opening_gap_days"))
                .build();
    }

    /** Config keys are mandatory: a missing one is a configuration error, not a silent default. */
    private static double num(Map<String, Object> c, String key) {
        if (c.get(key) instanceof Number n) return n.doubleValue();
        throw new IllegalStateException("calc_config_versions.config is missing numeric key '" + key + "'");
    }

    // ------------------------------------------------------------------ alerts

    /**
     * Live alerts the run's lifecycle owns: only run-raised ones. System alerts (opened_by_run_id null, e.g.
     * RECALC_WINDOW_EXCEEDED) are not conditions a water-balance run evaluates, so a run must not auto-resolve them.
     */
    private List<LiveAlert> liveAlerts(UUID zoneId) {
        return live(zoneId).stream().filter(a -> a.getOpenedByRunId() != null).map(a -> new LiveAlert(a.getId(), a.getCode(), a.getSeverity(), a.getStatus())).toList();
    }

    private List<AnomalyAlert> live(UUID zoneId) {
        return alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getZoneId, zoneId).in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED")
                .orderByAsc(AnomalyAlert::getCreatedAt));
    }

    private void applyAlertPlan(Zone zone, LocalDate date, CalculationRun run, List<Action> actions) {
        for (Action a : actions) {
            if (a instanceof Create c) {
                AnomalyAlert n = new AnomalyAlert();
                n.setFarmId(zone.getFarmId());
                n.setZoneId(zone.getId());
                n.setDedupKey(zone.getId() + ":" + c.draft().code());
                n.setCode(c.draft().code());
                n.setSeverity(c.draft().severity());
                n.setMessage(c.draft().message());
                n.setDetails(c.draft().details());
                n.setFirstSeenDate(date);
                n.setLastSeenDate(date);
                n.setOpenedByRunId(run.getId());
                n.setLastRunId(run.getId());
                alerts.insert(n);
                AlertTransition t = new AlertTransition();
                t.setAlertId(n.getId());
                t.setToStatus("OPEN");
                t.setActorType("system");
                t.setRunId(run.getId());
                t.setReason("raised by run");
                transitions.insert(t);
            } else if (a instanceof Update u) {
                AnomalyAlert cur = alerts.selectById(u.alertId());
                cur.setSeverity(u.severity());
                cur.setMessage(u.message());
                cur.setDetails(u.details());
                cur.setLastSeenDate(date.isAfter(cur.getLastSeenDate()) ? date : cur.getLastSeenDate());
                cur.setOccurrenceCount(cur.getOccurrenceCount() + 1);
                cur.setLastRunId(run.getId());
                alerts.updateById(cur);
            } else if (a instanceof Transition t) {
                AlertTransition row = new AlertTransition();
                row.setAlertId(t.alertId());
                row.setFromStatus(t.from());
                row.setToStatus(t.to());
                row.setActorType(t.actorType());
                row.setRunId(run.getId());
                row.setReason(t.reason());
                transitions.insert(row); // trigger validates and applies the status change
            }
        }
    }

    // ------------------------------------------------------------------ mapping / helpers

    private RunResultDto replay(CalculationRun r, Zone zone) {
        WaterBalanceSnapshot s = snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getRunId, r.getId()));
        return new RunResultDto(r.getId(), r.getStatus(), true, r.getErrorDetail(), r.getSupersedesRunId(),
                s == null ? null : toDto(s), openAlerts(zone.getId()));
    }

    private CalculationRun findByKey(UUID farmId, String key) {
        return runs.selectOne(new LambdaQueryWrapper<CalculationRun>()
                .eq(CalculationRun::getFarmId, farmId).eq(CalculationRun::getIdempotencyKey, key));
    }

    private List<com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto> openAlerts(UUID zoneId) {
        return live(zoneId).stream().map(RunService::toDto).toList();
    }

    public static com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto toDto(AnomalyAlert a) {
        return new com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto(a.getId(), a.getZoneId(), a.getCode(), a.getSeverity(),
                a.getStatus(), a.getMessage(), a.getDetails(), a.getFirstSeenDate(), a.getLastSeenDate(),
                a.getOccurrenceCount() == null ? 1 : a.getOccurrenceCount(), a.getResolvedAt());
    }

    public static SnapshotDto toDto(WaterBalanceSnapshot s) {
        return new SnapshotDto(s.getId(), s.getRunId(), s.getZoneId(), s.getSnapshotDate(), s.getAcceptanceStatus(),
                Boolean.TRUE.equals(s.getIsLatestAccepted()), s.getOpeningMm(), s.getClosingMm(), s.getWaterStatus(),
                s.getPlannedIrrigationMm(), s.getActualIrrigationMm(), s.getEffectiveIrrigationMm(),
                s.getOutputs(), s.getCompleteness(), s.getActiveFlagsJson(), s.getCalculationTraceJson(), s.getInputs());
    }

    private Map<String, Object> traceMap(TraceEntry t) {
        return json.convertValue(t, MAP);
    }

    private static RunInputRef ref(CalculationRun run, String type, UUID id, Map<String, Object> detail) {
        RunInputRef r = new RunInputRef();
        r.setRunId(run.getId());
        r.setRefType(type);
        r.setRefId(id);
        r.setDetail(detail);
        return r;
    }

    private static Double d(BigDecimal b) {
        return b == null ? null : b.doubleValue();
    }

    private static BigDecimal bd(Double v) {
        return v == null ? null : BigDecimal.valueOf(v).setScale(3, RoundingMode.HALF_UP);
    }
}
