package com.bumi.agropastura.harvest;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Request and response records of harvest reconciliation. */
public final class HarvestDtos {

    private HarvestDtos() {}

    public record MillRequest(@NotBlank @Size(max = 100) String name) {}

    public record MillDto(UUID id, String name) {}

    public record BunchWeightRequest(@NotNull UUID id, @NotNull UUID zoneId,
                                     @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal avgKg,
                                     @NotNull @Positive Integer sampleBunches, @NotNull LocalDate effectiveFrom) {}

    public record BunchWeightDto(UUID id, UUID zoneId, BigDecimal avgKg, int sampleBunches, LocalDate effectiveFrom) {}

    public record SettingsRequest(@NotNull LocalDate startDate) {}

    /** {@code startDate} is null when it was never set. */
    public record SettingsDto(LocalDate startDate) {}

    public record LoadLine(@NotNull UUID zoneId, @NotNull @Positive Integer bunches) {}

    /** A correction, including a void, sends the full record. */
    public record TruckLoadRequest(@NotNull UUID id, @NotBlank @Size(max = 20) String plate,
                                   @NotBlank @Size(max = 100) String driverName,
                                   @NotEmpty List<@NotNull @Valid LoadLine> lines, @NotNull OffsetDateTime loadedAt,
                                   UUID correctsId, Boolean voided) {}

    public record GradingLine(@NotBlank @Pattern(regexp = "unripe|rotten|long_stalk|dirt|water|other") String reason,
                              @NotNull @Positive BigDecimal kg,
                              @Positive @DecimalMax("100") BigDecimal percent) {}

    public record MillTicketRequest(@NotNull UUID id, @NotNull UUID loadId, @NotNull UUID millId,
                                    @NotBlank @Size(max = 60) String ticketNo,
                                    @NotNull @Positive @Digits(integer = 11, fraction = 3) BigDecimal grossKg,
                                    @NotNull @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal tareKg,
                                    @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal deductionKg,
                                    @NotNull OffsetDateTime weighedAt, UUID correctsId, Boolean voided,
                                    List<@NotNull @Valid GradingLine> grading,
                                    @Min(1) @Max(2) Integer splitSequence) {
        public MillTicketRequest(UUID id, UUID loadId, UUID millId, String ticketNo, BigDecimal grossKg,
                                 BigDecimal tareKg, BigDecimal deductionKg, OffsetDateTime weighedAt,
                                 UUID correctsId, Boolean voided, List<GradingLine> grading) {
            this(id, loadId, millId, ticketNo, grossKg, tareKg, deductionKg, weighedAt, correctsId, voided, grading, null);
        }

        public MillTicketRequest(UUID id, UUID loadId, UUID millId, String ticketNo, BigDecimal grossKg,
                                 BigDecimal tareKg, BigDecimal deductionKg, OffsetDateTime weighedAt,
                                 UUID correctsId, Boolean voided) {
            this(id, loadId, millId, ticketNo, grossKg, tareKg, deductionKg, weighedAt, correctsId, voided, null, null);
        }
    }

    /** No weights: field operators read this. */
    public record TruckLoadDto(UUID id, UUID rootId, String plate, String driverName, OffsetDateTime loadedAt,
                               List<LoadLine> lines, boolean hasTicket) {}

    public record TicketDto(UUID id, UUID millId, String millName, String ticketNo, BigDecimal grossKg,
                            BigDecimal tareKg, BigDecimal netKg, BigDecimal deductionKg, OffsetDateTime weighedAt,
                            List<com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto> photos,
                            List<GradingLine> grading) {}

    public record TripDto(UUID rootId, TruckLoadDto load, TicketDto ticket, String comparison, Double expectedKg,
                          Double gapPct, boolean beyondLimit, boolean calculating, boolean weighedBeforeLoaded,
                          List<com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto> alerts) {}

    public record BlockDto(UUID zoneId, String zoneCode, double harvested, double loaded, double writtenOff,
                           double waiting, LocalDate oldestWaitingDate, List<LocalDate> notComparedDays,
                           boolean calculating, List<com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto> alerts) {}

    public record HarvestReportDto(UUID id, UUID zoneId, BigDecimal quantity, String uom, String grade, String note,
                                   OffsetDateTime observedAt) {}

    public record ReconciliationDto(LocalDate startDate, List<TripDto> trips, List<BlockDto> blocks,
                                    List<HarvestReportDto> reports) {}

    public record Change(UUID id, OffsetDateTime at, String byName, boolean voided,
                         java.util.Map<String, Object> values) {}

    public record TripHistoryDto(List<Change> loads, List<Change> tickets,
                                 List<java.util.Map<String, Object>> trace) {}

