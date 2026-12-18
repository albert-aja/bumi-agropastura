package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.SnapshotDto;
import com.bumi.agropastura.dto.ApiDtos.ZoneSummaryDto;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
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

    public List<ZoneSummaryDto> zoneSummaries(List<Farm> farms) {
        if (farms.isEmpty()) return List.of();
        Map<UUID, String> farmNames = farms.stream().collect(Collectors.toMap(Farm::getId, Farm::getName));
        return zones.selectList(new LambdaQueryWrapper<Zone>().in(Zone::getFarmId, farmNames.keySet())
                        .eq(Zone::getIsActive, true).orderByAsc(Zone::getCode)).stream().map(z -> {
            SoilProfileVersion sv = soilVersions.selectById(z.getSoilProfileVersionId());
            SoilProfile sp = soils.selectById(sv.getSoilProfileId());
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
                    .in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED"));
            return new ZoneSummaryDto(z.getId(), z.getFarmId(), farmNames.get(z.getFarmId()), z.getCode(), z.getName(),
                    z.getAreaM2(), sp.getCode(), sv.getFieldCapacityMm(), sv.getWiltingPointMm(),
                    cropCode, b == null ? null : b.getStage(),
                    s == null ? null : s.getId(), s == null ? null : s.getSnapshotDate(),
                    s == null ? null : s.getClosingMm(), s == null ? null : s.getWaterStatus(), open);
        }).toList();
    }

    /** History for one zone, newest first; incomplete snapshots included so gaps are visible. */
    public List<SnapshotDto> zoneSnapshots(UUID zoneId, int limit) {
        return snapshots.selectList(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                        .eq(WaterBalanceSnapshot::getZoneId, zoneId)
                        .orderByDesc(WaterBalanceSnapshot::getSnapshotDate).orderByDesc(WaterBalanceSnapshot::getCreatedAt)
                        .last("limit " + Math.max(1, Math.min(limit, 200))))
                .stream().map(RunService::toDto).toList();
    }

    public WaterBalanceSnapshot snapshot(UUID id) {
        WaterBalanceSnapshot s = snapshots.selectById(id);
        if (s == null) throw new org.springframework.security.access.AccessDeniedException("access denied");
        return s;
    }
}
