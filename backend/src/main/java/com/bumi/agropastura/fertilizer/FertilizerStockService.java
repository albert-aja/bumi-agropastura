package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.bumi.agropastura.fertilizer.FertilizerDtos.*;
import com.bumi.agropastura.fertilizer.entity.*;
import com.bumi.agropastura.fertilizer.mapper.*;
import com.bumi.agropastura.service.IdempotencyService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

import static com.bumi.agropastura.fertilizer.FertilizerBatchService.conflict;
import static com.bumi.agropastura.fertilizer.FertilizerBatchService.nz;

/**
 * Everything that draws or holds stock. Rule: stock held by an active reservation can only be used by
 * that reservation, so commercial holds, packing and other transfers never starve a block's hold.
 */
@Service
@RequiredArgsConstructor
public class FertilizerStockService {

    private final FertilizerBatchService batches;
    private final SkuMapper skus;
    private final PackagingBomMapper packagingBoms;
    private final PackingRunMapper packingRuns;
    private final ReservationMapper reservations;
    private final StockMovementMapper movements;
    private final NutrientCreditMapper credits;
    private final IdempotencyService idempotency;
    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;

    // ---------------------------------------------------------------- internal loop
    /** The batch lock is taken before the idempotency lookup, so concurrent retries cannot post twice. */
    @Transactional
    public TransferDto transfer(UUID farmId, UUID organizationId, TransferRequest r, String key, UUID user) {
        requireBlock(farmId, r.blockId());
        FertilizerBatch b = batches.lock(farmId, r.batchId());
        return idempotency.execute(farmId, user, "fertilizer-transfer", key, r, 201,
                () -> post(b, organizationId, r, user), TransferDto.class);
    }

    private TransferDto post(FertilizerBatch b, UUID organizationId, TransferRequest r, UUID user) {
        requireReleased(b);
        BigDecimal free = freeBulk(b);
        Reservation hold = null;
        if (r.reservationId() != null) {
            hold = reservation(b.getFarmId(), r.reservationId());
            if (!hold.getBatchId().equals(b.getId()) || !"internal_block".equals(hold.getType())
                    || !hold.getBlockId().equals(r.blockId()) || !hold.getStatus().equals("active")) {
                throw conflict("reservation is not an active hold of this block on this batch");
            }
            BigDecimal outstanding = hold.getQuantity().subtract(hold.getFulfilledQuantity());
            if (r.quantity().compareTo(outstanding) > 0) throw conflict("only " + outstanding + " left on the hold");
            free = free.add(outstanding);
        }
        requireEnough(r.quantity(), free);

        BigDecimal total = r.quantity().multiply(b.getUnitCost()).add(nz(r.freightCost()));
        UUID transferId = UUID.randomUUID();
        jdbc.update("insert into internal_transfers (id, organization_id, farm_id, transfer_date, origin_domain,"
                        + " origin_entity_id, dest_domain, dest_entity_id, transfer_kind, item_label, quantity,"
                        + " uom_code, unit_cost, total_cost, trace_lot_id, recorded_by)"
                        + " values (?,?,?,?,'inventory',?,'crop',?,'manure_to_soil',?,?,?,?,?,?,?)",
                transferId, organizationId, b.getFarmId(), r.transferDate(), b.getId(), r.blockId(),
                "Fertilizer " + b.getBatchCode(), r.quantity(), b.getUomCode(), b.getUnitCost(), total,
                b.getTraceLotId(), user);

        NutrientCredit c = new NutrientCredit();
        c.setFarmId(b.getFarmId());
        c.setBlockId(r.blockId());
        c.setBatchId(b.getId());
        c.setInternalTransferId(transferId);
        c.setCreditDate(r.transferDate());
        c.setNKg(FertilizerMath.share(r.quantity(), b.getEstNPct()));
        c.setPKg(FertilizerMath.share(r.quantity(), b.getEstPPct()));
        c.setKKg(FertilizerMath.share(r.quantity(), b.getEstKPct()));
        c.setBasis("ESTIMATED");
        c.setPkUnit(b.getPkUnit());
        credits.insert(c);
        events.publish(b.getFarmId(), DomainEventPublisher.FERTILIZER_CREDIT_POSTED, "internal_transfer", transferId,
                Map.of("creditId", c.getId(), "blockId", r.blockId(), "batchId", b.getId(), "quantity", r.quantity()));

        move(b, null, "internal_transfer", r.quantity().negate(), 0, transferId, user);
        if (hold != null) {
            hold.setFulfilledQuantity(hold.getFulfilledQuantity().add(r.quantity()));
            if (hold.getFulfilledQuantity().compareTo(hold.getQuantity()) == 0) hold.setStatus("fulfilled");
            touch(hold);
        }
        batches.depleteIfEmpty(b, user);
        return new TransferDto(transferId, b.getUnitCost(), total, c.getNKg(), c.getPKg(), c.getKKg(), "ESTIMATED");
    }

