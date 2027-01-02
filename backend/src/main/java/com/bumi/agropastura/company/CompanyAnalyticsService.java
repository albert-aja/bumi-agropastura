package com.bumi.agropastura.company;

import com.bumi.agropastura.company.CompanyAnalyticsDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.finance.FinanceDtos.FinanceMarginSummaryDto;
import com.bumi.agropastura.finance.FinanceService;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * H6 Whole Company analytics service (Slices 17-20).
 * Read-only aggregations & stateless what-if projections built on existing H1-H5 tables.
 * No new SQL migrations; missing costs and zero-output denominators stay null.
 */
@Service
@RequiredArgsConstructor
public class CompanyAnalyticsService {

    private static final int MAX_RANGE_DAYS = 730;
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal THOUSAND = new BigDecimal("1000");

    private final JdbcTemplate jdbc;
    private final FinanceService finance;
    private final ModuleConfigService modules;

    record WhatIfCalc(
            BigDecimal baselineKnownCost,
            BigDecimal baselineTotalCost,
            BigDecimal baselineMargin,
            BigDecimal projectedIncome,
            BigDecimal projectedWaterCost,
            BigDecimal projectedFeedCost,
            BigDecimal projectedKnownCost,
            BigDecimal projectedTotalCost,
            BigDecimal projectedMargin,
            BigDecimal incomeDelta,
            BigDecimal knownCostDelta,
            BigDecimal marginDelta
    ) {}

    public record RiskEval(boolean sufficientHistory, int riskScore, String riskLevel, List<String> reasonCodes) {}

    record SustainabilityIntensities(
            BigDecimal waterM3PerTonne,
            BigDecimal purchasedNutrientKgPerTonne,
            BigDecimal reusedNutrientKgPerTonne,
            BigDecimal circularReuseKgPerTonne,
            BigDecimal nutrientReuseSharePct
    ) {}

    // --------------------------------------------------------- Pure math helpers (offline-tested)

    static BigDecimal pctDelta(BigDecimal base, BigDecimal next) {
        if (base == null || next == null || base.signum() == 0) return null;
        return next.subtract(base)
                .multiply(HUNDRED)
                .divide(base.abs(), 1, RoundingMode.HALF_UP);
    }

    static BigDecimal perUnit(BigDecimal numerator, BigDecimal denominator) {
        if (numerator == null || denominator == null || denominator.signum() <= 0) return null;
        return numerator.divide(denominator, 2, RoundingMode.HALF_UP);
    }

    static WhatIfCalc simulateWhatIf(
            BigDecimal baseIncome,
            BigDecimal baseWater,
            BigDecimal baseFeed,
            BigDecimal baseOther,
            boolean incomplete,
            BigDecimal waterPct,
            BigDecimal feedPct,
            BigDecimal pricePct,
            BigDecimal yieldPct) {
        BigDecimal income = nz(baseIncome);
        BigDecimal water = nz(baseWater);
        BigDecimal feed = nz(baseFeed);
        BigDecimal other = nz(baseOther);
        BigDecimal baseKnown = scale2(water.add(feed).add(other));
        BigDecimal baseTotal = incomplete ? null : baseKnown;
        BigDecimal baseMargin = incomplete ? null : scale2(income.subtract(baseTotal));

        BigDecimal waterFactor = BigDecimal.ONE.add(nz(waterPct).divide(HUNDRED, 6, RoundingMode.HALF_UP));
        BigDecimal feedFactor = BigDecimal.ONE.add(nz(feedPct).divide(HUNDRED, 6, RoundingMode.HALF_UP));
        BigDecimal priceFactor = BigDecimal.ONE.add(nz(pricePct).divide(HUNDRED, 6, RoundingMode.HALF_UP));
        BigDecimal yieldFactor = BigDecimal.ONE.add(nz(yieldPct).divide(HUNDRED, 6, RoundingMode.HALF_UP));

        BigDecimal projIncome = scale2(income.multiply(priceFactor).multiply(yieldFactor));
        BigDecimal projWater = scale2(water.multiply(waterFactor));
        BigDecimal projFeed = scale2(feed.multiply(feedFactor));
        BigDecimal projKnown = scale2(projWater.add(projFeed).add(other));
        BigDecimal projTotal = incomplete ? null : projKnown;
        BigDecimal projMargin = incomplete ? null : scale2(projIncome.subtract(projTotal));

        return new WhatIfCalc(
                baseKnown,
                baseTotal,
                baseMargin,
                projIncome,
                projWater,
                projFeed,
                projKnown,
                projTotal,
                projMargin,
                scale2(projIncome.subtract(income)),
                scale2(projKnown.subtract(baseKnown)),
                incomplete ? null : scale2(projMargin.subtract(baseMargin)));
    }

