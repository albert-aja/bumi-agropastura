package com.bumi.agropastura.livestock;

import com.bumi.agropastura.engine.modules.fauna.FaunaRationV3Module.Stage;
import com.bumi.agropastura.livestock.LivestockMath.MatingFact;
import com.bumi.agropastura.livestock.LivestockService.BreedingTraits;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RationStageReaderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 31);
    private static final UUID GROUP = UUID.randomUUID();
    private static final RationStageReader.Factors FACTORS = new RationStageReader.Factors(1.2, 1.5);

    /** A confirmed pregnancy due in ten days. */
    private static MotherCareReader.Dam dam() {
        UUID id = UUID.randomUUID();
        BreedingTraits traits = new BreedingTraits(283, 21, 305, 60, 90, 60);
        MatingFact mating = new MatingFact(UUID.randomUUID(), id, "D1", "cattle", TODAY.minusDays(273),
                TODAY.plusDays(10), false, 21, "pregnant");
        return new MotherCareReader.Dam(id, "D1", GROUP, mating, null, traits);
    }

    private static Stage on(LocalDate day, LocalDate projectFrom) {
        return RationStageReader.stage(List.of(dam()), GROUP, 10, day, projectFrom, 60, FACTORS);
    }

    @Test
    void aDueDateInsideTheHorizonMovesADamFromLatePregnantToLactating() {
        assertEquals(1, on(TODAY.plusDays(9), TODAY).latePregnant());
        Stage born = on(TODAY.plusDays(10), TODAY);
        assertEquals(0, born.latePregnant());
        assertEquals(1, born.lactating());
    }

    @Test
    void withoutProjectionNoBirthIsAssumed() {
        Stage s = on(TODAY.plusDays(10), null);
        assertEquals(1, s.latePregnant());
        assertEquals(0, s.lactating());
    }
}
