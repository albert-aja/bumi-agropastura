package com.bumi.agropastura.events;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class OutboxAdminDtos {

    private OutboxAdminDtos() {
    }

    public record OutboxEventDto(
            UUID id,
            String eventType,
            String aggregateType,
            UUID aggregateId,
            String status,
            int attemptCount,
            String lastError,
            OffsetDateTime nextAttemptAt,
            OffsetDateTime createdAt,
            OffsetDateTime publishedAt) {
    }

    public record OutboxPageDto(
            List<OutboxEventDto> items,
            int total,
            int limit,
            int offset) {
    }
}
