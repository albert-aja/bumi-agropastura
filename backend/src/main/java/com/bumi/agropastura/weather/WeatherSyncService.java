package com.bumi.agropastura.weather;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.service.InputService;
import com.bumi.agropastura.weather.WeatherBackfillPlanner.DateRange;
import com.bumi.agropastura.weather.WeatherDtos.WeatherForecastDayDto;
import com.bumi.agropastura.weather.WeatherDtos.WeatherForecastHourDto;
import com.bumi.agropastura.weather.WeatherDtos.WeatherForecastResponseDto;
import com.bumi.agropastura.weather.WeatherProvider.DailyWeather;
import com.bumi.agropastura.weather.WeatherProvider.HourlyWeather;
import com.bumi.agropastura.weather.WeatherProvider.Location;
import com.bumi.agropastura.weather.WeatherProvider.WeatherBundle;
import com.bumi.agropastura.weather.WeatherProvider.WeatherProviderException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Fetches one farm's weather: the forecast goes to its own table, and completed farm-local daily actuals
 * (including automatic multi-day outage backfill capped at {@code bumi.weather.backfill-max-days}) are merged
 * into active zones' readings while respecting manual and local {@code RAIN_GAUGE} / {@code WEATHER_STATION}
 * precedence.
 */
@Slf4j
@Service
public class WeatherSyncService {

    private final WeatherProvider provider;
    private final WeatherForecastMapper forecasts;
    private final WeatherHourlyForecastMapper hourlyForecasts;
    private final WeatherSyncStatusMapper statuses;
    private final ZoneMapper zones;
    private final FieldReadingMapper readings;
    private final InputService inputs;
    private final RainGaugeLookup rainGauges;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled;
    private final int backfillMaxDays;

    public WeatherSyncService(WeatherProvider provider, WeatherForecastMapper forecasts,
                              WeatherHourlyForecastMapper hourlyForecasts,
                              WeatherSyncStatusMapper statuses, ZoneMapper zones, FieldReadingMapper readings,
                              InputService inputs, RainGaugeLookup rainGauges, PlatformTransactionManager txManager,
                              Clock clock,
                              @Value("${bumi.weather.enabled:true}") boolean enabled,
                              @Value("${bumi.weather.backfill-max-days:14}") int backfillMaxDays) {
        this.provider = provider;
        this.forecasts = forecasts;
        this.hourlyForecasts = hourlyForecasts;
        this.statuses = statuses;
        this.zones = zones;
        this.readings = readings;
        this.inputs = inputs;
        this.rainGauges = rainGauges;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.enabled = enabled;
        this.backfillMaxDays = backfillMaxDays;
    }

    /** The HTTP call is made outside any transaction. */
    public void sync(Farm farm, boolean importActuals) {
        if (!enabled) return;
        if (!hasCoordinates(farm)) {
            record(farm, "skipped_no_coords", null, null, null);
            return;
        }
        LocalDate today = today(farm);
        Optional<DateRange> backfillRange = importActuals
                ? WeatherBackfillPlanner.plan(lastActualsDate(farm), today, backfillMaxDays)
                : Optional.empty();

        Location location = new Location(farm.getLatitude(), farm.getLongitude(), farm.getElevationM(),
                farm.getTimezone());
        WeatherBundle bundle;
        try {
            if (backfillRange.isPresent()) {
                DateRange range = backfillRange.get();
                bundle = provider.fetchBundle(location, range.startDate(), today.plusDays(7));
            } else {
                bundle = provider.fetchBundle(location);
            }
        } catch (WeatherProviderException e) {
            WorkerRun.failed(e);
            log.warn("weather for farm {} failed: {}", farm.getId(), e.getMessage());
            record(farm, "failed", e.getMessage(), null, null);
            return;
        }

        List<DailyWeather> days = bundle.days();
        List<HourlyWeather> hours = bundle.hours();
        OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
        OffsetDateTime nowHour = now.truncatedTo(ChronoUnit.HOURS);
        OffsetDateTime horizon = nowHour.plusHours(48);
        tx.executeWithoutResult(s -> {
            days.stream().filter(d -> !d.date().isBefore(today))
                    .forEach(d -> forecasts.upsert(row(farm, d, now)));
            hours.stream().filter(h -> !h.time().isBefore(nowHour) && !h.time().isAfter(horizon))
                    .forEach(h -> hourlyForecasts.upsert(hourlyRow(farm, h, now)));
            hourlyForecasts.deleteBefore(farm.getId(), nowHour.minusHours(24));
        });

        LocalDate completedUpTo = null;
        if (backfillRange.isPresent()) {
            completedUpTo = importActualsRange(farm, backfillRange.get(), days);
        }
        record(farm, "ok", null, now, completedUpTo);
    }

