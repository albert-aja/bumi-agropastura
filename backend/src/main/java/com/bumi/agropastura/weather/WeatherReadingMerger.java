package com.bumi.agropastura.weather;

import com.bumi.agropastura.dto.ApiDtos.ReadingRequest;
import com.bumi.agropastura.entity.FieldReading;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Which value wins, field by field, when daily weather actuals (or a late-arriving block rain gauge) meet a zone's
 * current reading. Only an empty/missing field or an earlier {@code weather_api} import is ever changed by API data;
 * anything a person ({@code manual}) or local sensor ({@code iot_sensor}) gave stays.
 */
public final class WeatherReadingMerger {

    public record Actuals(BigDecimal rainfallMm, BigDecimal tempMaxC, BigDecimal et0Mm,
                          BigDecimal tempMinC, BigDecimal rhMeanPct) {
        public Actuals(BigDecimal rainfallMm, BigDecimal tempMaxC, BigDecimal et0Mm) {
            this(rainfallMm, tempMaxC, et0Mm, null, null);
        }
    }

    private static final String API_SOURCE = "weather_api";
    private static final String IOT_SOURCE = "iot_sensor";
    private static final String MANUAL_SOURCE = "manual";

    private record Field(BigDecimal value, String source, String quality) {}

    private WeatherReadingMerger() {}

    /** @return the revision to save, or empty when nothing would change */
    public static Optional<ReadingRequest> merge(UUID zoneId, LocalDate date, FieldReading old, Actuals a) {
        return merge(zoneId, date, old, a, null, null);
    }

    /**
     * Merges Open-Meteo actuals with optional zone- and block-level daily rain gauge totals.
     *
     * <p>Deterministic rainfall precedence (per zone, per farm-local date):
     * <ol>
     *   <li>Zone {@code manual} reading (always wins)</li>
     *   <li>Zone-attached {@code RAIN_GAUGE} / {@code WEATHER_STATION} daily total (or existing {@code iot_sensor})</li>
     *   <li>Block-attached {@code RAIN_GAUGE} daily total</li>
     *   <li>Farm-centroid Open-Meteo {@code weather_api} import (fallback only)</li>
     * </ol>
     */
    public static Optional<ReadingRequest> merge(UUID zoneId, LocalDate date, FieldReading old, Actuals a,
                                                 BigDecimal zoneGaugeRainMm, BigDecimal blockGaugeRainMm) {
        Field wasRain = old == null ? null
                : new Field(old.getRainfallMm(), old.getRainfallSource(), old.getRainfallQuality());
        Field wasTempMax = old == null ? null
                : new Field(old.getTempMaxC(), old.getTempMaxSource(), old.getTempMaxQuality());
        Field wasEt0 = old == null ? null
                : new Field(old.getEt0Mm(), old.getEt0Source(), old.getEt0Quality());
        Field wasTempMin = old == null ? null
                : new Field(old.getTempMinC(), old.getTempMinSource(), old.getTempMinQuality());
        Field wasRhMean = old == null ? null
                : new Field(old.getRhMeanPct(), old.getRhMeanSource(), old.getRhMeanQuality());

        Field rain = resolveRainfall(wasRain, zoneGaugeRainMm, blockGaugeRainMm, a.rainfallMm());

        // Guard against impossible temp_min > temp_max (enforced by ck_readings_temp_order).
        BigDecimal incomingMax = a.tempMaxC();
        BigDecimal incomingMin = a.tempMinC();
        Field tempMax = field(wasTempMax, incomingMax);
        if (tempMax.value() != null && wasTempMin != null && wasTempMin.value() != null
                && wasTempMin.value().compareTo(tempMax.value()) > 0) {
            tempMax = wasTempMax;
        }
        Field tempMin = optionalField(wasTempMin, incomingMin);
        if (tempMin != null && tempMin.value() != null && tempMax.value() != null
                && tempMin.value().compareTo(tempMax.value()) > 0) {
            // Leave temp_min untouched rather than storing an inverted day.
            tempMin = wasTempMin;
        }

        Field et0 = field(wasEt0, a.et0Mm());
        Field rhMean = optionalField(wasRhMean, a.rhMeanPct());

        boolean changed = old == null
                ? rain.value() != null || tempMax.value() != null || et0.value() != null
                        || (tempMin != null && tempMin.value() != null)
                        || (rhMean != null && rhMean.value() != null)
                : !Objects.equals(rain, wasRain)
                        || !Objects.equals(tempMax, wasTempMax)
                        || !Objects.equals(et0, wasEt0)
                        || !Objects.equals(tempMin, wasTempMin)
                        || !Objects.equals(rhMean, wasRhMean);
        if (!changed) return Optional.empty();

        return Optional.of(new ReadingRequest(
                zoneId, date,
                rain.value(), rain.source(), rain.quality(),
                tempMax.value(), tempMax.source(), tempMax.quality(),
                et0.value(), et0.source(), et0.quality(),
                old == null ? null : old.getSoilMoistureMm(),
                old == null ? null : old.getSoilMoistureSource(),
                old == null ? null : old.getSoilMoistureQuality(),
                tempMin == null ? null : tempMin.value(),
                tempMin == null ? null : tempMin.source(),
                tempMin == null ? null : tempMin.quality(),
                rhMean == null ? null : rhMean.value(),
                rhMean == null ? null : rhMean.source(),
                rhMean == null ? null : rhMean.quality(),
                old == null ? null : old.getEt0ForecastMm(),
                old == null ? null : old.getEt0ForecastSource(),
                old == null ? null : old.getEt0ForecastQuality()));
    }

