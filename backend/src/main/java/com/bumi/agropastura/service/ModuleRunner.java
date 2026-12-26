package com.bumi.agropastura.service;

import com.bumi.agropastura.entity.CalcJob;

import java.time.LocalDate;
import java.util.UUID;

/** Executes the jobs of one family of subject modules (telemetry.*, flora.*, hydraulics.*, fauna.*). */
public interface ModuleRunner {

    /** Subject type the module runs on, or null when this runner does not know the module. */
    String subjectType(String moduleKey);

    ModuleRunRecorder.Outcome run(String moduleKey, UUID farmId, UUID subjectId, LocalDate date, String idempotencyKey,
                                  UUID requestedBy);

    /** What the job's follow-up needs to know about the state before the run; most modules have no follow-up. */
    default Object beforeJob(CalcJob job) {
        return null;
    }

    /** Runs in the job's transaction once it is done. */
    default void afterJob(CalcJob job, ModuleRunRecorder.Outcome outcome, Object before) {}
}
