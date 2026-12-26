package com.bumi.agropastura.platform;

import com.bumi.agropastura.engine.modules.flora.FloraNpkModule;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.jobs.CascadeService;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import com.bumi.agropastura.service.AlertService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Queues flora.npk at the date of a late soil or block ledger input. One job per affected zone is enough: the job
 * cascades to the next day itself (NutrientCascade). An input older than the cascade window is not backfilled, only
 * reported.
 */
@Service
public class NutrientRecalcService {

    public static final String UNALLOCATED = "UNALLOCATED_FERTILIZER_CREDIT";

    private final FarmMapper farms;
    private final JobQueue queue;
    private final CascadeService cascade;
    private final JdbcTemplate jdbc;
    private final AlertService alerts;
    private final Clock clock;
    private final int maxDays;

    public NutrientRecalcService(FarmMapper farms, JobQueue queue, CascadeService cascade, JdbcTemplate jdbc,
                                 AlertService alerts, Clock clock,
                                 @Value("${bumi.jobs.max-cascade-days:60}") int maxDays) {
        this.farms = farms;
        this.queue = queue;
        this.cascade = cascade;
        this.jdbc = jdbc;
        this.alerts = alerts;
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

    /** Queues flora.npk for every active zone of a block; returns how many zones were queued. */
    public int lateBlockInput(UUID farmId, UUID blockId, LocalDate date) {
        List<UUID> zoneIds = jdbc.queryForList(
                "select id from zones where farm_id = ? and block_id = ? and is_active and area_m2 > 0 order by id",
                UUID.class, farmId, blockId);
        for (UUID zoneId : zoneIds) {
            lateInput(farmId, zoneId, date);
        }
        return zoneIds.size();
    }

    /** Raises a non-auto-closing WARNING when a ledger input lands on a block with no active zones. */
    public void warnUnallocated(UUID farmId, String refId, UUID blockId, BigDecimal nKg, BigDecimal pKg,
                                BigDecimal kKg, LocalDate date, String detailKey) {
        alerts.raiseSystemAlert(farmId, null, refId + ":" + UNALLOCATED, UNALLOCATED, "WARNING",
                "A nutrient input of " + date + " went to a block without an active zone: it is not counted in any "
                        + "soil nutrient balance.",
                Map.of(detailKey, refId, "blockId", blockId.toString(),
                        "nKg", nKg, "pKg", pKg, "kKg", kKg), date);
    }
}
