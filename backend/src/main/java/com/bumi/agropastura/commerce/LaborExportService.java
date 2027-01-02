package com.bumi.agropastura.commerce;

import com.bumi.agropastura.commerce.CommerceDtos.LaborItemDto;
import com.bumi.agropastura.commerce.LaborExportLines.AttendanceSource;
import com.bumi.agropastura.commerce.LaborExportLines.LaborLine;
import com.bumi.agropastura.commerce.LaborExportLines.PieceSource;
import com.bumi.agropastura.commerce.LaborExportLines.PricedSource;
import com.bumi.agropastura.commerce.LaborExportLines.SourceKey;
import com.bumi.agropastura.crews.CrewService;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Date;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The crew-pay part of an export batch. Both steps run inside the caller's transaction: the batch row is
 * append-only, so its totals are planned before it is inserted and the lines written after.
 */
@Service
@RequiredArgsConstructor
public class LaborExportService {

    private final JdbcTemplate jdbc;
    private final CrewService crews;

    public record Plan(LocalDate from, LocalDate to, List<LaborLine> lines) {

        public int workerCount() {
            return (int) lines.stream().map(l -> l.worker().id()).distinct().count();
        }

        public int unpricedCount() {
            return (int) lines.stream().filter(l -> l.amountIdr() == null).count();
        }

        /** Sum of the priced lines; {@code null} when no line has a price. */
        public BigDecimal pricedIdr() {
            return lines.stream().map(LaborLine::amountIdr).filter(a -> a != null)
                    .reduce(BigDecimal::add).orElse(null);
        }

        /** The whole period's pay, known only when every line is priced. */
        public BigDecimal totalIdr() {
            return unpricedCount() > 0 ? null : pricedIdr();
        }
    }

