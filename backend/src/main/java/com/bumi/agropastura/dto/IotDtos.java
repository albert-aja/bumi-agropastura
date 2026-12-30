package com.bumi.agropastura.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Wire types for device management. The api key appears only in DeviceCreatedDto and the rotate-key response. */
public final class IotDtos {
    private IotDtos() {}

    public record DeviceCreateRequest(@NotBlank @Size(max = 64) String serial, @NotBlank String name,
                                      @NotBlank String deviceTypeCode, boolean simulated) {}

    public record DeviceCreatedDto(DeviceDto device, String apiKey) {}

    public record ApiKeyDto(String apiKey) {}

    public record AttachRequest(@NotNull @Pattern(regexp = "zone|irrigation_line|pump|cold_room|tank|herd_pen|warehouse|animal|equipment|water_unit|biogas_digester") String targetType,
                                @NotNull UUID targetId,
                                @Pattern(regexp = "line_meter|zone_meter") String meterRole,
                                @NotNull OffsetDateTime from) {}

    public record AttachmentDto(String targetType, UUID targetId, String targetName, String meterRole,
                                OffsetDateTime from) {}

    /** Full attachment timeline row; {@code status} is active, ended, or cancelled (never took effect). */
    public record AttachmentHistoryDto(UUID id, String targetType, UUID targetId, String targetName, String meterRole,
                                       OffsetDateTime attachedFrom, OffsetDateTime attachedTo, String status) {}

    public record DeviceDto(UUID id, String serial, String name, String typeCode, String status, boolean simulated,
                            AttachmentDto attachment, OffsetDateTime lastSeenAt, BigDecimal lastBatteryV) {}

    /** Hourly average of the measured battery_v readings; {@code at} is the start of the hour (UTC). */
    public record BatteryHourDto(OffsetDateTime at, BigDecimal volts) {}

    /**
     * A device with its latest telemetry.health result; the result fields are null until the job has run.
     * {@code stale} is computed per request, not read from the result. Runway and slope are null unless
     * {@code batteryCurrent}: the result was evaluated recently enough to still describe the battery.
     */
    public record DeviceHealthDto(UUID id, String serial, String typeCode, AttachmentDto attachment,
                                  OffsetDateTime lastSeenAt, BigDecimal lastBatteryV, boolean simulated,
                                  boolean stale, Double batteryRunwayDays, Double batterySlopeVPerDay,
                                  OffsetDateTime evaluatedAt, boolean batteryCurrent, List<String> alertCodes,
                                  boolean batteryServiceDue,
                                  List<BatteryHourDto> batterySeries, Double batteryVMin) {}
}
