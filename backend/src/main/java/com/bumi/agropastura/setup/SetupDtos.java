package com.bumi.agropastura.setup;

import com.bumi.agropastura.dto.PlaceDtos;
import com.bumi.agropastura.gis.dto.GisDtos.WaterSourceDto;
import com.bumi.agropastura.water.WaterNetworkDtos.WaterNetworkEdgeDto;
import com.bumi.agropastura.water.WaterNetworkDtos.WaterNetworkNodeDto;
import com.bumi.agropastura.water.WaterNetworkDtos.WaterNetworkZoneLinkDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Wire DTOs for Start Without SQL slice A. */
public final class SetupDtos {
    private SetupDtos() {}

    public record RedeemRequest(@NotBlank @Size(max = 64) String code,
                                @NotBlank @Size(max = 120) String companyName) {}

    public record FarmCreateRequest(@NotBlank @Size(max = 40) String code,
                                    @NotBlank @Size(max = 120) String name,
                                    @NotBlank String timezone,
                                    @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
                                    @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
                                    BigDecimal elevationM) {}

    public record SetupProgressDto(boolean location, int blocks, int zones, int crops, int waterLines,
                                   boolean baseline, boolean device, boolean reading) {}

    public record BlockDto(UUID id, String code, String name, String ownershipMode, UUID partnerId, String partnerName) {
        public BlockDto(UUID id, String code, String name) {
            this(id, code, name, "own", null, null);
        }
    }

    public record SoilOption(UUID versionId, String code, String name) {}

    public record CropOption(UUID versionId, String code, String name, List<String> stages) {}

    public record SetupOptionsDto(List<BlockDto> blocks, List<SoilOption> soils, List<CropOption> crops) {}

    public record BlockCreateRequest(@NotBlank @Size(max = 40) String code,
                                     @NotBlank @Size(max = 120) String name,
                                     @Positive BigDecimal areaM2,
                                     @Pattern(regexp = "own|inti_plasma|gaduhan") String ownershipMode,
                                     UUID partnerId) {
        public BlockCreateRequest(String code, String name, BigDecimal areaM2) {
            this(code, name, areaM2, null, null);
        }
    }

    public record ZoneCreateRequest(@NotBlank @Size(max = 40) String code,
                                    @NotBlank @Size(max = 120) String name,
                                    UUID blockId,
                                    @NotNull UUID soilProfileVersionId,
                                    @Positive BigDecimal areaM2,
                                    Map<String, Object> boundary) {}

    public record CropBatchRequest(@NotNull UUID zoneId,
                                   @NotNull UUID cropProfileVersionId,
                                   @NotBlank String stage,
                                   @NotNull LocalDate startDate) {}

    public record ManifoldDto(UUID id, String code, String name) {}

    public record WaterNetworkDto(
            List<PlaceDtos.PumpDto> pumps,
            List<ManifoldDto> manifolds,
            List<WaterSourceDto> waterSources,
            List<WaterNetworkNodeDto> nodes,
            List<WaterNetworkEdgeDto> edges,
            List<WaterNetworkZoneLinkDto> zoneLinks
    ) {}

    public record ZoneShare(@NotNull UUID zoneId,
                            @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("1") BigDecimal share) {}

    public record WaterLineRequest(UUID pumpId,
                                   @Size(max = 40) String pumpCode,
                                   @Size(max = 120) String pumpName,
                                   UUID manifoldId,
                                   @Size(max = 40) String manifoldCode,
                                   @Size(max = 120) String manifoldName,
                                   @NotBlank @Size(max = 40) String code,
                                   @NotBlank @Size(max = 120) String name,
                                   @NotNull @Positive BigDecimal flowRateLMin,
                                   @NotEmpty @Valid List<ZoneShare> zones) {}

    public record AssetLifecycleDto(UUID id, String code, String name, boolean isActive, Instant retiredAt) {}

    public record AssetUpdateRequest(@Size(max = 120) String name, Boolean retired) {}

    public record BatchActivationResultDto(LocalDate farmDate,
                                           int activatedCount,
                                           int skippedConflictCount,
                                           List<UUID> activatedBatchIds,
                                           List<UUID> skippedBatchIds) {}

    public record DemoFarmResultDto(UUID farmId, String code, String name, int zonesCreated, int batchesCreated) {}
}
