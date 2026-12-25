package com.bumi.agropastura.weather;

import com.bumi.agropastura.dto.ApiDtos.ReadingRequest;
import com.bumi.agropastura.entity.FieldReading;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Which value wins, field by field, when yesterday's API actuals meet the zone's current reading. Only an empty field
 * or an earlier API import is ever changed; anything a person or sensor gave stays.
 */
public final class WeatherReadingMerger {

    public record Actuals(BigDecimal rainfallMm, BigDecimal tempMaxC, BigDecimal et0Mm) {}

    private static final String SOURCE = "weather_api";

    private record Field(BigDecimal value, String source, String quality) {}

    private WeatherReadingMerger() {}

    /** @return the revision to save, or empty when nothing would change */
    public static Optional<ReadingRequest> merge(UUID zoneId, LocalDate date, FieldReading old, Actuals a) {
        BigDecimal tempMax = a.tempMaxC();
        // a measured temp_min above the API's temp_max would make the day impossible: leave temp_max as it is
        if (old != null && tempMax != null && old.getTempMinC() != null && old.getTempMinC().compareTo(tempMax) > 0)
            tempMax = null;

        Field wasRain = old == null ? null
                : new Field(old.getRainfallMm(), old.getRainfallSource(), old.getRainfallQuality());
        Field wasTemp = old == null ? null
                : new Field(old.getTempMaxC(), old.getTempMaxSource(), old.getTempMaxQuality());
        Field wasEt0 = old == null ? null : new Field(old.getEt0Mm(), old.getEt0Source(), old.getEt0Quality());
        Field rain = field(wasRain, a.rainfallMm());
        Field temp = field(wasTemp, tempMax);
        Field et0 = field(wasEt0, a.et0Mm());

        boolean changed = old == null
                ? rain.value() != null || temp.value() != null || et0.value() != null
                : !Objects.equals(rain, wasRain) || !Objects.equals(temp, wasTemp) || !Objects.equals(et0, wasEt0);
        if (!changed) return Optional.empty();
        return Optional.of(new ReadingRequest(zoneId, date,
                rain.value(), rain.source(), rain.quality(),
                temp.value(), temp.source(), temp.quality(),
                et0.value(), et0.source(), et0.quality(),
                old == null ? null : old.getSoilMoistureMm(),
                old == null ? null : old.getSoilMoistureSource(),
                old == null ? null : old.getSoilMoistureQuality()));
    }

    /** Returns {@code was} itself when the field must not change. */
    private static Field field(Field was, BigDecimal api) {
        if (api == null) return was != null ? was : new Field(null, SOURCE, "missing");
        boolean open = was == null || "missing".equals(was.quality())
                || (SOURCE.equals(was.source()) && "imported".equals(was.quality()) && was.value().compareTo(api) != 0);
        return open ? new Field(api, SOURCE, "imported") : was;
    }
}
