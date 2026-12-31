package com.bumi.agropastura.postproduction;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.postproduction.PostProductionDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Post-production operations (H4 Slices 11–13), gated by {@code post_production} (OFF by default).
 * Enforces strict mass balance for grading and processing, forward/backward recall tracing,
 * append-only CoAs, and bulk handoff to PT Surya Boga Nusantara.
 * Storage sensor alerts advise only; never controls equipment.
 */
@Service
@RequiredArgsConstructor
public class PostProductionService {

    private static final BigDecimal BALANCE_TOL = new BigDecimal("0.001");

    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;

    // --------------------------------------------------------- Pure math validators (offline-tested)

    static void validateMassBalance(BigDecimal totalInputKg, BigDecimal totalOutputKg, BigDecimal lossKg) {
        if (totalInputKg == null || totalInputKg.signum() <= 0) {
            throw new IllegalArgumentException("totalInputKg must be > 0");
        }
        if (totalOutputKg == null || totalOutputKg.signum() < 0) {
            throw new IllegalArgumentException("totalOutputKg must be >= 0");
        }
        if (lossKg == null || lossKg.signum() < 0) {
            throw new IllegalArgumentException("lossKg must be >= 0");
        }
        BigDecimal diff = totalInputKg.subtract(totalOutputKg.add(lossKg)).abs();
        if (diff.compareTo(BALANCE_TOL) > 0) {
            throw new IllegalArgumentException(
                    "mass balance mismatch: input " + totalInputKg + " kg != output " + totalOutputKg + " kg + loss " + lossKg + " kg");
        }
    }

    static void validateGradingBalance(BigDecimal inputKg, BigDecimal sumOutputKg, BigDecimal rejectedKg) {
        validateMassBalance(inputKg, sumOutputKg, rejectedKg == null ? BigDecimal.ZERO : rejectedKg);
    }

    static boolean isSensorAlert(BigDecimal tempC, BigDecimal rhPct,
                                 BigDecimal tempMin, BigDecimal tempMax, BigDecimal rhMax) {
        if (tempC != null) {
            if (tempMin != null && tempC.compareTo(tempMin) < 0) return true;
            if (tempMax != null && tempC.compareTo(tempMax) > 0) return true;
        }
        return rhPct != null && rhMax != null && rhPct.compareTo(rhMax) > 0;
    }

    // --------------------------------------------------------- Slice 11: Storage & Grading

