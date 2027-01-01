package com.bumi.agropastura.inventory;

import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import com.bumi.agropastura.inventory.MrpForecastDtos.EligibleNutrientItemDto;
import com.bumi.agropastura.inventory.MrpForecastDtos.MrpDemandLineDto;
import com.bumi.agropastura.inventory.MrpForecastDtos.MrpForecastDto;
import com.bumi.agropastura.inventory.MrpForecastDtos.NutrientItemMappingDto;
import com.bumi.agropastura.inventory.MrpForecastDtos.NutrientItemMappingRequest;
import com.bumi.agropastura.inventory.MrpForecastDtos.NutrientItemMappingsResponseDto;
import com.bumi.agropastura.livestock.MotherCareReader;
import com.bumi.agropastura.livestock.RationStageReader;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.DueListDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.DueRowDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationService;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import com.bumi.agropastura.milestones.MilestoneEstimatorService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Read-only 90-day (clamped 30..180d) Pre-Season Input & Demand Forecaster (Agri-MRP Lite).
 * Strictly advisory: zero stock mutations, zero automatic purchase orders, zero actuator calls.
 * All queries are bounded set-based SQL (no per-item or per-herd N+1 loops).
 */
@Service
@RequiredArgsConstructor
public class MrpForecastService {

    public static final String CAT_FERTILIZER = "fertilizer";
    public static final String CAT_FEED = "feed";
    public static final String CAT_VACCINE = "vaccine";
    public static final String CAT_SEEDLING_STOCK = "seedling_stock";

    public static final String STATUS_OK = "ok";
    public static final String STATUS_SHORTFALL = "shortfall";
    public static final String STATUS_UNLINKED = "unlinked";
    public static final String STATUS_INSUFFICIENT = "insufficient_data";

    private static final int MIN_HORIZON = 30;
    private static final int MAX_HORIZON = 180;

    private final JdbcTemplate jdbc;
    private final ModuleConfigService modules;
    private final VaccinationService vaccinations;
    private final RationStageReader stages;
    private final MilestoneEstimatorService milestones;
    private final ObjectMapper mapper = new ObjectMapper();

    record StockSnapshot(UUID itemId, String code, String name, String uomCode,
                         BigDecimal availableQty, BigDecimal heldQty, BigDecimal latestUnitCost) {
    }

    record NutrientGap(String blockLabel, String season, LocalDate startsOn, LocalDate endsOn,
                       String pkUnit, BigDecimal remN, BigDecimal remP, BigDecimal remK) {
    }

    record NutrientItemMapping(String nutrientCode, UUID invItemId, String itemCode, String itemName,
                               String uomCode, BigDecimal nutrientPct, String pkUnit,
                               BigDecimal sackWeightKg, Instant updatedAt) {
    }

    record FeedPlanRow(UUID groupId, String groupName, UUID itemId, String itemName,
                       String uomCode, BigDecimal kgPerHeadDay, int headCount, Double stageDays) {
        /** No pregnancy or lactation feed factor: every horizon day counts once. */
        FeedPlanRow(UUID groupId, String groupName, UUID itemId, String itemName, String uomCode,
                    BigDecimal kgPerHeadDay, int headCount) {
            this(groupId, groupName, itemId, itemName, uomCode, kgPerHeadDay, headCount, null);
        }

    }

    record AquaFeedRow(UUID cohortId, String cohortCode, String profileCode, String profileName,
                       boolean usesFeed, LocalDate startDate, LocalDate endDate,
                       BigDecimal initialBiomassKg, Long initialCount, String status) {
    }

    record ReplantRow(UUID planId, String planCode, int plannedYear, int targetSeedlings,
                      UUID nurseryBatchId, String nurseryBatchCode, Integer availableSeedlings) {
    }

    record PlannedBatchRow(UUID batchId, String label, LocalDate startDate) {
    }

    record GrowthBand(BigDecimal minG, BigDecimal maxG, BigDecimal feedPctBwDay) {
    }

    record GrowthConfig(Map<String, List<GrowthBand>> profiles, boolean isPlaceholder) {
    }

    @Transactional(readOnly = true)
    public MrpForecastDto forecast(UUID farmId, UUID orgId, int requestedHorizonDays, boolean includeCost) {
        int horizonDays = clampHorizon(requestedHorizonDays);
        LocalDate asOf = farmToday(farmId);
        LocalDate horizonEnd = asOf.plusDays(horizonDays);

        boolean cropEnabled = modules.isEnabled(orgId, "crop_plantation");
        boolean livestockEnabled = modules.isEnabled(orgId, "livestock");
        boolean aquaEnabled = modules.isEnabled(orgId, "aquaculture");
        boolean agBusinessEnabled = modules.isEnabled(orgId, "ag_business");
        boolean exposeCost = includeCost && agBusinessEnabled;

        Map<UUID, StockSnapshot> stock = loadStockSnapshots(farmId, orgId, asOf);
        List<MrpDemandLineDto> lines = new ArrayList<>();

        if (cropEnabled) {
            Map<String, NutrientItemMapping> mappings = loadNutrientItemMappingsMap(orgId);
            lines.addAll(projectFertilizer(loadNutrientGaps(farmId, asOf, horizonEnd), asOf, mappings, stock, exposeCost));
        }
        if (livestockEnabled) {
            lines.addAll(projectLivestockFeed(
                    withStageFactors(loadLivestockFeedPlans(farmId, asOf), farmId, orgId, asOf, horizonDays),
                    stock, horizonDays, asOf, exposeCost));
            lines.addAll(projectVaccines(farmId, asOf, horizonDays, stock, exposeCost));
        }
        if (aquaEnabled) {
            lines.addAll(projectAquaFeed(loadAquaCohortsForFeed(farmId, asOf, horizonEnd),
                    loadAquaGrowthConfig(orgId, asOf), asOf, horizonEnd));
        }
        if (cropEnabled) {
            lines.addAll(projectCropSeedlings(loadReplantingPlans(farmId, asOf, horizonEnd),
                    loadPlannedCropBatches(farmId, asOf, horizonEnd), asOf, horizonEnd));
        }
        if (aquaEnabled) {
            lines.addAll(projectAquaFingerlings(loadPlannedAquaCohorts(farmId, asOf, horizonEnd)));
        }

        List<MilestoneEstimateDto> milestoneRows = milestones.forFarmForecast(farmId, orgId, asOf, horizonDays);
        return assemble(horizonDays, asOf, lines, milestoneRows, exposeCost);
    }

    static int clampHorizon(int days) {
        return Math.max(MIN_HORIZON, Math.min(MAX_HORIZON, days));
    }

    static MrpForecastDto assemble(int horizonDays, LocalDate asOf, List<MrpDemandLineDto> lines, boolean exposeCost) {
        return assemble(horizonDays, asOf, lines, List.of(), exposeCost);
    }

