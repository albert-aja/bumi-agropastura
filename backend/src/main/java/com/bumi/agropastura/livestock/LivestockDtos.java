package com.bumi.agropastura.livestock;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response shapes for the livestock API. */
public final class LivestockDtos {

    private LivestockDtos() {
    }

    /** Identifies a head that is already counted in the group. It does not change the head count. */
    public record AnimalRequest(
            @NotNull UUID groupId,
            @NotBlank @Size(max = 60) String tag,
            @Size(max = 60) String rfid,
            @NotBlank String sex,
            LocalDate birthDate,
            UUID damId,
            UUID sireId,
            /* herd shots this head was in while it had no tag; may be null */
            List<UUID> vaccinationIds) {
    }

    public record AnimalDto(UUID id, UUID groupId, String tag, String rfid, String sex, LocalDate birthDate,
                            UUID damId, UUID sireId, String status, MotherStateDto motherState) {
    }

    /**
     * Mother-care state of a female animal. {@code matedUnchecked}: an open mating with no conclusive pregnancy check.
     */
    public record MotherStateDto(boolean pregnant, boolean lactating, boolean dry, boolean matedUnchecked,
                                 LocalDate dueOn, LocalDate dryOffOn, LocalDate weanOn, LocalDate nextBreedingOn) {
    }

    public record BlockDto(UUID id, String code, String name) {
    }

    /**
     * Head change: purchase, sale, death, cull or adjustment. {@code heads} is positive except
     * for an adjustment, where it is signed. With {@code animalId} the animal leaves the registry.
     */
    public record HeadEventRequest(
            @NotNull UUID groupId,
            UUID animalId,
            @NotBlank String eventType,
            @NotNull Integer heads,
            @NotNull LocalDate eventDate,
            @Size(max = 300) String reason) {
    }

    /** Move heads, or one registered animal, between groups of the same species. */
    public record MovementRequest(
            @NotNull UUID fromGroupId,
            @NotNull UUID toGroupId,
            UUID animalId,
            @NotNull @Positive Integer heads,
            @NotNull LocalDate eventDate) {
    }

    public record Offspring(
            @NotBlank @Size(max = 60) String tag,
            @Size(max = 60) String rfid,
            @NotBlank String sex) {
    }

    /** Live births. Tagged offspring are registered; the rest are counted only. */
    public record BirthRequest(
            @NotNull UUID damId,
            UUID sireId,
            @NotNull LocalDate bornOn,
            @NotNull @Positive Integer liveBorn,
            List<@jakarta.validation.Valid Offspring> offspring) {
    }

    public record MatingRequest(
            @NotNull UUID damId,
            UUID sireId,
            @NotNull LocalDate bredOn,
            @NotBlank String method) {
    }

    /** {@code result} is pregnant, not_pregnant or unsure; {@code method} is palpation, ultrasound, observation or other. */
    public record PregnancyCheckRequest(
            @NotNull UUID matingId,
            @NotNull LocalDate checkedOn,
            @NotBlank String result,
            @NotBlank String method,
            @Size(max = 300) String note) {
    }

    /** One date on the breeding calendar: "heat_check" (watch for a return to heat) or "due" (birth expected). */
    public record BreedingEventDto(UUID matingId, UUID damId, String damTag, String species, String kind, LocalDate date) {
    }

    public record MatingDto(UUID id, UUID damId, UUID sireId, LocalDate bredOn, String method,
                            LocalDate expectedDueOn) {
    }

    /** Links an untagged litter birth event to close an open mating without mutating mating history. */
    public record MatingBirthLinkRequest(@NotNull UUID birthEventId) {
    }

    public record WeighingRequest(
            @NotNull UUID groupId,
            UUID animalId,
            @NotNull LocalDate weighedOn,
            @NotNull @Positive Integer headCount,
            @NotNull @Positive BigDecimal totalWeightKg) {
    }

    public record RationRequest(
            @NotNull UUID groupId,
            @NotNull UUID itemId,
            @NotNull @PositiveOrZero BigDecimal kgPerHeadDay,
            @NotNull LocalDate validFrom) {
    }

    /** Current plan line with the daily need for the whole group. */
    public record RationDto(UUID itemId, String itemCode, BigDecimal kgPerHeadDay, LocalDate validFrom,
                            BigDecimal kgPerDay) {
    }

    /** {@code quantity} is in the item's unit. Stock is drawn FEFO from inventory. */
    public record FeedingRequest(
            @NotNull UUID groupId,
            @NotNull UUID itemId,
            @NotNull @Positive BigDecimal quantity,
            @NotNull LocalDate fedOn) {
    }

    public record FeedingDto(UUID id, String stockStatus, BigDecimal requestedKg, BigDecimal issuedKg,
                             boolean heldStockPresent) {
        public FeedingDto(UUID id, String stockStatus, BigDecimal requestedKg, BigDecimal issuedKg) {
            this(id, stockStatus, requestedKg, issuedKg, false);
        }
    }

