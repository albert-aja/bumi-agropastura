package com.bumi.agropastura.settings;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.*;

/**
 * Typed config records and org-override-first lookup for the 7 calc_config_versions keys
 * seeded in migration 085_calc_settings_and_org_defaults.sql.
 * Keeps existing constants strictly as safe fallback when no DB row exists.
 */
public final class RuntimeCalcConfig {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private static final String FARM_ROW = " from farms f"
            + " join calc_config_versions c on c.module = ?"
            + "  and c.effective_from <= ?"
            + "  and (c.organization_id is null or c.organization_id = f.organization_id)"
            + " where f.id = ?"
            + " order by c.effective_from desc, c.organization_id nulls last, c.version desc"
            + " limit 1";

    private RuntimeCalcConfig() {}

    /** A settings row as resolved for one farm and day. */
    public record Resolved(Map<String, Object> config, boolean placeholder) {}

    public record SensorLimit(boolean low, double warning, Double critical) {}

    public record PaddockAlarmConfig(int consecutiveOutside, int windowMinutes, double minMarginM, double maxAccuracyM) {
        public static final PaddockAlarmConfig DEFAULT = new PaddockAlarmConfig(3, 15, 5.0, 100.0);
    }

    public record ForecastRiskConfig(
            double rejectWarnPct, double rejectCritPct,
            double zWarn, double zCrit,
            int mortality7dWarn, int mortality7dCrit,
            double phMin, double phMax, double ecMax) {
        public static final ForecastRiskConfig DEFAULT =
                new ForecastRiskConfig(10.0, 20.0, 2.5, 3.5, 3, 5, 4.5, 8.5, 4.0);
    }

    public record MachineRiskConfig(
            int minLogs, int minSpanDays, int currentlyDownScore,
            int breakdownHighCount, int breakdownHighScore,
            int breakdownMedCount, int breakdownMedScore,
            double downtimeHighHours, int downtimeHighScore,
            double downtimeMedHours, int downtimeMedScore,
            int overdueHighDays, int overdueHighScore,
            int overdueMedDays, int overdueMedScore,
            double usageHighHours, int usageHighScore,
            int levelHighScore, int levelMedScore) {
        public static final MachineRiskConfig DEFAULT = new MachineRiskConfig(
                3, 30, 45,
                3, 30, 2, 18,
                48.0, 25, 16.0, 12,
                90, 20, 60, 10,
                600.0, 15, 60, 30);
    }

    public record DryDayConfig(double wetDayMm, int watchDays, int highDays) {
        public static final DryDayConfig DEFAULT = new DryDayConfig(1.0, 7, 14);
    }

    public record LivestockCalendarConfig(int heatGraceDays, int dueOverdueGraceDays, int vaccineDueSoonDays) {
        public static final LivestockCalendarConfig DEFAULT = new LivestockCalendarConfig(7, 60, 14);
    }

    public record VaccineDraftConfig(
            String disease, int firstAgeDays, int firstAgeDamDays,
            Integer dose2GapDays, int repeatDays, Integer withdrawalDays) {}

    /**
     * Resolves the active config map for a farm: latest effective_from <= date,
     * org override beats global row on same date, then highest version.
     * Returns empty map when unseeded so callers fall back cleanly.
     */
    public static Optional<Map<String, Object>> forFarm(JdbcTemplate jdbc, String moduleKey, LocalDate date, UUID farmId) {
        if (jdbc == null || farmId == null || date == null) return Optional.empty();
        List<String> rows = jdbc.queryForList(
                "select c.config::text" + FARM_ROW, String.class, moduleKey, date, farmId);
        if (rows.isEmpty() || rows.get(0) == null) return Optional.empty();
        return parseMap(rows.get(0));
    }