    public List<NutrientCreditDto> nutrientCredits(UUID farmId, UUID blockId) {
        return credits.selectList(new LambdaQueryWrapper<NutrientCredit>()
                        .eq(NutrientCredit::getFarmId, farmId)
                        .eq(blockId != null, NutrientCredit::getBlockId, blockId)
                        .orderByDesc(NutrientCredit::getCreditDate))
                .stream().map(c -> new NutrientCreditDto(c.getId(), c.getBlockId(), c.getBatchId(), c.getManureLotId(), c.getCreditDate(),
                        c.getNKg(), c.getPKg(), c.getKKg(), c.getBasis(),
                        c.getPkUnit()))
                .toList();
    }

    // ---------------------------------------------------------------- packing
    @Transactional
    public UUID createSku(UUID organizationId, SkuRequest r, UUID user) {
        Sku s = new Sku();
        s.setOrganizationId(organizationId);
        s.setCode(r.code().trim());
        s.setName(r.name().trim());
        s.setPackType(r.packType());
        s.setNetQuantity(r.netQuantity());
        s.setUomCode(r.uomCode());
        s.setLossPct(nz(r.lossPct()));
        s.setCreatedBy(user);
        skus.insert(s);
        for (SkuComponentRequest c : r.components() == null ? List.<SkuComponentRequest>of() : r.components()) {
            PackagingBom line = new PackagingBom();
            line.setSkuId(s.getId());
            line.setOrganizationId(organizationId);
            line.setKind(c.kind());
            line.setLabel(c.label().trim());
            line.setQuantityPerPack(c.quantityPerPack());
            line.setUnitCost(c.unitCost());
            packagingBoms.insert(line);
        }
        return s.getId();
    }

