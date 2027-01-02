package com.bumi.agropastura.crews;

import com.bumi.agropastura.crews.CrewDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Manages crews, workers/contractors, versioned piece rates, append-only daily attendance and
 * piece-rate outputs, and payroll earnings export. Missing rates stay missing (never 0).
 */
@Service
@RequiredArgsConstructor
public class CrewService {

    private final JdbcTemplate jdbc;

    public List<CrewDto> listCrews(UUID farmId) {
        return jdbc.query(
                "select id, code, name, foreman_name, active from crews where farm_id = ? order by code, id",
                (rs, i) -> new CrewDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("foreman_name"),
                        rs.getBoolean("active")),
                farmId);
    }

    @Transactional
    public UUID createCrew(UUID farmId, CrewCreateRequest req, UUID userId) {
        return jdbc.queryForObject(
                "insert into crews (farm_id, code, name, foreman_name, created_by) values (?, ?, ?, ?, ?) returning id",
                UUID.class, farmId, req.code().trim(), req.name().trim(), blankToNull(req.foremanName()), userId);
    }

    public List<WorkerDto> listWorkers(UUID farmId, boolean includeRates) {
        return jdbc.query(
                "select w.id, w.crew_id, c.code as crew_code, w.code, w.name, w.worker_kind,"
                        + " w.contractor_company, w.user_id, w.pay_basis, w.daily_rate_idr, w.currency, w.active"
                        + " from crew_workers w"
                        + " left join crews c on c.id = w.crew_id and c.farm_id = w.farm_id"
                        + " where w.farm_id = ? order by w.code, w.id",
                (rs, i) -> new WorkerDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("crew_id", UUID.class),
                        rs.getString("crew_code"),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("worker_kind"),
                        rs.getString("contractor_company"),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("pay_basis"),
                        includeRates ? rs.getBigDecimal("daily_rate_idr") : null,
                        rs.getString("currency"),
                        rs.getBoolean("active")),
                farmId);
    }

    @Transactional
    public UUID createWorker(UUID farmId, WorkerCreateRequest req, UUID userId, boolean canSetRates) {
        if (req.dailyRateIdr() != null && !canSetRates) {
            throw new AccessDeniedException("only managers can set pay rates");
        }
        if (req.crewId() != null) requireInFarm("crews", farmId, req.crewId());
        String payBasis = blankToNull(req.payBasis()) == null ? "daily" : req.payBasis().trim();
        return jdbc.queryForObject(
                "insert into crew_workers (farm_id, crew_id, code, name, worker_kind, contractor_company,"
                        + " user_id, pay_basis, daily_rate_idr, created_by)"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id",
                UUID.class, farmId, req.crewId(), req.code().trim(), req.name().trim(),
                req.workerKind().trim(), blankToNull(req.contractorCompany()), req.userId(),
                payBasis, req.dailyRateIdr(), userId);
    }

    @Transactional
    public WorkerDto updateWorker(UUID farmId, UUID workerId, WorkerUpdateRequest req) {
        requireInFarm("crew_workers", farmId, workerId);
        if (req.crewId() != null) requireInFarm("crews", farmId, req.crewId());
        List<String> sets = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (req.crewId() != null) { sets.add("crew_id = ?"); args.add(req.crewId()); }
        if (req.contractorCompany() != null) { sets.add("contractor_company = ?"); args.add(blankToNull(req.contractorCompany())); }
        if (req.payBasis() != null) { sets.add("pay_basis = ?"); args.add(req.payBasis().trim()); }
        if (req.dailyRateIdr() != null) { sets.add("daily_rate_idr = ?"); args.add(req.dailyRateIdr()); }
        if (req.active() != null) { sets.add("active = ?"); args.add(req.active()); }
        if (!sets.isEmpty()) {
            args.add(farmId);
            args.add(workerId);
            jdbc.update("update crew_workers set " + String.join(", ", sets) + " where farm_id = ? and id = ?",
                    args.toArray());
        }
        return listWorkers(farmId, true).stream()
                .filter(w -> w.id().equals(workerId)).findFirst().orElseThrow();
    }

    public List<PieceRateDto> listPieceRates(UUID farmId) {
        return jdbc.query(
                "select r.id, r.crew_id, c.code as crew_code, r.task_code, r.uom_code,"
                        + " r.rate_per_unit, r.currency, r.effective_from, r.note"
                        + " from crew_piece_rates r"
                        + " left join crews c on c.id = r.crew_id and c.farm_id = r.farm_id"
                        + " where r.farm_id = ? order by r.task_code, r.effective_from desc, r.id",
                (rs, i) -> new PieceRateDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("crew_id", UUID.class),
                        rs.getString("crew_code"),
                        rs.getString("task_code"),
                        rs.getString("uom_code"),
                        rs.getBigDecimal("rate_per_unit"),
                        rs.getString("currency"),
                        rs.getObject("effective_from", LocalDate.class),
                        rs.getString("note")),
                farmId);
    }

    @Transactional
    public UUID createPieceRate(UUID farmId, PieceRateRequest req, UUID userId) {
        if (req.crewId() != null) requireInFarm("crews", farmId, req.crewId());
        requireUom(req.uomCode().trim());
        return jdbc.queryForObject(
                "insert into crew_piece_rates (farm_id, crew_id, task_code, uom_code, rate_per_unit,"
                        + " effective_from, note, created_by)"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?) returning id",
                UUID.class, farmId, req.crewId(), req.taskCode().trim(), req.uomCode().trim(),
                req.ratePerUnit(), Date.valueOf(req.effectiveFrom()), blankToNull(req.note()), userId);
    }

    public List<AttendanceDto> listAttendance(UUID farmId, LocalDate from, LocalDate to, UUID crewId, UUID workerId) {
        StringBuilder sql = new StringBuilder(
                "select a.id, a.worker_id, w.code as worker_code, w.name as worker_name,"
                        + " a.crew_id, c.code as crew_code, a.work_date, a.status, a.hours_worked,"
                        + " a.block_id, a.zone_id, a.note, a.corrects_id, a.created_at"
                        + " from current_crew_attendance a"
                        + " join crew_workers w on w.id = a.worker_id and w.farm_id = a.farm_id"
                        + " left join crews c on c.id = a.crew_id and c.farm_id = a.farm_id"
                        + " where a.farm_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (from != null) { sql.append(" and a.work_date >= ?"); args.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" and a.work_date <= ?"); args.add(Date.valueOf(to)); }
        if (crewId != null) { sql.append(" and a.crew_id = ?"); args.add(crewId); }
        if (workerId != null) { sql.append(" and a.worker_id = ?"); args.add(workerId); }
        sql.append(" order by a.work_date desc, w.code, a.created_at desc limit 500");
        return jdbc.query(sql.toString(), (rs, i) -> new AttendanceDto(
                rs.getObject("id", UUID.class),
                rs.getObject("worker_id", UUID.class),
                rs.getString("worker_code"),
                rs.getString("worker_name"),
                rs.getObject("crew_id", UUID.class),
                rs.getString("crew_code"),
                rs.getObject("work_date", LocalDate.class),
                rs.getString("status"),
                rs.getBigDecimal("hours_worked"),
                rs.getObject("block_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getString("note"),
                rs.getObject("corrects_id", UUID.class),
                toOffset(rs.getTimestamp("created_at"))), args.toArray());
    }

    @Transactional
    public UUID recordAttendance(UUID farmId, AttendanceRequest req, UUID userId) {
        lockFarm(farmId);
        if (isResend("crew_attendance", req.id(), farmId, userId)) return req.id();
        requireInFarm("crew_workers", farmId, req.workerId());
        if (req.crewId() != null) requireInFarm("crews", farmId, req.crewId());
        if (req.blockId() != null) requireInFarm("blocks", farmId, req.blockId());
        if (req.zoneId() != null) requireInFarm("zones", farmId, req.zoneId());
        boolean voided = requireCorrectable("crew_attendance", req.correctsId(), req.voided(), farmId);

        jdbc.update(
                "insert into crew_attendance (id, farm_id, worker_id, crew_id, work_date, status,"
                        + " hours_worked, block_id, zone_id, note, recorded_by, corrects_id, voided)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                req.id(), farmId, req.workerId(), req.crewId(), Date.valueOf(req.workDate()), req.status(),
                req.hoursWorked(), req.blockId(), req.zoneId(), blankToNull(req.note()),
                userId, req.correctsId(), voided);
        return req.id();
    }

    public List<PieceEntryDto> listPieceEntries(UUID farmId, LocalDate from, LocalDate to, UUID crewId, UUID workerId) {
        StringBuilder sql = new StringBuilder(
                "select e.id, e.worker_id, w.code as worker_code, w.name as worker_name,"
                        + " e.crew_id, c.code as crew_code, e.work_date, e.task_code, e.quantity, e.uom_code,"
                        + " e.block_id, e.zone_id, e.work_order_id, e.note, e.corrects_id, e.created_at"
                        + " from current_crew_piece_entries e"
                        + " join crew_workers w on w.id = e.worker_id and w.farm_id = e.farm_id"
                        + " left join crews c on c.id = e.crew_id and c.farm_id = e.farm_id"
                        + " where e.farm_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (from != null) { sql.append(" and e.work_date >= ?"); args.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" and e.work_date <= ?"); args.add(Date.valueOf(to)); }
        if (crewId != null) { sql.append(" and e.crew_id = ?"); args.add(crewId); }
        if (workerId != null) { sql.append(" and e.worker_id = ?"); args.add(workerId); }
        sql.append(" order by e.work_date desc, w.code, e.created_at desc limit 500");
        return jdbc.query(sql.toString(), (rs, i) -> new PieceEntryDto(
                rs.getObject("id", UUID.class),
                rs.getObject("worker_id", UUID.class),
                rs.getString("worker_code"),
                rs.getString("worker_name"),
                rs.getObject("crew_id", UUID.class),
                rs.getString("crew_code"),
                rs.getObject("work_date", LocalDate.class),
                rs.getString("task_code"),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                rs.getObject("block_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getObject("work_order_id", UUID.class),
                rs.getString("note"),
                rs.getObject("corrects_id", UUID.class),
                toOffset(rs.getTimestamp("created_at"))), args.toArray());
    }

    @Transactional
    public UUID recordPieceEntry(UUID farmId, PieceEntryRequest req, UUID userId) {
        lockFarm(farmId);
        if (isResend("crew_piece_entries", req.id(), farmId, userId)) return req.id();
        requireInFarm("crew_workers", farmId, req.workerId());
        if (req.crewId() != null) requireInFarm("crews", farmId, req.crewId());
        if (req.blockId() != null) requireInFarm("blocks", farmId, req.blockId());
        if (req.zoneId() != null) requireInFarm("zones", farmId, req.zoneId());
        if (req.workOrderId() != null) requireInFarm("work_orders", farmId, req.workOrderId());
        requireUom(req.uomCode().trim());
        boolean voided = requireCorrectable("crew_piece_entries", req.correctsId(), req.voided(), farmId);

        jdbc.update(
                "insert into crew_piece_entries (id, farm_id, worker_id, crew_id, work_date, task_code,"
                        + " quantity, uom_code, block_id, zone_id, work_order_id, note, recorded_by, corrects_id, voided)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                req.id(), farmId, req.workerId(), req.crewId(), Date.valueOf(req.workDate()),
                req.taskCode().trim(), req.quantity(), req.uomCode().trim(),
                req.blockId(), req.zoneId(), req.workOrderId(), blankToNull(req.note()),
                userId, req.correctsId(), voided);
        return req.id();
    }

    /** Request-local snapshot of crew data fetched once for {@code [from, to]} so sub-ranges need zero SQL queries. */
    public record EarningsSnapshot(
            LocalDate from,
            LocalDate to,
            List<WorkerDto> workers,
            List<AttendanceDto> attendance,
            List<PieceEntryDto> entries,
            List<PieceRateDto> rates
    ) {}

    public EarningsSnapshot loadEarningsSnapshot(UUID farmId, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("to date must not be before from date");
        }
        if (ChronoUnit.DAYS.between(from, to) > 366) {
            throw new IllegalArgumentException("earnings range must be at most 366 days");
        }
        List<WorkerDto> workers = listWorkers(farmId, true);
        List<AttendanceDto> attendance = listAttendance(farmId, from, to, null, null);
        List<PieceEntryDto> entries = listPieceEntries(farmId, from, to, null, null);
        List<PieceRateDto> rates = listPieceRates(farmId).stream()
                .filter(r -> !r.effectiveFrom().isAfter(to)).toList();
        return new EarningsSnapshot(from, to, workers, attendance, entries, rates);
    }

    public EarningsSummaryDto earnings(UUID farmId, LocalDate from, LocalDate to) {
        return earningsForRange(loadEarningsSnapshot(farmId, from, to), from, to);
    }

    /** Compute earnings for any sub-range {@code [pFrom, pTo]} covered by {@code snapshot} without hitting the DB. */
    public EarningsSummaryDto earningsForRange(EarningsSnapshot snapshot, LocalDate pFrom, LocalDate pTo) {
        if (pTo.isBefore(pFrom)) {
            throw new IllegalArgumentException("to date must not be before from date");
        }
        if (ChronoUnit.DAYS.between(pFrom, pTo) > 366) {
            throw new IllegalArgumentException("earnings range must be at most 366 days");
        }

        List<WorkerDto> workers = snapshot.workers();
        List<PieceRateDto> rates = snapshot.rates().stream()
                .filter(r -> !r.effectiveFrom().isAfter(pTo)).toList();

        Map<UUID, List<AttendanceDto>> attByWorker = new HashMap<>();
        for (AttendanceDto a : snapshot.attendance()) {
            if (!a.workDate().isBefore(pFrom) && !a.workDate().isAfter(pTo)) {
                attByWorker.computeIfAbsent(a.workerId(), k -> new ArrayList<>()).add(a);
            }
        }
        Map<UUID, List<PieceEntryDto>> pieceByWorker = new HashMap<>();
        for (PieceEntryDto p : snapshot.entries()) {
            if (!p.workDate().isBefore(pFrom) && !p.workDate().isAfter(pTo)) {
                pieceByWorker.computeIfAbsent(p.workerId(), k -> new ArrayList<>()).add(p);
            }
        }

        List<WorkerEarningsDto> rows = new ArrayList<>();
        BigDecimal knownTotal = BigDecimal.ZERO;
        int incompleteCount = 0;

        for (WorkerDto w : workers) {
            List<AttendanceDto> wAtt = attByWorker.getOrDefault(w.id(), List.of());
            List<PieceEntryDto> wPiece = pieceByWorker.getOrDefault(w.id(), List.of());
            if (!w.active() && wAtt.isEmpty() && wPiece.isEmpty()) continue;

            int present = 0, half = 0, absent = 0, leave = 0;
            BigDecimal hours = BigDecimal.ZERO;
            for (AttendanceDto a : wAtt) {
                switch (a.status()) {
                    case "present" -> present++;
                    case "half_day" -> half++;
                    case "absent" -> absent++;
                    case "leave" -> leave++;
                }
                if (a.hoursWorked() != null) hours = hours.add(a.hoursWorked());
            }

            List<String> missing = new ArrayList<>();
            boolean incomplete = false;
            BigDecimal effectiveDays = BigDecimal.valueOf(present)
                    .add(BigDecimal.valueOf(half).multiply(new BigDecimal("0.5")));

            BigDecimal dailyPay = BigDecimal.ZERO;
            if (effectiveDays.compareTo(BigDecimal.ZERO) > 0 && ("daily".equals(w.payBasis()) || "mixed".equals(w.payBasis()))) {
                if (w.dailyRateIdr() == null) {
                    dailyPay = null;
                    incomplete = true;
                    missing.add("MISSING_DAILY_RATE");
                } else {
                    dailyPay = effectiveDays.multiply(w.dailyRateIdr()).setScale(2, RoundingMode.HALF_UP);
                }
            }

            BigDecimal piecePay = BigDecimal.ZERO;
            boolean pieceMissing = false;
            for (PieceEntryDto pe : wPiece) {
                UUID effectiveCrew = pe.crewId() != null ? pe.crewId() : w.crewId();
                BigDecimal rate = resolvePieceRate(rates, effectiveCrew, pe.taskCode(), pe.uomCode(), pe.workDate());
                if (rate == null) {
                    pieceMissing = true;
                    incomplete = true;
                    String reason = "MISSING_PIECE_RATE:" + pe.taskCode() + ":" + pe.uomCode();
                    if (!missing.contains(reason)) missing.add(reason);
                } else if (!pieceMissing) {
                    piecePay = piecePay.add(pe.quantity().multiply(rate));
                }
            }
            if (pieceMissing) {
                piecePay = null;
            } else {
                piecePay = piecePay.setScale(2, RoundingMode.HALF_UP);
            }

            BigDecimal totalPay = incomplete ? null : dailyPay.add(piecePay).setScale(2, RoundingMode.HALF_UP);
            if (incomplete) {
                incompleteCount++;
            } else {
                knownTotal = knownTotal.add(totalPay);
            }

            rows.add(new WorkerEarningsDto(
                    w.id(), w.code(), w.name(), w.workerKind(), w.contractorCompany(), w.crewCode(), w.payBasis(),
                    present, half, absent, leave, hours.setScale(2, RoundingMode.HALF_UP),
                    dailyPay, wPiece.size(), piecePay, totalPay, incomplete, missing));
        }

        return new EarningsSummaryDto(pFrom, pTo, "IDR", rows.size(), incompleteCount,
                knownTotal.setScale(2, RoundingMode.HALF_UP), rows);
    }

    public static BigDecimal resolvePieceRate(List<PieceRateDto> rates, UUID crewId, String taskCode,
                                        String uomCode, LocalDate workDate) {
        PieceRateDto crewMatch = null;
        PieceRateDto farmMatch = null;
        for (PieceRateDto r : rates) {
            if (!r.taskCode().equals(taskCode) || !r.uomCode().equals(uomCode)) continue;
            if (r.effectiveFrom().isAfter(workDate)) continue;
            if (crewId != null && crewId.equals(r.crewId())) {
                if (crewMatch == null || r.effectiveFrom().isAfter(crewMatch.effectiveFrom())) crewMatch = r;
            } else if (r.crewId() == null) {
                if (farmMatch == null || r.effectiveFrom().isAfter(farmMatch.effectiveFrom())) farmMatch = r;
            }
        }
        return crewMatch != null ? crewMatch.ratePerUnit() : (farmMatch != null ? farmMatch.ratePerUnit() : null);
    }

    private void lockFarm(UUID farmId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, "crews:" + farmId);
    }

    private boolean isResend(String table, UUID id, UUID farmId, UUID userId) {
        List<Boolean> rows = jdbc.queryForList(
                "select farm_id = ? and recorded_by = ? from " + table + " where id = ?",
                Boolean.class, farmId, userId, id);
        if (rows.isEmpty()) return false;
        if (Boolean.TRUE.equals(rows.get(0))) return true;
        throw new ConflictException("record id already used");
    }

    private boolean requireCorrectable(String table, UUID correctsId, Boolean voided, UUID farmId) {
        boolean isVoided = Boolean.TRUE.equals(voided);
        if (correctsId == null) {
            if (isVoided) throw new IllegalArgumentException("cannot void without correctsId");
            return false;
        }
        List<Boolean> target = jdbc.queryForList(
                "select voided from " + table + " where id = ? and farm_id = ?",
                Boolean.class, correctsId, farmId);
        if (target.isEmpty()) throw new AccessDeniedException("access denied");
        if (Boolean.TRUE.equals(target.get(0))) throw new ConflictException("record is already voided");
        Integer already = jdbc.queryForObject(
                "select count(*) from " + table + " where corrects_id = ?", Integer.class, correctsId);
        if (already != null && already > 0) throw new ConflictException("record is already corrected");
        return isVoided;
    }

    private void requireInFarm(String table, UUID farmId, UUID id) {
        Integer ok = jdbc.queryForObject(
                "select count(*) from " + table + " where id = ? and farm_id = ?",
                Integer.class, id, farmId);
        if (ok == null || ok == 0) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void requireUom(String uomCode) {
        Integer ok = jdbc.queryForObject(
                "select count(*) from uom_definitions where code = ?", Integer.class, uomCode);
        if (ok == null || ok == 0) {
            throw new IllegalArgumentException("unknown uomCode: " + uomCode);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static OffsetDateTime toOffset(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }
}
