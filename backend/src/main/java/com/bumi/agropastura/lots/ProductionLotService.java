package com.bumi.agropastura.lots;

import com.bumi.agropastura.lots.LotDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Manages production lots inside {@code trace_lots} and lineage inside {@code trace_lot_edges}.
 * Core lot facts (quantity, unit, grade, rejects, source) are immutable; corrections void the old
 * lot, create a replacement, and link them with a {@code correction} edge.
 */
@Service
@RequiredArgsConstructor
public class ProductionLotService {

    public static final String ORIGIN_PALM = "palm_harvest";
    public static final String ORIGIN_HARVEST = "harvest_report";
    public static final String ORIGIN_LIVESTOCK = "livestock_output";
    public static final String ORIGIN_AQUACULTURE = "aquaculture_output";

    private static final String LOT_SELECT =
            "select l.id, l.lot_code, l.lot_kind, l.origin_domain, l.origin_entity_id, l.product_code,"
                    + " l.quantity, l.uom_code, l.rejected_quantity, l.weight_kg, l.grade, l.status,"
                    + " l.quarantine_reason, l.quarantine_released_at, l.quarantine_release_reason,"
                    + " l.harvested_on, l.source_block_id, b.code as source_block_code,"
                    + " l.source_zone_id, z.code as source_zone_code, l.source_batch_id,"
                    + " l.source_group_id, g.code as source_group_code,"
                    + " l.corrects_lot_id, l.voided_at, l.created_at,"
                    + " exists (select 1 from inv_lot_trace_links lnk"
                    + "   where lnk.farm_id = l.farm_id and lnk.trace_lot_id = l.id"
                    + "     and (select h.action from inv_lot_hold_events h"
                    + "          where h.farm_id = lnk.farm_id and h.lot_id = lnk.inv_lot_id"
                    + "          order by h.created_at desc, h.id desc limit 1) = 'hold') as inv_held"
                    + " from trace_lots l"
                    + " left join blocks b on b.id = l.source_block_id and b.farm_id = l.farm_id"
                    + " left join zones z on z.id = l.source_zone_id and z.farm_id = l.farm_id"
                    + " left join animal_groups g on g.id = l.source_group_id and g.farm_id = l.farm_id";

