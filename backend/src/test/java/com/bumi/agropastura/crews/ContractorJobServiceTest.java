package com.bumi.agropastura.crews;

import com.bumi.agropastura.crews.ContractorJobDtos.*;
import com.bumi.agropastura.service.AttachmentService;
import com.bumi.agropastura.service.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ContractorJobServiceTest {

    private JdbcTemplate jdbc;
    private AttachmentService attachments;
    private ContractorJobService service;
    private final UUID farmId = UUID.randomUUID();
    private final UUID workerId = UUID.randomUUID();
    private final UUID jobId = UUID.randomUUID();
    private final UUID supervisorId = UUID.randomUUID();
    private final UUID operatorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        attachments = mock(AttachmentService.class);
        service = new ContractorJobService(jdbc, attachments);
    }

    @Test
    void createJob_rejectsEmployeeWorker() {
        when(jdbc.queryForList(contains("from crew_workers"), eq(farmId), eq(workerId)))
                .thenReturn(List.of(Map.of("code", "W-1", "name", "Agus", "worker_kind", "employee")));

        ContractorJobCreateRequest req = new ContractorJobCreateRequest(
                "BOR-1", workerId, "clearing", "Clear Block A", null,
                "farm", null, null, null, null, null, null,
                LocalDate.of(2026, 12, 1), null, null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.createJob(farmId, req, supervisorId, false));
        assertTrue(ex.getMessage().contains("contractor"));
    }

    @Test
    void createJob_rejectsSupervisorSettingAgreedAmount() {
        ContractorJobCreateRequest req = new ContractorJobCreateRequest(
                "BOR-1", workerId, "pruning", "Prune Block A", null,
                "farm", null, null, null, null, null, new BigDecimal("2500000"),
                LocalDate.of(2026, 12, 1), null, null);

        assertThrows(AccessDeniedException.class,
                () -> service.createJob(farmId, req, supervisorId, false));
    }

    @Test
    void signOff_approveRejectsWithoutProgressEntries() {
        when(jdbc.queryForList(contains("for update"), eq(farmId), eq(jobId)))
                .thenReturn(List.of(Map.of(
                        "id", jobId, "status", "open",
                        "start_date", Date.valueOf(LocalDate.of(2026, 12, 1)),
                        "created_by", supervisorId)));
        when(jdbc.queryForObject(contains("from contractor_job_progress where farm_id"), eq(Integer.class), eq(farmId), eq(jobId)))
                .thenReturn(0);
        when(jdbc.queryForObject(contains("subject_type = 'contractor_progress'"), eq(Integer.class), eq(farmId), eq(jobId)))
                .thenReturn(0);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.signOff(farmId, jobId,
                        new ContractorJobSignOffRequest("approved", "Looks done", "Camera broke"),
                        supervisorId));
        assertTrue(ex.getMessage().contains("progress"));
    }

    @Test
    void signOff_approveRejectsZeroPhotosWithoutReason() {
        when(jdbc.queryForList(contains("for update"), eq(farmId), eq(jobId)))
                .thenReturn(List.of(Map.of(
                        "id", jobId, "status", "in_progress",
                        "start_date", Date.valueOf(LocalDate.of(2026, 12, 1)),
                        "created_by", supervisorId)));
        when(jdbc.queryForObject(contains("from contractor_job_progress where farm_id"), eq(Integer.class), eq(farmId), eq(jobId)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("subject_type = 'contractor_progress'"), eq(Integer.class), eq(farmId), eq(jobId)))
                .thenReturn(0);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.signOff(farmId, jobId,
                        new ContractorJobSignOffRequest("approved", "Looks good", "   "),
                        supervisorId));
        assertTrue(ex.getMessage().contains("noPhotoReason"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void signOff_approveWithNoPhotoReasonComputesSelfSignedAndUpdatesStatus() {
        when(jdbc.queryForList(contains("for update"), eq(farmId), eq(jobId)))
                .thenReturn(List.of(Map.of(
                        "id", jobId, "status", "in_progress",
                        "start_date", Date.valueOf(LocalDate.of(2026, 12, 1)),
                        "created_by", supervisorId)));
        when(jdbc.queryForObject(contains("from contractor_job_progress where farm_id"), eq(Integer.class), eq(farmId), eq(jobId)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("subject_type = 'contractor_progress'"), eq(Integer.class), eq(farmId), eq(jobId)))
                .thenReturn(0);
        when(jdbc.query(contains("select recorded_by from contractor_job_progress"), any(RowMapper.class), eq(farmId), eq(jobId)))
                .thenReturn(List.of(operatorId));
        UUID signOffId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("insert into contractor_job_signoffs"), any(RowMapper.class),
                eq(farmId), eq(jobId), eq("approved"), eq("Verified on site"), eq("Phone camera failed"),
                eq(0), eq(true), eq(supervisorId)))
                .thenReturn(new ContractorJobSignOffDto(signOffId, jobId, "approved", "Verified on site",
                        "Phone camera failed", 0, true, supervisorId, Timestamp.from(Instant.now()).toInstant().atOffset(java.time.ZoneOffset.UTC)));

        ContractorJobSignOffDto res = service.signOff(farmId, jobId,
                new ContractorJobSignOffRequest("approved", "Verified on site", "Phone camera failed"),
                supervisorId);

        assertEquals("approved", res.decision());
        assertTrue(res.selfSigned());
        verify(jdbc).update(contains("set status = 'signed_off'"), eq(farmId), eq(jobId));
    }

    @Test
    @SuppressWarnings("unchecked")
    void signOff_rejectKeepsJobOpenForRework() {
        UUID otherSup = UUID.randomUUID();
        when(jdbc.queryForList(contains("for update"), eq(farmId), eq(jobId)))
                .thenReturn(List.of(Map.of(
                        "id", jobId, "status", "in_progress",
                        "start_date", Date.valueOf(LocalDate.of(2026, 12, 1)),
                        "created_by", supervisorId)));
        when(jdbc.queryForObject(contains("from contractor_job_progress where farm_id"), eq(Integer.class), eq(farmId), eq(jobId)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("subject_type = 'contractor_progress'"), eq(Integer.class), eq(farmId), eq(jobId)))
                .thenReturn(1);
        when(jdbc.query(contains("select recorded_by from contractor_job_progress"), any(RowMapper.class), eq(farmId), eq(jobId)))
                .thenReturn(List.of(operatorId));
        UUID signOffId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("insert into contractor_job_signoffs"), any(RowMapper.class),
                eq(farmId), eq(jobId), eq("rejected"), eq("North corner still overgrown"), isNull(),
                eq(1), eq(false), eq(otherSup)))
                .thenReturn(new ContractorJobSignOffDto(signOffId, jobId, "rejected", "North corner still overgrown",
                        null, 1, false, otherSup, Timestamp.from(Instant.now()).toInstant().atOffset(java.time.ZoneOffset.UTC)));

        ContractorJobSignOffDto res = service.signOff(farmId, jobId,
                new ContractorJobSignOffRequest("rejected", "North corner still overgrown", null),
                otherSup);

        assertEquals("rejected", res.decision());
        assertFalse(res.selfSigned());
        verify(jdbc, never()).update(contains("set status = 'signed_off'"), any(), any());
    }

    @Test
    void signOff_signedOffJobIsConflict() {
        when(jdbc.queryForList(contains("for update"), eq(farmId), eq(jobId)))
                .thenReturn(List.of(Map.of(
                        "id", jobId, "status", "signed_off",
                        "start_date", Date.valueOf(LocalDate.of(2026, 12, 1)),
                        "created_by", supervisorId)));

        assertThrows(ConflictException.class,
                () -> service.signOff(farmId, jobId,
                        new ContractorJobSignOffRequest("approved", "Second try", "no camera"),
                        supervisorId));
    }

    @Test
    @SuppressWarnings("unchecked")
    void listJobs_masksMoneyFieldsWhenIncludeMoneyFalse() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject("signoff_id", UUID.class)).thenReturn(null);
        when(rs.getObject("id", UUID.class)).thenReturn(jobId);
        when(rs.getString("job_code")).thenReturn("BOR-2026-001");
        when(rs.getObject("contractor_worker_id", UUID.class)).thenReturn(workerId);
        when(rs.getString("contractor_code")).thenReturn("W-002");
        when(rs.getString("contractor_name")).thenReturn("Dedi");
        when(rs.getString("contractor_company")).thenReturn("CV Tani");
        when(rs.getString("work_type")).thenReturn("dredging");
        when(rs.getString("title")).thenReturn("Dredge canal");
        when(rs.getString("target_type")).thenReturn("farm");
        when(rs.getString("target_label")).thenReturn("Farm");
        when(rs.getBigDecimal("agreed_amount_idr")).thenReturn(new BigDecimal("3500000"));
        when(rs.getString("currency")).thenReturn("IDR");
        when(rs.getObject("start_date", LocalDate.class)).thenReturn(LocalDate.of(2026, 12, 1));
        when(rs.getString("status")).thenReturn("signed_off");
        when(rs.getObject("expense_id", UUID.class)).thenReturn(UUID.randomUUID());
        when(rs.getBigDecimal("expense_amount_idr")).thenReturn(new BigDecimal("3500000"));
        when(rs.getString("expense_receipt_ref")).thenReturn("INV-9");
        when(rs.getObject("created_at")).thenReturn(Timestamp.from(Instant.now()));

        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(inv -> {
            RowMapper<ContractorJobDto> mapper = inv.getArgument(1);
            return List.of(mapper.mapRow(rs, 0));
        });

        List<ContractorJobDto> supervisorRows = service.listJobs(farmId, null, null, null, false, false);
        assertNull(supervisorRows.get(0).agreedAmountIdr());
        assertNull(supervisorRows.get(0).expenseId());
        assertNull(supervisorRows.get(0).expenseAmountIdr());
        assertNull(supervisorRows.get(0).expenseReceiptRef());

        List<ContractorJobDto> managerRows = service.listJobs(farmId, null, null, null, false, true);
        assertEquals(new BigDecimal("3500000"), managerRows.get(0).agreedAmountIdr());
        assertNotNull(managerRows.get(0).expenseId());
    }
}

