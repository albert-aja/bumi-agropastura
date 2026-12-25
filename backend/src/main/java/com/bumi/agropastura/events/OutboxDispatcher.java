package com.bumi.agropastura.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Delivers pending outbox rows. A batch is locked with SKIP LOCKED so two instances never take the same row; each row
 * runs in its own savepoint so one failure does not undo the others. A consumer that already handled an event
 * (domain_event_consumptions) is not run again.
 */
@Slf4j
@Component
public class OutboxDispatcher {

    public static final int MAX_ATTEMPTS = 5;
    private static final int BACKOFF_SECONDS = 30;   // doubles on every failed attempt

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final List<DomainEventHandler> handlers;
    private final boolean enabled;
    private final TransactionTemplate batchTx;
    private final TransactionTemplate rowTx;

    public OutboxDispatcher(JdbcTemplate jdbc, ObjectMapper json, List<DomainEventHandler> handlers,
                            PlatformTransactionManager txm, @Value("${bumi.outbox.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.json = json;
        this.handlers = List.copyOf(handlers);
        this.enabled = enabled;
        this.batchTx = new TransactionTemplate(txm);
        this.rowTx = new TransactionTemplate(txm);
        this.rowTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    @Scheduled(fixedDelayString = "PT15S")
    public void scheduled() {
        if (enabled) dispatchOnce(100);
    }

    /** @return number of rows taken in this pass */
    public int dispatchOnce(int max) {
        Integer taken = batchTx.execute(s -> {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    select id, organization_id, farm_id, event_type, aggregate_type, aggregate_id,
                           payload::text as payload, attempt_count
                    from domain_events_outbox
                    where status = 'pending' and next_attempt_at <= now()
                    order by created_at, id limit ?
                    for update skip locked""", max);
            rows.forEach(this::deliver);
            return rows.size();
        });
        return taken == null ? 0 : taken;
    }

    private void deliver(Map<String, Object> row) {
        Object id = row.get("id");
        try {
            rowTx.executeWithoutResult(s -> {
                DomainEvent event = event(row);
                for (DomainEventHandler h : handlers) {
                    if (!h.handles(event.eventType())) continue;
                    int first = jdbc.update("insert into domain_event_consumptions (event_id, consumer_key) "
                            + "values (?, ?) on conflict do nothing", id, h.consumerKey());
                    if (first == 1) h.handle(event);
                }
                jdbc.update("update domain_events_outbox set status = 'published', published_at = now(), "
                        + "last_error = null where id = ?", id);
            });
        } catch (RuntimeException e) {
            int attempts = ((Number) row.get("attempt_count")).intValue() + 1;
            String message = String.valueOf(e.getMessage() == null ? e.getClass().getName() : e.getMessage());
            if (message.length() > 2000) message = message.substring(0, 2000);
            log.warn("outbox event {} ({}) attempt {} failed: {}", id, row.get("event_type"), attempts, message);
            jdbc.update("""
                    update domain_events_outbox set attempt_count = ?, last_error = ?, status = ?,
                           next_attempt_at = now() + make_interval(secs => ?) where id = ?""",
                    attempts, message, attempts >= MAX_ATTEMPTS ? "failed" : "pending",
                    (double) (BACKOFF_SECONDS << (attempts - 1)), id);
        }
    }

    private DomainEvent event(Map<String, Object> row) {
        try {
            return new DomainEvent((UUID) row.get("id"), (UUID) row.get("organization_id"),
                    (UUID) row.get("farm_id"), (String) row.get("event_type"), (String) row.get("aggregate_type"),
                    (UUID) row.get("aggregate_id"),
                    json.readValue((String) row.get("payload"), new TypeReference<Map<String, Object>>() {}));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("outbox payload is not a JSON object", e);
        }
    }
}