    public static RiskEval scoreMachineRisk(
            int logCount,
            int spanDays,
            BigDecimal hoursInWindow,
            int breakdownCount,
            BigDecimal estimatedDowntimeHours,
            Integer daysSinceLastMaintenance,
            boolean currentlyDown) {
        return scoreMachineRisk(logCount, spanDays, hoursInWindow, breakdownCount, estimatedDowntimeHours,
                daysSinceLastMaintenance, currentlyDown,
                com.bumi.agropastura.settings.RuntimeCalcConfig.MachineRiskConfig.DEFAULT);
    }

    public static RiskEval scoreMachineRisk(
            int logCount,
            int spanDays,
            BigDecimal hoursInWindow,
            int breakdownCount,
            BigDecimal estimatedDowntimeHours,
            Integer daysSinceLastMaintenance,
            boolean currentlyDown,
            com.bumi.agropastura.settings.RuntimeCalcConfig.MachineRiskConfig cfg) {
        boolean sufficient = logCount >= cfg.minLogs() && spanDays >= cfg.minSpanDays();
        if (!sufficient && !currentlyDown) {
            return new RiskEval(false, 0, "insufficient_data", List.of("INSUFFICIENT_HISTORY"));
        }

        int score = 0;
        List<String> reasons = new ArrayList<>();
        if (currentlyDown) {
            score += cfg.currentlyDownScore();
            reasons.add("CURRENTLY_DOWN");
        }
        if (breakdownCount >= cfg.breakdownHighCount()) {
            score += cfg.breakdownHighScore();
            reasons.add("FREQUENT_BREAKDOWNS");
        } else if (breakdownCount >= cfg.breakdownMedCount()) {
            score += cfg.breakdownMedScore();
            reasons.add("FREQUENT_BREAKDOWNS");
        }
        BigDecimal down = nz(estimatedDowntimeHours);
        if (down.compareTo(BigDecimal.valueOf(cfg.downtimeHighHours())) >= 0) {
            score += cfg.downtimeHighScore();
            reasons.add("HIGH_DOWNTIME");
        } else if (down.compareTo(BigDecimal.valueOf(cfg.downtimeMedHours())) >= 0) {
            score += cfg.downtimeMedScore();
            reasons.add("HIGH_DOWNTIME");
        }
        if (sufficient && (daysSinceLastMaintenance == null || daysSinceLastMaintenance > cfg.overdueHighDays())) {
            score += cfg.overdueHighScore();
            reasons.add("OVERDUE_MAINTENANCE");
        } else if (sufficient && daysSinceLastMaintenance > cfg.overdueMedDays()) {
            score += cfg.overdueMedScore();
            reasons.add("OVERDUE_MAINTENANCE");
        }
        if (nz(hoursInWindow).compareTo(BigDecimal.valueOf(cfg.usageHighHours())) >= 0) {
            score += cfg.usageHighScore();
            reasons.add("HIGH_USAGE_HOURS");
        }

        int capped = Math.min(100, score);
        String level = capped >= cfg.levelHighScore() ? "high" : capped >= cfg.levelMedScore() ? "medium" : "low";
        return new RiskEval(sufficient, capped, level, reasons);
    }

