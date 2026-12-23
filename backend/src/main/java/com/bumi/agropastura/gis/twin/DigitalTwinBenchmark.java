package com.bumi.agropastura.gis.twin;

import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinBenchmarkDto;
import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinBenchmarkFarmDto;
import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinStateDto;
import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinZoneDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Pure multi-farm Digital Twin benchmark: per-farm KPIs from twin states, org medians and competition ranks.
 * Missing stays missing: a KPI with a zero denominator or absent inputs is null, never 0 or NaN,
 * and null values are excluded from medians and ranks.
 */
public final class DigitalTwinBenchmark {

    public static final String HIGHER = "higher";
    public static final String LOWER = "lower";
    public static final String INFO = "info";

    /** Per-request cap on farms in one benchmark (reference included): each farm costs a full twin state computation. */
    public static final int MAX_FARMS = 25;

    public static final List<String> KPI_ORDER = List.of(
            "zones", "mappedAreaHa",
            "attentionShare", "watchShare", "optimalShare", "noDataShare",
            "waterStressShare", "meanNdvi", "alertsPer100Ha",
            "hydraulicCoverage", "floraCoverage");

    public static final Map<String, String> KPI_DIRECTION;
    private static final Map<String, Integer> KPI_SCALE;
    private static final Map<String, Integer> MEDIAN_SCALE;

    static {
        Map<String, String> dir = new LinkedHashMap<>();
        Map<String, Integer> scale = new LinkedHashMap<>();
        dir.put("zones", INFO);              scale.put("zones", 0);
        dir.put("mappedAreaHa", INFO);       scale.put("mappedAreaHa", 2);
        dir.put("attentionShare", LOWER);    scale.put("attentionShare", 4);
        dir.put("watchShare", LOWER);        scale.put("watchShare", 4);
        dir.put("optimalShare", HIGHER);     scale.put("optimalShare", 4);
        dir.put("noDataShare", LOWER);       scale.put("noDataShare", 4);
        dir.put("waterStressShare", LOWER);  scale.put("waterStressShare", 4);
        dir.put("meanNdvi", HIGHER);         scale.put("meanNdvi", 3);
        dir.put("alertsPer100Ha", LOWER);    scale.put("alertsPer100Ha", 2);
        dir.put("hydraulicCoverage", HIGHER); scale.put("hydraulicCoverage", 4);
        dir.put("floraCoverage", HIGHER);    scale.put("floraCoverage", 4);
        KPI_DIRECTION = Collections.unmodifiableMap(dir);
        KPI_SCALE = Collections.unmodifiableMap(scale);
        Map<String, Integer> medianScale = new LinkedHashMap<>(scale);
        medianScale.put("zones", 1);         // median of zone counts can be x.5
        MEDIAN_SCALE = Collections.unmodifiableMap(medianScale);
    }

    private static final BigDecimal M2_PER_HA = BigDecimal.valueOf(10_000);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int WORK_SCALE = 10;

    private DigitalTwinBenchmark() {}

    /** KPI values for one farm in {@link #KPI_ORDER}; every key is present, unknown values are null. */
    public static Map<String, BigDecimal> kpis(DigitalTwinStateDto s) {
        int total = s.totalZones();
        List<DigitalTwinZoneDto> zones = s.zones() == null ? List.of() : s.zones();
        Map<String, Long> bands = s.conditionCounts() == null ? Map.of() : s.conditionCounts();

        BigDecimal areaM2 = null;
        BigDecimal ndviSum = BigDecimal.ZERO;
        int ndviCount = 0, withWater = 0, stressed = 0;
        for (DigitalTwinZoneDto z : zones) {
            BigDecimal a = z.gisAreaM2() != null ? z.gisAreaM2() : z.areaM2();
            if (a != null) areaM2 = areaM2 == null ? a : areaM2.add(a);
            if (z.waterStatus() != null) {
                withWater++;
                if ("STRESS".equals(z.waterStatus()) || "CRITICAL".equals(z.waterStatus())) stressed++;
            }
            if (z.ndviMean() != null && DigitalTwinAnalyzer.isValidSatellite(z.satelliteQuality())) {
                ndviSum = ndviSum.add(z.ndviMean());
                ndviCount++;
            }
        }
        BigDecimal areaHa = (areaM2 == null || total == 0) ? null : areaM2.divide(M2_PER_HA, WORK_SCALE, RoundingMode.HALF_UP);

        Map<String, BigDecimal> out = new LinkedHashMap<>();
        out.put("zones", BigDecimal.valueOf(total));
        out.put("mappedAreaHa", areaHa);
        out.put("attentionShare", ratio(bands.getOrDefault("attention", 0L), total));
        out.put("watchShare", ratio(bands.getOrDefault("watch", 0L), total));
        out.put("optimalShare", ratio(bands.getOrDefault("optimal", 0L), total));
        out.put("noDataShare", ratio(bands.getOrDefault("no_data", 0L), total));
        out.put("waterStressShare", ratio(stressed, withWater));
        out.put("meanNdvi", ndviCount == 0 ? null : ndviSum.divide(BigDecimal.valueOf(ndviCount), WORK_SCALE, RoundingMode.HALF_UP));
        out.put("alertsPer100Ha", (areaHa == null || areaHa.signum() == 0) ? null
                : BigDecimal.valueOf(s.totalActiveAlerts()).multiply(HUNDRED).divide(areaHa, WORK_SCALE, RoundingMode.HALF_UP));
        out.put("hydraulicCoverage", ratio(s.connectedZones(), total));
        out.put("floraCoverage", ratio(s.zonesWithFlora(), total));

        out.replaceAll((k, v) -> v == null ? null : v.setScale(KPI_SCALE.get(k), RoundingMode.HALF_UP));
        return out;
    }

