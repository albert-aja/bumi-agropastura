package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.SoilTestDto;
import com.bumi.agropastura.dto.ApiDtos.SoilTestRequest;
import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.ModuleRecalcService;
import com.bumi.agropastura.platform.NutrientRecalcService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Append-only laboratory soil tests. A second test for the same sample date is a correction: the last one wins. */
@Service
@RequiredArgsConstructor
public class SoilTestService {

    private static final RowMapper<SoilTestDto> ROW = (rs, i) -> new SoilTestDto(rs.getObject("id", UUID.class),
            rs.getObject("zone_id", UUID.class), rs.getObject("sample_date", LocalDate.class),
            rs.getBigDecimal("ec_e_ds_m"), rs.getBigDecimal("available_n_kg_ha"),
            rs.getBigDecimal("available_p_kg_ha"), rs.getBigDecimal("available_k_kg_ha"),
            rs.getBigDecimal("organic_n_kg_ha"), rs.getBigDecimal("sample_depth_cm"),
            rs.getBigDecimal("bulk_density_g_cm3"), rs.getString("input_unit"), rs.getString("pk_basis"),
            rs.getString("source"), rs.getString("quality"), rs.getString("notes"));

    private final JdbcTemplate jdbc;
    private final ModuleRecalcService recalc;
    private final NutrientRecalcService nutrients;
    private final FarmMapper farms;
    private final ObjectMapper json;
    private final Clock clock;

    @Transactional
    public UUID add(Zone zone, SoilTestRequest r, UUID userId) {
        ZoneId tz = ZoneId.of(farms.selectById(zone.getFarmId()).getTimezone());
        if (r.sampleDate().isAfter(LocalDate.now(clock.withZone(tz))))
            throw new IllegalArgumentException("sampleDate must not be in the future");
        boolean npk = r.availableN() != null || r.availableP() != null || r.availableK() != null;
        if (r.ecEDsM() == null && !npk)
            throw new IllegalArgumentException("a soil test needs ecEDsM, availableN, availableP or availableK");
        boolean nutrient = npk || r.organicN() != null;
        if ((r.availableP() != null || r.availableK() != null) && r.pkBasis() == null)
            throw new IllegalArgumentException("pkBasis is required with availableP or availableK");
        String unit = nutrient ? (r.inputUnit() == null ? "kg_ha" : r.inputUnit()) : null;

        Map<String, Object> raw = new LinkedHashMap<>();
        if (r.availableN() != null) raw.put("availableN", r.availableN());
        if (r.availableP() != null) raw.put("availableP", r.availableP());
        if (r.availableK() != null) raw.put("availableK", r.availableK());
        if (r.organicN() != null) raw.put("organicN", r.organicN());

        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into soil_tests (id, farm_id, zone_id, sample_date, ec_e_ds_m, available_n_kg_ha,
                    available_p_kg_ha, available_k_kg_ha, organic_n_kg_ha, sample_depth_cm, bulk_density_g_cm3,
                    input_unit, pk_basis, raw_input, source, quality, notes, recorded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)""", id, zone.getFarmId(),
                zone.getId(), r.sampleDate(), r.ecEDsM(), kgHa(r, unit, r.availableN(), null),
                kgHa(r, unit, r.availableP(), "P"), kgHa(r, unit, r.availableK(), "K"),
                kgHa(r, unit, r.organicN(), null), r.sampleDepthCm(), r.bulkDensityGCm3(), unit, r.pkBasis(),
                raw.isEmpty() ? null : write(raw), r.source(), r.quality(), r.notes(), userId);
        if (r.ecEDsM() != null)
            recalc.enqueueFrom(SalinityService.SALINITY, "zone", zone.getFarmId(), zone.getId(), r.sampleDate());
        if (nutrient) nutrients.lateInput(zone.getFarmId(), zone.getId(), r.sampleDate());
        return id;
    }

    /** As entered to elemental kg/ha; {@code element} P or K converts from the request's basis. */
    private static BigDecimal kgHa(SoilTestRequest r, String unit, BigDecimal entered, String element) {
        if (entered == null) return null;
        double v = entered.doubleValue();
        if ("mg_kg".equals(unit)) {
            v = NutrientUnitConverter.mgKgToKgHa(v, r.sampleDepthCm() == null ? null : r.sampleDepthCm().doubleValue(),
                    r.bulkDensityGCm3() == null ? null : r.bulkDensityGCm3().doubleValue());
        }
        if ("P".equals(element)) v = NutrientUnitConverter.elementalP(v, r.pkBasis());
        if ("K".equals(element)) v = NutrientUnitConverter.elementalK(v, r.pkBasis());
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP);
    }

    private String write(Map<String, Object> raw) {
        try {
            return json.writeValueAsString(raw);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The EC_e test in force on {@code date}: the latest sample with an EC_e on or before it. */
    public Optional<SoilTestDto> resolve(UUID zoneId, LocalDate date) {
        return jdbc.query("select * from soil_tests where zone_id = ? and sample_date <= ? and ec_e_ds_m is not null "
                + "order by sample_date desc, seq desc limit 1", ROW, zoneId, date).stream().findFirst();
    }

    public List<SoilTestDto> list(UUID zoneId) {
        return jdbc.query("select * from soil_tests where zone_id = ? order by sample_date desc, seq desc", ROW, zoneId);
    }
}
