package com.bumi.agropastura.service;

import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule;
import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventHandler;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.platform.jobs.CascadeService;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Queues fauna.stocking@1 when the herd ledger or the pen setup changes. */
@Component
public class FaunaRecalcService implements DomainEventHandler {

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final CascadeService cascade;
    private final FaunaOccupancy occupancy;
    private final Clock clock;
    private final int maxDays;

    public FaunaRecalcService(JdbcTemplate jdbc, JobQueue queue, CascadeService cascade, FaunaOccupancy occupancy,
                              Clock clock, @Value("${bumi.jobs.max-cascade-days:60}") int maxDays) {
        this.jdbc = jdbc;
        this.queue = queue;
        this.cascade = cascade;
        this.occupancy = occupancy;
        this.clock = clock;
        this.maxDays = maxDays;
    }

    @Override
    public String consumerKey() {
        return "fauna.stocking";
    }

    @Override
    public boolean handles(String eventType) {
        return DomainEventPublisher.LIVESTOCK_EVENT_RECORDED.equals(eventType);
    }

    /** The payload has no date or pen, so both come from the ledger row. Every day from the event on is stale. */
    @Override
    public void handle(DomainEvent e) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select group_id, from_pen_id, to_pen_id, observed_at from livestock_events
                where id = ? and farm_id = ?""", e.aggregateId(), e.farmId());
        if (rows.isEmpty()) return;
        Map<String, Object> row = rows.get(0);
        ZoneId tz = zone(e.farmId());
        LocalDate today = LocalDate.now(clock.withZone(tz));
        LocalDate day = ((Timestamp) row.get("observed_at")).toInstant().atZone(tz).toLocalDate();
        if (day.isAfter(today)) return;

        List<UUID> pens = row.get("to_pen_id") != null
                ? List.of((UUID) row.get("from_pen_id"), (UUID) row.get("to_pen_id"))
                : occupancy.pensFrom(e.farmId(), (UUID) row.get("group_id"), day);
        for (UUID pen : pens) {
            if (day.equals(today)) {
                enqueue(e.farmId(), pen, today, today, "late_data");
                continue;
            }
            LocalDate yesterday = today.minusDays(1), last = day.plusDays(maxDays);
            for (LocalDate d = day; !d.isAfter(yesterday) && !d.isAfter(last); d = d.plusDays(1)) {
                enqueue(e.farmId(), pen, d, day, "late_data");
            }
            if (last.isBefore(yesterday)) {
                cascade.reportWindowExceeded(e.farmId(), null, pen, FaunaStockingModule.KEY, day, last.plusDays(1),
                        maxDays);
            }
        }
    }

    /** A new group, pen or area: show the effect now instead of after the nightly run. */
    public void penChanged(UUID farmId, UUID penId, boolean alsoYesterday) {
        LocalDate today = LocalDate.now(clock.withZone(zone(farmId)));
        if (alsoYesterday) enqueue(farmId, penId, today.minusDays(1), today.minusDays(1), "manual");
        enqueue(farmId, penId, today, today, "manual");
    }

    private ZoneId zone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    private void enqueue(UUID farmId, UUID pen, LocalDate day, LocalDate origin, String reason) {
        queue.enqueue(new JobRequest(farmId, FaunaStockingModule.KEY, "herd_pen", pen, day, origin, reason));
    }
}
