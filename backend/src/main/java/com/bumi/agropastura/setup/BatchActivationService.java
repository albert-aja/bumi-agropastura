package com.bumi.agropastura.setup;

import com.bumi.agropastura.security.TenantContext;
import com.bumi.agropastura.setup.SetupDtos.BatchActivationResultDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Idempotent auto-activation of scheduled {@code planned} crop batches when their
 * {@code start_date} arrives in the farm's local timezone. Never overwrites an
 * already active batch on the same (zone_id, subarea_key).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BatchActivationService {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Runs hourly so farms across timezones activate promptly after local midnight. */
    @Scheduled(cron = "${bumi.batch-activation.cron:0 15 * * * *}")
    public void scheduledRun() {
        TenantContext.asServer(() -> {
            List<UUID> farmIds = jdbc.queryForList(
                    "select distinct farm_id from batches where status = 'planned'",
                    UUID.class);
            for (UUID farmId : farmIds) {
                try {
                    BatchActivationResultDto res = activateDueForFarm(farmId, null);
                    if (res.activatedCount() > 0 || res.skippedConflictCount() > 0) {
                        log.info("batch auto-activation farm={} activated={} skippedConflicts={}",
                                farmId, res.activatedCount(), res.skippedConflictCount());
                    }
                } catch (Exception ex) {
                    log.warn("batch auto-activation failed for farm={}: {}", farmId, ex.getMessage());
                }
            }
            return null;
        });
    }

    @Transactional
    public BatchActivationResultDto activateDueForFarm(UUID farmId, UUID actorId) {
        String tzRaw = jdbc.query(
                "select timezone from farms where id = ?",
                rs -> rs.next() ? rs.getString("timezone") : "UTC",
                farmId);
        ZoneId zoneId;
        try {
            zoneId = ZoneId.of(tzRaw == null || tzRaw.isBlank() ? "UTC" : tzRaw);
        } catch (Exception ignored) {
            zoneId = ZoneId.of("UTC");
        }
        LocalDate farmToday = LocalDate.now(clock.withZone(zoneId));

        List<PlannedRow> due = jdbc.query(
                "select id, zone_id, subarea_key, start_date from batches"
                        + " where farm_id = ? and status = 'planned' and start_date <= ?"
                        + " order by start_date, id for update skip locked",
                (rs, i) -> new PlannedRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("zone_id", UUID.class),
                        rs.getString("subarea_key"),
                        rs.getDate("start_date").toLocalDate()),
                farmId, Date.valueOf(farmToday));

        List<UUID> activated = new ArrayList<>();
        List<UUID> skipped = new ArrayList<>();
        for (PlannedRow row : due) {
            Integer activeCount = jdbc.queryForObject(
                    "select count(*)::int from batches"
                            + " where farm_id = ? and zone_id = ? and subarea_key = ? and status = 'active'",
                    Integer.class,
                    farmId, row.zoneId(), row.subareaKey());
            if (activeCount != null && activeCount > 0) {
                skipped.add(row.id());
                continue;
            }
            int updated = jdbc.update(
                    "update batches set status = 'active', stage_updated_on = coalesce(stage_updated_on, ?)"
                            + " where farm_id = ? and id = ? and status = 'planned'",
                    Date.valueOf(farmToday), farmId, row.id());
            if (updated == 1) {
                activated.add(row.id());
                log.info("batch.auto_activated farm={} actor={} batch={} zone={} subarea={} startDate={} activatedOn={}",
                        farmId, actorId, row.id(), row.zoneId(), row.subareaKey(), row.startDate(), farmToday);
            }
        }
        return new BatchActivationResultDto(farmToday, activated.size(), skipped.size(), activated, skipped);
    }

    private record PlannedRow(UUID id, UUID zoneId, String subareaKey, LocalDate startDate) {}
}
