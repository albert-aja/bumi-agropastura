package com.bumi.agropastura.weather;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** A source of daily and hourly weather for one place. A value the source does not give is null, never 0. */
public interface WeatherProvider {

    record Location(BigDecimal latitude, BigDecimal longitude, BigDecimal elevationM, String timezone) {}

    record DailyWeather(LocalDate date, BigDecimal rainMm, Integer rainProbPct, BigDecimal tempMaxC,
                        BigDecimal tempMinC, BigDecimal rhMeanPct, BigDecimal windMaxKmh, BigDecimal et0Mm,
                        Integer weatherCode) {}

    record HourlyWeather(OffsetDateTime time, BigDecimal rainMm, Integer rainProbPct, BigDecimal windKmh) {}

    record WeatherBundle(List<DailyWeather> days, List<HourlyWeather> hours) {}

    /** The message is safe to store and show: it carries no URL, key or response body. */
    class WeatherProviderException extends RuntimeException {
        public WeatherProviderException(String message) { super(message); }
    }

    String name();

    /** Yesterday plus the next seven days, by the location's own calendar. */
    List<DailyWeather> fetch(Location location);

    /**
     * Batched daily weather for an explicit inclusive date range in the location's own calendar.
     * Implementations that support historical windows should issue a single HTTP request covering the range.
     */
    default List<DailyWeather> fetch(Location location, LocalDate startDate, LocalDate endDate) {
        return fetch(location);
    }

    /** Daily and hourly weather in a single fetch when supported by the provider. */
    default WeatherBundle fetchBundle(Location location) {
        return new WeatherBundle(fetch(location), List.of());
    }

    /** Daily range plus hourly weather in a single fetch when supported by the provider. */
    default WeatherBundle fetchBundle(Location location, LocalDate startDate, LocalDate endDate) {
        return new WeatherBundle(fetch(location, startDate, endDate), List.of());
    }
}