    private static final String EDGE_SELECT =
            "select e.id, e.parent_lot_id, p.lot_code as parent_lot_code,"
                    + " e.child_lot_id, c.lot_code as child_lot_code,"
                    + " e.relation_type, e.source_domain, e.source_event_id,"
                    + " e.quantity, e.uom_code, e.created_at"
                    + " from trace_lot_edges e"
                    + " left join trace_lots p on p.id = e.parent_lot_id"
                    + " join trace_lots c on c.id = e.child_lot_id";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public static String lotCode(String prefix, LocalDate day, UUID sourceId) {
        return prefix + "-" + day.format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + sourceId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    /** Creates or resolves the lot for an oil palm harvest entry, inside the caller's transaction. */
    @Transactional
    public HarvestWriteDto onPalmHarvest(UUID farmId, UUID entryId, UUID blockId, UUID zoneId,
                                         LocalDate harvestDate, int bunchCount, BigDecimal totalWeightKg,
                                         String grade, BigDecimal rejectedQuantity,
                                         UUID correctsId, boolean voided, UUID userId) {
        UUID orgId = farmOrgId(farmId);
        UUID oldLotId = null;
        String oldLotCode = null;
        if (correctsId != null) {
            Optional<LotRef> prev = findByOrigin(farmId, ORIGIN_PALM, correctsId);
            if (prev.isPresent()) {
                oldLotId = prev.get().id();
                oldLotCode = prev.get().code();
                voidLot(farmId, oldLotId, userId);
            }
            if (voided) {
                return new HarvestWriteDto(entryId, oldLotId, oldLotCode, oldLotId == null ? null : "voided");
            }
        }

        boolean phiHold = hasActivePhiForPalm(farmId, blockId, zoneId, harvestDate);
        UUID batchId = zoneId == null ? null : activeBatchId(zoneId, harvestDate);
        String code = lotCode("PALM", harvestDate, entryId);
        BigDecimal qty = BigDecimal.valueOf(bunchCount);
        BigDecimal rej = rejectedQuantity == null ? BigDecimal.ZERO : rejectedQuantity;
        String status = phiHold ? "quarantined" : "active";
        String reason = phiHold ? "PHI_HOLD" : null;

        UUID lotId = insertLotIdempotent(orgId, farmId, code, "crop_harvest", ORIGIN_PALM, entryId,
                "OIL_PALM", qty, "bunch", rej, totalWeightKg, blankToNull(grade),
                status, reason, harvestDate, blockId, zoneId, batchId, null, oldLotId, userId);

        if (oldLotId != null && !oldLotId.equals(lotId)) {
            insertEdgeIfAbsent(orgId, farmId, oldLotId, lotId, "correction", ORIGIN_PALM, entryId, qty, "bunch");
        }
        LotRef saved = findByOrigin(farmId, ORIGIN_PALM, entryId).orElseThrow();
        return new HarvestWriteDto(entryId, saved.id(), saved.code(), saved.status());
    }

    @Transactional
    public HarvestWriteDto onHarvestReport(UUID farmId, UUID reportId, UUID zoneId,
                                           LocalDate harvestDate, BigDecimal quantity, String uom,
                                           String grade, BigDecimal rejectedQuantity,
                                           boolean phiHold, UUID correctsId, boolean voided, UUID userId) {
        return onHarvestReport(farmId, reportId, zoneId, harvestDate, quantity, uom,
                grade, rejectedQuantity, phiHold, correctsId, voided, userId, null);
    }

    /** Creates or resolves the lot for a general harvest report, inside the caller's transaction. */
    @Transactional
    public HarvestWriteDto onHarvestReport(UUID farmId, UUID reportId, UUID zoneId,
                                           LocalDate harvestDate, BigDecimal quantity, String uom,
                                           String grade, BigDecimal rejectedQuantity,
                                           boolean phiHold, UUID correctsId, boolean voided, UUID userId,
                                           UUID explicitBatchId) {
        UUID orgId = farmOrgId(farmId);
        UUID oldLotId = null;
        String oldLotCode = null;
        if (correctsId != null) {
            Optional<LotRef> prev = findByOrigin(farmId, ORIGIN_HARVEST, correctsId);
            if (prev.isPresent()) {
                oldLotId = prev.get().id();
                oldLotCode = prev.get().code();
                voidLot(farmId, oldLotId, userId);
            }
            if (voided) {
                return new HarvestWriteDto(reportId, oldLotId, oldLotCode, oldLotId == null ? null : "voided");
            }
        }

        UUID blockId = jdbc.queryForObject("select block_id from zones where id = ?", UUID.class, zoneId);
        BatchInfo batch = explicitBatchId != null
                ? batchInfoById(farmId, explicitBatchId)
                : activeBatchInfo(zoneId, harvestDate);
        String productCode = batch == null ? null : batch.cropCode();
        BigDecimal weightKg = massInKg(quantity, uom);
        BigDecimal rej = rejectedQuantity == null ? BigDecimal.ZERO : rejectedQuantity;
        String code = lotCode("HARV", harvestDate, reportId);
        String status = phiHold ? "quarantined" : "active";
        String reason = phiHold ? "PHI_HOLD" : null;

        UUID lotId = insertLotIdempotent(orgId, farmId, code, "crop_harvest", ORIGIN_HARVEST, reportId,
                productCode, quantity, uom, rej, weightKg, blankToNull(grade),
                status, reason, harvestDate, blockId, zoneId, batch == null ? null : batch.id(), null, oldLotId, userId);

        if (oldLotId != null && !oldLotId.equals(lotId)) {
            insertEdgeIfAbsent(orgId, farmId, oldLotId, lotId, "correction", ORIGIN_HARVEST, reportId, quantity, uom);
        }
        LotRef saved = findByOrigin(farmId, ORIGIN_HARVEST, reportId).orElseThrow();
        return new HarvestWriteDto(reportId, saved.id(), saved.code(), saved.status());
    }

    /** Creates or resolves the lot for a livestock output event, inside the caller's transaction. */
    @Transactional
    public HarvestWriteDto onLivestockOutput(UUID farmId, UUID eventId, UUID groupId,
                                             String product, BigDecimal quantity, Integer head,
                                             String uom, Timestamp observedAt, UUID userId) {
        UUID orgId = farmOrgId(farmId);
        ZoneId tz = farmZone(farmId);
        LocalDate day = LocalDate.ofInstant(observedAt.toInstant(), tz);
        String normalizedUom = normalizeLivestockUom(product, uom);
        BigDecimal qty = quantity != null ? quantity : (head == null ? BigDecimal.ZERO : BigDecimal.valueOf(head));
        BigDecimal weightKg = massInKg(qty, normalizedUom);
        String prefix = switch (product) {
            case "milk" -> "MILK";
            case "egg" -> "EGG";
            case "wool" -> "WOOL";
            case "honey" -> "HONEY";
            case "beeswax" -> "BEESWAX";
            default -> "LVS";
        };
        String holdReason = livestockHoldReason(groupId, observedAt);
        String status = holdReason == null ? "active" : "quarantined";
        String code = lotCode(prefix, day, eventId);

        insertLotIdempotent(orgId, farmId, code, "livestock_output", ORIGIN_LIVESTOCK, eventId,
                product, qty, normalizedUom, BigDecimal.ZERO, weightKg, null,
                status, holdReason, day, null, null, null, groupId, null, userId);

        LotRef saved = findByOrigin(farmId, ORIGIN_LIVESTOCK, eventId).orElseThrow();
        return new HarvestWriteDto(eventId, saved.id(), saved.code(), saved.status());
    }

    /** Creates or resolves the lot for an aquaculture harvest event, inside the caller's transaction. */
    @Transactional
    public HarvestWriteDto onAquacultureOutput(UUID farmId, UUID eventId, UUID cohortId,
                                               BigDecimal weightKg, Long count, OffsetDateTime harvestedAt,
                                               UUID correctsEventId, UUID userId) {
        UUID orgId = farmOrgId(farmId);
        UUID oldLotId = null;
        if (correctsEventId != null) {
            Optional<LotRef> prev = findByOrigin(farmId, ORIGIN_AQUACULTURE, correctsEventId);
            if (prev.isPresent()) {
                oldLotId = prev.get().id();
                voidLot(farmId, oldLotId, userId);
            }
        }

        Map<String, Object> cohort = jdbc.queryForMap(
                "select p.code as profile_code, c.origin_lot_id from aqua_cohorts c"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where c.id = ? and c.farm_id = ?",
                cohortId, farmId);
        String profileCode = (String) cohort.get("profile_code");
        UUID originLotId = (UUID) cohort.get("origin_lot_id");

        LocalDate day = LocalDate.ofInstant(harvestedAt.toInstant(), farmZone(farmId));
        boolean byWeight = weightKg != null;
        BigDecimal qty = byWeight ? weightKg : BigDecimal.valueOf(count);
        String uom = byWeight ? "kg" : "head";
        // Count-only harvests keep weight_kg NULL (never 0).
        BigDecimal lotWeightKg = byWeight ? weightKg : null;
        String code = lotCode("AQU", day, eventId);

        UUID lotId = insertLotIdempotent(orgId, farmId, code, "aquaculture_output", ORIGIN_AQUACULTURE, eventId,
                profileCode, qty, uom, BigDecimal.ZERO, lotWeightKg, null,
                "active", null, day, null, null, null, null, oldLotId, userId);

        if (oldLotId != null && !oldLotId.equals(lotId)) {
            insertEdgeIfAbsent(orgId, farmId, oldLotId, lotId, "correction", ORIGIN_AQUACULTURE, eventId, qty, uom);
        }
        if (originLotId != null && !originLotId.equals(lotId)) {
            insertEdgeIfAbsent(orgId, farmId, originLotId, lotId, "harvest_origin",
                    ORIGIN_AQUACULTURE, eventId, qty, uom);
        }

        LotRef saved = findByOrigin(farmId, ORIGIN_AQUACULTURE, eventId).orElseThrow();
        return new HarvestWriteDto(eventId, saved.id(), saved.code(), saved.status());
    }

    /**
     * Retroactive aquaculture treatment puts already-recorded active harvest lots of that cohort
     * whose harvest day falls inside [treatedDay, treatedDay + withdrawalDays) under quarantine.
     */
    @Transactional
    public void quarantineLotsForRetroactiveAquaTreatment(UUID farmId, UUID cohortId,
                                                          LocalDate treatedDay, int withdrawalDays) {
        if (withdrawalDays <= 0) return;
        LocalDate endExclusive = treatedDay.plusDays(withdrawalDays);
        jdbc.update(
                "update trace_lots l set status = 'quarantined', quarantine_reason = 'RETRO_WITHDRAWAL_HOLD'"
                        + " where l.farm_id = ? and l.origin_domain = ? and l.status = 'active'"
                        + " and l.harvested_on >= ? and l.harvested_on < ?"
                        + " and exists (select 1 from aqua_cohort_events e"
                        + "   where e.id = l.origin_entity_id and e.cohort_id = ?"
                        + "   and e.event_type in ('cutting_harvest', 'full_harvest')"
                        + "   and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id))",
                farmId, ORIGIN_AQUACULTURE, Date.valueOf(treatedDay), Date.valueOf(endExclusive), cohortId);
    }

    /** Returns the existing lot metadata for an idempotent resend of a harvest write. */
    public HarvestWriteDto existingForOrigin(UUID farmId, String originDomain, UUID sourceId) {
        return findByOrigin(farmId, originDomain, sourceId)
                .map(l -> new HarvestWriteDto(sourceId, l.id(), l.code(), l.status()))
                .orElseGet(() -> new HarvestWriteDto(sourceId, null, null, null));
    }

    /** Retroactive crop treatment puts already-recorded active harvest lots in that zone under quarantine. */
    @Transactional
    public void quarantineLotsForRetroactiveTreatment(UUID farmId, UUID zoneId, LocalDate applied, LocalDate until) {
        quarantineLotsForRetroactiveTreatment(farmId, zoneId, applied, until, null, null);
    }

    /**
     * Retroactive crop treatment quarantine with full forward lineage & warehouse stock hold propagation.
     * Quarantines matching harvest {@code trace_lots} and all active downstream child {@code trace_lots},
     * then appends idempotent {@code RETRO_PHI_HOLD} events to any linked {@code inv_lots}.
     */
    @Transactional
    public void quarantineLotsForRetroactiveTreatment(UUID farmId, UUID zoneId, LocalDate applied, LocalDate until,
                                                      UUID treatmentId, UUID actorId) {
        // 1. Collect matching harvest lots (active OR already held for RETRO_PHI_HOLD for retry safety)
        List<UUID> rootLotIds = jdbc.queryForList(
                "select id from trace_lots"
                        + " where farm_id = ? and source_zone_id = ?"
                        + " and origin_domain in ('harvest_report', 'palm_harvest')"
                        + " and harvested_on between ? and ?"
                        + " and status in ('active', 'quarantined')",
                UUID.class, farmId, zoneId, Date.valueOf(applied), Date.valueOf(until));
        if (rootLotIds.isEmpty()) {
            return;
        }

        // 2. Quarantine active root harvest lots
        jdbc.update(
                "update trace_lots set status = 'quarantined', quarantine_reason = 'RETRO_PHI_HOLD'"
                        + " where farm_id = ? and source_zone_id = ?"
                        + " and origin_domain in ('harvest_report', 'palm_harvest')"
                        + " and status = 'active' and harvested_on between ? and ?",
                farmId, zoneId, Date.valueOf(applied), Date.valueOf(until));

        // 3. Walk trace_lot_edges forward (cycle-safe UNION) to collect root + all descendant trace_lots
        List<UUID> allLotIds = jdbc.queryForList(
                "with recursive roots as ("
                        + " select id from trace_lots"
                        + " where farm_id = ? and source_zone_id = ?"
                        + " and origin_domain in ('harvest_report', 'palm_harvest')"
                        + " and harvested_on between ? and ?"
                        + " and status = 'quarantined' and quarantine_reason = 'RETRO_PHI_HOLD'"
                        + "), descendants(id) as ("
                        + " select id from roots"
                        + " union"
                        + " select e.child_lot_id from trace_lot_edges e join descendants d on d.id = e.parent_lot_id"
                        + " where e.farm_id = ? and e.child_lot_id is not null and e.relation_type <> 'correction'"
                        + ") select distinct id from descendants",
                UUID.class, farmId, zoneId, Date.valueOf(applied), Date.valueOf(until), farmId);

        if (allLotIds.isEmpty()) {
            return;
        }

        // 4. Quarantine any still-active child trace_lots
        String inPlaceholders = String.join(",", java.util.Collections.nCopies(allLotIds.size(), "?"));
        List<Object> updateArgs = new ArrayList<>();
        updateArgs.add(farmId);
        updateArgs.addAll(allLotIds);
        jdbc.update(
                "update trace_lots set status = 'quarantined', quarantine_reason = 'RETRO_PHI_HOLD'"
                        + " where farm_id = ? and status = 'active' and id in (" + inPlaceholders + ")",
                updateArgs.toArray());

        // 5. Propagate RETRO_PHI_HOLD to all linked inventory lots via inv_lot_trace_links (idempotent)
        List<Object> linkArgs = new ArrayList<>();
        linkArgs.add(farmId);
        linkArgs.addAll(allLotIds);
        List<UUID> linkedInvLotIds = jdbc.queryForList(
                "select distinct inv_lot_id from inv_lot_trace_links"
                        + " where farm_id = ? and trace_lot_id in (" + inPlaceholders + ")",
                UUID.class, linkArgs.toArray());
        if (linkedInvLotIds.isEmpty()) {
            return;
        }
        UUID recordedBy = actorId != null ? actorId : UUID.fromString("00000000-0000-0000-0000-000000000000");
        String reason = treatmentId != null
                ? "Retroactive PHI hold from crop treatment " + treatmentId
                : "Retroactive PHI hold from crop treatment (" + applied + " to " + until + ")";
        for (UUID invLotId : linkedInvLotIds) {
            if (treatmentId != null) {
                Integer existing = jdbc.queryForObject(
                        "select count(*) from inv_lot_hold_events"
                                + " where lot_id = ? and reference_id = ? and reason_code = 'RETRO_PHI_HOLD' and action = 'hold'",
                        Integer.class, invLotId, treatmentId);
                if (existing != null && existing > 0) {
                    continue;
                }
            }
            jdbc.update(
                    "insert into inv_lot_hold_events"
                            + " (farm_id, lot_id, action, reason, reason_code, reference_type, reference_id, recorded_by)"
                            + " values (?, ?, 'hold', ?, 'RETRO_PHI_HOLD', 'crop_treatment', ?, ?)",
                    farmId, invLotId, reason, treatmentId, recordedBy);
        }
    }

    /** Ensures no active downstream edge, internal transfer, or fertilizer BOM line depends on this lot. */
    public void checkNotInUse(UUID farmId, UUID lotId) {
        Boolean usedEdge = jdbc.queryForObject(
                "select exists (select 1 from trace_lot_edges e"
                        + " join trace_lots c on c.id = e.child_lot_id"
                        + " where e.farm_id = ? and e.parent_lot_id = ?"
                        + " and e.relation_type <> 'correction' and c.status <> 'voided')",
                Boolean.class, farmId, lotId);
        Boolean usedTransfer = jdbc.queryForObject(
                "select exists (select 1 from internal_transfers where farm_id = ? and trace_lot_id = ?)",
                Boolean.class, farmId, lotId);
        Boolean usedFert = jdbc.queryForObject(
                "select exists (select 1 from fertilizer_bom_lines where farm_id = ? and source_trace_lot_id = ?)",
                Boolean.class, farmId, lotId);
        Boolean usedDispatch = jdbc.queryForObject(
                "select exists (select 1 from com_lot_dispatches where farm_id = ? and trace_lot_id = ?)",
                Boolean.class, farmId, lotId);
        Boolean usedProcessing = jdbc.queryForObject(
                "select exists (select 1 from pp_processing_inputs where farm_id = ? and input_lot_id = ?)",
                Boolean.class, farmId, lotId);
        if (Boolean.TRUE.equals(usedEdge) || Boolean.TRUE.equals(usedTransfer) || Boolean.TRUE.equals(usedFert)
                || Boolean.TRUE.equals(usedDispatch) || Boolean.TRUE.equals(usedProcessing)) {
            throw new LotInUseException(lotId);
        }
    }

    public List<ProductionLotDto> list(UUID farmId, String status, String lotKind, String originDomain,
                                       LocalDate from, LocalDate to, int limit, int offset) {
        StringBuilder sql = new StringBuilder(LOT_SELECT).append(" where l.farm_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (status != null && !status.isBlank()) {
            sql.append(" and l.status = ?");
            args.add(status.trim());
        }
        if (lotKind != null && !lotKind.isBlank()) {
            sql.append(" and l.lot_kind = ?");
            args.add(lotKind.trim());
        }
        if (originDomain != null && !originDomain.isBlank()) {
            sql.append(" and l.origin_domain = ?");
            args.add(originDomain.trim());
        }
        if (from != null) {
            sql.append(" and coalesce(l.harvested_on, l.created_at::date) >= ?");
            args.add(Date.valueOf(from));
        }
        if (to != null) {
            sql.append(" and coalesce(l.harvested_on, l.created_at::date) <= ?");
            args.add(Date.valueOf(to));
        }
        int boundedLimit = Math.max(1, Math.min(limit, 200));
        int boundedOffset = Math.max(0, offset);
        sql.append(" order by coalesce(l.harvested_on, l.created_at::date) desc, l.created_at desc, l.id desc")
                .append(" limit ? offset ?");
        args.add(boundedLimit);
        args.add(boundedOffset);
        return jdbc.query(sql.toString(), this::mapLot, args.toArray());
    }

    public LotDetailDto detail(UUID farmId, UUID lotId) {
        List<ProductionLotDto> found = jdbc.query(LOT_SELECT + " where l.farm_id = ? and l.id = ?",
                this::mapLot, farmId, lotId);
        if (found.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        List<LotEdgeDto> upstream = jdbc.query(
                EDGE_SELECT + " where e.farm_id = ? and e.child_lot_id = ? order by e.created_at, e.id",
                this::mapEdge, farmId, lotId);
        List<LotEdgeDto> downstream = jdbc.query(
                EDGE_SELECT + " where e.farm_id = ? and e.parent_lot_id = ? order by e.created_at, e.id",
                this::mapEdge, farmId, lotId);
        return new LotDetailDto(found.get(0), upstream, downstream);
    }

    /** Returns origin_domain of a lot in {@code farmId}, or 403 if missing/foreign. */
    public String originDomainOf(UUID farmId, UUID lotId) {
        List<String> rows = jdbc.queryForList(
                "select origin_domain from trace_lots where farm_id = ? and id = ?",
                String.class, farmId, lotId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return rows.get(0);
    }

    @Transactional
    public ProductionLotDto release(UUID farmId, UUID lotId, String reason, UUID userId) {
        List<String> statuses = jdbc.queryForList(
                "select status from trace_lots where farm_id = ? and id = ? for update",
                String.class, farmId, lotId);
        if (statuses.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        if (!"quarantined".equals(statuses.get(0))) {
            throw new ConflictException("only quarantined lots can be released");
        }
        jdbc.update(
                "update trace_lots set status = 'active', quarantine_released_at = ?,"
                        + " quarantine_released_by = ?, quarantine_release_reason = ?"
                        + " where farm_id = ? and id = ?",
                Timestamp.from(clock.instant()), userId, reason.trim(), farmId, lotId);
        return detail(farmId, lotId).lot();
    }

    @Transactional
    public LotBackfillResultDto backfill(UUID farmId, LocalDate from, LocalDate to, UUID userId) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("to date must not be before from date");
        }
        if (ChronoUnit.DAYS.between(from, to) > 366) {
            throw new IllegalArgumentException("backfill range must be at most 366 days");
        }
        ZoneId tz = farmZone(farmId);
        int created = 0;
        int skipped = 0;
        int quarantined = 0;

        // 1. Oil palm entries
        List<Map<String, Object>> palms = jdbc.queryForList(
                "select e.id, e.block_id, e.zone_id, e.harvest_date, e.bunch_count, e.total_weight_kg,"
                        + " e.grade, e.rejected_quantity"
                        + " from current_palm_harvest_entries c"
                        + " join palm_harvest_entries e on e.id = c.id"
                        + " where e.farm_id = ? and e.harvest_date between ? and ? order by e.harvest_date, e.id",
                farmId, Date.valueOf(from), Date.valueOf(to));
        for (Map<String, Object> r : palms) {
            UUID id = (UUID) r.get("id");
            if (findByOrigin(farmId, ORIGIN_PALM, id).isPresent()) {
                skipped++;
                continue;
            }
            HarvestWriteDto dto = onPalmHarvest(
                    farmId, id, (UUID) r.get("block_id"), (UUID) r.get("zone_id"),
                    toLocalDate(r.get("harvest_date")), ((Number) r.get("bunch_count")).intValue(),
                    (BigDecimal) r.get("total_weight_kg"), (String) r.get("grade"),
                    (BigDecimal) r.get("rejected_quantity"), null, false, userId);
            created++;
            if ("quarantined".equals(dto.lotStatus())) quarantined++;
        }

        // 2. General harvest reports
        Timestamp startTs = Timestamp.from(from.atStartOfDay(tz).toInstant());
        Timestamp endTs = Timestamp.from(to.plusDays(1).atStartOfDay(tz).toInstant());
        List<Map<String, Object>> harvests = jdbc.queryForList(
                "select r.id, r.zone_id, r.batch_id, r.quantity, r.uom, r.grade, r.rejected_quantity, r.observed_at"
                        + " from current_harvest_reports c"
                        + " join harvest_reports r on r.id = c.id"
                        + " where r.farm_id = ? and r.observed_at >= ? and r.observed_at < ? order by r.observed_at, r.id",
                farmId, startTs, endTs);
        for (Map<String, Object> r : harvests) {
            UUID id = (UUID) r.get("id");
            if (findByOrigin(farmId, ORIGIN_HARVEST, id).isPresent()) {
                skipped++;
                continue;
            }
            UUID zoneId = (UUID) r.get("zone_id");
            LocalDate day = LocalDate.ofInstant(toInstant(r.get("observed_at")), tz);
            boolean phi = hasActivePhiForZone(farmId, zoneId, day);
            HarvestWriteDto dto = onHarvestReport(
                    farmId, id, zoneId, day, (BigDecimal) r.get("quantity"), (String) r.get("uom"),
                    (String) r.get("grade"), (BigDecimal) r.get("rejected_quantity"), phi, null, false, userId,
                    (UUID) r.get("batch_id"));
            created++;
            if ("quarantined".equals(dto.lotStatus())) quarantined++;
        }

        // 3. Livestock outputs
        List<Map<String, Object>> outputs = jdbc.queryForList(
                "select id, group_id, product, quantity, head, uom, observed_at"
                        + " from livestock_events"
                        + " where farm_id = ? and event_type = 'output'"
                        + " and observed_at >= ? and observed_at < ? order by observed_at, id",
                farmId, startTs, endTs);
        for (Map<String, Object> r : outputs) {
            UUID id = (UUID) r.get("id");
            if (findByOrigin(farmId, ORIGIN_LIVESTOCK, id).isPresent()) {
                skipped++;
                continue;
            }
            Timestamp observedAt = Timestamp.from(toInstant(r.get("observed_at")));
            HarvestWriteDto dto = onLivestockOutput(
                    farmId, id, (UUID) r.get("group_id"), (String) r.get("product"),
                    (BigDecimal) r.get("quantity"), (Integer) r.get("head"),
                    (String) r.get("uom"), observedAt, userId);
            created++;
            if ("quarantined".equals(dto.lotStatus())) quarantined++;
        }

        return new LotBackfillResultDto(created, skipped, quarantined);
    }

    private void voidLot(UUID farmId, UUID lotId, UUID userId) {
        checkNotInUse(farmId, lotId);
        jdbc.update(
                "update trace_lots set status = 'voided', voided_at = ?, voided_by = ?"
                        + " where farm_id = ? and id = ? and status <> 'voided'",
                Timestamp.from(clock.instant()), userId, farmId, lotId);
    }

    private UUID insertLotIdempotent(UUID orgId, UUID farmId, String lotCode, String lotKind,
                                     String originDomain, UUID originEntityId, String productCode,
                                     BigDecimal quantity, String uomCode, BigDecimal rejectedQuantity,
                                     BigDecimal weightKg, String grade, String status, String quarantineReason,
                                     LocalDate harvestedOn, UUID sourceBlockId, UUID sourceZoneId,
                                     UUID sourceBatchId, UUID sourceGroupId, UUID correctsLotId, UUID userId) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " origin_entity_id, product_code, quantity, uom_code, rejected_quantity, weight_kg,"
                        + " grade, status, quarantine_reason, harvested_on, source_block_id, source_zone_id,"
                        + " source_batch_id, source_group_id, corrects_lot_id, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
                        + " on conflict (farm_id, origin_domain, origin_entity_id)"
                        + " where origin_entity_id is not null do nothing",
                id, orgId, farmId, lotCode, lotKind, originDomain, originEntityId, productCode,
                quantity, uomCode, rejectedQuantity, weightKg, grade, status, quarantineReason,
                Date.valueOf(harvestedOn), sourceBlockId, sourceZoneId, sourceBatchId, sourceGroupId,
                correctsLotId, userId);
        return findByOrigin(farmId, originDomain, originEntityId).map(LotRef::id).orElse(id);
    }

