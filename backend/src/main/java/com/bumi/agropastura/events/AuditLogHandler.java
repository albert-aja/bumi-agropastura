package com.bumi.agropastura.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Writes every delivered event to the log: the audit trail until real consumers (trace lots, costing) exist. */
@Slf4j
@Component
public class AuditLogHandler implements DomainEventHandler {

    @Override
    public String consumerKey() {
        return "audit.log";
    }

    @Override
    public boolean handles(String eventType) {
        return true;
    }

    @Override
    public void handle(DomainEvent e) {
        log.info("domain event {} {} {} {} farm {}", e.id(), e.eventType(), e.aggregateType(), e.aggregateId(),
                e.farmId());
    }
}
