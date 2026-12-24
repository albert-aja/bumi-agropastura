package com.bumi.agropastura.service;

import java.time.LocalDate;
import java.util.UUID;

/** Executes the jobs of one family of subject modules (telemetry.*, flora.salinity, hydraulics.*). */
public interface ModuleRunner {

    /** Subject type the module runs on, or null when this runner does not know the module. */
    String subjectType(String moduleKey);

    ModuleRunRecorder.Outcome run(String moduleKey, UUID farmId, UUID subjectId, LocalDate date, String idempotencyKey,
                                  UUID requestedBy);
}