    public WeatherForecastResponseDto forecast(Farm farm) {
        WeatherSyncStatus status = statuses.selectById(farm.getId());
        boolean located = hasCoordinates(farm);
        List<WeatherForecastDayDto> days = !located ? List.of() : forecasts.selectList(
                        new LambdaQueryWrapper<WeatherForecast>().eq(WeatherForecast::getFarmId, farm.getId())
                                .ge(WeatherForecast::getForecastDate, today(farm))
                                .orderByAsc(WeatherForecast::getForecastDate))
                .stream().map(f -> new WeatherForecastDayDto(f.getForecastDate(), f.getRainMm(), f.getRainProbPct(),
                        f.getTempMaxC(), f.getTempMinC(), f.getRhMeanPct(), f.getWindMaxKmh(), f.getEt0FaoMm(),
                        f.getWeatherCode()))
                .toList();
        OffsetDateTime nowHour = clock.instant().atOffset(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS);
        List<WeatherForecastHourDto> hours = !located ? List.of() : hourlyForecasts.selectList(
                        new LambdaQueryWrapper<WeatherHourlyForecast>()
                                .eq(WeatherHourlyForecast::getFarmId, farm.getId())
                                .ge(WeatherHourlyForecast::getForecastHour, nowHour)
                                .le(WeatherHourlyForecast::getForecastHour, nowHour.plusHours(48))
                                .orderByAsc(WeatherHourlyForecast::getForecastHour))
                .stream().map(h -> new WeatherForecastHourDto(
                        h.getForecastHour(), h.getRainMm(), h.getRainProbPct(), h.getWindKmh()))
                .toList();
        return new WeatherForecastResponseDto(farm.getId(), located,
                status == null ? provider.name() : status.getProvider(),
                status == null ? null : status.getLastFetchedAt(),
                status == null ? null : status.getLastStatus(),
                status == null ? null : status.getLastError(), days, hours);
    }

    public LocalDate today(Farm farm) {
        return clock.instant().atZone(ZoneId.of(farm.getTimezone())).toLocalDate();
    }

    public LocalDate lastActualsDate(Farm farm) {
        WeatherSyncStatus status = statuses.selectById(farm.getId());
        return status == null ? null : status.getLastActualsDate();
    }

    /**
     * Imports each missing farm-local day in chronological order. A day the provider lacks, or one that fails,
     * is skipped and later days still import. Returns the last day before the first gap, so the gap is retried
     * on the next sync; null when the first day is the gap.
     */
    private LocalDate importActualsRange(Farm farm, DateRange range, List<DailyWeather> fetched) {
        Map<LocalDate, DailyWeather> byDate = fetched.stream()
                .collect(Collectors.toMap(DailyWeather::date, Function.identity(), (a, b) -> b));
        List<Zone> activeZones = zones.selectList(new LambdaQueryWrapper<Zone>()
                .eq(Zone::getFarmId, farm.getId()).eq(Zone::getIsActive, true));
        ZoneId tz = ZoneId.of(farm.getTimezone());

        LocalDate lastCompleted = null;
        boolean gap = false;
        for (LocalDate d = range.startDate(); !d.isAfter(range.endDate()); d = d.plusDays(1)) {
            DailyWeather day = byDate.get(d);
            if (day == null || !importActualsDay(farm, activeZones, tz, day)) {
                gap = true;
            } else if (!gap) {
                lastCompleted = d;
            }
        }
        return lastCompleted;
    }