    @Transactional
    public PackingDto pack(UUID farmId, UUID organizationId, PackingRequest r, UUID user) {
        FertilizerBatch b = batches.lock(farmId, r.batchId());
        requireReleased(b);
        Sku s = sku(organizationId, r.skuId());
        if (!s.getUomCode().equals(b.getUomCode())) throw new IllegalArgumentException("SKU unit differs from batch");

        BigDecimal net = s.getNetQuantity().multiply(BigDecimal.valueOf(r.packs()));
        BigDecimal consumed = FertilizerMath.bulkNeeded(r.packs(), s.getNetQuantity(), s.getLossPct());
        requireEnough(consumed, freeBulk(b));

        BigDecimal packaging = packagingBoms.selectList(new LambdaQueryWrapper<PackagingBom>()
                        .eq(PackagingBom::getSkuId, s.getId())).stream()
                .map(l -> l.getQuantityPerPack().multiply(l.getUnitCost()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        PackingRun run = new PackingRun();
        run.setBatchId(b.getId());
        run.setFarmId(farmId);
        run.setSkuId(s.getId());
        run.setPacks(r.packs());
        run.setBulkConsumed(consumed);
        run.setLossQuantity(consumed.subtract(net));
        run.setUnitCostPerPack(FertilizerMath.perUnit(consumed.multiply(b.getUnitCost()),
                BigDecimal.valueOf(r.packs())).add(packaging));
        run.setPackedBy(user);
        packingRuns.insert(run);

        move(b, null, "packed_out", consumed.negate(), 0, run.getId(), user);
        move(b, s.getId(), "packed_in", BigDecimal.ZERO, r.packs(), run.getId(), user);
        return new PackingDto(run.getId(), consumed, run.getLossQuantity(), run.getUnitCostPerPack());
    }

    // ---------------------------------------------------------------- reservations
    @Transactional
    public ReservationDto reserve(UUID farmId, UUID organizationId, ReservationRequest r, UUID user) {
        boolean internal = r.type().equals("internal_block");
        boolean packed = r.skuId() != null;
        if (packed == (r.quantity() != null) || packed != (r.packs() != null)) {
            throw new IllegalArgumentException("send either quantity, or skuId with packs");
        }
        if (internal) {
            if (r.blockId() == null || packed) throw new IllegalArgumentException("a block hold is bulk and needs blockId");
            requireBlock(farmId, r.blockId());
        } else if (r.customerRef() == null || r.customerRef().isBlank()) {
            throw new IllegalArgumentException("customerRef is required");
        }

        FertilizerBatch b = batches.lock(farmId, r.batchId());
        if (internal) {
            if (b.getDisposition().equals("DEPLETED")) throw conflict("batch is used up");
        } else {
            if (!b.getDisposition().equals("SELLABLE")) throw conflict("batch is " + b.getDisposition() + ", not for sale");
            requireInDate(b);
        }

        BigDecimal unitCost;
        BigDecimal amount;
        if (packed) {
            Sku s = sku(organizationId, r.skuId());
            int free = movements.packsOnHand(b.getId(), s.getId()) - reservations.packsHeld(b.getId(), s.getId());
            if (r.packs() > free) throw conflict("only " + Math.max(free, 0) + " packs available");
            unitCost = averagePackCost(b.getId(), s.getId());
            amount = BigDecimal.valueOf(r.packs());
        } else {
            requireEnough(r.quantity(), freeBulk(b));
            unitCost = b.getUnitCost();
            amount = r.quantity();
        }

        Reservation res = new Reservation();
        res.setOrganizationId(organizationId);
        res.setFarmId(farmId);
        res.setBatchId(b.getId());
        res.setType(r.type());
        res.setBlockId(internal ? r.blockId() : null);
        res.setCustomerRef(internal ? null : r.customerRef().trim());
        res.setSkuId(r.skuId());
        res.setPacks(r.packs());
        res.setQuantity(r.quantity());
        res.setFreightCost(nz(r.freightCost()));
        res.setNeededBy(r.neededBy());
        res.setStatus("active");
        res.setCreatedBy(user);
        reservations.insert(res);
        return new ReservationDto(res.getId(), "active",
                unitCost.add(FertilizerMath.perUnit(res.getFreightCost(), amount)));
    }

    public Reservation reservation(UUID farmId, UUID id) {
        Reservation r = reservations.selectOne(new LambdaQueryWrapper<Reservation>()
                .eq(Reservation::getId, id).eq(Reservation::getFarmId, farmId));
        if (r == null) throw new AccessDeniedException("access denied");
        return r;
    }

    @Transactional
    public ReservationDto release(UUID farmId, UUID id) {
        batches.lock(farmId, batchOf(farmId, id));
        Reservation r = reservation(farmId, id);
        if (r.getStatus().equals("fulfilled")) throw conflict("reservation is already fulfilled");
        if (r.getStatus().equals("active")) {
            r.setStatus("released");
            touch(r);
        }
        return new ReservationDto(r.getId(), r.getStatus(), null);
    }

    /** Via JDBC: reading the entity before the batch lock would leave a stale copy in the MyBatis cache. */
    private UUID batchOf(UUID farmId, UUID reservationId) {
        List<UUID> batchId = jdbc.queryForList("select batch_id from fertilizer_reservations where id = ?"
                + " and farm_id = ?", UUID.class, reservationId, farmId);
        if (batchId.isEmpty()) throw new AccessDeniedException("access denied");
        return batchId.get(0);
    }

    /** Sellable, in-date stock not held by anyone, first-expiry first. */
    public List<AvailabilityDto> availability(UUID farmId, UUID organizationId) {
        List<Sku> orgSkus = skus.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getOrganizationId, organizationId).orderByAsc(Sku::getCode));
        List<AvailabilityDto> out = new ArrayList<>();
        for (FertilizerBatchService.BatchDtoWithLog row : batches.sellable(farmId)) {
            BatchDto b = row.batch();
            QaLog log = row.log();
            if (b.availableBulk().signum() > 0) {
                out.add(offer(b, null, null, b.availableBulk(), null, b.unitCost(), log));
            }
            for (Sku s : orgSkus) {
                int free = movements.packsOnHand(b.id(), s.getId()) - reservations.packsHeld(b.id(), s.getId());
                if (free > 0) {
                    out.add(offer(b, s.getId(), s.getCode(), null, free, averagePackCost(b.id(), s.getId()), log));
                }
            }
        }
        out.sort(Comparator.comparing(AvailabilityDto::expiresOn).thenComparing(AvailabilityDto::batchCode));
        return out;
    }

