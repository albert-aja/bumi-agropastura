package com.bumi.agropastura.loss;

import com.bumi.agropastura.loss.LossDtos.LossRuleDto;
import com.bumi.agropastura.loss.LossDtos.LossType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Marks a costly loss as not final. The loss itself stays recorded and counted. */
@Service
@RequiredArgsConstructor
public class LossReviewService {

    private static final Set<String> CATTLE = Set.of("cattle", "buffalo");

    private final JdbcTemplate jdbc;
    private final LossRuleService rules;

    private record Entry(UUID id, BigDecimal quantity, BigDecimal kg, UUID recordedBy) {}

    /** SQL condition: the entry with this table alias was rejected, so it must not count as a loss. */
    public static String rejected(LossType type, String alias) {
        return "exists (select 1 from loss_reviews lr join loss_decisions ld on ld.review_id = lr.id"
                + " where lr.loss_type = '" + type.db() + "' and lr.record_id = " + alias + ".id"
                + " and ld.decision = 'rejected')";
    }

    /**
     * Held to the end of the transaction, so that two entries written at the same time, or an entry and a decision,
     * see each other in the day's total. Take it after the row lock of the herd, cohort or lot.
     */
    void lockSubject(LossType type, UUID subjectId) {
        jdbc.queryForList("select pg_advisory_xact_lock(hashtextextended(?, 0))", type.db() + ":" + subjectId);
    }

    /** The farm-local date the day totals are counted on. */
    public LocalDate farmDay(UUID farmId, Timestamp at) {
        return jdbc.queryForObject("select livestock_day(?, ?)", Date.class, farmId, at).toLocalDate();
    }

    /**
     * Call inside the writer's transaction, after the insert. When the day's total for {@code subjectId} reaches
     * the limit, every entry of that day is flagged; entries already flagged are left alone.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onRecorded(UUID farmId, LossType type, UUID recordId, UUID subjectId, LocalDate day,
                           BigDecimal quantity, BigDecimal kg, UUID user) {
        LossRuleDto rule = rules.farmRules(farmId).stream()
                .filter(r -> r.lossType() == type).findFirst().orElseThrow();
        if (!rule.enabled() || (type == LossType.CATTLE_DEATH && !isCattle(subjectId))) return;
        lockSubject(type, subjectId);

        List<Entry> entries = new ArrayList<>(otherEntries(farmId, type, recordId, subjectId, day));
        entries.add(new Entry(recordId, quantity, kg, user));
        if (!reaches(entries, Entry::quantity, rule.minQuantity()) && !reaches(entries, Entry::kg, rule.minKg())) {
            return;
        }
        for (Entry e : entries) {
            jdbc.update("insert into loss_reviews (farm_id, loss_type, record_id, subject_id, loss_day, quantity, kg,"
                            + " recorded_by) values (?,?,?,?,?,?,?,?) on conflict (loss_type, record_id) do nothing",
                    farmId, type.db(), e.id(), subjectId, Date.valueOf(day), e.quantity(), e.kg(), e.recordedBy());
        }
    }

    private static boolean reaches(List<Entry> entries, Function<Entry, BigDecimal> amount, BigDecimal limit) {
        return limit != null && entries.stream().map(amount).filter(a -> a != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(limit) >= 0;
    }

    private boolean isCattle(UUID groupId) {
        return CATTLE.contains(jdbc.queryForObject("select species from animal_groups where id = ?",
                String.class, groupId));
    }

    /** The day's other entries that still stand: not rejected, corrected away or reversed. */
    private List<Entry> otherEntries(UUID farmId, LossType type, UUID recordId, UUID subjectId, LocalDate day) {
        String source = switch (type) {
            // deaths during a transport trip have their own review
            case CATTLE_DEATH -> "select e.id, e.head as quantity, null::numeric as kg, e.recorded_by"
                    + " from livestock_events e where e.farm_id = ? and e.group_id = ?"
                    + " and e.event_type = 'mortality' and e.trip_id is null"
                    + " and livestock_day(e.farm_id, e.observed_at) = ?";
            case POND_MORTALITY -> "select e.id, e.count_qty as quantity, e.weight_kg as kg, e.recorded_by"
                    + " from aqua_cohort_events e where e.farm_id = ? and e.cohort_id = ?"
                    + " and e.event_type = 'mortality' and not e.voided"
                    + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)"
                    + " and livestock_day(e.farm_id, e.event_at) = ?";
            case HARVEST_WRITEOFF -> "select e.id, e.bunches as quantity, null::numeric as kg, e.recorded_by"
                    + " from harvest_write_offs e where e.farm_id = ? and e.zone_id = ?"
                    + " and livestock_day(e.farm_id, e.created_at) = ?";
            case COLD_SPOILAGE -> "select e.id, null::numeric as quantity, -e.quantity_kg as kg, e.recorded_by"
                    + " from cold_lot_movements e where e.farm_id = ? and e.lot_id = ?"
                    + " and e.movement_type = 'SPOILAGE_OUT'"
                    + " and not exists (select 1 from cold_lot_movements n where n.reverses_movement_id = e.id"
                    + "   and n.movement_type = 'REVERSAL' and n.quantity_kg = -e.quantity_kg)"
                    + " and livestock_day(e.farm_id, e.moved_at) = ?";
        };
        return jdbc.query(source + " and e.id <> ? and not " + rejected(type, "e"),
                (rs, i) -> new Entry(rs.getObject("id", UUID.class), rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("kg"), rs.getObject("recorded_by", UUID.class)),
                farmId, subjectId, Date.valueOf(day), recordId);
    }
}
