package com.bumi.agropastura.cycles;

import java.util.UUID;

/** Reads the facts of one kind of cycle. */
public interface CycleFactsSource {

    CycleType type();

    /** Throws {@code ConflictException} when the cycle has no result yet. */
    CycleFacts load(UUID farmId, UUID subjectId);
}
