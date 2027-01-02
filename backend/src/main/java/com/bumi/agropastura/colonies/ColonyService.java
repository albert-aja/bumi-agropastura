package com.bumi.agropastura.colonies;

import com.bumi.agropastura.colonies.ColonyDtos.*;
import com.bumi.agropastura.livestock.HerdLedger;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.HerdEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Hives of colony-tracked herds. A hive is a row of {@code lvs_animals}, so its loss, its moves and its honey stay in
 * the one herd ledger and the herd's head count is the number of hives.
 */
@Service
@RequiredArgsConstructor
public class ColonyService {

    /** How the herd {@code g} is counted on the day given as the parameter. */
    private static final String TRACKING_MODE = "(select v.tracking_mode from herd_profile_assignments a"
            + " join species_profile_versions v on v.id = a.species_profile_version_id"
            + " where a.farm_id = g.farm_id and a.group_id = g.id and a.effective_from <= ?"
            + " order by a.effective_from desc, a.created_at desc limit 1)";

    /**
     * Each table is read once, not once per hive: the row-level policies cost more than the joins. A hive that came
     * back has a new row; it stands for the old one, and {@code line} keeps the history of both together.
     */
    private static final String COLONIES = """
            with herd as materialized (
                select g.id, g.code from animal_groups g where g.farm_id = ? and %s = 'colony'),
            hive as materialized (
                select c.id, c.group_id, g.code as herd_code, c.tag, c.status, c.parent_colony_id, c.birth_date,
                       case when c.previous_id is null then array[c.id]
                            else array(select lvs_animal_line(c.id)) end as line
                  from herd g join lvs_animals c on c.group_id = g.id
                 where c.farm_id = ?
                   and c.id not in (select r.previous_id from lvs_animals r
                                     where r.farm_id = ? and r.previous_id is not null)),
            output as materialized (
                select e.animal_id, e.uom, e.quantity, livestock_day(e.farm_id, e.observed_at) as day
                  from livestock_events e
                 where e.farm_id = ? and e.event_type = 'output' and e.product = 'honey' and e.animal_id is not null),
            honey as (
                -- a single figure in another unit makes the weight of the whole period unknown
                select h.id, case when bool_and(o.uom is not distinct from 'kg' and o.quantity is not null)
                                  then sum(o.quantity) end as honey_kg, max(o.day) as last_harvest_on
                  from hive h join output o on o.animal_id = any(h.line)
                 where o.day between ? and ? group by h.id),
            finding as materialized (
                select n.* from colony_inspections n
                 where n.farm_id = ?
                   and n.id not in (select x.corrects_id from colony_inspections x
                                     where x.farm_id = ? and x.corrects_id is not null)),
            latest as (
                select distinct on (h.id) h.id as hive_id, f.*
                  from hive h join finding f on f.colony_id = any(h.line)
                 order by h.id, f.inspected_on desc, f.created_at desc)
            select h.id as colony_id, h.group_id, h.tag, h.status, h.parent_colony_id, p.tag as parent_tag,
                   h.birth_date, y.honey_kg, y.last_harvest_on, i.*
              from hive h
              left join lvs_animals p on p.id = h.parent_colony_id
              left join honey y on y.id = h.id
              left join latest i on i.hive_id = h.id
             order by h.herd_code, h.status <> 'active', h.tag
            """.formatted(TRACKING_MODE);

    private final JdbcTemplate jdbc;
    private final HerdLedger ledger;

    @Transactional
    public ColonyDto split(UUID farmId, UUID colonyId, SplitRequest req, UUID user) {
        ledger.requireNotFuture(farmId, req.splitOn());
        ColonyDto parent = lockedColony(farmId, colonyId);
        if (!"active".equals(parent.status())) {
            throw new ConflictException("the colony is already " + parent.status());
        }
        // without a start date, the day the hive was registered is the earliest day it is known
        requireNotBefore(parent.startedOn() != null ? parent.startedOn() : registeredOn(farmId, colonyId),
                req.splitOn());
        UUID child = jdbc.queryForObject(
                "insert into lvs_animals (organization_id, farm_id, group_id, tag, sex, birth_date, parent_colony_id,"
                        + " created_by) select organization_id, farm_id, group_id, ?, 'unknown', ?, id, ?"
                        + " from lvs_animals where id = ? returning id",
                UUID.class, req.newTag().trim(), req.splitOn(), user, colonyId);
        ledger.insertEvent(farmId, parent.groupId(), "birth", 1, child, null, null, trimmed(req.note()),
                req.splitOn(), user);
        return colony(farmId, child);
    }

