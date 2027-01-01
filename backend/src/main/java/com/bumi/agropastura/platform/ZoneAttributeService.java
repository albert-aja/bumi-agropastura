package com.bumi.agropastura.platform;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.bumi.agropastura.dto.ApiDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.entity.ZoneAttributeVersion;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.ZoneAttributeVersionMapper;
import com.bumi.agropastura.marketprice.Provinces;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Immutable, effective-dated zone attributes (exposure index, canopy cover) and the farm's location. */
@Service
@RequiredArgsConstructor
public class ZoneAttributeService {

    private final ZoneAttributeVersionMapper versions;
    private final FarmMapper farms;
    private final WaterRecalcService recalc;

    /** Append-only; a second version for the same (zone, effective_from) raises DuplicateKeyException (409). */
    @Transactional
    public UUID add(Zone zone, ZoneAttributeRequest r, UUID userId) {
        ZoneAttributeVersion v = new ZoneAttributeVersion();
        v.setFarmId(zone.getFarmId());
        v.setZoneId(zone.getId());
        v.setEffectiveFrom(r.effectiveFrom());
        v.setExposureIndex(r.exposureIndex());
        v.setFCover(r.fCover());
        v.setNotes(r.notes());
        v.setCreatedBy(userId);
        versions.insert(v);
        recalc.enqueueFrom(zone.getFarmId(), zone.getId(), r.effectiveFrom());
        return v.getId();
    }

    /** The version in force on {@code date}: latest effective_from <= date. */
    public Optional<ZoneAttributeVersion> resolve(UUID zoneId, LocalDate date) {
        return Optional.ofNullable(versions.selectOne(new LambdaQueryWrapper<ZoneAttributeVersion>()
                .eq(ZoneAttributeVersion::getZoneId, zoneId)
                .le(ZoneAttributeVersion::getEffectiveFrom, date)
                .orderByDesc(ZoneAttributeVersion::getEffectiveFrom).last("limit 1")));
    }

    public List<ZoneAttributeDto> list(UUID zoneId) {
        return versions.selectList(new LambdaQueryWrapper<ZoneAttributeVersion>()
                        .eq(ZoneAttributeVersion::getZoneId, zoneId)
                        .orderByDesc(ZoneAttributeVersion::getEffectiveFrom)).stream()
                .map(v -> new ZoneAttributeDto(v.getId(), v.getZoneId(), v.getEffectiveFrom(), v.getExposureIndex(),
                        v.getFCover(), v.getNotes()))
                .toList();
    }

    /**
     * Updates only the location fields present (non-null) in the request; omitted fields keep their stored value.
     * Latitude and longitude come together or not at all; an empty request is rejected.
     */
    public void updateLocation(UUID farmId, FarmLocationRequest r) {
        if ((r.latitude() == null) != (r.longitude() == null)) {
            throw new IllegalArgumentException("latitude and longitude must be given together");
        }
        if (r.latitude() == null && r.elevationM() == null) {
            throw new IllegalArgumentException("no location field given");
        }
        LambdaUpdateWrapper<Farm> u = new LambdaUpdateWrapper<Farm>().eq(Farm::getId, farmId);
        if (r.latitude() != null) u.set(Farm::getLatitude, r.latitude()).set(Farm::getLongitude, r.longitude());
        if (r.elevationM() != null) u.set(Farm::getElevationM, r.elevationM());
        farms.update(null, u);
    }

    /**
     * Updates farm-level advisory settings (province code for government reference-price lookup).
     * Never mutates inventory, costing, or historical tickets. Null/blank clears provinceCode.
     */
    @Transactional
    public Farm updateSettings(UUID farmId, FarmSettingsRequest r) {
        String raw = r.provinceCode() == null ? null : r.provinceCode().trim();
        String code = (raw == null || raw.isEmpty()) ? null : raw;
        if (code != null && !Provinces.isValidBps(code)) {
            throw new IllegalArgumentException("unsupported province code: " + code);
        }
        farms.update(null, new UpdateWrapper<Farm>()
                .eq("id", farmId)
                .set("province_code", code));
        return farms.selectById(farmId);
    }
}
