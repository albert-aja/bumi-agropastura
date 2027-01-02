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

/** Facts for a black soldier fly / bioconversion batch ({@code bioconversion_batches}). */
@Component
@RequiredArgsConstructor
public class BioconversionBatchFacts implements CycleFactsSource {

    private final JdbcTemplate jdbc;

    @Override
    public CycleType type() {
        return CycleType.BIOCONVERSION_BATCH;
    }

    @Override
    public CycleFacts load(UUID farmId, UUID subjectId) {
        Map<String, Object> row = jdbc.queryForMap("""
                select b.batch_code, b.started_on, b.profile_version_id, v.profile_id,
                       (select max(e.occurred_on) from bioconversion_events e
                         where e.farm_id = b.farm_id and e.batch_id = b.id) as last_event_on,
                       (select sum(e.quantity_kg) from bioconversion_events e
                         where e.farm_id = b.farm_id and e.batch_id = b.id
                           and e.event_type = 'harvest_primary') as harvest_kg
                  from bioconversion_batches b
                  left join bioconversion_profile_versions v on v.id = b.profile_version_id
                 where b.farm_id = ? and b.id = ?""",
                farmId, subjectId);
        String label = String.valueOf(row.get("batch_code"));
        LocalDate started = toLocalDate(row.get("started_on"));
        LocalDate ended = toLocalDate(row.get("last_event_on"));
        if (ended == null || ended.isBefore(started)) ended = started;
        BigDecimal yieldKg = (BigDecimal) row.get("harvest_kg");

        Set<String> missing = new LinkedHashSet<>();
        if (yieldKg == null) missing.add("no_harvest");

        return new CycleFacts(
                label,
                null,
                (UUID) row.get("profile_id"),
                (UUID) row.get("profile_version_id"),
                started,
                ended,
                yieldKg,
                null,
                null,
                missing,
                Set.of());
    }

    private static LocalDate toLocalDate(Object v) {
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof LocalDate d) return d;
        return null;
    }
}
