package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.SoilTestDto;
import com.bumi.agropastura.engine.modules.flora.SalinityModule;
import com.bumi.agropastura.engine.modules.flora.SalinityModule.SalinityInput;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.LineAttributeService;
import com.bumi.agropastura.service.ModuleRunRecorder.AlertScope;
import com.bumi.agropastura.service.ModuleRunRecorder.Day;
import com.bumi.agropastura.service.ModuleRunRecorder.Prepared;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Resolves flora.salinity@1 for a zone and day: the saltiest tested water of the zone's lines (as water_balance@2 does),
 * the latest soil test that is recent enough, and the threshold of the crop growing that day. A zone without a crop, or
 * with neither value, is skipped: there is nothing to compare.
 */
@Service
@RequiredArgsConstructor
public class SalinityService implements ModuleRunner {

    public static final String SALINITY = SalinityModule.KEY;

    private final ModuleRunRecorder recorder;
    private final ZoneMapper zones;
    private final BatchMapper batches;
    private final CropProfileVersionMapper cropVersions;
    private final CropWaterParamVersionMapper cropParams;
    private final ZoneIrrigationLineMapper zoneLines;
    private final IrrigationLineMapper lines;
    private final LineAttributeService lineAttributes;
    private final SoilTestService soilTests;

    @Override
    public String subjectType(String moduleKey) {
        return SALINITY.equals(moduleKey) ? "zone" : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID zoneId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, "zone", zoneId, date, idempotencyKey, requestedBy,
                false), day -> prepare(farmId, zoneId, day));
    }

    private Prepared prepare(UUID farmId, UUID zoneId, Day day) {
        Zone zone = zones.selectById(zoneId);
        if (zone == null || !farmId.equals(zone.getFarmId()))
            throw new IllegalStateException("zone " + zoneId + " is not on farm " + farmId);
        LocalDate date = day.date();
        Batch batch = batches.selectOne(new LambdaQueryWrapper<Batch>()
                .eq(Batch::getZoneId, zoneId).eq(Batch::getSubareaKey, "").eq(Batch::getStatus, "active")
                .le(Batch::getStartDate, date).and(w -> w.isNull(Batch::getEndDate).or().gt(Batch::getEndDate, date)));
        if (batch == null) return null;

        IrrigationLineAttributeVersion water = null;
        for (ZoneIrrigationLine zl : zoneLines.selectList(new LambdaQueryWrapper<ZoneIrrigationLine>()
                .eq(ZoneIrrigationLine::getZoneId, zoneId).orderByAsc(ZoneIrrigationLine::getIrrigationLineId))) {
            IrrigationLineAttributeVersion v = lineAttributes.resolve(zl.getIrrigationLineId(), date).orElse(null);
            if (v != null && v.getWaterEcDsM() != null
                    && (water == null || v.getWaterEcDsM().compareTo(water.getWaterEcDsM()) > 0)) water = v;
        }
        int maxAge = ((Number) day.config().getConfig().get("soil_test_max_age_days")).intValue();
        SoilTestDto soil = soilTests.resolve(zoneId, date)
                .filter(t -> !t.sampleDate().isBefore(date.minusDays(maxAge))).orElse(null);
        if (water == null && soil == null) return null;

        CropWaterParamVersion crop = cropParams.selectOne(new LambdaQueryWrapper<CropWaterParamVersion>()
                .eq(CropWaterParamVersion::getCropProfileId,
                        cropVersions.selectById(batch.getCropProfileVersionId()).getCropProfileId())
                .le(CropWaterParamVersion::getEffectiveFrom, date)
                .orderByDesc(CropWaterParamVersion::getEffectiveFrom).last("limit 1"));
        Double threshold = crop != null && crop.getParams().get("ec_e_threshold_ds_m") instanceof Number n
                ? n.doubleValue() : null;

        day.ref("batch", batch.getId(), Map.of("stage", batch.getStage()));
        if (crop != null) day.ref("crop_water_param_version", crop.getId(), Map.of("effectiveFrom", crop.getEffectiveFrom().toString()));
        if (water != null) day.ref("irrigation_line_attribute_version", water.getId(), Map.of("effectiveFrom", water.getEffectiveFrom().toString()));
        if (soil != null) day.ref("soil_test", soil.id(), Map.of("sampleDate", soil.sampleDate().toString()));

        return new Prepared(new SalinityModule(new SalinityInput(water == null ? null : d(water.getWaterEcDsM()),
                water == null ? null : lines.selectById(water.getIrrigationLineId()).getCode(),
                soil == null ? null : d(soil.ecEDsM()), soil == null ? null : soil.quality(), threshold)),
                AlertScope.zone(zoneId, false), null);
    }

    private static double d(BigDecimal b) {
        return b.doubleValue();
    }
}
