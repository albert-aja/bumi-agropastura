package com.bumi.agropastura.cycles;

import com.bumi.agropastura.service.ConflictException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** Facts of a closed crop batch. */
@Component
@RequiredArgsConstructor
public class CropCycleFacts implements CycleFactsSource {

    /** Equipment logs have no zone or batch link, so they are not in the cost. */
    private static final Set<String> NOTES = Set.of("equipment_not_included");

    private final JdbcTemplate jdbc;

    private record Header(String status, String label, UUID profileId, UUID versionId, LocalDate start,
                          LocalDate end) {}

    private record Harvest(int lots, BigDecimal kg) {}

    @Override
    public CycleType type() {
        return CycleType.BATCH;
    }

    @Override
    public CycleFacts load(UUID farmId, UUID batchId) {
        Header h = jdbc.query("select b.status, z.code || ' · ' || p.name as label, p.id as profile_id,"
                                + " v.id as version_id, b.start_date, b.end_date from batches b"
                                + " join zones z on z.id = b.zone_id"
                                + " join crop_profile_versions v on v.id = b.crop_profile_version_id"
                                + " join crop_profiles p on p.id = v.crop_profile_id"
                                + " where b.farm_id = ? and b.id = ?",
                        (rs, i) -> new Header(rs.getString("status"), rs.getString("label"),
                                rs.getObject("profile_id", UUID.class), rs.getObject("version_id", UUID.class),
                                rs.getObject("start_date", LocalDate.class),
                                rs.getObject("end_date", LocalDate.class)),
                        farmId, batchId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (!"closed".equals(h.status())) {
            throw new ConflictException("the crop is not closed; there is no result yet");
        }

        // a harvest counted in bunches or crates has no weight; a partial total would not be the yield
        Harvest harvest = jdbc.queryForObject("select count(*) as lots,"
                        + " case when count(*) = count(weight_kg) then sum(weight_kg) end as kg from trace_lots"
                        + " where farm_id = ? and source_batch_id = ? and lot_kind = 'crop_harvest'"
                        + " and voided_at is null",
                (rs, i) -> new Harvest(rs.getInt("lots"), rs.getBigDecimal("kg")), farmId, batchId);
        Set<String> missing = new LinkedHashSet<>();
        if (harvest.lots() == 0) {
            missing.add("no_harvest");
        } else if (harvest.kg() == null) {
            missing.add("no_harvest_weight");
        }

        return new CycleFacts(h.label(), "crop", h.profileId(), h.versionId(), h.start(), h.end().minusDays(1),
                harvest.kg(), null, null, missing, NOTES);
    }
}
