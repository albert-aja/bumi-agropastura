package com.bumi.agropastura.crews;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Wire DTOs for H2 Slice 2 crews, contractors, attendance, piece rates, and payroll export. */
public final class CrewDtos {
    private CrewDtos() {}

    public record CrewDto(UUID id, String code, String name, String foremanName, boolean active) {}

    public record CrewCreateRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 120) String name,
            @Size(max = 120) String foremanName) {}

    public record WorkerDto(
            UUID id,
            UUID crewId,
            String crewCode,
            String code,
            String name,
            String workerKind,
            String contractorCompany,
            UUID userId,
            String payBasis,
            BigDecimal dailyRateIdr,
            String currency,
            boolean active) {}

    public record WorkerCreateRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = "employee|contractor") String workerKind,
            UUID crewId,
            @Size(max = 120) String contractorCompany,
            UUID userId,
            @Pattern(regexp = "daily|piece|mixed") String payBasis,
            @DecimalMin("0") BigDecimal dailyRateIdr) {}

    public record WorkerUpdateRequest(
            UUID crewId,
            @Size(max = 120) String contractorCompany,
            @Pattern(regexp = "daily|piece|mixed") String payBasis,
            @DecimalMin("0") BigDecimal dailyRateIdr,
            Boolean active) {}

    public record PieceRateDto(
            UUID id,
            UUID crewId,
            String crewCode,
            String taskCode,
            String uomCode,
            BigDecimal ratePerUnit,
            String currency,
            LocalDate effectiveFrom,
            String note) {}

    public record PieceRateRequest(
            UUID crewId,
            @NotBlank @Size(max = 60) String taskCode,
            @NotBlank @Size(max = 20) String uomCode,
            @NotNull @DecimalMin("0") BigDecimal ratePerUnit,
            @NotNull LocalDate effectiveFrom,
            @Size(max = 500) String note) {}

    public record AttendanceDto(
            UUID id,
            UUID workerId,
            String workerCode,
            String workerName,
            UUID crewId,
            String crewCode,
            LocalDate workDate,
            String status,
            BigDecimal hoursWorked,
            UUID blockId,
            UUID zoneId,
            String note,
            UUID correctsId,
            OffsetDateTime createdAt) {}

    public record AttendanceRequest(
            @NotNull UUID id,
            @NotNull UUID workerId,
            UUID crewId,
            @NotNull LocalDate workDate,
            @NotNull @Pattern(regexp = "present|half_day|absent|leave") String status,
            @DecimalMin("0") @DecimalMax("24") BigDecimal hoursWorked,
            UUID blockId,
            UUID zoneId,
            @Size(max = 1000) String note,
            UUID correctsId,
            Boolean voided) {}

    public record PieceEntryDto(
            UUID id,
            UUID workerId,
            String workerCode,
            String workerName,
            UUID crewId,
            String crewCode,
            LocalDate workDate,
            String taskCode,
            BigDecimal quantity,
            String uomCode,
            UUID blockId,
            UUID zoneId,
            UUID workOrderId,
            String note,
            UUID correctsId,
            OffsetDateTime createdAt) {}

    public record PieceEntryRequest(
            @NotNull UUID id,
            @NotNull UUID workerId,
            UUID crewId,
            @NotNull LocalDate workDate,
            @NotBlank @Size(max = 60) String taskCode,
            @NotNull @DecimalMin("0") BigDecimal quantity,
            @NotBlank @Size(max = 20) String uomCode,
            UUID blockId,
            UUID zoneId,
            UUID workOrderId,
            @Size(max = 1000) String note,
            UUID correctsId,
            Boolean voided) {}

    public record WorkerEarningsDto(
            UUID workerId,
            String workerCode,
            String workerName,
            String workerKind,
            String contractorCompany,
            String crewCode,
            String payBasis,
            int daysPresent,
            int halfDays,
            int daysAbsent,
            int daysLeave,
            BigDecimal totalHours,
            BigDecimal dailyPayIdr,
            int pieceEntryCount,
            BigDecimal piecePayIdr,
            BigDecimal totalPayIdr,
            boolean incomplete,
            List<String> missingReasons) {}

    public record EarningsSummaryDto(
            LocalDate from,
            LocalDate to,
            String currency,
            int workerCount,
            int incompleteCount,
            BigDecimal knownTotalPayIdr,
            List<WorkerEarningsDto> workers) {}
}
