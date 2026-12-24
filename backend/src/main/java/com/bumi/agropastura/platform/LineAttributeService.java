package com.bumi.agropastura.platform;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.LineAttributeDto;
import com.bumi.agropastura.dto.ApiDtos.LineAttributeRequest;
import com.bumi.agropastura.entity.IrrigationLine;
import com.bumi.agropastura.entity.IrrigationLineAttributeVersion;
import com.bumi.agropastura.entity.ZoneIrrigationLine;
import com.bumi.agropastura.mapper.IrrigationLineAttributeVersionMapper;
import com.bumi.agropastura.mapper.IrrigationLineMapper;
import com.bumi.agropastura.mapper.ZoneIrrigationLineMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Immutable, effective-dated irrigation line attributes: method, wetted fraction (f_w), water salinity (EC_w) and nominal pressure. */
@Service
@RequiredArgsConstructor
public class LineAttributeService {

    private final IrrigationLineAttributeVersionMapper versions;
    private final IrrigationLineMapper lines;
    private final ZoneIrrigationLineMapper zoneLines;
    private final WaterRecalcService recalc;
    private final ModuleRecalcService moduleRecalc;

    /** Append-only; a second version for the same (line, effective_from) raises DuplicateKeyException (409). */
    @Transactional
    public UUID add(UUID farmId, LineAttributeRequest r, UUID userId) {
        inFarm(farmId, r.irrigationLineId());
        IrrigationLineAttributeVersion v = new IrrigationLineAttributeVersion();
        v.setFarmId(farmId);
        v.setIrrigationLineId(r.irrigationLineId());
        v.setEffectiveFrom(r.effectiveFrom());
        v.setMethod(r.method());
        v.setWettedFraction(r.wettedFraction());
        v.setWaterEcDsM(r.waterEcDsM());
        v.setNominalPressureKpa(r.nominalPressureKpa());
        v.setNotes(r.notes());
        v.setCreatedBy(userId);
        versions.insert(v);
        zoneLines.selectList(new LambdaQueryWrapper<ZoneIrrigationLine>()
                        .eq(ZoneIrrigationLine::getIrrigationLineId, r.irrigationLineId()))
                .forEach(zl -> {
                    recalc.enqueueFrom(farmId, zl.getZoneId(), r.effectiveFrom());
                    moduleRecalc.enqueueFrom("flora.salinity", "zone", farmId, zl.getZoneId(), r.effectiveFrom());
                });
        moduleRecalc.enqueueFrom("hydraulics.line", "irrigation_line", farmId, r.irrigationLineId(), r.effectiveFrom());
        return v.getId();
    }

    /** The version in force on {@code date}: latest effective_from <= date. */
    public Optional<IrrigationLineAttributeVersion> resolve(UUID lineId, LocalDate date) {
        return Optional.ofNullable(versions.selectOne(new LambdaQueryWrapper<IrrigationLineAttributeVersion>()
                .eq(IrrigationLineAttributeVersion::getIrrigationLineId, lineId)
                .le(IrrigationLineAttributeVersion::getEffectiveFrom, date)
                .orderByDesc(IrrigationLineAttributeVersion::getEffectiveFrom).last("limit 1")));
    }

    public List<LineAttributeDto> list(UUID farmId, UUID lineId) {
        inFarm(farmId, lineId);
        return versions.selectList(new LambdaQueryWrapper<IrrigationLineAttributeVersion>()
                        .eq(IrrigationLineAttributeVersion::getIrrigationLineId, lineId)
                        .orderByDesc(IrrigationLineAttributeVersion::getEffectiveFrom)).stream()
                .map(v -> new LineAttributeDto(v.getId(), v.getIrrigationLineId(), v.getEffectiveFrom(), v.getMethod(),
                        v.getWettedFraction(), v.getWaterEcDsM(), v.getNominalPressureKpa(), v.getNotes()))
                .toList();
    }

    /** Not found and foreign farm look identical, so tenants cannot probe ids. */
    private void inFarm(UUID farmId, UUID lineId) {
        IrrigationLine line = lines.selectById(lineId);
        if (line == null || !farmId.equals(line.getFarmId())) throw new AccessDeniedException("access denied");
    }
}
