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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class QueryService {

    private final ZoneMapper zones;
    private final WaterBalanceSnapshotMapper snapshots;
    private final AnomalyAlertMapper alerts;
    private final CalculationRunMapper runs;
    private final CalculationResultMapper results;
    private final RunInputRefMapper refs;
    private final UnconfirmedValuesService unconfirmedValues;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    /**
     * Active zones with their soil, running crop, latest accepted water balance, open alerts and running
     * pre-harvest interval, read in one statement however many zones there are.
     */
    public List<ZoneSummaryDto> zoneSummaries(List<Farm> farms) {
        if (farms.isEmpty()) return List.of();
        String marks = String.join(",", java.util.Collections.nCopies(farms.size(), "?"));
        return jdbc.query("""
                select z.id, z.farm_id, f.name as farm_name, z.code, z.name, z.area_m2,
                       sp.code as soil_code, sv.field_capacity_mm, sv.wilting_point_mm,
                       b.crop_code, b.stage,
                       s.id as snapshot_id, s.run_id, s.snapshot_date, s.closing_mm, s.water_status,
                       (select count(*) from anomaly_alerts a where a.zone_id = z.id
                           and a.status in ('OPEN', 'ACKNOWLEDGED') and a.code not like 'HARVEST\\_%%') as open_alerts,
                       (select max(t.phi_until_date) from crop_treatments t where t.zone_id = z.id
                           and (now() at time zone f.timezone)::date between t.applied_date and t.phi_until_date
                       ) as phi_until
                  from zones z
                  join farms f on f.id = z.farm_id
                  left join soil_profile_versions sv on sv.id = z.soil_profile_version_id
                  left join soil_profiles sp on sp.id = sv.soil_profile_id
                  left join lateral (select cp.code as crop_code, x.stage from batches x
                           join crop_profile_versions cv on cv.id = x.crop_profile_version_id
                           join crop_profiles cp on cp.id = cv.crop_profile_id
                          where x.zone_id = z.id and x.subarea_key = '' and x.status = 'active'
                          order by x.start_date desc limit 1) b on true
                  left join lateral (select w.id, w.run_id, w.snapshot_date, w.closing_mm, w.water_status
                           from water_balance_snapshots w
                          where w.zone_id = z.id and w.is_latest_accepted
                          order by w.snapshot_date desc limit 1) s on true
                 where z.is_active and z.farm_id in (%s)
                 order by z.code
                """.formatted(marks), (rs, i) -> new ZoneSummaryDto(
                        rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class), rs.getString("farm_name"),
                        rs.getString("code"), rs.getString("name"), rs.getBigDecimal("area_m2"),
                        rs.getString("soil_code"), rs.getBigDecimal("field_capacity_mm"),
                        rs.getBigDecimal("wilting_point_mm"), rs.getString("crop_code"), rs.getString("stage"),
                        rs.getObject("snapshot_id", UUID.class), rs.getObject("run_id", UUID.class),
                        rs.getObject("snapshot_date", java.time.LocalDate.class), rs.getBigDecimal("closing_mm"),
                        rs.getString("water_status"), rs.getLong("open_alerts"),
                        rs.getObject("phi_until", java.time.LocalDate.class)),
                farms.stream().map(Farm::getId).toArray());
    }

    /** History for one zone, newest first; incomplete snapshots included so gaps are visible. */
    public List<SnapshotDto> zoneSnapshots(UUID zoneId, int limit) {
        return zoneSnapshots(zoneId, limit, 0);
    }

    /** The newest {@code limit} snapshots of every zone of the farm, in one query. */
    public List<SnapshotDto> farmSnapshots(UUID farmId, int limit) {
        int boundedLimit = Math.max(1, Math.min(limit, 200));
        return snapshots.selectList(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                        .apply("id in (select ranked.id from (select s.id, row_number() over (partition by s.zone_id"
                                + " order by s.snapshot_date desc, s.created_at desc, s.id desc) as position"
                                + " from water_balance_snapshots s join zones z on z.id = s.zone_id"
                                + " where z.farm_id = {0}) ranked where ranked.position <= {1})", farmId, boundedLimit)
                        .orderByAsc(WaterBalanceSnapshot::getZoneId)
                        .orderByDesc(WaterBalanceSnapshot::getSnapshotDate)
                        .orderByDesc(WaterBalanceSnapshot::getCreatedAt)
                        .orderByDesc(WaterBalanceSnapshot::getId))
                .stream().map(RunService::toDto).toList();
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
