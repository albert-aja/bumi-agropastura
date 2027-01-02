package com.bumi.agropastura.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/** Appends to the outbox inside the caller's transaction, so the event exists exactly when the change does. */
@Component
@RequiredArgsConstructor
public class DomainEventPublisher {

    public static final String FERTILIZER_CREDIT_POSTED = "FERTILIZER_CREDIT_POSTED";
    public static final String INVENTORY_ISSUED = "INVENTORY_ISSUED";
    public static final String INVENTORY_CHANGED = "INVENTORY_CHANGED";
    public static final String INVENTORY_LOT_HOLD_CHANGED = "INVENTORY_LOT_HOLD_CHANGED";
    public static final String HARVEST_RECORDED = "HARVEST_RECORDED";
    public static final String LIVESTOCK_EVENT_RECORDED = "LIVESTOCK_EVENT_RECORDED";
    /** A trip reached its destination farm, with the animals that died or went missing on the way. */
    public static final String TRIP_ARRIVED = "TRIP_ARRIVED";
    public static final String FIRE_SMOKE_REPORTED = "FIRE_SMOKE_REPORTED";
    public static final String FIRE_HOTSPOT_FOUND = "FIRE_HOTSPOT_FOUND";
    public static final String INTERNAL_TRANSFER_RECORDED = "INTERNAL_TRANSFER_RECORDED";
    public static final String POST_PRODUCTION_PROCESSED = "POST_PRODUCTION_PROCESSED";
    public static final String BULK_HANDOFF_DISPATCHED = "BULK_HANDOFF_DISPATCHED";
    public static final String LOT_RECALL_QUARANTINED = "LOT_RECALL_QUARANTINED";
    public static final String COMMERCE_ORDER_CONFIRMED = "COMMERCE_ORDER_CONFIRMED";
    public static final String COMMERCE_LOT_DISPATCHED = "COMMERCE_LOT_DISPATCHED";
    public static final String COMMERCE_DELIVERY_NOTE_ISSUED = "COMMERCE_DELIVERY_NOTE_ISSUED";
    public static final String COMMERCE_EXPORT_BATCH_CREATED = "COMMERCE_EXPORT_BATCH_CREATED";

    /** A pond, crop batch or flock ended. The aggregate is the cycle; the payload names its type. */
    public static final String CYCLE_CLOSED = "CYCLE_CLOSED";
    public static final String OPERATIONAL_ALERT_RAISED = "OPERATIONAL_ALERT_RAISED";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    /** The same event type and aggregate id is stored once. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(UUID farmId, String eventType, String aggregateType, UUID aggregateId,
                        Map<String, ?> payload) {
        String body;
        try {
            body = json.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("event payload is not serializable", e);
        }
        jdbc.update("""
                insert into domain_events_outbox (organization_id, farm_id, event_type, aggregate_type, aggregate_id,
                                                  payload, idempotency_key)
                select f.organization_id, f.id, ?, ?, ?, ?::jsonb, ? from farms f where f.id = ?
                on conflict (organization_id, idempotency_key) where idempotency_key is not null do nothing""",
                eventType, aggregateType, aggregateId, body, eventType + ":" + aggregateId, farmId);
    }
}