    static SustainabilityIntensities computeSustainabilityIntensities(
            BigDecimal outputTonnes,
            BigDecimal waterM3,
            BigDecimal purchasedNpkKg,
            BigDecimal reusedNpkKg,
            BigDecimal circularReuseKg) {
        BigDecimal totalNutrient = nz(purchasedNpkKg).add(nz(reusedNpkKg));
        BigDecimal sharePct = totalNutrient.signum() > 0
                ? nz(reusedNpkKg).multiply(HUNDRED).divide(totalNutrient, 1, RoundingMode.HALF_UP)
                : null;
        return new SustainabilityIntensities(
                perUnit(waterM3, outputTonnes),
                perUnit(purchasedNpkKg, outputTonnes),
                perUnit(reusedNpkKg, outputTonnes),
                perUnit(circularReuseKg, outputTonnes),
                sharePct);
    }

    // --------------------------------------------------------- Slice 17: Season Comparison

    public SeasonComparisonDto seasonComparison(
            UUID orgId, List<Farm> farms,
            LocalDate aFrom, LocalDate aTo,
            LocalDate bFrom, LocalDate bTo) {
        validateRange(aFrom, aTo);
        validateRange(bFrom, bTo);
        boolean agEnabled = modules.isEnabled(orgId, "ag_business");
        String currency = "IDR";

        List<FarmSeasonComparisonDto> rows = new ArrayList<>();
        int aLots = 0, bLots = 0;
        BigDecimal aYield = BigDecimal.ZERO, bYield = BigDecimal.ZERO;
        BigDecimal aIncome = BigDecimal.ZERO, bIncome = BigDecimal.ZERO;
        BigDecimal aKnown = BigDecimal.ZERO, bKnown = BigDecimal.ZERO;
        boolean aInc = !agEnabled, bInc = !agEnabled;

        for (Farm f : farms) {
            SeasonMetricsDto ma = farmSeasonMetrics(f.getId(), orgId, agEnabled, aFrom, aTo).metrics();
            FarmSeason seasonB = farmSeasonMetrics(f.getId(), orgId, agEnabled, bFrom, bTo);
            SeasonMetricsDto mb = seasonB.metrics();
            if (seasonB.currency() != null) currency = seasonB.currency();
            aLots += ma.lotCount();
            bLots += mb.lotCount();
            aYield = aYield.add(nz(ma.yieldKg()));
            bYield = bYield.add(nz(mb.yieldKg()));
            aIncome = aIncome.add(nz(ma.incomeIdr()));
            bIncome = bIncome.add(nz(mb.incomeIdr()));
            aKnown = aKnown.add(nz(ma.knownCostIdr()));
            bKnown = bKnown.add(nz(mb.knownCostIdr()));
            if (ma.incomplete()) aInc = true;
            if (mb.incomplete()) bInc = true;

            rows.add(new FarmSeasonComparisonDto(
                    f.getId(), f.getCode(), f.getName(), ma, mb,
                    pctDelta(ma.yieldKg(), mb.yieldKg()),
                    pctDelta(ma.totalCostIdr(), mb.totalCostIdr()),
                    (ma.marginIdr() == null || mb.marginIdr() == null) ? null : scale2(mb.marginIdr().subtract(ma.marginIdr()))));
        }

        SeasonMetricsDto orgA = buildMetrics(aFrom, aTo, aLots, aYield, agEnabled ? aIncome : null, agEnabled ? aKnown : null, aInc);
        SeasonMetricsDto orgB = buildMetrics(bFrom, bTo, bLots, bYield, agEnabled ? bIncome : null, agEnabled ? bKnown : null, bInc);
        return new SeasonComparisonDto(
                orgId, currency, orgA, orgB,
                pctDelta(orgA.yieldKg(), orgB.yieldKg()),
                pctDelta(orgA.totalCostIdr(), orgB.totalCostIdr()),
                (orgA.marginIdr() == null || orgB.marginIdr() == null) ? null : scale2(orgB.marginIdr().subtract(orgA.marginIdr())),
                rows);
    }

