package com.bumi.agropastura.finance;

import com.bumi.agropastura.engine.modules.costing.CostingBatchModule;
import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import com.bumi.agropastura.service.FaunaOccupancy;
import com.bumi.agropastura.service.FaunaRationTrigger;
import com.bumi.agropastura.service.ModuleRunRecorder;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
        UUID cohortId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        when(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)).thenReturn("UTC");
        when(jdbc.queryForList(startsWith("select id from batches where farm_id"), eq(UUID.class), eq(farmId), eq(zoneId)))
                .thenReturn(List.of(batchId));

        CostingBatchTrigger trigger = new CostingBatchTrigger(jdbc, queue, clock);
        assertTrue(trigger.handles(DomainEventPublisher.INVENTORY_ISSUED));
        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.INVENTORY_ISSUED, "inv_ledger", UUID.randomUUID(),
                Map.of("referenceType", "herd", "referenceId", herdId.toString())));
        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.INVENTORY_ISSUED, "inv_ledger", UUID.randomUUID(),
                Map.of("referenceType", "aqua_cohort", "referenceId", cohortId.toString())));
        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.INVENTORY_ISSUED, "inv_ledger", UUID.randomUUID(),
                Map.of("referenceType", "zone", "referenceId", zoneId.toString())));

        LocalDate today = LocalDate.of(2026, 12, 29);
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "herd", herdId, today, today, "late_data")));
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "aqua_cohort", cohortId, today, today, "late_data")));
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "batch", batchId, today, today, "late_data")));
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
    void costingTrigger_handlesPostProductionOutputLotsAndFallback() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        JobQueue queue = mock(JobQueue.class);
        UUID farmId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID lot1 = UUID.randomUUID();
        UUID lot2 = UUID.randomUUID();
        UUID fallbackLot = UUID.randomUUID();
        when(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)).thenReturn("UTC");
        when(jdbc.queryForList(
                "select output_lot_id from pp_processing_outputs where farm_id = ? and processing_run_id = ?",
                UUID.class, farmId, runId))
                .thenReturn(List.of(fallbackLot));

        CostingBatchTrigger trigger = new CostingBatchTrigger(jdbc, queue, clock);
        LocalDate today = LocalDate.of(2026, 12, 29);

        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.POST_PRODUCTION_PROCESSED, "processing_run", runId,
                Map.of("outputLotIds", List.of(lot1.toString(), lot2.toString()))));
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "lot", lot1, today, today, "late_data")));
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "lot", lot2, today, today, "late_data")));

        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.POST_PRODUCTION_PROCESSED, "processing_run", runId,
                Map.of("runCode", "PRC-1")));
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "lot", fallbackLot, today, today, "late_data")));
    }

    @Test
    void costingTrigger_handlesInternalTransferTraceLotAndDestDomain() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        JobQueue queue = mock(JobQueue.class);
        UUID farmId = UUID.randomUUID();
        UUID traceLotId = UUID.randomUUID();
        UUID herdId = UUID.randomUUID();
        UUID penId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        when(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)).thenReturn("UTC");
        when(jdbc.queryForList("select id from animal_groups where id = ? and farm_id = ?", UUID.class, herdId, farmId))
                .thenReturn(List.of(herdId));
        when(jdbc.queryForList("select id from animal_groups where id = ? and farm_id = ?", UUID.class, penId, farmId))
                .thenReturn(List.of());
        when(jdbc.queryForList(startsWith("select id from batches where farm_id"), eq(UUID.class), eq(farmId), eq(zoneId)))
                .thenReturn(List.of(batchId));

        CostingBatchTrigger trigger = new CostingBatchTrigger(jdbc, queue, clock);
        LocalDate today = LocalDate.of(2026, 12, 29);

        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.INTERNAL_TRANSFER_RECORDED, "internal_transfer", UUID.randomUUID(),
                Map.of("traceLotId", traceLotId.toString(), "destDomain", "livestock", "destEntityId", herdId.toString())));
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "lot", traceLotId, today, today, "late_data")));
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "herd", herdId, today, today, "late_data")));

        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.INTERNAL_TRANSFER_RECORDED, "internal_transfer", UUID.randomUUID(),
                Map.of("destDomain", "livestock", "destEntityId", penId.toString())));
        verify(queue, never()).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "herd", penId, today, today, "late_data")));

        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.INTERNAL_TRANSFER_RECORDED, "internal_transfer", UUID.randomUUID(),
                Map.of("destDomain", "crop", "destEntityId", zoneId.toString())));
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "batch", batchId, today, today, "late_data")));
    }

    @Test
    void costingTrigger_enqueuesHerdOnLivestockEventRecorded() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        JobQueue queue = mock(JobQueue.class);
        UUID farmId = UUID.randomUUID();
        UUID herdId = UUID.randomUUID();
        when(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)).thenReturn("UTC");

        CostingBatchTrigger trigger = new CostingBatchTrigger(jdbc, queue, clock);
        trigger.handle(new DomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), farmId,
                DomainEventPublisher.LIVESTOCK_EVENT_RECORDED, "livestock_event", UUID.randomUUID(),
                Map.of("groupId", herdId.toString(), "type", "feeding")));

        LocalDate today = LocalDate.of(2026, 12, 29);
        verify(queue).enqueue(eq(new JobRequest(farmId, CostingBatchModule.KEY, "herd", herdId, today, today, "late_data")));
    }

    @Test
    void costingBatchService_supportsAllSubjectTypesAndDispatchesExplicitSubject() {
        ModuleRunRecorder recorder = mock(ModuleRunRecorder.class);
        CostingBatchService service = new CostingBatchService(recorder, null, mock(JdbcTemplate.class), null, clock, mock(SharedSpaceCostService.class));

        assertTrue(service.supports(CostingBatchModule.KEY, "batch"));
        assertTrue(service.supports(CostingBatchModule.KEY, "herd"));
        assertTrue(service.supports(CostingBatchModule.KEY, "lot"));
        assertTrue(service.supports(CostingBatchModule.KEY, "aqua_cohort"));
        assertFalse(service.supports(CostingBatchModule.KEY, "zone"));
        assertFalse(service.supports("flora.npk", "batch"));

        UUID farmId = UUID.randomUUID();
        UUID herdId = UUID.randomUUID();
        LocalDate day = LocalDate.of(2026, 12, 29);
        service.run(CostingBatchModule.KEY, farmId, "herd", herdId, day, "job:1", null);

        ArgumentCaptor<ModuleRunRecorder.Request> captor = ArgumentCaptor.forClass(ModuleRunRecorder.Request.class);
        verify(recorder).run(captor.capture(), any());
        assertEquals("herd", captor.getValue().subjectType());
        assertEquals(herdId, captor.getValue().subjectId());
    }

    @Test
    void faunaRationTrigger_enqueuesAffectedHerdsOnFeedStockChange() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        JobQueue queue = mock(JobQueue.class);
        UUID farmId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID herdId = UUID.randomUUID();
        Date sqlToday = Date.valueOf(LocalDate.of(2026, 12, 29));
        when(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)).thenReturn("UTC");
        when(jdbc.queryForList("select category from inv_items where id = ?", String.class, itemId))
                .thenReturn(List.of("feed"));
        when(jdbc.queryForList(anyString(), eq(UUID.class), eq(farmId), eq(itemId), eq(sqlToday), eq(sqlToday)))
                .thenReturn(List.of(herdId));

        FaunaRationTrigger trigger = new FaunaRationTrigger(jdbc, queue, null, mock(FaunaOccupancy.class), clock, 60);
        assertTrue(trigger.handles(DomainEventPublisher.INVENTORY_ISSUED));
        assertTrue(trigger.handles(DomainEventPublisher.INVENTORY_CHANGED));
        assertTrue(trigger.handles(DomainEventPublisher.INVENTORY_LOT_HOLD_CHANGED));

        for (String eventType : List.of(
                DomainEventPublisher.INVENTORY_ISSUED,
                DomainEventPublisher.INVENTORY_CHANGED,
                DomainEventPublisher.INVENTORY_LOT_HOLD_CHANGED)) {
            trigger.handle(new DomainEvent(
                    UUID.randomUUID(), UUID.randomUUID(), farmId,
                    eventType, "inv_ledger", UUID.randomUUID(),
                    Map.of("itemId", itemId.toString())));
        }

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(3)).queryForList(sqlCaptor.capture(), eq(UUID.class), eq(farmId), eq(itemId), eq(sqlToday), eq(sqlToday));
        String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("livestock_head_delta"), "SQL must compute live head count with livestock_head_delta");
        assertTrue(sql.contains("initial_head"), "SQL must use animal_groups.initial_head");
        assertFalse(sql.contains("head_count"), "animal_groups has no head_count column");

        verify(queue, times(3)).enqueue(eq(new JobRequest(
                farmId, "fauna.ration", "herd", herdId,
                LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "late_data")));
    }
}
