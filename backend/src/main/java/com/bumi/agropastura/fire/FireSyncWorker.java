package com.bumi.agropastura.fire;

import com.bumi.agropastura.ops.WorkerRun;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/** Keeps every farm's fire watch data fresh. */
@Slf4j
@Component
class FireSyncWorker {

    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final RainSyncService rain;
    private final FireWeatherSyncService fireWeather;
    private final HotspotSyncService hotspots;
    private final boolean enabled;

    FireSyncWorker(FarmMapper farms, ModuleConfigService modules, RainSyncService rain,
                   FireWeatherSyncService fireWeather, HotspotSyncService hotspots,
                   @Value("${bumi.fire.enabled:true}") boolean fire,
                   @Value("${bumi.jobs.enabled:true}") boolean jobs) {
        this.farms = farms;
        this.modules = modules;
        this.rain = rain;
        this.fireWeather = fireWeather;
        this.hotspots = hotspots;
        this.enabled = fire && jobs;
    }

    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT1H")
    void scheduledRain() {
        if (!enabled) return;
        eachFarm(farm -> {
            rain.sync(farm.getId());
            try {
                fireWeather.sync(farm.getId());
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.error("fire weather sync of farm {} failed", farm.getId(), e);
            }
        });
    }

    @Scheduled(initialDelayString = "PT3M", fixedDelayString = "${bumi.fire.hotspot-interval:PT3H}")
    void scheduledHotspots() {
        if (enabled) eachFarm(farm -> hotspots.sync(farm.getId()));
    }

    /** One farm's failure never stops the others. */
    private void eachFarm(Consumer<Farm> action) {
        for (Farm farm : farms.selectList(null)) {
            try {
                if (modules.isEnabled(farm.getOrganizationId(), "field_ops")) action.accept(farm);
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.error("fire sync of farm {} failed", farm.getId(), e);
            }
        }
    }
}
