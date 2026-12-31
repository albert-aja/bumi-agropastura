package com.bumi.agropastura.crews;

import com.bumi.agropastura.crews.ContractorJobDtos.*;
import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.service.AttachmentService;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Manages contractor (borongan) jobs, append-only photo-backed progress logs, and supervisor
 * sign-off decisions prior to recording a linked farm expense.
 * Record-only — no banking, payments, or payroll disbursement.
 */
@Service
@RequiredArgsConstructor
public class ContractorJobService {

    private final JdbcTemplate jdbc;
    private final AttachmentService attachments;

    private static final String JOB_SELECT_SQL = """
            select j.id, j.job_code, j.contractor_worker_id,
                   j.contractor_code, j.contractor_name, j.contractor_company,
                   j.work_type, j.title, j.description,
                   j.target_type, j.block_id, j.zone_id, j.water_unit_id,
                   coalesce(bk.code, z.code, wu.code, 'Farm') as target_label,
                   j.planned_quantity, j.uom_code, j.agreed_amount_idr, j.currency,
                   j.start_date, j.due_date, j.status, j.work_order_id, j.created_at,
                   lp.progress_pct as latest_progress_pct,
                   lp.completed_quantity as latest_completed_quantity,
                   coalesce(pc.progress_count, 0) as progress_count,
                   coalesce(ph.photo_count, 0) as photo_count,
                   ls.id as signoff_id,
                   ls.decision as signoff_decision,
                   ls.note as signoff_note,
                   ls.no_photo_reason as signoff_no_photo_reason,
                   ls.photo_count as signoff_photo_count,
                   ls.self_signed as signoff_self_signed,
                   ls.decided_by as signoff_decided_by,
                   ls.decided_at as signoff_decided_at,
                   ex.id as expense_id,
                   ex.amount_idr as expense_amount_idr,
                   ex.receipt_ref as expense_receipt_ref
              from contractor_jobs j
              left join blocks bk on bk.id = j.block_id and bk.farm_id = j.farm_id
              left join zones z on z.id = j.zone_id and z.farm_id = j.farm_id
              left join water_units wu on wu.id = j.water_unit_id and wu.farm_id = j.farm_id
              left join lateral (
                  select p.progress_pct, p.completed_quantity
                    from contractor_job_progress p
                   where p.farm_id = j.farm_id and p.job_id = j.id
                   order by p.progress_date desc, p.created_at desc
                   limit 1
              ) lp on true
              left join lateral (
                  select count(*)::int as progress_count
                    from contractor_job_progress p
                   where p.farm_id = j.farm_id and p.job_id = j.id
              ) pc on true
              left join lateral (
                  select count(*)::int as photo_count
                    from contractor_job_progress p
                    join attachments a
                      on a.farm_id = p.farm_id
                     and a.subject_type = 'contractor_progress'
                     and a.subject_id = p.id
                     and a.status = 'complete'
                   where p.farm_id = j.farm_id and p.job_id = j.id
              ) ph on true
              left join lateral (
                  select s.id, s.decision, s.note, s.no_photo_reason, s.photo_count,
                         s.self_signed, s.decided_by, s.decided_at
                    from contractor_job_signoffs s
                   where s.farm_id = j.farm_id and s.job_id = j.id
                   order by s.decided_at desc, s.id desc
                   limit 1
              ) ls on true
              left join lateral (
                  select e.id, e.amount_idr, e.receipt_ref
                    from current_farm_expenses e
                   where e.farm_id = j.farm_id and e.contractor_job_id = j.id
                   order by e.created_at desc
                   limit 1
              ) ex on true
             where j.farm_id = ?
            """;

    public List<ContractorJobDto> listJobs(UUID farmId, String status, String workType,
                                           UUID contractorWorkerId, boolean unbookedOnly, boolean includeMoney) {
        StringBuilder sql = new StringBuilder(JOB_SELECT_SQL);
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (blankToNull(status) != null) {
            sql.append(" and j.status = ?");
            args.add(status.trim());
        }
        if (blankToNull(workType) != null) {
            sql.append(" and j.work_type = ?");
            args.add(workType.trim());
        }
        if (contractorWorkerId != null) {
            sql.append(" and j.contractor_worker_id = ?");
            args.add(contractorWorkerId);
        }
        if (unbookedOnly) {
            sql.append(" and ex.id is null");
        }
        sql.append(" order by j.start_date desc, j.created_at desc limit 500");
        return jdbc.query(sql.toString(), (rs, i) -> mapJob(rs, includeMoney), args.toArray());
    }

