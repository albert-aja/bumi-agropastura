package com.bumi.agropastura.platform;

import com.bumi.agropastura.engine.modules.flora.FloraNpkModule;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.jobs.CascadeService;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Queues flora.npk at the date of a late soil input. One job is enough: the job cascades to the next day itself
 * (NutrientCascade). An input older than the cascade window is not backfilled, only reported.
 */
@Service
public class NutrientRecalcService {

    private final FarmMapper farms;
    private final JobQueue queue;
    private final CascadeService cascade;
    private final Clock clock;
    private final int maxDays;

    public NutrientRecalcService(FarmMapper farms, JobQueue queue, CascadeService cascade, Clock clock,
                                 @Value("${bumi.jobs.max-cascade-days:60}") int maxDays) {
        this.farms = farms;
        this.queue = queue;
        this.cascade = cascade;
        this.clock = clock;
        this.maxDays = maxDays;
    }

    public void lateInput(UUID farmId, UUID zoneId, LocalDate date) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(farms.selectById(farmId).getTimezone())));
        if (date.isAfter(today)) return; // not started: the nightly run of that day reads it
        if (date.isBefore(today.minusDays(maxDays))) {
            cascade.reportWindowExceeded(farmId, zoneId, zoneId, FloraNpkModule.KEY, date, date, maxDays);
            return;
        }
        queue.enqueue(new JobRequest(farmId, FloraNpkModule.KEY, "zone", zoneId, date, date, "late_data"));
    }
}
