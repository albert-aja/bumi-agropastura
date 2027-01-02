package com.bumi.agropastura.inventory;

import java.util.LinkedHashMap;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.fertilizer.AutomatedNpkFeedService;
import com.bumi.agropastura.inventory.FefoAllocator.LotStock;
import com.bumi.agropastura.inventory.InventoryDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Generic inventory: receipts, FEFO issues, transfers, adjustments and reservations.
 * Rule: stock held by an active reservation can only be drawn by that reservation.
 * Every stock-changing call locks the item row first, so two issues of one item run one after another.
 */
@Service
@RequiredArgsConstructor
public class InventoryService {

    public static final Set<String> CATEGORIES = Set.of(
            "fertilizer", "feed", "seed", "crop_protection", "veterinary",
            "fuel", "spare_part", "packaging", "other");
    /** Consumer type to the table that holds it. A herd is an animal group. */
    static final Map<String, String> CONSUMERS = Map.of(
            "bioconversion_batch", "bioconversion_batches",
            "work_order", "work_orders",
            "zone", "zones",
            "herd", "animal_groups",
            "aqua_cohort", "aqua_cohorts",
            "equipment", "equipment");
    static final String NIL = "00000000-0000-0000-0000-000000000000";

    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;
    private final AutomatedNpkFeedService autoNpkFeeds;
    java.time.Clock clock = java.time.Clock.systemUTC();

    LocalDate farmToday(UUID farmId) {
        List<String> rows = jdbc.queryForList("select timezone from farms where id = ?", String.class, farmId);
        String tz = (!rows.isEmpty() && rows.get(0) != null && !rows.get(0).isBlank())
                ? rows.get(0).trim()
                : "Asia/Jakarta";
        return LocalDate.now(clock.withZone(java.time.ZoneId.of(tz)));
    }

    // ------------------------------------------------------------------ catalog

    @Transactional
    public UUID createWarehouse(UUID farmId, UUID orgId, UUID user, WarehouseRequest r) {
        return jdbc.queryForObject(
                "insert into inv_warehouses (organization_id, farm_id, code, name, created_by)"
                        + " values (?,?,?,?,?) returning id",
                UUID.class, orgId, farmId, r.code().trim(), r.name().trim(), user);
    }

    public List<WarehouseDto> warehouses(UUID farmId) {
        return jdbc.query("select id, code, name from inv_warehouses where farm_id = ? order by code",
                (rs, n) -> new WarehouseDto(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getString("name")), farmId);
    }

    @Transactional
    public UUID createBin(UUID farmId, UUID user, BinRequest r) {
        if (!warehouseInFarm(farmId, r.warehouseId())) {
            throw new AccessDeniedException("access denied");
        }
        return jdbc.queryForObject(
                "insert into inv_bins (warehouse_id, farm_id, code, created_by) values (?,?,?,?) returning id",
                UUID.class, r.warehouseId(), farmId, r.code().trim(), user);
    }

    public List<BinDto> bins(UUID farmId) {
        return jdbc.query("select id, warehouse_id, code from inv_bins where farm_id = ? order by code",
                (rs, n) -> new BinDto(rs.getObject("id", UUID.class),
                        rs.getObject("warehouse_id", UUID.class), rs.getString("code")), farmId);
    }