    public ContractorJobDetailDto getJobDetail(UUID farmId, UUID jobId, boolean includeMoney) {
        ContractorJobDto job = jdbc.query(
                        JOB_SELECT_SQL + " and j.id = ?",
                        (rs, i) -> mapJob(rs, includeMoney), farmId, jobId)
                .stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("contractor job not found"));

        Map<UUID, List<AttachmentRefDto>> photosByProgress = attachments.refs(farmId, "contractor_progress");

        List<ContractorJobProgressDto> progress = jdbc.query("""
                select id, job_id, progress_date, progress_pct, completed_quantity, note, recorded_by, created_at
                  from contractor_job_progress
                 where farm_id = ? and job_id = ?
                 order by progress_date desc, created_at desc
                """, (rs, i) -> {
            UUID progressId = rs.getObject("id", UUID.class);
            return new ContractorJobProgressDto(
                    progressId,
                    rs.getObject("job_id", UUID.class),
                    rs.getObject("progress_date", LocalDate.class),
                    rs.getBigDecimal("progress_pct"),
                    rs.getBigDecimal("completed_quantity"),
                    rs.getString("note"),
                    rs.getObject("recorded_by", UUID.class),
                    toOffsetDateTime(rs, "created_at"),
                    photosByProgress.getOrDefault(progressId, List.of()));
        }, farmId, jobId);

        List<ContractorJobSignOffDto> signOffs = jdbc.query("""
                select id, job_id, decision, note, no_photo_reason, photo_count, self_signed, decided_by, decided_at
                  from contractor_job_signoffs
                 where farm_id = ? and job_id = ?
                 order by decided_at desc, id desc
                """, (rs, i) -> new ContractorJobSignOffDto(
                rs.getObject("id", UUID.class),
                rs.getObject("job_id", UUID.class),
                rs.getString("decision"),
                rs.getString("note"),
                rs.getString("no_photo_reason"),
                rs.getInt("photo_count"),
                rs.getBoolean("self_signed"),
                rs.getObject("decided_by", UUID.class),
                toOffsetDateTime(rs, "decided_at")), farmId, jobId);

