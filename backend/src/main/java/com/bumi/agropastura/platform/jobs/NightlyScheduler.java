package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Batch;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.BatchMapper;
import com.bumi.agropastura.mapper.CalcJobMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/** Enqueues one nightly water job per active zone for the farm's local yesterday, once local time passes 01:00. */
@Slf4j
@Service
public class NightlyScheduler {

    static final String MODULE = "water_balance";
    static final String SUBJECT = "zone";
    private static final LocalTime START = LocalTime.of(1, 0);

    private final FarmMapper farms;
    private final ZoneMapper zones;
    private final BatchMapper batches;
    private final CalcJobMapper jobs;
    private final JobQueue queue;
    private final Clock clock;
    private final boolean enabled;

    public NightlyScheduler(FarmMapper farms, ZoneMapper zones, BatchMapper batches, CalcJobMapper jobs,
                            JobQueue queue, Clock clock, @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.farms = farms;
        this.zones = zones;
        this.batches = batches;
        this.jobs = jobs;
        this.queue = queue;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Scheduled(cron = "0 */15 * * * *")
    public void scheduled() {
        if (enabled) tick();
    }

    /** @return number of jobs enqueued */
    public int tick() {
        int count = 0;
        for (Farm farm : farms.selectList(null)) {
            try {
                count += tickFarm(farm);
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.error("nightly of farm {} failed", farm.getId(), e);
            }
        }
        if (count > 0) log.info("nightly: enqueued {} jobs", count);
        return count;
    }

    private int tickFarm(Farm farm) {
        ZonedDateTime local = clock.instant().atZone(ZoneId.of(farm.getTimezone()));
        if (local.toLocalTime().isBefore(START)) return 0;
        LocalDate target = local.toLocalDate().minusDays(1);
        List<Zone> active = zones.selectList(new LambdaQueryWrapper<Zone>()
                .eq(Zone::getFarmId, farm.getId()).eq(Zone::getIsActive, true));
        int count = 0;
        for (Zone z : active) {
            if (z.getSoilProfileVersionId() == null || !hasActiveBatch(z, target) || nightlyExists(z, target)) continue;
            if (queue.enqueue(new JobRequest(farm.getId(), MODULE, SUBJECT, z.getId(), target, target, "nightly")))
                count++;
        }
        return count;
    }

    private boolean hasActiveBatch(Zone z, LocalDate target) {
        return batches.selectCount(new LambdaQueryWrapper<Batch>()
                .eq(Batch::getZoneId, z.getId()).eq(Batch::getStatus, "active").eq(Batch::getSubareaKey, "")
                .le(Batch::getStartDate, target)
                .and(w -> w.isNull(Batch::getEndDate).or().gt(Batch::getEndDate, target))) > 0;
    }

    private boolean nightlyExists(Zone z, LocalDate target) {
        return jobs.selectCount(new LambdaQueryWrapper<CalcJob>()
                .eq(CalcJob::getReason, "nightly").eq(CalcJob::getModuleKey, MODULE)
                .eq(CalcJob::getSubjectType, SUBJECT).eq(CalcJob::getSubjectId, z.getId())
                .eq(CalcJob::getPeriodDate, target)) > 0;
    }
}