    private void insertEdgeIfAbsent(UUID orgId, UUID farmId, UUID parentLotId, UUID childLotId,
                                    String relationType, String sourceDomain, UUID sourceEventId,
                                    BigDecimal quantity, String uomCode) {
        Boolean exists = jdbc.queryForObject(
                "select exists (select 1 from trace_lot_edges where farm_id = ? and parent_lot_id = ?"
                        + " and child_lot_id = ? and relation_type = ?)",
                Boolean.class, farmId, parentLotId, childLotId, relationType);
        if (Boolean.TRUE.equals(exists)) return;
        jdbc.update(
                "insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id,"
                        + " relation_type, source_domain, source_event_id, quantity, uom_code)"
                        + " values (?,?,?,?,?,?,?,?,?)",
                orgId, farmId, parentLotId, childLotId, relationType, sourceDomain, sourceEventId, quantity, uomCode);
    }

    private Optional<LotRef> findByOrigin(UUID farmId, String originDomain, UUID originEntityId) {
        return jdbc.query(
                "select id, lot_code, status from trace_lots"
                        + " where farm_id = ? and origin_domain = ? and origin_entity_id = ?",
                (rs, i) -> new LotRef(rs.getObject("id", UUID.class), rs.getString("lot_code"), rs.getString("status")),
                farmId, originDomain, originEntityId).stream().findFirst();
    }

