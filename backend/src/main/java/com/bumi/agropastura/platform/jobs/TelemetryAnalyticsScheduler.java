package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.CalcJobMapper;
import com.bumi.agropastura.mapper.DeviceMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.TelemetryAnalyticsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Every 15 minutes, per farm (farm-local dates), with reason {@code scheduled}:
 * <ul>
 *   <li>telemetry.health for every active device, for today (re-runs collapse while one is pending);</li>
 *   <li>telemetry.dewpoint for today, for every active zone with temp_c and rh_pct channels attached;</li>
 *   <li>once local time passes 01:00: telemetry.dewpoint and telemetry.residual (zones with a soil_moisture_mm
 *       channel) for yesterday, once per zone and day.</li>
 * </ul>
 */
@Slf4j
@Service
public class TelemetryAnalyticsScheduler {

    static final String REASON = "scheduled";
    private static final LocalTime YESTERDAY_FROM = LocalTime.of(1, 0);

    private final FarmMapper farms;
    private final DeviceMapper devices;
    private final CalcJobMapper jobs;
    private final JobQueue queue;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final boolean enabled;

    public TelemetryAnalyticsScheduler(FarmMapper farms, DeviceMapper devices, CalcJobMapper jobs, JobQueue queue,
                                       JdbcTemplate jdbc, Clock clock,
                                       @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.farms = farms;
        this.devices = devices;
        this.jobs = jobs;
        this.queue = queue;
        this.jdbc = jdbc;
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
        Instant now = clock.instant();
        for (Farm farm : farms.selectList(null)) {
            try {
                count += tickFarm(farm, now);
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.error("telemetry analytics of farm {} failed", farm.getId(), e);
            }
        }
        if (count > 0) log.info("telemetry analytics: enqueued {} jobs", count);
        return count;
    }

    private int tickFarm(Farm farm, Instant now) {
        int count = 0;
        ZoneId tz = ZoneId.of(farm.getTimezone());
        ZonedDateTime local = now.atZone(tz);
        LocalDate today = local.toLocalDate();
        LocalDate yesterday = today.minusDays(1);

        for (Device d : devices.selectList(new LambdaQueryWrapper<Device>()
                .eq(Device::getFarmId, farm.getId()).eq(Device::getStatus, "active"))) {
            if (enqueue(farm, TelemetryAnalyticsService.HEALTH, "device", d.getId(), today)) count++;
        }

        // today: sensors attached now; yesterday: sensors attached at any time during yesterday
        for (Map.Entry<UUID, Set<String>> z : zoneChannels(farm, now, now.plusMillis(1)).entrySet()) {
            if (hasDew(z.getValue())
                    && enqueue(farm, TelemetryAnalyticsService.DEWPOINT, "zone", z.getKey(), today)) count++;
        }
        if (!local.toLocalTime().isBefore(YESTERDAY_FROM)) {
            Instant yStart = yesterday.atStartOfDay(tz).toInstant();
            Instant yEnd = today.atStartOfDay(tz).toInstant();
            for (Map.Entry<UUID, Set<String>> z : zoneChannels(farm, yStart, yEnd).entrySet()) {
                if (hasDew(z.getValue())
                        && onceFor(farm, TelemetryAnalyticsService.DEWPOINT, z.getKey(), yesterday, yEnd)) count++;
                if (z.getValue().contains("soil_moisture_mm")
                        && onceFor(farm, TelemetryAnalyticsService.RESIDUAL, z.getKey(), yesterday, yEnd)) count++;
            }
        }
        return count;
    }

    private static boolean hasDew(Set<String> channels) {
        return channels.contains("temp_c") && channels.contains("rh_pct");
    }

    private boolean enqueue(Farm farm, String module, String subjectType, UUID subject, LocalDate date) {
        return queue.enqueue(new JobRequest(farm.getId(), module, subjectType, subject, date, date, REASON));
    }

    /**
     * Yesterday's closed-day job is scheduled once per zone and day (enqueue alone only dedupes pending jobs).
     * Only jobs created after that day ended count: the partial "today" jobs run during the day itself must not
     * stand in for the final run, since a partial-day run may raise but never resolve an alert.
     */
    private boolean onceFor(Farm farm, String module, UUID zone, LocalDate date, Instant dayEnd) {
        boolean exists = jobs.selectCount(new LambdaQueryWrapper<CalcJob>()
                .eq(CalcJob::getReason, REASON).eq(CalcJob::getModuleKey, module)
                .eq(CalcJob::getSubjectType, "zone").eq(CalcJob::getSubjectId, zone)
                .eq(CalcJob::getPeriodDate, date)
                .ge(CalcJob::getCreatedAt, dayEnd.atOffset(ZoneOffset.UTC))) > 0;
        return !exists && enqueue(farm, module, "zone", zone, date);
    }

    /** Channels attached to each active zone of the farm at any time in [from, to). */
    private Map<UUID, Set<String>> zoneChannels(Farm farm, Instant from, Instant to) {
        Map<UUID, Set<String>> out = new HashMap<>();
        jdbc.query("""
                select distinct a.target_id, ch->>'channel' as channel
                from device_attachments a
                join zones z on z.id = a.target_id and z.farm_id = a.farm_id and z.is_active
                join devices d on d.id = a.device_id
                join device_type_versions v on v.id = d.device_type_version_id
                cross join lateral jsonb_array_elements(v.channels) ch
                where a.farm_id = ? and a.target_type = 'zone' and a.valid_during && tstzrange(?, ?)
                  and ch->>'channel' in ('temp_c', 'rh_pct', 'soil_moisture_mm')""",
                rs -> {
                    out.computeIfAbsent(rs.getObject("target_id", UUID.class), k -> new HashSet<>())
                            .add(rs.getString("channel"));
                }, farm.getId(), Timestamp.from(from), Timestamp.from(to));
        return out;
    }
}
