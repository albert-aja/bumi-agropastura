package com.bumi.agropastura.company;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Advisory scheduled CSV/PDF email digest DTOs (org-scoped, manager+ only). */
public final class DigestDtos {

    private DigestDtos() {}

    public record CreateDigestScheduleRequest(
            UUID farmId,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = "csv|pdf") String format,
            @NotBlank @Pattern(regexp = "daily|weekly") String cadence,
            @NotNull @Min(0) @Max(23) Short sendHourLocal,
            @Min(1) @Max(7) Short dayOfWeek,
            @NotEmpty @Size(max = 20) List<@NotBlank @Email String> recipientEmails,
            Boolean enabled
    ) {}

    public record UpdateDigestScheduleRequest(
            @Size(max = 120) String name,
            @Pattern(regexp = "csv|pdf") String format,
            @Pattern(regexp = "daily|weekly") String cadence,
            @Min(0) @Max(23) Short sendHourLocal,
            @Min(1) @Max(7) Short dayOfWeek,
            @Size(max = 20) List<@NotBlank @Email String> recipientEmails,
            Boolean enabled
    ) {}

    public record DigestScheduleDto(
            UUID id,
            UUID organizationId,
            UUID farmId,
            String farmName,
            String name,
            String format,
            String cadence,
            short sendHourLocal,
            Short dayOfWeek,
            List<String> recipientEmails,
            boolean enabled,
            OffsetDateTime lastSentAt,
            UUID createdBy,
            OffsetDateTime createdAt,
            String lastDeliveryStatus
    ) {}

    public record DigestDeliveryDto(
            UUID id,
            UUID scheduleId,
            OffsetDateTime sentAt,
            String status,
            String errorMessage
    ) {}
}