    private boolean hasActivePhiForPalm(UUID farmId, UUID blockId, UUID zoneId, LocalDate day) {
        if (zoneId != null) {
            return hasActivePhiForZone(farmId, zoneId, day);
        }
        Boolean hit = jdbc.queryForObject(
                "select exists (select 1 from crop_treatments t"
                        + " join zones z on z.id = t.zone_id and z.farm_id = t.farm_id"
                        + " where t.farm_id = ? and z.block_id = ?"
                        + " and ? between t.applied_date and t.phi_until_date)",
                Boolean.class, farmId, blockId, Date.valueOf(day));
        return Boolean.TRUE.equals(hit);
    }

    private boolean hasActivePhiForZone(UUID farmId, UUID zoneId, LocalDate day) {
        Boolean hit = jdbc.queryForObject(
                "select exists (select 1 from crop_treatments"
                        + " where farm_id = ? and zone_id = ?"
                        + " and ? between applied_date and phi_until_date)",
                Boolean.class, farmId, zoneId, Date.valueOf(day));
        return Boolean.TRUE.equals(hit);
    }

    private String livestockHoldReason(UUID groupId, Timestamp at) {
        Boolean q = jdbc.queryForObject(
                "select exists (select 1 from quarantine_holds where group_id = ?"
                        + " and starts_at <= ? and (released_at is null or released_at > ?))",
                Boolean.class, groupId, at, at);
        if (Boolean.TRUE.equals(q)) return "QUARANTINE_HOLD";
        Boolean w = jdbc.queryForObject(
                "select exists (select 1 from livestock_events where group_id = ?"
                        + " and withdrawal_days > 0 and observed_at <= ?"
                        + " and observed_at + make_interval(days => withdrawal_days) > ?)",
                Boolean.class, groupId, at, at);
        return Boolean.TRUE.equals(w) ? "WITHDRAWAL_HOLD" : null;
    }

