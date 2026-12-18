package com.bumi.agropastura.platform.jobs;

import java.time.LocalDate;
import java.util.UUID;

/** A request to (re)calculate one module for one subject and period. */
public record JobRequest(UUID farmId, String moduleKey, String subjectType, UUID subjectId, LocalDate periodDate,
                         LocalDate originDate, String reason) {}
