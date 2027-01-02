package com.bumi.agropastura.cycles;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.HerdEventService;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ends a production cycle by hand. */
@Service
@RequiredArgsConstructor
public class CycleCloseService {

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final DomainEventPublisher events;
    private final HerdEventService herds;

    private record Flock(LocalDate closedOn, LocalDate placedOn) {}

    private record Batch(String status, LocalDate start) {}

    /** The crops of one zone, newest first. */
    public List<CycleDtos.CropBatch> cropBatches(UUID farmId, UUID zoneId) {
        return jdbc.query("select b.id, p.code, b.start_date, b.end_date - 1 as last_day, b.status, b.stratum"
                        + " from batches b join crop_profile_versions v on v.id = b.crop_profile_version_id"
                        + " join crop_profiles p on p.id = v.crop_profile_id"
                        + " where b.farm_id = ? and b.zone_id = ?"
                        + " order by b.start_date desc, (b.stratum is not null), b.stratum",
                (rs, n) -> new CycleDtos.CropBatch(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getObject("start_date", LocalDate.class), rs.getObject("last_day", LocalDate.class),
                        rs.getString("status"), rs.getString("stratum")),
                farmId, zoneId);
    }

    /** {@code lastDay} is the last day the crop was in the ground; the stored end date is the day after. */
    @Transactional
    public void closeCrop(UUID farmId, UUID batchId, LocalDate lastDay, UUID user) {
        Batch batch = jdbc.query("select status, start_date from batches where farm_id = ? and id = ? for update",
                        (rs, i) -> new Batch(rs.getString("status"), rs.getObject("start_date", LocalDate.class)),
                        farmId, batchId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (!"active".equals(batch.status())) {
            throw new ConflictException("only an active crop can be closed");
        }
        if (lastDay.isAfter(today(farmId))) {
            throw new IllegalArgumentException("lastDay is in the future");
        }
        if (lastDay.isBefore(batch.start())) {
            throw new IllegalArgumentException("lastDay is before the crop started");
        }
        // that harvest would fall outside its own cycle
        if (Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from trace_lots where farm_id = ?"
                        + " and source_batch_id = ? and voided_at is null and harvested_on > ?)",
                Boolean.class, farmId, batchId, Date.valueOf(lastDay)))) {
            throw new ConflictException("a harvest is recorded after lastDay");
        }
        jdbc.update("update batches set status = 'closed', end_date = ? where id = ?",
                Date.valueOf(lastDay.plusDays(1)), batchId);
        events.publish(farmId, DomainEventPublisher.CYCLE_CLOSED, CycleType.BATCH.dbValue(), batchId,
                Map.of("type", CycleType.BATCH.dbValue()));
    }

    /**
     * Every animal must be explained first: no head left and no open trip. {@code placedOn} is read only when the
     * flock has no placement date yet.
     */
    @Transactional
    public void closeHerd(UUID farmId, UUID groupId, LocalDate closedOn, LocalDate placedOn, BigDecimal soldWeightKg,
                          UUID user) {
        herds.lockGroup(farmId, groupId);
        Flock flock = jdbc.queryForObject("select closed_on, placed_on from animal_groups where id = ?",
                (rs, i) -> new Flock(rs.getObject("closed_on", LocalDate.class),
                        rs.getObject("placed_on", LocalDate.class)), groupId);
        if (flock.closedOn() != null) {
            throw new ConflictException("the flock is already closed");
        }
        LocalDate placed = flock.placedOn() != null ? flock.placedOn() : placedOn;
        if (placed == null) {
            throw new IllegalArgumentException("placedOn is required");
        }
        if (closedOn.isAfter(today(farmId))) {
            throw new IllegalArgumentException("closedOn is in the future");
        }
        if (closedOn.isBefore(placed)) {
            throw new IllegalArgumentException("closedOn is before the flock was placed");
        }
        int heads = herds.headCount(groupId);
        if (heads != 0) {
            throw new ConflictException(heads + " heads are still in the flock");
        }
        jdbc.queryForList("select t.code from lvs_trips t where t.status in ('draft', 'left') and (exists (select 1"
                        + " from lvs_trip_heads h where h.trip_id = t.id and h.group_id = ?) or exists (select 1 from"
                        + " lvs_trip_animals a where a.trip_id = t.id and a.group_id = ? and a.open)) limit 1",
                String.class, groupId, groupId).stream().findFirst().ifPresent(trip -> {
                    throw new ConflictException("trip " + trip + " of this flock is still open");
                });
        if (Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from livestock_events where farm_id = ?"
                        + " and group_id = ? and livestock_day(farm_id, observed_at) > ?)",
                Boolean.class, farmId, groupId, Date.valueOf(closedOn)))) {
            throw new ConflictException("a record is dated after closedOn");
        }
        jdbc.update("update animal_groups set closed_on = ?, sold_weight_kg = ?, placed_on = ? where id = ?",
                Date.valueOf(closedOn), soldWeightKg, Date.valueOf(placed), groupId);
        events.publish(farmId, DomainEventPublisher.CYCLE_CLOSED, CycleType.HERD.dbValue(), groupId,
                Map.of("type", CycleType.HERD.dbValue()));
    }

    private LocalDate today(UUID farmId) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(clock.withZone(ZoneId.of(zone)));
    }
}
