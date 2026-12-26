package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.NutrientDtos.NutrientApplicationDto;
import com.bumi.agropastura.dto.NutrientDtos.NutrientApplicationRequest;
import com.bumi.agropastura.dto.NutrientDtos.NutrientBalanceDto;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule;
import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.NutrientRecalcService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Mineral applications (append-only, voidable) and the read side of the soil nutrient balance. */
@Service
@RequiredArgsConstructor
public class NutrientService {

    private static final RowMapper<NutrientApplicationDto> ROW = (rs, i) -> new NutrientApplicationDto(
            rs.getObject("id", UUID.class), rs.getObject("zone_id", UUID.class),
            rs.getObject("applied_date", LocalDate.class), rs.getString("product_name"),
            rs.getObject("inventory_item_id", UUID.class), rs.getBigDecimal("n_kg"), rs.getBigDecimal("p_kg"),
            rs.getBigDecimal("k_kg"), rs.getString("pk_basis"), rs.getBigDecimal("elemental_n_kg_ha"),
            rs.getBigDecimal("elemental_p_kg_ha"), rs.getBigDecimal("elemental_k_kg_ha"), rs.getString("source"),
            rs.getString("quality"), rs.getString("notes"), rs.getBoolean("is_voided"),
            rs.getObject("voided_at", OffsetDateTime.class), rs.getObject("voided_by", UUID.class),
            rs.getString("void_reason"), rs.getObject("created_at", OffsetDateTime.class));

    private final JdbcTemplate jdbc;
    private final NutrientRecalcService recalc;
    private final FarmMapper farms;
    private final ObjectMapper json;
    private final Clock clock;

    @Transactional
    public NutrientApplicationDto apply(Zone zone, NutrientApplicationRequest r, UUID userId) {
        var farm = farms.selectById(zone.getFarmId());
        if (r.appliedDate().isAfter(LocalDate.now(clock.withZone(ZoneId.of(farm.getTimezone())))))
            throw new IllegalArgumentException("appliedDate must not be in the future");
        BigDecimal n = nz(r.nKg()), p = nz(r.pKg()), k = nz(r.kKg());
        if (n.signum() == 0 && p.signum() == 0 && k.signum() == 0)
            throw new IllegalArgumentException("one of nKg, pKg, kKg must be above 0");
        if ((p.signum() > 0 || k.signum() > 0) && r.pkBasis() == null)
            throw new IllegalArgumentException("pkBasis is required with pKg or kKg");
        String basis = r.pkBasis() == null ? NutrientUnitConverter.ELEMENTAL : r.pkBasis();
        if (r.inventoryItemId() != null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from inv_items where id = ? and organization_id = ?)", Boolean.class,
                r.inventoryItemId(), farm.getOrganizationId())))
            throw new IllegalArgumentException("unknown inventoryItemId");

        double hectares = zone.getAreaM2().doubleValue() / 10_000;
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into zone_nutrient_applications (id, farm_id, zone_id, applied_date, product_name,
                    inventory_item_id, n_kg, p_kg, k_kg, pk_basis, elemental_n_kg_ha, elemental_p_kg_ha,
                    elemental_k_kg_ha, source, quality, notes, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, zone.getFarmId(), zone.getId(),
                r.appliedDate(), r.productName().trim(), r.inventoryItemId(), n, p, k, basis,
                perHectare(n.doubleValue(), hectares),
                perHectare(NutrientUnitConverter.elementalP(p.doubleValue(), basis), hectares),
                perHectare(NutrientUnitConverter.elementalK(k.doubleValue(), basis), hectares),
                r.source(), r.quality(), r.notes(), userId);
        recalc.lateInput(zone.getFarmId(), zone.getId(), r.appliedDate());
        return get(zone.getId(), id);
    }

    @Transactional
    public NutrientApplicationDto voidApplication(Zone zone, UUID id, String reason, UUID userId) {
        int updated = jdbc.update("update zone_nutrient_applications set is_voided = true, voided_at = ?, "
                        + "voided_by = ?, void_reason = ? where id = ? and zone_id = ? and not is_voided",
                OffsetDateTime.now(clock), userId, reason.trim(), id, zone.getId());
        NutrientApplicationDto row = get(zone.getId(), id);
        if (updated == 0) throw new ConflictException("this application is already voided");
        recalc.lateInput(zone.getFarmId(), zone.getId(), row.appliedDate());
        return row;
    }

    public List<NutrientApplicationDto> list(UUID zoneId, boolean includeVoided) {
        return jdbc.query("select * from zone_nutrient_applications where zone_id = ? and (? or not is_voided) "
                + "order by applied_date desc, created_at desc, id", ROW, zoneId, includeVoided);
    }

    public NutrientBalanceDto balance(Zone zone) {
        ZoneId tz = ZoneId.of(farms.selectById(zone.getFarmId()).getTimezone());
        List<String> flags = jdbc.queryForList("select distinct a.code from anomaly_alerts a "
                + "join calculation_runs r on r.id = a.opened_by_run_id where a.zone_id = ? and r.module = ? "
                + "and a.status in ('OPEN', 'ACKNOWLEDGED') order by a.code", String.class, zone.getId(),
                FloraNpkModule.KEY);
        return jdbc.query("""
                select run_id, period_start, outputs::text as outputs from calculation_results
                where module_key = ? and subject_type = 'zone' and subject_id = ? and is_latest_accepted
                order by period_start desc limit 1""", (rs, i) -> {
            Map<String, Object> o = parse(rs.getString("outputs"));
            return new NutrientBalanceDto(zone.getId(),
                    rs.getTimestamp("period_start").toInstant().atZone(tz).toLocalDate(),
                    rs.getObject("run_id", UUID.class),
                    num(o, "nCloseKgHa"), num(o, "pCloseKgHa"), num(o, "kCloseKgHa"), num(o, "nOrgCloseKgHa"),
                    num(o, "actualUptakeNKgHa"), num(o, "actualUptakePKgHa"), num(o, "actualUptakeKKgHa"),
                    num(o, "shortfallNKgHa"), num(o, "shortfallPKgHa"), num(o, "shortfallKKgHa"),
                    num(o, "nLeachedKgHa"), num(o, "creditNKgHa"), num(o, "creditPKgHa"), num(o, "creditKKgHa"),
                    flags);
        }, FloraNpkModule.KEY, zone.getId()).stream().findFirst().orElseGet(() -> new NutrientBalanceDto(zone.getId(),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, flags));
    }

    private NutrientApplicationDto get(UUID zoneId, UUID id) {
        return jdbc.query("select * from zone_nutrient_applications where id = ? and zone_id = ?", ROW, id, zoneId)
                .stream().findFirst().orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private Map<String, Object> parse(String text) {
        try {
            return json.readValue(text, new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored outputs are not an object", e);
        }
    }

    private static Double num(Map<String, Object> m, String key) {
        return m.get(key) instanceof Number n ? n.doubleValue() : null;
    }

    private static BigDecimal perHectare(double kg, double hectares) {
        return BigDecimal.valueOf(kg / hectares).setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