    /** {@code currency} is null when ag_business is off and no margin summary was computed. */
    private record FarmSeason(SeasonMetricsDto metrics, String currency) {}

    private FarmSeason farmSeasonMetrics(UUID farmId, UUID orgId, boolean agEnabled, LocalDate from, LocalDate to) {
        Map<String, Object> lotStats = jdbc.queryForMap("""
                select count(*) as n, coalesce(sum(weight_kg), 0) as kg
                from trace_lots
                where farm_id = ? and voided_at is null and harvested_on between ? and ?
                """, farmId, Date.valueOf(from), Date.valueOf(to));
        int lots = ((Number) lotStats.get("n")).intValue();
        BigDecimal kg = scale2((BigDecimal) lotStats.get("kg"));
        if (!agEnabled) {
            return new FarmSeason(buildMetrics(from, to, lots, kg, null, null, true), null);
        }
        FinanceMarginSummaryDto ms = finance.marginSummary(farmId, orgId, from, to);
        return new FarmSeason(
                buildMetrics(from, to, lots, kg, ms.totalIncomeIdr(), ms.knownTotalCostIdr(), ms.incomplete()),
                ms.currency());
    }

    private SeasonMetricsDto buildMetrics(LocalDate from, LocalDate to, int lotCount, BigDecimal yieldKg,
                                          BigDecimal income, BigDecimal knownCost, boolean incomplete) {
        BigDecimal y = scale2(yieldKg);
        BigDecimal inc = income == null ? null : scale2(income);
        BigDecimal known = knownCost == null ? null : scale2(knownCost);
        BigDecimal total = (incomplete || known == null) ? null : known;
        BigDecimal margin = (incomplete || inc == null || total == null) ? null : scale2(inc.subtract(total));
        return new SeasonMetricsDto(
                from, to, lotCount, y, inc, known, total, margin,
                perUnit(total, y), perUnit(margin, y), incomplete);
    }

    // --------------------------------------------------------- Slice 18: What-If Planning

    public WhatIfResultDto whatIf(UUID orgId, List<Farm> farms, WhatIfRequest req) {
        validateRange(req.from(), req.to());
        String currency = "IDR";
        BigDecimal totalIncome = BigDecimal.ZERO;
        BigDecimal totalWater = BigDecimal.ZERO;
        BigDecimal totalFeed = BigDecimal.ZERO;
        BigDecimal totalOther = BigDecimal.ZERO;
        boolean incomplete = false;
        LinkedHashSet<String> reasons = new LinkedHashSet<>();

        Map<UUID, Map<String, BigDecimal>> expenses = expensesByFarm(farms, req.from(), req.to());

        for (Farm f : farms) {
            FinanceMarginSummaryDto ms = finance.marginSummary(f.getId(), orgId, req.from(), req.to());
            currency = ms.currency();
            totalIncome = totalIncome.add(nz(ms.totalIncomeIdr()));
            if (ms.incomplete()) {
                incomplete = true;
                reasons.addAll(ms.missingReasons());
            }

            Map<String, BigDecimal> own = expenses.getOrDefault(f.getId(), Map.of());
            BigDecimal waterExp = own.getOrDefault("utilities", BigDecimal.ZERO);
            BigDecimal feedExp = own.getOrDefault("feed", BigDecimal.ZERO);
            BigDecimal otherExp = nz(ms.knownTotalCostIdr()).subtract(waterExp).subtract(feedExp);
            if (otherExp.signum() < 0) otherExp = BigDecimal.ZERO;

            totalWater = totalWater.add(waterExp);
            totalFeed = totalFeed.add(feedExp);
            totalOther = totalOther.add(otherExp);
        }

        WhatIfCalc calc = simulateWhatIf(
                totalIncome, totalWater, totalFeed, totalOther, incomplete,
                req.waterCostDeltaPct(), req.feedCostDeltaPct(), req.priceDeltaPct(), req.yieldDeltaPct());

        return new WhatIfResultDto(
                req.from(), req.to(), currency, farms.size(), incomplete, List.copyOf(reasons),
                scale2(totalIncome), scale2(totalWater), scale2(totalFeed), scale2(totalOther),
                calc.baselineKnownCost(), calc.baselineTotalCost(), calc.baselineMargin(),
                calc.projectedIncome(), calc.projectedWaterCost(), calc.projectedFeedCost(), scale2(totalOther),
                calc.projectedKnownCost(), calc.projectedTotalCost(), calc.projectedMargin(),
                calc.incomeDelta(), calc.knownCostDelta(), calc.marginDelta());
    }

