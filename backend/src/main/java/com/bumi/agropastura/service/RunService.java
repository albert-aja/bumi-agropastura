package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.RunResultDto;
import com.bumi.agropastura.dto.ApiDtos.SnapshotDto;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.TraceEntry;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.engine.alert.AlertLifecycle.*;
import com.bumi.agropastura.engine.modules.water.WaterBalanceInput;
import com.bumi.agropastura.engine.modules.water.WaterBalanceModule;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Module;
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
    static final String CUTOVER_REASON = "replaced at v2 cutover";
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
    private final AlertPlanApplier alertApplier;
    private final LockMapper locks;
    private final SpatialQueryDao spatialDao;
    private final WaterBalanceV2Resolver v2Resolver;
    private final HydraulicsLineService hydraulics;
    private final IrrigationPlannerService planner;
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
            // the key may belong to another module's run (telemetry.*: a device run has no zone at all)
            if (!MODULE.equals(existing.getModule()) || !zone.getId().equals(existing.getZoneId())
                    || !existing.getCalcDate().equals(date)) {
                throw new IllegalArgumentException("idempotency key already used for a different module/zone/date");
            }
            return replay(existing, zone);
        }

        CalcConfigVersion cfg = configResolver.resolveForFarm(MODULE, date, zone.getFarmId());
        if (registry.find(MODULE, cfg.getModuleVersion()).isEmpty()) {
            throw new UnregisteredModuleVersionException(MODULE, cfg.getModuleVersion());
        }

        // other modules (telemetry.*) also run on zones: only a water_balance run can be superseded by this one
        CalculationRun prevRun = runs.selectOne(new LambdaQueryWrapper<CalculationRun>()
                .eq(CalculationRun::getZoneId, zone.getId()).eq(CalculationRun::getCalcDate, date)
                .eq(CalculationRun::getModule, MODULE)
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

        Calculated calc;
        try {
            ZoneDay day = resolveDay(zone, date, run, refList);
            calc = cfg.getModuleVersion() == 2 ? calculateV2(day, cfg, run, refList) : calculateV1(day, cfg);
        } catch (RunFailure f) {
            run.setStatus("failed");
            run.setErrorDetail(f.getMessage());
            runs.insert(run);
            refList.forEach(refs::insert);
            return new RunResultDto(run.getId(), "failed", false, f.getMessage(), run.getSupersedesRunId(), null,
                    openAlerts(zone.getId()));
        }

        WaterBalanceModule.Result res = calc.result();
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
        snap.setModuleVersion(cfg.getModuleVersion());
        snap.setSurfaceDepletionCloseMm(bd(calc.surfaceDepletionCloseMm()));
        snap.setSurfaceWettedFraction(bd(calc.surfaceWettedFraction()));
        snap.setInputs(calc.inputs());
        snap.setOutputs(res.outputs());
        snap.setCompleteness(res.completeness());
        snap.setActiveFlagsJson(res.flags());
        snap.setCalculationTraceJson(calc.trace());
        snapshots.insert(snap); // DB trigger decides is_latest_accepted

        alertApplier.apply(zone.getFarmId(), zone.getId(), date, run.getId(),
                planAlerts(zone.getFarmId(), zone.getId(), date, cfg.getModuleVersion(), calc, res.accepted()),
                code -> zone.getId() + ":" + code);
        // the zone meter judged a line hydraulics.line could not: only one of the two keeps a suspicion
        if (res.accepted() && calc.soleLine() != null && !calc.undecidedCodes().contains(WaterBalanceV2Module.SUSPECT_CLOG_OR_LEAK))
            hydraulics.closeLineSuspicion(zone.getFarmId(), calc.soleLine(), date, run.getId());

        WaterBalanceSnapshot savedSnap = snapshots.selectById(snap.getId());
        if (res.accepted()) {
            planner.suggestFromSnapshot(zone, savedSnap);
        }

        return new RunResultDto(run.getId(), run.getStatus(), false, null, run.getSupersedesRunId(),
                toDto(savedSnap), openAlerts(zone.getId()));
    }

    // ------------------------------------------------------------------ input resolution

    /** What one version calculated, in the shape the snapshot stores. */
    private record Calculated(WaterBalanceModule.Result result, Double surfaceDepletionCloseMm,
                              Double surfaceWettedFraction, Map<String, Object> inputs, List<Map<String, Object>> trace, List<AlertDraft> alerts,
                              Set<String> undecidedCodes, Set<UUID> checkedLines, Set<UUID> coveredLines, UUID soleLine) {}

    /** Inputs both versions read: profiles, batch stage, reading, plans, events and the opening state. */
    record ZoneDay(Zone zone, LocalDate date, SoilProfileVersion soil, CropProfileVersion crop, String stage, double kc,
                   boolean cutoff, Double heatThresholdC, FieldReading reading, Double plannedMm,
                   List<IrrigationEvent> events, Double openingMm, String openingBasis, Integer openingGapDays,
                   WaterBalanceSnapshot previous) {}

    private Calculated calculateV1(ZoneDay day, CalcConfigVersion cfg) {
        WaterBalanceInput in = v1Input(day, cfg);
        WaterBalanceModule module = new WaterBalanceModule(in);
        CalculationContext ctx = engine.run(module, module.newContext());
        return new Calculated(module.resultOf(ctx), null, null, json.convertValue(in, MAP),
                ctx.trace().stream().map(this::traceMap).toList(), ctx.alerts(), Set.of(), Set.of(), Set.of(), null);
    }

    private Calculated calculateV2(ZoneDay day, CalcConfigVersion cfg, CalculationRun run, List<RunInputRef> refList) {
        WaterBalanceV2Resolver.Resolved resolved = v2Resolver.resolve(day, cfg.getConfig(),
                (type, id, detail) -> refList.add(ref(run, type, id, detail)));
        WaterBalanceV2Module module;
        try {
            module = new WaterBalanceV2Module(resolved.input());
        } catch (IllegalArgumentException invalid) {
            throw new RunFailure("invalid water balance parameters: " + invalid.getMessage());
        }
        CalculationContext ctx = engine.run(module, module.newContext());
        Map<String, Object> inputs = json.convertValue(resolved.input(), MAP);
        inputs.put("provenance", resolved.provenance());
        return new Calculated(module.resultOf(ctx), module.surfaceDepletionCloseMm(ctx),
                module.surfaceWettedFraction(ctx), inputs,
                ctx.traceV2().stream().map(t -> json.convertValue(t, MAP)).toList(), ctx.alerts(),
                module.undecidedCodes(ctx), resolved.checkedLines(), resolved.coveredLines(), resolved.soleLine());
    }

    private ZoneDay resolveDay(Zone zone, LocalDate date, CalculationRun run, List<RunInputRef> refList) {
        if (zone.getSoilProfileVersionId() == null) {
            throw new RunFailure("zone has no soil profile");
        }
        SoilProfileVersion soil = soilVersions.selectById(zone.getSoilProfileVersionId());
        if (soil == null) {
            throw new RunFailure("zone has no soil profile");
        }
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

        List<IrrigationEvent> ev = events.selectList(new LambdaQueryWrapper<IrrigationEvent>()
                .eq(IrrigationEvent::getZoneId, zone.getId()).eq(IrrigationEvent::getEventDate, date)
                .eq(IrrigationEvent::getIsVoided, false));
        ev.forEach(e -> refList.add(ref(run, "irrigation_event", e.getId(), Map.of())));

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
            basis = "previous_snapshot"; // v2 names a version-1 snapshot v1_snapshot
            effective = prevEff;
            refList.add(ref(run, "prior_snapshot", prev.getId(), Map.of("snapshotDate", prev.getSnapshotDate().toString())));
        }
        Integer gap = effective == null ? null : (int) ChronoUnit.DAYS.between(effective, date);

        return new ZoneDay(zone, date, soil, crop, batch.getStage(), kc.doubleValue(), cutoff, heat, rd, plannedMm, ev,
                opening, basis, gap, prev);
    }

    private WaterBalanceInput v1Input(ZoneDay day, CalcConfigVersion cfg) {
        Zone zone = day.zone();
        SoilProfileVersion soil = day.soil();
        FieldReading rd = day.reading();
        Map<String, Object> c = cfg.getConfig();
        Set<String> required = new HashSet<>();
        if (c.get("required_inputs") instanceof List<?> l) l.forEach(o -> required.add(String.valueOf(o)));

        // actual irrigation (logged events). metered volume wins; otherwise line flow * minutes * zone share.
        Double actualMm = null;
        if (!day.events().isEmpty()) {
            double litres = 0;
            for (IrrigationEvent e : day.events()) {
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
            }
            actualMm = litres / zone.getAreaM2().doubleValue(); // L/m2 = mm
        }

        return WaterBalanceInput.builder()
                .calcDate(day.date()).stage(day.stage()).kc(day.kc()).irrigationCutoff(day.cutoff())
                .heatThresholdC(day.heatThresholdC()).areaM2(zone.getAreaM2().doubleValue())
                .rainfallMm(d(rd == null ? null : rd.getRainfallMm())).rainfallQuality(rd == null ? "missing" : rd.getRainfallQuality())
                .et0Mm(d(rd == null ? null : rd.getEt0Mm())).et0Quality(rd == null ? "missing" : rd.getEt0Quality())
                .tempMaxC(d(rd == null ? null : rd.getTempMaxC())).tempMaxQuality(rd == null ? "missing" : rd.getTempMaxQuality())
                .soilMoistureMm(d(rd == null ? null : rd.getSoilMoistureMm()))
                .soilMoistureQuality(rd == null ? null : rd.getSoilMoistureQuality())
                .plannedIrrigationMm(day.plannedMm()).actualIrrigationMm(actualMm)
                .openingMm(day.openingMm()).openingBasis(day.openingBasis()).openingGapDays(day.openingGapDays())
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
    static double num(Map<String, Object> c, String key) {
        if (c.get(key) instanceof Number n) return n.doubleValue();
        throw new IllegalStateException("calc_config_versions.config is missing numeric key '" + key + "'");
    }

    // ------------------------------------------------------------------ alerts

    /**
     * Each version only touches codes it can evaluate; a v2 run also leaves alerts alone whose input it did not have
     * (e.g. MOISTURE_DROP_ANOMALY on a day without a sensor value). An accepted v2 run closes live version-1-only alerts with
     * {@link #CUTOVER_REASON}. A late re-run of a version-1 date leaves v2 alerts alone and, once the zone has
     * accepted v2 results, raises no version-1-only alert either: nothing would describe the current state.
     *
     * <p>An alert last seen on a later day describes a newer state than this run: the run neither resolves nor
     * overwrites it, nor opens a second one. (Between two version-1 days the original behaviour is kept.)
     */
    private List<Action> planAlerts(UUID farmId, UUID zoneId, LocalDate date, int moduleVersion, Calculated calc, boolean accepted) {
        Set<String> newer = new HashSet<>();
        List<LiveAlert> live = new ArrayList<>();
        Set<UUID> otherLines = new HashSet<>(); // suspicions about a line this day says nothing about
        Set<String> suspects = new TreeSet<>(calc.checkedLines().stream().map(UUID::toString).toList());
        for (AnomalyAlert a : liveAlerts(zoneId)) {
            boolean seenLater = a.getLastSeenDate().isAfter(date)
                    && configResolver.resolveForFarm(MODULE, a.getLastSeenDate(), farmId).getModuleVersion() == 2;
            if (seenLater) newer.add(a.getCode());
            else live.add(new LiveAlert(a.getId(), a.getCode(), a.getSeverity(), a.getStatus()));
            if (seenLater || !WaterBalanceV2Module.SUSPECT_CLOG_OR_LEAK.equals(a.getCode())) continue;
            if (!HydraulicsLineService.covers(calc.coveredLines(), a.getDetails())) otherLines.add(a.getId());
            if (a.getDetails() != null && a.getDetails().get(HydraulicsLineService.LINE_IDS) instanceof Collection<?> ids)
                ids.forEach(id -> suspects.add(id.toString()));
        }
        // a later day's hydraulics.line alert on the same line describes the newer state
        if (hydraulics.newerLineAlert(calc.checkedLines(), date)) newer.add(WaterBalanceV2Module.SUSPECT_CLOG_OR_LEAK);
        List<AlertDraft> fired = calc.alerts().stream().filter(d -> !newer.contains(d.code()))
                .map(d -> WaterBalanceV2Module.SUSPECT_CLOG_OR_LEAK.equals(d.code()) ? withLines(d, suspects) : d).toList();
        boolean suspectAgain = fired.stream().anyMatch(d -> WaterBalanceV2Module.SUSPECT_CLOG_OR_LEAK.equals(d.code()));
        if (moduleVersion == 1) {
            boolean cutOver = snapshots.selectCount(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                    .eq(WaterBalanceSnapshot::getZoneId, zoneId).eq(WaterBalanceSnapshot::getModuleVersion, 2)
                    .eq(WaterBalanceSnapshot::getIsLatestAccepted, true)) > 0;
            return AlertLifecycle.plan(
                    live.stream().filter(a -> !WaterBalanceV2Module.V2_ONLY_CODES.contains(a.code())).toList(),
                    fired.stream().filter(d -> !cutOver || !WaterBalanceV2Module.V1_ONLY_CODES.contains(d.code())).toList(),
                    accepted);
        }
        List<Action> actions = new ArrayList<>();
        List<LiveAlert> own = new ArrayList<>();
        for (LiveAlert a : live) {
            if (!WaterBalanceV2Module.V1_ONLY_CODES.contains(a.code())) {
                if (!calc.undecidedCodes().contains(a.code()) && (suspectAgain || !otherLines.contains(a.id()))) own.add(a);
            } else if (accepted) {
                actions.add(new Transition(a.id(), a.status(), AlertLifecycle.RESOLVED, "system", CUTOVER_REASON));
            }
        }
        actions.addAll(AlertLifecycle.plan(own, fired, accepted));
        return actions;
    }

    private static AlertDraft withLines(AlertDraft d, Set<String> lineIds) {
        Map<String, Object> details = new LinkedHashMap<>(d.details());
        details.put(HydraulicsLineService.LINE_IDS, List.copyOf(lineIds));
        return new AlertDraft(d.code(), d.severity(), d.message(), details);
    }

    /**
     * Live alerts the run's lifecycle owns: only ones raised by a water_balance run. System alerts (opened_by_run_id
     * null, e.g. RECALC_WINDOW_EXCEEDED) and alerts of other modules on the same zone (telemetry.dewpoint,
     * telemetry.residual, telemetry.health) are not conditions a water-balance run evaluates, so it must not
     * auto-resolve them.
     */
    private List<AnomalyAlert> liveAlerts(UUID zoneId) {
        List<AnomalyAlert> raised = live(zoneId).stream().filter(a -> a.getOpenedByRunId() != null).toList();
        if (raised.isEmpty()) return List.of();
        Set<UUID> waterRuns = new HashSet<>();
        runs.selectBatchIds(raised.stream().map(AnomalyAlert::getOpenedByRunId).distinct().toList()).forEach(r -> {
            if (MODULE.equals(r.getModule())) waterRuns.add(r.getId());
        });
        return raised.stream().filter(a -> waterRuns.contains(a.getOpenedByRunId())).toList();
    }

    private List<AnomalyAlert> live(UUID zoneId) {
        return alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getZoneId, zoneId).in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED")
                .orderByAsc(AnomalyAlert::getCreatedAt));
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
                a.getOccurrenceCount() == null ? 1 : a.getOccurrenceCount(), a.getResolvedAt(), a.getLastRunId());
    }

    public static SnapshotDto toDto(WaterBalanceSnapshot s) {
        return new SnapshotDto(s.getId(), s.getRunId(), s.getZoneId(), s.getSnapshotDate(), s.getAcceptanceStatus(),
                Boolean.TRUE.equals(s.getIsLatestAccepted()), s.getOpeningMm(), s.getClosingMm(), s.getWaterStatus(),
                s.getPlannedIrrigationMm(), s.getActualIrrigationMm(), s.getEffectiveIrrigationMm(),
                s.getOutputs(), s.getCompleteness(), s.getActiveFlagsJson(), s.getCalculationTraceJson(), s.getInputs(),
                s.getModuleVersion() == null ? 1 : s.getModuleVersion(), s.getSurfaceDepletionCloseMm());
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
