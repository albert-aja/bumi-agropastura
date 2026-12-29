package com.bumi.agropastura.engine.modules.fauna;

import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule.ThiConfig;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule.Thresholds;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Pure helper for species-specific poultry/swine thermal stress evaluation and day-ahead pen-climate
 * forecast warnings. Advisory only — never controls fans, misters, or chillers, and never provides
 * veterinary diagnoses.
 * <p>
 * All built-in profile thresholds are explicitly {@code PLACEHOLDER pending veterinary review}.
 * Organization-specific {@code calc_config_versions} entries always take precedence.
 */
public final class FaunaHeatIndexHelper {

    public static final String FORECAST_WARN_CODE = "PEN_HEAT_FORECAST_WARN";
    public static final String VARIANT_STANDARD = "standard_thi";
    public static final String VARIANT_POULTRY = "poultry_hi";
    public static final String VARIANT_SWINE = "swine_thi";
    public static final Duration DEFAULT_FORECAST_MAX_AGE = Duration.ofHours(36);

    /**
     * PLACEHOLDER pending veterinary review: species-profile thermal thresholds used only when
     * {@code calc_config_versions} does not define an explicit override for the profile code.
     */
    private static final Map<String, Thresholds> PLACEHOLDER_PROFILE_THRESHOLDS = Map.of(
            "POULTRY_BROILER", new Thresholds(70.0, 76.0),
            "POULTRY_LAYER", new Thresholds(72.0, 78.0),
            "POULTRY_KAMPUNG", new Thresholds(74.0, 80.0),
            "DUCK", new Thresholds(73.0, 79.0),
            "QUAIL", new Thresholds(71.0, 77.0),
            "PIG", new Thresholds(72.0, 80.0)
    );

    private static final Set<String> POULTRY_PROFILES = Set.of(
            "POULTRY_BROILER", "POULTRY_LAYER", "POULTRY_KAMPUNG", "DUCK", "QUAIL");

    private FaunaHeatIndexHelper() {
    }

    /** Resolved thermal threshold and provenance for one pen's active occupants. */
    public record ResolvedThresholds(Thresholds thresholds, String formulaVariant,
                                     String drivingKey, boolean isPlaceholder,
                                     List<String> unresolvedSpecies) {
    }

    /** Pure forecast evaluation input; missing weather fields must stay {@code null} (never 0). */
    public record ForecastInput(LocalDate forecastDate, Double tempMaxC, Double rhMeanPct, Double rainMm,
                                OffsetDateTime fetchedAt, Instant now, Duration maxAge,
                                Thresholds thresholds, Set<String> species, boolean isPlaceholder,
                                boolean allowPorcine) {
    }

    /** Advisory day-ahead pen-climate heat warning produced without mutating calculation_runs. */
    public record ForecastWarning(LocalDate forecastDate, String code, String severity,
                                  double projectedThi, Double heatIndexC, double tempMaxC, double rhMeanPct,
                                  Double rainMm, double thresholdThi, boolean isPlaceholder,
                                  List<String> species) {
    }

    /** Result of evaluating a cached forecast day: either a warning, clean no-op, or skipped reason. */
    public record ForecastOutcome(ForecastWarning warning, String skippedReason, List<String> missing) {
    }

    public static boolean isPoultry(String species, String profileCode) {
        if (profileCode != null && POULTRY_PROFILES.contains(profileCode.toUpperCase(Locale.ROOT))) {
            return true;
        }
        return "poultry".equalsIgnoreCase(species);
    }

    public static boolean isSwine(String species, String profileCode) {
        if (profileCode != null && "PIG".equalsIgnoreCase(profileCode)) {
            return true;
        }
        return "pig".equalsIgnoreCase(species);
    }

    public static boolean isHeatSensitive(String species, String profileCode) {
        return isPoultry(species, profileCode) || isSwine(species, profileCode);
    }

