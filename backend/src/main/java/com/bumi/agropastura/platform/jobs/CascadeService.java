package com.bumi.agropastura.platform.jobs;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.RunResultDto;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.WaterBalanceSnapshot;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.WaterBalanceSnapshotMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.bumi.agropastura.platform.jobs.CascadePlanner.CascadeDecision;
import com.bumi.agropastura.platform.jobs.CascadePlanner.ResultChange;
import com.bumi.agropastura.service.AlertService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Plans and enqueues follow-up jobs after a job is done. Runs inside the job's transaction (JobWorker), after
 * RunService.run, so the zone's advisory lock is still held.
 *
 * <p>"changed" compares the latest accepted snapshot captured <em>before</em> the run with the latest accepted one
 * after it (closing, water status, outputs). It is captured up front because rows written in one transaction share
 * created_at, which would make an after-the-fact "previous" lookup ambiguous.
 */
@Slf4j
@Service
public class CascadeService {

    private static final String WATER = "water_balance";
    static final String CAP_CODE = "RECALC_WINDOW_EXCEEDED";

    private final WaterBalanceSnapshotMapper snapshots;
    private final ZoneMapper zones;
    private final FarmMapper farms;
    private final JobQueue queue;
    private final ModuleRegistry registry;
    private final AlertService alerts;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final int maxCascadeDays;

    public CascadeService(WaterBalanceSnapshotMapper snapshots, ZoneMapper zones, FarmMapper farms, JobQueue queue,
                          ModuleRegistry registry, AlertService alerts, Clock clock, int maxCascadeDays) {
        this(snapshots, zones, farms, queue, registry, alerts, clock, null, maxCascadeDays);
    }

    @Autowired
    public CascadeService(WaterBalanceSnapshotMapper snapshots, ZoneMapper zones, FarmMapper farms, JobQueue queue,
                          ModuleRegistry registry, AlertService alerts, Clock clock, JdbcTemplate jdbc,
                          @Value("${bumi.jobs.max-cascade-days:60}") int maxCascadeDays) {
        this.snapshots = snapshots;
        this.zones = zones;
        this.farms = farms;
        this.queue = queue;
        this.registry = registry;
        this.alerts = alerts;
        this.clock = clock;
        this.jdbc = jdbc;
        this.maxCascadeDays = maxCascadeDays;
    }

    /** The accepted snapshot currently marked latest for the job's zone and date (call before running the job). */
    public Optional<WaterBalanceSnapshot> latestAcceptedBefore(CalcJob job) {
        if (!isWaterZone(job)) return Optional.empty();
        return Optional.ofNullable(latestAccepted(job.getSubjectId(), job.getPeriodDate()));
    }

    public void afterRun(CalcJob job, RunResultDto result, Optional<WaterBalanceSnapshot> before) {
        if (!isWaterZone(job)) return; // only water_balance/zone is executable in F0

        boolean accepted = result.snapshot() != null && "accepted".equals(result.snapshot().acceptanceStatus());
        boolean changed = !result.replayed() && accepted && changed(job, before.orElse(null));
        int moduleVersion = result.snapshot() != null ? result.snapshot().moduleVersion() : 1;
        List<UUID> activeBatchIds = (changed && moduleVersion >= 2)
                ? activeBatchesOnDate(job.getFarmId(), job.getSubjectId(), job.getPeriodDate())
                : List.of();

        ResultChange change = new ResultChange(job.getModuleKey(), job.getSubjectType(), job.getSubjectId(),
                job.getFarmId(), job.getPeriodDate(), job.getOriginDate(), accepted, changed,
                latestCalculatedDate(job), job.getReason());
        CascadeDecision decision = CascadePlanner.plan(change, registry, maxCascadeDays, moduleVersion, activeBatchIds);

        decision.jobs().forEach(queue::enqueue); // false = an equivalent pending job already exists: fine

        if (decision.capExceeded()) {
            reportWindowExceeded(job.getSubjectId(), job.getModuleKey(), job.getOriginDate(), decision.staleFrom(),
                    maxCascadeDays);
        }
    }

    /** Raises RECALC_WINDOW_EXCEEDED: results of the zone from staleFrom on are not recalculated for this origin. */
    public void reportWindowExceeded(UUID zoneId, String moduleKey, LocalDate origin, LocalDate staleFrom, int maxDays) {
        reportWindowExceeded(zones.selectById(zoneId).getFarmId(), zoneId, zoneId, moduleKey, origin, staleFrom, maxDays);
    }

    /** As above for any subject; {@code zoneId} null raises it on the farm, one alert per subject and module (water keeps its old key). */
    public void reportWindowExceeded(UUID farmId, UUID zoneId, UUID subjectId, String moduleKey, LocalDate origin,
                                     LocalDate staleFrom, int maxDays) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("staleFrom", staleFrom.toString());
        details.put("originDate", origin.toString());
        details.put("maxCascadeDays", maxDays);
        details.put("moduleKey", moduleKey);
        String message = "Late data from " + origin + " needs recalculation beyond the " + maxDays + "-day window; "
                + moduleKey + " results from " + staleFrom + " onward were not recalculated and may be stale.";
        // alert dates are farm-local, like every other day in the system
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(farms.selectById(farmId).getTimezone())));
        alerts.raiseSystemAlert(farmId, zoneId, subjectId + (WATER.equals(moduleKey) ? "" : ":" + moduleKey) + ":" + CAP_CODE, CAP_CODE, "WARNING", message, details, today);
        log.warn("cascade cap reached for {} {} origin {}: stale from {}", moduleKey, subjectId, origin, staleFrom);
    }

    private boolean changed(CalcJob job, WaterBalanceSnapshot before) {
        if (before == null) return true; // first accepted result for this day
        WaterBalanceSnapshot now = latestAccepted(job.getSubjectId(), job.getPeriodDate());
        if (now == null) return true;    // cannot happen after an accepted run; be safe and propagate
        if (now.getId().equals(before.getId())) return false;
        return !sameNumber(before.getClosingMm(), now.getClosingMm())
                || !Objects.equals(before.getWaterStatus(), now.getWaterStatus())
                || !Objects.equals(before.getOutputs(), now.getOutputs());
    }

    private WaterBalanceSnapshot latestAccepted(UUID zoneId, LocalDate date) {
        return snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getZoneId, zoneId).eq(WaterBalanceSnapshot::getSnapshotDate, date)
                .eq(WaterBalanceSnapshot::getIsLatestAccepted, true));
    }

    /** Max snapshot_date of the zone (accepted or not): the cascade never runs past what was ever calculated. */
    private LocalDate latestCalculatedDate(CalcJob job) {
        WaterBalanceSnapshot last = snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .select(WaterBalanceSnapshot::getSnapshotDate)
                .eq(WaterBalanceSnapshot::getZoneId, job.getSubjectId())
                .orderByDesc(WaterBalanceSnapshot::getSnapshotDate).last("limit 1"));
        return last == null ? null : last.getSnapshotDate();
    }

    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private List<UUID> activeBatchesOnDate(UUID farmId, UUID zoneId, LocalDate date) {
        if (jdbc == null) return List.of();
        return jdbc.queryForList(
                "select id from batches"
                        + " where farm_id = ? and zone_id = ?"
                        + "   and status = 'active'"
                        + "   and start_date <= ?"
                        + "   and (end_date is null or end_date > ?)"
                        + " order by id",
                UUID.class, farmId, zoneId, date, date);
    }

    private static boolean isWaterZone(CalcJob job) {
        return "water_balance".equals(job.getModuleKey()) && "zone".equals(job.getSubjectType());
    }
}
