package com.bumi.agropastura.lineage;

import com.bumi.agropastura.lineage.LineageDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Array;
import java.sql.Date;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Links a cohort to the cohorts it came from. Nothing about either cohort is changed by linking them. */
@Service
@RequiredArgsConstructor
public class CohortLineageService {

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public CohortLineageDto lineage(UUID farmId, CohortType type, UUID id) {
        LineageNodeDto self = node(farmId, type, id, null);
        return new CohortLineageDto(type.name(), id, self.code(), self.profileVersionId(),
                related(farmId, id, "child_id", "parent"), related(farmId, id, "parent_id", "child"));
    }

    @Transactional
    public LineageLinkDto record(UUID farmId, UUID userId, LineageLinkRequest req, boolean link) {
        CohortType child = req.childType();
        CohortType parent = req.parentType();
        if (req.childId().equals(req.parentId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A cohort cannot be its own parent");
        }
        if (child != parent && !(child == CohortType.crop_batch && parent == CohortType.nursery_batch)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    child + " cannot descend from " + parent);
        }
        node(farmId, child, req.childId(), null);
        node(farmId, parent, req.parentId(), null);
        // one writer per farm, so two links cannot close a circle between their checks
        jdbc.query("select pg_advisory_xact_lock(hashtext(?))", rs -> null, "cohort-lineage:" + farmId);

        boolean linked = count("select count(*) from current_cohort_lineage where farm_id = ? and child_id = ?"
                + " and parent_id = ?", farmId, req.childId(), req.parentId()) > 0;
        if (link == linked) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, link ? "Already linked" : "Not linked");
        }
        if (link && count("""
                with recursive ancestors(id) as (
                    select ?::uuid
                    union
                    select l.parent_id from current_cohort_lineage l join ancestors a on l.child_id = a.id
                     where l.farm_id = ?
                )
                select count(*) from ancestors where id = ?
                """, req.parentId(), farmId, req.childId()) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That link would make the lineage circular");
        }

        String action = link ? "link" : "unlink";
        String note = req.note() == null || req.note().isBlank() ? null : req.note().trim();
        UUID rowId = jdbc.queryForObject("insert into cohort_lineage_links (farm_id, child_type, child_id,"
                        + " parent_type, parent_id, action, note, recorded_by) values (?, ?, ?, ?, ?, ?, ?, ?)"
                        + " returning id", UUID.class, farmId, child.name(), req.childId(), parent.name(),
                req.parentId(), action, note, userId);
        return new LineageLinkDto(rowId, child.name(), req.childId(), parent.name(), req.parentId(), action);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private List<LineageNodeDto> related(UUID farmId, UUID id, String ownColumn, String other) {
        return jdbc.query("select " + other + "_type as type, " + other + "_id as other_id, note"
                        + " from current_cohort_lineage where farm_id = ? and " + ownColumn + " = ?"
                        + " order by created_at, other_id",
                        (rs, i) -> new Object[]{rs.getString("type"), rs.getObject("other_id", UUID.class),
                                rs.getString("note")}, farmId, id)
                .stream()
                .map(r -> node(farmId, CohortType.valueOf((String) r[0]), (UUID) r[1], (String) r[2]))
                .toList();
    }

    /** The cohort as it is now, on this farm only. */
    private LineageNodeDto node(UUID farmId, CohortType type, UUID id, String note) {
        String version = type == CohortType.animal_group
                ? "(select a.species_profile_version_id from herd_profile_assignments a where a.group_id = t.id"
                        + " order by a.effective_from desc, a.created_at desc, a.id desc limit 1)"
                : type.versionColumn;
        String lots = type.traceColumn == null ? "null::text[]"
                : "(select array_agg(l.lot_code order by l.lot_code) from trace_lots l where l.farm_id = t.farm_id"
                        + " and l." + type.traceColumn + " = t.id)";
        return jdbc.query("select " + type.codeColumn + " as code, " + version + " as version_id, "
                                + type.startedColumn + " as started_on, " + lots + " as lot_codes from " + type.from
                                + " where t.id = ? and t.farm_id = ?",
                        (rs, i) -> new LineageNodeDto(type.name(), id, rs.getString("code"),
                                rs.getObject("version_id", UUID.class), toDate(rs.getDate("started_on")),
                                strings(rs.getArray("lot_codes")), note), id, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        type + " not found on this farm"));
    }

    private static LocalDate toDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? null : List.of((String[]) array.getArray());
    }
}