    public List<StorageUnitDto> listStorageUnits(UUID farmId) {
        return jdbc.query("""
                select u.id, u.farm_id, u.code, u.name, u.unit_kind, u.capacity_kg,
                       u.cold_room_id, u.tank_id, u.temp_min_c, u.temp_max_c, u.rh_max_pct, u.active,
                       coalesce((select sum(m.quantity_kg) from pp_storage_movements m
                                  where m.farm_id = u.farm_id and m.storage_unit_id = u.id), 0) as on_hand_kg,
                       coalesce((select count(*) from (
                           select m.trace_lot_id from pp_storage_movements m
                            where m.farm_id = u.farm_id and m.storage_unit_id = u.id
                            group by m.trace_lot_id having sum(m.quantity_kg) > 0
                       ) active_lots), 0) as active_lot_count
                  from pp_storage_units u
                 where u.farm_id = ?
                 order by u.code
                """, (rs, i) -> {
            UUID coldRoomId = rs.getObject("cold_room_id", UUID.class);
            UUID tankId = rs.getObject("tank_id", UUID.class);
            BigDecimal tempMin = rs.getBigDecimal("temp_min_c");
            BigDecimal tempMax = rs.getBigDecimal("temp_max_c");
            BigDecimal rhMax = rs.getBigDecimal("rh_max_pct");
            SensorSnapshot snap = latestSensor(farmId, coldRoomId, tankId);
            boolean alert = isSensorAlert(snap.tempC, snap.rhPct, tempMin, tempMax, rhMax);
            return new StorageUnitDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("farm_id", UUID.class),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("unit_kind"),
                    rs.getBigDecimal("capacity_kg"),
                    coldRoomId, tankId, tempMin, tempMax, rhMax,
                    scale3(rs.getBigDecimal("on_hand_kg")),
                    rs.getInt("active_lot_count"),
                    snap.tempC, snap.rhPct, snap.observedAt, alert,
                    rs.getBoolean("active"));
        }, farmId);
    }

    @Transactional
    public StorageUnitDto createStorageUnit(UUID farmId, StorageUnitCreateRequest req, UUID userId) {
        if (req.tempMinC() != null && req.tempMaxC() != null && req.tempMaxC().compareTo(req.tempMinC()) < 0) {
            throw new IllegalArgumentException("tempMaxC must be >= tempMinC");
        }
        if (req.coldRoomId() != null) requireInFarm("cold_rooms", farmId, req.coldRoomId(), "coldRoomId not found in farm");
        if (req.tankId() != null) requireInFarm("tanks", farmId, req.tankId(), "tankId not found in farm");
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into pp_storage_units (
                        farm_id, code, name, unit_kind, capacity_kg, cold_room_id, tank_id,
                        temp_min_c, temp_max_c, rh_max_pct, created_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    returning id
                    """, UUID.class, farmId, req.code().trim(), req.name().trim(), req.unitKind(),
                    req.capacityKg(), req.coldRoomId(), req.tankId(),
                    req.tempMinC(), req.tempMaxC(), req.rhMaxPct(), userId);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("storage unit code already exists");
        }
        return listStorageUnits(farmId).stream().filter(u -> id.equals(u.id())).findFirst().orElseThrow();
    }

    @Transactional
    public StorageUnitDto recordStorageMovement(UUID farmId, UUID unitId, StorageMovementRequest req, UUID userId) {
        requireInFarm("pp_storage_units", farmId, unitId, "storage unit not found in farm");
        String lotStatus = requireLotStatus(farmId, req.traceLotId());
        BigDecimal qty = req.quantityKg();
        boolean inbound = "deposit".equals(req.movementType()) || "transfer_in".equals(req.movementType());
        boolean outbound = "withdraw".equals(req.movementType()) || "transfer_out".equals(req.movementType()) || "loss".equals(req.movementType());
        if (inbound && qty.signum() <= 0) qty = qty.abs();
        if (outbound && qty.signum() >= 0) qty = qty.negate();
        if (qty.signum() == 0) throw new IllegalArgumentException("quantityKg must not be zero");

        if (inbound && ("quarantined".equals(lotStatus) || "voided".equals(lotStatus))) {
            throw new ConflictException("cannot deposit " + lotStatus + " lot into storage");
        }
        if (qty.signum() < 0) {
            BigDecimal current = jdbc.queryForObject(
                    "select coalesce(sum(quantity_kg), 0) from pp_storage_movements where farm_id = ? and storage_unit_id = ? and trace_lot_id = ?",
                    BigDecimal.class, farmId, unitId, req.traceLotId());
            if (nz(current).add(qty).signum() < 0) {
                throw new ConflictException("insufficient lot quantity in storage unit");
            }
        }
        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        Timestamp movedAt = Timestamp.from((req.movedAt() != null ? req.movedAt().toInstant() : Instant.now()));
        jdbc.update("""
                insert into pp_storage_movements (
                    id, farm_id, storage_unit_id, trace_lot_id, movement_type, quantity_kg, moved_at, note, recorded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, farmId, unitId, req.traceLotId(), req.movementType(), scale3(qty), movedAt, blankToNull(req.note()), userId);
        return listStorageUnits(farmId).stream().filter(u -> unitId.equals(u.id())).findFirst().orElseThrow();
    }

    public List<StorageSensorPointDto> sensorHistory(UUID farmId, UUID unitId, int days) {
        int safeDays = Math.max(1, Math.min(days, 90));
        Map<String, Object> unit = jdbc.queryForList(
                "select cold_room_id, tank_id from pp_storage_units where farm_id = ? and id = ?", farmId, unitId)
                .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("storage unit not found in farm"));
        UUID coldRoomId = (UUID) unit.get("cold_room_id");
        UUID tankId = (UUID) unit.get("tank_id");
        String subjectType = coldRoomId != null ? "cold_room" : tankId != null ? "tank" : null;
        UUID subjectId = coldRoomId != null ? coldRoomId : tankId;
        if (subjectType == null) return List.of();
        Timestamp cutoff = Timestamp.from(Instant.now().minus(safeDays, ChronoUnit.DAYS));
        return jdbc.query("""
                select period_start, channel, mean_value, min_value, max_value
                  from telemetry_features
                 where farm_id = ? and subject_type = ? and subject_id = ?
                   and period_type = 'hour' and is_current and period_start >= ?
                 order by period_start desc, channel
                 limit 500
                """, (rs, i) -> new StorageSensorPointDto(
                rs.getTimestamp("period_start").toInstant().atOffset(ZoneOffset.UTC),
                rs.getString("channel"),
                rs.getBigDecimal("mean_value"),
                rs.getBigDecimal("min_value"),
                rs.getBigDecimal("max_value")), farmId, subjectType, subjectId, cutoff);
    }

    public List<GradingRunDto> listGradingRuns(UUID farmId) {
        return jdbc.query("""
                select g.id, g.farm_id, g.run_code, g.source_lot_id, tl.lot_code as source_lot_code,
                       g.storage_unit_id, g.graded_on, g.input_kg, g.rejected_kg, g.notes,
                       coalesce((select sum(o.quantity_kg) from pp_grading_outputs o where o.grading_run_id = g.id), 0) as output_kg,
                       (select count(*) from pp_grading_outputs o where o.grading_run_id = g.id) as output_count
                  from pp_grading_runs g
                  join trace_lots tl on tl.id = g.source_lot_id
                 where g.farm_id = ?
                 order by g.graded_on desc, g.created_at desc
                 limit 200
                """, (rs, i) -> new GradingRunDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("run_code"),
                rs.getObject("source_lot_id", UUID.class),
                rs.getString("source_lot_code"),
                rs.getObject("storage_unit_id", UUID.class),
                rs.getObject("graded_on", LocalDate.class),
                rs.getBigDecimal("input_kg"),
                rs.getBigDecimal("output_kg"),
                rs.getBigDecimal("rejected_kg"),
                rs.getInt("output_count"),
                rs.getString("notes")), farmId);
    }

    @Transactional
    public GradingRunDto createGradingRun(UUID farmId, UUID orgId, GradingRunRequest req, UUID userId) {
        BigDecimal sumOut = req.outputs().stream().map(GradingOutputLine::quantityKg).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal rejected = nz(req.rejectedKg());
        validateGradingBalance(req.inputKg(), sumOut, rejected);

        String srcStatus = requireLotStatus(farmId, req.sourceLotId());
        if ("quarantined".equals(srcStatus) || "voided".equals(srcStatus)) {
            throw new ConflictException("cannot grade " + srcStatus + " lot");
        }
        if (req.storageUnitId() != null) requireInFarm("pp_storage_units", farmId, req.storageUnitId(), "storage unit not found");

        UUID runId = req.id() != null ? req.id() : UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into pp_grading_runs (
                        id, farm_id, run_code, source_lot_id, storage_unit_id, graded_on, input_kg, rejected_kg, notes, recorded_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, runId, farmId, req.runCode().trim(), req.sourceLotId(), req.storageUnitId(),
                    Date.valueOf(req.gradedOn()), scale3(req.inputKg()), scale3(rejected), blankToNull(req.notes()), userId);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("grading run code already exists");
        }

        int seq = 0;
        for (GradingOutputLine line : req.outputs()) {
            seq++;
            String childCode = "GRD-" + req.gradedOn().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                    + runId.toString().substring(0, 6).toUpperCase(Locale.ROOT) + "-" + seq;
            UUID childLotId = jdbc.queryForObject("""
                    insert into trace_lots (
                        organization_id, farm_id, lot_code, lot_kind, origin_domain, origin_entity_id,
                        quantity, uom_code, weight_kg, grade, container_type, harvested_on, status, created_by)
                    values (?, ?, ?, 'bulk_processed', 'post_production', ?, ?, 'kg', ?, ?, ?, ?, 'active', ?)
                    returning id
                    """, UUID.class, orgId, farmId, childCode, runId, scale3(line.quantityKg()),
                    scale3(line.quantityKg()), line.grade().trim(), line.containerType(), Date.valueOf(req.gradedOn()), userId);
            jdbc.update("""
                    insert into trace_lot_edges (
                        organization_id, farm_id, parent_lot_id, child_lot_id, relation_type,
                        source_domain, source_event_id, quantity, uom_code)
                    values (?, ?, ?, ?, 'split', 'post_production', ?, ?, 'kg')
                    """, orgId, farmId, req.sourceLotId(), childLotId, runId, scale3(line.quantityKg()));
            jdbc.update("""
                    insert into pp_grading_outputs (
                        farm_id, grading_run_id, output_lot_id, grade, container_type, package_count, quantity_kg)
                    values (?, ?, ?, ?, ?, ?, ?)
                    """, farmId, runId, childLotId, line.grade().trim(), line.containerType(),
                    line.packageCount(), scale3(line.quantityKg()));
            if (req.storageUnitId() != null) {
                jdbc.update("""
                        insert into pp_storage_movements (
                            id, farm_id, storage_unit_id, trace_lot_id, movement_type, quantity_kg, moved_at, note, recorded_by)
                        values (?, ?, ?, ?, 'deposit', ?, now(), ?, ?)
                        """, UUID.randomUUID(), farmId, req.storageUnitId(), childLotId, scale3(line.quantityKg()),
                        "Grading run " + req.runCode().trim(), userId);
            }
        }
        return listGradingRuns(farmId).stream().filter(g -> runId.equals(g.id())).findFirst().orElseThrow();
    }

    // --------------------------------------------------------- Slice 12: Processing

    public List<ProcessingRunDto> listProcessingRuns(UUID farmId, boolean includeCost) {
        return jdbc.query("""
                select p.id, p.farm_id, p.run_code, p.process_type, p.processed_on,
                       p.total_input_kg, p.total_output_kg, p.loss_kg, p.processing_cost_idr, p.currency, p.notes,
                       (select count(*) from pp_processing_inputs i where i.processing_run_id = p.id) as input_count,
                       (select count(*) from pp_processing_outputs o where o.processing_run_id = p.id) as output_count
                  from pp_processing_runs p
                 where p.farm_id = ?
                 order by p.processed_on desc, p.created_at desc
                 limit 200
                """, (rs, i) -> {
            BigDecimal in = rs.getBigDecimal("total_input_kg");
            BigDecimal out = rs.getBigDecimal("total_output_kg");
            BigDecimal yieldPct = in.signum() == 0 ? BigDecimal.ZERO
                    : out.multiply(BigDecimal.valueOf(100)).divide(in, 2, RoundingMode.HALF_UP);
            return new ProcessingRunDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("farm_id", UUID.class),
                    rs.getString("run_code"),
                    rs.getString("process_type"),
                    rs.getObject("processed_on", LocalDate.class),
                    in, out,
                    rs.getBigDecimal("loss_kg"),
                    yieldPct,
                    includeCost ? rs.getBigDecimal("processing_cost_idr") : null,
                    rs.getString("currency"),
                    rs.getInt("input_count"),
                    rs.getInt("output_count"),
                    rs.getString("notes"));
        }, farmId);
    }

    @Transactional
    public ProcessingRunDto createProcessingRun(UUID farmId, UUID orgId, ProcessingRunRequest req, UUID userId, boolean includeCost) {
        BigDecimal totalIn = req.inputs().stream().map(ProcessingInputLine::quantityKg).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalOut = req.outputs().stream().map(ProcessingOutputLine::quantityKg).reduce(BigDecimal.ZERO, BigDecimal::add);
        validateMassBalance(totalIn, totalOut, req.lossKg());

        for (ProcessingInputLine inLine : req.inputs()) {
            String status = requireLotStatus(farmId, inLine.inputLotId());
            if ("quarantined".equals(status) || "voided".equals(status)) {
                throw new ConflictException("cannot process " + status + " lot: " + inLine.inputLotId());
            }
        }
        for (ProcessingOutputLine outLine : req.outputs()) {
            if (outLine.storageUnitId() != null) {
                requireInFarm("pp_storage_units", farmId, outLine.storageUnitId(), "storage unit not found");
            }
        }

        UUID runId = req.id() != null ? req.id() : UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into pp_processing_runs (
                        id, farm_id, run_code, process_type, processed_on,
                        total_input_kg, total_output_kg, loss_kg, processing_cost_idr, notes, recorded_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, runId, farmId, req.runCode().trim(), req.processType(), Date.valueOf(req.processedOn()),
                    scale3(totalIn), scale3(totalOut), scale3(req.lossKg()), req.processingCostIdr(),
                    blankToNull(req.notes()), userId);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("processing run code already exists");
        }

        for (ProcessingInputLine inLine : req.inputs()) {
            jdbc.update("""
                    insert into pp_processing_inputs (farm_id, processing_run_id, input_lot_id, quantity_kg)
                    values (?, ?, ?, ?)
                    """, farmId, runId, inLine.inputLotId(), scale3(inLine.quantityKg()));
            jdbc.update("update trace_lots set status = 'consumed' where farm_id = ? and id = ? and status = 'active'",
                    farmId, inLine.inputLotId());
        }

        int seq = 0;
        List<UUID> outputLotIds = new ArrayList<>();
        for (ProcessingOutputLine outLine : req.outputs()) {
            seq++;
            String childCode = "PRC-" + req.processedOn().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                    + runId.toString().substring(0, 6).toUpperCase(Locale.ROOT) + "-" + seq;
            String container = blankToNull(outLine.containerType()) == null ? "loose" : outLine.containerType();
            UUID childLotId = jdbc.queryForObject("""
                    insert into trace_lots (
                        organization_id, farm_id, lot_code, lot_kind, origin_domain, origin_entity_id,
                        product_code, quantity, uom_code, weight_kg, grade, container_type, harvested_on, status, created_by)
                    values (?, ?, ?, 'bulk_processed', 'post_production', ?, ?, ?, 'kg', ?, ?, ?, ?, 'active', ?)
                    returning id
                    """, UUID.class, orgId, farmId, childCode, runId, outLine.productCode().trim(),
                    scale3(outLine.quantityKg()), scale3(outLine.quantityKg()), blankToNull(outLine.grade()),
                    container, Date.valueOf(req.processedOn()), userId);
            outputLotIds.add(childLotId);

            for (ProcessingInputLine inLine : req.inputs()) {
                jdbc.update("""
                        insert into trace_lot_edges (
                            organization_id, farm_id, parent_lot_id, child_lot_id, relation_type,
                            source_domain, source_event_id, quantity, uom_code)
                        values (?, ?, ?, ?, 'processed_into', 'post_production', ?, ?, 'kg')
                        """, orgId, farmId, inLine.inputLotId(), childLotId, runId, scale3(inLine.quantityKg()));
            }
            jdbc.update("""
                    insert into pp_processing_outputs (
                        farm_id, processing_run_id, output_lot_id, product_code, grade, container_type, quantity_kg, storage_unit_id)
                    values (?, ?, ?, ?, ?, ?, ?, ?)
                    """, farmId, runId, childLotId, outLine.productCode().trim(), blankToNull(outLine.grade()),
                    container, scale3(outLine.quantityKg()), outLine.storageUnitId());

            if (outLine.storageUnitId() != null) {
                jdbc.update("""
                        insert into pp_storage_movements (
                            id, farm_id, storage_unit_id, trace_lot_id, movement_type, quantity_kg, moved_at, note, recorded_by)
                        values (?, ?, ?, ?, 'deposit', ?, now(), ?, ?)
                        """, UUID.randomUUID(), farmId, outLine.storageUnitId(), childLotId,
                        scale3(outLine.quantityKg()), "Processing run " + req.runCode().trim(), userId);
            }
        }

        events.publish(farmId, DomainEventPublisher.POST_PRODUCTION_PROCESSED, "processing_run", runId,
                Map.of("runCode", req.runCode().trim(), "processType", req.processType(),
                        "totalInputKg", totalIn, "totalOutputKg", totalOut, "lossKg", req.lossKg(),
                        "outputLotIds", outputLotIds));

        return listProcessingRuns(farmId, includeCost).stream().filter(p -> runId.equals(p.id())).findFirst().orElseThrow();
    }

    // --------------------------------------------------------- Slice 13: CoA, Recall, Bulk Handoff

    public List<CoaRecordDto> listCoas(UUID farmId, UUID lotId) {
        StringBuilder sql = new StringBuilder("""
                select c.id, c.farm_id, c.coa_number, c.trace_lot_id, tl.lot_code, c.lab_name,
                       c.tested_on, c.status, c.moisture_pct, c.impurities_pct, c.ffa_pct,
                       c.aflatoxin_ppb, c.notes, c.corrects_id, c.voided
                  from current_pp_coa_records c
                  join trace_lots tl on tl.id = c.trace_lot_id
                 where c.farm_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (lotId != null) { sql.append(" and c.trace_lot_id = ?"); args.add(lotId); }
        sql.append(" order by c.tested_on desc, c.created_at desc limit 200");
        return jdbc.query(sql.toString(), (rs, i) -> new CoaRecordDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("coa_number"),
                rs.getObject("trace_lot_id", UUID.class),
                rs.getString("lot_code"),
                rs.getString("lab_name"),
                rs.getObject("tested_on", LocalDate.class),
                rs.getString("status"),
                rs.getBigDecimal("moisture_pct"),
                rs.getBigDecimal("impurities_pct"),
                rs.getBigDecimal("ffa_pct"),
                rs.getBigDecimal("aflatoxin_ppb"),
                rs.getString("notes"),
                rs.getObject("corrects_id", UUID.class),
                rs.getBoolean("voided")), args.toArray());
    }

    @Transactional
    public CoaRecordDto recordCoa(UUID farmId, CoaRequest req, UUID userId) {
        requireLotStatus(farmId, req.traceLotId());
        if (req.correctsId() != null) requireInFarm("pp_coa_records", farmId, req.correctsId(), "correctsId not found in farm");
        boolean voided = Boolean.TRUE.equals(req.voided());
        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into pp_coa_records (
                        id, farm_id, coa_number, trace_lot_id, lab_name, tested_on, status,
                        moisture_pct, impurities_pct, ffa_pct, aflatoxin_ppb, notes, recorded_by, corrects_id, voided)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, farmId, req.coaNumber().trim(), req.traceLotId(), req.labName().trim(),
                    Date.valueOf(req.testedOn()), req.status(),
                    req.moisturePct(), req.impuritiesPct(), req.ffaPct(), req.aflatoxinPpb(),
                    blankToNull(req.notes()), userId, req.correctsId(), voided);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("CoA number or correctsId already used");
        }
        if (voided) {
            return new CoaRecordDto(id, farmId, req.coaNumber().trim(), req.traceLotId(), null, req.labName().trim(),
                    req.testedOn(), req.status(), req.moisturePct(), req.impuritiesPct(), req.ffaPct(),
                    req.aflatoxinPpb(), blankToNull(req.notes()), req.correctsId(), true);
        }
        return listCoas(farmId, req.traceLotId()).stream().filter(c -> id.equals(c.id())).findFirst().orElseThrow();
    }

    public RecallTraceDto recallTrace(UUID farmId, UUID rootLotId) {
        String rootCode = jdbc.query("select lot_code from trace_lots where farm_id = ? and id = ?",
                (rs, i) -> rs.getString("lot_code"), farmId, rootLotId)
                .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("lot not found in farm"));

        List<RecallLotNodeDto> upstream = jdbc.query("""
                with recursive up as (
                    select e.parent_lot_id as lot_id, 1 as depth
                      from trace_lot_edges e
                     where e.farm_id = ? and e.child_lot_id = ? and e.parent_lot_id is not null
                    union
                    select e.parent_lot_id, up.depth + 1
                      from trace_lot_edges e
                      join up on e.child_lot_id = up.lot_id
                     where e.farm_id = ? and e.parent_lot_id is not null and up.depth < 12
                )
                select distinct tl.id, tl.lot_code, tl.lot_kind, tl.status, up.depth,
                       tl.quantity, tl.uom_code, tl.harvested_on
                  from up join trace_lots tl on tl.id = up.lot_id
                 order by up.depth, tl.lot_code
                """, (rs, i) -> new RecallLotNodeDto(
                rs.getObject("id", UUID.class), rs.getString("lot_code"), rs.getString("lot_kind"),
                rs.getString("status"), "upstream", rs.getInt("depth"),
                rs.getBigDecimal("quantity"), rs.getString("uom_code"),
                rs.getObject("harvested_on", LocalDate.class)), farmId, rootLotId, farmId);

        List<RecallLotNodeDto> downstream = jdbc.query("""
                with recursive down as (
                    select e.child_lot_id as lot_id, 1 as depth
                      from trace_lot_edges e
                     where e.farm_id = ? and e.parent_lot_id = ?
                    union
                    select e.child_lot_id, down.depth + 1
                      from trace_lot_edges e
                      join down on e.parent_lot_id = down.lot_id
                     where e.farm_id = ? and down.depth < 12
                )
                select distinct tl.id, tl.lot_code, tl.lot_kind, tl.status, down.depth,
                       tl.quantity, tl.uom_code, tl.harvested_on
                  from down join trace_lots tl on tl.id = down.lot_id
                 order by down.depth, tl.lot_code
                """, (rs, i) -> new RecallLotNodeDto(
                rs.getObject("id", UUID.class), rs.getString("lot_code"), rs.getString("lot_kind"),
                rs.getString("status"), "downstream", rs.getInt("depth"),
                rs.getBigDecimal("quantity"), rs.getString("uom_code"),
                rs.getObject("harvested_on", LocalDate.class)), farmId, rootLotId, farmId);

        Set<UUID> allIds = new LinkedHashSet<>();
        allIds.add(rootLotId);
        upstream.forEach(n -> allIds.add(n.lotId()));
        downstream.forEach(n -> allIds.add(n.lotId()));

        UUID[] idArray = allIds.toArray(UUID[]::new);
        List<String> storageCodes = jdbc.queryForList("""
                select distinct u.code
                  from pp_storage_movements m
                  join pp_storage_units u on u.id = m.storage_unit_id
                 where m.farm_id = ? and m.trace_lot_id = any(?)
                 order by u.code
                """, String.class, farmId, idArray);
        List<String> handoffCodes = jdbc.queryForList("""
                select distinct h.handoff_code
                  from pp_bulk_handoff_lots hl
                  join pp_bulk_handoffs h on h.id = hl.handoff_id
                 where hl.farm_id = ? and hl.trace_lot_id = any(?)
                 order by h.handoff_code
                """, String.class, farmId, idArray);
        Integer coaCount = jdbc.queryForObject(
                "select count(*) from current_pp_coa_records where farm_id = ? and trace_lot_id = any(?)",
                Integer.class, farmId, idArray);

        return new RecallTraceDto(rootLotId, rootCode, upstream, downstream, storageCodes, handoffCodes,
                coaCount == null ? 0 : coaCount);
    }

    @Transactional
    public RecallTraceDto quarantineRecall(UUID farmId, UUID rootLotId, RecallQuarantineRequest req, UUID userId) {
        RecallTraceDto trace = recallTrace(farmId, rootLotId);
        Set<UUID> targetIds = new LinkedHashSet<>();
        targetIds.add(rootLotId);
        trace.downstream().forEach(n -> targetIds.add(n.lotId()));
        UUID[] idArray = targetIds.toArray(UUID[]::new);

        jdbc.update("""
                update trace_lots
                   set status = 'quarantined', quarantine_reason = ?
                 where farm_id = ? and id = any(?) and status <> 'voided'
                """, req.reason().trim(), farmId, idArray);

        jdbc.update("""
                update pp_bulk_handoffs h
                   set status = 'recalled'
                 where h.farm_id = ? and exists (
                     select 1 from pp_bulk_handoff_lots hl
                      where hl.handoff_id = h.id and hl.trace_lot_id = any(?)
                 )
                """, farmId, idArray);

        events.publish(farmId, DomainEventPublisher.LOT_RECALL_QUARANTINED, "trace_lot", rootLotId,
                Map.of("rootLotCode", trace.rootLotCode(), "affectedLots", targetIds.size(), "reason", req.reason().trim()));
        return recallTrace(farmId, rootLotId);
    }

    public List<BulkHandoffDto> listHandoffs(UUID farmId, boolean includeValue) {
        return jdbc.query("""
                select h.id, h.farm_id, h.handoff_code, h.recipient_name, h.dispatched_on,
                       h.vehicle_plate, h.seal_number, h.delivery_doc_ref, h.total_weight_kg,
                       h.coa_id, c.coa_number, h.total_value_idr, h.currency, h.status, h.notes,
                       (select count(*) from pp_bulk_handoff_lots hl where hl.handoff_id = h.id) as lot_count
                  from pp_bulk_handoffs h
                  left join pp_coa_records c on c.id = h.coa_id
                 where h.farm_id = ?
                 order by h.dispatched_on desc, h.created_at desc
                 limit 200
                """, (rs, i) -> new BulkHandoffDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("handoff_code"),
                rs.getString("recipient_name"),
                rs.getObject("dispatched_on", LocalDate.class),
                rs.getString("vehicle_plate"),
                rs.getString("seal_number"),
                rs.getString("delivery_doc_ref"),
                rs.getBigDecimal("total_weight_kg"),
                rs.getObject("coa_id", UUID.class),
                rs.getString("coa_number"),
                includeValue ? rs.getBigDecimal("total_value_idr") : null,
                rs.getString("currency"),
                rs.getString("status"),
                rs.getInt("lot_count"),
                rs.getString("notes")), farmId);
    }

    @Transactional
    public BulkHandoffDto createHandoff(UUID farmId, BulkHandoffRequest req, UUID userId, boolean includeValue) {
        BigDecimal totalWeight = req.lots().stream().map(ProcessingInputLine::quantityKg).reduce(BigDecimal.ZERO, BigDecimal::add);
        for (ProcessingInputLine line : req.lots()) {
            String status = requireLotStatus(farmId, line.inputLotId());
            if ("quarantined".equals(status) || "voided".equals(status)) {
                throw new ConflictException("cannot dispatch " + status + " lot: " + line.inputLotId());
            }
        }
        if (req.coaId() != null) {
            List<String> coaStatuses = jdbc.query(
                    "select status from current_pp_coa_records where farm_id = ? and id = ?",
                    (rs, i) -> rs.getString("status"), farmId, req.coaId());
            if (coaStatuses.isEmpty()) throw new IllegalArgumentException("CoA not found in farm");
            if ("fail".equals(coaStatuses.get(0))) throw new ConflictException("cannot dispatch with failed CoA");
        }
        String recipient = blankToNull(req.recipientName());
        if (recipient == null) {
            List<String> orgDefault = jdbc.queryForList(
                    "select s.default_handoff_buyer_name from farms f"
                            + " left join org_settings s on s.organization_id = f.organization_id"
                            + " where f.id = ?",
                    String.class, farmId);
            recipient = (!orgDefault.isEmpty() ? blankToNull(orgDefault.get(0)) : null);
        }
        if (recipient == null) {
            throw new IllegalArgumentException("recipientName is required when org default handoff buyer is not set");
        }
        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into pp_bulk_handoffs (
                        id, farm_id, handoff_code, recipient_name, dispatched_on,
                        vehicle_plate, seal_number, delivery_doc_ref, total_weight_kg,
                        coa_id, total_value_idr, status, notes, recorded_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'dispatched', ?, ?)
                    """, id, farmId, req.handoffCode().trim(), recipient, Date.valueOf(req.dispatchedOn()),
                    blankToNull(req.vehiclePlate()), blankToNull(req.sealNumber()), blankToNull(req.deliveryDocRef()),
                    scale3(totalWeight), req.coaId(), req.totalValueIdr(), blankToNull(req.notes()), userId);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("handoff code already exists");
        }
        for (ProcessingInputLine line : req.lots()) {
            jdbc.update("""
                    insert into pp_bulk_handoff_lots (farm_id, handoff_id, trace_lot_id, quantity_kg)
                    values (?, ?, ?, ?)
                    """, farmId, id, line.inputLotId(), scale3(line.quantityKg()));
            jdbc.update("update trace_lots set status = 'dispatched' where farm_id = ? and id = ? and status = 'active'",
                    farmId, line.inputLotId());
        }
        events.publish(farmId, DomainEventPublisher.BULK_HANDOFF_DISPATCHED, "bulk_handoff", id,
                Map.of("handoffCode", req.handoffCode().trim(), "recipient", recipient, "totalWeightKg", totalWeight));
        return listHandoffs(farmId, includeValue).stream().filter(h -> id.equals(h.id())).findFirst().orElseThrow();
    }

    public PostProdSummaryDto summary(UUID farmId) {
        List<StorageUnitDto> units = listStorageUnits(farmId);
        BigDecimal totalStored = units.stream().map(StorageUnitDto::onHandKg).reduce(BigDecimal.ZERO, BigDecimal::add);
        int alertUnits = (int) units.stream().filter(StorageUnitDto::sensorOutOfRange).count();
        int gradingRuns = count("select count(*) from pp_grading_runs where farm_id = ?", farmId);
        int processingRuns = count("select count(*) from pp_processing_runs where farm_id = ?", farmId);
        int coaPass = count("select count(*) from current_pp_coa_records where farm_id = ? and status = 'pass'", farmId);
        int coaFail = count("select count(*) from current_pp_coa_records where farm_id = ? and status = 'fail'", farmId);
        int handoffs = count("select count(*) from pp_bulk_handoffs where farm_id = ?", farmId);
        return new PostProdSummaryDto(units.size(), scale3(totalStored), alertUnits,
                gradingRuns, processingRuns, coaPass, coaFail, handoffs);
    }

    // --------------------------------------------------------- Helpers

    private record SensorSnapshot(BigDecimal tempC, BigDecimal rhPct, OffsetDateTime observedAt) {}

    private SensorSnapshot latestSensor(UUID farmId, UUID coldRoomId, UUID tankId) {
        String subjectType = coldRoomId != null ? "cold_room" : tankId != null ? "tank" : null;
        UUID subjectId = coldRoomId != null ? coldRoomId : tankId;
        if (subjectType == null) return new SensorSnapshot(null, null, null);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select channel, mean_value, period_start
                  from telemetry_features
                 where farm_id = ? and subject_type = ? and subject_id = ?
                   and period_type = 'hour' and is_current and channel in ('temp_c', 'rh_pct')
                 order by period_start desc
                 limit 6
                """, farmId, subjectType, subjectId);
        BigDecimal temp = null, rh = null;
        OffsetDateTime at = null;
        for (Map<String, Object> r : rows) {
            if (at == null) at = ((Timestamp) r.get("period_start")).toInstant().atOffset(ZoneOffset.UTC);
            String ch = (String) r.get("channel");
            if ("temp_c".equals(ch) && temp == null) temp = (BigDecimal) r.get("mean_value");
            if ("rh_pct".equals(ch) && rh == null) rh = (BigDecimal) r.get("mean_value");
        }
        return new SensorSnapshot(temp, rh, at);
    }

    private String requireLotStatus(UUID farmId, UUID lotId) {
        return jdbc.query("select status from trace_lots where farm_id = ? and id = ?",
                (rs, i) -> rs.getString("status"), farmId, lotId)
                .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("trace lot not found in farm"));
    }

    private void requireInFarm(String table, UUID farmId, UUID id, String message) {
        if (count("select count(*) from " + table + " where farm_id = ? and id = ?", farmId, id) == 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
    private static BigDecimal scale3(BigDecimal v) { return nz(v).setScale(3, RoundingMode.HALF_UP); }
    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