    /**
     * NOAA/NWS Rothfusz Heat Index converted to Celsius. Returns {@code null} when either input is missing
     * or RH is outside [0, 100] (never coerces missing inputs to 0).
     */
    public static Double heatIndexC(Double tempC, Double rhPct) {
        if (tempC == null || rhPct == null || rhPct < 0.0 || rhPct > 100.0) {
            return null;
        }
        double tF = 1.8 * tempC + 32.0;
        double r = rhPct;
        double simple = 0.5 * (tF + 61.0 + ((tF - 68.0) * 1.2) + (r * 0.094));
        double hiF;
        if (0.5 * (simple + tF) < 80.0) {
            hiF = simple;
        } else {
            hiF = -42.379
                    + 2.04901523 * tF
                    + 10.14333127 * r
                    - 0.22475541 * tF * r
                    - 0.00683783 * tF * tF
                    - 0.05481717 * r * r
                    + 0.00122874 * tF * tF * r
                    + 0.00085282 * tF * r * r
                    - 0.00000199 * tF * tF * r * r;
            if (r < 13.0 && tF >= 80.0 && tF <= 112.0) {
                hiF -= ((13.0 - r) / 4.0) * Math.sqrt((17.0 - Math.abs(tF - 95.0)) / 17.0);
            } else if (r > 85.0 && tF >= 80.0 && tF <= 87.0) {
                hiF += ((r - 85.0) / 10.0) * ((87.0 - tF) / 5.0);
            }
        }
        return (hiF - 32.0) * 5.0 / 9.0;
    }

    /**
     * Resolves the strictest thermal thresholds across the pen's active species and optional profile codes.
     * Precedence per occupant:
     * <ol>
     *   <li>Explicit {@code calc_config_versions} entry for {@code profileCode}</li>
     *   <li>Built-in {@code PLACEHOLDER} default for poultry/swine {@code profileCode}</li>
     *   <li>Existing {@code calc_config_versions} entry for broad {@code species}</li>
     * </ol>
     * Preserves existing ruminant behavior verbatim.
     */
    public static ResolvedThresholds resolveThresholds(Set<String> occupantSpecies,
                                                       Map<String, String> speciesByProfileCode,
                                                       ThiConfig config) {
        Set<String> unresolved = new TreeSet<>();
        Thresholds strictest = null;
        String drivingKey = null;
        String variant = VARIANT_STANDARD;
        boolean placeholder = false;

        boolean hasPoultry = false;
        boolean hasSwine = false;

        // First evaluate occupants that have explicit species profile codes.
        if (speciesByProfileCode != null && !speciesByProfileCode.isEmpty()) {
            for (Map.Entry<String, String> e : new TreeMap<>(speciesByProfileCode).entrySet()) {
                String profileCode = e.getKey() == null ? null : e.getKey().toUpperCase(Locale.ROOT);
                String broadSpecies = e.getValue();
                if (isPoultry(broadSpecies, profileCode)) hasPoultry = true;
                if (isSwine(broadSpecies, profileCode)) hasSwine = true;

                Thresholds t = null;
                String key = null;
                boolean isPh = false;
                if (profileCode != null && config.species().containsKey(profileCode)) {
                    t = config.species().get(profileCode);
                    key = profileCode;
                } else if (profileCode != null && PLACEHOLDER_PROFILE_THRESHOLDS.containsKey(profileCode)) {
                    t = PLACEHOLDER_PROFILE_THRESHOLDS.get(profileCode);
                    key = profileCode;
                    isPh = true;
                } else if (broadSpecies != null && config.species().containsKey(broadSpecies)) {
                    t = config.species().get(broadSpecies);
                    key = broadSpecies;
                }
                if (t == null) {
                    unresolved.add(profileCode != null ? profileCode : broadSpecies);
                    continue;
                }
                if (strictest == null || t.mild() < strictest.mild()
                        || (t.mild() == strictest.mild() && t.critical() < strictest.critical())) {
                    strictest = t;
                    drivingKey = key;
                    placeholder = isPh;
                } else if (isPh) {
                    placeholder = true;
                }
            }
        }

        // Also evaluate broad species without a profile override (preserves legacy callers).
        if (occupantSpecies != null) {
            for (String s : new TreeSet<>(occupantSpecies)) {
                if (isPoultry(s, null)) hasPoultry = true;
                if (isSwine(s, null)) hasSwine = true;
                Thresholds t = config.species().get(s);
                if (t == null) {
                    unresolved.add(s);
                    continue;
                }
                if (strictest == null || t.mild() < strictest.mild()
                        || (t.mild() == strictest.mild() && t.critical() < strictest.critical())) {
                    strictest = t;
                    drivingKey = s;
                }
            }
        }

        if (hasPoultry) {
            variant = VARIANT_POULTRY;
        } else if (hasSwine) {
            variant = VARIANT_SWINE;
        }

        if (!unresolved.isEmpty()) {
            return new ResolvedThresholds(null, variant, drivingKey, placeholder, List.copyOf(unresolved));
        }
        return new ResolvedThresholds(strictest, variant, drivingKey, placeholder, List.of());
    }

