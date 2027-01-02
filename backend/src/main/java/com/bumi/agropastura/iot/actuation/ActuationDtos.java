package com.bumi.agropastura.iot.actuation;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Immutable DTOs for opt-in remote & automated actuation (module: iot_actuation). */
public final class ActuationDtos {
    private ActuationDtos() {}

    public record RuleRequest(
            UUID zoneId,
            @NotBlank @Size(max = 160) String name,
            UUID sourceDeviceId,
            @NotBlank @Size(max = 80) String channel,
            @NotBlank @Pattern(regexp = "gt|gte|lt|lte") String operator,
            @NotNull BigDecimal thresholdValue,
            UUID targetDeviceId,
            @NotBlank @Pattern(regexp = "sprinkler_on|sprinkler_off|valve_open|valve_close|pump_on|pump_off|fan_on|fan_off")
            String actionType,
            @Min(0) @Max(3600) Integer debounceSec,
            @Min(0) @Max(86400) Integer cooldownSec,
            @Min(1) @Max(3600) Integer maxRuntimeSec,
            @Min(10) @Max(86400) Integer staleAfterSec,
            Boolean requireFeedbackCheck,
            UUID feedbackDeviceId,
            Boolean enabled
    ) {}

    public record RuleToggleRequest(@NotNull Boolean enabled) {}

    public record RuleDto(
            UUID id,
            UUID farmId,
            UUID zoneId,
            String name,
            UUID sourceDeviceId,
            String channel,
            String operator,
            BigDecimal thresholdValue,
            UUID targetDeviceId,
            String actionType,
            int debounceSec,
            int cooldownSec,
            int maxRuntimeSec,
            int staleAfterSec,
            boolean requireFeedbackCheck,
            UUID feedbackDeviceId,
            boolean enabled,
            UUID createdBy,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {}

    public record ManualCommandRequest(
            UUID zoneId,
            UUID targetDeviceId,
            @NotBlank @Pattern(regexp = "sprinkler_on|sprinkler_off|valve_open|valve_close|pump_on|pump_off|fan_on|fan_off")
            String actionType,
            @Min(1) @Max(3600) Integer maxRuntimeSec,
            @Size(max = 1000) String note
    ) {}

    public record EmergencyStopRequest(
            UUID zoneId,
            UUID targetDeviceId,
            @Size(max = 1000) String reason
    ) {}

    public record CommandEventRequest(
            @NotBlank @Pattern(regexp = "queued|published|ack_received|completed|cancelled|emergency_stopped|watchdog_timeout|feedback_ok|feedback_no_flow|feedback_stuck_on")
            String eventType,
            BigDecimal telemetryValue,
            Map<String, Object> detail
    ) {}

    public record CommandDto(
            UUID id,
            UUID farmId,
            UUID zoneId,
            UUID targetDeviceId,
            UUID ruleId,
            String actionType,
            String triggerSource,
            Integer maxRuntimeSec,
            String statusAtIssue,
            String blockReason,
            String note,
            UUID requestedBy,
            OffsetDateTime expiresAt,
            OffsetDateTime createdAt
    ) {}

    public record CommandEventDto(
            UUID id,
            UUID commandId,
            String eventType,
            BigDecimal telemetryValue,
            Map<String, Object> detail,
            UUID recordedBy,
            OffsetDateTime createdAt
    ) {}

    public record RuleEvaluationDto(
            UUID id,
            UUID ruleId,
            OffsetDateTime sourceReadingTs,
            BigDecimal observedValue,
            String dataQuality,
            String decision,
            String reason,
            UUID commandId,
            OffsetDateTime evaluatedAt
    ) {}

    public record StatusDto(
            boolean moduleEnabled,
            boolean emergencyStopActive,
            int activeRuleCount,
            int totalCommandCount,
            int blockedCommandCount,
            int feedbackAnomalyCount,
            String publisherMode,
            OffsetDateTime lastEmergencyStopAt
    ) {}

    public record EvaluateRequest(
            OffsetDateTime sourceReadingTs,
            BigDecimal observedValue,
            @Pattern(regexp = "measured|missing|stale|simulated") String dataQuality,
            OffsetDateTime now
    ) {}

    public record FeedbackCheckResult(
            UUID commandId,
            String outcome,
            BigDecimal telemetryValue,
            String detail
    ) {}

    public record OverviewDto(
            StatusDto status,
            List<RuleDto> rules,
            List<CommandDto> commands,
            List<CommandEventDto> events,
            List<RuleEvaluationDto> evaluations
    ) {}
}
