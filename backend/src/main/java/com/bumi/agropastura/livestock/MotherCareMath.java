package com.bumi.agropastura.livestock;

import com.bumi.agropastura.livestock.LivestockMath.MatingFact;
import com.bumi.agropastura.livestock.LivestockService.BreedingTraits;

import java.time.LocalDate;

/** Pure mother-care state of one dam. A missing input makes the one value that needs it null or false. */
public final class MotherCareMath {

    private MotherCareMath() {
    }

    public record MotherState(boolean pregnant, boolean lactating, boolean dry, LocalDate dueOn,
                              LocalDate dryOffOn, LocalDate weanOn, LocalDate nextBreedingOn) {
    }

    /**
     * @param latestMating      the dam's latest mating, or null
     * @param latestCheckResult result of the latest pregnancy check of that mating, or null
     * @param lastBirthOn       the dam's latest recorded birth, or null
     */
    public static MotherState state(MatingFact latestMating, String latestCheckResult, LocalDate lastBirthOn,
                                    BreedingTraits traits, LocalDate asOf) {
        boolean pregnant = latestMating != null && "pregnant".equals(latestCheckResult) && !latestMating.delivered()
                && (lastBirthOn == null || lastBirthOn.isBefore(latestMating.bredOn()));
        LocalDate dueOn = pregnant ? latestMating.expectedDueOn() : null;
        LocalDate dryOffOn = dueOn == null || traits.dryOffDaysBeforeDue() == null
                ? null : dueOn.minusDays(traits.dryOffDaysBeforeDue());
        boolean dry = dryOffOn != null && !asOf.isBefore(dryOffOn);
        boolean lactating = !dry && lastBirthOn != null && traits.lactationDays() != null
                && asOf.isBefore(lastBirthOn.plusDays(traits.lactationDays()));
        LocalDate weanOn = lastBirthOn == null || traits.weaningAgeDays() == null
                ? null : lastBirthOn.plusDays(traits.weaningAgeDays());
        LocalDate nextBreedingOn = pregnant || lastBirthOn == null || traits.rebreedAfterDays() == null
                ? null : lastBirthOn.plusDays(traits.rebreedAfterDays());
        return new MotherState(pregnant, lactating, dry, dueOn, dryOffOn, weanOn, nextBreedingOn);
    }
}
