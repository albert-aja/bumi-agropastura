package com.bumi.agropastura.plantation;

import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.plantation.HarvestRoundPlannerMath.BlockPlanInput;
import com.bumi.agropastura.plantation.HarvestRoundPlannerMath.PlannerConfig;
import com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanDto;
import com.bumi.agropastura.platform.ConfigResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Read-only deterministic harvest round planner service. Zero writes or work-order creation. */
@Service
@RequiredArgsConstructor
public class HarvestRoundPlannerService {

    static final String CONFIG_MODULE = "plantation.harvest_planner";
    private static final int DEFAULT_TARGET_ROTATION_DAYS = 10;
    private static final BigDecimal DEFAULT_KG_PER_HARVESTER_DAY = BigDecimal.valueOf(1500);
    private static final BigDecimal DEFAULT_TRUCK_CAPACITY_KG = BigDecimal.valueOf(8000);
    private static final int RECENT_LOOKBACK_DAYS = 90;
    private static final BigDecimal TEN_THOUSAND = BigDecimal.valueOf(10_000);

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final ConfigResolver configResolver;

    public HarvestPlanDto plan(UUID farmId, LocalDate requestedAsOf) {
        Farm farm = farms.selectById(farmId);
        ZoneId tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                ? ZoneId.of(farm.getTimezone())
                : ZoneId.of("Asia/Jakarta");
        LocalDate asOf = requestedAsOf != null ? requestedAsOf : LocalDate.now(tz);
        UUID orgId = farm != null ? farm.getOrganizationId() : null;

        PlannerConfig config = resolveConfig(asOf, orgId);

        Map<UUID, LocalDate> lastHarvestDates = new HashMap<>();
        jdbc.query(
                "select block_id, max(harvest_date) as last_date"
                        + " from current_palm_harvest_entries"
                        + " where farm_id = ? and harvest_date <= ?"
                        + " group by block_id",
                rs -> {
                    lastHarvestDates.put(
                            rs.getObject("block_id", UUID.class),
                            rs.getObject("last_date", LocalDate.class));
                },
                farmId, Date.valueOf(asOf));

        LocalDate lookbackStart = asOf.minusDays(RECENT_LOOKBACK_DAYS - 1L);
        Map<UUID, RecentYieldRow> recentYields = new HashMap<>();
        jdbc.query(
                "select block_id,"
                        + " count(distinct harvest_date)::int as round_count,"
                        + " sum(total_weight_kg) as weighed_kg"
                        + " from current_palm_harvest_entries"
                        + " where farm_id = ?"
                        + " and harvest_date between ? and ?"
                        + " and total_weight_kg is not null"
                        + " group by block_id",
                rs -> {
                    recentYields.put(
                            rs.getObject("block_id", UUID.class),
                            new RecentYieldRow(
                                    rs.getInt("round_count"),
                                    rs.getBigDecimal("weighed_kg")));
                },
                farmId, Date.valueOf(lookbackStart), Date.valueOf(asOf));

        List<BlockPlanInput> inputs = new ArrayList<>();
        jdbc.query(
                "select b.id, b.code, b.name, b.area_m2, b.target_rotation_days,"
                        + " cbc.effective_palm_count as palm_count"
                        + " from blocks b"
                        + " left join current_block_palm_counts cbc"
                        + "   on cbc.block_id = b.id and cbc.farm_id = b.farm_id"
                        + " where b.farm_id = ? and b.is_active = true"
                        + " order by b.code",
                rs -> {
                    UUID blockId = rs.getObject("id", UUID.class);
                    BigDecimal areaM2 = rs.getBigDecimal("area_m2");
                    BigDecimal areaHa = (areaM2 != null && areaM2.signum() > 0)
                            ? areaM2.divide(TEN_THOUSAND, 4, RoundingMode.HALF_UP)
                            : null;
                    Integer palmCount = (Integer) rs.getObject("palm_count");
                    Integer blockTarget = (Integer) rs.getObject("target_rotation_days");
                    RecentYieldRow recent = recentYields.get(blockId);

                    BigDecimal avgRoundKg = null;
                    if (recent != null && recent.roundCount() > 0 && recent.weighedKg() != null && recent.weighedKg().signum() > 0) {
                        avgRoundKg = recent.weighedKg().divide(
                                BigDecimal.valueOf(recent.roundCount()), 4, RoundingMode.HALF_UP);
                    }
                    BigDecimal recentYieldKgPerHa = (avgRoundKg != null && areaHa != null && areaHa.signum() > 0)
                            ? avgRoundKg.divide(areaHa, 4, RoundingMode.HALF_UP)
                            : null;
                    BigDecimal recentYieldKgPerPalm = (avgRoundKg != null && palmCount != null && palmCount > 0)
                            ? avgRoundKg.divide(BigDecimal.valueOf(palmCount), 4, RoundingMode.HALF_UP)
                            : null;

                    inputs.add(new BlockPlanInput(
                            blockId,
                            rs.getString("code"),
                            rs.getString("name"),
                            lastHarvestDates.get(blockId),
                            blockTarget,
                            areaHa,
                            palmCount,
                            recentYieldKgPerHa,
                            recentYieldKgPerPalm));
                },
                farmId);

        return HarvestRoundPlannerMath.plan(asOf, inputs, config);
    }

    private PlannerConfig resolveConfig(LocalDate asOf, UUID orgId) {
        Optional<CalcConfigVersion> opt = configResolver.resolveOptional(CONFIG_MODULE, asOf, orgId);
        if (opt.isEmpty() || opt.get().getConfig() == null) {
            return new PlannerConfig(
                    DEFAULT_TARGET_ROTATION_DAYS,
                    DEFAULT_KG_PER_HARVESTER_DAY,
                    DEFAULT_TRUCK_CAPACITY_KG,
                    "fallback_default",
                    true);
        }
        CalcConfigVersion row = opt.get();
        Map<String, Object> cfg = row.getConfig();
        int targetRotationDays = intConfig(cfg, "target_rotation_days", DEFAULT_TARGET_ROTATION_DAYS);
        BigDecimal kgPerHarvesterDay = decimalConfig(cfg, "kg_per_harvester_day", DEFAULT_KG_PER_HARVESTER_DAY);
        BigDecimal truckCapacityKg = decimalConfig(cfg, "truck_capacity_kg", DEFAULT_TRUCK_CAPACITY_KG);
        String source = row.getOrganizationId() != null ? "org_override" : "global_default";
        boolean isPlaceholder = row.getNotes() != null
                && row.getNotes().toUpperCase(Locale.ROOT).contains("PLACEHOLDER");
        return new PlannerConfig(targetRotationDays, kgPerHarvesterDay, truckCapacityKg, source, isPlaceholder);
    }

    private static int intConfig(Map<String, Object> cfg, String key, int fallback) {
        Object val = cfg.get(key);
        if (val instanceof Number n) {
            int parsed = n.intValue();
            return parsed > 0 ? parsed : fallback;
        }
        return fallback;
    }

    private static BigDecimal decimalConfig(Map<String, Object> cfg, String key, BigDecimal fallback) {
        Object val = cfg.get(key);
        if (val instanceof BigDecimal bd) {
            return bd.signum() > 0 ? bd : fallback;
        }
        if (val instanceof Number n) {
            BigDecimal bd = BigDecimal.valueOf(n.doubleValue());
            return bd.signum() > 0 ? bd : fallback;
        }
        return fallback;
    }

    private record RecentYieldRow(int roundCount, BigDecimal weighedKg) {
    }
}
