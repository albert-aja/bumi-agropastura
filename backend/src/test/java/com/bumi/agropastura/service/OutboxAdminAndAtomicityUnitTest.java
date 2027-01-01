package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.EquipmentDtos.LogRequest;
import com.bumi.agropastura.dto.FieldOpsDtos.WorkOrderRequest;
import com.bumi.agropastura.dto.IotDtos.AttachRequest;
import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.events.OutboxAdminDtos.OutboxEventDto;
import com.bumi.agropastura.events.OutboxAdminService;
import com.bumi.agropastura.iot.DeviceService;
import com.bumi.agropastura.mapper.DeviceAttachmentMapper;
import com.bumi.agropastura.mapper.DeviceMapper;
import com.bumi.agropastura.storage.AttachmentStorageException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OutboxAdminAndAtomicityUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    void outboxRetryRejectsNonFailedEventWith409InvalidStateTransition() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OutboxAdminService service = new OutboxAdminService(jdbc);
        UUID farmId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("status")).thenReturn("published");
        when(rs.getInt("attempt_count")).thenReturn(1);
        when(rs.getString("last_error")).thenReturn(null);
        when(rs.getString("event_type")).thenReturn("audit.logged");

        when(jdbc.query(contains("for update"), any(RowMapper.class), eq(eventId), eq(farmId)))
                .thenAnswer(inv -> List.of(((RowMapper<?>) inv.getArgument(1)).mapRow(rs, 0)));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.retry(farmId, eventId, actorId));
        assertEquals("INVALID_STATE_TRANSITION", ex.code());
        verify(jdbc, never()).update(contains("update domain_events_outbox"), any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void outboxRetryResetsFailedEventAndPreservesPriorErrorHistory() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OutboxAdminService service = new OutboxAdminService(jdbc);
        UUID farmId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID aggId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        ResultSet lockedRs = mock(ResultSet.class);
        when(lockedRs.getString("status")).thenReturn("failed");
        when(lockedRs.getInt("attempt_count")).thenReturn(5);
        when(lockedRs.getString("last_error")).thenReturn("upstream timeout");
        when(lockedRs.getString("event_type")).thenReturn("audit.logged");

        when(jdbc.query(contains("for update"), any(RowMapper.class), eq(eventId), eq(farmId)))
                .thenAnswer(inv -> List.of(((RowMapper<?>) inv.getArgument(1)).mapRow(lockedRs, 0)));

        ResultSet outRs = mock(ResultSet.class);
        Timestamp now = Timestamp.from(Instant.now());
        when(outRs.getObject("id", UUID.class)).thenReturn(eventId);
        when(outRs.getString("event_type")).thenReturn("audit.logged");
        when(outRs.getString("aggregate_type")).thenReturn("zone");
        when(outRs.getObject("aggregate_id", UUID.class)).thenReturn(aggId);
        when(outRs.getString("status")).thenReturn("pending");
        when(outRs.getInt("attempt_count")).thenReturn(0);
        when(outRs.getString("last_error")).thenReturn("[RETRY] upstream timeout");
        when(outRs.getTimestamp("next_attempt_at")).thenReturn(now);
        when(outRs.getTimestamp("created_at")).thenReturn(now);
        when(outRs.getTimestamp("published_at")).thenReturn(null);

        when(jdbc.queryForObject(contains("from domain_events_outbox"), any(RowMapper.class), eq(eventId), eq(farmId)))
                .thenAnswer(inv -> ((RowMapper<?>) inv.getArgument(1)).mapRow(outRs, 0));

        OutboxEventDto dto = service.retry(farmId, eventId, actorId);
        assertEquals("pending", dto.status());
        assertEquals(0, dto.attemptCount());

        ArgumentCaptor<String> errorCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(contains("update domain_events_outbox"), errorCaptor.capture(), eq(eventId), eq(farmId));
        assertTrue(errorCaptor.getValue().contains("RETRY"));
        assertTrue(errorCaptor.getValue().contains(actorId.toString()));
        assertTrue(errorCaptor.getValue().contains("prev_attempts=5"));
        assertTrue(errorCaptor.getValue().contains("upstream timeout"));
    }

    @Test
    void outboxRetryDeniesMissingOrForeignEvent() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OutboxAdminService service = new OutboxAdminService(jdbc);
        when(jdbc.query(contains("for update"), any(RowMapper.class), any(), any())).thenReturn(List.of());

        assertThrows(AccessDeniedException.class,
                () -> service.retry(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
    }

    @Test
    void workOrderCreateWithIncompleteAttachmentRollsBackBeforeInsert() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        MemberService members = mock(MemberService.class);
        AttachmentService attachments = mock(AttachmentService.class);
        WorkOrderService service = new WorkOrderService(jdbc, members, attachments, null, null, null);

        UUID farmId = UUID.randomUUID();
        UUID attId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        when(jdbc.queryForList(contains("from attachments"), eq(String.class), eq(attId), eq(farmId)))
                .thenReturn(List.of("pending"));

        WorkOrderRequest req = new WorkOrderRequest(
                null, null, null, "Repair pump", null, "high", null, null, null, List.of(attId));

        ConflictException ex = assertThrows(ConflictException.class, () -> service.create(farmId, req, userId));
        assertEquals("INVALID_STATE_TRANSITION", ex.code());
        verify(jdbc, never()).update(contains("insert into work_orders"), any(Object[].class));
    }

    @Test
    void workOrderCreateWithMissingAttachmentRejectsBeforeInsert() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        WorkOrderService service = new WorkOrderService(jdbc, mock(MemberService.class), mock(AttachmentService.class), null, null, null);

        UUID farmId = UUID.randomUUID();
        UUID attId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from attachments"), eq(String.class), eq(attId), eq(farmId)))
                .thenReturn(List.of());

        WorkOrderRequest req = new WorkOrderRequest(
                null, null, null, "Inspect valve", null, "normal", null, null, null, List.of(attId));

        assertThrows(IllegalArgumentException.class, () -> service.create(farmId, req, UUID.randomUUID()));
        verify(jdbc, never()).update(contains("insert into work_orders"), any(Object[].class));
    }

    @Test
    void workOrderCreateRejectsRetiredEquipmentWithCode() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        WorkOrderService service = new WorkOrderService(jdbc, mock(MemberService.class), mock(AttachmentService.class), null, null, null);

        UUID farmId = UUID.randomUUID();
        UUID equipmentId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from equipment where id = ? and farm_id = ?"), eq(equipmentId), eq(farmId)))
                .thenReturn(List.of(java.util.Map.of("?column?", 1)));
        when(jdbc.queryForObject(contains("select retired from equipment"), eq(Boolean.class), eq(equipmentId), eq(farmId)))
                .thenReturn(Boolean.TRUE);

        WorkOrderRequest req = new WorkOrderRequest(
                null, equipmentId, null, "Oil change", null, "normal", null, null, null, null);

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.create(farmId, req, UUID.randomUUID()));
        assertEquals("EQUIPMENT_RETIRED", ex.code());
        verify(jdbc, never()).update(contains("insert into work_orders"), any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void equipmentLogRejectsRetiredEquipmentWithCode() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EquipmentService service = new EquipmentService(jdbc);
        UUID farmId = UUID.randomUUID();
        UUID equipmentId = UUID.randomUUID();

        ResultSet rs = mock(ResultSet.class);
        when(rs.getString(1)).thenReturn("tractor");
        when(rs.getBigDecimal(2)).thenReturn(BigDecimal.ZERO);
        when(rs.getBoolean(3)).thenReturn(true);
        when(jdbc.query(contains("select category, initial_hours, retired from equipment"),
                any(RowMapper.class), eq(equipmentId), eq(farmId)))
                .thenAnswer(inv -> List.of(((RowMapper<?>) inv.getArgument(1)).mapRow(rs, 0)));

        LogRequest req = new LogRequest(
                UUID.randomUUID(), "fuel", BigDecimal.TEN, BigDecimal.valueOf(20), "refuel",
                false, OffsetDateTime.now(ZoneOffset.UTC), null, null, null, null);

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.log(farmId, equipmentId, req, UUID.randomUUID(), true));
        assertEquals("EQUIPMENT_RETIRED", ex.code());
        verify(jdbc, never()).update(contains("insert into equipment_logs"), any(Object[].class));
    }

    @Test
    void deviceAttachRejectsRetiredEquipmentTargetWithCode() {
        DeviceMapper devices = mock(DeviceMapper.class);
        DeviceAttachmentMapper attachments = mock(DeviceAttachmentMapper.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        DeviceService service = new DeviceService(devices, attachments, jdbc);

        UUID farmId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        UUID equipmentId = UUID.randomUUID();
        Device d = new Device();
        d.setId(deviceId);
        d.setFarmId(farmId);
        d.setStatus("active");
        when(devices.selectById(deviceId)).thenReturn(d);
        when(jdbc.queryForObject(contains("select count(*) from equipment"), eq(Integer.class), eq(equipmentId), eq(farmId)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("select retired from equipment"), eq(Boolean.class), eq(equipmentId), eq(farmId)))
                .thenReturn(Boolean.TRUE);

        AttachRequest req = new AttachRequest("equipment", equipmentId, null, OffsetDateTime.now(ZoneOffset.UTC));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.attach(farmId, deviceId, req));
        assertEquals("EQUIPMENT_RETIRED", ex.code());
        verify(jdbc, never()).update(contains("insert into device_attachments"), any(Object[].class));
    }

    @Test
    void storageFailuresMapToStructured503And502And404() {
        AttachmentStorageException ioErr = AttachmentService.mapStorageFailure(
                "fallback", new UncheckedIOException(new IOException("connection reset")));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ioErr.status());
        assertEquals("STORAGE_UNAVAILABLE", ioErr.code());

        AttachmentStorageException fiveXx = AttachmentService.mapStorageFailure(
                "fallback", new IllegalStateException("supabase storage put failed with status 502"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, fiveXx.status());
        assertEquals("STORAGE_UNAVAILABLE", fiveXx.code());

        AttachmentStorageException upstream = AttachmentService.mapStorageFailure(
                "fallback", new IllegalStateException("supabase storage put failed with status 403"));
        assertEquals(HttpStatus.BAD_GATEWAY, upstream.status());
        assertEquals("STORAGE_ERROR", upstream.code());

        AttachmentStorageException missing = AttachmentStorageException.notFound("photo file is missing");
        assertEquals(HttpStatus.NOT_FOUND, missing.status());
        assertEquals("ATTACHMENT_NOT_FOUND", missing.code());
    }
}