    @Transactional
    public InspectionDto inspect(UUID farmId, UUID colonyId, InspectionRequest req, UUID user) {
        ledger.requireNotFuture(farmId, req.inspectedOn());
        String pestNote = trimmed(req.pestNote());
        String note = trimmed(req.note());
        if (Stream.of(req.queenSeen(), req.brood(), req.stores(), req.temperament(), pestNote, note)
                .allMatch(Objects::isNull)) {
            throw new IllegalArgumentException("an inspection needs at least one observation");
        }
        requireNotBefore(lockedColony(farmId, colonyId).startedOn(), req.inspectedOn());
        if (req.correctsId() != null) {
            requireCorrectable(colonyId, req.correctsId());
        }
        return jdbc.queryForObject(
                "insert into colony_inspections (farm_id, colony_id, inspected_on, queen_seen, brood, stores,"
                        + " temperament, pest_note, note, corrects_id, recorded_by)"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning *",
                (rs, i) -> inspection(rs),
                farmId, colonyId, req.inspectedOn(), req.queenSeen(), req.brood(), req.stores(), req.temperament(),
                pestNote, note, req.correctsId(), user);
    }

    @Transactional(readOnly = true)
    public ColonyListDto list(UUID farmId, LocalDate requestedFrom, LocalDate requestedTo) {
        LocalDate today = ledger.today(farmId);
        LocalDate to = requestedTo == null ? today : requestedTo;
        LocalDate from = requestedFrom == null ? to.minusYears(1).plusDays(1) : requestedFrom;
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be after to");
        }
        List<ColonyHerdDto> herds = jdbc.query(
                "select g.id, g.code, g.name, " + HerdEventService.HEAD_COUNT + " as heads from animal_groups g"
                        + " where g.farm_id = ? and " + TRACKING_MODE + " = 'colony' order by g.code",
                (rs, i) -> new ColonyHerdDto(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getString("name"), rs.getInt("heads")),
                farmId, today);
        List<ColonyRowDto> colonies = jdbc.query(
                COLONIES,
                (rs, n) -> new ColonyRowDto(rs.getObject("colony_id", UUID.class),
                        rs.getObject("group_id", UUID.class), rs.getString("tag"), rs.getString("status"),
                        rs.getObject("parent_colony_id", UUID.class), rs.getString("parent_tag"),
                        rs.getObject("birth_date", LocalDate.class), rs.getBigDecimal("honey_kg"),
                        rs.getObject("last_harvest_on", LocalDate.class),
                        rs.getObject("id") == null ? null : inspection(rs)),
                farmId, today, farmId, farmId, farmId, from, to, farmId, farmId);
        return new ColonyListDto(from, to, herds, colonies);
    }

    /** Locks the herd first, like every other herd write, then reads the hive as it is under that lock. */
    private ColonyDto lockedColony(UUID farmId, UUID colonyId) {
        ledger.lockGroup(farmId, colony(farmId, colonyId).groupId());
        ColonyDto colony = colony(farmId, colonyId);
        String mode = jdbc.queryForObject("select " + TRACKING_MODE + " from animal_groups g where g.id = ?",
                String.class, ledger.today(farmId), colony.groupId());
        if (!"colony".equals(mode)) {
            throw new ConflictException("NOT_COLONY_TRACKED: this herd is not counted by colony");
        }
        return colony;
    }

    private LocalDate registeredOn(UUID farmId, UUID colonyId) {
        return jdbc.queryForObject("select livestock_day(farm_id, created_at) from lvs_animals"
                + " where id = ? and farm_id = ?", LocalDate.class, colonyId, farmId);
    }

    private static void requireNotBefore(LocalDate start, LocalDate day) {
        if (start != null && day.isBefore(start)) {
            throw new ConflictException("the colony started on " + start);
        }
    }

    private ColonyDto colony(UUID farmId, UUID colonyId) {
        return jdbc.query("select id, group_id, tag, status, parent_colony_id, birth_date from lvs_animals"
                                + " where id = ? and farm_id = ?",
                        (rs, i) -> new ColonyDto(rs.getObject("id", UUID.class), rs.getObject("group_id", UUID.class),
                                rs.getString("tag"), rs.getString("status"),
                                rs.getObject("parent_colony_id", UUID.class),
                                rs.getObject("birth_date", LocalDate.class)),
                        colonyId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private void requireCorrectable(UUID colonyId, UUID inspectionId) {
        List<Boolean> corrected = jdbc.queryForList(
                "select exists (select 1 from colony_inspections x where x.corrects_id = n.id)"
                        + " from colony_inspections n where n.id = ? and n.colony_id = ?",
                Boolean.class, inspectionId, colonyId);
        if (corrected.isEmpty()) {
            throw new ConflictException("the inspection to correct does not belong to this colony");
        }
        if (corrected.get(0)) {
            throw new ConflictException("the inspection was already corrected; correct the newer one");
        }
    }

    private static InspectionDto inspection(ResultSet rs) throws SQLException {
        return new InspectionDto(rs.getObject("id", UUID.class), rs.getObject("inspected_on", LocalDate.class),
                (Boolean) rs.getObject("queen_seen"), rs.getString("brood"), rs.getString("stores"),
                rs.getString("temperament"), rs.getString("pest_note"), rs.getString("note"));
    }

    private static String trimmed(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