    static MrpForecastDto assemble(
            int horizonDays,
            LocalDate asOf,
            List<MrpDemandLineDto> lines,
            List<MilestoneEstimateDto> milestones,
            boolean exposeCost) {
        List<MrpDemandLineDto> sorted = lines.stream()
                .sorted(Comparator
                        .comparingInt((MrpDemandLineDto l) -> statusRank(l.status()))
                        .thenComparing(MrpDemandLineDto::earliestNeedDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(MrpDemandLineDto::category)
                        .thenComparing(MrpDemandLineDto::itemName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();

        int shortfalls = 0;
        int unlinked = 0;
        BigDecimal totalCost = BigDecimal.ZERO;
        boolean anyCost = false;

        for (MrpDemandLineDto l : sorted) {
            if (STATUS_SHORTFALL.equals(l.status())) shortfalls++;
            if (STATUS_UNLINKED.equals(l.status())) unlinked++;
            if (exposeCost && l.estimatedShortfallCost() != null) {
                totalCost = totalCost.add(l.estimatedShortfallCost());
                anyCost = true;
            }
        }
        BigDecimal totalOut = exposeCost && anyCost ? scaleMoney(totalCost) : null;
        return new MrpForecastDto(horizonDays, asOf, sorted.size(), shortfalls, unlinked, totalOut, sorted,
                milestones == null ? List.of() : milestones);
    }

    private static int statusRank(String status) {
        return switch (status) {
            case STATUS_SHORTFALL -> 0;
            case STATUS_INSUFFICIENT -> 1;
            case STATUS_UNLINKED -> 2;
            default -> 3;
        };
    }

    // ------------------------------------------------------------------ Stream 1: Fertilizer & Nutrient Mappings

    @Transactional(readOnly = true)
    public NutrientItemMappingsResponseDto listNutrientItemMappings(UUID orgId) {
        List<NutrientItemMappingDto> mappings = loadNutrientItemMappingsMap(orgId).values().stream()
                .map(m -> new NutrientItemMappingDto(
                        m.nutrientCode(), m.invItemId(), m.itemCode(), m.itemName(), m.uomCode(),
                        m.nutrientPct(), m.pkUnit(), m.sackWeightKg(), m.updatedAt()))
                .toList();
        return new NutrientItemMappingsResponseDto(mappings, loadEligibleNutrientItems(orgId));
    }

    @Transactional
    public NutrientItemMappingsResponseDto upsertNutrientItemMapping(
            UUID orgId, UUID userId, String rawNutrientCode, NutrientItemMappingRequest req) {
        String code = normalizeNutrientCode(rawNutrientCode);
        if (req.sackWeightKg() != null && req.sackWeightKg().signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sackWeightKg must be greater than 0");
        }
        String pctCol = switch (code) {
            case "N" -> "n_pct";
            case "P" -> "p_pct";
            case "K" -> "k_pct";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "nutrientCode must be N, P, or K");
        };
        List<BigDecimal> pcts = jdbc.query(
                "select " + pctCol + " from inv_items where id = ? and organization_id = ?",
                (rs, i) -> rs.getBigDecimal(1),
                req.invItemId(), orgId);
        if (pcts.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "invItemId not found in this organization");
        }
        BigDecimal pct = pcts.get(0);
        if (pct == null || pct.signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Selected item has no positive recorded " + code + " percentage");
        }
        jdbc.update("""
                insert into org_nutrient_item_mappings (organization_id, nutrient_code, inv_item_id, sack_weight_kg, updated_by, updated_at)
                values (?, ?, ?, ?, ?, now())
                on conflict (organization_id, nutrient_code) do update
                    set inv_item_id = excluded.inv_item_id,
                        sack_weight_kg = excluded.sack_weight_kg,
                        updated_by = excluded.updated_by,
                        updated_at = now()
                """,
                orgId, code, req.invItemId(), req.sackWeightKg(), userId);
        return listNutrientItemMappings(orgId);
    }

    @Transactional
    public NutrientItemMappingsResponseDto deleteNutrientItemMapping(UUID orgId, String rawNutrientCode) {
        String code = normalizeNutrientCode(rawNutrientCode);
        jdbc.update("delete from org_nutrient_item_mappings where organization_id = ? and nutrient_code = ?",
                orgId, code);
        return listNutrientItemMappings(orgId);
    }

    static String normalizeNutrientCode(String raw) {
        if (raw == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "nutrientCode must be N, P, or K");
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (!code.equals("N") && !code.equals("P") && !code.equals("K")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "nutrientCode must be N, P, or K");
        }
        return code;
    }

    private static String normalizeBasis(String pkUnit) {
        if (pkUnit == null || pkUnit.isBlank()) return NutrientUnitConverter.ELEMENT;
        String b = pkUnit.trim().toLowerCase(Locale.ROOT);
        return NutrientUnitConverter.OXIDE.equals(b) ? NutrientUnitConverter.OXIDE : NutrientUnitConverter.ELEMENT;
    }

    static List<MrpDemandLineDto> projectFertilizer(List<NutrientGap> gaps, LocalDate asOf) {
        return projectFertilizer(gaps, asOf, Map.of(), Map.of(), false);
    }