    public record SettleRequest(
            @NotBlank String mode,
            UUID itemId,
            List<UUID> ledgerIds,
            @Size(max = 500) String reason) {
    }

    public record UnsettledFeedingDto(
            UUID eventId,
            UUID groupId,
            String groupCode,
            String groupName,
            String itemText,
            UUID itemId,
            BigDecimal quantity,
            String uom,
            BigDecimal requestedKg,
            BigDecimal issuedKg,
            String stockStatus,
            boolean heldStockPresent,
            java.time.OffsetDateTime observedAt) {
    }

    public record UnlinkedHerdIssueDto(
            UUID ledgerId,
            UUID itemId,
            String itemCode,
            String itemName,
            BigDecimal quantity,
            String uomCode,
            UUID groupId,
            String groupCode,
            java.time.OffsetDateTime createdAt) {
    }

    public record UnsettledFeedingsResponse(
            List<UnsettledFeedingDto> feedings,
            List<UnlinkedHerdIssueDto> unlinkedIssues) {
    }

    public record GrazingRequest(
            @NotNull UUID groupId,
            @NotNull UUID blockId,
            @NotNull LocalDate enteredOn,
            @Positive Integer restTargetDays) {
        public GrazingRequest(UUID groupId, UUID blockId, LocalDate enteredOn) {
            this(groupId, blockId, enteredOn, null);
        }
    }

    public record GrazingExitRequest(
            @NotNull LocalDate exitedOn,
            @PositiveOrZero BigDecimal residualForageKgDmHa) {
        public GrazingExitRequest(LocalDate exitedOn) {
            this(exitedOn, null);
        }
    }

    public record GrazingDto(
            UUID id,
            UUID groupId,
            UUID blockId,
            LocalDate enteredOn,
            LocalDate exitedOn,
            Integer restTargetDays,
            BigDecimal residualForageKgDmHa) {
        public GrazingDto(UUID id, UUID groupId, UUID blockId, LocalDate enteredOn, LocalDate exitedOn) {
            this(id, groupId, blockId, enteredOn, exitedOn, null, null);
        }
    }

    public record QurbanPlanRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull LocalDate targetDate,
            @NotBlank String species,
            @NotNull @PositiveOrZero Integer minAgeMonths,
            @NotNull @Positive @Digits(integer = 7, fraction = 3) BigDecimal minWeightKg,
            @NotNull @PositiveOrZero @Digits(integer = 4, fraction = 4) BigDecimal adgKgDay) {
    }

    public record QurbanCandidateDto(
            UUID animalId,
            String tag,
            String sex,
            LocalDate birthDate,
            Integer ageMonths,
            LocalDate weighedOn,
            BigDecimal currentWeightKg,
            BigDecimal projectedWeightKg,
            boolean fit,
            UUID reservationId,
            String buyerName) {
    }

    public record QurbanPlanDto(
            UUID id,
            String name,
            LocalDate targetDate,
            String species,
            Integer minAgeMonths,
            BigDecimal minWeightKg,
            BigDecimal adgKgDay,
            List<QurbanCandidateDto> candidates) {
    }

    public record QurbanReservationRequest(
            @NotNull UUID planId,
            @NotNull UUID animalId,
            @NotBlank @Size(max = 120) String buyerName,
            @Size(max = 120) String buyerContact) {
    }

    public record QurbanReservationDto(
            UUID id,
            UUID planId,
            UUID animalId,
            String buyerName,
            String buyerContact,
            String status) {
    }

    /** ADG and FCR between the first and last weighing day. FCR is an estimate from group averages. */
    public record PerformanceDto(UUID groupId, LocalDate firstWeighedOn, LocalDate lastWeighedOn,
                                 BigDecimal firstAvgKg, BigDecimal lastAvgKg, BigDecimal adgKg,
                                 BigDecimal feedKg, BigDecimal fcr) {
    }

    public record ProductionCurvePointDto(
            LocalDate date,
            BigDecimal totalQuantity,
            BigDecimal ratePerHead,
            boolean missing) {
    }

    public record ProductionCurveDto(
            UUID groupId,
            String groupCode,
            String product,
            String unit,
            BigDecimal baselineRate,
            BigDecimal latestRate,
            BigDecimal dropPct,
            String alertCode,
            String alertAction,
            boolean alertTriggered,
            String dedupKey,
            List<ProductionCurvePointDto> points) {
    }

    public record TargetWeightPlanDto(
            UUID groupId,
            String groupCode,
            String species,
            LocalDate firstWeighedOn,
            LocalDate lastWeighedOn,
            BigDecimal firstAvgKg,
            BigDecimal lastAvgKg,
            BigDecimal adgKgDay,
            BigDecimal targetWeightKg,
            Integer daysToTarget,
            LocalDate projectedSaleDate,
            String status) {
    }

    public record PaddockRestDto(
            UUID blockId,
            String blockCode,
            String blockName,
            LocalDate lastExitedOn,
            Integer daysRested,
            Integer restTargetDays,
            String status,
            BigDecimal residualForageKgDmHa,
            boolean occupied) {
    }
}
