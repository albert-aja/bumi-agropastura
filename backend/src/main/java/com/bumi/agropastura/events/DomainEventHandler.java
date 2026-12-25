package com.bumi.agropastura.events;

/**
 * A consumer of outbox events. Events only flow forward (inputs, then physical and biological math, then inventory and
 * trace lots, then costing, then commercial gates): a handler must never trigger a calculation upstream of the event,
 * and a commercial event must never recalculate anything biological.
 */
public interface DomainEventHandler {

    /** Stable name; the consumption ledger is keyed by it, so renaming it replays old events. */
    String consumerKey();

    boolean handles(String eventType);

    /** Runs inside the dispatcher's transaction: database writes commit together with the consumption record. */
    void handle(DomainEvent event);
}
