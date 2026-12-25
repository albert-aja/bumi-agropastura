package com.bumi.agropastura.weather;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.service.InputService;
import com.bumi.agropastura.weather.WeatherDtos.WeatherForecastDayDto;
import com.bumi.agropastura.weather.WeatherDtos.WeatherForecastResponseDto;
import com.bumi.agropastura.weather.WeatherProvider.DailyWeather;
import com.bumi.agropastura.weather.WeatherProvider.Location;
import com.bumi.agropastura.weather.WeatherProvider.WeatherProviderException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.List;

/** Fetches one farm's weather: the forecast goes to its own table, yesterday's actuals into the zones' readings. */
@Slf4j
@Service
public class WeatherSyncService {

    private final WeatherProvider provider;
    private final WeatherForecastMapper forecasts;
    private final WeatherSyncStatusMapper statuses;
    private final ZoneMapper zones;
    private final FieldReadingMapper readings;
    private final InputService inputs;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled;

    public WeatherSyncService(WeatherProvider provider, WeatherForecastMapper forecasts,
                              WeatherSyncStatusMapper statuses, ZoneMapper zones, FieldReadingMapper readings,
                              InputService inputs, PlatformTransactionManager txManager, Clock clock,
                              @Value("${bumi.weather.enabled:true}") boolean enabled) {
        this.provider = provider;
        this.forecasts = forecasts;
        this.statuses = statuses;
        this.zones = zones;
        this.readings = readings;
        this.inputs = inputs;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.enabled = enabled;
    }

    /** The HTTP call is made outside any transaction. */
    public void sync(Farm farm, boolean importActuals) {
        if (!enabled) return;
        if (!hasCoordinates(farm)) {
            record(farm, "skipped_no_coords", null, null, null);
            return;
        }
        List<DailyWeather> days;
        try {
            days = provider.fetch(new Location(farm.getLatitude(), farm.getLongitude(), farm.getElevationM(),
                    farm.getTimezone()));
        } catch (WeatherProviderException e) {
            log.warn("weather for farm {} failed: {}", farm.getId(), e.getMessage());
            record(farm, "failed", e.getMessage(), null, null);
            return;
        }
        LocalDate today = today(farm);
        OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
        tx.executeWithoutResult(s -> days.stream().filter(d -> !d.date().isBefore(today))
                .forEach(d -> forecasts.upsert(row(farm, d, now))));
        LocalDate yesterday = today.minusDays(1);
        boolean imported = importActuals && days.stream().filter(d -> d.date().equals(yesterday)).findFirst()
                .map(d -> importActuals(farm, d)).orElse(false);
        record(farm, "ok", null, now, imported ? yesterday : null);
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
        return new WeatherForecastResponseDto(farm.getId(), located,
                status == null ? provider.name() : status.getProvider(),
                status == null ? null : status.getLastFetchedAt(),
                status == null ? null : status.getLastStatus(),
                status == null ? null : status.getLastError(), days);
    }

    public LocalDate today(Farm farm) {
        return clock.instant().atZone(ZoneId.of(farm.getTimezone())).toLocalDate();
    }

    public LocalDate lastActualsDate(Farm farm) {
        WeatherSyncStatus status = statuses.selectById(farm.getId());
        return status == null ? null : status.getLastActualsDate();
    }

    /** @return true when the day is finished: the API had values and every active zone took them */
    private boolean importActuals(Farm farm, DailyWeather day) {
        var actuals = new WeatherReadingMerger.Actuals(day.rainMm(), day.tempMaxC(), day.et0Mm());
        if (day.rainMm() == null && day.tempMaxC() == null && day.et0Mm() == null) return false;
        boolean complete = true;
        for (Zone zone : zones.selectList(new LambdaQueryWrapper<Zone>()
                .eq(Zone::getFarmId, farm.getId()).eq(Zone::getIsActive, true))) {
            try {
                tx.executeWithoutResult(s -> {
                    readings.lock(InputService.lockKey(zone.getId(), day.date()));
                    WeatherReadingMerger.merge(zone.getId(), day.date(),
                                    inputs.current(zone.getId(), day.date()), actuals)
                            .ifPresent(r -> inputs.saveReading(zone, r, null));
                });
            } catch (RuntimeException e) {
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
