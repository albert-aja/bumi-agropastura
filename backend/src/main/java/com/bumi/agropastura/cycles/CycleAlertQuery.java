package com.bumi.agropastura.cycles;

import com.bumi.agropastura.cycles.CycleDtos.TopAlert;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The alerts a cycle saw most, by severity first. Costing alerts reveal finance data and are left out. */
@Component
@RequiredArgsConstructor
public class CycleAlertQuery {

    private static final int LIMIT = 5;

    private final JdbcTemplate jdbc;

    public List<TopAlert> top(UUID farmId, CycleType type, UUID subjectId, LocalDate from, LocalDate to) {
        // alerts carry no subject column: their key or details name the pond, batch or flock
        String subject = switch (type) {
            case AQUA_COHORT -> "(strpos(a.dedup_key, c.id::text) > 0 or strpos(a.dedup_key, c.water_unit_id::text) > 0)"
                    + " from anomaly_alerts a join aqua_cohorts c on c.farm_id = a.farm_id and c.id = ?";
            case BATCH -> "(a.zone_id = c.zone_id or strpos(a.dedup_key, c.id::text) > 0)"
                    + " from anomaly_alerts a join batches c on c.farm_id = a.farm_id and c.id = ?";
            case HERD -> "(strpos(a.dedup_key, c.id::text) > 0 or a.details ->> 'groupId' = c.id::text)"
                    + " from anomaly_alerts a join animal_groups c on c.farm_id = a.farm_id and c.id = ?";
            case HORT_CYCLE -> "(a.zone_id = c.zone_id or strpos(a.dedup_key, c.id::text) > 0)"
                    + " from anomaly_alerts a join hort_cycles c on c.farm_id = a.farm_id and c.id = ?";
            case BIOCONVERSION_BATCH -> "(strpos(a.dedup_key, c.id::text) > 0 or strpos(a.dedup_key, c.substrate_unit_id::text) > 0)"
                    + " from anomaly_alerts a join bioconversion_batches c on c.farm_id = a.farm_id and c.id = ?";
            case PALM_BLOCK -> "(a.zone_id in (select z.id from zones z where z.farm_id = c.farm_id and z.block_id = c.id)"
                    + " or strpos(a.dedup_key, c.id::text) > 0)"
                    + " from anomaly_alerts a join blocks c on c.farm_id = a.farm_id and c.id = ?";
        };
        int split = subject.indexOf(" from ");
        String sql = "select a.code,"
                + " (array_agg(a.severity order by case a.severity when 'CRITICAL' then 0 when 'WARNING' then 1"
                + " else 2 end))[1] as severity, sum(a.occurrence_count) as occurrences,"
                + " min(a.first_seen_date) as first_seen, max(a.last_seen_date) as last_seen"
                + subject.substring(split)
                + " where a.farm_id = ? and a.first_seen_date <= ? and a.last_seen_date >= ?"
                + " and a.code not in ('NEGATIVE_MARGIN', 'QUOTE_BELOW_BREAKEVEN') and " + subject.substring(0, split)
                + " group by a.code order by min(case a.severity when 'CRITICAL' then 0 when 'WARNING' then 1"
                + " else 2 end), occurrences desc, a.code limit " + LIMIT;
        return jdbc.query(sql,
                (rs, i) -> new TopAlert(rs.getString("code"), rs.getString("severity"), rs.getInt("occurrences"),
                        rs.getObject("first_seen", LocalDate.class), rs.getObject("last_seen", LocalDate.class)),
                subjectId, farmId, Date.valueOf(to), Date.valueOf(from));
    }
}
