package com.bumi.agropastura.health;

import com.bumi.agropastura.health.HealthDtos.*;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.WorkOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Pest scouting records, vet visits, and audit evidence export (D8).
 * Advisory observations only — never diagnoses. Missing vet costs stay NULL / incomplete.
 */
@Service
@RequiredArgsConstructor
public class HealthService {

    public static final String ADVISORY_DISCLAIMER =
            "Advisory observations and audit evidence only. This system does not diagnose pests, crop diseases, or animal health conditions.";

    private static final String SCOUTING_SELECT =
            "select s.id, s.block_id, b.code as block_code, s.zone_id, z.code as zone_code,"
                    + " s.scouted_date, s.scouted_at, s.category, s.agent_name, s.severity,"
                    + " s.affected_pct, s.sample_count, s.observed_signs, s.advisory_action,"
                    + " s.corrects_id, s.created_at"
                    + " from current_pest_scouting_records s"
                    + " left join blocks b on b.id = s.block_id and b.farm_id = s.farm_id"
                    + " left join zones z on z.id = s.zone_id and z.farm_id = s.farm_id";

    private static final String VET_SELECT =
            "select v.id, v.group_id, g.code as group_code, v.animal_id, v.visit_date, v.observed_at,"
                    + " v.vet_name, v.vet_license, v.reason, v.observed_signs, v.advisory_note,"
                    + " v.follow_up_date, v.visit_cost_idr, v.currency, v.inv_lot_id, il.lot_code as inv_lot_code,"
                    + " v.inv_ledger_id, v.withdrawal_days, v.corrects_id, v.created_at"
                    + " from current_vet_visits v"
                    + " left join animal_groups g on g.id = v.group_id and g.farm_id = v.farm_id"
                    + " left join inv_lots il on il.id = v.inv_lot_id and il.farm_id = v.farm_id";

    private final JdbcTemplate jdbc;