    /** @return true when the day is finished: the API had at least one actual value and every active zone processed */
    private boolean importActualsDay(Farm farm, List<Zone> activeZones, ZoneId tz, DailyWeather day) {
        var actuals = new WeatherReadingMerger.Actuals(
                day.rainMm(), day.tempMaxC(), day.et0Mm(), day.tempMinC(), day.rhMeanPct());
        if (day.rainMm() == null && day.tempMaxC() == null && day.et0Mm() == null
                && day.tempMinC() == null && day.rhMeanPct() == null) {
            return false;
        }
        Map<UUID, Optional<BigDecimal>> blockRainCache = new HashMap<>();
        boolean complete = true;
        for (Zone zone : activeZones) {
            try {
                Optional<BigDecimal> zoneRain = rainGauges.zoneDailyRainMm(farm.getId(), zone.getId(), day.date(), tz);
                Optional<BigDecimal> blockRain = zone.getBlockId() == null ? Optional.empty()
                        : blockRainCache.computeIfAbsent(zone.getBlockId(),
                                bid -> rainGauges.blockDailyRainMm(farm.getId(), bid, day.date(), tz));
                tx.executeWithoutResult(s -> {
                    readings.lock(InputService.lockKey(zone.getId(), day.date()));
                    WeatherReadingMerger.merge(zone.getId(), day.date(),
                                    inputs.current(zone.getId(), day.date()), actuals,
                                    zoneRain.orElse(null), blockRain.orElse(null))
                            .ifPresent(r -> inputs.saveReading(zone, r, null));
                });
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.error("weather actuals for zone {} on {} failed", zone.getId(), day.date(), e);
                complete = false;
            }
        }
        return complete;
    }

    private WeatherForecast row(Farm farm, DailyWeather d, OffsetDateTime fetchedAt) {
        WeatherForecast f = new WeatherForecast();
        f.setFarmId(farm.getId());
        f.setProvider(provider.name());
        f.setForecastDate(d.date());
        f.setFetchedAt(fetchedAt);
        f.setRainMm(d.rainMm());
        f.setRainProbPct(d.rainProbPct());
        f.setTempMaxC(d.tempMaxC());
        f.setTempMinC(d.tempMinC());
        f.setRhMeanPct(d.rhMeanPct());
        f.setWindMaxKmh(d.windMaxKmh());
        f.setEt0FaoMm(d.et0Mm());
        f.setWeatherCode(d.weatherCode());
        return f;
    }

    private WeatherHourlyForecast hourlyRow(Farm farm, HourlyWeather h, OffsetDateTime fetchedAt) {
        WeatherHourlyForecast row = new WeatherHourlyForecast();
        row.setFarmId(farm.getId());
        row.setProvider(provider.name());
        row.setForecastHour(h.time());
        row.setFetchedAt(fetchedAt);
        row.setRainMm(h.rainMm());
        row.setRainProbPct(h.rainProbPct());
        row.setWindKmh(h.windKmh());
        return row;
    }

    private void record(Farm farm, String status, String error, OffsetDateTime fetchedAt, LocalDate actualsDate) {
        WeatherSyncStatus s = new WeatherSyncStatus();
        s.setFarmId(farm.getId());
        s.setProvider(provider.name());
        s.setLastStatus(status);
        s.setLastError(error);
        s.setLastFetchedAt(fetchedAt);
        s.setLastActualsDate(actualsDate);
        statuses.upsert(s);
    }

    private static boolean hasCoordinates(Farm farm) {
        return farm.getLatitude() != null && farm.getLongitude() != null;
    }
}
