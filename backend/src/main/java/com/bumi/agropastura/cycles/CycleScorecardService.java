package com.bumi.agropastura.cycles;

import com.bumi.agropastura.cycles.CycleDtos.Metric;
import com.bumi.agropastura.cycles.CycleDtos.ScorecardDto;
import com.bumi.agropastura.cycles.CycleDtos.TopAlert;
import com.bumi.agropastura.finance.CostingBatchDtos.CostingBatchAnalysisDto;
import com.bumi.agropastura.finance.CostingBatchService;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds and reads saved scorecards. A scorecard is never changed; newer data makes a new revision. */
@Service
@RequiredArgsConstructor
public class CycleScorecardService {

    private static final String UNIT_COST = "unit_cost_idr";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final List<CycleFactsSource> sources;
    private final CycleTargetService targets;
    private final CycleAlertQuery alerts;
    private final CostingBatchService costing;

    /** The cost figures, stored apart so they can be withheld. */
    private record Cost(Metric metric, Map<String, Object> breakdown) {}

    /** Revision 1, made when the cycle closes. Does nothing if it is already there. */
    @Transactional
    public void createFirst(UUID farmId, CycleType type, UUID subjectId) {
        lock(farmId, type, subjectId);
        if (latestRevision(type, subjectId) == 0) insert(farmId, type, subjectId, 1, null, null);
    }

    /** A new revision from the records as they are now. A reason is needed after the first. */
    @Transactional
    public ScorecardDto revise(UUID farmId, CycleType type, UUID subjectId, String reason, UUID user) {
        lock(farmId, type, subjectId);
        int revision = latestRevision(type, subjectId) + 1;
        String why = reason == null || reason.isBlank() ? null : reason.strip();
        if (revision > 1 && why == null) throw new IllegalArgumentException("reason is required");
        insert(farmId, type, subjectId, revision, why, user);
        return list(farmId, type, subjectId).get(0);
    }

    /** Newest first, with cost. The caller removes what this user may not see. */
    public List<ScorecardDto> list(UUID farmId, CycleType type, UUID subjectId) {
        return jdbc.query("select * from cycle_scorecards where farm_id = ? and subject_type = ? and subject_id = ?"
                        + " order by revision desc",
                (rs, i) -> dto(rs), farmId, type.dbValue(), subjectId);
    }

    /** The latest scorecard of each cycle that used the profile, newest cycle first. */
    public List<CycleDtos.HistoryRow> history(UUID farmId, String profileKind, UUID profileId) {
        // the kind is one of three fixed words, checked by the caller
        return jdbc.query("select s.*, v.version as profile_version from (select distinct on (subject_type, subject_id) *"
                        + " from cycle_scorecards where farm_id = ? and profile_kind = ? and profile_id = ?"
                        + " order by subject_type, subject_id, revision desc) s"
                        + " left join " + profileKind + "_profile_versions v on v.id = s.profile_version_id"
                        + " order by s.ended_on desc, s.created_at desc limit 20",
                (rs, i) -> {
                    ScorecardDto card = dto(rs);
                    return new CycleDtos.HistoryRow(card.subjectId(), card.subjectType(), card.label(),
                            rs.getObject("profile_version_id", UUID.class),
                            rs.getObject("profile_version", Integer.class), card.startedOn(), card.endedOn(),
                            card.metrics(), card.notes());
                }, farmId, profileKind, profileId);
    }