    /**
     * Evaluates a single cached day-ahead forecast row for a pen. Never coerces missing temperature or
     * humidity to 0, skips stale forecasts cleanly, and honors farm {@code allowPorcine} boundaries.
     */
    public static ForecastOutcome evaluateForecast(ForecastInput in) {
        if (in.thresholds() == null || in.species() == null || in.species().isEmpty()) {
            return new ForecastOutcome(null, "no active heat-sensitive occupants or thresholds", List.of());
        }
        Set<String> effectiveSpecies = new TreeSet<>(in.species());
        if (!in.allowPorcine()) {
            effectiveSpecies.removeIf(s -> "pig".equalsIgnoreCase(s) || "PIG".equalsIgnoreCase(s));
        }
        if (effectiveSpecies.isEmpty()) {
            return new ForecastOutcome(null, "porcine excluded by farm halal/allow_porcine policy", List.of());
        }
        Duration maxAge = in.maxAge() == null ? DEFAULT_FORECAST_MAX_AGE : in.maxAge();
        if (in.fetchedAt() == null || in.now() == null) {
            return new ForecastOutcome(null, "forecast missing fetched_at timestamp", List.of("fetched_at"));
        }
        if (Duration.between(in.fetchedAt().toInstant(), in.now()).compareTo(maxAge) > 0) {
            return new ForecastOutcome(null, "forecast is stale", List.of());
        }

        List<String> missing = new ArrayList<>();
        if (in.tempMaxC() == null) missing.add("temp_max_c");
        if (in.rhMeanPct() == null) missing.add("rh_mean_pct");
        if (!missing.isEmpty()) {
            return new ForecastOutcome(null, "forecast missing required weather fields", List.copyOf(missing));
        }
        if (in.rhMeanPct() < 0.0 || in.rhMeanPct() > 100.0) {
            return new ForecastOutcome(null, "forecast rh_mean_pct outside [0, 100]", List.of("rh_mean_pct"));
        }

        double projectedThi = FaunaThiModule.thi(in.tempMaxC(), in.rhMeanPct());
        Double hiC = heatIndexC(in.tempMaxC(), in.rhMeanPct());
        Thresholds t = in.thresholds();

        String severity = null;
        double threshold = t.mild();
        if (projectedThi >= t.critical()) {
            severity = "CRITICAL";
            threshold = t.critical();
        } else if (projectedThi >= t.mild()) {
            severity = "WARNING";
            threshold = t.mild();
        }
        if (severity == null) {
            return new ForecastOutcome(null, null, List.of());
        }
        return new ForecastOutcome(new ForecastWarning(
                in.forecastDate(),
                FORECAST_WARN_CODE,
                severity,
                round2(projectedThi),
                hiC == null ? null : round2(hiC),
                round2(in.tempMaxC()),
                round2(in.rhMeanPct()),
                in.rainMm() == null ? null : round2(in.rainMm()),
                threshold,
                in.isPlaceholder(),
                List.copyOf(effectiveSpecies)), null, List.of());
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