    /** Utility and feed expense of every farm in one query: farm id to category to amount. */
    private Map<UUID, Map<String, BigDecimal>> expensesByFarm(List<Farm> farms, LocalDate from, LocalDate to) {
        Map<UUID, Map<String, BigDecimal>> out = new HashMap<>();
        if (farms.isEmpty()) return out;
        List<Object> args = new ArrayList<>(farms.size() + 2);
        farms.forEach(f -> args.add(f.getId()));
        args.add(Date.valueOf(from));
        args.add(Date.valueOf(to));
        jdbc.query("select farm_id, category, coalesce(sum(amount_idr), 0) as total from current_farm_expenses"
                        + " where farm_id in (" + String.join(",", Collections.nCopies(farms.size(), "?")) + ")"
                        + " and expense_date between ? and ? and category in ('utilities', 'feed')"
                        + " group by farm_id, category",
                rs -> {
                    out.computeIfAbsent(rs.getObject("farm_id", UUID.class), k -> new HashMap<>())
                            .put(rs.getString("category"), rs.getBigDecimal("total"));
                }, args.toArray());
        return out;
    }

    // --------------------------------------------------------- Slice 19: Machine Failure Warning

    public MachineRiskReportDto machineRisk(UUID farmId, LocalDate asOf, int lookbackDays) {
        if (lookbackDays < 30 || lookbackDays > 1095) {
            throw new IllegalArgumentException("lookbackDays must be between 30 and 1095");
        }
        LocalDate fromDate = asOf.minusDays(lookbackDays);
        Instant winStart = fromDate.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant winEnd = asOf.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);

        List<Map<String, Object>> units = jdbc.queryForList("""
                select id, code, name, category, location, initial_hours
                  from equipment
                 where farm_id = ? and not retired
                 order by code
                """, farmId);

        com.bumi.agropastura.settings.RuntimeCalcConfig.MachineRiskConfig riskCfg = resolveMachineRiskConfig(farmId, asOf);
        // Batch all equipment logs for the window in a single query instead of N+1 per machine.
        Map<UUID, List<Map<String, Object>>> logsByEquipment = new HashMap<>();
        if (!units.isEmpty()) {
            jdbc.queryForList("""
                    select equipment_id, log_type, engine_hours, back_in_service, observed_at
                      from equipment_logs
                     where farm_id = ?
                       and observed_at >= ? and observed_at < ?
                     order by equipment_id, observed_at asc, created_at asc
                    """, farmId, Timestamp.from(winStart), Timestamp.from(winEnd))
                    .forEach(row -> logsByEquipment
                            .computeIfAbsent((UUID) row.get("equipment_id"), k -> new ArrayList<>())
                            .add(row));
        }

        List<MachineRiskItemDto> items = new ArrayList<>();
        int highCount = 0, medCount = 0, downCount = 0, insuffCount = 0;

