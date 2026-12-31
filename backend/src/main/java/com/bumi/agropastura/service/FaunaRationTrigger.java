package com.bumi.agropastura.service;

import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule;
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
import java.util.Set;
import java.util.UUID;

/** Queues fauna.ration@1 when the herd ledger, a ration plan or a pen's finished heat day changes. */
@Component
public class FaunaRationTrigger implements DomainEventHandler {

    public static final String SUBJECT = "herd";

    /** Ledger kinds a ration run reads: feed, weight, head count, and the pen (which decides the heat). */
    private static final Set<String> RELEVANT = Set.of("feeding", "weighing", "birth", "mortality", "purchase", "sale",
            "cull", "adjustment", "transfer_in", "transfer_out", "movement", "output");

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final CascadeService cascade;
    private final FaunaOccupancy occupancy;
    private final Clock clock;
    private final int maxDays;

    public FaunaRationTrigger(JdbcTemplate jdbc, JobQueue queue, CascadeService cascade, FaunaOccupancy occupancy,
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
        return "fauna.ration";
    }

    @Override
    public boolean handles(String eventType) {
        return DomainEventPublisher.LIVESTOCK_EVENT_RECORDED.equals(eventType)
                || DomainEventPublisher.INVENTORY_ISSUED.equals(eventType)
                || DomainEventPublisher.INVENTORY_CHANGED.equals(eventType)
                || DomainEventPublisher.INVENTORY_LOT_HOLD_CHANGED.equals(eventType);
    }

    @Override
    public void handle(DomainEvent e) {
        if (DomainEventPublisher.INVENTORY_ISSUED.equals(e.eventType())
                || DomainEventPublisher.INVENTORY_CHANGED.equals(e.eventType())
                || DomainEventPublisher.INVENTORY_LOT_HOLD_CHANGED.equals(e.eventType())) {
            handleFeedStockChange(e);
            return;
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select group_id, event_type, observed_at from livestock_events where id = ? and farm_id = ?""",
                e.aggregateId(), e.farmId());
        if (rows.isEmpty() || !RELEVANT.contains((String) rows.get(0).get("event_type"))) return;
        UUID group = (UUID) rows.get(0).get("group_id");
        ZoneId tz = zone(e.farmId());
        LocalDate today = LocalDate.now(clock.withZone(tz));
        LocalDate day = ((Timestamp) rows.get(0).get("observed_at")).toInstant().atZone(tz).toLocalDate();
        if (day.isAfter(today)) return;
        if (day.equals(today)) {
            enqueue(e.farmId(), group, today, today, "late_data");
            return;
        }
        LocalDate yesterday = today.minusDays(1), last = day.plusDays(maxDays);
        for (LocalDate d = day; !d.isAfter(yesterday) && !d.isAfter(last); d = d.plusDays(1)) {
            enqueue(e.farmId(), group, d, day, "late_data");
        }
        if (last.isBefore(yesterday)) {
            cascade.reportWindowExceeded(e.farmId(), null, group, FaunaRationModule.KEY, day, last.plusDays(1), maxDays);
        }
    }

    private void handleFeedStockChange(DomainEvent e) {
        Object rawItem = e.payload() == null ? null : e.payload().get("itemId");
        if (rawItem == null) return;
        UUID itemId;
        try {
            itemId = UUID.fromString(rawItem.toString());
        } catch (IllegalArgumentException ex) {
            return;
        }
        List<String> categories = jdbc.queryForList(
                "select category from inv_items where id = ?", String.class, itemId);
        if (categories.isEmpty() || !"feed".equals(categories.get(0))) return;
        LocalDate today = LocalDate.now(clock.withZone(zone(e.farmId())));
        List<UUID> herds = jdbc.queryForList("""
                with plans as (
                    select distinct on (p.group_id) p.group_id, p.kg_per_head_day
                      from lvs_ration_plans p
                     where p.farm_id = ? and p.item_id = ? and p.valid_from <= ?
                     order by p.group_id, p.valid_from desc, p.created_at desc
                )
                select p.group_id
                  from plans p
                  join animal_groups g on g.id = p.group_id
                 where p.kg_per_head_day > 0
                   and greatest(0, g.initial_head + coalesce(
                       (select sum(livestock_head_delta(e)) from livestock_events e
                         where e.group_id = g.id and livestock_day(e.farm_id, e.observed_at) <= ?), 0)) > 0""",
                UUID.class, e.farmId(), itemId, java.sql.Date.valueOf(today), java.sql.Date.valueOf(today));
        for (UUID herdId : herds) {
            enqueue(e.farmId(), herdId, today, today, "late_data");
        }
    }

    /** A new or changed plan shows at once: yesterday for intake, today for stock. */
    public void planChanged(UUID farmId, UUID groupId) {
        LocalDate today = LocalDate.now(clock.withZone(zone(farmId)));
        enqueue(farmId, groupId, today.minusDays(1), today.minusDays(1), "manual");
        enqueue(farmId, groupId, today, today, "manual");
    }

    /** The pen's heat of a finished day is known or changed: the herds that stood in it expect a different intake. */
    public void penHeatDecided(UUID farmId, UUID penId, LocalDate day) {
        occupancy.occupants(farmId, penId, day).forEach(g ->
                enqueue(farmId, UUID.fromString(g.groupId()), day, day, "late_data"));
    }

    private ZoneId zone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    private void enqueue(UUID farmId, UUID group, LocalDate day, LocalDate origin, String reason) {
        queue.enqueue(new JobRequest(farmId, FaunaRationModule.KEY, SUBJECT, group, day, origin, reason));
    }
}