        return new ContractorJobDetailDto(job, progress, signOffs);
    }

    @Transactional
    public UUID createJob(UUID farmId, ContractorJobCreateRequest req, UUID userId, boolean canSetMoney) {
        if (req.agreedAmountIdr() != null && !canSetMoney) {
            throw new AccessDeniedException("only managers can set agreed contractor amounts");
        }
        String targetType = blankToNull(req.targetType()) == null ? "farm" : req.targetType().trim();
        validateTarget(farmId, targetType, req.blockId(), req.zoneId(), req.waterUnitId());

        String uom = blankToNull(req.uomCode());
        if ((req.plannedQuantity() == null) != (uom == null)) {
            throw new IllegalArgumentException("plannedQuantity and uomCode must both be provided or both left blank");
        }
        if (uom != null) {
            Integer uomCount = jdbc.queryForObject(
                    "select count(*) from uom_definitions where code = ?", Integer.class, uom);
            if (uomCount == null || uomCount == 0) {
                throw new IllegalArgumentException("uomCode not found");
            }
        }
        if (req.dueDate() != null && req.dueDate().isBefore(req.startDate())) {
            throw new IllegalArgumentException("dueDate must not be before startDate");
        }
        if (req.workOrderId() != null) {
            requireInFarm("work_orders", farmId, req.workOrderId(), "workOrderId not found in farm");
        }

        List<Map<String, Object>> workers = jdbc.queryForList(
                "select code, name, worker_kind, contractor_company from crew_workers where farm_id = ? and id = ?",
                farmId, req.contractorWorkerId());
        if (workers.isEmpty()) {
            throw new IllegalArgumentException("contractorWorkerId not found in farm");
        }
        Map<String, Object> worker = workers.get(0);
        if (!"contractor".equals(String.valueOf(worker.get("worker_kind")))) {
            throw new IllegalArgumentException("worker must be a contractor");
        }

        String contractorCode = String.valueOf(worker.get("code"));
        String contractorName = String.valueOf(worker.get("name"));
        Object companyRaw = worker.get("contractor_company");
        String contractorCompany = companyRaw == null ? null : String.valueOf(companyRaw);

        try {
            return jdbc.queryForObject("""
                    insert into contractor_jobs (
                        farm_id, job_code, contractor_worker_id,
                        contractor_code, contractor_name, contractor_company,
                        work_type, title, description,
                        target_type, block_id, zone_id, water_unit_id,
                        planned_quantity, uom_code, agreed_amount_idr,
                        start_date, due_date, work_order_id, created_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    farmId, req.jobCode().trim(), req.contractorWorkerId(),
                    contractorCode, contractorName, contractorCompany,
                    req.workType().trim(), req.title().trim(), blankToNull(req.description()),
                    targetType, req.blockId(), req.zoneId(), req.waterUnitId(),
                    req.plannedQuantity(), uom, req.agreedAmountIdr(),
                    Date.valueOf(req.startDate()),
                    req.dueDate() == null ? null : Date.valueOf(req.dueDate()),
                    req.workOrderId(), userId);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("contractor job code already exists in farm");
        }
    }

    @Transactional
    public ContractorJobDto updateJob(UUID farmId, UUID jobId, ContractorJobUpdateRequest req, boolean canSetMoney) {
        if (req.agreedAmountIdr() != null && !canSetMoney) {
            throw new AccessDeniedException("only managers can set agreed contractor amounts");
        }
        Map<String, Object> job = lockJob(farmId, jobId);
        String currentStatus = String.valueOf(job.get("status"));
        if ("signed_off".equals(currentStatus) || "cancelled".equals(currentStatus)) {
            throw new ConflictException("contractor job in status " + currentStatus + " cannot be modified");
        }
        if (req.dueDate() != null) {
            LocalDate startDate = ((Date) job.get("start_date")).toLocalDate();
            if (req.dueDate().isBefore(startDate)) {
                throw new IllegalArgumentException("dueDate must not be before startDate");
            }
        }

        List<String> sets = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (blankToNull(req.title()) != null) { sets.add("title = ?"); args.add(req.title().trim()); }
        if (req.description() != null) { sets.add("description = ?"); args.add(blankToNull(req.description())); }
        if (req.plannedQuantity() != null || req.uomCode() != null) {
            String uom = blankToNull(req.uomCode());
            if ((req.plannedQuantity() == null) != (uom == null)) {
                throw new IllegalArgumentException("plannedQuantity and uomCode must both be provided or both left blank");
            }
            Integer uomCount = jdbc.queryForObject(
                    "select count(*) from uom_definitions where code = ?", Integer.class, uom);
            if (uomCount == null || uomCount == 0) {
                throw new IllegalArgumentException("uomCode not found");
            }
            sets.add("planned_quantity = ?");
            args.add(req.plannedQuantity());
            sets.add("uom_code = ?");
            args.add(uom);
        }
        if (req.agreedAmountIdr() != null) { sets.add("agreed_amount_idr = ?"); args.add(req.agreedAmountIdr()); }
        if (req.dueDate() != null) { sets.add("due_date = ?"); args.add(Date.valueOf(req.dueDate())); }
        if ("cancelled".equals(req.status())) { sets.add("status = 'cancelled'"); }

        if (!sets.isEmpty()) {
            args.add(farmId);
            args.add(jobId);
            jdbc.update("update contractor_jobs set " + String.join(", ", sets) + " where farm_id = ? and id = ?",
                    args.toArray());
        }

        return jdbc.query(
                        JOB_SELECT_SQL + " and j.id = ?",
                        (rs, i) -> mapJob(rs, canSetMoney), farmId, jobId)
                .stream().findFirst().orElseThrow();
    }

    @Transactional
    public UUID recordProgress(UUID farmId, UUID jobId, ContractorJobProgressRequest req, UUID userId) {
        if (req.id() != null) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "select id, farm_id, job_id from contractor_job_progress where id = ?", req.id());
            if (!existing.isEmpty()) {
                Map<String, Object> row = existing.get(0);
                if (farmId.equals(row.get("farm_id")) && jobId.equals(row.get("job_id"))) {
                    return req.id();
                }
                throw new ConflictException("progress id already used for another job");
            }
        }
        Map<String, Object> job = lockJob(farmId, jobId);
        String currentStatus = String.valueOf(job.get("status"));
        if ("signed_off".equals(currentStatus) || "cancelled".equals(currentStatus)) {
            throw new ConflictException("cannot record progress for contractor job in status " + currentStatus);
        }
        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        jdbc.update("""
                insert into contractor_job_progress (
                    id, farm_id, job_id, progress_date, progress_pct, completed_quantity, note, recorded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id, farmId, jobId, Date.valueOf(req.progressDate()),
                req.progressPct(), req.completedQuantity(), req.note().trim(), userId);

        if ("open".equals(currentStatus)) {
            jdbc.update("update contractor_jobs set status = 'in_progress' where farm_id = ? and id = ?",
                    farmId, jobId);
        }
        return id;
    }

    @Transactional
    public ContractorJobSignOffDto signOff(UUID farmId, UUID jobId, ContractorJobSignOffRequest req, UUID userId) {
        Map<String, Object> job = lockJob(farmId, jobId);
        String currentStatus = String.valueOf(job.get("status"));
        if ("signed_off".equals(currentStatus) || "cancelled".equals(currentStatus)) {
            throw new ConflictException("contractor job in status " + currentStatus + " cannot be signed off");
        }
        String note = blankToNull(req.note());
        if (note == null) {
            throw new IllegalArgumentException("note is required");
        }
        String noPhotoReason = blankToNull(req.noPhotoReason());

        Integer progressCountObj = jdbc.queryForObject(
                "select count(*) from contractor_job_progress where farm_id = ? and job_id = ?",
                Integer.class, farmId, jobId);
        int progressCount = progressCountObj == null ? 0 : progressCountObj;

        Integer photoCountObj = jdbc.queryForObject("""
                select count(*)
                  from contractor_job_progress p
                  join attachments a
                    on a.farm_id = p.farm_id
                   and a.subject_type = 'contractor_progress'
                   and a.subject_id = p.id
                   and a.status = 'complete'
                 where p.farm_id = ? and p.job_id = ?
                """, Integer.class, farmId, jobId);
        int photoCount = photoCountObj == null ? 0 : photoCountObj;

        boolean approved = "approved".equals(req.decision());
        if (approved) {
            if (progressCount < 1) {
                throw new IllegalArgumentException("at least one progress entry is required before sign-off");
            }
            if (photoCount == 0 && noPhotoReason == null) {
                throw new IllegalArgumentException("noPhotoReason is required when approving without a completed photo");
            }
        }

        UUID createdBy = (UUID) job.get("created_by");
        UUID latestRecorder = jdbc.query(
                        "select recorded_by from contractor_job_progress where farm_id = ? and job_id = ?"
                                + " order by progress_date desc, created_at desc limit 1",
                        (rs, i) -> rs.getObject("recorded_by", UUID.class), farmId, jobId)
                .stream().findFirst().orElse(null);
        boolean selfSigned = userId.equals(createdBy) || userId.equals(latestRecorder);

        ContractorJobSignOffDto signOff = jdbc.queryForObject("""
                insert into contractor_job_signoffs (
                    farm_id, job_id, decision, note, no_photo_reason, photo_count, self_signed, decided_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                returning id, job_id, decision, note, no_photo_reason, photo_count, self_signed, decided_by, decided_at
                """,
                (rs, i) -> new ContractorJobSignOffDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("job_id", UUID.class),
                        rs.getString("decision"),
                        rs.getString("note"),
                        rs.getString("no_photo_reason"),
                        rs.getInt("photo_count"),
                        rs.getBoolean("self_signed"),
                        rs.getObject("decided_by", UUID.class),
                        toOffsetDateTime(rs, "decided_at")),
                farmId, jobId, req.decision(), note, approved ? noPhotoReason : null, photoCount, selfSigned, userId);

        if (approved) {
            jdbc.update("update contractor_jobs set status = 'signed_off' where farm_id = ? and id = ?",
                    farmId, jobId);
        }
        return signOff;
    }

    private Map<String, Object> lockJob(UUID farmId, UUID jobId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, status, start_date, created_by from contractor_jobs where farm_id = ? and id = ? for update",
                farmId, jobId);
        if (rows.isEmpty()) {
            throw new NoSuchElementException("contractor job not found");
        }
        return rows.get(0);
    }

    private void validateTarget(UUID farmId, String targetType, UUID blockId, UUID zoneId, UUID waterUnitId) {
        switch (targetType) {
            case "farm" -> {
                if (blockId != null || zoneId != null || waterUnitId != null) {
                    throw new IllegalArgumentException("farm target must not specify block, zone, or water unit");
                }
            }
            case "block" -> {
                if (blockId == null || zoneId != null || waterUnitId != null) {
                    throw new IllegalArgumentException("block target requires only blockId");
                }
                requireInFarm("blocks", farmId, blockId, "blockId not found in farm");
            }
            case "zone" -> {
                if (zoneId == null || blockId != null || waterUnitId != null) {
                    throw new IllegalArgumentException("zone target requires only zoneId");
                }
                requireInFarm("zones", farmId, zoneId, "zoneId not found in farm");
            }
            case "water_unit" -> {
                if (waterUnitId == null || blockId != null || zoneId != null) {
                    throw new IllegalArgumentException("water_unit target requires only waterUnitId");
                }
                requireInFarm("water_units", farmId, waterUnitId, "waterUnitId not found in farm");
            }
            default -> throw new IllegalArgumentException("unsupported targetType: " + targetType);
        }
    }

    private void requireInFarm(String table, UUID farmId, UUID id, String message) {
        Integer count = jdbc.queryForObject(
                "select count(*) from " + table + " where farm_id = ? and id = ?", Integer.class, farmId, id);
        if (count == null || count == 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private static ContractorJobDto mapJob(ResultSet rs, boolean includeMoney) throws SQLException {
        UUID signOffId = rs.getObject("signoff_id", UUID.class);
        ContractorJobSignOffDto latestSignOff = signOffId == null ? null : new ContractorJobSignOffDto(
                signOffId,
                rs.getObject("id", UUID.class),
                rs.getString("signoff_decision"),
                rs.getString("signoff_note"),
                rs.getString("signoff_no_photo_reason"),
                rs.getInt("signoff_photo_count"),
                rs.getBoolean("signoff_self_signed"),
                rs.getObject("signoff_decided_by", UUID.class),
                toOffsetDateTime(rs, "signoff_decided_at"));

        BigDecimal agreed = includeMoney ? rs.getBigDecimal("agreed_amount_idr") : null;
        UUID expenseId = includeMoney ? rs.getObject("expense_id", UUID.class) : null;
        BigDecimal expenseAmount = includeMoney ? rs.getBigDecimal("expense_amount_idr") : null;
        String expenseReceipt = includeMoney ? rs.getString("expense_receipt_ref") : null;

        return new ContractorJobDto(
                rs.getObject("id", UUID.class),
                rs.getString("job_code"),
                rs.getObject("contractor_worker_id", UUID.class),
                rs.getString("contractor_code"),
                rs.getString("contractor_name"),
                rs.getString("contractor_company"),
                rs.getString("work_type"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("target_type"),
                rs.getObject("block_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getObject("water_unit_id", UUID.class),
                rs.getString("target_label"),
                rs.getBigDecimal("planned_quantity"),
                rs.getString("uom_code"),
                agreed,
                rs.getString("currency"),
                rs.getObject("start_date", LocalDate.class),
                rs.getObject("due_date", LocalDate.class),
                rs.getString("status"),
                rs.getObject("work_order_id", UUID.class),
                rs.getBigDecimal("latest_progress_pct"),
                rs.getBigDecimal("latest_completed_quantity"),
                rs.getInt("progress_count"),
                rs.getInt("photo_count"),
                latestSignOff,
                expenseId,
                expenseAmount,
                expenseReceipt,
                toOffsetDateTime(rs, "created_at"));
    }

    private static OffsetDateTime toOffsetDateTime(ResultSet rs, String col) throws SQLException {
        Object val = rs.getObject(col);
        if (val == null) return null;
        if (val instanceof OffsetDateTime odt) return odt;
        if (val instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        return OffsetDateTime.parse(val.toString());
    }

    private static String blankToNull(String s) {
        if (s == null) return null;
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