    private static AvailabilityDto offer(BatchDto b, UUID skuId, String skuCode, BigDecimal bulk, Integer packs,
                                         BigDecimal unitCost, QaLog log) {
        return new AvailabilityDto(b.id(), b.batchCode(), skuId, skuCode, bulk, packs, b.uomCode(), unitCost,
                log.getExpiresOn(), log.getLabCertificateRef(), log.getLabNPct(), log.getLabPPct(), log.getLabKPct());
    }

    // ---------------------------------------------------------------- sale dispatch
    private record DispatchKey(UUID reservationId, DispatchRequest request) {
    }

    /** Ships all or part of a customer hold. The batch lock is taken before the idempotency lookup. */
    @Transactional
    public DispatchDto dispatch(UUID farmId, UUID reservationId, DispatchRequest r, String key, UUID user) {
        FertilizerBatch b = batches.lock(farmId, batchOf(farmId, reservationId));
        return idempotency.execute(farmId, user, "fertilizer-dispatch", key, new DispatchKey(reservationId, r), 201,
                () -> ship(b, reservation(farmId, reservationId), r, user), DispatchDto.class);
    }

    private DispatchDto ship(FertilizerBatch b, Reservation hold, DispatchRequest r, UUID user) {
        if (hold.getType().equals("internal_block")) throw conflict("a block hold is transferred, not sold");
        if (!hold.getStatus().equals("active")) throw conflict("reservation is " + hold.getStatus());
        if (!b.getDisposition().equals("SELLABLE")) {
            throw conflict("batch is " + b.getDisposition() + ", not for sale");
        }
        requireInDate(b);

        boolean packed = hold.getSkuId() != null;
        if (packed ? r.quantity() != null : r.packs() != null) {
            throw new IllegalArgumentException(packed ? "this hold is in packs" : "this hold is bulk");
        }
        BigDecimal held = packed ? BigDecimal.valueOf(hold.getPacks()) : hold.getQuantity();
        BigDecimal outstanding = held.subtract(hold.getFulfilledQuantity());
        BigDecimal asked = packed ? (r.packs() == null ? null : BigDecimal.valueOf(r.packs())) : r.quantity();
        BigDecimal amount = asked == null ? outstanding : asked;
        if (amount.compareTo(outstanding) > 0) throw conflict("only " + outstanding.stripTrailingZeros()
                .toPlainString() + " left on the hold");

        BigDecimal unitCost = packed ? averagePackCost(b.getId(), hold.getSkuId()) : b.getUnitCost();
        // freight not given: this shipment's share of what was quoted on the hold
        BigDecimal freight = r.freightCost() != null ? r.freightCost()
                : hold.getFreightCost().multiply(amount).divide(held, 4, RoundingMode.HALF_UP);
        Integer packs = packed ? amount.intValueExact() : null;
        BigDecimal quantity = packed ? null : amount;
        BigDecimal revenue = amount.multiply(r.unitPrice()).setScale(4, RoundingMode.HALF_UP);
        BigDecimal cost = amount.multiply(unitCost).setScale(4, RoundingMode.HALF_UP);
        String currency = jdbc.queryForObject("select currency from fertilizer_batches where id = ?",
                String.class, b.getId());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into fertilizer_dispatches (id, farm_id, reservation_id, batch_id, sku_id, packs,"
                        + " quantity, unit_price, revenue, cost_of_goods, freight_cost, currency, dispatched_on,"
                        + " document_ref, recorded_by) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, b.getFarmId(), hold.getId(), b.getId(), hold.getSkuId(), packs, quantity, r.unitPrice(),
                revenue, cost, freight, currency, r.dispatchDate(), r.documentRef(), user);

        move(b, hold.getSkuId(), "sale_out", packed ? BigDecimal.ZERO : amount.negate(),
                packed ? -packs : 0, id, user);
        hold.setFulfilledQuantity(hold.getFulfilledQuantity().add(amount));
        if (hold.getFulfilledQuantity().compareTo(held) == 0) hold.setStatus("fulfilled");
        touch(hold);
        batches.depleteIfEmpty(b, user);
        return new DispatchDto(id, hold.getId(), b.getId(), hold.getSkuId(), packs, quantity, r.unitPrice(),
                revenue, cost, freight, currency, r.dispatchDate(), r.documentRef());
    }