    /** Median over non-null values at the given scale; null when there is no value. */
    public static BigDecimal median(Collection<BigDecimal> values, int scale) {
        List<BigDecimal> v = values.stream().filter(Objects::nonNull).sorted().toList();
        if (v.isEmpty()) return null;
        int n = v.size();
        BigDecimal m = n % 2 == 1 ? v.get(n / 2)
                : v.get(n / 2 - 1).add(v.get(n / 2)).divide(BigDecimal.valueOf(2), WORK_SCALE, RoundingMode.HALF_UP);
        return m.setScale(scale, RoundingMode.HALF_UP);
    }

    /**
     * Competition ranking (1 = best; ties share a rank: 1,1,3). Null values and {@link #INFO} KPIs get a null rank.
     * Every key of {@code values} is present in the result.
     */
    public static Map<UUID, Integer> rank(Map<UUID, BigDecimal> values, String direction) {
        Map<UUID, Integer> out = new LinkedHashMap<>();
        boolean ranked = HIGHER.equals(direction) || LOWER.equals(direction);
        for (Map.Entry<UUID, BigDecimal> e : values.entrySet()) {
            BigDecimal mine = e.getValue();
            if (!ranked || mine == null) {
                out.put(e.getKey(), null);
                continue;
            }
            int better = 0;
            for (BigDecimal other : values.values()) {
                if (other == null) continue;
                int cmp = other.compareTo(mine);
                if (HIGHER.equals(direction) ? cmp > 0 : cmp < 0) better++;
            }
            out.put(e.getKey(), better + 1);
        }
        return out;
    }

    /**
     * Picks at most {@code max} farms: the reference first (always, even if absent from {@code farmCodes}),
     * then the others ordered by farm code (nulls last), then id.
     */
    public static List<UUID> selectFarms(UUID referenceFarmId, Map<UUID, String> farmCodes, int max) {
        List<UUID> out = new ArrayList<>();
        out.add(referenceFarmId);
        farmCodes.entrySet().stream()
                .filter(e -> !referenceFarmId.equals(e.getKey()))
                .sorted(Map.Entry.<UUID, String>comparingByValue(Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(e -> e.getKey().toString()))
                .limit(Math.max(0, max - 1))
                .forEach(e -> out.add(e.getKey()));
        return out;
    }

    /** Assembles the benchmark with no truncation (total = states given). */
    public static DigitalTwinBenchmarkDto build(UUID referenceFarmId, LocalDate asOfDate, List<DigitalTwinStateDto> states) {
        return build(referenceFarmId, asOfDate, states, states.size());
    }

    /** Assembles the benchmark; farms are ordered by farm code. {@code totalPeerFarms} counts eligible farms before the cap. */
    public static DigitalTwinBenchmarkDto build(UUID referenceFarmId, LocalDate asOfDate, List<DigitalTwinStateDto> states,
                                                int totalPeerFarms) {
        List<DigitalTwinStateDto> sorted = new ArrayList<>(states);
        sorted.sort(Comparator.comparing(DigitalTwinStateDto::farmCode, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(s -> s.farmId().toString()));

        Map<UUID, Map<String, BigDecimal>> kpisByFarm = new LinkedHashMap<>();
        for (DigitalTwinStateDto s : sorted) kpisByFarm.put(s.farmId(), kpis(s));

        Map<String, BigDecimal> medians = new LinkedHashMap<>();
        Map<UUID, Map<String, Integer>> ranksByFarm = new LinkedHashMap<>();
        kpisByFarm.keySet().forEach(id -> ranksByFarm.put(id, new LinkedHashMap<>()));
        for (String kpi : KPI_ORDER) {
            Map<UUID, BigDecimal> column = new LinkedHashMap<>();
            kpisByFarm.forEach((id, k) -> column.put(id, k.get(kpi)));
            medians.put(kpi, median(column.values(), MEDIAN_SCALE.get(kpi)));
            rank(column, KPI_DIRECTION.get(kpi)).forEach((id, r) -> ranksByFarm.get(id).put(kpi, r));
        }

        List<DigitalTwinBenchmarkFarmDto> farms = new ArrayList<>(sorted.size());
        for (DigitalTwinStateDto s : sorted) {
            farms.add(new DigitalTwinBenchmarkFarmDto(
                    s.farmId(), s.farmCode(), s.farmName(), s.farmId().equals(referenceFarmId),
                    kpisByFarm.get(s.farmId()), ranksByFarm.get(s.farmId())));
        }
        int total = Math.max(totalPeerFarms, farms.size());
        return new DigitalTwinBenchmarkDto(referenceFarmId, asOfDate, KPI_ORDER, KPI_DIRECTION, medians, farms,
                total, total > farms.size());
    }

    private static BigDecimal ratio(long numerator, long denominator) {
        if (denominator <= 0) return null;
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), WORK_SCALE, RoundingMode.HALF_UP);
    }
}
