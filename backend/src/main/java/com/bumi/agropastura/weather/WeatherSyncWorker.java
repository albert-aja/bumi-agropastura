package com.bumi.agropastura.weather;

import com.bumi.agropastura.ops.WorkerRun;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.function.Consumer;

/** Refreshes every farm's forecast, and imports yesterday's actuals before the 01:00 water balance run. */
@Slf4j
@Service
public class WeatherSyncWorker {

    private static final LocalTime ACTUALS_FROM = LocalTime.of(0, 30);

    private final FarmMapper farms;
    private final WeatherSyncService sync;
    private final Clock clock;
    private final boolean enabled;

    public WeatherSyncWorker(FarmMapper farms, WeatherSyncService sync, Clock clock,
                             @Value("${bumi.jobs.enabled:true}") boolean jobs) {
        this.farms = farms;
        this.sync = sync;
        this.clock = clock;
        this.enabled = jobs;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "${bumi.weather.forecast-interval:PT6H}")
    public void scheduledForecasts() {
        if (enabled) eachFarm(farm -> sync.sync(farm, false));
    }

    @Scheduled(cron = "0 */15 * * * *")
    public void scheduledActuals() {
        if (enabled) actualsTick();
    }

    public void actualsTick() {
        eachFarm(farm -> {
            LocalTime time = clock.instant().atZone(ZoneId.of(farm.getTimezone())).toLocalTime();
            if (time.isBefore(ACTUALS_FROM)) return;
            LocalDate done = sync.lastActualsDate(farm);
            if (done == null || done.isBefore(sync.today(farm).minusDays(1))) sync.sync(farm, true);
        });
    }

    /** One farm's failure never stops the others. */
    private void eachFarm(Consumer<Farm> action) {
        for (Farm farm : farms.selectList(null)) {
            try {
                action.accept(farm);
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.error("weather sync of farm {} failed", farm.getId(), e);
            }
        }
    }
}