    static List<MrpDemandLineDto> projectFertilizer(
            List<NutrientGap> gaps,
            LocalDate asOf,
            Map<String, NutrientItemMapping> mappings,
            Map<UUID, StockSnapshot> stock,
            boolean exposeCost) {
        BigDecimal totalN = BigDecimal.ZERO;
        BigDecimal totalP = BigDecimal.ZERO;
        BigDecimal totalK = BigDecimal.ZERO;
        BigDecimal elemP = BigDecimal.ZERO;
        BigDecimal elemK = BigDecimal.ZERO;
        LocalDate earliestN = null, earliestP = null, earliestK = null;
        Set<String> srcN = new LinkedHashSet<>(), srcP = new LinkedHashSet<>(), srcK = new LinkedHashSet<>();
        boolean oxideP = false, oxideK = false;

        for (NutrientGap g : gaps) {
            LocalDate need = g.startsOn().isBefore(asOf) ? asOf : g.startsOn();
            String label = g.blockLabel() + " (" + g.season() + ")";
            String basis = normalizeBasis(g.pkUnit());
            if (g.remN() != null && g.remN().signum() > 0) {
                totalN = totalN.add(g.remN());
                earliestN = minDate(earliestN, need);
                srcN.add(label);
            }
            if (g.remP() != null && g.remP().signum() > 0) {
                totalP = totalP.add(g.remP());
                elemP = elemP.add(BigDecimal.valueOf(NutrientUnitConverter.elementalP(g.remP().doubleValue(), basis)));
                earliestP = minDate(earliestP, need);
                srcP.add(label);
                if (NutrientUnitConverter.OXIDE.equals(basis)) oxideP = true;
            }
            if (g.remK() != null && g.remK().signum() > 0) {
                totalK = totalK.add(g.remK());
                elemK = elemK.add(BigDecimal.valueOf(NutrientUnitConverter.elementalK(g.remK().doubleValue(), basis)));
                earliestK = minDate(earliestK, need);
                srcK.add(label);
                if (NutrientUnitConverter.OXIDE.equals(basis)) oxideK = true;
            }
        }

        Map<String, NutrientItemMapping> safeMappings = mappings == null ? Map.of() : mappings;
        Map<UUID, StockSnapshot> safeStock = stock == null ? Map.of() : stock;
        List<MrpDemandLineDto> out = new ArrayList<>();

        if (totalN.signum() > 0) {
            NutrientItemMapping m = safeMappings.get("N");
            if (m != null) {
                out.add(mappedNutrientLine("N", totalN, earliestN, new ArrayList<>(srcN), m, safeStock, exposeCost));
            } else {
                out.add(unlinkedFertilizerLine("N", "Nitrogen (N) — unlinked nutrient plan", "kg N",
                        scaleQty(totalN), earliestN, new ArrayList<>(srcN)));
            }
        }
        if (totalP.signum() > 0) {
            NutrientItemMapping m = safeMappings.get("P");
            if (m != null) {
                out.add(mappedNutrientLine("P", elemP, earliestP, new ArrayList<>(srcP), m, safeStock, exposeCost));
            } else {
                String unitP = oxideP ? "kg P2O5" : "kg P";
                out.add(unlinkedFertilizerLine("P", "Phosphorus (P) — unlinked nutrient plan", unitP,
                        scaleQty(totalP), earliestP, new ArrayList<>(srcP)));
            }
        }
        if (totalK.signum() > 0) {
            NutrientItemMapping m = safeMappings.get("K");
            if (m != null) {
                out.add(mappedNutrientLine("K", elemK, earliestK, new ArrayList<>(srcK), m, safeStock, exposeCost));
            } else {
                String unitK = oxideK ? "kg K2O" : "kg K";
                out.add(unlinkedFertilizerLine("K", "Potassium (K) — unlinked nutrient plan", unitK,
                        scaleQty(totalK), earliestK, new ArrayList<>(srcK)));
            }
        }
        return out;
    }

    private static MrpDemandLineDto unlinkedFertilizerLine(
            String nutrientCode, String name, String unit, BigDecimal demand,
            LocalDate earliestNeed, List<String> sources) {
        return new MrpDemandLineDto(CAT_FERTILIZER, null, name, unit, demand, null, BigDecimal.ZERO,
                null, null, earliestNeed, null, STATUS_UNLINKED, false, sources,
                nutrientCode, null, null, null, null);
    }

    private static MrpDemandLineDto mappedNutrientLine(
            String nutrientCode,
            BigDecimal elementalDeficitKg,
            LocalDate earliestNeed,
            List<String> sources,
            NutrientItemMapping mapping,
            Map<UUID, StockSnapshot> stock,
            boolean exposeCost) {
        StockSnapshot s = stock.get(mapping.invItemId());
        String unit = s != null && s.uomCode() != null && !s.uomCode().isBlank() ? s.uomCode() : mapping.uomCode();
        String itemName = mapping.itemName() + " (" + nutrientCode + ")";
        BigDecimal held = s != null ? scaleQty(s.heldQty()) : BigDecimal.ZERO;
        BigDecimal sackWeight = mapping.sackWeightKg() != null && mapping.sackWeightKg().signum() > 0
                ? mapping.sackWeightKg() : null;

        // Convert mapped item's percentage to elemental basis using NutrientUnitConverter.
        Double elementalPct = null;
        if (mapping.nutrientPct() != null && mapping.nutrientPct().signum() > 0) {
            String itemBasis = normalizeBasis(mapping.pkUnit());
            elementalPct = switch (nutrientCode) {
                case "P" -> NutrientUnitConverter.elementalP(mapping.nutrientPct().doubleValue(), itemBasis);
                case "K" -> NutrientUnitConverter.elementalK(mapping.nutrientPct().doubleValue(), itemBasis);
                default -> mapping.nutrientPct().doubleValue();
            };
        }

        // Zero-vs-missing integrity: missing or zero % keeps projected kg & sacks null (never 0 or Infinity).
        if (elementalPct == null || !(elementalPct > 0)) {
            return new MrpDemandLineDto(
                    CAT_FERTILIZER, mapping.invItemId(), itemName, unit,
                    null, s != null ? scaleQty(s.availableQty()) : null, held,
                    null, null, earliestNeed, null, STATUS_INSUFFICIENT, false, sources,
                    nutrientCode, sackWeight, null, null, null);
        }

        BigDecimal fraction = BigDecimal.valueOf(elementalPct)
                .divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP);
        BigDecimal requiredKg = scaleQty(elementalDeficitKg.divide(fraction, 6, RoundingMode.HALF_UP));
        BigDecimal availKg = s != null ? scaleQty(s.availableQty()) : BigDecimal.ZERO;
        BigDecimal shortfallKg = scaleQty(requiredKg.subtract(availKg).max(BigDecimal.ZERO));

        BigDecimal projectedSacks = sackWeight != null
                ? requiredKg.divide(sackWeight, 0, RoundingMode.CEILING) : null;
        BigDecimal availableSacks = sackWeight != null
                ? availKg.divide(sackWeight, 2, RoundingMode.DOWN) : null;
        BigDecimal shortfallSacks = sackWeight != null
                ? (shortfallKg.signum() > 0 ? shortfallKg.divide(sackWeight, 0, RoundingMode.CEILING) : BigDecimal.ZERO)
                : null;

        BigDecimal estCost = exposeCost && s != null && s.latestUnitCost() != null && shortfallKg.signum() > 0
                ? scaleMoney(shortfallKg.multiply(s.latestUnitCost())) : null;
        String status = shortfallKg.signum() > 0 ? STATUS_SHORTFALL : STATUS_OK;

