package com.bumi.agropastura.service;

import com.bumi.agropastura.entity.CalcJob;

import java.time.LocalDate;
import java.util.UUID;

/** Executes the jobs of one family of subject modules (telemetry.*, flora.*, hydraulics.*, fauna.*). */
public interface ModuleRunner {

    /** Subject type the module runs on, or null when this runner does not know the module. */
    String subjectType(String moduleKey);

    /** True when this runner handles the given module and subject type pair. */
    default boolean supports(String moduleKey, String subjectType) {
        String st = subjectType(moduleKey);
        return st != null && st.equals(subjectType);
    }

    ModuleRunRecorder.Outcome run(String moduleKey, UUID farmId, UUID subjectId, LocalDate date, String idempotencyKey,
                                  UUID requestedBy);

    /** Runs a module for an explicit subject type (multi-subject runners override this). */
    default ModuleRunRecorder.Outcome run(String moduleKey, UUID farmId, String subjectType, UUID subjectId,
                                          LocalDate date, String idempotencyKey, UUID requestedBy) {
        return run(moduleKey, farmId, subjectId, date, idempotencyKey, requestedBy);
    }

    /** What the job's follow-up needs to know about the state before the run; most modules have no follow-up. */
    default Object beforeJob(CalcJob job) {
        return null;
    }

    /** Runs in the job's transaction once it is done. */
    default void afterJob(CalcJob job, ModuleRunRecorder.Outcome outcome, Object before) {}
}
