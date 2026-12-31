package com.bumi.agropastura.finance;

import com.bumi.agropastura.engine.modules.costing.CostingBatchModule;
import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventHandler;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Outbox consumer that enqueues idempotent {@code costing.batch@1} recalculations
 * when cost-affecting domain events occur (inventory issues, internal transfers,
 * harvests, post-production processing, or livestock events).
 *
 * Uses {@link JobQueue} deduplication so repeated events on the same subject/day
 * never create duplicate spam runs.
 */
@Component
@RequiredArgsConstructor
public class CostingBatchTrigger implements DomainEventHandler {

    private static final Set<String> HANDLED_EVENTS = Set.of(
            DomainEventPublisher.INVENTORY_ISSUED,
            DomainEventPublisher.INTERNAL_TRANSFER_RECORDED,
            DomainEventPublisher.HARVEST_RECORDED,
            DomainEventPublisher.POST_PRODUCTION_PROCESSED,
            DomainEventPublisher.LIVESTOCK_EVENT_RECORDED);

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final Clock clock;

    @Override
    public String consumerKey() {
        return "costing.batch";
    }

    @Override
    public boolean handles(String eventType) {
        return HANDLED_EVENTS.contains(eventType);
    }

    @Override
    public void handle(DomainEvent e) {
        if (e.farmId() == null) return;
        LocalDate today = LocalDate.now(clock.withZone(zone(e.farmId())));
        switch (e.eventType()) {
            case DomainEventPublisher.INVENTORY_ISSUED -> {
                String refType = stringVal(e.payload().get("referenceType"));
                UUID refId = uuidVal(e.payload().get("referenceId"));
                if (refId == null) return;
                if ("herd".equals(refType)) {
                    enqueue(e.farmId(), "herd", refId, today);
                } else if ("aqua_cohort".equals(refType)) {
                    enqueue(e.farmId(), "aqua_cohort", refId, today);
                } else if ("zone".equals(refType)) {
                    enqueueActiveBatchesForZone(e.farmId(), refId, today);
                }
            }
            case DomainEventPublisher.HARVEST_RECORDED -> {
                UUID zoneId = uuidVal(e.payload().get("zoneId"));
                if (zoneId != null) enqueueActiveBatchesForZone(e.farmId(), zoneId, today);
            }
            case DomainEventPublisher.POST_PRODUCTION_PROCESSED -> {
                boolean enqueued = false;
                Object rawLots = e.payload() == null ? null : e.payload().get("outputLotIds");
                if (rawLots instanceof List<?> list) {
                    for (Object item : list) {
                        UUID lotId = uuidVal(item);
                        if (lotId != null) {
                            enqueue(e.farmId(), "lot", lotId, today);
                            enqueued = true;
                        }
                    }
                }
                UUID singleLotId = e.payload() == null ? null : uuidVal(e.payload().get("lotId"));
                if (singleLotId != null) {
                    enqueue(e.farmId(), "lot", singleLotId, today);
                    enqueued = true;
                }
                if (!enqueued && e.aggregateId() != null) {
                    List<UUID> outputLots = jdbc.queryForList(
                            "select output_lot_id from pp_processing_outputs where farm_id = ? and processing_run_id = ?",
                            UUID.class, e.farmId(), e.aggregateId());
                    for (UUID lotId : outputLots) {
                        enqueue(e.farmId(), "lot", lotId, today);
                    }
                }
            }
            case DomainEventPublisher.INTERNAL_TRANSFER_RECORDED -> {
                Map<String, Object> p = e.payload() == null ? Map.of() : e.payload();
                UUID traceLotId = uuidVal(p.get("traceLotId"));
                if (traceLotId != null) {
                    enqueue(e.farmId(), "lot", traceLotId, today);
                }
                String destDomain = stringVal(p.get("destDomain"));
                UUID destEntityId = uuidVal(p.get("destEntityId"));
                if (destEntityId != null && destDomain != null) {
                    switch (destDomain) {
                        case "post_production" -> enqueue(e.farmId(), "lot", destEntityId, today);
                        case "livestock" -> {
                            List<UUID> herds = jdbc.queryForList(
                                    "select id from animal_groups where id = ? and farm_id = ?",
                                    UUID.class, destEntityId, e.farmId());
                            if (!herds.isEmpty()) {
                                enqueue(e.farmId(), "herd", destEntityId, today);
                            }
                        }
                        case "crop", "horticulture_hydroponics" ->
                                enqueueActiveBatchesForZone(e.farmId(), destEntityId, today);
                        default -> {
                            // ignored
                        }
                    }
                }
                UUID refId = uuidVal(p.get("targetId"));
                String targetType = stringVal(p.get("targetType"));
                if (refId != null && ("herd".equals(targetType) || "batch".equals(targetType)
                        || "lot".equals(targetType) || "aqua_cohort".equals(targetType))) {
                    enqueue(e.farmId(), targetType, refId, today);
                }
            }
            case DomainEventPublisher.LIVESTOCK_EVENT_RECORDED -> {
                UUID groupId = uuidVal(e.payload().get("groupId"));
                if (groupId != null) enqueue(e.farmId(), "herd", groupId, today);
            }
            default -> {
                // ignored
            }
        }
    }

    private void enqueueActiveBatchesForZone(UUID farmId, UUID zoneId, LocalDate day) {
        List<UUID> batchIds = jdbc.queryForList(
                "select id from batches where farm_id = ? and zone_id = ? and status = 'active'",
                UUID.class, farmId, zoneId);
        for (UUID batchId : batchIds) {
            enqueue(farmId, "batch", batchId, day);
        }
    }

    private void enqueue(UUID farmId, String subjectType, UUID subjectId, LocalDate day) {
        queue.enqueue(new JobRequest(farmId, CostingBatchModule.KEY, subjectType, subjectId, day, day, "late_data"));
    }

    private ZoneId zone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    private static String stringVal(Object v) {
        return v == null ? null : v.toString();
    }

    private static UUID uuidVal(Object v) {
        if (v == null) return null;
        if (v instanceof UUID u) return u;
        try {
            return UUID.fromString(v.toString());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
