package com.bumi.agropastura.loss;

import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventHandler;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.service.HerdEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Flags the deaths reported when a trip arrives. This runs from the outbox, not in the arrival request: the reviews
 * belong to the sending farm, which the person receiving the animals may have no access to.
 */
@Component
@RequiredArgsConstructor
public class TripLossHandler implements DomainEventHandler {

    private final LossReviewService reviews;
    private final HerdEventService herds;

    @Override
    public String consumerKey() {
        return "loss.trip";
    }

    @Override
    public boolean handles(String eventType) {
        return DomainEventPublisher.TRIP_ARRIVED.equals(eventType);
    }

    @Override
    public void handle(DomainEvent e) {
        for (LossReviewService.TripLoss loss : reviews.tripLosses(e.aggregateId())) {
            herds.lockGroup(loss.farmId(), loss.groupId());
            reviews.onRecorded(loss.farmId(), LossDtos.LossType.CATTLE_DEATH, loss.recordId(), loss.groupId(),
                    loss.day(), loss.heads(), null, loss.recordedBy());
        }
    }
}