        for (Map<String, Object> u : units) {
            UUID eqId = (UUID) u.get("id");
            BigDecimal initialHours = nz((BigDecimal) u.get("initial_hours"));
            List<Map<String, Object>> logs = logsByEquipment.getOrDefault(eqId, List.of());

            int logCount = logs.size();
            int spanDays = 0;
            if (logCount >= 2) {
                Instant first = ((Timestamp) logs.get(0).get("observed_at")).toInstant();
                Instant last = ((Timestamp) logs.get(logCount - 1).get("observed_at")).toInstant();
                spanDays = (int) ChronoUnit.DAYS.between(first, last);
            }

            BigDecimal minHours = null, maxHours = null;
            int breakdowns = 0, repairs = 0, maints = 0;
            Instant openBreakdownAt = null;
            double downtimeHours = 0.0;
            Instant lastMaintAt = null;
            boolean currentlyDown = false;

            for (Map<String, Object> l : logs) {
                String type = (String) l.get("log_type");
                Instant at = ((Timestamp) l.get("observed_at")).toInstant();
                BigDecimal hrs = (BigDecimal) l.get("engine_hours");
                boolean backInService = Boolean.TRUE.equals(l.get("back_in_service"));

                if (hrs != null) {
                    if (minHours == null || hrs.compareTo(minHours) < 0) minHours = hrs;
                    if (maxHours == null || hrs.compareTo(maxHours) > 0) maxHours = hrs;
                }
                switch (type) {
                    case "breakdown" -> {
                        breakdowns++;
                        if (openBreakdownAt == null) openBreakdownAt = at;
                        currentlyDown = !backInService;
                        if (backInService) {
                            openBreakdownAt = null;
                        }
                    }
                    case "repair" -> {
                        repairs++;
                        if (backInService && openBreakdownAt != null) {
                            downtimeHours += Math.max(0.0, Duration.between(openBreakdownAt, at).toMinutes() / 60.0);
                            openBreakdownAt = null;
                            currentlyDown = false;
                        } else if (backInService) {
                            currentlyDown = false;
                        }
                    }
                    case "maintenance" -> {
                        maints++;
                        lastMaintAt = at;
                    }
                    default -> { /* hours, fuel */ }
                }
            }
            if (currentlyDown && openBreakdownAt != null) {
                downtimeHours += Math.max(0.0, Duration.between(openBreakdownAt, winEnd).toMinutes() / 60.0);
            }

            BigDecimal latestHours = maxHours != null ? maxHours : initialHours;
            BigDecimal hoursInWindow = (minHours != null && maxHours != null)
                    ? maxHours.subtract(minHours).max(BigDecimal.ZERO)
                    : BigDecimal.ZERO;
            BigDecimal downBd = BigDecimal.valueOf(downtimeHours).setScale(1, RoundingMode.HALF_UP);
            Integer daysSinceMaint = lastMaintAt == null ? null
                    : (int) Math.max(0, ChronoUnit.DAYS.between(lastMaintAt.atZone(ZoneOffset.UTC).toLocalDate(), asOf));

            RiskEval eval = scoreMachineRisk(logCount, spanDays, hoursInWindow, breakdowns, downBd, daysSinceMaint, currentlyDown, riskCfg);
            if (currentlyDown) downCount++;
            switch (eval.riskLevel()) {
                case "high" -> highCount++;
                case "medium" -> medCount++;
                case "insufficient_data" -> insuffCount++;
                default -> { /* low */ }
            }

            items.add(new MachineRiskItemDto(
                    eqId, (String) u.get("code"), (String) u.get("name"),
                    (String) u.get("category"), (String) u.get("location"),
                    logCount, spanDays, eval.sufficientHistory(),
                    latestHours.setScale(1, RoundingMode.HALF_UP),
                    hoursInWindow.setScale(1, RoundingMode.HALF_UP),
                    breakdowns, repairs, maints, currentlyDown, downBd,
                    daysSinceMaint, eval.riskScore(), eval.riskLevel(), eval.reasonCodes()));
        }

        items.sort(Comparator.comparing(MachineRiskItemDto::currentlyDown).reversed()
                .thenComparing(Comparator.comparingInt(MachineRiskItemDto::riskScore).reversed())
                .thenComparing(MachineRiskItemDto::code));

