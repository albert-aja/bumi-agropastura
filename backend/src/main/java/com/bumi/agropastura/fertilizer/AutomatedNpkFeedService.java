package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import com.bumi.agropastura.fertilizer.FertilizerDtos.NpkFeedReconcileDto;
import com.bumi.agropastura.platform.NutrientRecalcService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Automated, append-only, idempotent feeds into {@code block_nutrient_entries}:
 * 1. Fertilizer stock issues from {@code inv_ledger} (reference_type = 'zone') -> {@code purchased_input}.
 * 2. Harvest weights from {@code harvest_reports} / {@code palm_harvest_entries} -> {@code crop_removal}.
 *
 * Strictly preserves zero-vs-missing integrity: unmeasured NPK composition, non-mass units,
 * missing harvest weights, or missing crop removal coefficients are skipped and never coerced to 0.
 * All stored automated rows are converted to elemental N/P/K in kg with {@code pk_unit = 'element'}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutomatedNpkFeedService {

    public static final String SOURCE_MANUAL = "manual";
    public static final String SOURCE_INVENTORY_ISSUE = "inventory_issue";
    public static final String SOURCE_HARVEST_REPORT = "harvest_report";
    public static final String SOURCE_PALM_HARVEST = "palm_harvest";

    private static final String KIND_PURCHASED = "purchased_input";
    private static final String KIND_REMOVAL = "crop_removal";
    private static final String KIND_VOID = "void";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    public enum FeedStatus {
        POSTED,
        ALREADY_LINKED,
        VOIDED,
        SKIPPED_NOT_FERTILIZER,
        SKIPPED_INCOMPLETE_COMPOSITION,
        SKIPPED_NON_MASS_UNIT,
        SKIPPED_MISSING_WEIGHT,
        SKIPPED_MISSING_COEFFICIENT,
        SKIPPED_NO_BLOCK
    }

    public record ElementalNpk(BigDecimal nKg, BigDecimal pKg, BigDecimal kKg) {}

    public record RemovalCoeff(UUID id, String cropCode, BigDecimal nKgPerT, BigDecimal pKgPerT,
                               BigDecimal kKgPerT, String pkUnit, boolean placeholder) {}

    private record ItemComp(String code, String name, String category, String uomCode,
                            BigDecimal nPct, BigDecimal pPct, BigDecimal kPct, String pkUnit) {}

    private final JdbcTemplate jdbc;
    private final NutrientRecalcService recalc;
    private final ObjectMapper json;

    // ---------------------------------------------------------------- pure math helpers

    /**
     * Converts a mass quantity into kilograms. Only {@code kg} and {@code t} are accepted;
     * non-mass units (L, bunch, crate, piece, etc.) return empty so we never guess a density or weight.
     */
    public static Optional<BigDecimal> toKg(BigDecimal quantity, String uomCode) {
        if (quantity == null || quantity.signum() <= 0 || uomCode == null) {
            return Optional.empty();
        }
        String u = uomCode.trim().toLowerCase();
        if ("kg".equals(u)) {
            return Optional.of(quantity);
        }
        if ("t".equals(u) || "ton".equals(u) || "tonne".equals(u)) {
            return Optional.of(quantity.multiply(THOUSAND));
        }
        return Optional.empty();
    }

    /**
     * Computes elemental N/P/K in kg for a fertilizer issue.
     * Returns empty when NPK percentages are all null, or when P/K > 0 without a known {@code pkUnit},
     * or when the unit is not a mass unit.
     */
    public static Optional<ElementalNpk> computeFertilizerNpk(BigDecimal quantity, String uomCode,
                                                              BigDecimal nPct, BigDecimal pPct, BigDecimal kPct,
                                                              String pkUnit) {
        Optional<BigDecimal> qtyKgOpt = toKg(quantity, uomCode);
        if (qtyKgOpt.isEmpty()) {
            return Optional.empty();
        }
        if (nPct == null && pPct == null && kPct == null) {
            return Optional.empty();
        }
        boolean hasPk = (pPct != null && pPct.signum() > 0) || (kPct != null && kPct.signum() > 0);
        if (hasPk && (pkUnit == null || (!"element".equals(pkUnit) && !"elemental".equals(pkUnit) && !"oxide".equals(pkUnit)))) {
            return Optional.empty();
        }
        BigDecimal qtyKg = qtyKgOpt.get();
        BigDecimal nEl = nPct == null ? null
                : scale4(qtyKg.multiply(nPct).divide(HUNDRED, 8, RoundingMode.HALF_UP));
        String basis = pkUnit == null ? "element" : pkUnit;
        BigDecimal pEl = pPct == null ? null
                : scale4(BigDecimal.valueOf(NutrientUnitConverter.elementalP(
                        qtyKg.multiply(pPct).divide(HUNDRED, 8, RoundingMode.HALF_UP).doubleValue(), basis)));
        BigDecimal kEl = kPct == null ? null
                : scale4(BigDecimal.valueOf(NutrientUnitConverter.elementalK(
                        qtyKg.multiply(kPct).divide(HUNDRED, 8, RoundingMode.HALF_UP).doubleValue(), basis)));
        return Optional.of(new ElementalNpk(nEl, pEl, kEl));
    }

    /**
     * Computes elemental N/P/K crop removal in kg from harvested mass and crop removal coefficients (kg/t).
     * Returns empty for missing/non-positive weight, non-mass units, or missing coefficients.
     */
    public static Optional<ElementalNpk> computeRemovalNpk(BigDecimal quantity, String uomCode,
                                                           BigDecimal nKgPerT, BigDecimal pKgPerT,
                                                           BigDecimal kKgPerT, String pkUnit) {
        if (nKgPerT == null || pKgPerT == null || kKgPerT == null) {
            return Optional.empty();
        }
        Optional<BigDecimal> qtyKgOpt = toKg(quantity, uomCode);
        if (qtyKgOpt.isEmpty()) {
            return Optional.empty();
        }
        if (pkUnit == null || (!"element".equals(pkUnit) && !"elemental".equals(pkUnit) && !"oxide".equals(pkUnit))) {
            return Optional.empty();
        }
        BigDecimal tonnes = qtyKgOpt.get().divide(THOUSAND, 8, RoundingMode.HALF_UP);
        BigDecimal nEl = tonnes.multiply(nKgPerT);
        BigDecimal pRaw = tonnes.multiply(pKgPerT);
        BigDecimal kRaw = tonnes.multiply(kKgPerT);
        BigDecimal pEl = BigDecimal.valueOf(NutrientUnitConverter.elementalP(pRaw.doubleValue(), pkUnit));
        BigDecimal kEl = BigDecimal.valueOf(NutrientUnitConverter.elementalK(kRaw.doubleValue(), pkUnit));
        return Optional.of(new ElementalNpk(scale4(nEl), scale4(pEl), scale4(kEl)));
    }

    private static BigDecimal scale4(BigDecimal v) {
        return v.setScale(4, RoundingMode.HALF_UP);
    }

    // ---------------------------------------------------------------- stock issue feed

    @Transactional
    public FeedStatus feedFromInventoryIssue(UUID farmId, UUID ledgerId, UUID itemId, UUID zoneId,
                                             BigDecimal positiveQty, LocalDate movementDate, UUID user) {
        if (ledgerId == null || itemId == null || zoneId == null || positiveQty == null || positiveQty.signum() <= 0) {
            return FeedStatus.SKIPPED_INCOMPLETE_COMPOSITION;
        }
        if (alreadyLinked(farmId, SOURCE_INVENTORY_ISSUE, ledgerId, 1)) {
            return FeedStatus.ALREADY_LINKED;
        }
        List<ItemComp> items = jdbc.query(
                "select code, name, category, uom_code, n_pct, p_pct, k_pct, pk_unit from inv_items where id = ?",
                (rs, i) -> new ItemComp(
                        rs.getString("code"), rs.getString("name"), rs.getString("category"),
                        rs.getString("uom_code"), rs.getBigDecimal("n_pct"), rs.getBigDecimal("p_pct"),
                        rs.getBigDecimal("k_pct"), rs.getString("pk_unit")),
                itemId);
        if (items.isEmpty() || !"fertilizer".equals(items.get(0).category())) {
            return FeedStatus.SKIPPED_NOT_FERTILIZER;
        }
        ItemComp item = items.get(0);
        if (toKg(positiveQty, item.uomCode()).isEmpty()) {
            return FeedStatus.SKIPPED_NON_MASS_UNIT;
        }
        Optional<ElementalNpk> npkOpt = computeFertilizerNpk(
                positiveQty, item.uomCode(), item.nPct(), item.pPct(), item.kPct(), item.pkUnit());
        if (npkOpt.isEmpty()) {
            log.debug("Skipping automated NPK feed for inv_ledger {}: incomplete NPK composition on item {}", ledgerId, item.code());
            return FeedStatus.SKIPPED_INCOMPLETE_COMPOSITION;
        }
        UUID blockId = zoneBlock(farmId, zoneId);
        if (blockId == null) {
            return FeedStatus.SKIPPED_NO_BLOCK;
        }
        ElementalNpk npk = npkOpt.get();
        if (npk.nKg() == null || npk.pKg() == null || npk.kKg() == null) {
            log.debug("Skipping automated NPK feed for inv_ledger {}: unmeasured nutrient percentage on item {}", ledgerId, item.code());
            return FeedStatus.SKIPPED_INCOMPLETE_COMPOSITION;
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("itemId", itemId.toString());
        meta.put("itemCode", item.code());
        meta.put("quantity", positiveQty);
        meta.put("uomCode", item.uomCode());
        meta.put("sourcePkUnit", item.pkUnit());
        String note = "Auto · Stock: " + item.name() + " (" + positiveQty.stripTrailingZeros().toPlainString() + " " + item.uomCode() + ")";

        int inserted = insertAutomatedEntry(farmId, blockId, zoneId, KIND_PURCHASED, movementDate,
                npk, note, user, SOURCE_INVENTORY_ISSUE, ledgerId, 1, false, meta);
        if (inserted > 0) {
            recalc.lateInput(farmId, zoneId, movementDate);
            return FeedStatus.POSTED;
        }
        return FeedStatus.ALREADY_LINKED;
    }

    // ---------------------------------------------------------------- harvest report feed

    @Transactional
    public FeedStatus feedFromHarvestReport(UUID farmId, UUID reportId, UUID zoneId,
                                            BigDecimal quantity, String uom, LocalDate harvestDate,
                                            UUID correctsId, boolean voided, UUID user) {
        if (correctsId != null) {
            voidAutomatedSource(farmId, SOURCE_HARVEST_REPORT, correctsId, user);
        }
        if (voided) {
            return FeedStatus.VOIDED;
        }
        int revNo = nextRevisionNo(farmId, SOURCE_HARVEST_REPORT, correctsId);
        if (alreadyLinked(farmId, SOURCE_HARVEST_REPORT, reportId, revNo)) {
            return FeedStatus.ALREADY_LINKED;
        }
        if (quantity == null || quantity.signum() <= 0) {
            return FeedStatus.SKIPPED_MISSING_WEIGHT;
        }
        if (toKg(quantity, uom).isEmpty()) {
            return FeedStatus.SKIPPED_NON_MASS_UNIT;
        }
        UUID blockId = zoneBlock(farmId, zoneId);
        if (blockId == null) {
            return FeedStatus.SKIPPED_NO_BLOCK;
        }
        UUID orgId = farmOrgId(farmId);
        String cropCode = activeCropCodeForZone(zoneId, harvestDate);
        if (cropCode == null) {
            return FeedStatus.SKIPPED_MISSING_COEFFICIENT;
        }
        Optional<RemovalCoeff> coeffOpt = lookupRemovalCoeff(orgId, cropCode, harvestDate);
        if (coeffOpt.isEmpty()) {
            log.debug("Skipping automated crop removal for harvest_report {}: missing coefficient for crop {}", reportId, cropCode);
            return FeedStatus.SKIPPED_MISSING_COEFFICIENT;
        }
        RemovalCoeff coeff = coeffOpt.get();
        Optional<ElementalNpk> npkOpt = computeRemovalNpk(
                quantity, uom, coeff.nKgPerT(), coeff.pKgPerT(), coeff.kKgPerT(), coeff.pkUnit());
        if (npkOpt.isEmpty()) {
            return FeedStatus.SKIPPED_MISSING_COEFFICIENT;
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("cropCode", cropCode);
        meta.put("coeffId", coeff.id().toString());
        meta.put("quantity", quantity);
        meta.put("uom", uom);
        meta.put("isPlaceholder", coeff.placeholder());
        if (correctsId != null) meta.put("correctsId", correctsId.toString());
        String note = "Auto · Harvest: " + cropCode + " (" + quantity.stripTrailingZeros().toPlainString() + " " + uom + ")"
                + (coeff.placeholder() ? " [PLACEHOLDER]" : "");

        int inserted = insertAutomatedEntry(farmId, blockId, zoneId, KIND_REMOVAL, harvestDate,
                npkOpt.get(), note, user, SOURCE_HARVEST_REPORT, reportId, revNo, coeff.placeholder(), meta);
        if (inserted > 0) {
            recalc.lateInput(farmId, zoneId, harvestDate);
            return FeedStatus.POSTED;
        }
        return FeedStatus.ALREADY_LINKED;
    }

    // ---------------------------------------------------------------- palm harvest feed

    @Transactional
    public FeedStatus feedFromPalmHarvest(UUID farmId, UUID entryId, UUID blockId, UUID zoneId,
                                          BigDecimal totalWeightKg, LocalDate harvestDate,
                                          UUID correctsId, boolean voided, UUID user) {
        if (correctsId != null) {
            voidAutomatedSource(farmId, SOURCE_PALM_HARVEST, correctsId, user);
        }
        if (voided) {
            return FeedStatus.VOIDED;
        }
        int revNo = nextRevisionNo(farmId, SOURCE_PALM_HARVEST, correctsId);
        if (alreadyLinked(farmId, SOURCE_PALM_HARVEST, entryId, revNo)) {
            return FeedStatus.ALREADY_LINKED;
        }
        if (totalWeightKg == null || totalWeightKg.signum() <= 0) {
            return FeedStatus.SKIPPED_MISSING_WEIGHT;
        }
        UUID orgId = farmOrgId(farmId);
        Optional<RemovalCoeff> coeffOpt = lookupRemovalCoeff(orgId, "OIL_PALM", harvestDate);
        if (coeffOpt.isEmpty()) {
            return FeedStatus.SKIPPED_MISSING_COEFFICIENT;
        }
        RemovalCoeff coeff = coeffOpt.get();
        Optional<ElementalNpk> npkOpt = computeRemovalNpk(
                totalWeightKg, "kg", coeff.nKgPerT(), coeff.pKgPerT(), coeff.kKgPerT(), coeff.pkUnit());
        if (npkOpt.isEmpty()) {
            return FeedStatus.SKIPPED_MISSING_COEFFICIENT;
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("cropCode", "OIL_PALM");
        meta.put("coeffId", coeff.id().toString());
        meta.put("totalWeightKg", totalWeightKg);
        meta.put("isPlaceholder", coeff.placeholder());
        if (correctsId != null) meta.put("correctsId", correctsId.toString());
        String note = "Auto · Harvest: OIL_PALM (" + totalWeightKg.stripTrailingZeros().toPlainString() + " kg)"
                + (coeff.placeholder() ? " [PLACEHOLDER]" : "");

        int inserted = insertAutomatedEntry(farmId, blockId, zoneId, KIND_REMOVAL, harvestDate,
                npkOpt.get(), note, user, SOURCE_PALM_HARVEST, entryId, revNo, coeff.placeholder(), meta);
        if (inserted > 0) {
            if (zoneId != null) {
                recalc.lateInput(farmId, zoneId, harvestDate);
            } else {
                recalc.lateBlockInput(farmId, blockId, harvestDate);
            }
            return FeedStatus.POSTED;
        }
        return FeedStatus.ALREADY_LINKED;
    }

    // ---------------------------------------------------------------- backfill / reconcile

    @Transactional
    public NpkFeedReconcileDto reconcile(UUID farmId, UUID user) {
        int postedStock = 0;
        int postedHarvest = 0;
        int skippedIncomplete = 0;
        int skippedMissingCoeff = 0;
        int skippedNonMass = 0;
        int skippedNoBlock = 0;
        int alreadyLinked = 0;

        // 1. Historical fertilizer stock issues to zones
        List<Map<String, Object>> stockRows = jdbc.queryForList("""
                select l.id, l.item_id, l.reference_id as zone_id, abs(l.quantity) as qty,
                       (l.created_at at time zone f.timezone)::date as move_date
                  from inv_ledger l
                  join inv_items i on i.id = l.item_id
                  join farms f on f.id = l.farm_id
                 where l.farm_id = ?
                   and l.movement_type = 'issue'
                   and l.reference_type = 'zone'
                   and l.reference_id is not null
                   and i.category = 'fertilizer'
                 order by l.created_at, l.id""", farmId);
        for (Map<String, Object> r : stockRows) {
            FeedStatus s = feedFromInventoryIssue(
                    farmId, (UUID) r.get("id"), (UUID) r.get("item_id"), (UUID) r.get("zone_id"),
                    (BigDecimal) r.get("qty"), ((java.sql.Date) r.get("move_date")).toLocalDate(), user);
            switch (s) {
                case POSTED -> postedStock++;
                case ALREADY_LINKED -> alreadyLinked++;
                case SKIPPED_INCOMPLETE_COMPOSITION -> skippedIncomplete++;
                case SKIPPED_NON_MASS_UNIT -> skippedNonMass++;
                case SKIPPED_NO_BLOCK -> skippedNoBlock++;
                default -> {}
            }
        }

        // 2. Current harvest reports
        List<Map<String, Object>> reportRows = jdbc.queryForList("""
                select hr.id, hr.zone_id, hr.quantity, hr.uom,
                       (hr.observed_at at time zone f.timezone)::date as harvest_date
                  from current_harvest_reports hr
                  join farms f on f.id = hr.farm_id
                 where hr.farm_id = ?
                 order by hr.observed_at, hr.id""", farmId);
        for (Map<String, Object> r : reportRows) {
            FeedStatus s = feedFromHarvestReport(
                    farmId, (UUID) r.get("id"), (UUID) r.get("zone_id"),
                    (BigDecimal) r.get("quantity"), (String) r.get("uom"),
                    ((java.sql.Date) r.get("harvest_date")).toLocalDate(), null, false, user);
            switch (s) {
                case POSTED -> postedHarvest++;
                case ALREADY_LINKED -> alreadyLinked++;
                case SKIPPED_MISSING_COEFFICIENT -> skippedMissingCoeff++;
                case SKIPPED_NON_MASS_UNIT -> skippedNonMass++;
                case SKIPPED_NO_BLOCK -> skippedNoBlock++;
                default -> {}
            }
        }

        // 3. Current palm harvest entries
        List<Map<String, Object>> palmRows = jdbc.queryForList("""
                select id, block_id, zone_id, total_weight_kg, harvest_date
                  from current_palm_harvest_entries
                 where farm_id = ?
                 order by harvest_date, id""", farmId);
        for (Map<String, Object> r : palmRows) {
            FeedStatus s = feedFromPalmHarvest(
                    farmId, (UUID) r.get("id"), (UUID) r.get("block_id"), (UUID) r.get("zone_id"),
                    (BigDecimal) r.get("total_weight_kg"),
                    ((java.sql.Date) r.get("harvest_date")).toLocalDate(), null, false, user);
            switch (s) {
                case POSTED -> postedHarvest++;
                case ALREADY_LINKED -> alreadyLinked++;
                case SKIPPED_MISSING_COEFFICIENT -> skippedMissingCoeff++;
                case SKIPPED_MISSING_WEIGHT -> skippedIncomplete++;
                default -> {}
            }
        }

        return new NpkFeedReconcileDto(postedStock, postedHarvest, skippedIncomplete,
                skippedMissingCoeff, skippedNonMass, skippedNoBlock, alreadyLinked);
    }

    // ---------------------------------------------------------------- internals

    private void voidAutomatedSource(UUID farmId, String sourceType, UUID priorSourceId, UUID user) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select e.id, e.block_id, e.zone_id, e.entry_date
                  from block_nutrient_entries e
                 where e.farm_id = ?
                   and e.source_type = ?
                   and e.source_id = ?
                   and e.kind <> 'void'
                   and not exists (select 1 from block_nutrient_entries v where v.voids_entry_id = e.id)""",
                farmId, sourceType, priorSourceId);
        for (Map<String, Object> r : rows) {
            UUID priorId = (UUID) r.get("id");
            UUID blockId = (UUID) r.get("block_id");
            UUID zoneId = (UUID) r.get("zone_id");
            LocalDate date = ((java.sql.Date) r.get("entry_date")).toLocalDate();
            jdbc.update("""
                    insert into block_nutrient_entries (
                        id, farm_id, block_id, zone_id, kind, entry_date,
                        n_kg, p_kg, k_kg, voids_entry_id, note, recorded_by, source_type, source_id
                    ) values (?,?,?,?, 'void', ?, 0, 0, 0, ?, ?, ?, ?, ?)
                    on conflict (voids_entry_id) where voids_entry_id is not null do nothing""",
                    UUID.randomUUID(), farmId, blockId, zoneId, date,
                    priorId, "Auto · Voided superseded " + sourceType, user, sourceType, priorSourceId);
            if (zoneId != null) {
                recalc.lateInput(farmId, zoneId, date);
            } else {
                recalc.lateBlockInput(farmId, blockId, date);
            }
        }
    }

    private int insertAutomatedEntry(UUID farmId, UUID blockId, UUID zoneId, String kind, LocalDate entryDate,
                                     ElementalNpk npk, String note, UUID user,
                                     String sourceType, UUID sourceId, int revNo, boolean isPlaceholder,
                                     Map<String, Object> meta) {
        String metaJson;
        try {
            metaJson = json.writeValueAsString(meta);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("metadata is not serializable", e);
        }
        return jdbc.update("""
                insert into block_nutrient_entries (
                    id, farm_id, block_id, zone_id, kind, entry_date,
                    n_kg, p_kg, k_kg, pk_unit, note, recorded_by,
                    source_type, source_id, source_revision_no, is_placeholder, metadata
                ) values (?,?,?,?,?,?,?,?,?,'element',?,?,?,?,?,?,?::jsonb)
                on conflict (farm_id, source_type, source_id, coalesce(source_revision_no, 1))
                    where source_type is not null and source_type <> 'manual' and kind <> 'void'
                    do nothing""",
                UUID.randomUUID(), farmId, blockId, zoneId, kind, entryDate,
                npk.nKg(), npk.pKg(), npk.kKg(), note, user,
                sourceType, sourceId, revNo, isPlaceholder, metaJson);
    }

    private boolean alreadyLinked(UUID farmId, String sourceType, UUID sourceId, int revNo) {
        Integer count = jdbc.queryForObject("""
                select count(*) from block_nutrient_entries
                 where farm_id = ? and source_type = ? and source_id = ?
                   and coalesce(source_revision_no, 1) = ? and kind <> 'void'""",
                Integer.class, farmId, sourceType, sourceId, revNo);
        return count != null && count > 0;
    }

    private int nextRevisionNo(UUID farmId, String sourceType, UUID correctsId) {
        if (correctsId == null) return 1;
        Integer max = jdbc.queryForObject("""
                select coalesce(max(source_revision_no), 1) from block_nutrient_entries
                 where farm_id = ? and source_type = ? and source_id = ? and kind <> 'void'""",
                Integer.class, farmId, sourceType, correctsId);
        return (max == null ? 1 : max) + 1;
    }

    private UUID zoneBlock(UUID farmId, UUID zoneId) {
        List<UUID> rows = jdbc.query(
                "select block_id from zones where id = ? and farm_id = ?",
                (rs, i) -> rs.getObject("block_id", UUID.class), zoneId, farmId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private UUID farmOrgId(UUID farmId) {
        return jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, farmId);
    }

    private String activeCropCodeForZone(UUID zoneId, LocalDate date) {
        List<String> rows = jdbc.query("""
                select p.code
                  from batches b
                  join crop_profile_versions v on v.id = b.crop_profile_version_id
                  join crop_profiles p on p.id = v.crop_profile_id
                 where b.zone_id = ?
                   and b.subarea_key = ''
                   and b.status = 'active'
                   and b.start_date <= ?
                   and (b.end_date is null or b.end_date > ?)
                 order by b.start_date desc
                 limit 1""", (rs, i) -> rs.getString("code"), zoneId, date, date);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Optional<RemovalCoeff> lookupRemovalCoeff(UUID orgId, String cropCode, LocalDate date) {
        List<RemovalCoeff> rows = jdbc.query("""
                select r.id, p.code, r.n_kg_per_t, r.p_kg_per_t, r.k_kg_per_t, r.pk_unit, r.is_placeholder
                  from crop_nutrient_removal_versions r
                  join crop_profiles p on p.id = r.crop_profile_id
                 where p.code = ?
                   and (r.organization_id = ? or r.organization_id is null)
                   and r.effective_from <= ?
                 order by (r.organization_id is not null) desc, r.effective_from desc
                 limit 1""",
                (rs, i) -> new RemovalCoeff(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getBigDecimal("n_kg_per_t"),
                        rs.getBigDecimal("p_kg_per_t"),
                        rs.getBigDecimal("k_kg_per_t"),
                        rs.getString("pk_unit"),
                        rs.getBoolean("is_placeholder")),
                cropCode, orgId, date);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }
}