    public List<DispatchDto> dispatches(UUID farmId) {
        return jdbc.query("select * from fertilizer_dispatches where farm_id = ?"
                        + " order by dispatched_on desc, created_at desc limit 500",
                (rs, i) -> new DispatchDto(rs.getObject("id", UUID.class),
                        rs.getObject("reservation_id", UUID.class), rs.getObject("batch_id", UUID.class),
                        rs.getObject("sku_id", UUID.class), rs.getObject("packs", Integer.class),
                        rs.getBigDecimal("quantity"), rs.getBigDecimal("unit_price"), rs.getBigDecimal("revenue"),
                        rs.getBigDecimal("cost_of_goods"), rs.getBigDecimal("freight_cost"),
                        rs.getString("currency"), rs.getObject("dispatched_on", LocalDate.class),
                        rs.getString("document_ref")), farmId);
    }

    // ---------------------------------------------------------------- shared
    private BigDecimal freeBulk(FertilizerBatch b) {
        return movements.bulkOnHand(b.getId())
                .subtract(reservations.internalBulkHeld(b.getId()))
                .subtract(reservations.commercialBulkHeld(b.getId()));
    }

    private void requireEnough(BigDecimal wanted, BigDecimal free) {
        if (wanted.compareTo(free) > 0) {
            throw conflict("not enough unreserved stock: " + free.max(BigDecimal.ZERO) + " available");
        }
    }

    private void requireReleased(FertilizerBatch b) {
        if (!b.getDisposition().equals("INTERNAL_READY") && !b.getDisposition().equals("SELLABLE")) {
            throw conflict("batch is " + b.getDisposition() + " and may not leave quarantine");
        }
        requireInDate(b);
    }

    private void requireInDate(FertilizerBatch b) {
        if (QaPolicy.expired(batches.latestLog(b.getId()), farmToday(b.getFarmId()))) {
            throw conflict("batch is past its shelf life");
        }
    }

    private LocalDate farmToday(UUID farmId) {
        List<String> rows = jdbc.queryForList("select timezone from farms where id = ?", String.class, farmId);
        String tz = (!rows.isEmpty() && rows.get(0) != null && !rows.get(0).isBlank())
                ? rows.get(0).trim()
                : "Asia/Jakarta";
        return LocalDate.now(java.time.ZoneId.of(tz));
    }

    private void requireBlock(UUID farmId, UUID blockId) {
        if (jdbc.queryForObject("select count(*) from blocks where id = ? and farm_id = ?",
                Integer.class, blockId, farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
    }

    private Sku sku(UUID organizationId, UUID skuId) {
        Sku s = skus.selectOne(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getId, skuId).eq(Sku::getOrganizationId, organizationId));
        if (s == null) throw new AccessDeniedException("access denied");
        return s;
    }

    private BigDecimal averagePackCost(UUID batchId, UUID skuId) {
        List<PackingRun> runs = packingRuns.selectList(new LambdaQueryWrapper<PackingRun>()
                .eq(PackingRun::getBatchId, batchId).eq(PackingRun::getSkuId, skuId));
        BigDecimal cost = BigDecimal.ZERO;
        int packs = 0;
        for (PackingRun run : runs) {
            cost = cost.add(run.getUnitCostPerPack().multiply(BigDecimal.valueOf(run.getPacks())));
            packs += run.getPacks();
        }
        return packs == 0 ? BigDecimal.ZERO : FertilizerMath.perUnit(cost, BigDecimal.valueOf(packs));
    }

    /** Through MyBatis, not JdbcTemplate, so the session cache never serves stale held totals. */
    private void touch(Reservation r) {
        reservations.update(null, new LambdaUpdateWrapper<Reservation>()
                .eq(Reservation::getId, r.getId())
                .set(Reservation::getStatus, r.getStatus())
                .set(Reservation::getFulfilledQuantity, r.getFulfilledQuantity())
                .setSql("updated_at = now()"));
    }

    private void move(FertilizerBatch b, UUID skuId, String type, BigDecimal quantity, int packs,
                      UUID reference, UUID user) {
        StockMovement m = new StockMovement();
        m.setBatchId(b.getId());
        m.setFarmId(b.getFarmId());
        m.setSkuId(skuId);
        m.setMovementType(type);
        m.setQuantity(quantity);
        m.setPacks(packs);
        m.setReferenceId(reference);
        m.setRecordedBy(user);
        movements.insert(m);
    }
}