    /** As {@link #forFarm}, and also says whether the row is still an unconfirmed placeholder. */
    public static Optional<Resolved> resolveForFarm(JdbcTemplate jdbc, String moduleKey, LocalDate date, UUID farmId) {
        if (jdbc == null || farmId == null || date == null) return Optional.empty();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select c.config::text as config, c.is_placeholder as placeholder" + FARM_ROW,
                moduleKey, date, farmId);
        if (rows.isEmpty()) return Optional.empty();
        boolean placeholder = Boolean.TRUE.equals(rows.get(0).get("placeholder"));
        return parseMap((String) rows.get(0).get("config")).map(config -> new Resolved(config, placeholder));
    }

    public static Optional<Map<String, Object>> parseMap(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) return Optional.empty();
        try {
            return Optional.ofNullable(JSON.readValue(rawJson, MAP_TYPE));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, SensorLimit> parseSensorLimits(Map<String, Object> config, Map<String, SensorLimit> fallback) {
        if (config == null || !(config.get("limits") instanceof Map<?, ?> raw)) return fallback;
        Map<String, SensorLimit> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !(entry.getValue() instanceof Map<?, ?> m)) continue;
            boolean low = Boolean.TRUE.equals(m.get("low"));
            Double warn = toDouble(m.get("warning"), null);
            Double crit = toDouble(m.get("critical"), null);
            if (warn != null) out.put(key, new SensorLimit(low, warn, crit));
        }
        return out.isEmpty() ? fallback : out;
    }

    public static PaddockAlarmConfig parsePaddockAlarm(Map<String, Object> config) {
        if (config == null) return PaddockAlarmConfig.DEFAULT;
        PaddockAlarmConfig d = PaddockAlarmConfig.DEFAULT;
        return new PaddockAlarmConfig(
                toInt(config.get("consecutive_outside"), d.consecutiveOutside()),
                toInt(config.get("window_minutes"), d.windowMinutes()),
                toDouble(config.get("min_margin_m"), d.minMarginM()),
                toDouble(config.get("max_accuracy_m"), d.maxAccuracyM()));
    }

    public static ForecastRiskConfig parseForecastRisk(Map<String, Object> config) {
        if (config == null) return ForecastRiskConfig.DEFAULT;
        ForecastRiskConfig d = ForecastRiskConfig.DEFAULT;
        return new ForecastRiskConfig(
                toDouble(config.get("reject_warn_pct"), d.rejectWarnPct()),
                toDouble(config.get("reject_crit_pct"), d.rejectCritPct()),
                toDouble(config.get("z_warn"), d.zWarn()),
                toDouble(config.get("z_crit"), d.zCrit()),
                toInt(config.get("mortality_7d_warn"), d.mortality7dWarn()),
                toInt(config.get("mortality_7d_crit"), d.mortality7dCrit()),
                toDouble(config.get("ph_min"), d.phMin()),
                toDouble(config.get("ph_max"), d.phMax()),
                toDouble(config.get("ec_max"), d.ecMax()));
    }

    public static MachineRiskConfig parseMachineRisk(Map<String, Object> config) {
        if (config == null) return MachineRiskConfig.DEFAULT;
        MachineRiskConfig d = MachineRiskConfig.DEFAULT;
        return new MachineRiskConfig(
                toInt(config.get("min_logs"), d.minLogs()),
                toInt(config.get("min_span_days"), d.minSpanDays()),
                toInt(config.get("currently_down_score"), d.currentlyDownScore()),
                toInt(config.get("breakdown_high_count"), d.breakdownHighCount()),
                toInt(config.get("breakdown_high_score"), d.breakdownHighScore()),
                toInt(config.get("breakdown_med_count"), d.breakdownMedCount()),
                toInt(config.get("breakdown_med_score"), d.breakdownMedScore()),
                toDouble(config.get("downtime_high_hours"), d.downtimeHighHours()),
                toInt(config.get("downtime_high_score"), d.downtimeHighScore()),
                toDouble(config.get("downtime_med_hours"), d.downtimeMedHours()),
                toInt(config.get("downtime_med_score"), d.downtimeMedScore()),
                toInt(config.get("overdue_high_days"), d.overdueHighDays()),
                toInt(config.get("overdue_high_score"), d.overdueHighScore()),
                toInt(config.get("overdue_med_days"), d.overdueMedDays()),
                toInt(config.get("overdue_med_score"), d.overdueMedScore()),
                toDouble(config.get("usage_high_hours"), d.usageHighHours()),
                toInt(config.get("usage_high_score"), d.usageHighScore()),
                toInt(config.get("level_high_score"), d.levelHighScore()),
                toInt(config.get("level_med_score"), d.levelMedScore()));
    }

    public static DryDayConfig parseDryDay(Map<String, Object> config) {
        if (config == null) return DryDayConfig.DEFAULT;
        DryDayConfig d = DryDayConfig.DEFAULT;
        return new DryDayConfig(
                toDouble(config.get("wet_day_mm"), d.wetDayMm()),
                toInt(config.get("watch_days"), d.watchDays()),
                toInt(config.get("high_days"), d.highDays()));
    }

    public static LivestockCalendarConfig parseLivestockCalendar(Map<String, Object> config) {
        if (config == null) return LivestockCalendarConfig.DEFAULT;
        LivestockCalendarConfig d = LivestockCalendarConfig.DEFAULT;
        return new LivestockCalendarConfig(
                toInt(config.get("heat_grace_days"), d.heatGraceDays()),
                toInt(config.get("due_overdue_grace_days"), d.dueOverdueGraceDays()),
                toInt(config.get("vaccine_due_soon_days"), d.vaccineDueSoonDays()));
    }

    public static List<VaccineDraftConfig> parseVaccineDrafts(Map<String, Object> config, List<VaccineDraftConfig> fallback) {
        if (config == null || !(config.get("drafts") instanceof List<?> rawList)) return fallback;
        List<VaccineDraftConfig> out = new ArrayList<>();
        for (Object item : rawList) {
            if (!(item instanceof Map<?, ?> m)) continue;
            Object diseaseObj = m.get("disease");
            if (!(diseaseObj instanceof String disease) || disease.isBlank()) continue;
            out.add(new VaccineDraftConfig(
                    disease.trim(),
                    toInt(m.get("first_age_days"), 0),
                    toInt(m.get("first_age_dam_days"), 0),
                    toNullableInt(m.get("dose2_gap_days")),
                    toInt(m.get("repeat_days"), 180),
                    toNullableInt(m.get("withdrawal_days"))));
        }
        return out.isEmpty() ? fallback : out;
    }

    private static int toInt(Object v, int fallback) {
        return v instanceof Number n ? n.intValue() : fallback;
    }

    private static Integer toNullableInt(Object v) {
        return v instanceof Number n ? n.intValue() : null;
    }

    private static Double toDouble(Object v, Double fallback) {
        return v instanceof Number n ? n.doubleValue() : fallback;
    }
}