    /** Also proves the cycle belongs to the farm. The row lock keeps two revisions from taking one number. */
    private void lock(UUID farmId, CycleType type, UUID subjectId) {
        String table = switch (type) {
            case AQUA_COHORT -> "aqua_cohorts";
            case BATCH -> "batches";
            case HERD -> "animal_groups";
            case HORT_CYCLE -> "hort_cycles";
            case BIOCONVERSION_BATCH -> "bioconversion_batches";
            case PALM_BLOCK -> "blocks";
        };
        if (jdbc.queryForList("select id from " + table + " where farm_id = ? and id = ? for update",
                farmId, subjectId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private int latestRevision(CycleType type, UUID subjectId) {
        return jdbc.queryForObject("select coalesce(max(revision), 0) from cycle_scorecards"
                + " where subject_type = ? and subject_id = ?", Integer.class, type.dbValue(), subjectId);
    }

    private void insert(UUID farmId, CycleType type, UUID subjectId, int revision, String reason, UUID user) {
        CycleFacts facts = sources.stream().filter(s -> s.type() == type).findFirst()
                .orElseThrow(() -> new ConflictException("results for this cycle type are not available yet"))
                .load(farmId, subjectId);

        boolean hasCosting = type == CycleType.AQUA_COHORT || type == CycleType.BATCH || type == CycleType.HERD;
        CostingBatchAnalysisDto a = hasCosting
                ? costing.analyze(farmId, type.dbValue(), subjectId, facts.startedOn(),
                        facts.endedOn(), null, null, facts.yieldKg() == null ? null : facts.yieldKg().doubleValue())
                : null;
        List<String> costMissing = new ArrayList<>();
        // no recorded cost, or no harvest to divide by, is unknown rather than free
        if (a == null || a.totalCost() == null || a.totalCost().signum() == 0) costMissing.add("no_cost");
        if (facts.yieldKg() == null) costMissing.add("no_output");
        BigDecimal unitCost = (a != null && costMissing.isEmpty()) ? a.unitCostPerKg() : null;
        if (unitCost == null && costMissing.isEmpty()) costMissing.add("no_output");

        List<Metric> metrics = new ArrayList<>(ScorecardMath.metrics(type, facts,
                targets.latest(farmId, type, subjectId), unitCost, costMissing));
        Metric costMetric = metrics.remove(metrics.size() - 1);

        Map<String, Object> breakdown = new LinkedHashMap<>();
        if (a != null) {
            breakdown.put("currency", a.currency());
            breakdown.put("stock", a.stockCost());
            breakdown.put("labor", a.laborCost());
            breakdown.put("equipment", a.equipmentCost());
            breakdown.put("internalTransfers", a.internalTransfersCost());
            breakdown.put("coldStorage", a.coldStorageCost());
            breakdown.put("directExpenses", a.directExpensesCost());
            breakdown.put("overhead", a.overheadCost());
            breakdown.put("total", a.totalCost());
            breakdown.put("placeholderConfig", a.placeholder());
        } else {
            breakdown.put("currency", "IDR");
            breakdown.put("total", null);
            breakdown.put("placeholderConfig", false);
        }

        jdbc.update("insert into cycle_scorecards (farm_id, subject_type, subject_id, subject_label, profile_kind,"
                        + " profile_id, profile_version_id, revision, reason, started_on, ended_on, metrics, alerts,"
                        + " notes, cost, created_by) values (?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb,"
                        + " string_to_array(?, ',')::text[],?::jsonb,?)",
                farmId, type.dbValue(), subjectId, facts.label(), facts.profileKind(), facts.profileId(),
                facts.profileVersionId(), revision, reason, Date.valueOf(facts.startedOn()),
                Date.valueOf(facts.endedOn()), write(metrics),
                write(alerts.top(farmId, type, subjectId, facts.startedOn(), facts.endedOn())),
                String.join(",", facts.notes()), write(new Cost(costMetric, breakdown)), user);
    }

    private ScorecardDto dto(ResultSet rs) throws SQLException {
        List<Metric> metrics = new ArrayList<>(read(rs.getString("metrics"), new TypeReference<List<Metric>>() {}));
        Map<String, Object> breakdown = null;
        String cost = rs.getString("cost");
        if (cost != null) {
            Cost c = read(cost, new TypeReference<Cost>() {});
            metrics.add(c.metric());
            breakdown = c.breakdown();
        }
        Array notes = rs.getArray("notes");
        return new ScorecardDto(rs.getObject("id", UUID.class), rs.getString("subject_type"),
                rs.getObject("subject_id", UUID.class), rs.getString("subject_label"), rs.getInt("revision"),
                rs.getString("reason"), rs.getObject("started_on", LocalDate.class),
                rs.getObject("ended_on", LocalDate.class), metrics,
                read(rs.getString("alerts"), new TypeReference<List<TopAlert>>() {}),
                List.of((String[]) notes.getArray()), breakdown,
                rs.getObject("created_by") == null, rs.getObject("created_at", OffsetDateTime.class));
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("scorecard is not serializable", e);
        }
    }

    private <T> T read(String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored scorecard is not readable", e);
        }
    }

    static boolean isCost(Metric m) {
        return UNIT_COST.equals(m.key());
    }
}
