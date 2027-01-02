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

/** Facts for a garden / horticulture cycle ({@code hort_cycles}). Missing yield stays null. */
@Component
@RequiredArgsConstructor
public class HortCycleFacts implements CycleFactsSource {

    private final JdbcTemplate jdbc;

    @Override
    public CycleType type() {
        return CycleType.HORT_CYCLE;
    }

    @Override
    public CycleFacts load(UUID farmId, UUID subjectId) {
        Map<String, Object> row = jdbc.queryForMap("""
                select c.cycle_code, c.crop_name, c.sown_on, c.harvested_on, c.expected_harvest_on, c.yield_kg
                  from hort_cycles c
                 where c.farm_id = ? and c.id = ?""",
                farmId, subjectId);
        String label = row.get("cycle_code") + " · " + row.get("crop_name");
        LocalDate started = toLocalDate(row.get("sown_on"));
        LocalDate ended = toLocalDate(row.get("harvested_on"));
        if (ended == null) ended = toLocalDate(row.get("expected_harvest_on"));
        if (ended == null || ended.isBefore(started)) ended = started;
        BigDecimal yieldKg = (BigDecimal) row.get("yield_kg");

        Set<String> missing = new LinkedHashSet<>();
        if (yieldKg == null) missing.add("no_harvest_weight");

        return new CycleFacts(label, null, null, null, started, ended, yieldKg, null, null, missing, Set.of());
    }

    private static LocalDate toLocalDate(Object v) {
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof LocalDate d) return d;
        return null;
    }
}