    private UUID activeBatchId(UUID zoneId, LocalDate day) {
        BatchInfo info = activeBatchInfo(zoneId, day);
        return info == null ? null : info.id();
    }

    private BatchInfo batchInfoById(UUID farmId, UUID batchId) {
        return jdbc.query(
                "select b.id, cp.code from batches b"
                        + " join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id"
                        + " join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where b.farm_id = ? and b.id = ?",
                (rs, i) -> new BatchInfo(rs.getObject("id", UUID.class), rs.getString("code")),
                farmId, batchId).stream().findFirst().orElse(null);
    }

    private BatchInfo activeBatchInfo(UUID zoneId, LocalDate day) {
        return jdbc.query(
                "select b.id, cp.code from batches b"
                        + " join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id"
                        + " join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where b.zone_id = ? and b.subarea_key = ''"
                        + " and b.status in ('active', 'closed') and b.start_date <= ?"
                        + " and (b.end_date is null or b.end_date > ?)"
                        + " order by b.start_date desc limit 1",
                (rs, i) -> new BatchInfo(rs.getObject("id", UUID.class), rs.getString("code")),
                zoneId, Date.valueOf(day), Date.valueOf(day)).stream().findFirst().orElse(null);
    }

    private UUID farmOrgId(UUID farmId) {
        return jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, farmId);
    }

    private ZoneId farmZone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    private static String normalizeLivestockUom(String product, String uom) {
        if ("live_animal".equals(product)) return "head";
        if (uom == null || uom.isBlank()) return "unit";
        return "l".equalsIgnoreCase(uom) ? "L" : uom;
    }

    private static BigDecimal massInKg(BigDecimal qty, String uom) {
        if (qty == null || uom == null) return null;
        return switch (uom) {
            case "kg" -> qty;
            case "t" -> qty.multiply(BigDecimal.valueOf(1000));
            default -> null;
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static LocalDate toLocalDate(Object v) {
        if (v instanceof LocalDate ld) return ld;
        if (v instanceof Date d) return d.toLocalDate();
        throw new IllegalStateException("unexpected date type: " + v);
    }

    private static java.time.Instant toInstant(Object v) {
        if (v instanceof Timestamp ts) return ts.toInstant();
        if (v instanceof OffsetDateTime odt) return odt.toInstant();
        throw new IllegalStateException("unexpected timestamp type: " + v);
    }

    private ProductionLotDto mapLot(ResultSet rs, int row) throws SQLException {
        return new ProductionLotDto(
                rs.getObject("id", UUID.class),
                rs.getString("lot_code"),
                rs.getString("lot_kind"),
                rs.getString("origin_domain"),
                rs.getObject("origin_entity_id", UUID.class),
                rs.getString("product_code"),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                rs.getBigDecimal("rejected_quantity"),
                rs.getBigDecimal("weight_kg"),
                rs.getString("grade"),
                rs.getString("status"),
                rs.getString("quarantine_reason"),
                toOffset(rs.getTimestamp("quarantine_released_at")),
                rs.getString("quarantine_release_reason"),
                rs.getObject("harvested_on", LocalDate.class),
                rs.getObject("source_block_id", UUID.class),
                rs.getString("source_block_code"),
                rs.getObject("source_zone_id", UUID.class),
                rs.getString("source_zone_code"),
                rs.getObject("source_batch_id", UUID.class),
                rs.getObject("source_group_id", UUID.class),
                rs.getString("source_group_code"),
                rs.getObject("corrects_lot_id", UUID.class),
                toOffset(rs.getTimestamp("voided_at")),
                toOffset(rs.getTimestamp("created_at")),
                rs.getBoolean("inv_held"));
    }

    private LotEdgeDto mapEdge(ResultSet rs, int row) throws SQLException {
        return new LotEdgeDto(
                rs.getObject("id", UUID.class),
                rs.getObject("parent_lot_id", UUID.class),
                rs.getString("parent_lot_code"),
                rs.getObject("child_lot_id", UUID.class),
                rs.getString("child_lot_code"),
                rs.getString("relation_type"),
                rs.getString("source_domain"),
                rs.getObject("source_event_id", UUID.class),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                toOffset(rs.getTimestamp("created_at")));
    }

    private static OffsetDateTime toOffset(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }

    private record LotRef(UUID id, String code, String status) {}

    private record BatchInfo(UUID id, String cropCode) {}
}