        return new MachineRiskReportDto(
                farmId, asOf, lookbackDays, items.size(),
                highCount, medCount, downCount, insuffCount, items);
    }

    public List<MachineRiskItemDto> highRiskMachinePrompts(UUID farmId, LocalDate asOf) {
        return machineRisk(farmId, asOf, 365).machines().stream()
                .filter(m -> "high".equals(m.riskLevel()) || m.currentlyDown())
                .toList();
    }

    private com.bumi.agropastura.settings.RuntimeCalcConfig.MachineRiskConfig resolveMachineRiskConfig(UUID farmId, LocalDate asOf) {
        try {
            List<String> rows = jdbc.queryForList("""
                    select c.config::text
                      from calc_config_versions c
                      join farms f on f.id = ?
                     where c.module = 'company.machine_risk'
                       and c.effective_from <= ?
                       and (c.organization_id is null or c.organization_id = f.organization_id)
                     order by c.effective_from desc, c.organization_id nulls last, c.version desc
                     limit 1
                    """, String.class, farmId, Date.valueOf(asOf));
            if (rows.isEmpty()) return com.bumi.agropastura.settings.RuntimeCalcConfig.MachineRiskConfig.DEFAULT;
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            Map<String, Object> map = mapper.readValue(rows.get(0),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
            return com.bumi.agropastura.settings.RuntimeCalcConfig.parseMachineRisk(map);
        } catch (Exception e) {
            return com.bumi.agropastura.settings.RuntimeCalcConfig.MachineRiskConfig.DEFAULT;
        }
    }

    // --------------------------------------------------------- Slice 20: Sustainability Report

    public SustainabilityReportDto sustainability(UUID orgId, List<Farm> farms, LocalDate from, LocalDate to) {
        validateRange(from, to);
        List<FarmSustainabilityDto> rows = new ArrayList<>();
        BigDecimal totalOutT = BigDecimal.ZERO;
        BigDecimal totalWaterM3 = BigDecimal.ZERO;
        BigDecimal totalPurchased = BigDecimal.ZERO;
        BigDecimal totalReused = BigDecimal.ZERO;
        BigDecimal totalCircularKg = BigDecimal.ZERO;
        int totalTransfers = 0;
        boolean anyInc = false;

        for (Farm f : farms) {
            FarmSustainabilityDto row = farmSustainability(f, from, to);
            rows.add(row);
            totalOutT = totalOutT.add(nz(row.outputTonnes()));
            totalWaterM3 = totalWaterM3.add(nz(row.waterAppliedM3()));
            totalPurchased = totalPurchased.add(nz(row.purchasedNutrientKg()));
            totalReused = totalReused.add(nz(row.reusedNutrientKg()));
            totalCircularKg = totalCircularKg.add(nz(row.circularReuseKg()));
            totalTransfers += row.circularTransferCount();
            if (row.incomplete()) anyInc = true;
        }

        SustainabilityIntensities orgInt = computeSustainabilityIntensities(
                totalOutT,
                totalWaterM3.signum() > 0 ? totalWaterM3 : null,
                totalPurchased, totalReused, totalCircularKg);

        return new SustainabilityReportDto(
                orgId, from, to, farms.size(),
                scale2(totalOutT), scale2(totalWaterM3),
                scale2(totalPurchased), scale2(totalReused), scale2(totalCircularKg),
                totalTransfers,
                orgInt.waterM3PerTonne(), orgInt.purchasedNutrientKgPerTonne(),
                orgInt.reusedNutrientKgPerTonne(), orgInt.circularReuseKgPerTonne(),
                orgInt.nutrientReuseSharePct(), anyInc, rows);
    }

    private FarmSustainabilityDto farmSustainability(Farm f, LocalDate from, LocalDate to) {
        UUID farmId = f.getId();
        Date dFrom = Date.valueOf(from);
        Date dTo = Date.valueOf(to);

        BigDecimal outputKg = nz(jdbc.queryForObject("""
                select coalesce(sum(weight_kg), 0) from trace_lots
                 where farm_id = ? and voided_at is null and harvested_on between ? and ?
                """, BigDecimal.class, farmId, dFrom, dTo));
        BigDecimal outputTonnes = outputKg.divide(THOUSAND, 3, RoundingMode.HALF_UP);

        BigDecimal waterL = nz(jdbc.queryForObject("""
                select coalesce(sum(volume_l), 0) from irrigation_events
                 where farm_id = ? and not is_voided and event_date between ? and ?
                """, BigDecimal.class, farmId, dFrom, dTo));
        BigDecimal waterM3 = waterL.divide(THOUSAND, 2, RoundingMode.HALF_UP);

        BigDecimal purchasedNpk = nz(jdbc.queryForObject("""
                select coalesce(sum(e.n_kg + e.p_kg + e.k_kg), 0)
                  from block_nutrient_entries e
                 where e.farm_id = ? and e.kind = 'purchased_input'
                   and e.entry_date between ? and ?
                   and not exists (select 1 from block_nutrient_entries v where v.voids_entry_id = e.id)
                """, BigDecimal.class, farmId, dFrom, dTo));

        BigDecimal reusedNpk = nz(jdbc.queryForObject("""
                select coalesce(sum(n_kg + p_kg + k_kg), 0)
                  from fertilizer_nutrient_credits
                 where farm_id = ? and credit_date between ? and ?
                """, BigDecimal.class, farmId, dFrom, dTo));

        Map<String, Object> circular = jdbc.queryForMap("""
                select count(*) as n,
                       coalesce(sum(case when uom_code = 't' then quantity * 1000
                                         when uom_code = 'kg' then quantity
                                         else 0 end), 0) as kg
                  from current_internal_transfers
                 where farm_id = ?
                   and transfer_date between ? and ?
                   and transfer_kind in ('manure_to_soil', 'residue_to_feed', 'byproduct_to_feed')
                """, farmId, dFrom, dTo);
        int transferCount = ((Number) circular.get("n")).intValue();
        BigDecimal circularKg = nz((BigDecimal) circular.get("kg"));

        List<String> notes = new ArrayList<>();
        boolean incomplete = false;
        if (outputTonnes.signum() <= 0) {
            incomplete = true;
            notes.add("NO_WEIGHED_OUTPUT");
        }
        if (waterM3.signum() == 0) {
            notes.add("NO_IRRIGATION_VOLUME");
        }
        if (purchasedNpk.signum() == 0 && reusedNpk.signum() == 0) {
            notes.add("NO_NUTRIENT_RECORDS");
        }

        SustainabilityIntensities ints = computeSustainabilityIntensities(
                outputTonnes,
                waterM3.signum() > 0 ? waterM3 : null,
                purchasedNpk, reusedNpk, circularKg);

        return new FarmSustainabilityDto(
                farmId, f.getCode(), f.getName(),
                outputTonnes.setScale(2, RoundingMode.HALF_UP),
                waterM3, scale2(purchasedNpk), scale2(reusedNpk), scale2(circularKg),
                transferCount,
                ints.waterM3PerTonne(), ints.purchasedNutrientKgPerTonne(),
                ints.reusedNutrientKgPerTonne(), ints.circularReuseKgPerTonne(),
                ints.nutrientReuseSharePct(), incomplete, notes);
    }

    // --------------------------------------------------------- Helpers

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) throw new IllegalArgumentException("from and to dates are required");
        if (to.isBefore(from)) throw new IllegalArgumentException("to must be >= from");
        if (ChronoUnit.DAYS.between(from, to) > MAX_RANGE_DAYS) {
            throw new IllegalArgumentException("date range cannot exceed " + MAX_RANGE_DAYS + " days");
        }
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal scale2(BigDecimal v) {
        return nz(v).setScale(2, RoundingMode.HALF_UP);
    }
}
