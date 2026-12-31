package com.bumi.agropastura.finance;

import com.bumi.agropastura.engine.modules.costing.CostingBatchModule;
import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import com.bumi.agropastura.service.FaunaOccupancy;
import com.bumi.agropastura.service.FaunaRationTrigger;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CostingBatchTriggerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-29T05:00:00Z"), ZoneOffset.UTC);

    @Test
    void costingTrigger_enqueuesHerdOnInventoryIssued() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        JobQueue queue = mock(JobQueue.class);
        UUID farmId = UUID.randomUUID();
        UUID herdId = UUID.randomUUID();
        when(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)).thenReturn("UTC");

        CostingBatchTrigger trigger = new CostingBatchTrigger(jdbc, queue, clock);
        assertTrue(trigger.handles(DomainEventPublisher.INVENTORY_ISSUED));
        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.INVENTORY_ISSUED, "inv_ledger", UUID.randomUUID(),
                Map.of("referenceType", "herd", "referenceId", herdId.toString())));

        verify(queue).enqueue(eq(new JobRequest(
                farmId, CostingBatchModule.KEY, "herd", herdId,
                LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "late_data")));
    }

    @Test
    void costingTrigger_enqueuesActiveBatchesOnHarvestRecorded() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        JobQueue queue = mock(JobQueue.class);
        UUID farmId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        when(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)).thenReturn("UTC");
        when(jdbc.queryForList(startsWith("select id from batches where farm_id"), eq(UUID.class), eq(farmId), eq(zoneId)))
                .thenReturn(List.of(batchId));

        CostingBatchTrigger trigger = new CostingBatchTrigger(jdbc, queue, clock);
        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.HARVEST_RECORDED, "harvest_report", UUID.randomUUID(),
                Map.of("zoneId", zoneId.toString())));

        verify(queue).enqueue(eq(new JobRequest(
                farmId, CostingBatchModule.KEY, "batch", batchId,
                LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "late_data")));
    }

    @Test
    void faunaRationTrigger_enqueuesAffectedHerdsOnFeedStockChange() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        JobQueue queue = mock(JobQueue.class);
        UUID farmId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID herdId = UUID.randomUUID();
        when(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)).thenReturn("UTC");
        when(jdbc.queryForList("select category from inv_items where id = ?", String.class, itemId))
                .thenReturn(List.of("feed"));
        when(jdbc.queryForList(startsWith("select distinct p.group_id from lvs_ration_plans"),
                eq(UUID.class), eq(farmId), eq(itemId), eq(Date.valueOf(LocalDate.of(2026, 12, 29)))))
                .thenReturn(List.of(herdId));

        FaunaRationTrigger trigger = new FaunaRationTrigger(jdbc, queue, null, mock(FaunaOccupancy.class), clock, 60);
        assertTrue(trigger.handles(DomainEventPublisher.INVENTORY_CHANGED));
        assertTrue(trigger.handles(DomainEventPublisher.INVENTORY_LOT_HOLD_CHANGED));
        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.INVENTORY_CHANGED, "inv_ledger", UUID.randomUUID(),
                Map.of("itemId", itemId.toString())));

        verify(queue).enqueue(eq(new JobRequest(
                farmId, "fauna.ration", "herd", herdId,
                LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "late_data")));
    }
}
