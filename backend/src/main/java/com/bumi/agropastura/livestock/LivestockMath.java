package com.bumi.agropastura.livestock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import com.bumi.agropastura.livestock.LivestockDtos.BreedingEventDto;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Pure herd performance formulas. No database. */
public final class LivestockMath {

    /**
     * Fallback gestation in days for species without a seeded species_profile_versions row yet (e.g. buffalo, sheep, pig).
     * Species that lay eggs or are not listed have no due date.
     */
    private static final Map<String, Integer> GESTATION_DAYS = Map.of(
            "cattle", 283, "buffalo", 310, "goat", 150, "sheep", 147, "pig", 114);

    private LivestockMath() {
    }

    public static Integer defaultGestationDays(String species) {
        return GESTATION_DAYS.get(species);
    }

    public static LocalDate expectedDue(String species, LocalDate bredOn) {
        return expectedDueDate(bredOn, GESTATION_DAYS.get(species));
    }

    /** Profile-driven due date: returns null when gestationDays is null (never guesses). */
    public static LocalDate expectedDueDate(LocalDate matingDate, Integer gestationDays) {
        return (matingDate == null || gestationDays == null) ? null : matingDate.plusDays(gestationDays);
    }

    /**
     * Fallback oestrous cycle in days for species without a seeded species_profile_versions row yet.
     */
    private static final Map<String, Integer> HEAT_CYCLE_DAYS = Map.of(
            "cattle", 21, "buffalo", 21, "goat", 21, "sheep", 17, "pig", 21);

    /** Heat events older than this many days are dropped from the calendar. */
    static final int HEAT_GRACE_DAYS = 7;
    /** Overdue births stay on the calendar this many days past the due date. */
    static final int DUE_GRACE_DAYS = 60;

    /**
     * A recorded mating with what is known about the dam.
     * delivered: offspring of this dam born on or after the mating.
     * oestrousCycleDays: resolved from active species_profile_versions (null = no heat check emitted).
     * checkResult: result of the latest pregnancy check of this mating (null = not checked).
     */
    public record MatingFact(UUID matingId, UUID damId, String damTag, String species, LocalDate bredOn,
                             LocalDate expectedDueOn, boolean delivered, Integer oestrousCycleDays,
                             String checkResult) {
        public MatingFact(UUID matingId, UUID damId, String damTag, String species, LocalDate bredOn,
                          LocalDate expectedDueOn, boolean delivered, Integer oestrousCycleDays) {
            this(matingId, damId, damTag, species, bredOn, expectedDueOn, delivered, oestrousCycleDays, null);
        }

        public MatingFact(UUID matingId, UUID damId, String damTag, String species, LocalDate bredOn,
                          LocalDate expectedDueOn, boolean delivered) {
            this(matingId, damId, damTag, species, bredOn, expectedDueOn, delivered, HEAT_CYCLE_DAYS.get(species));
        }
    }

    public static Integer defaultHeatCycleDays(String species) {
        return HEAT_CYCLE_DAYS.get(species);
    }

    public static LocalDate heatCheck(String species, LocalDate bredOn) {
        return heatCheckDate(bredOn, HEAT_CYCLE_DAYS.get(species));
    }

    /** Profile-driven heat-check date: returns null when oestrousCycleDays is null (no event emitted). */
    public static LocalDate heatCheckDate(LocalDate matingDate, Integer oestrousCycleDays) {
        return (matingDate == null || oestrousCycleDays == null) ? null : matingDate.plusDays(oestrousCycleDays);
    }

    /**
     * Birth and heat calendar from recorded matings. Only each dam's latest mating counts (a new mating replaces the
     * old plan) and only while no offspring of that dam has been recorded since. Matings must come newest first.
     * Result is sorted by date, then dam tag. Births that were counted but not registered cannot close a mating.
     * A pregnancy check removes what it has answered: "pregnant" the heat check, "not_pregnant" the due date.
     */
    public static List<BreedingEventDto> breedingCalendar(List<MatingFact> matingsNewestFirst, LocalDate asOf) {
        return breedingCalendar(matingsNewestFirst, asOf, HEAT_GRACE_DAYS, DUE_GRACE_DAYS);
    }

    public static List<BreedingEventDto> breedingCalendar(List<MatingFact> matingsNewestFirst, LocalDate asOf,
                                                          int heatGraceDays, int dueGraceDays) {
        Set<UUID> seen = new HashSet<>();
        List<BreedingEventDto> events = new ArrayList<>();
        for (MatingFact m : matingsNewestFirst) {
            if (!seen.add(m.damId()) || m.delivered()) {
                continue;
            }
            LocalDate heat = heatCheckDate(m.bredOn(), m.oestrousCycleDays());
            if (heat != null && !"pregnant".equals(m.checkResult()) && !heat.isBefore(asOf.minusDays(heatGraceDays))) {
                events.add(new BreedingEventDto(m.matingId(), m.damId(), m.damTag(), m.species(), "heat_check", heat));
            }
            LocalDate due = m.expectedDueOn();
            if (due != null && !"not_pregnant".equals(m.checkResult()) && !due.isBefore(asOf.minusDays(dueGraceDays))) {
                events.add(new BreedingEventDto(m.matingId(), m.damId(), m.damTag(), m.species(), "due", due));
            }
        }
        events.sort(Comparator.comparing(BreedingEventDto::date).thenComparing(BreedingEventDto::damTag));
        return events;
    }

    /** Average daily gain in kg per head per day, or null when the two dates are not in order. */
    public static BigDecimal averageDailyGain(BigDecimal firstAvgKg, LocalDate firstOn,
                                              BigDecimal lastAvgKg, LocalDate lastOn) {
        long days = ChronoUnit.DAYS.between(firstOn, lastOn);
        if (days <= 0) {
            return null;
        }
        return lastAvgKg.subtract(firstAvgKg).divide(BigDecimal.valueOf(days), 4, RoundingMode.HALF_UP);
    }

    /** Feed conversion ratio (kg feed per kg gained), or null without feed or without gain. */
    public static BigDecimal feedConversion(BigDecimal feedKg, BigDecimal gainKg) {
        if (feedKg.signum() <= 0 || gainKg.signum() <= 0) {
            return null;
        }
        return feedKg.divide(gainKg, 3, RoundingMode.HALF_UP);
    }

    /** Whole age months between birth and target date. */
    public static Integer ageMonths(LocalDate birthDate, LocalDate targetDate) {
        if (birthDate == null || targetDate.isBefore(birthDate)) {
            return null;
        }
        long months = ChronoUnit.MONTHS.between(birthDate, targetDate);
        return (int) (birthDate.plusMonths(months + 1).isAfter(targetDate) ? months : months + 1);
    }

    /** Adds configured/observed daily gain over the remaining days. */
    public static BigDecimal projectedWeight(BigDecimal currentKg, BigDecimal adgKgDay, LocalDate weighedOn, LocalDate target) {
        if (currentKg == null || weighedOn == null || target.isBefore(weighedOn)) {
            return null;
        }
        long days = ChronoUnit.DAYS.between(weighedOn, target);
        return currentKg.add(adgKgDay.multiply(BigDecimal.valueOf(days))).setScale(3, RoundingMode.HALF_UP);
    }
}
