package com.bumi.agropastura.cycles;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Facts for an oil palm block scorecard ({@code blocks}). Missing yield stays null. */
@Component
@RequiredArgsConstructor
public class PalmBlockFacts implements CycleFactsSource {

    private final JdbcTemplate jdbc;

    @Override
    public CycleType type() {
        return CycleType.PALM_BLOCK;
    }

    @Override
    public CycleFacts load(UUID farmId, UUID subjectId) {
        Map<String, Object> row = jdbc.queryForMap("""
                select b.code, b.name,
                       coalesce(min(hr.observed_at)::date, b.created_at::date) as started_on,
                       coalesce(max(hr.observed_at)::date, b.created_at::date) as ended_on,
                       sum(hr.quantity) filter (where lower(hr.uom) = 'kg') as yield_kg
                  from blocks b
                  left join zones z on z.block_id = b.id and z.farm_id = b.farm_id
                  left join harvest_reports hr on hr.zone_id = z.id and hr.farm_id = b.farm_id
                 where b.farm_id = ? and b.id = ?
                 group by b.id, b.code, b.name, b.created_at""",
                farmId, subjectId);
        String label = row.get("code") + " · " + row.get("name");
        LocalDate started = toLocalDate(row.get("started_on"));
        LocalDate ended = toLocalDate(row.get("ended_on"));
        if (ended == null || ended.isBefore(started)) ended = started;
        BigDecimal yieldKg = (BigDecimal) row.get("yield_kg");

        Set<String> missing = new LinkedHashSet<>();
        if (yieldKg == null) missing.add("no_harvest");

        return new CycleFacts(label, null, null, null, started, ended, yieldKg, null, null, missing, Set.of());
    }

    private static LocalDate toLocalDate(Object v) {
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof LocalDate d) return d;
        return null;
    }
}