    public record TicketPriceRequest(@NotNull UUID id, @NotNull UUID ticketId,
                                     @NotNull @Positive BigDecimal pricePerKg, @NotNull LocalDate pricedOn,
                                     @Size(max = 500) String note, UUID correctsId, Boolean voided,
                                     @PositiveOrZero @Digits(integer = 12, fraction = 2) BigDecimal freightDeductionIdr,
                                     @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal withholdingTaxPct,
                                     @PositiveOrZero @Digits(integer = 12, fraction = 2) BigDecimal withholdingTaxIdr) {
        public TicketPriceRequest(UUID id, UUID ticketId, BigDecimal pricePerKg, LocalDate pricedOn,
                                  String note, UUID correctsId, Boolean voided) {
            this(id, ticketId, pricePerKg, pricedOn, note, correctsId, voided, null, null, null);
        }
    }

    public record TicketPriceDto(UUID id, BigDecimal pricePerKg, String currency, LocalDate pricedOn, String note,
                                 BigDecimal freightDeductionIdr, BigDecimal withholdingTaxPct,
                                 BigDecimal withholdingTaxIdr, BigDecimal computedTaxIdr,
                                 BigDecimal expectedNetIdr) {}

    public record DeliveryDto(UUID loadRootId, OffsetDateTime loadedAt, String plate, String driverName, int bunches,
                              TicketDto ticket, TicketPriceDto price, DeliveryMath.PayStatus status,
                              BigDecimal payableKg, BigDecimal amount, boolean changedSincePriced,
                              Integer splitSequence) {
        public DeliveryDto(UUID loadRootId, OffsetDateTime loadedAt, String plate, String driverName, int bunches,
                           TicketDto ticket, TicketPriceDto price, DeliveryMath.PayStatus status,
                           BigDecimal payableKg, BigDecimal amount, boolean changedSincePriced) {
            this(loadRootId, loadedAt, plate, driverName, bunches, ticket, price, status, payableKg, amount,
                    changedSincePriced, null);
        }
    }

    public record GradingTotal(String reason, BigDecimal kg) {}

    public record DeliveryTotals(int trips, int pricedTrips, BigDecimal netKg, BigDecimal deductionKg,
                                 BigDecimal deductionPct, BigDecimal payableKg, BigDecimal amount,
                                 BigDecimal avgPricePerKg, List<GradingTotal> grading) {}

    public record DeliveriesDto(List<DeliveryDto> trips, DeliveryTotals totals) {}

    public record MillComparisonDto(UUID millId, String millName, int ticketCount, BigDecimal totalNetKg,
                                    BigDecimal totalDeductionKg, BigDecimal avgGradingCutPct,
                                    BigDecimal totalFreightIdr, BigDecimal totalTaxIdr,
                                    BigDecimal totalGrossAmountIdr, BigDecimal totalExpectedNetIdr,
                                    BigDecimal netEffectivePricePerKg) {}

    public record SettlementMatchRequest(@NotNull UUID millTicketId,
                                         @NotBlank @Size(max = 120) String bankReference,
                                         @NotNull LocalDate settledOn,
                                         @NotNull @PositiveOrZero @Digits(integer = 12, fraction = 2) BigDecimal receivedIdr,
                                         @Size(max = 1000) String notes) {}

    public record SettlementMatchDto(UUID id, UUID farmId, UUID millTicketId, String ticketNo, String millName,
                                     String bankReference, LocalDate settledOn, BigDecimal expectedNetIdr,
                                     BigDecimal receivedIdr, BigDecimal varianceIdr, String status,
                                     String notes, UUID recordedBy, OffsetDateTime createdAt) {}

    public record PeatWaterTableRequest(@NotNull LocalDate measuredOn,
                                        @NotNull @DecimalMin("0") @DecimalMax("500") @Digits(integer = 3, fraction = 1) BigDecimal waterTableDepthCm,
                                        @Size(max = 60) String piezometerCode,
                                        @Size(max = 1000) String notes) {}

    public record PeatWaterTableDto(UUID id, UUID farmId, UUID blockId, String blockCode, LocalDate measuredOn,
                                    BigDecimal waterTableDepthCm, String piezometerCode, String notes,
                                    boolean advisoryExceeded, BigDecimal advisoryThresholdCm,
                                    UUID recordedBy, OffsetDateTime createdAt) {}

    public record StaleBunchWeightAlertDto(UUID zoneId, String zoneCode, UUID blockId, String blockCode,
                                           LocalDate lastEffectiveFrom, Integer daysSinceSample, int thresholdDays) {}

    public record OverdueHarvestRoundAlertDto(UUID blockId, String blockCode, Integer plantingYear,
                                              LocalDate lastHarvestDate, Integer daysSinceHarvest, int thresholdDays) {}

    public record HarvestAdvisoriesDto(List<StaleBunchWeightAlertDto> staleBunchWeights,
                                       List<OverdueHarvestRoundAlertDto> overdueHarvestRounds,
                                       int bunchWeightStaleDays, int harvestRoundOverdueDays) {}

    public record HarvestWriteOffDto(UUID id, UUID zoneId, String zoneCode, String zoneName, BigDecimal bunches,
                                     String reason, String note, UUID alertId, UUID recordedBy, String recordedByName,
                                     OffsetDateTime createdAt, String lossStatus,
                                     List<com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto> photos) {}
}
