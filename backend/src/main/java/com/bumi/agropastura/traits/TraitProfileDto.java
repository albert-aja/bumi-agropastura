package com.bumi.agropastura.traits;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The traits of one biological profile, in the same shape for every engine. A null trait is one the engine does not
 * declare for this profile; {@code missingTraits} names them. {@code versionId} is null when no version is in force.
 */
public record TraitProfileDto(
        String engine,
        UUID profileId,
        UUID versionId,
        String code,
        String name,
        String source,
        Integer version,
        String category,
        String purpose,
        String trackingMode,
        String trackingUnit,
        String capacityBasis,
        Boolean usesFeed,
        String feedMode,
        String harvestMode,
        List<String> outputTypes,
        List<CalcModule> enabledCalcModules,
        List<String> missingTraits,
        LocalDate asOf
) {
    /** An unversioned module key and the version in force on {@code asOf}; null when no configuration is. */
    public record CalcModule(String key, Integer moduleVersion) {}
}
