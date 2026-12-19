package com.bumi.agropastura.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Wire types for device management. The api key appears only in DeviceCreatedDto and the rotate-key response. */
public final class IotDtos {
    private IotDtos() {}

    public record DeviceCreateRequest(@NotBlank @Size(max = 64) String serial, @NotBlank String name,
                                      @NotBlank String deviceTypeCode, boolean simulated) {}

    public record DeviceCreatedDto(DeviceDto device, String apiKey) {}

    public record ApiKeyDto(String apiKey) {}

    public record AttachRequest(@NotNull @Pattern(regexp = "zone|irrigation_line|pump|cold_room|tank|herd_pen") String targetType,
                                @NotNull UUID targetId,
                                @Pattern(regexp = "line_meter|zone_meter") String meterRole,
                                @NotNull OffsetDateTime from) {}

    public record AttachmentDto(String targetType, UUID targetId, String targetName, String meterRole,
                                OffsetDateTime from) {}

    public record DeviceDto(UUID id, String serial, String name, String typeCode, String status, boolean simulated,
                            AttachmentDto attachment, OffsetDateTime lastSeenAt, BigDecimal lastBatteryV) {}
}
