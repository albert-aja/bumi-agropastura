package com.bumi.agropastura.cycles;

import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventHandler;
import com.bumi.agropastura.events.DomainEventPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Saves revision 1 after a cycle closes. A failure leaves the close in place and the event to be retried. */
@Component
@RequiredArgsConstructor
public class CycleClosedHandler implements DomainEventHandler {

    private final CycleScorecardService scorecards;

    @Override
    public String consumerKey() {
        return "cycles.scorecard";
    }

    @Override
    public boolean handles(String eventType) {
        return DomainEventPublisher.CYCLE_CLOSED.equals(eventType);
    }

    @Override
    public void handle(DomainEvent event) {
        scorecards.createFirst(event.farmId(), CycleType.fromDb(String.valueOf(event.payload().get("type"))),
                event.aggregateId());
    }
}
