package com.bumi.agropastura.coldchain;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTOs for simple cold-chain/carcass lots, movements, product profiles, and meat.carcass@1. */
public final class ColdChainDtos {

    private ColdChainDtos() {}

    public record ProductProfileDto(UUID profileId, UUID versionId, String code, String name, String category,
                                    int version, LocalDate effectiveFrom, boolean placeholder,
                                    Map<String, Object> params, String notes) {}

    public record ColdChainLotDto(UUID id, UUID traceLotId, String lotCode, UUID productProfileVersionId,
                                  String productCode, String productName, UUID sourceGroupId, UUID sourceAnimalId,
                                  LocalDate slaughteredOrPackedOn, Integer headCount, BigDecimal liveWeightKg,
                                  BigDecimal entryTempC, BigDecimal currentBalanceKg, String notes) {}

    public record ColdChainLotCreateRequest(
            @NotNull UUID id,
            @NotNull UUID productProfileVersionId,
            @Size(max = 40) String lotCode,
            UUID sourceGroupId,
            UUID sourceAnimalId,
            @NotNull LocalDate slaughteredOrPackedOn,
            @Positive Integer headCount,
            @Positive BigDecimal liveWeightKg,
            BigDecimal entryTempC,
            @Size(max = 1000) String notes) {}

    public record ColdLotMovementDto(UUID id, UUID lotId, UUID coldRoomId, String movementType,
                                     OffsetDateTime movedAt, LocalDate calcDate, BigDecimal quantityKg,
                                     Map<String, Object> cutBreakdown, BigDecimal entryTempC,
                                     UUID reversesMovementId, UUID sourceRunId, String reason) {}

    public record ColdLotMovementCreateRequest(
            @NotNull UUID id,
            UUID coldRoomId,
            @NotNull @Pattern(regexp = "PROCESS_OUT|CHILL_IN|DISPATCH_OUT|RETURN_IN|REVERSAL|SPOILAGE_OUT") String movementType,
            @NotNull OffsetDateTime movedAt,
            LocalDate calcDate,
            @NotNull @DecimalMin(value = "-999999", inclusive = false) BigDecimal quantityKg,
            Map<String, Object> cutBreakdown,
            BigDecimal entryTempC,
            UUID reversesMovementId,
            @Size(max = 500) String reason) {}

    public record CarcassAnalysisDto(UUID lotId, UUID runId, BigDecimal shrunkLwKg,
                                     BigDecimal predictedHcwKg, BigDecimal predictedCcwKg,
                                     BigDecimal predictedSaleableKg, BigDecimal predictedBoneKg,
                                     BigDecimal predictedTrimKg, BigDecimal predictedOffalKg,
                                     BigDecimal massBalanceDeltaKg,
                                     BigDecimal actualHcwKg, BigDecimal actualCcwKg,
                                     BigDecimal acceptedBuyerKg,
                                     BigDecimal costPerKgHcw, BigDecimal costPerKgCcw,
                                     List<String> flags, boolean incomplete, List<String> missing,
                                     boolean placeholder) {}
}
