package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.NutrientDtos.NutrientBalanceDto;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read side of the flora.npk@1 soil nutrient balance. Inputs live in the block fertilizer ledger. */
@Service
@RequiredArgsConstructor
public class NutrientService {

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final ObjectMapper json;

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
                    num(o, "appliedNKgHa"), num(o, "appliedPKgHa"), num(o, "appliedKKgHa"),
                    flags);
        }, FloraNpkModule.KEY, zone.getId()).stream().findFirst().orElseGet(() -> new NutrientBalanceDto(zone.getId(),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, flags));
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
}
