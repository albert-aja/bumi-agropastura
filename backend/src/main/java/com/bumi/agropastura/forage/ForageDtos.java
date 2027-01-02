package com.bumi.agropastura.forage;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class ForageDtos {

    private ForageDtos() {}

    /** Stored by name in {@code forage_measurements.method}. */
    public enum ForageMethod { cut_and_weigh, plate_meter, visual }

    /** {@code correctsId} names the wrong measurement of the same paddock that this one replaces. */
    public record MeasurementRequest(@NotNull UUID blockId, @NotNull LocalDate measuredOn,
                                     @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal forageKgDmHa,
                                     @NotNull ForageMethod method, UUID correctsId, @Size(max = 500) String note) {}

    public record MeasurementDto(UUID id, UUID blockId, String blockCode, LocalDate measuredOn,
                                 BigDecimal forageKgDmHa, ForageMethod method, UUID correctsId, String note) {
        public MeasurementDto(UUID id, UUID blockId, LocalDate measuredOn, BigDecimal forageKgDmHa,
                              ForageMethod method, UUID correctsId, String note) {
            this(id, blockId, null, measuredOn, forageKgDmHa, method, correctsId, note);
        }
    }

    /** {@code sourceNote} says where the figure comes from; the app never proposes one. */
    public record NeedRequest(@NotNull UUID groupId, @NotNull LocalDate effectiveFrom,
                              @NotNull @Positive @Digits(integer = 5, fraction = 3) BigDecimal kgDmHeadDay,
                              @NotBlank @Size(max = 500) String sourceNote) {}

    public record NeedDto(UUID id, UUID groupId, LocalDate effectiveFrom, BigDecimal kgDmHeadDay, String sourceNote) {}

    /** {@code null} clears the minimum, which makes the days left unknown again. */
    public record MinResidualRequest(@PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal minResidualKgDmHa) {}

    public record MinResidualDto(UUID blockId, BigDecimal minResidualKgDmHa) {}

    /**
     * {@code usableKgDm} is the grass on the day it was measured; {@code daysLeft} already leaves out the days since.
     * An unknown figure is {@code null} and {@code missing} names the first input that is not there.
     */
    public record ForageBudgetDto(UUID blockId, String blockCode, LocalDate measuredOn, Integer measurementAgeDays,
                                  BigDecimal usableKgDm, BigDecimal dailyNeedKgDm, BigDecimal daysLeft,
                                  String missing, BigDecimal minResidualKgDmHa) {
        public ForageBudgetDto(UUID blockId, String blockCode, LocalDate measuredOn, Integer measurementAgeDays,
                               BigDecimal usableKgDm, BigDecimal dailyNeedKgDm, BigDecimal daysLeft,
                               String missing) {
            this(blockId, blockCode, measuredOn, measurementAgeDays, usableKgDm, dailyNeedKgDm, daysLeft, missing, null);
        }
    }
}
