package com.bumi.agropastura.events;

import java.util.Map;
import java.util.UUID;

public record DomainEvent(UUID id, UUID organizationId, UUID farmId, String eventType, String aggregateType,
                          UUID aggregateId, Map<String, Object> payload) {}
