package com.bumi.agropastura.forecast;

import com.bumi.agropastura.forecast.ForecastDtos.*;
import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.loss.LossReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Computes statistical range forecasts for crop yield, forage, milk, and eggs from historical
 * {@code trace_lots}, plus advisory unusual-value risk flags. Never diagnoses disease or invents
 * fake zeroes when history is insufficient.
 */
@Service
@RequiredArgsConstructor
public class ForecastService {

    private static final int MIN_SAMPLES = 4;
    private static final int MIN_SPAN_DAYS = 28;
    private static final int MAX_FLAGS = 100;
    private static final double Z_RANGE_80 = 1.28;
    private static final double Z_WARN = 2.5;
    private static final double Z_CRIT = 3.5;

    private final JdbcTemplate jdbc;

    record DatedValue(LocalDate date, BigDecimal value, String entityLabel, UUID id) {}

    public ForecastRiskSummaryDto summary(UUID farmId, LocalDate asOf, int lookbackDays, int horizonDays) {
        if (lookbackDays < 30 || lookbackDays > 730) {
            throw new IllegalArgumentException("lookbackDays must be between 30 and 730");
        }
        if (horizonDays < 7 || horizonDays > 180) {
            throw new IllegalArgumentException("horizonDays must be between 7 and 180");
        }
        LocalDate from = asOf.minusDays(lookbackDays);
        var riskCfg = com.bumi.agropastura.settings.RuntimeCalcConfig.parseForecastRisk(
                com.bumi.agropastura.settings.RuntimeCalcConfig.forFarm(jdbc, "forecast.risk", asOf, farmId).orElse(null));

        List<DatedValue> cropYield = new ArrayList<>();
        List<DatedValue> forage = new ArrayList<>();
        List<DatedValue> milk = new ArrayList<>();
        List<DatedValue> egg = new ArrayList<>();
        List<UnusualValueFlagDto> flags = new ArrayList<>();

        List<Map<String, Object>> lots = jdbc.queryForList("""
                select tl.id, tl.lot_code, tl.origin_domain, tl.product_code, tl.quantity, tl.uom_code,
                       tl.rejected_quantity, tl.weight_kg, tl.harvested_on,
                       cp.category as crop_category
                  from trace_lots tl
                  left join batches b on b.id = tl.source_batch_id and b.farm_id = tl.farm_id
                  left join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id
                  left join crop_profiles cp on cp.id = cpv.crop_profile_id
                 where tl.farm_id = ? and tl.voided_at is null
                   and tl.harvested_on between ? and ?
                 order by tl.harvested_on, tl.id
                """, farmId, Date.valueOf(from), Date.valueOf(asOf));

        for (Map<String, Object> row : lots) {
            UUID id = (UUID) row.get("id");
            String lotCode = (String) row.get("lot_code");
            String domain = (String) row.get("origin_domain");
            String product = lower((String) row.get("product_code"));
            String cropCat = lower((String) row.get("crop_category"));
            String uom = lower((String) row.get("uom_code"));
            BigDecimal qty = (BigDecimal) row.get("quantity");
            BigDecimal rejected = (BigDecimal) row.get("rejected_quantity");
            BigDecimal weightKg = (BigDecimal) row.get("weight_kg");
            Date hDate = (Date) row.get("harvested_on");
            if (hDate == null) continue;
            LocalDate observedOn = hDate.toLocalDate();

            // 1. High reject rate flag
            UnusualValueFlagDto rejectFlag = rejectRateFlag(id, lotCode, observedOn, qty, rejected, riskCfg);
            if (rejectFlag != null) flags.add(rejectFlag);

            // Classify into forecast streams
            if ("crop".equals(domain) && isForage(cropCat, product)) {
                BigDecimal kg = toKg(weightKg, qty, uom);
                if (kg != null) forage.add(new DatedValue(observedOn, kg, lotCode, id));
            } else if ("crop".equals(domain) || "horticulture_hydroponics".equals(domain)) {
                BigDecimal kg = toKg(weightKg, qty, uom);
                if (kg != null) cropYield.add(new DatedValue(observedOn, kg, lotCode, id));
            } else if ("livestock".equals(domain) && "milk".equals(product) && qty != null) {
                milk.add(new DatedValue(observedOn, qty, lotCode, id));
            } else if ("livestock".equals(domain) && "egg".equals(product) && qty != null) {
                egg.add(new DatedValue(observedOn, qty, lotCode, id));
            }
        }

        List<StreamForecastDto> forecasts = List.of(
                buildStreamForecast("crop_yield", "kg", lookbackDays, horizonDays, cropYield),
                buildStreamForecast("forage", "kg", lookbackDays, horizonDays, forage),
                buildStreamForecast("milk", "L", lookbackDays, horizonDays, milk),
                buildStreamForecast("egg", "piece", lookbackDays, horizonDays, egg)
        );

        // 2. Output outliers per stream
        flags.addAll(outlierFlags("crop_yield", "kg", cropYield));
        flags.addAll(outlierFlags("forage", "kg", forage));
        flags.addAll(outlierFlags("milk", "L", milk));
        flags.addAll(outlierFlags("egg", "piece", egg));

        // 3. Livestock mortality spikes (single event or 7-day rolling group sum >= 3 head)
        Timestamp tsFrom = Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC));
        Timestamp tsTo = Timestamp.from(asOf.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
        List<Map<String, Object>> mortalities = jdbc.queryForList("""
                select le.id, g.code as group_code, le.group_id,
                       livestock_day(le.farm_id, le.observed_at) as d,
                       coalesce(le.head, 0) as head
                  from livestock_events le
                  join animal_groups g on g.id = le.group_id and g.farm_id = le.farm_id
                 where le.farm_id = ? and le.event_type = 'mortality'
                   and le.observed_at >= ? and le.observed_at < ?
                   and not %s
                 order by le.group_id, le.observed_at
                """.formatted(LossReviewService.rejected(LossType.CATTLE_DEATH, "le")), farmId, tsFrom, tsTo);
        Map<UUID, List<Map<String, Object>>> byGroup = new HashMap<>();
        for (Map<String, Object> m : mortalities) {
            byGroup.computeIfAbsent((UUID) m.get("group_id"), k -> new ArrayList<>()).add(m);
        }
        Set<String> flaggedGroupWeek = new HashSet<>();
        for (List<Map<String, Object>> gRows : byGroup.values()) {
            for (int i = 0; i < gRows.size(); i++) {
                LocalDate d = ((Date) gRows.get(i).get("d")).toLocalDate();
                int sum7d = 0;
                for (Map<String, Object> other : gRows) {
                    LocalDate od = ((Date) other.get("d")).toLocalDate();
                    if (!od.isBefore(d.minusDays(6)) && !od.isAfter(d)) {
                        sum7d += ((Number) other.get("head")).intValue();
                    }
                }
                if (sum7d >= 3) {
                    String gCode = (String) gRows.get(i).get("group_code");
                    String key = gCode + ":" + d;
                    if (flaggedGroupWeek.add(key)) {
                        String sev = sum7d >= 5 ? "CRITICAL" : "WARNING";
                        flags.add(new UnusualValueFlagDto(
                                "mort:" + gRows.get(i).get("id"),
                                "livestock", "MORTALITY_SPIKE", sev, d, gCode,
                                BigDecimal.valueOf(sum7d), "0-2 head / 7d", "head"));
                    }
                }
            }
        }

        // 4. Extreme water/solution chemistry observations
        List<Map<String, Object>> obs = jdbc.queryForList("""
                select o.id, z.code as zone_code, o.observed_at, o.ph, o.ec_ms_cm
                  from crop_observations o
                  join zones z on z.id = o.zone_id and z.farm_id = o.farm_id
                 where o.farm_id = ? and o.observed_at >= ? and o.observed_at < ?
                   and ((o.ph is not null and (o.ph < 4.5 or o.ph > 8.5))
                     or (o.ec_ms_cm is not null and o.ec_ms_cm > 4.0))
                 order by o.observed_at desc
                 limit 40
                """, farmId, tsFrom, tsTo);
        for (Map<String, Object> o : obs) {
            LocalDate d = ((Timestamp) o.get("observed_at")).toInstant().atZone(ZoneOffset.UTC).toLocalDate();
            String zoneCode = (String) o.get("zone_code");
            BigDecimal ph = (BigDecimal) o.get("ph");
            BigDecimal ec = (BigDecimal) o.get("ec_ms_cm");
            if (ph != null && (ph.doubleValue() < 4.5 || ph.doubleValue() > 8.5)) {
                flags.add(new UnusualValueFlagDto(
                        "ph:" + o.get("id"), "water_chemistry", "EXTREME_WATER_CHEMISTRY", "WARNING",
                        d, zoneCode, scale2(ph), "4.5-8.5", "pH"));
            } else if (ec != null && ec.doubleValue() > 4.0) {
                flags.add(new UnusualValueFlagDto(
                        "ec:" + o.get("id"), "water_chemistry", "EXTREME_WATER_CHEMISTRY", "WARNING",
                        d, zoneCode, scale2(ec), "<= 4.0", "mS/cm"));
            }
        }

        // Sort: CRITICAL first, then newest observedOn
        flags.sort(Comparator
                .comparingInt((UnusualValueFlagDto f) -> "CRITICAL".equals(f.severity()) ? 0 : 1)
                .thenComparing(UnusualValueFlagDto::observedOn, Comparator.reverseOrder()));
        if (flags.size() > MAX_FLAGS) flags = flags.subList(0, MAX_FLAGS);

        int criticalCount = (int) flags.stream().filter(f -> "CRITICAL".equals(f.severity())).count();
        int warningCount = (int) flags.stream().filter(f -> "WARNING".equals(f.severity())).count();

        return new ForecastRiskSummaryDto(farmId, asOf, lookbackDays, horizonDays,
                forecasts, criticalCount, warningCount, flags);
    }

    static StreamForecastDto buildStreamForecast(
            String stream, String unit, int lookbackDays, int horizonDays, List<DatedValue> points) {
        if (points == null || points.isEmpty()) {
            return new StreamForecastDto(stream, unit, lookbackDays, horizonDays, 0, 0,
                    false, "insufficient_history", null, null, null, null, null);
        }
        LocalDate minDate = points.stream().map(DatedValue::date).min(LocalDate::compareTo).orElseThrow();
        LocalDate maxDate = points.stream().map(DatedValue::date).max(LocalDate::compareTo).orElseThrow();
        int spanDays = (int) ChronoUnit.DAYS.between(minDate, maxDate);
        int sampleCount = points.size();
        if (sampleCount < MIN_SAMPLES || spanDays < MIN_SPAN_DAYS) {
            return new StreamForecastDto(stream, unit, lookbackDays, horizonDays, sampleCount, spanDays,
                    false, "insufficient_history", null, null, null, null, null);
        }

        int bucketCount = Math.max(1, (spanDays / 7) + 1);
        double[] buckets = new double[bucketCount];
        for (DatedValue p : points) {
            int idx = (int) (ChronoUnit.DAYS.between(minDate, p.date()) / 7);
            buckets[Math.min(idx, bucketCount - 1)] += p.value().doubleValue();
        }
        double mean = mean(buckets);
        double std = sampleStd(buckets, mean);
        double weeks = horizonDays / 7.0;

        BigDecimal mid = scale2(BigDecimal.valueOf(Math.max(0.0, mean * weeks)));
        BigDecimal low = scale2(BigDecimal.valueOf(Math.max(0.0, (mean - Z_RANGE_80 * std) * weeks)));
        BigDecimal high = scale2(BigDecimal.valueOf(Math.max(0.0, (mean + Z_RANGE_80 * std) * weeks)));
        BigDecimal weeklyAvg = scale2(BigDecimal.valueOf(mean));

        BigDecimal trendPct = null;
        if (bucketCount >= 2) {
            int split = bucketCount / 2;
            double firstHalf = mean(Arrays.copyOfRange(buckets, 0, split));
            double secondHalf = mean(Arrays.copyOfRange(buckets, split, bucketCount));
            if (firstHalf > 0.0) {
                trendPct = scale2(BigDecimal.valueOf(((secondHalf - firstHalf) / firstHalf) * 100.0));
            }
        }

        return new StreamForecastDto(stream, unit, lookbackDays, horizonDays, sampleCount, spanDays,
                true, null, low, mid, high, weeklyAvg, trendPct);
    }

    public static UnusualValueFlagDto rejectRateFlag(
            UUID id, String entityLabel, LocalDate observedOn, BigDecimal qty, BigDecimal rejected) {
        return rejectRateFlag(id, entityLabel, observedOn, qty, rejected,
                com.bumi.agropastura.settings.RuntimeCalcConfig.ForecastRiskConfig.DEFAULT);
    }

    public static UnusualValueFlagDto rejectRateFlag(
            UUID id, String entityLabel, LocalDate observedOn, BigDecimal qty, BigDecimal rejected,
            com.bumi.agropastura.settings.RuntimeCalcConfig.ForecastRiskConfig cfg) {
        if (qty == null || rejected == null || rejected.signum() <= 0) return null;
        double total = qty.doubleValue() + rejected.doubleValue();
        if (total <= 0.0) return null;
        double ratio = rejected.doubleValue() / total;
        double warnRatio = cfg.rejectWarnPct() / 100.0;
        double critRatio = cfg.rejectCritPct() / 100.0;
        if (ratio <= warnRatio) return null;
        String severity = ratio > critRatio ? "CRITICAL" : "WARNING";
        BigDecimal pct = scale2(BigDecimal.valueOf(ratio * 100.0));
        String expected = String.format(Locale.ROOT, "<= %.0f%%", cfg.rejectWarnPct());
        return new UnusualValueFlagDto(
                "rej:" + id, "quality", "HIGH_REJECT_RATE", severity,
                observedOn, entityLabel, pct, expected, "%");
    }

    static List<UnusualValueFlagDto> outlierFlags(String stream, String unit, List<DatedValue> points) {
        if (points == null || points.size() < MIN_SAMPLES) return List.of();
        double[] vals = points.stream().mapToDouble(p -> p.value().doubleValue()).toArray();
        double mean = mean(vals);
        double std = sampleStd(vals, mean);
        if (std <= 0.0) return List.of();

        double expLow = Math.max(0.0, mean - Z_WARN * std);
        double expHigh = mean + Z_WARN * std;
        String range = String.format(Locale.ROOT, "%.1f-%.1f %s", expLow, expHigh, unit);

        List<UnusualValueFlagDto> out = new ArrayList<>();
        for (DatedValue p : points) {
            double z = (p.value().doubleValue() - mean) / std;
            double absZ = Math.abs(z);
            if (absZ >= Z_WARN) {
                String sev = absZ >= Z_CRIT ? "CRITICAL" : "WARNING";
                String code = z > 0 ? "OUTPUT_OUTLIER_HIGH" : "OUTPUT_OUTLIER_LOW";
                out.add(new UnusualValueFlagDto(
                        "out:" + stream + ":" + p.id(), "yield", code, sev,
                        p.date(), p.entityLabel(), scale2(p.value()), range, unit));
            }
        }
        return out;
    }

    private static boolean isForage(String cropCategory, String product) {
        if ("forage_grass".equals(cropCategory)) return true;
        return product.contains("forage") || product.contains("grass") || product.contains("silage")
                || product.contains("hay") || product.contains("napier") || product.contains("rumput");
    }

    private static BigDecimal toKg(BigDecimal weightKg, BigDecimal qty, String uom) {
        if (weightKg != null) return weightKg;
        if (qty == null) return null;
        if ("kg".equals(uom)) return qty;
        if ("t".equals(uom)) return qty.multiply(BigDecimal.valueOf(1000));
        return null;
    }

    private static double mean(double[] vals) {
        if (vals.length == 0) return 0.0;
        double sum = 0.0;
        for (double v : vals) sum += v;
        return sum / vals.length;
    }

    private static double sampleStd(double[] vals, double mean) {
        if (vals.length < 2) return 0.0;
        double sq = 0.0;
        for (double v : vals) {
            double d = v - mean;
            sq += d * d;
        }
        return Math.sqrt(sq / (vals.length - 1));
    }

    private static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }
    private static BigDecimal scale2(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }
}