    private void requireAccessibleCropProtectionProduct(UUID orgId, UUID productId) {
        if (productId == null) return;
        List<UUID> rows = jdbc.queryForList(
                "select organization_id from crop_protection_products where id = ? and is_active = true",
                UUID.class, productId);
        // queryForList returns null element when organization_id is null (global product)
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown crop-protection product");
        }
        UUID productOrgId = rows.get(0);
        if (productOrgId != null && !orgId.equals(productOrgId)) {
            throw new AccessDeniedException("access denied");
        }
    }

    private static final String ITEM_WITH_CP_SELECT =
            "select i.id, i.code, i.name, i.category, i.uom_code, i.reorder_threshold,"
                    + " i.crop_protection_product_id,"
                    + " cp.code as cp_code, cp.name as cp_name, cp.active_ingredient as cp_active_ingredient,"
                    + " coalesce(i.mode_of_action_group, cp.mode_of_action_group) as mode_of_action_group,"
                    + " cpv.id as cp_version_id, cpv.default_phi_days as cp_phi_days, cpv.default_rei_hours as cp_rei_hours"
                    + " from inv_items i"
                    + " left join crop_protection_products cp"
                    + "   on cp.id = i.crop_protection_product_id and cp.is_active = true"
                    + " left join lateral ("
                    + "   select v.id, v.default_phi_days, v.default_rei_hours"
                    + "     from crop_protection_product_versions v"
                    + "    where v.product_id = i.crop_protection_product_id"
                    + "      and (v.organization_id is null or v.organization_id = i.organization_id)"
                    + "      and v.effective_from <= ?"
                    + "    order by case when v.organization_id = i.organization_id then 0 else 1 end,"
                    + "             v.effective_from desc, v.version_no desc"
                    + "    limit 1"
                    + " ) cpv on true";

    private static ItemDto mapItemDto(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new ItemDto(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("uom_code"),
                rs.getBigDecimal("reorder_threshold"),
                rs.getObject("crop_protection_product_id", UUID.class),
                rs.getString("cp_code"),
                rs.getString("cp_name"),
                rs.getString("cp_active_ingredient"),
                rs.getObject("cp_version_id", UUID.class),
                rs.getObject("cp_phi_days") == null ? null : rs.getInt("cp_phi_days"),
                rs.getObject("cp_rei_hours") == null ? null : rs.getInt("cp_rei_hours"),
                rs.getString("mode_of_action_group"));
    }

    @Transactional
    public UUID createItem(UUID orgId, UUID user, ItemRequest r) {
        if (!CATEGORIES.contains(r.category())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown category: " + r.category());
        }
        requireAccessibleCropProtectionProduct(orgId, r.cropProtectionProductId());
        return jdbc.queryForObject(
                "insert into inv_items (organization_id, code, name, category, uom_code, reorder_threshold,"
                        + " crop_protection_product_id, mode_of_action_group, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?) returning id",
                UUID.class, orgId, r.code().trim(), r.name().trim(), r.category(), r.uomCode(),
                r.reorderThreshold(), r.cropProtectionProductId(),
                com.bumi.agropastura.cropprotection.ResistanceRotationMath.normalizeGroup(r.modeOfActionGroup()),
                user);
    }

    @Transactional
    public ItemDto updateItemThreshold(UUID orgId, UUID itemId, ItemUpdateRequest r) {
        return updateItem(orgId, itemId, r, LocalDate.now());
    }

    @Transactional
    public ItemDto updateItem(UUID orgId, UUID itemId, ItemUpdateRequest r, LocalDate asOf) {
        if (r.cropProtectionProductId() != null) {
            requireAccessibleCropProtectionProduct(orgId, r.cropProtectionProductId());
        }
        boolean updateThreshold = r.clearReorderThreshold() || r.reorderThreshold() != null;
        boolean updateCp = r.clearCropProtectionProductId() || r.cropProtectionProductId() != null;
        boolean updateMoa = r.clearModeOfActionGroup() || r.modeOfActionGroup() != null;
        if (!updateThreshold && !updateCp && !updateMoa) {
            // Preserve legacy behavior: blank ItemUpdateRequest clears reorder_threshold
            updateThreshold = true;
        }
        BigDecimal threshold = r.clearReorderThreshold() ? null : r.reorderThreshold();
        UUID cpId = r.clearCropProtectionProductId() ? null : r.cropProtectionProductId();
        String moa = r.clearModeOfActionGroup() ? null
                : com.bumi.agropastura.cropprotection.ResistanceRotationMath.normalizeGroup(r.modeOfActionGroup());
        List<String> sets = new java.util.ArrayList<>();
        List<Object> params = new java.util.ArrayList<>();
        if (updateThreshold) { sets.add("reorder_threshold = ?"); params.add(threshold); }
        if (updateCp) { sets.add("crop_protection_product_id = ?"); params.add(cpId); }
        if (updateMoa) { sets.add("mode_of_action_group = ?"); params.add(moa); }
        params.add(itemId);
        params.add(orgId);
        int updated = jdbc.update(
                "update inv_items set " + String.join(", ", sets) + " where id = ? and organization_id = ?",
                params.toArray());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "item not found");
        }
        LocalDate effectiveAsOf = asOf == null ? LocalDate.now() : asOf;
        return jdbc.queryForObject(
                ITEM_WITH_CP_SELECT + " where i.id = ? and i.organization_id = ?",
                InventoryService::mapItemDto,
                effectiveAsOf, itemId, orgId);
    }

    public List<ItemDto> items(UUID orgId) {
        return items(orgId, LocalDate.now());
    }

    public List<ItemDto> items(UUID orgId, UUID farmId) {
        return items(orgId, farmToday(farmId));
    }

    private List<ItemDto> items(UUID orgId, LocalDate asOf) {
        return jdbc.query(
                ITEM_WITH_CP_SELECT + " where i.organization_id = ? order by i.code",
                InventoryService::mapItemDto,
                asOf, orgId);
    }

    // ------------------------------------------------------------------ movements

    /** Internal return types exposing the inserted ledger row id for atomic transfer linking. */
    public record ReceiptLedgerResult(UUID lotId, UUID ledgerId) {}
    public record IssueLedgerResult(IssueResultDto result, UUID firstLedgerId) {}

    /** Creates the lot on first receipt. The expiry of an existing lot cannot change. */
    @Transactional
    public UUID receive(UUID farmId, UUID orgId, UUID user, ReceiptRequest r) {
        return receiveWithLedger(farmId, orgId, user, r).lotId();
    }

    @Transactional
    public ReceiptLedgerResult receiveWithLedger(UUID farmId, UUID orgId, UUID user, ReceiptRequest r) {
        return receiveWithLedger(farmId, orgId, user, r, null, null);
    }

    /** A receipt that records which document brought the stock in. */
    @Transactional
    public ReceiptLedgerResult receiveWithLedger(UUID farmId, UUID orgId, UUID user, ReceiptRequest r,
                                                 String referenceType, UUID referenceId) {
        lockItem(orgId, r.itemId());
        if (!binInFarm(farmId, r.binId())) {
            throw new AccessDeniedException("access denied");
        }
        String lotCode = r.lotCode().trim();
        List<UUID> existing = jdbc.query(
                "select id from inv_lots where farm_id = ? and item_id = ? and lot_code = ?",
                (rs, n) -> rs.getObject("id", UUID.class), farmId, r.itemId(), lotCode);
        UUID lotId;
        if (existing.isEmpty()) {
            lotId = jdbc.queryForObject(
                    "insert into inv_lots (organization_id, farm_id, item_id, lot_code, expires_on, created_by)"
                            + " values (?,?,?,?,?,?) returning id",
                    UUID.class, orgId, farmId, r.itemId(), lotCode, r.expiresOn(), user);
        } else {
            lotId = existing.get(0);
            LocalDate knownExpiry = jdbc.queryForObject(
                    "select expires_on from inv_lots where id = ?", LocalDate.class, lotId);
            if (!java.util.Objects.equals(knownExpiry, r.expiresOn())) {
                throw conflict("lot " + lotCode + " already has expiry " + knownExpiry);
            }
        }
        BigDecimal unitCost = r.unitCostIdr() == null ? null : r.unitCostIdr().setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalCost = unitCost == null ? null : r.quantity().multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
        UUID ledgerId = insertLedger(farmId, r.itemId(), lotId, r.binId(), "receipt", r.quantity(), referenceType,
                referenceId, null, unitCost, totalCost, user);
        return new ReceiptLedgerResult(lotId, ledgerId);
    }

    /** FEFO issue. With a reservation id, it draws from that hold first and fulfils it. */
    @Transactional
    public IssueResultDto issue(UUID farmId, UUID orgId, UUID user, IssueRequest r) {
        return issue(farmId, orgId, user, r, true);
    }

    @Transactional
    public IssueResultDto issue(UUID farmId, UUID orgId, UUID user, IssueRequest r, boolean includeCost) {
        return issueWithLedger(farmId, orgId, user, r, includeCost).result();
    }

    @Transactional
    public IssueLedgerResult issueWithLedger(UUID farmId, UUID orgId, UUID user, IssueRequest r, boolean includeCost) {
        lockItem(orgId, r.itemId());
        LocalDate today = farmToday(farmId);
        requireConsumer(farmId, r.referenceType(), r.referenceId());
        if (r.reservationId() != null) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select quantity, fulfilled_quantity, status, reference_type, reference_id from inv_reservations"
                            + " where id = ? and farm_id = ? and item_id = ? for update",
                    r.reservationId(), farmId, r.itemId());
            if (rows.isEmpty()) {
                throw new AccessDeniedException("access denied");
            }
            Map<String, Object> resRow = rows.get(0);
            if (!"active".equals(resRow.get("status"))) {
                throw conflict("reservation is " + resRow.get("status"));
            }
            String resRefType = (String) resRow.get("reference_type");
            UUID resRefId = (UUID) resRow.get("reference_id");
            if (!Objects.equals(resRefType, r.referenceType()) || !Objects.equals(resRefId, r.referenceId())) {
                throw conflict("RESERVATION_CONSUMER_MISMATCH: reservation is held for "
                        + resRefType + " " + resRefId + ", not " + r.referenceType() + " " + r.referenceId());
            }
            BigDecimal left = ((BigDecimal) resRow.get("quantity"))
                    .subtract((BigDecimal) resRow.get("fulfilled_quantity"));
            if (r.quantity().compareTo(left) > 0) {
                throw conflict("reservation has only " + left + " left");
            }
        }

        List<LotStock> stock = stockLots(farmId, r.itemId());
        BigDecimal free = FefoAllocator.usable(stock, today)
                .subtract(activeReserved(farmId, r.itemId(), r.reservationId()));
        if (r.quantity().compareTo(free) > 0) {
            throw conflict("not enough unreserved stock: " + free.max(BigDecimal.ZERO) + " available");
        }

        List<AllocationDto> out = new ArrayList<>();
        BigDecimal sumCost = BigDecimal.ZERO;
        boolean anyUnpriced = false;
        UUID firstLedgerId = null;
        for (FefoAllocator.Allocation a : FefoAllocator.allocate(stock, r.quantity(), today)) {
            BigDecimal unitCost = lotUnitCost(farmId, a.lotId());
            BigDecimal lineCost = unitCost == null ? null : a.quantity().multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
            if (lineCost == null) {
                anyUnpriced = true;
            } else {
                sumCost = sumCost.add(lineCost);
            }
            UUID ledId = insertLedger(farmId, r.itemId(), a.lotId(), a.binId(), "issue", a.quantity().negate(),
                    r.referenceType(), r.referenceId(), null, unitCost, lineCost, user);
            if (firstLedgerId == null) firstLedgerId = ledId;
            if ("zone".equals(r.referenceType())) {
                autoNpkFeeds.feedFromInventoryIssue(farmId, ledId, r.itemId(), r.referenceId(), a.quantity(), today, user);
            }
            out.add(new AllocationDto(a.lotId(), a.binId(), a.quantity(),
                    includeCost ? unitCost : null, includeCost ? lineCost : null));
        }

        if (r.reservationId() != null) {
            jdbc.update(
                    "update inv_reservations set fulfilled_quantity = fulfilled_quantity + ?,"
                            + " status = case when fulfilled_quantity + ? = quantity then 'fulfilled' else status end,"
                            + " updated_at = now() where id = ?",
                    r.quantity(), r.quantity(), r.reservationId());
        }
        IssueResultDto dto = new IssueResultDto(r.referenceId(), out,
                includeCost && !anyUnpriced ? sumCost : null,
                includeCost && anyUnpriced);
        return new IssueLedgerResult(dto, firstLedgerId);
    }

    public record PartialIssue(BigDecimal issued, List<UUID> ledgerIds) {}

    /**
     * Issues {@code min(wanted, free usable stock)} in FEFO order on {@code usableOn}, returning 0 if nothing is free.
     */
    @Transactional
    public PartialIssue issueAvailable(UUID farmId, UUID orgId, UUID user, UUID itemId,
                                       BigDecimal wanted, String referenceType, UUID referenceId,
                                       LocalDate usableOn) {
        lockItem(orgId, itemId);
        LocalDate day = usableOn != null ? usableOn : farmToday(farmId);
        return issueFrom(stockLots(farmId, itemId), farmId, user, itemId, wanted, referenceType, referenceId, day);
    }

    /**
     * {@link #issueAvailable} for something that happened on {@code day} and may be entered later: only stock that
     * had arrived by the end of that day and was not held then can be drawn. Never more than is on hand now.
     */
    @Transactional
    public PartialIssue issueAsOf(UUID farmId, UUID orgId, UUID user, UUID itemId,
                                  BigDecimal wanted, String referenceType, UUID referenceId, LocalDate day) {
        lockItem(orgId, itemId);
        return issueFrom(stockLotsAsOf(farmId, itemId, day), farmId, user, itemId, wanted, referenceType,
                referenceId, day);
    }

    private PartialIssue issueFrom(List<LotStock> stock, UUID farmId, UUID user, UUID itemId, BigDecimal wanted,
                                   String referenceType, UUID referenceId, LocalDate day) {
        if (wanted == null || wanted.signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity must be > 0");
        }
        requireConsumer(farmId, referenceType, referenceId);
        BigDecimal free = FefoAllocator.usable(stock, day)
                .subtract(activeReserved(farmId, itemId, null))
                .max(BigDecimal.ZERO);
        BigDecimal toIssue = wanted.min(free);
        if (toIssue.signum() <= 0) {
            return new PartialIssue(BigDecimal.ZERO, List.of());
        }
        List<UUID> ledgerIds = new ArrayList<>();
        for (FefoAllocator.Allocation a : FefoAllocator.allocate(stock, toIssue, day)) {
            BigDecimal unitCost = lotUnitCost(farmId, a.lotId());
            BigDecimal lineCost = unitCost == null ? null : a.quantity().multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
            UUID ledId = insertLedger(farmId, itemId, a.lotId(), a.binId(), "issue", a.quantity().negate(),
                    referenceType, referenceId, null, unitCost, lineCost, user);
            if ("zone".equals(referenceType)) {
                autoNpkFeeds.feedFromInventoryIssue(farmId, ledId, itemId, referenceId, a.quantity(), day, user);
            }
            ledgerIds.add(ledId);
        }
        return new PartialIssue(toIssue, ledgerIds);
    }

    /**
     * Issues from one named lot (a feed-mill ingredient), across its bins. Held, quarantined and expired stock and
     * stock promised to reservations cannot be drawn.
     *
     * @return cost of what was drawn, null when the lot has no price
     */
    @Transactional
    public BigDecimal issueLot(UUID farmId, UUID orgId, UUID user, UUID itemId, UUID lotId, BigDecimal quantity,
                               UUID referenceId, String reason, LocalDate usableOn) {
        lockItem(orgId, itemId);
        List<LotStock> stock = stockLots(farmId, itemId);
        List<LotStock> ofLot = stock.stream().filter(s -> s.lotId().equals(lotId)).toList();
        BigDecimal free = FefoAllocator.usable(stock, usableOn)
                .subtract(activeReserved(farmId, itemId, null));
        BigDecimal available = FefoAllocator.usable(ofLot, usableOn).min(free).max(BigDecimal.ZERO);
        if (quantity.compareTo(available) > 0) {
            throw conflict("not enough usable stock in the lot: " + available + " available");
        }
        BigDecimal unitCost = lotUnitCost(farmId, lotId);
        for (FefoAllocator.Allocation a : FefoAllocator.allocate(ofLot, quantity, usableOn)) {
            BigDecimal lineCost = unitCost == null ? null
                    : a.quantity().multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
            insertLedger(farmId, itemId, a.lotId(), a.binId(), "issue", a.quantity().negate(), "manual", referenceId,
                    reason, unitCost, lineCost, user);
        }
        return unitCost == null ? null : quantity.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional
    public UUID transfer(UUID farmId, UUID orgId, UUID user, TransferRequest r) {
        lockItem(orgId, r.itemId());
        if (r.fromBinId().equals(r.toBinId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from and to bin must differ");
        }
        if (!binInFarm(farmId, r.fromBinId()) || !binInFarm(farmId, r.toBinId())) {
            throw new AccessDeniedException("access denied");
        }
        if (onHand(farmId, r.itemId(), r.lotId(), r.fromBinId()).compareTo(r.quantity()) < 0) {
            throw conflict("not enough stock in source bin");
        }
        BigDecimal unitCost = lotUnitCost(farmId, r.lotId());
        BigDecimal lineCost = unitCost == null ? null : r.quantity().multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
        UUID transferId = UUID.randomUUID();
        insertLedger(farmId, r.itemId(), r.lotId(), r.fromBinId(), "transfer_out", r.quantity().negate(),
                "manual", transferId, null, unitCost, lineCost, user);
        insertLedger(farmId, r.itemId(), r.lotId(), r.toBinId(), "transfer_in", r.quantity(),
                "manual", transferId, null, unitCost, lineCost, user);
        return transferId;
    }

    @Transactional
    public UUID adjust(UUID farmId, UUID orgId, UUID user, AdjustmentRequest r) {
        return adjust(farmId, orgId, user, r, "manual", null);
    }

    /** An adjustment that keeps what caused it, such as a stock count. */
    @Transactional
    public UUID adjust(UUID farmId, UUID orgId, UUID user, AdjustmentRequest r, String referenceType,
                       UUID referenceId) {
        lockItem(orgId, r.itemId());
        if (!binInFarm(farmId, r.binId())) {
            throw new AccessDeniedException("access denied");
        }
        if (r.quantity().signum() == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "adjustment cannot be zero");
        }
        if (r.quantity().signum() < 0
                && onHand(farmId, r.itemId(), r.lotId(), r.binId()).add(r.quantity()).signum() < 0) {
            throw conflict("adjustment would make stock negative");
        }
        BigDecimal unitCost = lotUnitCost(farmId, r.lotId());
        BigDecimal lineCost = unitCost == null ? null : r.quantity().abs().multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
        return insertLedger(farmId, r.itemId(), r.lotId(), r.binId(), "adjustment", r.quantity(),
                referenceType, referenceId, r.reason().trim(), unitCost, lineCost, user);
    }

    // ------------------------------------------------------------------ reservations

    @Transactional
    public ReservationDto reserve(UUID farmId, UUID orgId, UUID user, ReservationRequest r) {
        lockItem(orgId, r.itemId());
        requireConsumer(farmId, r.referenceType(), r.referenceId());
        BigDecimal free = FefoAllocator.usable(stockLots(farmId, r.itemId()), farmToday(farmId))
                .subtract(activeReserved(farmId, r.itemId(), null));
        if (r.quantity().compareTo(free) > 0) {
            throw conflict("not enough unreserved stock: " + free.max(BigDecimal.ZERO) + " available");
        }
        UUID id = jdbc.queryForObject(
                "insert into inv_reservations (farm_id, item_id, quantity, reference_type, reference_id,"
                        + " needed_by, created_by) values (?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, r.itemId(), r.quantity(), r.referenceType(), r.referenceId(),
                r.neededBy(), user);
        events.publish(farmId, DomainEventPublisher.INVENTORY_CHANGED, "inv_reservation", id,
                Map.of("itemId", r.itemId(), "reservationId", id,
                        "movementType", "reservation", "quantity", r.quantity()));
        return new ReservationDto(id, r.itemId(), r.quantity(), BigDecimal.ZERO,
                r.referenceType(), r.referenceId(), "active");
    }

    @Transactional
    public ReservationDto release(UUID farmId, UUID orgId, UUID id) {
        List<UUID> items = jdbc.queryForList(
                "select item_id from inv_reservations where id = ? and farm_id = ?", UUID.class, id, farmId);
        if (items.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        lockItem(orgId, items.get(0));
        ReservationDto current = reservation(farmId, id);
        if ("fulfilled".equals(current.status())) {
            throw conflict("reservation is already fulfilled");
        }
        if ("active".equals(current.status())) {
            jdbc.update("update inv_reservations set status = 'released', updated_at = now() where id = ?", id);
            events.publish(farmId, DomainEventPublisher.INVENTORY_CHANGED, "inv_reservation", id,
                    Map.of("itemId", items.get(0), "reservationId", id,
                            "movementType", "reservation_release"));
            return reservation(farmId, id);
        }
        return current;
    }

    public List<ReservationDto> reservations(UUID farmId) {
        return jdbc.query(
                "select id, item_id, quantity, fulfilled_quantity, reference_type, reference_id, status"
                        + " from inv_reservations where farm_id = ? order by created_at desc",
                (rs, n) -> reservationRow(rs), farmId);
    }

    // ------------------------------------------------------------------ reads

    /** On hand, expired, reserved and available per item of the organization. */
    public List<StockDto> stock(UUID farmId, UUID orgId) {
        LocalDate today = farmToday(farmId);
        Map<UUID, BigDecimal[]> totals = new HashMap<>();
        jdbc.query(
                "select l.item_id, coalesce(sum(l.quantity), 0) on_hand,"
                        + " coalesce(sum(case when lot.expires_on < ? or inv_lot_blocked(lot.id) then l.quantity else 0 end), 0) expired"
                        + " from inv_ledger l join inv_lots lot on lot.id = l.lot_id"
                        + " where l.farm_id = ? group by l.item_id",
                rs -> {
                    totals.put(rs.getObject("item_id", UUID.class),
                            new BigDecimal[]{rs.getBigDecimal("on_hand"), rs.getBigDecimal("expired")});
                }, today, farmId);
        Map<UUID, BigDecimal> reserved = new HashMap<>();
        jdbc.query(
                "select item_id, coalesce(sum(quantity - fulfilled_quantity), 0) reserved"
                        + " from inv_reservations where farm_id = ? and status = 'active' group by item_id",
                rs -> {
                    reserved.put(rs.getObject("item_id", UUID.class), rs.getBigDecimal("reserved"));
                }, farmId);

        List<StockDto> out = new ArrayList<>();
        for (ItemDto item : items(orgId)) {
            BigDecimal[] t = totals.getOrDefault(item.id(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            BigDecimal res = reserved.getOrDefault(item.id(), BigDecimal.ZERO);
            BigDecimal usable = t[0].subtract(t[1]);
            BigDecimal avail = usable.subtract(res).max(BigDecimal.ZERO);
            boolean lowStock = isLowStock(avail, item.reorderThreshold());
            out.add(new StockDto(item.id(), item.code(), item.name(), item.uomCode(),
                    t[0], t[1], res, avail, item.reorderThreshold(), lowStock));
        }
        return out;
    }

    /** Items where reorderThreshold is configured (non-null) and usable available stock <= reorderThreshold. */
    public List<StockDto> lowStock(UUID farmId, UUID orgId) {
        return stock(farmId, orgId).stream().filter(StockDto::lowStock).toList();
    }

    public static boolean isLowStock(BigDecimal usableAvailable, BigDecimal reorderThreshold) {
        if (reorderThreshold == null || usableAvailable == null) return false;
        return usableAvailable.compareTo(reorderThreshold) <= 0;
    }

    /** Lots of one item with stock left, in FEFO order. */
    public List<LotDto> lots(UUID farmId, UUID itemId) {
        return lots(farmId, itemId, true);
    }

    public List<LotDto> lots(UUID farmId, UUID itemId, boolean includeCost) {
        LocalDate today = farmToday(farmId);
        return jdbc.query(
                "with lot_costs as ("
                        + " select lot_id,"
                        + " case when count(*) > 0 and count(*) filter (where unit_cost_idr is null) = 0"
                        + " and coalesce(sum(quantity), 0) > 0"
                        + " then round(coalesce(sum(total_cost_idr), 0) / sum(quantity), 2)"
                        + " else null end as unit_cost_idr,"
                        + " max(currency) as currency"
                        + " from inv_ledger where farm_id = ? and movement_type = 'receipt' group by lot_id"
                        + ") "
                        + "select lot.id, lot.lot_code, lot.expires_on, sum(l.quantity) on_hand,"
                        + " lc.unit_cost_idr, coalesce(lc.currency, 'IDR') as currency,"
                        + " inv_lot_block_reason(lot.id) as block_reason"
                        + " from inv_lots lot join inv_ledger l on l.lot_id = lot.id"
                        + " left join lot_costs lc on lc.lot_id = lot.id"
                        + " where lot.farm_id = ? and lot.item_id = ?"
                        + " group by lot.id, lot.lot_code, lot.expires_on, lc.unit_cost_idr, lc.currency"
                        + " having sum(l.quantity) > 0"
                        + " order by lot.expires_on nulls last, lot.lot_code",
                (rs, n) -> {
                    LocalDate exp = rs.getObject("expires_on", LocalDate.class);
                    String blockReason = rs.getString("block_reason");
                    return new LotDto(rs.getObject("id", UUID.class), rs.getString("lot_code"), exp,
                            exp != null && exp.isBefore(today), rs.getBigDecimal("on_hand"),
                            includeCost ? rs.getBigDecimal("unit_cost_idr") : null,
                            includeCost ? rs.getString("currency") : null,
                            blockReason != null, blockReason);
                }, farmId, farmId, itemId);
    }

    @Transactional
    public LotDto holdLot(UUID farmId, UUID orgId, UUID user, UUID lotId, String reason) {
        return recordHoldEvent(farmId, orgId, user, lotId, "hold", reason);
    }

    @Transactional
    public LotDto releaseLot(UUID farmId, UUID orgId, UUID user, UUID lotId, String reason) {
        return recordHoldEvent(farmId, orgId, user, lotId, "release", reason);
    }

    private LotDto recordHoldEvent(UUID farmId, UUID orgId, UUID user, UUID lotId, String action, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "reason is required");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select item_id, organization_id from inv_lots where id = ? and farm_id = ? for update",
                lotId, farmId);
        if (rows.isEmpty() || !orgId.equals(rows.get(0).get("organization_id"))) {
            throw new AccessDeniedException("access denied");
        }
        jdbc.update(
                "insert into inv_lot_hold_events (farm_id, lot_id, action, reason, recorded_by) values (?, ?, ?, ?, ?)",
                farmId, lotId, action, reason.trim(), user);
        UUID itemId = (UUID) rows.get(0).get("item_id");
        Map<String, Object> holdPayload = new LinkedHashMap<>();
        holdPayload.put("itemId", itemId);
        holdPayload.put("lotId", lotId);
        holdPayload.put("action", action);
        events.publish(farmId, DomainEventPublisher.INVENTORY_LOT_HOLD_CHANGED, "inv_lot_hold", UUID.randomUUID(), holdPayload);
        return lots(farmId, itemId, true).stream()
                .filter(l -> l.lotId().equals(lotId))
                .findFirst()
                .orElseGet(() -> {
                    LocalDate today = farmToday(farmId);
                    return jdbc.queryForObject(
                            "select lot.id, lot.lot_code, lot.expires_on, inv_lot_block_reason(lot.id) as block_reason"
                                    + " from inv_lots lot where lot.id = ?",
                            (rs, n) -> {
                                LocalDate exp = rs.getObject("expires_on", LocalDate.class);
                                String br = rs.getString("block_reason");
                                return new LotDto(rs.getObject("id", UUID.class), rs.getString("lot_code"), exp,
                                        exp != null && exp.isBefore(today), BigDecimal.ZERO, null, null,
                                        br != null, br);
                            }, lotId);
                });
    }

    @Transactional
    public void linkTraceLot(UUID farmId, UUID invLotId, UUID traceLotId) {
        linkTraceLot(farmId, invLotId, traceLotId, null);
    }

    @Transactional
    public void linkTraceLot(UUID farmId, UUID invLotId, UUID traceLotId, UUID actorId) {
        if (invLotId == null || traceLotId == null) return;
        jdbc.update(
                "insert into inv_lot_trace_links (inv_lot_id, trace_lot_id, farm_id) values (?, ?, ?)"
                        + " on conflict (inv_lot_id, trace_lot_id) do nothing",
                invLotId, traceLotId, farmId);
        // Forward PHI hold propagation: if the linked trace lot or any ancestor is PHI-quarantined,
        // automatically place the inventory lot on hold in the same transaction.
        List<Map<String, Object>> phiAncestors = jdbc.queryForList(
                "with recursive ancestors(id) as ("
                        + " select ?::uuid"
                        + " union"
                        + " select e.parent_lot_id from trace_lot_edges e join ancestors a on a.id = e.child_lot_id"
                        + " where e.parent_lot_id is not null"
                        + ") select t.id, t.quarantine_reason from ancestors a"
                        + " join trace_lots t on t.id = a.id"
                        + " where t.status = 'quarantined' and t.quarantine_reason in ('RETRO_PHI_HOLD', 'PHI_HOLD')"
                        + " limit 1",
                traceLotId);
        if (!phiAncestors.isEmpty()) {
            UUID sourceTraceLotId = (UUID) phiAncestors.get(0).get("id");
            String reasonCode = (String) phiAncestors.get(0).get("quarantine_reason");
            UUID recordedBy = actorId != null ? actorId : UUID.fromString(NIL);
            appendSystemHoldIfAbsent(farmId, invLotId, reasonCode,
                    "Automatic hold propagated from PHI-quarantined trace lot " + sourceTraceLotId,
                    "trace_lot", sourceTraceLotId, recordedBy);
        }
    }

    /**
     * Appends an automated hold event in {@code inv_lot_hold_events} if no hold event
     * already exists for the same {@code (invLotId, referenceId, reasonCode)}.
     */
    @Transactional
    public boolean appendSystemHoldIfAbsent(UUID farmId, UUID invLotId, String reasonCode,
                                            String reason, String referenceType, UUID referenceId,
                                            UUID actorId) {
        if (referenceId != null) {
            Integer existing = jdbc.queryForObject(
                    "select count(*) from inv_lot_hold_events"
                            + " where lot_id = ? and reference_id = ? and reason_code = ? and action = 'hold'",
                    Integer.class, invLotId, referenceId, reasonCode);
            if (existing != null && existing > 0) {
                return false;
            }
        }
        UUID recordedBy = actorId != null ? actorId : UUID.fromString(NIL);
        jdbc.update(
                "insert into inv_lot_hold_events"
                        + " (farm_id, lot_id, action, reason, reason_code, reference_type, reference_id, recorded_by)"
                        + " values (?, ?, 'hold', ?, ?, ?, ?, ?)",
                farmId, invLotId, reason.trim(), reasonCode, referenceType, referenceId, recordedBy);
        return true;
    }

    /** True if any non-expired lot of this item on the farm with positive on-hand stock is blocked. */
    public boolean hasBlockedStock(UUID farmId, UUID itemId, LocalDate usableOn) {
        LocalDate day = usableOn != null ? usableOn : farmToday(farmId);
        Integer n = jdbc.queryForObject(
                "select count(*) from ("
                        + " select l.lot_id"
                        + " from inv_ledger l join inv_lots lot on lot.id = l.lot_id"
                        + " where l.farm_id = ? and l.item_id = ?"
                        + " and (lot.expires_on is null or lot.expires_on >= ?)"
                        + " and inv_lot_blocked(l.lot_id)"
                        + " group by l.lot_id having sum(l.quantity) > 0"
                        + ") blocked",
                Integer.class, farmId, itemId, day);
        return n != null && n > 0;
    }

    public record MovementFilter(String q, String category, String type, LocalDate from, LocalDate to,
                                 int limit, int offset) {}

    public List<MovementDto> movements(UUID farmId, int limit) {
        return movements(farmId, new MovementFilter(null, null, null, null, null, limit, 0), true);
    }

    public List<MovementDto> movements(UUID farmId, MovementFilter f) {
        return movements(farmId, f, true);
    }

    public List<MovementDto> movements(UUID farmId, MovementFilter f, boolean includeCost) {
        int bounded = Math.max(1, Math.min(f.limit(), 500));
        int offset = Math.max(0, f.offset());
        StringBuilder sql = new StringBuilder("select l.id, l.item_id, i.code item_code, i.name item_name, l.lot_id, lot.lot_code,"
                + " l.bin_id, b.code bin_code, w.name warehouse_name, l.movement_type, l.quantity,"
                + " i.uom_code, l.reference_type, l.reference_id, l.reason, l.created_at,"
                + " l.unit_cost_idr, l.total_cost_idr, l.currency"
                + " from inv_ledger l join farms f on f.id = l.farm_id"
                + " join inv_items i on i.id = l.item_id"
                + " join inv_lots lot on lot.id = l.lot_id join inv_bins b on b.id = l.bin_id"
                + " join inv_warehouses w on w.id = b.warehouse_id"
                + " where l.farm_id = ?");
        List<Object> args = new java.util.ArrayList<>();
        args.add(farmId);
        if (f.q() != null && !f.q().isBlank()) {
            String q = f.q().trim();
            sql.append(" and (position(lower(?) in lower(i.code)) > 0"
                    + " or position(lower(?) in lower(i.name)) > 0"
                    + " or position(lower(?) in lower(lot.lot_code)) > 0)");
            args.add(q);
            args.add(q);
            args.add(q);
        }
        if (f.category() != null && !f.category().isBlank()) {
            sql.append(" and i.category = ?");
            args.add(f.category().trim());
        }
        if (f.type() != null && !f.type().isBlank()) {
            sql.append(" and l.movement_type = ?");
            args.add(f.type().trim());
        }
        if (f.from() != null) {
            sql.append(" and (l.created_at at time zone f.timezone)::date >= ?");
            args.add(f.from());
        }
        if (f.to() != null) {
            sql.append(" and (l.created_at at time zone f.timezone)::date <= ?");
            args.add(f.to());
        }
        sql.append(" order by l.created_at desc, l.id desc limit ? offset ?");
        args.add(bounded);
        args.add(offset);
        return jdbc.query(sql.toString(),
                (rs, n) -> new MovementDto(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"), rs.getString("item_name"), rs.getObject("lot_id", UUID.class),
                        rs.getString("lot_code"), rs.getObject("bin_id", UUID.class), rs.getString("bin_code"),
                        rs.getString("warehouse_name"), rs.getString("movement_type"), rs.getBigDecimal("quantity"),
                        rs.getString("uom_code"), rs.getString("reference_type"),
                        rs.getObject("reference_id", UUID.class), rs.getString("reason"),
                        rs.getObject("created_at", java.time.OffsetDateTime.class),
                        includeCost ? rs.getBigDecimal("unit_cost_idr") : null,
                        includeCost ? rs.getBigDecimal("total_cost_idr") : null,
                        includeCost ? rs.getString("currency") : null), args.toArray());
    }

    /** Stock valuation and issued cost grouped by consumer for [from, to] (farm local date). */
    public InventoryCostSummaryDto costSummary(UUID farmId, UUID orgId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
        }
        int[] unpricedLots = {0};
        BigDecimal[] knownStock = {BigDecimal.ZERO};
        Map<UUID, List<BigDecimal[]>> byItem = new LinkedHashMap<>();
        Map<UUID, ItemDto> itemMeta = new HashMap<>();
        for (ItemDto it : items(orgId)) {
            itemMeta.put(it.id(), it);
        }
        jdbc.query(
                "with lot_costs as ("
                        + " select lot_id,"
                        + " case when count(*) > 0 and count(*) filter (where unit_cost_idr is null) = 0"
                        + " and coalesce(sum(quantity), 0) > 0"
                        + " then round(coalesce(sum(total_cost_idr), 0) / sum(quantity), 2)"
                        + " else null end as unit_cost_idr"
                        + " from inv_ledger where farm_id = ? and movement_type = 'receipt' group by lot_id"
                        + ") "
                        + "select l.item_id, l.lot_id, sum(l.quantity) on_hand, lc.unit_cost_idr"
                        + " from inv_ledger l left join lot_costs lc on lc.lot_id = l.lot_id"
                        + " where l.farm_id = ? group by l.item_id, l.lot_id, lc.unit_cost_idr"
                        + " having sum(l.quantity) > 0",
                rs -> {
                    UUID itemId = rs.getObject("item_id", UUID.class);
                    BigDecimal onHand = rs.getBigDecimal("on_hand");
                    BigDecimal unitCost = rs.getBigDecimal("unit_cost_idr");
                    if (unitCost == null) {
                        unpricedLots[0]++;
                    } else {
                        knownStock[0] = knownStock[0].add(onHand.multiply(unitCost).setScale(2, RoundingMode.HALF_UP));
                    }
                    byItem.computeIfAbsent(itemId, k -> new ArrayList<>())
                            .add(new BigDecimal[]{onHand, unitCost});
                }, farmId, farmId);

        List<ItemCostValuationDto> itemRows = new ArrayList<>();
        for (ItemDto meta : items(orgId)) {
            List<BigDecimal[]> lots = byItem.get(meta.id());
            if (lots == null || lots.isEmpty()) continue;
            BigDecimal totalQty = BigDecimal.ZERO;
            BigDecimal pricedQty = BigDecimal.ZERO;
            BigDecimal unpricedQty = BigDecimal.ZERO;
            BigDecimal knownVal = BigDecimal.ZERO;
            for (BigDecimal[] row : lots) {
                BigDecimal qty = row[0];
                BigDecimal uc = row[1];
                totalQty = totalQty.add(qty);
                if (uc == null) {
                    unpricedQty = unpricedQty.add(qty);
                } else {
                    pricedQty = pricedQty.add(qty);
                    knownVal = knownVal.add(qty.multiply(uc).setScale(2, RoundingMode.HALF_UP));
                }
            }
            boolean incomplete = unpricedQty.signum() > 0;
            BigDecimal avg = pricedQty.signum() > 0
                    ? knownVal.divide(pricedQty, 2, RoundingMode.HALF_UP) : null;
            itemRows.add(new ItemCostValuationDto(meta.id(), meta.code(), meta.name(), meta.category(), meta.uomCode(),
                    totalQty, pricedQty, unpricedQty, avg, knownVal, incomplete ? null : knownVal, incomplete));
        }

        BigDecimal[] knownIssued = {BigDecimal.ZERO};
        int[] unpricedIssues = {0};
        List<IssueCostByConsumerDto> consumerRows = jdbc.query(
                "select l.reference_type, l.reference_id, count(*) issue_count,"
                        + " coalesce(sum(l.total_cost_idr), 0) known_cost,"
                        + " count(*) filter (where l.total_cost_idr is null) unpriced_count"
                        + " from inv_ledger l join farms f on f.id = l.farm_id"
                        + " where l.farm_id = ? and l.movement_type = 'issue'"
                        + " and (l.created_at at time zone f.timezone)::date between ? and ?"
                        + " group by l.reference_type, l.reference_id"
                        + " order by l.reference_type, l.reference_id",
                (rs, n) -> {
                    BigDecimal known = rs.getBigDecimal("known_cost");
                    int unpriced = rs.getInt("unpriced_count");
                    knownIssued[0] = knownIssued[0].add(known);
                    unpricedIssues[0] += unpriced;
                    boolean incomplete = unpriced > 0;
                    return new IssueCostByConsumerDto(
                            rs.getString("reference_type"),
                            rs.getObject("reference_id", UUID.class),
                            rs.getInt("issue_count"),
                            known,
                            unpriced,
                            incomplete ? null : known,
                            incomplete);
                }, farmId, from, to);

        return new InventoryCostSummaryDto(
                from, to, "IDR",
                knownStock[0], unpricedLots[0], unpricedLots[0] > 0,
                knownIssued[0], unpricedIssues[0], unpricedIssues[0] > 0,
                itemRows, consumerRows);
    }

    public List<BinStockDto> binStock(UUID farmId) {
        return jdbc.query("select l.item_id, i.code item_code, i.name item_name, l.bin_id, b.code bin_code,"
                        + " w.name warehouse_name, sum(l.quantity) on_hand, i.uom_code"
                        + " from inv_ledger l join inv_items i on i.id = l.item_id"
                        + " join inv_bins b on b.id = l.bin_id join inv_warehouses w on w.id = b.warehouse_id"
                        + " where l.farm_id = ? group by l.item_id, i.code, i.name, l.bin_id, b.code, w.name, i.uom_code"
                        + " having sum(l.quantity) > 0 order by i.code, w.name, b.code",
                (rs, n) -> new BinStockDto(rs.getObject("item_id", UUID.class), rs.getString("item_code"),
                        rs.getString("item_name"), rs.getObject("bin_id", UUID.class), rs.getString("bin_code"),
                        rs.getString("warehouse_name"), rs.getBigDecimal("on_hand"), rs.getString("uom_code")),
                farmId);
    }

    // ------------------------------------------------------------------ helpers

    private void lockItem(UUID orgId, UUID itemId) {
        List<UUID> org = jdbc.queryForList(
                "select organization_id from inv_items where id = ? for update", UUID.class, itemId);
        if (org.isEmpty() || !org.get(0).equals(orgId)) {
            throw new AccessDeniedException("access denied");
        }
    }

    /** The consumer must exist on this farm. Another farm's id gets the same answer as an unknown one. */
    private void requireConsumer(UUID farmId, String type, UUID id) {
        String table = CONSUMERS.get(type);
        if (table == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown reference type");
        }
        if (jdbc.queryForObject("select count(*) from " + table + " where id = ? and farm_id = ?",
                Integer.class, id, farmId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, type + " not found on this farm");
        }
    }

    private boolean warehouseInFarm(UUID farmId, UUID warehouseId) {
        return jdbc.queryForObject("select count(*) from inv_warehouses where id = ? and farm_id = ?",
                Integer.class, warehouseId, farmId) > 0;
    }

    private boolean binInFarm(UUID farmId, UUID binId) {
        return jdbc.queryForObject("select count(*) from inv_bins where id = ? and farm_id = ?",
                Integer.class, binId, farmId) > 0;
    }

    private List<LotStock> stockLots(UUID farmId, UUID itemId) {
        return jdbc.query(
                "select l.lot_id, l.bin_id, lot.expires_on, sum(l.quantity) on_hand"
                        + " from inv_ledger l join inv_lots lot on lot.id = l.lot_id"
                        + " where l.farm_id = ? and l.item_id = ? and not inv_lot_blocked(l.lot_id)"
                        + " group by l.lot_id, l.bin_id, lot.expires_on"
                        + " having sum(l.quantity) > 0",
                (rs, n) -> new LotStock(rs.getObject("lot_id", UUID.class), rs.getObject("bin_id", UUID.class),
                        rs.getObject("expires_on", LocalDate.class), rs.getBigDecimal("on_hand")),
                farmId, itemId);
    }

    /**
     * A lot's block as it stood before a moment (parameter). A retroactive hold says the lot was unsafe all along, and
     * a quarantined or voided trace lot keeps no history, so both block whatever the moment.
     */
    private static final String BLOCKED_AS_OF = """
            (coalesce((select h.action = 'hold' from inv_lot_hold_events h
                        where h.lot_id = lot.id and h.created_at < ?
                        order by h.created_at desc, h.id desc limit 1), false)
             or coalesce((select h.action = 'hold' and h.reason_code like 'RETRO%' from inv_lot_hold_events h
                           where h.lot_id = lot.id
                           order by h.created_at desc, h.id desc limit 1), false)
             or exists (
                 with recursive ancestors(id) as (
                     select tl.trace_lot_id from inv_lot_trace_links tl where tl.inv_lot_id = lot.id
                     union
                     select e.parent_lot_id from trace_lot_edges e join ancestors a on a.id = e.child_lot_id
                      where e.parent_lot_id is not null
                 )
                 select 1 from ancestors a join trace_lots t on t.id = a.id
                  where t.status in ('quarantined', 'voided')))
            """;

    /** The end of a day on this farm. */
    private OffsetDateTime dayEnd(UUID farmId, LocalDate day) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return day.plusDays(1).atStartOfDay(ZoneId.of(zone)).toOffsetDateTime();
    }

    /** {@link #stockLots} as it stood at the end of {@code day}, cut to what is still on hand. */
    private List<LotStock> stockLotsAsOf(UUID farmId, UUID itemId, LocalDate day) {
        OffsetDateTime end = dayEnd(farmId, day);
        Map<UUID, BigDecimal> hadThen = new HashMap<>();
        jdbc.query("select lot_id, sum(quantity) had from inv_ledger"
                        + " where farm_id = ? and item_id = ? and created_at < ? group by lot_id",
                rs -> {
                    hadThen.put(rs.getObject("lot_id", UUID.class), rs.getBigDecimal("had"));
                }, farmId, itemId, end);
        List<LotStock> now = jdbc.query(
                "select l.lot_id, l.bin_id, lot.expires_on, sum(l.quantity) on_hand"
                        + " from inv_ledger l join inv_lots lot on lot.id = l.lot_id"
                        + " where l.farm_id = ? and l.item_id = ? and not " + BLOCKED_AS_OF
                        + " group by l.lot_id, l.bin_id, lot.id, lot.expires_on"
                        + " having sum(l.quantity) > 0"
                        + " order by l.lot_id, l.bin_id",
                (rs, n) -> new LotStock(rs.getObject("lot_id", UUID.class), rs.getObject("bin_id", UUID.class),
                        rs.getObject("expires_on", LocalDate.class), rs.getBigDecimal("on_hand")),
                farmId, itemId, end);
        List<LotStock> out = new ArrayList<>();
        for (LotStock s : now) {
            // one lot can sit in several bins, so what it had then is shared out between them
            BigDecimal left = hadThen.getOrDefault(s.lotId(), BigDecimal.ZERO);
            BigDecimal take = s.onHand().min(left);
            if (take.signum() <= 0) continue;
            hadThen.put(s.lotId(), left.subtract(take));
            out.add(new LotStock(s.lotId(), s.binId(), s.expiresOn(), take));
        }
        return out;
    }

    /** {@link #hasBlockedStock} for {@link #issueAsOf}: stock that had arrived by that day but could not be drawn. */
    public boolean hasBlockedStockAsOf(UUID farmId, UUID itemId, LocalDate day) {
        OffsetDateTime end = dayEnd(farmId, day);
        Integer n = jdbc.queryForObject(
                "select count(*) from ("
                        + " select l.lot_id from inv_ledger l join inv_lots lot on lot.id = l.lot_id"
                        + " where l.farm_id = ? and l.item_id = ? and l.created_at < ?"
                        + " and (lot.expires_on is null or lot.expires_on >= ?)"
                        + " and " + BLOCKED_AS_OF
                        + " group by l.lot_id having sum(l.quantity) > 0"
                        + ") blocked",
                Integer.class, farmId, itemId, end, day, end);
        return n != null && n > 0;
    }

    private BigDecimal onHand(UUID farmId, UUID itemId, UUID lotId, UUID binId) {
        return jdbc.queryForObject(
                "select coalesce(sum(quantity), 0) from inv_ledger"
                        + " where farm_id = ? and item_id = ? and lot_id = ? and bin_id = ?",
                BigDecimal.class, farmId, itemId, lotId, binId);
    }

    /** Remaining quantity of active holds on the item, leaving out one hold (the caller's own). */
    private BigDecimal activeReserved(UUID farmId, UUID itemId, UUID exceptReservation) {
        return jdbc.queryForObject(
                "select coalesce(sum(quantity - fulfilled_quantity), 0) from inv_reservations"
                        + " where farm_id = ? and item_id = ? and status = 'active'"
                        + " and id <> coalesce(?::uuid, '" + NIL + "'::uuid)",
                BigDecimal.class, farmId, itemId, exceptReservation);
    }

    private ReservationDto reservation(UUID farmId, UUID id) {
        return jdbc.queryForObject(
                "select id, item_id, quantity, fulfilled_quantity, reference_type, reference_id, status"
                        + " from inv_reservations where id = ? and farm_id = ?",
                (rs, n) -> reservationRow(rs), id, farmId);
    }

    private static ReservationDto reservationRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ReservationDto(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                rs.getBigDecimal("quantity"), rs.getBigDecimal("fulfilled_quantity"),
                rs.getString("reference_type"), rs.getObject("reference_id", UUID.class),
                rs.getString("status"));
    }

    /** {@link #lotUnitCost} for many lots in one query. Lots without a usable cost are absent. */
    Map<UUID, BigDecimal> lotUnitCosts(UUID farmId, Collection<UUID> lotIds) {
        Map<UUID, BigDecimal> costs = new HashMap<>();
        if (lotIds.isEmpty()) return costs;
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        args.addAll(lotIds);
        jdbc.query("select lot_id, case when count(*) filter (where unit_cost_idr is null) = 0"
                        + " and coalesce(sum(quantity), 0) > 0"
                        + " then round(coalesce(sum(total_cost_idr), 0) / sum(quantity), 2)"
                        + " else null end unit_cost"
                        + " from inv_ledger where farm_id = ? and movement_type = 'receipt' and lot_id in ("
                        + String.join(",", Collections.nCopies(lotIds.size(), "?")) + ") group by lot_id",
                rs -> {
                    costs.put(rs.getObject("lot_id", UUID.class), rs.getBigDecimal("unit_cost"));
                }, args.toArray());
        return costs;
    }

    BigDecimal lotUnitCost(UUID farmId, UUID lotId) {
        return jdbc.queryForObject(
                "select case when count(*) > 0 and count(*) filter (where unit_cost_idr is null) = 0"
                        + " and coalesce(sum(quantity), 0) > 0"
                        + " then round(coalesce(sum(total_cost_idr), 0) / sum(quantity), 2)"
                        + " else null end"
                        + " from inv_ledger where farm_id = ? and lot_id = ? and movement_type = 'receipt'",
                BigDecimal.class, farmId, lotId);
    }

    private UUID insertLedger(UUID farmId, UUID itemId, UUID lotId, UUID binId, String type, BigDecimal qty,
                              String refType, UUID refId, String reason, BigDecimal unitCostIdr,
                              BigDecimal totalCostIdr, UUID user) {
        UUID id = jdbc.queryForObject(
                "insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity,"
                        + " reference_type, reference_id, reason, unit_cost_idr, total_cost_idr, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, itemId, lotId, binId, type, qty, refType, refId, reason,
                unitCostIdr, totalCostIdr, user);
        if ("issue".equals(type)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("itemId", itemId);
            payload.put("lotId", lotId);
            payload.put("quantity", qty.negate());
            payload.put("referenceType", refType);
            payload.put("referenceId", refId);
            if (unitCostIdr != null) payload.put("unitCostIdr", unitCostIdr);
            if (totalCostIdr != null) payload.put("totalCostIdr", totalCostIdr);
            events.publish(farmId, DomainEventPublisher.INVENTORY_ISSUED, "inv_ledger", id, payload);
        } else if ("receipt".equals(type) || "adjustment".equals(type)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("itemId", itemId);
            payload.put("lotId", lotId);
            payload.put("movementType", type);
            payload.put("quantity", qty);
            events.publish(farmId, DomainEventPublisher.INVENTORY_CHANGED, "inv_ledger", id, payload);
        }
        return id;
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}
