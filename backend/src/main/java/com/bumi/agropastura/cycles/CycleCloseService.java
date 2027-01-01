package com.bumi.agropastura.cycles;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.service.ConflictException;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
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

    private record Batch(String status, LocalDate start) {}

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
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        if (lastDay.isAfter(LocalDate.now(clock.withZone(ZoneId.of(zone))))) {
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
}
