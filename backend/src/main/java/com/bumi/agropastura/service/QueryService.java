package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.InputRefDto;
import com.bumi.agropastura.dto.ApiDtos.RunDetailDto;
import com.bumi.agropastura.dto.ApiDtos.SnapshotDto;
import com.bumi.agropastura.dto.ApiDtos.ZoneSummaryDto;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class QueryService {

    private final ZoneMapper zones;
    private final SoilProfileVersionMapper soilVersions;
    private final SoilProfileMapper soils;
    private final BatchMapper batches;
    private final CropProfileVersionMapper cropVersions;
    private final CropProfileMapper crops;
    private final WaterBalanceSnapshotMapper snapshots;
    private final AnomalyAlertMapper alerts;
    private final CalculationRunMapper runs;
    private final CalculationResultMapper results;
    private final RunInputRefMapper refs;
    private final UnconfirmedValuesService unconfirmedValues;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public List<ZoneSummaryDto> zoneSummaries(List<Farm> farms) {
        if (farms.isEmpty()) return List.of();
        Map<UUID, String> farmNames = farms.stream().collect(Collectors.toMap(Farm::getId, Farm::getName));
        return zones.selectList(new LambdaQueryWrapper<Zone>().in(Zone::getFarmId, farmNames.keySet())
                        .eq(Zone::getIsActive, true).orderByAsc(Zone::getCode)).stream().map(z -> {
            SoilProfileVersion sv = z.getSoilProfileVersionId() == null ? null
                    : soilVersions.selectById(z.getSoilProfileVersionId());
            SoilProfile sp = sv == null ? null : soils.selectById(sv.getSoilProfileId());
            Batch b = batches.selectOne(new LambdaQueryWrapper<Batch>().eq(Batch::getZoneId, z.getId())
                    .eq(Batch::getSubareaKey, "").eq(Batch::getStatus, "active").orderByDesc(Batch::getStartDate).last("limit 1"));
            String cropCode = null;
            if (b != null) {
                CropProfileVersion cv = cropVersions.selectById(b.getCropProfileVersionId());
                cropCode = crops.selectById(cv.getCropProfileId()).getCode();
            }
            WaterBalanceSnapshot s = snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                    .eq(WaterBalanceSnapshot::getZoneId, z.getId()).eq(WaterBalanceSnapshot::getIsLatestAccepted, true)
                    .orderByDesc(WaterBalanceSnapshot::getSnapshotDate).last("limit 1"));
            long open = alerts.selectCount(new LambdaQueryWrapper<AnomalyAlert>().eq(AnomalyAlert::getZoneId, z.getId())
                    .in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED")
                    .apply("code not like 'HARVEST\\_%'"));
            return new ZoneSummaryDto(z.getId(), z.getFarmId(), farmNames.get(z.getFarmId()), z.getCode(), z.getName(),
                    z.getAreaM2(), sp == null ? null : sp.getCode(),
                    sv == null ? null : sv.getFieldCapacityMm(),
                    sv == null ? null : sv.getWiltingPointMm(),
                    cropCode, b == null ? null : b.getStage(),
                    s == null ? null : s.getId(), s == null ? null : s.getRunId(), s == null ? null : s.getSnapshotDate(),
                    s == null ? null : s.getClosingMm(), s == null ? null : s.getWaterStatus(), open, activePhi(z.getId()));
        }).toList();
    }

    /** Last day of the running pre-harvest interval, on the farm's calendar; null when harvest is allowed. */
    private java.time.LocalDate activePhi(UUID zoneId) {
        return jdbc.queryForObject("select max(t.phi_until_date) from crop_treatments t"
                        + " join farms f on f.id = t.farm_id where t.zone_id = ?"
                        + " and (now() at time zone f.timezone)::date between t.applied_date and t.phi_until_date",
                java.time.LocalDate.class, zoneId);
    }

    /** History for one zone, newest first; incomplete snapshots included so gaps are visible. */
    public List<SnapshotDto> zoneSnapshots(UUID zoneId, int limit) {
        return zoneSnapshots(zoneId, limit, 0);
    }

    /** Paged history for one zone, newest first; stable tie-break on id. */
    public List<SnapshotDto> zoneSnapshots(UUID zoneId, int limit, int offset) {
        int boundedLimit = Math.max(1, Math.min(limit, 200));
        int boundedOffset = Math.max(0, offset);
        return snapshots.selectList(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                        .eq(WaterBalanceSnapshot::getZoneId, zoneId)
                        .orderByDesc(WaterBalanceSnapshot::getSnapshotDate)
                        .orderByDesc(WaterBalanceSnapshot::getCreatedAt)
                        .orderByDesc(WaterBalanceSnapshot::getId)
                        .last("limit " + boundedLimit + " offset " + boundedOffset))
                .stream().map(RunService::toDto).toList();
    }

    public WaterBalanceSnapshot snapshot(UUID id) {
        WaterBalanceSnapshot s = snapshots.selectById(id);
        if (s == null) throw new org.springframework.security.access.AccessDeniedException("access denied");
        return s;
    }

    /** Read-only. A run of another farm answers like a run that does not exist. */
    public RunDetailDto runDetail(UUID farmId, UUID runId) {
        CalculationRun run = runs.selectById(runId);
        if (run == null || !farmId.equals(run.getFarmId()))
            throw new org.springframework.security.access.AccessDeniedException("access denied");
        Map<String, Object> outputs = new LinkedHashMap<>(), flags = Map.of(), completeness = Map.of();
        List<Map<String, Object>> trace = List.of();
        WaterBalanceSnapshot s = snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getRunId, runId));
        if (s != null) {
            if (s.getOutputs() != null) outputs.putAll(s.getOutputs());
            // the headline numbers live in their own columns
            outputs.put("openingMm", s.getOpeningMm());
            outputs.put("closingMm", s.getClosingMm());
            outputs.put("waterStatus", s.getWaterStatus());
            outputs.put("plannedIrrigationMm", s.getPlannedIrrigationMm());
            outputs.put("actualIrrigationMm", s.getActualIrrigationMm());
            outputs.put("effectiveIrrigationMm", s.getEffectiveIrrigationMm());
            flags = s.getActiveFlagsJson();
            completeness = s.getCompleteness();
            trace = s.getCalculationTraceJson();
        } else {
            CalculationResult r = results.selectOne(new LambdaQueryWrapper<CalculationResult>()
                    .eq(CalculationResult::getRunId, runId));
            if (r != null) {
                outputs.putAll(r.getOutputs());
                flags = r.getFlags();
                completeness = r.getCompleteness();
                trace = r.getCalculationTraceJson();
            }
        }
        if (trace == null) trace = List.of();
        List<InputRefDto> inputs = refs.selectList(new LambdaQueryWrapper<RunInputRef>().eq(RunInputRef::getRunId, runId))
                .stream().map(x -> new InputRefDto(x.getRefType(), x.getRefId(), x.getDetail())).toList();
        return new RunDetailDto(run.getId(), run.getModule(), run.getModuleVersion() == null ? 1 : run.getModuleVersion(),
                run.getSubjectType(), run.getSubjectId(), run.getCalcDate(), run.getStatus(), outputs,
                flags == null ? Map.of() : flags, completeness == null ? Map.of() : completeness,
                !trace.isEmpty() && trace.get(0).containsKey("outputValue") ? 2 : 1, trace, inputs,
                unconfirmedValues.run(runId));
    }
}