    @Transactional
    public PestScoutingDto recordScouting(UUID farmId, PestScoutingRequest r, UUID user, boolean canCorrect) {
        if (r.blockId() == null && r.zoneId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "blockId or zoneId is required");
        }
        if (r.correctsId() != null) {
            if (!canCorrect) throw new AccessDeniedException("only supervisors and above may correct or void scouting records");
            requireCorrectable("pest_scouting_records", farmId, r.correctsId());
        }
        UUID blockId = r.blockId();
        if (r.zoneId() != null) {
            List<UUID> zoneBlocks = jdbc.queryForList(
                    "select block_id from zones where id = ? and farm_id = ?", UUID.class, r.zoneId(), farmId);
            if (zoneBlocks.isEmpty()) throw new AccessDeniedException("access denied");
            if (blockId == null) blockId = zoneBlocks.get(0);
        }
        if (blockId != null && !exists("select 1 from blocks where id = ? and farm_id = ?", blockId, farmId)) {
            throw new AccessDeniedException("access denied");
        }
        Timestamp at = WorkOrderService.deviceTime(r.scoutedAt());
        LocalDate day = LocalDate.ofInstant(at.toInstant(), farmZone(farmId));
        boolean voided = Boolean.TRUE.equals(r.voided());
        jdbc.update("insert into pest_scouting_records (id, farm_id, block_id, zone_id, scouted_at, scouted_date,"
                        + " category, agent_name, severity, affected_pct, sample_count, observed_signs,"
                        + " advisory_action, recorded_by, corrects_id, voided)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, blockId, r.zoneId(), at, Date.valueOf(day),
                r.category(), r.agentName().trim(), r.severity(), r.affectedPct(), r.sampleCount(),
                blankToNull(r.observedSigns()), blankToNull(r.advisoryAction()), user, r.correctsId(), voided);
        if (voided) {
            return new PestScoutingDto(r.id(), blockId, null, r.zoneId(), null, day,
                    at.toInstant().atOffset(ZoneOffset.UTC), r.category(), r.agentName().trim(), r.severity(),
                    r.affectedPct(), r.sampleCount(), blankToNull(r.observedSigns()),
                    blankToNull(r.advisoryAction()), r.correctsId(), OffsetDateTime.now(ZoneOffset.UTC));
        }
        return jdbc.queryForObject(SCOUTING_SELECT + " where s.id = ? and s.farm_id = ?",
                (rs, i) -> mapScouting(rs), r.id(), farmId);
    }

    public List<PestScoutingDto> listScouting(UUID farmId, LocalDate from, LocalDate to,
                                              UUID zoneId, String category, String severity) {
        StringBuilder sql = new StringBuilder(SCOUTING_SELECT + " where s.farm_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (from != null) { sql.append(" and s.scouted_date >= ?"); args.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" and s.scouted_date <= ?"); args.add(Date.valueOf(to)); }
        if (zoneId != null) { sql.append(" and s.zone_id = ?"); args.add(zoneId); }
        if (category != null && !category.isBlank()) { sql.append(" and s.category = ?"); args.add(category.trim()); }
        if (severity != null && !severity.isBlank()) { sql.append(" and s.severity = ?"); args.add(severity.trim()); }
        sql.append(" order by s.scouted_date desc, s.created_at desc limit 500");
        return jdbc.query(sql.toString(), (rs, i) -> mapScouting(rs), args.toArray());
    }

    @Transactional
    public VetVisitDto recordVetVisit(UUID farmId, VetVisitRequest r, UUID user) {
        if (r.correctsId() != null) {
            requireCorrectable("vet_visits", farmId, r.correctsId());
        }
        if (r.groupId() != null && !exists("select 1 from animal_groups where id = ? and farm_id = ?", r.groupId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (r.animalId() != null && !exists("select 1 from lvs_animals where id = ? and farm_id = ?", r.animalId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (r.invLotId() != null && !exists("select 1 from inv_lots where id = ? and farm_id = ?", r.invLotId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (r.invLedgerId() != null && !exists(
                "select 1 from inv_ledger where id = ? and farm_id = ? and movement_type = 'issue'",
                r.invLedgerId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        Timestamp at = WorkOrderService.deviceTime(r.observedAt());
        LocalDate day = LocalDate.ofInstant(at.toInstant(), farmZone(farmId));
        BigDecimal cost = r.visitCostIdr() == null ? null : r.visitCostIdr().setScale(2, RoundingMode.HALF_UP);
        boolean voided = Boolean.TRUE.equals(r.voided());
        jdbc.update("insert into vet_visits (id, farm_id, group_id, animal_id, visit_date, observed_at,"
                        + " vet_name, vet_license, reason, observed_signs, advisory_note, follow_up_date,"
                        + " visit_cost_idr, inv_lot_id, inv_ledger_id, withdrawal_days, recorded_by, corrects_id, voided)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, r.groupId(), r.animalId(), Date.valueOf(day), at,
                r.vetName().trim(), blankToNull(r.vetLicense()), r.reason().trim(),
                blankToNull(r.observedSigns()), blankToNull(r.advisoryNote()),
                r.followUpDate() == null ? null : Date.valueOf(r.followUpDate()),
                cost, r.invLotId(), r.invLedgerId(), r.withdrawalDays(), user, r.correctsId(), voided);
        if (voided) {
            return new VetVisitDto(r.id(), r.groupId(), null, r.animalId(), day,
                    at.toInstant().atOffset(ZoneOffset.UTC), r.vetName().trim(), blankToNull(r.vetLicense()),
                    r.reason().trim(), blankToNull(r.observedSigns()), blankToNull(r.advisoryNote()),
                    r.followUpDate(), cost, "IDR", r.invLotId(), null, r.invLedgerId(), r.withdrawalDays(),
                    r.correctsId(), OffsetDateTime.now(ZoneOffset.UTC));
        }
        return jdbc.queryForObject(VET_SELECT + " where v.id = ? and v.farm_id = ?",
                (rs, i) -> mapVet(rs, true), r.id(), farmId);
    }

    public List<VetVisitDto> listVetVisits(UUID farmId, LocalDate from, LocalDate to, UUID groupId, boolean includeCost) {
        StringBuilder sql = new StringBuilder(VET_SELECT + " where v.farm_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (from != null) { sql.append(" and v.visit_date >= ?"); args.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" and v.visit_date <= ?"); args.add(Date.valueOf(to)); }
        if (groupId != null) { sql.append(" and v.group_id = ?"); args.add(groupId); }
        sql.append(" order by v.visit_date desc, v.created_at desc limit 500");
        return jdbc.query(sql.toString(), (rs, i) -> mapVet(rs, includeCost), args.toArray());
    }

    public AuditEvidencePackDto auditPack(UUID farmId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
        }
        List<PestScoutingDto> scouting = listScouting(farmId, from, to, null, null, null);
        List<VetVisitDto> visits = listVetVisits(farmId, from, to, null, true);

        BigDecimal knownVetCost = BigDecimal.ZERO;
        int unpricedVisits = 0;
        for (VetVisitDto v : visits) {
            if (v.visitCostIdr() == null) unpricedVisits++;
            else knownVetCost = knownVetCost.add(v.visitCostIdr());
        }

        List<AuditTreatmentItemDto> cropTreatments = jdbc.query(
                "select t.id, t.applied_date, z.code as target_code, t.product_name, il.lot_code as inv_lot_code,"
                        + " t.inv_ledger_id, t.quantity_used, t.uom_code, t.phi_days, t.phi_until_date, t.notes"
                        + " from crop_treatments t"
                        + " join zones z on z.id = t.zone_id and z.farm_id = t.farm_id"
                        + " left join inv_lots il on il.id = t.inv_lot_id and il.farm_id = t.farm_id"
                        + " where t.farm_id = ? and t.applied_date between ? and ?"
                        + " order by t.applied_date desc, t.created_at desc",
                (rs, i) -> new AuditTreatmentItemDto(
                        rs.getObject("id", UUID.class), "crop", rs.getObject("applied_date", LocalDate.class),
                        rs.getString("target_code"), rs.getString("product_name"), rs.getString("inv_lot_code"),
                        rs.getObject("inv_ledger_id", UUID.class), rs.getBigDecimal("quantity_used"),
                        rs.getString("uom_code"), rs.getInt("phi_days"),
                        rs.getObject("phi_until_date", LocalDate.class), rs.getString("notes")),
                farmId, Date.valueOf(from), Date.valueOf(to));

        List<AuditTreatmentItemDto> livestockTreatments = jdbc.query(
                "select e.id, (e.observed_at at time zone f.timezone)::date as applied_date,"
                        + " g.code as target_code, coalesce(e.item, e.event_type) as product_name,"
                        + " il.lot_code as inv_lot_code, e.inv_ledger_id, e.quantity, e.uom,"
                        + " e.withdrawal_days, e.note"
                        + " from livestock_events e"
                        + " join farms f on f.id = e.farm_id"
                        + " join animal_groups g on g.id = e.group_id and g.farm_id = e.farm_id"
                        + " left join inv_lots il on il.id = e.inv_lot_id and il.farm_id = e.farm_id"
                        + " where e.farm_id = ? and e.event_type in ('treatment', 'vaccination')"
                        + " and (e.observed_at at time zone f.timezone)::date between ? and ?"
                        + " order by e.observed_at desc",
                (rs, i) -> {
                    LocalDate applied = rs.getObject("applied_date", LocalDate.class);
                    Integer wd = (Integer) rs.getObject("withdrawal_days");
                    LocalDate safe = wd != null && wd > 0 ? applied.plusDays(wd) : null;
                    return new AuditTreatmentItemDto(
                            rs.getObject("id", UUID.class), "livestock", applied,
                            rs.getString("target_code"), rs.getString("product_name"), rs.getString("inv_lot_code"),
                            rs.getObject("inv_ledger_id", UUID.class), rs.getBigDecimal("quantity"),
                            rs.getString("uom"), wd, safe, rs.getString("note"));
                }, farmId, Date.valueOf(from), Date.valueOf(to));

        List<AuditTreatmentItemDto> allTreatments = new ArrayList<>(cropTreatments);
        allTreatments.addAll(livestockTreatments);

        List<AuditConflictItemDto> conflicts = jdbc.query(
                "select c.id, c.zone_id, z.code as zone_code, c.harvest_report_id, c.treatment_id,"
                        + " t.product_name, c.detected_on, c.created_at"
                        + " from compliance_conflicts c"
                        + " join farms f on f.id = c.farm_id"
                        + " join zones z on z.id = c.zone_id and z.farm_id = c.farm_id"
                        + " join crop_treatments t on t.id = c.treatment_id and t.farm_id = c.farm_id"
                        + " where c.farm_id = ? and (t.applied_date between ? and ?"
                        + " or (c.created_at at time zone f.timezone)::date between ? and ?)"
                        + " order by c.created_at desc",
                (rs, i) -> new AuditConflictItemDto(
                        rs.getObject("id", UUID.class), rs.getObject("zone_id", UUID.class),
                        rs.getString("zone_code"), rs.getObject("harvest_report_id", UUID.class),
                        rs.getObject("treatment_id", UUID.class), rs.getString("product_name"),
                        rs.getString("detected_on"), rs.getObject("created_at", OffsetDateTime.class)),
                farmId, Date.valueOf(from), Date.valueOf(to), Date.valueOf(from), Date.valueOf(to));

        List<AuditQuarantineItemDto> quarantines = new ArrayList<>();
        quarantines.addAll(jdbc.query(
                "select q.id, g.code as target_code, q.reason, q.starts_at, q.released_at"
                        + " from quarantine_holds q"
                        + " join farms f on f.id = q.farm_id"
                        + " join animal_groups g on g.id = q.group_id and g.farm_id = q.farm_id"
                        + " where q.farm_id = ? and (q.starts_at at time zone f.timezone)::date between ? and ?"
                        + " order by q.starts_at desc",
                (rs, i) -> new AuditQuarantineItemDto(
                        rs.getObject("id", UUID.class), "herd_hold", rs.getString("target_code"),
                        rs.getString("reason"), rs.getObject("starts_at", OffsetDateTime.class),
                        rs.getObject("released_at", OffsetDateTime.class), null),
                farmId, Date.valueOf(from), Date.valueOf(to)));

        quarantines.addAll(jdbc.query(
                "select l.id, l.lot_code as target_code, coalesce(l.quarantine_reason, 'QUARANTINED') as reason,"
                        + " l.created_at as started_at, l.quarantine_released_at, l.quarantine_release_reason"
                        + " from trace_lots l join farms f on f.id = l.farm_id"
                        + " where l.farm_id = ? and (l.status = 'quarantined' or l.quarantine_reason is not null)"
                        + " and coalesce(l.harvested_on, (l.created_at at time zone f.timezone)::date) between ? and ?"
                        + " order by l.created_at desc",
                (rs, i) -> new AuditQuarantineItemDto(
                        rs.getObject("id", UUID.class), "production_lot", rs.getString("target_code"),
                        rs.getString("reason"), rs.getObject("started_at", OffsetDateTime.class),
                        rs.getObject("quarantine_released_at", OffsetDateTime.class),
                        rs.getString("quarantine_release_reason")),
                farmId, Date.valueOf(from), Date.valueOf(to)));

        return new AuditEvidencePackDto(
                from, to, ADVISORY_DISCLAIMER, "IDR",
                scouting.size(), cropTreatments.size(), livestockTreatments.size(),
                conflicts.size(), visits.size(), quarantines.size(),
                knownVetCost, unpricedVisits, unpricedVisits > 0,
                scouting, allTreatments, conflicts, visits, quarantines);
    }

    private void requireCorrectable(String table, UUID farmId, UUID correctsId) {
        if (!exists("select 1 from " + table + " where id = ? and farm_id = ?", correctsId, farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (exists("select 1 from " + table + " where corrects_id = ?", correctsId)) {
            throw new ConflictException("record is already superseded");
        }
    }

    private ZoneId farmZone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    private boolean exists(String sql, Object... args) {
        return !jdbc.queryForList(sql, args).isEmpty();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static PestScoutingDto mapScouting(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new PestScoutingDto(
                rs.getObject("id", UUID.class),
                rs.getObject("block_id", UUID.class),
                rs.getString("block_code"),
                rs.getObject("zone_id", UUID.class),
                rs.getString("zone_code"),
                rs.getObject("scouted_date", LocalDate.class),
                rs.getObject("scouted_at", OffsetDateTime.class),
                rs.getString("category"),
                rs.getString("agent_name"),
                rs.getString("severity"),
                rs.getBigDecimal("affected_pct"),
                (Integer) rs.getObject("sample_count"),
                rs.getString("observed_signs"),
                rs.getString("advisory_action"),
                rs.getObject("corrects_id", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private static VetVisitDto mapVet(java.sql.ResultSet rs, boolean includeCost) throws java.sql.SQLException {
        return new VetVisitDto(
                rs.getObject("id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getString("group_code"),
                rs.getObject("animal_id", UUID.class),
                rs.getObject("visit_date", LocalDate.class),
                rs.getObject("observed_at", OffsetDateTime.class),
                rs.getString("vet_name"),
                rs.getString("vet_license"),
                rs.getString("reason"),
                rs.getString("observed_signs"),
                rs.getString("advisory_note"),
                rs.getObject("follow_up_date", LocalDate.class),
                includeCost ? rs.getBigDecimal("visit_cost_idr") : null,
                includeCost ? rs.getString("currency") : null,
                rs.getObject("inv_lot_id", UUID.class),
                rs.getString("inv_lot_code"),
                rs.getObject("inv_ledger_id", UUID.class),
                (Integer) rs.getObject("withdrawal_days"),
                rs.getObject("corrects_id", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