    public Plan plan(UUID farmId, LocalDate from, LocalDate to) {
        // The crew screens take this lock to write, so no row is corrected while it is read and exported.
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, "crews:" + farmId);
        // Own queries without a row limit: the crew screens stop at 500 rows, an export must not.
        Map<UUID, UUID> attendanceChain = corrections("crew_attendance", farmId);
        List<AttendanceSource> attendance = jdbc.query("select a.id, a.worker_id, a.work_date, a.status, a.hours_worked, a.voided"
                        + " from crew_attendance a where a.farm_id = ? and a.work_date between ? and ?"
                        + " and not exists (select 1 from crew_attendance c where c.corrects_id = a.id)"
                        + " order by a.work_date, a.id",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new AttendanceSource(id, replaced(attendanceChain, id), rs.getBoolean("voided"),
                            rs.getObject("worker_id", UUID.class), rs.getObject("work_date", LocalDate.class), rs.getString("status"),
                            rs.getBigDecimal("hours_worked"));
                }, farmId, Date.valueOf(from), Date.valueOf(to));
        Map<UUID, UUID> pieceChain = corrections("crew_piece_entries", farmId);
        List<PieceSource> pieces = jdbc.query("select e.id, e.worker_id, e.crew_id, e.work_date, e.task_code,"
                        + " e.uom_code, e.quantity, e.voided from crew_piece_entries e"
                        + " where e.farm_id = ? and e.work_date between ? and ?"
                        + " and not exists (select 1 from crew_piece_entries c where c.corrects_id = e.id)"
                        + " order by e.work_date, e.id",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new PieceSource(id, replaced(pieceChain, id), rs.getBoolean("voided"),
                            rs.getObject("worker_id", UUID.class), rs.getObject("crew_id", UUID.class),
                            rs.getObject("work_date", LocalDate.class), rs.getString("task_code"),
                            rs.getString("uom_code"), rs.getBigDecimal("quantity"));
                }, farmId, Date.valueOf(from), Date.valueOf(to));
        Set<SourceKey> exported = new HashSet<>(jdbc.query(
                "select source_type, source_id from com_export_batch_labor_sources where farm_id = ?",
                (rs, i) -> new SourceKey(rs.getString(1), rs.getObject(2, UUID.class)), farmId));
        return new Plan(from, to, LaborExportLines.build(crews.listWorkers(farmId, true), attendance, pieces,
                crews.listPieceRates(farmId), exported));
    }

    private Map<UUID, UUID> corrections(String table, UUID farmId) {
        Map<UUID, UUID> out = new HashMap<>();
        jdbc.query("select id, corrects_id from " + table + " where farm_id = ? and corrects_id is not null",
                rs -> {
                    out.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
                }, farmId);
        return out;
    }

    private static Set<UUID> replaced(Map<UUID, UUID> corrects, UUID id) {
        Set<UUID> out = new LinkedHashSet<>();
        for (UUID old = corrects.get(id); old != null && out.add(old); old = corrects.get(old)) {
            // walk back to the first revision
        }
        return out;
    }

    public void write(UUID farmId, UUID orgId, UUID batchId, Plan plan, UUID actor) {
        for (LaborLine line : plan.lines()) {
            UUID itemId = UUID.randomUUID();
            jdbc.update("insert into com_export_batch_labor_items (id, organization_id, farm_id, batch_id, worker_id,"
                            + " worker_code, worker_name, worker_kind, contractor_company, crew_code, source_type,"
                            + " entry_count, days_present, half_days, total_hours, amount_idr, missing_reasons, created_by)"
                            + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,string_to_array(?, '|'),?)",
                    itemId, orgId, farmId, batchId, line.worker().id(), line.worker().code(), line.worker().name(),
                    line.worker().workerKind(), line.worker().contractorCompany(), line.worker().crewCode(),
                    line.sourceType(), line.entryCount(), line.daysPresent(), line.halfDays(), line.totalHours(),
                    line.amountIdr(), String.join("|", line.missingReasons()), actor);
            try {
                jdbc.batchUpdate("insert into com_export_batch_labor_sources (organization_id, farm_id, batch_id, item_id,"
                                + " source_type, source_id, amount_idr, created_by) values (?,?,?,?,?,?,?,?)",
                        line.sources(), 500, (ps, source) -> {
                            PricedSource s = source;
                            ps.setObject(1, orgId);
                            ps.setObject(2, farmId);
                            ps.setObject(3, batchId);
                            ps.setObject(4, itemId);
                            ps.setString(5, s.key().sourceType());
                            ps.setObject(6, s.key().sourceId());
                            ps.setBigDecimal(7, s.amount());
                            ps.setObject(8, actor);
                        });
            } catch (DataIntegrityViolationException e) {
                // unique (farm_id, source_type, source_id): another export paid this entry first
                throw new ConflictException("LABOR_ALREADY_EXPORTED",
                        "some of this work was just exported in another batch; try again");
            }
        }
    }

    /** Labor lines of one batch, or of every batch of the farm when {@code batchId} is null. */
    public Map<UUID, List<LaborItemDto>> items(UUID farmId, UUID batchId) {
        List<Object> args = new ArrayList<>(List.of(farmId));
        if (batchId != null) args.add(batchId);
        Map<UUID, List<LaborItemDto>> out = new HashMap<>();
        jdbc.query("select id, batch_id, worker_id, worker_code, worker_name, worker_kind, contractor_company, crew_code,"
                        + " source_type, entry_count, days_present, half_days, total_hours, amount_idr, missing_reasons"
                        + " from com_export_batch_labor_items where farm_id = ?"
                        + (batchId == null ? "" : " and batch_id = ?")
                        + " order by worker_code, source_type, amount_idr nulls last",
                rs -> {
                    UUID batch = rs.getObject("batch_id", UUID.class);
                    out.computeIfAbsent(batch, k -> new ArrayList<>()).add(new LaborItemDto(
                            rs.getObject("id", UUID.class), batch, rs.getObject("worker_id", UUID.class),
                            rs.getString("worker_code"), rs.getString("worker_name"), rs.getString("worker_kind"),
                            rs.getString("contractor_company"), rs.getString("crew_code"), rs.getString("source_type"),
                            rs.getInt("entry_count"), rs.getObject("days_present", Integer.class),
                            rs.getObject("half_days", Integer.class), rs.getBigDecimal("total_hours"),
                            rs.getBigDecimal("amount_idr"), strings(rs.getArray("missing_reasons"))));
                }, args.toArray());
        return out;
    }

    private static List<String> strings(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }
}