    /**
     * Applies a late-arriving block-level {@code RAIN_GAUGE} daily total to an existing zone reading.
     * Only populates rainfall when it is currently missing or came from {@code weather_api} — never overwrites
     * {@code manual}, {@code estimated}, or zone-level {@code iot_sensor} measurements.
     */
    public static Optional<ReadingRequest> applyBlockGaugeRainfall(UUID zoneId, LocalDate date, FieldReading old,
                                                                   BigDecimal blockGaugeRainMm) {
        if (blockGaugeRainMm == null) return Optional.empty();
        if (old != null && !isMissing(old.getRainfallQuality())
                && !(API_SOURCE.equals(old.getRainfallSource()) && "imported".equals(old.getRainfallQuality()))) {
            return Optional.empty();
        }
        Field rain = new Field(blockGaugeRainMm, IOT_SOURCE, "measured");
        Field tempMax = old == null ? new Field(null, API_SOURCE, "missing")
                : new Field(old.getTempMaxC(), old.getTempMaxSource(), old.getTempMaxQuality());
        Field et0 = old == null ? new Field(null, API_SOURCE, "missing")
                : new Field(old.getEt0Mm(), old.getEt0Source(), old.getEt0Quality());

        return Optional.of(new ReadingRequest(
                zoneId, date,
                rain.value(), rain.source(), rain.quality(),
                tempMax.value(), tempMax.source(), tempMax.quality(),
                et0.value(), et0.source(), et0.quality(),
                old == null ? null : old.getSoilMoistureMm(),
                old == null ? null : old.getSoilMoistureSource(),
                old == null ? null : old.getSoilMoistureQuality(),
                old == null ? null : old.getTempMinC(),
                old == null ? null : old.getTempMinSource(),
                old == null ? null : old.getTempMinQuality(),
                old == null ? null : old.getRhMeanPct(),
                old == null ? null : old.getRhMeanSource(),
                old == null ? null : old.getRhMeanQuality(),
                old == null ? null : old.getEt0ForecastMm(),
                old == null ? null : old.getEt0ForecastSource(),
                old == null ? null : old.getEt0ForecastQuality()));
    }

    /** Arithmetic mean of non-null gauge readings, rounded to 2 decimal places; null when none are valid. */
    public static BigDecimal meanOfValid(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) return null;
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (BigDecimal v : values) {
            if (v != null) {
                sum = sum.add(v);
                count++;
            }
        }
        if (count == 0) return null;
        return sum.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    private static Field resolveRainfall(Field was, BigDecimal zoneGaugeRainMm,
                                         BigDecimal blockGaugeRainMm, BigDecimal apiRainMm) {
        // 1. Zone manual reading always wins (when non-missing).
        if (was != null && !isMissing(was.quality()) && MANUAL_SOURCE.equals(was.source())) {
            return was;
        }
        // Any non-missing estimated/carried_forward reading is preserved against API/gauge overwrites.
        if (was != null && !isMissing(was.quality()) && !API_SOURCE.equals(was.source()) && !IOT_SOURCE.equals(was.source())) {
            return was;
        }
        // 2. Zone-attached RAIN_GAUGE / WEATHER_STATION daily total (or existing non-missing iot_sensor reading).
        if (was != null && !isMissing(was.quality()) && IOT_SOURCE.equals(was.source())) {
            return was;
        }
        if (zoneGaugeRainMm != null) {
            return new Field(zoneGaugeRainMm, IOT_SOURCE, "measured");
        }
        // 3. Block-attached RAIN_GAUGE daily total.
        if (blockGaugeRainMm != null) {
            return new Field(blockGaugeRainMm, IOT_SOURCE, "measured");
        }
        // 4. Farm-centroid Open-Meteo fallback.
        return field(was, apiRainMm);
    }

    private static boolean isMissing(String quality) {
        return quality == null || "missing".equals(quality);
    }

    /** Returns {@code was} itself when the required field must not change. */
    private static Field field(Field was, BigDecimal api) {
        if (api == null) return was != null ? was : new Field(null, API_SOURCE, "missing");
        boolean open = was == null || isMissing(was.quality())
                || (API_SOURCE.equals(was.source()) && "imported".equals(was.quality()) && was.value().compareTo(api) != 0);
        return open ? new Field(api, API_SOURCE, "imported") : was;
    }

    /**
     * Same precedence rules as {@link #field}, for optional columns where {@code null} quality means "never reported".
     * Returns {@code null} when neither {@code was} nor {@code api} carries a value so no spurious row is written.
     */
    private static Field optionalField(Field was, BigDecimal api) {
        if (api == null) return was;
        boolean open = was == null || isMissing(was.quality())
                || (API_SOURCE.equals(was.source()) && "imported".equals(was.quality()) && was.value().compareTo(api) != 0);
        return open ? new Field(api, API_SOURCE, "imported") : was;
    }
}