        return new MrpDemandLineDto(
                CAT_FERTILIZER, mapping.invItemId(), itemName, unit,
                requiredKg, availKg, held,
                shortfallKg, null, earliestNeed, estCost, status, false, sources,
                nutrientCode, sackWeight, projectedSacks, availableSacks, shortfallSacks);
    }

    // ------------------------------------------------------------------ Stream 2a: Livestock Feed

    /** Adds each herd's sum of daily pregnancy and lactation factors over the horizon; unchanged when none is set. */
    private List<FeedPlanRow> withStageFactors(List<FeedPlanRow> rows, UUID farmId, UUID orgId, LocalDate asOf,
                                               int horizonDays) {
        if (rows.isEmpty()) return rows;
        RationStageReader.Factors factors = stages.factors(orgId, asOf);
        if (!factors.any()) return rows;
        Integer lateDays = stages.latePregnancyDays(farmId, asOf);
        Collection<MotherCareReader.Dam> dams = stages.dams(farmId, asOf).values();
        Map<UUID, Double> stageDays = new HashMap<>();
        return rows.stream().map(r -> new FeedPlanRow(r.groupId(), r.groupName(), r.itemId(), r.itemName(),
                r.uomCode(), r.kgPerHeadDay(), r.headCount(), stageDays.computeIfAbsent(r.groupId(), group -> {
                    double sum = 0;
                    for (int i = 0; i < horizonDays; i++) {
                        sum += RationStageReader.stage(dams, group, r.headCount(), asOf.plusDays(i), asOf, lateDays,
                                factors).factor();
                    }
                    return sum;
                }))).toList();
    }

    static List<MrpDemandLineDto> projectLivestockFeed(List<FeedPlanRow> rows,
                                                       Map<UUID, StockSnapshot> stock,
                                                       int horizonDays, LocalDate asOf,
                                                       boolean exposeCost) {
        // kg over the whole horizon, each herd's days weighted by its feed factor
        Map<UUID, BigDecimal> totalByItem = new LinkedHashMap<>();
        Map<UUID, String> nameByItem = new HashMap<>();
        Map<UUID, String> uomByItem = new HashMap<>();
        Map<UUID, Set<String>> sourcesByItem = new HashMap<>();
        Set<UUID> missingHeadItems = new HashSet<>();

        for (FeedPlanRow r : rows) {
            if (r.kgPerHeadDay() == null || r.kgPerHeadDay().signum() <= 0) continue;
            sourcesByItem.computeIfAbsent(r.itemId(), k -> new LinkedHashSet<>()).add(r.groupName());
            nameByItem.putIfAbsent(r.itemId(), r.itemName());
            uomByItem.putIfAbsent(r.itemId(), r.uomCode());
            if (r.headCount() <= 0) {
                missingHeadItems.add(r.itemId());
                continue;
            }
            BigDecimal daily = r.kgPerHeadDay().multiply(BigDecimal.valueOf(r.headCount()));
            BigDecimal days = r.stageDays() == null
                    ? BigDecimal.valueOf(horizonDays) : BigDecimal.valueOf(r.stageDays());
            totalByItem.merge(r.itemId(), daily.multiply(days), BigDecimal::add);
        }

        List<MrpDemandLineDto> out = new ArrayList<>();
        for (Map.Entry<UUID, Set<String>> e : sourcesByItem.entrySet()) {
            UUID itemId = e.getKey();
            StockSnapshot s = stock.get(itemId);
            BigDecimal total = totalByItem.get(itemId);
            String name = s != null ? s.name() : nameByItem.get(itemId);
            String uom = s != null ? s.uomCode() : uomByItem.get(itemId);
            BigDecimal held = s != null ? scaleQty(s.heldQty()) : BigDecimal.ZERO;

            if (total == null || total.signum() <= 0) {
                if (missingHeadItems.contains(itemId)) {
                    out.add(new MrpDemandLineDto(CAT_FEED, itemId, name, uom, null,
                            s != null ? scaleQty(s.availableQty()) : null, held, null, null, asOf, null,
                            STATUS_INSUFFICIENT, false, new ArrayList<>(e.getValue())));
                }
                continue;
            }
            BigDecimal demand = scaleQty(total);
            BigDecimal avail = s != null ? scaleQty(s.availableQty()) : BigDecimal.ZERO;
            BigDecimal shortfall = demand.subtract(avail).max(BigDecimal.ZERO);
            // days of supply at the horizon's average daily need
            Integer dos = avail.multiply(BigDecimal.valueOf(horizonDays)).divide(total, 0, RoundingMode.FLOOR).intValue();
            BigDecimal estCost = exposeCost && s != null && s.latestUnitCost() != null && shortfall.signum() > 0
                    ? scaleMoney(shortfall.multiply(s.latestUnitCost())) : null;
            String status = shortfall.signum() > 0 ? STATUS_SHORTFALL : STATUS_OK;
            LocalDate needDate = asOf.plusDays(Math.max(0, dos));
            out.add(new MrpDemandLineDto(CAT_FEED, itemId, name, uom, demand, avail, held,
                    scaleQty(shortfall), dos, needDate, estCost, status, false, new ArrayList<>(e.getValue())));
        }
        return out;
    }

    // ------------------------------------------------------------------ Stream 2b: Aquaculture Feed

    static List<MrpDemandLineDto> projectAquaFeed(List<AquaFeedRow> cohorts, GrowthConfig cfg,
                                                  LocalDate asOf, LocalDate horizonEnd) {
        List<MrpDemandLineDto> out = new ArrayList<>();
        Map<String, BigDecimal> demandByProfile = new LinkedHashMap<>();
        Map<String, String> nameByProfile = new HashMap<>();
        Map<String, LocalDate> earliestByProfile = new HashMap<>();
        Map<String, Set<String>> sourcesByProfile = new HashMap<>();
        Map<String, Set<String>> missingByProfile = new HashMap<>();

        for (AquaFeedRow c : cohorts) {
            if (!c.usesFeed()) continue; // skip bivalves & macroalgae
            LocalDate winStart = c.startDate().isBefore(asOf) ? asOf : c.startDate();
            LocalDate winEnd = c.endDate() != null && c.endDate().isBefore(horizonEnd) ? c.endDate() : horizonEnd;
            long activeDays = ChronoUnit.DAYS.between(winStart, winEnd);
            if (activeDays <= 0) continue;

            nameByProfile.putIfAbsent(c.profileCode(), c.profileName() + " feed");
            earliestByProfile.merge(c.profileCode(), winStart, MrpForecastService::minDate);

            List<GrowthBand> bands = cfg != null ? cfg.profiles().get(c.profileCode().toUpperCase(Locale.ROOT)) : null;
            if (c.initialBiomassKg() == null || c.initialBiomassKg().signum() <= 0 || bands == null || bands.isEmpty()) {
                missingByProfile.computeIfAbsent(c.profileCode(), k -> new LinkedHashSet<>()).add(c.cohortCode());
                continue;
            }
            BigDecimal feedPct = pickFeedPct(bands, c.initialBiomassKg(), c.initialCount());
            if (feedPct == null) {
                missingByProfile.computeIfAbsent(c.profileCode(), k -> new LinkedHashSet<>()).add(c.cohortCode());
                continue;
            }
            BigDecimal dailyKg = c.initialBiomassKg()
                    .multiply(feedPct)
                    .divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
            BigDecimal totalKg = dailyKg.multiply(BigDecimal.valueOf(activeDays));
            demandByProfile.merge(c.profileCode(), totalKg, BigDecimal::add);
            sourcesByProfile.computeIfAbsent(c.profileCode(), k -> new LinkedHashSet<>()).add(c.cohortCode());
        }

        boolean placeholder = cfg != null && cfg.isPlaceholder();
        for (Map.Entry<String, BigDecimal> e : demandByProfile.entrySet()) {
            String p = e.getKey();
            out.add(unlinkedLine(CAT_FEED, nameByProfile.get(p) + " (unlinked SKU)", "kg",
                    scaleQty(e.getValue()), earliestByProfile.get(p), placeholder,
                    new ArrayList<>(sourcesByProfile.getOrDefault(p, Set.of()))));
        }
        for (Map.Entry<String, Set<String>> e : missingByProfile.entrySet()) {
            String p = e.getKey();
            if (demandByProfile.containsKey(p)) continue;
            out.add(new MrpDemandLineDto(CAT_FEED, null, nameByProfile.get(p) + " (missing biomass/rate)", "kg",
                    null, null, BigDecimal.ZERO, null, null, earliestByProfile.get(p), null,
                    STATUS_INSUFFICIENT, placeholder, new ArrayList<>(e.getValue())));
        }
        return out;
    }

    private static BigDecimal pickFeedPct(List<GrowthBand> bands, BigDecimal biomassKg, Long count) {
        if (count != null && count > 0) {
            BigDecimal avgG = biomassKg.multiply(BigDecimal.valueOf(1000))
                    .divide(BigDecimal.valueOf(count), 4, RoundingMode.HALF_UP);
            for (GrowthBand b : bands) {
                boolean aboveMin = b.minG() == null || avgG.compareTo(b.minG()) >= 0;
                boolean belowMax = b.maxG() == null || avgG.compareTo(b.maxG()) < 0;
                if (aboveMin && belowMax && b.feedPctBwDay() != null) return b.feedPctBwDay();
            }
        }
        return bands.get(0).feedPctBwDay();
    }

    // ------------------------------------------------------------------ Stream 3: Vaccines

    List<MrpDemandLineDto> projectVaccines(UUID farmId, LocalDate asOf, int horizonDays,
                                           Map<UUID, StockSnapshot> stock, boolean exposeCost) {
        DueListDto dueList = vaccinations.due(farmId);
        Map<String, UUID> itemByDisease = loadVaccineScheduleItems(farmId, asOf);
        return projectVaccineRows(asOf, horizonDays, dueList.rows(), itemByDisease, stock, exposeCost);
    }

    static List<MrpDemandLineDto> projectVaccineRows(LocalDate asOf, int horizonDays,
                                                     List<DueRowDto> rows,
                                                     Map<String, UUID> itemByDisease,
                                                     Map<UUID, StockSnapshot> stock,
                                                     boolean exposeCost) {
        LocalDate horizonEnd = asOf.plusDays(horizonDays);
        Map<String, Integer> dosesByDisease = new TreeMap<>();
        Map<String, LocalDate> earliestByDisease = new HashMap<>();
        Map<String, Set<String>> sourcesByDisease = new HashMap<>();

        for (DueRowDto row : rows) {
            if ("UP_TO_DATE".equals(row.state()) || "POSTPONED".equals(row.state())) continue;
            if (row.dueOn() != null && row.dueOn().isAfter(horizonEnd)) continue;
            int needed = row.needed() != null ? row.needed() : (row.animalId() != null ? 1 : 0);
            int covered = row.covered() != null ? row.covered() : 0;
            int remaining = Math.max(0, needed - covered);
            if (remaining <= 0) continue;
            dosesByDisease.merge(row.disease(), remaining, Integer::sum);
            LocalDate need = row.dueOn() != null && !row.dueOn().isBefore(asOf) ? row.dueOn() : asOf;
            earliestByDisease.merge(row.disease(), need, MrpForecastService::minDate);
            String label = row.groupName() != null ? row.groupName() : row.disease();
            sourcesByDisease.computeIfAbsent(row.disease(), k -> new LinkedHashSet<>()).add(label);
        }

        List<MrpDemandLineDto> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : dosesByDisease.entrySet()) {
            String disease = e.getKey();
            BigDecimal demand = BigDecimal.valueOf(e.getValue()).setScale(2, RoundingMode.HALF_UP);
            UUID itemId = itemByDisease.get(disease);
            List<String> sources = new ArrayList<>(sourcesByDisease.getOrDefault(disease, Set.of()));
            LocalDate earliest = earliestByDisease.getOrDefault(disease, asOf);

            if (itemId == null) {
                out.add(unlinkedLine(CAT_VACCINE, disease + " vaccine (unlinked SKU)", "dose",
                        demand, earliest, false, sources));
                continue;
            }
            StockSnapshot s = stock.get(itemId);
            String name = s != null ? s.name() : disease + " vaccine";
            String uom = s != null ? s.uomCode() : "dose";
            BigDecimal avail = s != null ? scaleQty(s.availableQty()) : BigDecimal.ZERO;
            BigDecimal held = s != null ? scaleQty(s.heldQty()) : BigDecimal.ZERO;
            BigDecimal shortfall = demand.subtract(avail).max(BigDecimal.ZERO);
            BigDecimal estCost = exposeCost && s != null && s.latestUnitCost() != null && shortfall.signum() > 0
                    ? scaleMoney(shortfall.multiply(s.latestUnitCost())) : null;
            String status = shortfall.signum() > 0 ? STATUS_SHORTFALL : STATUS_OK;
            Integer dos = shortfall.signum() == 0 ? horizonDays
                    : (avail.signum() <= 0 ? 0 : (int) Math.floor(avail.doubleValue() / demand.doubleValue() * horizonDays));
            out.add(new MrpDemandLineDto(CAT_VACCINE, itemId, name, uom, demand, avail, held,
                    scaleQty(shortfall), dos, earliest, estCost, status, false, sources));
        }
        return out;
    }

    // ------------------------------------------------------------------ Stream 4: Seedlings & Fingerlings

    static List<MrpDemandLineDto> projectCropSeedlings(List<ReplantRow> replants,
                                                       List<PlannedBatchRow> plannedBatches,
                                                       LocalDate asOf, LocalDate horizonEnd) {
        List<MrpDemandLineDto> out = new ArrayList<>();
        for (ReplantRow r : replants) {
            LocalDate need = LocalDate.of(r.plannedYear(), 1, 1);
            if (need.isBefore(asOf)) need = asOf;
            if (need.isAfter(horizonEnd)) continue;

            BigDecimal demand = BigDecimal.valueOf(r.targetSeedlings()).setScale(2, RoundingMode.HALF_UP);
            List<String> sources = List.of(r.planCode() + (r.nurseryBatchCode() != null ? " → " + r.nurseryBatchCode() : ""));
            if (r.nurseryBatchId() == null || r.availableSeedlings() == null) {
                out.add(unlinkedLine(CAT_SEEDLING_STOCK, "Replanting seedlings (" + r.planCode() + ")", "seedling",
                        demand, need, false, sources));
                continue;
            }
            BigDecimal avail = BigDecimal.valueOf(Math.max(0, r.availableSeedlings())).setScale(2, RoundingMode.HALF_UP);
            BigDecimal shortfall = demand.subtract(avail).max(BigDecimal.ZERO);
            String status = shortfall.signum() > 0 ? STATUS_SHORTFALL : STATUS_OK;
            out.add(new MrpDemandLineDto(CAT_SEEDLING_STOCK, r.nurseryBatchId(),
                    "Nursery " + r.nurseryBatchCode() + " (" + r.planCode() + ")", "seedling",
                    demand, avail, BigDecimal.ZERO, scaleQty(shortfall), null, need, null, status, false, sources));
        }

        if (!plannedBatches.isEmpty()) {
            LocalDate earliest = plannedBatches.stream().map(PlannedBatchRow::startDate)
                    .min(Comparator.naturalOrder()).orElse(asOf);
            List<String> sources = plannedBatches.stream().map(PlannedBatchRow::label).toList();
            out.add(new MrpDemandLineDto(CAT_SEEDLING_STOCK, null, "Planned crop batches (seed count unset)", "seedling",
                    null, null, BigDecimal.ZERO, null, null, earliest, null, STATUS_INSUFFICIENT, false, sources));
        }
        return out;
    }

    static List<MrpDemandLineDto> projectAquaFingerlings(List<AquaFeedRow> plannedCohorts) {
        Map<String, BigDecimal> demandByProfile = new LinkedHashMap<>();
        Map<String, String> nameByProfile = new HashMap<>();
        Map<String, LocalDate> earliestByProfile = new HashMap<>();
        Map<String, Set<String>> sourcesByProfile = new HashMap<>();
        Map<String, Set<String>> missingByProfile = new HashMap<>();

        for (AquaFeedRow c : plannedCohorts) {
            nameByProfile.putIfAbsent(c.profileCode(), c.profileName() + " fingerlings/stock");
            earliestByProfile.merge(c.profileCode(), c.startDate(), MrpForecastService::minDate);
            if (c.initialCount() == null || c.initialCount() <= 0) {
                missingByProfile.computeIfAbsent(c.profileCode(), k -> new LinkedHashSet<>()).add(c.cohortCode());
                continue;
            }
            demandByProfile.merge(c.profileCode(), BigDecimal.valueOf(c.initialCount()), BigDecimal::add);
            sourcesByProfile.computeIfAbsent(c.profileCode(), k -> new LinkedHashSet<>()).add(c.cohortCode());
        }

        List<MrpDemandLineDto> out = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> e : demandByProfile.entrySet()) {
            String p = e.getKey();
            out.add(unlinkedLine(CAT_SEEDLING_STOCK, nameByProfile.get(p) + " (unlinked SKU)", "head",
                    scaleQty(e.getValue()), earliestByProfile.get(p), false,
                    new ArrayList<>(sourcesByProfile.getOrDefault(p, Set.of()))));
        }
        for (Map.Entry<String, Set<String>> e : missingByProfile.entrySet()) {
            String p = e.getKey();
            if (demandByProfile.containsKey(p)) continue;
            out.add(new MrpDemandLineDto(CAT_SEEDLING_STOCK, null, nameByProfile.get(p) + " (count unset)", "head",
                    null, null, BigDecimal.ZERO, null, null, earliestByProfile.get(p), null,
                    STATUS_INSUFFICIENT, false, new ArrayList<>(e.getValue())));
        }
        return out;
    }

    // ------------------------------------------------------------------ Helpers

    private static MrpDemandLineDto unlinkedLine(String category, String name, String unit,
                                                 BigDecimal demand, LocalDate earliestNeed,
                                                 boolean isPlaceholder, List<String> sources) {
        return new MrpDemandLineDto(category, null, name, unit, demand, null, BigDecimal.ZERO,
                null, null, earliestNeed, null, STATUS_UNLINKED, isPlaceholder, sources);
    }

    private static LocalDate minDate(LocalDate a, LocalDate b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isBefore(b) ? a : b;
    }

    private static BigDecimal scaleQty(BigDecimal v) {
        return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal scaleMoney(BigDecimal v) {
        return v == null ? null : v.setScale(0, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ Bounded Set-Based SQL Queries

    private LocalDate farmToday(UUID farmId) {
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(tz == null || tz.isBlank() ? ZoneId.of("UTC") : ZoneId.of(tz));
    }

    private Map<String, NutrientItemMapping> loadNutrientItemMappingsMap(UUID orgId) {
        String sql = """
                select m.nutrient_code, m.inv_item_id, i.code, i.name, i.uom_code,
                       case m.nutrient_code
                           when 'N' then i.n_pct
                           when 'P' then i.p_pct
                           when 'K' then i.k_pct
                       end as nutrient_pct,
                       i.pk_unit, m.sack_weight_kg, m.updated_at
                  from org_nutrient_item_mappings m
                  join inv_items i on i.id = m.inv_item_id
                 where m.organization_id = ?
                 order by case m.nutrient_code when 'N' then 1 when 'P' then 2 else 3 end
                """;
        Map<String, NutrientItemMapping> map = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            String code = rs.getString("nutrient_code");
            Timestamp ts = rs.getTimestamp("updated_at");
            map.put(code, new NutrientItemMapping(
                    code,
                    rs.getObject("inv_item_id", UUID.class),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("uom_code"),
                    rs.getBigDecimal("nutrient_pct"),
                    rs.getString("pk_unit"),
                    rs.getBigDecimal("sack_weight_kg"),
                    ts != null ? ts.toInstant() : null));
        }, orgId);
        return map;
    }

    private List<EligibleNutrientItemDto> loadEligibleNutrientItems(UUID orgId) {
        String sql = """
                select id, code, name, uom_code, n_pct, p_pct, k_pct, pk_unit
                  from inv_items
                 where organization_id = ?
                   and (coalesce(n_pct, 0) > 0 or coalesce(p_pct, 0) > 0 or coalesce(k_pct, 0) > 0)
                 order by lower(name), lower(code)
                """;
        return jdbc.query(sql, (rs, i) -> new EligibleNutrientItemDto(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("uom_code"),
                rs.getBigDecimal("n_pct"),
                rs.getBigDecimal("p_pct"),
                rs.getBigDecimal("k_pct"),
                rs.getString("pk_unit")),
                orgId);
    }

    private Map<UUID, StockSnapshot> loadStockSnapshots(UUID farmId, UUID orgId, LocalDate asOf) {
        String sql = """
                with lot_bal as (
                    select l.item_id,
                           l.lot_id,
                           lot.expires_on,
                           inv_lot_blocked(l.lot_id) as blocked,
                           sum(l.quantity) as qty
                      from inv_ledger l
                      join inv_lots lot on lot.id = l.lot_id
                     where l.farm_id = ?
                     group by l.item_id, l.lot_id, lot.expires_on
                    having sum(l.quantity) > 0
                ),
                item_bal as (
                    select item_id,
                           coalesce(sum(qty) filter (where not blocked and (expires_on is null or expires_on >= ?)), 0) as unheld_qty,
                           coalesce(sum(qty) filter (where blocked and (expires_on is null or expires_on >= ?)), 0) as held_qty
                      from lot_bal
                     group by item_id
                ),
                res as (
                    select item_id, coalesce(sum(quantity - fulfilled_quantity), 0) as reserved_qty
                      from inv_reservations
                     where farm_id = ? and status = 'active'
                     group by item_id
                ),
                latest_cost as (
                    select distinct on (item_id) item_id, unit_cost_idr
                      from inv_ledger
                     where farm_id = ? and unit_cost_idr is not null
                     order by item_id, created_at desc, id desc
                )
                select i.id, i.code, i.name, i.uom_code,
                       greatest(0, coalesce(b.unheld_qty, 0) - coalesce(r.reserved_qty, 0)) as available_qty,
                       coalesce(b.held_qty, 0) as held_qty,
                       lc.unit_cost_idr
                  from inv_items i
                  left join item_bal b on b.item_id = i.id
                  left join res r on r.item_id = i.id
                  left join latest_cost lc on lc.item_id = i.id
                 where i.organization_id = ?
                """;
        Map<UUID, StockSnapshot> map = new HashMap<>();
        jdbc.query(sql, rs -> {
            UUID id = rs.getObject("id", UUID.class);
            map.put(id, new StockSnapshot(
                    id,
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("uom_code"),
                    rs.getBigDecimal("available_qty"),
                    rs.getBigDecimal("held_qty"),
                    rs.getBigDecimal("unit_cost_idr")));
        }, farmId, asOf, asOf, farmId, farmId, orgId);
        return map;
    }

    private List<NutrientGap> loadNutrientGaps(UUID farmId, LocalDate asOf, LocalDate horizonEnd) {
        String sql = """
                with applied as (
                    select p.id as plan_id,
                           coalesce(sum(e.n_kg), 0) as n_kg,
                           coalesce(sum(e.p_kg), 0) as p_kg,
                           coalesce(sum(e.k_kg), 0) as k_kg
                      from block_nutrient_plans p
                      join block_nutrient_entries e
                        on e.farm_id = p.farm_id and e.block_id = p.block_id
                       and e.kind = 'purchased_input'
                       and e.entry_date between p.starts_on and p.ends_on
                       and not exists (select 1 from block_nutrient_entries v where v.voids_entry_id = e.id)
                     where p.farm_id = ? and p.status = 'active'
                       and p.starts_on <= ? and p.ends_on >= ?
                     group by p.id
                ),
                credits as (
                    select p.id as plan_id,
                           coalesce(sum(c.n_kg), 0) as n_kg,
                           coalesce(sum(c.p_kg), 0) as p_kg,
                           coalesce(sum(c.k_kg), 0) as k_kg
                      from block_nutrient_plans p
                      join fertilizer_nutrient_credits c
                        on c.farm_id = p.farm_id and c.block_id = p.block_id
                       and c.credit_date between p.starts_on and p.ends_on
                     where p.farm_id = ? and p.status = 'active'
                       and p.starts_on <= ? and p.ends_on >= ?
                     group by p.id
                )
                select coalesce(b.name, b.code, p.block_id::text) as block_label,
                       p.season, p.starts_on, p.ends_on, p.pk_unit,
                       greatest(0, p.n_kg - coalesce(a.n_kg, 0) - coalesce(cr.n_kg, 0)) as rem_n,
                       greatest(0, p.p_kg - coalesce(a.p_kg, 0) - coalesce(cr.p_kg, 0)) as rem_p,
                       greatest(0, p.k_kg - coalesce(a.k_kg, 0) - coalesce(cr.k_kg, 0)) as rem_k
                  from block_nutrient_plans p
                  join blocks b on b.id = p.block_id
                  left join applied a on a.plan_id = p.id
                  left join credits cr on cr.plan_id = p.id
                 where p.farm_id = ? and p.status = 'active'
                   and p.starts_on <= ? and p.ends_on >= ?
                """;
        return jdbc.query(sql, (rs, i) -> new NutrientGap(
                rs.getString("block_label"),
                rs.getString("season"),
                rs.getObject("starts_on", LocalDate.class),
                rs.getObject("ends_on", LocalDate.class),
                rs.getString("pk_unit"),
                rs.getBigDecimal("rem_n"),
                rs.getBigDecimal("rem_p"),
                rs.getBigDecimal("rem_k")),
                farmId, horizonEnd, asOf,
                farmId, horizonEnd, asOf,
                farmId, horizonEnd, asOf);
    }

    private List<FeedPlanRow> loadLivestockFeedPlans(UUID farmId, LocalDate asOf) {
        String sql = """
                with latest_plans as (
                    select distinct on (group_id, item_id) group_id, item_id, kg_per_head_day
                      from lvs_ration_plans
                     where farm_id = ? and valid_from <= ?
                     order by group_id, item_id, valid_from desc, created_at desc
                ),
                heads as (
                    select g.id as group_id, g.name as group_name,
                           greatest(0, g.initial_head + coalesce(sum(livestock_head_delta(e)), 0)) as head_count
                      from animal_groups g
                      left join livestock_events e on e.farm_id = g.farm_id and e.group_id = g.id
                     where g.farm_id = ?
                     group by g.id, g.name, g.initial_head
                )
                select lp.group_id, h.group_name, lp.item_id, i.name as item_name, i.uom_code,
                       lp.kg_per_head_day, h.head_count
                  from latest_plans lp
                  join heads h on h.group_id = lp.group_id
                  join inv_items i on i.id = lp.item_id
                 where lp.kg_per_head_day > 0
                """;
        return jdbc.query(sql, (rs, i) -> new FeedPlanRow(
                rs.getObject("group_id", UUID.class),
                rs.getString("group_name"),
                rs.getObject("item_id", UUID.class),
                rs.getString("item_name"),
                rs.getString("uom_code"),
                rs.getBigDecimal("kg_per_head_day"),
                rs.getInt("head_count")),
                farmId, asOf, farmId);
    }

    private Map<String, UUID> loadVaccineScheduleItems(UUID farmId, LocalDate asOf) {
        Map<String, UUID> map = new HashMap<>();
        jdbc.query("select distinct on (disease) disease, inv_item_id from lvs_vaccine_schedules"
                        + " where farm_id = ? and valid_from <= ? and inv_item_id is not null"
                        + " order by disease, valid_from desc, created_at desc",
                rs -> {
                    map.put(rs.getString("disease"), rs.getObject("inv_item_id", UUID.class));
                }, farmId, asOf);
        return map;
    }

    private List<AquaFeedRow> loadAquaCohortsForFeed(UUID farmId, LocalDate asOf, LocalDate horizonEnd) {
        String sql = """
                select c.id, c.code, ap.code as profile_code, ap.name as profile_name,
                       ap.uses_feed, c.start_date, c.end_date, c.initial_biomass_kg, c.initial_count, c.status
                  from aqua_cohorts c
                  join aqua_profile_versions apv on apv.id = c.aqua_profile_version_id
                  join aqua_profiles ap on ap.id = apv.aqua_profile_id
                 where c.farm_id = ?
                   and c.status in ('planned', 'active')
                   and c.start_date <= ?
                   and (c.end_date is null or c.end_date > ?)
                """;
        return jdbc.query(sql, (rs, i) -> new AquaFeedRow(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("profile_code"),
                rs.getString("profile_name"),
                rs.getBoolean("uses_feed"),
                rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class),
                rs.getBigDecimal("initial_biomass_kg"),
                rs.getObject("initial_count", Long.class),
                rs.getString("status")),
                farmId, horizonEnd, asOf);
    }

    private List<AquaFeedRow> loadPlannedAquaCohorts(UUID farmId, LocalDate asOf, LocalDate horizonEnd) {
        String sql = """
                select c.id, c.code, ap.code as profile_code, ap.name as profile_name,
                       ap.uses_feed, c.start_date, c.end_date, c.initial_biomass_kg, c.initial_count, c.status
                  from aqua_cohorts c
                  join aqua_profile_versions apv on apv.id = c.aqua_profile_version_id
                  join aqua_profiles ap on ap.id = apv.aqua_profile_id
                 where c.farm_id = ?
                   and c.status = 'planned'
                   and c.start_date between ? and ?
                """;
        return jdbc.query(sql, (rs, i) -> new AquaFeedRow(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("profile_code"),
                rs.getString("profile_name"),
                rs.getBoolean("uses_feed"),
                rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class),
                rs.getBigDecimal("initial_biomass_kg"),
                rs.getObject("initial_count", Long.class),
                rs.getString("status")),
                farmId, asOf, horizonEnd);
    }

    private GrowthConfig loadAquaGrowthConfig(UUID orgId, LocalDate asOf) {
        List<GrowthConfig> rows = jdbc.query(
                "select config::text as cfg, notes from calc_config_versions"
                        + " where module = 'aqua.growth' and version = 1"
                        + " and (organization_id = ? or organization_id is null)"
                        + " and effective_from <= ?"
                        + " order by (organization_id is not null) desc, effective_from desc, created_at desc"
                        + " limit 1",
                (rs, i) -> parseGrowthConfig(rs.getString("cfg"), rs.getString("notes")),
                orgId, asOf);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private GrowthConfig parseGrowthConfig(String json, String notes) {
        boolean placeholder = notes != null && notes.toUpperCase(Locale.ROOT).contains("PLACEHOLDER");
        Map<String, List<GrowthBand>> profiles = new HashMap<>();
        try {
            JsonNode root = mapper.readTree(json);
            JsonNode prof = root.path("profiles");
            if (prof.isObject()) {
                prof.fields().forEachRemaining(entry -> {
                    List<GrowthBand> bands = new ArrayList<>();
                    for (JsonNode b : entry.getValue()) {
                        BigDecimal minG = b.hasNonNull("min_g") ? b.get("min_g").decimalValue() : null;
                        BigDecimal maxG = b.hasNonNull("max_g") ? b.get("max_g").decimalValue() : null;
                        BigDecimal feedPct = b.hasNonNull("feed_pct_bw_day") ? b.get("feed_pct_bw_day").decimalValue() : null;
                        bands.add(new GrowthBand(minG, maxG, feedPct));
                    }
                    profiles.put(entry.getKey().toUpperCase(Locale.ROOT), bands);
                });
            }
        } catch (Exception ignored) {
            return null;
        }
        return new GrowthConfig(profiles, placeholder);
    }

    private List<ReplantRow> loadReplantingPlans(UUID farmId, LocalDate asOf, LocalDate horizonEnd) {
        String sql = """
                with nursery_avail as (
                    select b.id as batch_id,
                           greatest(0, b.initial_seedlings + coalesce(sum(
                               case
                                   when m.movement_type in ('cull', 'mortality', 'transplant_out') then -abs(m.quantity)
                                   else 0
                               end
                           ), 0)) as available_seedlings
                      from nursery_batches b
                      left join nursery_movements m on m.farm_id = b.farm_id and m.batch_id = b.id
                     where b.farm_id = ?
                     group by b.id, b.initial_seedlings
                )
                select rp.id, rp.plan_code, rp.planned_year, rp.target_seedlings,
                       rp.nursery_batch_id, nb.batch_code, na.available_seedlings
                  from replanting_plans rp
                  left join nursery_batches nb on nb.id = rp.nursery_batch_id
                  left join nursery_avail na on na.batch_id = rp.nursery_batch_id
                 where rp.farm_id = ?
                   and rp.status in ('planned', 'approved')
                   and rp.planned_year between ? and ?
                """;
        return jdbc.query(sql, (rs, i) -> new ReplantRow(
                rs.getObject("id", UUID.class),
                rs.getString("plan_code"),
                rs.getInt("planned_year"),
                rs.getInt("target_seedlings"),
                rs.getObject("nursery_batch_id", UUID.class),
                rs.getString("batch_code"),
                rs.getObject("available_seedlings", Integer.class)),
                farmId, farmId, asOf.getYear(), horizonEnd.getYear());
    }

    private List<PlannedBatchRow> loadPlannedCropBatches(UUID farmId, LocalDate asOf, LocalDate horizonEnd) {
        String sql = """
                select bt.id, coalesce(z.name, z.code, bt.zone_id::text) || ' (' || bt.start_date::text || ')' as label,
                       bt.start_date
                  from batches bt
                  join zones z on z.id = bt.zone_id
                 where bt.farm_id = ?
                   and bt.status = 'planned'
                   and bt.start_date between ? and ?
                 order by bt.start_date asc
                """;
        return jdbc.query(sql, (rs, i) -> new PlannedBatchRow(
                rs.getObject("id", UUID.class),
                rs.getString("label"),
                rs.getObject("start_date", LocalDate.class)),
                farmId, asOf, horizonEnd);
    }
}
