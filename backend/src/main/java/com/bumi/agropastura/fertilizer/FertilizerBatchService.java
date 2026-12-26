package com.bumi.agropastura.fertilizer;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.bumi.agropastura.fertilizer.FertilizerDtos.*;
import com.bumi.agropastura.fertilizer.entity.*;
import com.bumi.agropastura.fertilizer.mapper.*;
import com.bumi.agropastura.manure.ManureLotService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;

/** Batch creation, QA logs and the disposition state machine. */
@Service
@RequiredArgsConstructor
public class FertilizerBatchService {

    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "CURING", Set.of("QA_HOLD", "INTERNAL_READY", "SELLABLE"),
            "QA_HOLD", Set.of("CURING", "INTERNAL_READY", "SELLABLE"),
            "INTERNAL_READY", Set.of("QA_HOLD", "SELLABLE"),
            "SELLABLE", Set.of("QA_HOLD", "INTERNAL_READY"),
            "DEPLETED", Set.of());

    private final FertilizerBatchMapper batches;
    private final BomLineMapper bomLines;
    private final QaLogMapper qaLogs;
    private final LotTransitionMapper transitions;
    private final SkuMapper skus;
    private final StockMovementMapper movements;
    private final ReservationMapper reservations;
    private final JdbcTemplate jdbc;
    private final ManureLotService manureLots;
    private final FertilizerPolicyService policies;
    private final FertilizerAccess access;

    @Transactional
    public UUID create(UUID farmId, UUID organizationId, BatchRequest r, UUID user) {
        BigDecimal input = sum(r.lines(), BomLineRequest::quantity);
        if (r.form().equals("solid") && r.outputQuantity().compareTo(input) > 0) {
            throw new IllegalArgumentException("solid output cannot exceed the input mass");
        }
        for (BomLineRequest l : r.lines()) {
            if (l.sourceTraceLotId() != null && jdbc.queryForObject(
                    "select count(*) from trace_lots where id = ? and farm_id = ?",
                    Integer.class, l.sourceTraceLotId(), farmId) == 0) {
                throw new AccessDeniedException("access denied");
            }
        }

        String uom = r.form().equals("solid") ? "kg" : "L";
        // from here on each line has its final N/P/K, so the batch estimate counts what came from the lots
        List<Line> lines = r.lines().stream().map(l -> resolve(farmId, uom, l)).toList();

        FertilizerBatch b = new FertilizerBatch();
        b.setOrganizationId(organizationId);
        b.setFarmId(farmId);
        b.setBatchCode(r.batchCode().trim());
        b.setForm(r.form());
        b.setPkUnit(r.pkUnit());
        b.setUomCode(uom);
        b.setStartedOn(r.startedOn());
        b.setInputQuantity(input);
        b.setOutputQuantity(r.outputQuantity());
        b.setEstNPct(estimate(lines, r.outputQuantity(), BomLineRequest::nPct));
        b.setEstPPct(estimate(lines, r.outputQuantity(), BomLineRequest::pPct));
        b.setEstKPct(estimate(lines, r.outputQuantity(), BomLineRequest::kPct));
        b.setInputCost(sum(r.lines(), l -> l.quantity().multiply(nz(l.unitCost()))));
        b.setLaborCost(nz(r.laborCost()));
        b.setFreightCost(nz(r.freightCost()));
        b.setUnitCost(FertilizerMath.perUnit(totalCost(b), r.outputQuantity()));
        b.setDisposition("CURING");
        b.setTraceLotId(UUID.randomUUID());
        b.setCreatedBy(user);

        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " origin_entity_id, quantity, uom_code, status, created_by)"
                        + " values (?,?,?,?,'bulk_processed','fertilizer',?,?,?,'quarantined',?)",
                b.getTraceLotId(), organizationId, farmId, "FERT-" + b.getBatchCode(), b.getId(),
                b.getOutputQuantity(), b.getUomCode(), user);
        batches.insert(b);

        for (Line resolved : lines) {
            BomLineRequest l = resolved.request();
            BomLine line = new BomLine();
            line.setBatchId(b.getId());
            line.setFarmId(farmId);
            line.setSourceKind(l.sourceKind());
            line.setItemLabel(l.itemLabel().trim());
            line.setSourceTraceLotId(l.sourceTraceLotId());
            line.setQuantity(l.quantity());
            line.setUnitCost(nz(l.unitCost()));
            line.setNPct(nz(l.nPct()));
            line.setPPct(nz(l.pPct()));
            line.setKPct(nz(l.kPct()));
            line.setPkBasis(l.pkBasis() == null ? "oxide" : l.pkBasis());
            bomLines.insert(line);
            if (l.sourceTraceLotId() != null) {
                jdbc.update("insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id,"
                                + " relation_type, source_domain, source_event_id, quantity, uom_code)"
                                + " values (?,?,?,?,'processed_into','fertilizer',?,?,?)",
                        organizationId, farmId, l.sourceTraceLotId(), b.getTraceLotId(), line.getId(),
                        resolved.draw() == null ? l.quantity() : resolved.draw().quantity(),
                        resolved.draw() == null ? uom : resolved.draw().uom());
            }
        }
        // one lock order for every batch, so two batches sharing lots cannot deadlock
        for (Draw d : lines.stream().map(Line::draw).filter(Objects::nonNull)
                .sorted(Comparator.comparing(Draw::lotId)).toList()) {
            manureLots.draw(farmId, d.lotId(), UUID.randomUUID(), "to_fertilizer", d.quantity(), b.getId(),
                    r.startedOn(), null, user);
        }
        move(b, "produced", b.getOutputQuantity(), b.getId(), user);
        record(b, null, "CURING", "batch created", null, null, user);
        return b.getId();
    }

    /** A recipe line as it will be stored; {@code draw} is set when it takes from a manure lot. */
    private record Line(BomLineRequest request, Draw draw) {
    }

    private record Draw(UUID lotId, BigDecimal quantity, String uom) {
    }

    private record Manure(UUID id, String uom, BigDecimal nPct, BigDecimal pPct, BigDecimal kPct) {
    }

    /** Checks a line against the manure lot it names, if any, and fills its blank N/P/K from that lot. */
    private Line resolve(UUID farmId, String batchUom, BomLineRequest l) {
        Manure lot = l.sourceTraceLotId() == null ? null : jdbc.query(
                        "select id, uom_code, n_pct, p_pct, k_pct from manure_lots where trace_lot_id = ?"
                                + " and farm_id = ?",
                        (rs, i) -> new Manure(rs.getObject("id", UUID.class), rs.getString("uom_code"),
                                rs.getBigDecimal("n_pct"), rs.getBigDecimal("p_pct"), rs.getBigDecimal("k_pct")),
                        l.sourceTraceLotId(), farmId)
                .stream().findFirst().orElse(null);
        if (lot == null) {
            if (l.drawQuantity() != null) throw new IllegalArgumentException("drawQuantity needs a manure lot");
            return new Line(l, null);
        }
        if (!l.sourceKind().equals("internal_manure")) {
            throw new IllegalArgumentException("a manure lot needs sourceKind internal_manure");
        }
        BigDecimal draw = l.drawQuantity();
        if (lot.uom().equals(batchUom)) {
            if (draw != null && draw.compareTo(l.quantity()) != 0) {
                throw new IllegalArgumentException("drawQuantity must equal quantity when the units match");
            }
            draw = l.quantity();
        } else if (draw == null) {
            throw new IllegalArgumentException("drawQuantity is required: the lot is in " + lot.uom());
        }
        return new Line(new BomLineRequest(l.sourceKind(), l.itemLabel(), l.sourceTraceLotId(), l.quantity(),
                l.unitCost(), fill(l.nPct(), lot.nPct(), draw, l.quantity()),
                fill(l.pPct(), lot.pPct(), draw, l.quantity()),
                fill(l.kPct(), lot.kPct(), draw, l.quantity()), l.drawQuantity()),
                new Draw(lot.id(), draw, lot.uom()));
    }

    /** A typed value wins. Otherwise the lot's nutrient, spread over the recipe amount; unknown stays blank. */
    private static BigDecimal fill(BigDecimal typed, BigDecimal lotPct, BigDecimal draw, BigDecimal quantity) {
        if (typed != null || lotPct == null) return typed;
        BigDecimal pct = draw.multiply(lotPct).divide(quantity, 4, RoundingMode.HALF_UP);
        if (pct.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("nutrient from the lot is above 100 percent of the line");
        }
        return pct;
    }

    @Transactional
    public UUID addQaLog(UUID farmId, UUID batchId, QaLogRequest r, UUID user) {
        FertilizerBatch b = lock(farmId, batchId);
        boolean hasCertificate = r.labCertificateRef() != null && !r.labCertificateRef().isBlank();
        if (!hasCertificate && (r.labNPct() != null || r.labPPct() != null || r.labKPct() != null)) {
            throw new IllegalArgumentException("lab values need a certificate reference");
        }
        LocalDate today = LocalDate.now();
        QaLog log = new QaLog();
        log.setBatchId(b.getId());
        log.setFarmId(farmId);
        log.setLoggedOn(today);
        log.setCuringDays((int) ChronoUnit.DAYS.between(b.getStartedOn(), today));
        log.setTemperatureC(r.temperatureC());
        log.setMoisturePct(r.moisturePct());
        log.setCnRatio(r.cnRatio());
        log.setLabCertificateRef(hasCertificate ? r.labCertificateRef().trim() : null);
        log.setLabNPct(r.labNPct());
        log.setLabPPct(r.labPPct());
        log.setLabKPct(r.labKPct());
        log.setExpiresOn(r.expiresOn());
        log.setLoggedBy(user);
        qaLogs.insert(log);
        return log.getId();
    }

    @Transactional
    public BatchDto changeDisposition(UUID farmId, UUID batchId, DispositionRequest r, UUID user) {
        FertilizerBatch b = lock(farmId, batchId);
        String from = b.getDisposition();
        if (from.equals(r.to())) return dto(b);
        if (!ALLOWED.get(from).contains(r.to())) throw conflict("batch cannot move from " + from + " to " + r.to());

        boolean release = r.to().equals("INTERNAL_READY") || r.to().equals("SELLABLE");
        QaLog log = latestLog(batchId);
        UUID policyId = null;
        if (release) {
            LocalDate today = access.today(farmId);
            FertilizerPolicy policy = policies.inForce(b.getOrganizationId(), today);
            policyId = policy.id();
            QaPolicy.blocker(policy, b.getForm(), log, r.to().equals("SELLABLE"), today)
                    .ifPresent(why -> {
                        throw conflict(why);
                    });
        }
        if (r.measuredQuantity() != null) {
            if (!release) throw new IllegalArgumentException("measured quantity is only taken on release");
            applyCuringLoss(b, r.measuredQuantity(), user);
        }
        setDisposition(b, r.to(), r.reason(), log == null ? null : log.getId(), policyId, user);
        return dto(b);
    }

    /** Weighed quantity at release: the loss is posted to the ledger and the unit cost is spread over what is left. */
    private void applyCuringLoss(FertilizerBatch b, BigDecimal measured, UUID user) {
        long outbound = movements.selectCount(new LambdaQueryWrapper<StockMovement>()
                .eq(StockMovement::getBatchId, b.getId())
                .notIn(StockMovement::getMovementType, "produced", "curing_loss"));
        if (outbound > 0) throw conflict("stock already left this batch; it can no longer be re-weighed");
        BigDecimal onHand = movements.bulkOnHand(b.getId());
        if (measured.compareTo(onHand) > 0) throw new IllegalArgumentException("measured quantity exceeds stock");
        BigDecimal held = reservations.internalBulkHeld(b.getId()).add(reservations.commercialBulkHeld(b.getId()));
        if (measured.compareTo(held) < 0) throw conflict("reservations exceed the measured quantity");
        move(b, "curing_loss", measured.subtract(onHand), null, user);
        b.setUnitCost(FertilizerMath.perUnit(totalCost(b), measured));
        batches.update(null, new LambdaUpdateWrapper<FertilizerBatch>()
                .eq(FertilizerBatch::getId, b.getId()).set(FertilizerBatch::getUnitCost, b.getUnitCost()));
    }

    /** Marks the batch DEPLETED once neither bulk nor any pack is left. */
    void depleteIfEmpty(FertilizerBatch b, UUID user) {
        if (movements.bulkOnHand(b.getId()).signum() != 0) return;
        boolean packsLeft = skus.selectList(new LambdaQueryWrapper<Sku>()
                        .eq(Sku::getOrganizationId, b.getOrganizationId())).stream()
                .anyMatch(s -> movements.packsOnHand(b.getId(), s.getId()) > 0);
        if (!packsLeft) setDisposition(b, "DEPLETED", "stock used up", null, null, user);
    }

    private void setDisposition(FertilizerBatch b, String to, String reason, UUID qaLogId, UUID policyId,
                                UUID user) {
        String from = b.getDisposition();
        batches.update(null, new LambdaUpdateWrapper<FertilizerBatch>()
                .eq(FertilizerBatch::getId, b.getId()).set(FertilizerBatch::getDisposition, to));
        b.setDisposition(to);
        record(b, from, to, reason, qaLogId, policyId, user);
        String lotStatus = switch (to) {
            case "INTERNAL_READY", "SELLABLE" -> "active";
            case "DEPLETED" -> "consumed";
            default -> "quarantined";
        };
        jdbc.update("update trace_lots set status = ? where id = ?", lotStatus, b.getTraceLotId());
    }

    private void record(FertilizerBatch b, String from, String to, String reason, UUID qaLogId, UUID policyId,
                        UUID user) {
        LotTransition t = new LotTransition();
        t.setBatchId(b.getId());
        t.setFarmId(b.getFarmId());
        t.setFromDisposition(from);
        t.setToDisposition(to);
        t.setReason(reason);
        t.setQaLogId(qaLogId);
        t.setPolicyVersionId(policyId);
        t.setChangedBy(user);
        transitions.insert(t);
    }

    private void move(FertilizerBatch b, String type, BigDecimal quantity, UUID reference, UUID user) {
        StockMovement m = new StockMovement();
        m.setBatchId(b.getId());
        m.setFarmId(b.getFarmId());
        m.setMovementType(type);
        m.setQuantity(quantity);
        m.setReferenceId(reference);
        m.setRecordedBy(user);
        movements.insert(m);
    }

    /** Row lock: every stock check and write for a batch is serialised on it. Foreign batch = access denied. */
    FertilizerBatch lock(UUID farmId, UUID batchId) {
        return find(farmId, batchId, "for update");
    }

    private FertilizerBatch find(UUID farmId, UUID batchId, String suffix) {
        FertilizerBatch b = batches.selectOne(new LambdaQueryWrapper<FertilizerBatch>()
                .eq(FertilizerBatch::getId, batchId).eq(FertilizerBatch::getFarmId, farmId).last(suffix));
        if (b == null) throw new AccessDeniedException("access denied");
        return b;
    }

    QaLog latestLog(UUID batchId) {
        return qaLogs.selectOne(new LambdaQueryWrapper<QaLog>()
                .eq(QaLog::getBatchId, batchId).orderByDesc(QaLog::getCreatedAt).last("limit 1"));
    }

    public BatchDto get(UUID farmId, UUID batchId) {
        return dto(find(farmId, batchId, ""));
    }

    public List<BatchDto> list(UUID farmId) {
        return batches.selectList(new LambdaQueryWrapper<FertilizerBatch>()
                        .eq(FertilizerBatch::getFarmId, farmId).orderByDesc(FertilizerBatch::getStartedOn))
                .stream().map(this::dto).toList();
    }

    record BatchDtoWithLog(BatchDto batch, QaLog log) {
    }

    /** Batches that may be offered for sale today. */
    List<BatchDtoWithLog> sellable(UUID farmId) {
        LocalDate today = LocalDate.now();
        return batches.selectList(new LambdaQueryWrapper<FertilizerBatch>()
                        .eq(FertilizerBatch::getFarmId, farmId).eq(FertilizerBatch::getDisposition, "SELLABLE"))
                .stream()
                .map(b -> new BatchDtoWithLog(dto(b), latestLog(b.getId())))
                .filter(row -> !QaPolicy.expired(row.log(), today))
                .toList();
    }

    private BatchDto dto(FertilizerBatch b) {
        BigDecimal onHand = movements.bulkOnHand(b.getId());
        BigDecimal internal = reservations.internalBulkHeld(b.getId());
        BigDecimal commercial = reservations.commercialBulkHeld(b.getId());
        QaLog log = latestLog(b.getId());
        return new BatchDto(b.getId(), b.getBatchCode(), b.getForm(), b.getUomCode(), b.getDisposition(),
                onHand, internal, commercial, onHand.subtract(internal).subtract(commercial).max(BigDecimal.ZERO),
                b.getUnitCost(), b.getYieldPct(), b.getEstNPct(), b.getEstPPct(), b.getEstKPct(),
                log == null ? null : log.getExpiresOn(), b.getPkUnit());
    }

    private static BigDecimal estimate(List<Line> lines, BigDecimal output,
                                       Function<BomLineRequest, BigDecimal> pct) {
        BigDecimal nutrient = sum(lines, l ->
                FertilizerMath.share(l.request().quantity(), nz(pct.apply(l.request()))));
        BigDecimal result = FertilizerMath.percent(nutrient, output);
        if (result.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("nutrient mass exceeds the output quantity");
        }
        return result;
    }

    private static <T> BigDecimal sum(List<T> items, Function<T, BigDecimal> value) {
        return items.stream().map(value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal totalCost(FertilizerBatch b) {
        return b.getInputCost().add(b.getLaborCost()).add(b.getFreightCost());
    }

    static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}
