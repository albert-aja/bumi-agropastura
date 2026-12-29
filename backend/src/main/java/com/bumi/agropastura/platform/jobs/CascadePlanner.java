package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.platform.ModuleDescriptor;
import com.bumi.agropastura.platform.ModuleRegistry;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pure: decides which follow-up jobs one finished job causes.
 * <ul>
 *   <li>accepted and changed: a {@code dependency} job per dependent module (same subject, same date), plus the
 *       next-day {@code cascade} job;</li>
 *   <li>not accepted, but the job itself is part of a chain ({@code cascade} / {@code late_data}): only the next-day
 *       job. Later days open from the last accepted day, which changed upstream, so the chain must go on;</li>
 *   <li>otherwise (unchanged, or incomplete/failed from nightly, manual or dependency): nothing.</li>
 * </ul>
 * The next-day job exists only while {@code periodDate < latestCalculatedDate}, and only while
 * {@code periodDate + 1 - originDate <= maxCascadeDays}; past the cap there is no job, {@code capExceeded} is set
 * and {@code staleFrom} is the first day left stale.
 */
public final class CascadePlanner {

    static final Set<String> CHAIN_REASONS = Set.of("cascade", "late_data");

    private CascadePlanner() {}

    public record ResultChange(String moduleKey, String subjectType, UUID subjectId, UUID farmId, LocalDate periodDate,
                               LocalDate originDate, boolean accepted, boolean changed, LocalDate latestCalculatedDate,
                               String reason) {}

    public record CascadeDecision(List<JobRequest> jobs, boolean capExceeded, LocalDate staleFrom) {
        static final CascadeDecision NONE = new CascadeDecision(List.of(), false, null);
    }

    public static CascadeDecision plan(ResultChange c, ModuleRegistry registry, int maxCascadeDays) {
        return plan(c, registry, maxCascadeDays, 1, List.of());
    }

    /**
     * Plans follow-up jobs including cross-subject {@code flora.yield} batch jobs when an accepted, changed
     * {@code water_balance@2} zone run completes. {@code water_balance@1} never enqueues {@code flora.yield}.
     */
    public static CascadeDecision plan(ResultChange c, ModuleRegistry registry, int maxCascadeDays,
                                       int moduleVersion, List<UUID> activeBatchIds) {
        boolean propagates = c.accepted() && c.changed();
        boolean chainContinues = !c.accepted() && CHAIN_REASONS.contains(c.reason());
        if (!propagates && !chainContinues) return CascadeDecision.NONE;

        List<JobRequest> jobs = new ArrayList<>();
        if (propagates) {
            boolean allowFloraYield = "water_balance".equals(c.moduleKey())
                    && "zone".equals(c.subjectType())
                    && moduleVersion >= 2
                    && activeBatchIds != null
                    && !activeBatchIds.isEmpty();
            for (ModuleDescriptor dep : registry.dependentsOf(c.moduleKey())) {
                if (dep.subjectType().equals(c.subjectType())) {
                    JobRequest j = new JobRequest(c.farmId(), dep.key(), c.subjectType(), c.subjectId(), c.periodDate(),
                            c.originDate(), "dependency");
                    if (!jobs.contains(j)) jobs.add(j); // one job per module, even if several versions depend on it
                } else if (allowFloraYield && "flora.yield".equals(dep.key()) && "batch".equals(dep.subjectType())) {
                    for (UUID batchId : activeBatchIds) {
                        JobRequest j = new JobRequest(c.farmId(), dep.key(), dep.subjectType(), batchId, c.periodDate(),
                                c.originDate(), "dependency");
                        if (!jobs.contains(j)) jobs.add(j);
                    }
                }
            }
        }

        boolean capExceeded = false;
        LocalDate staleFrom = null;
        if (c.latestCalculatedDate() != null && c.periodDate().isBefore(c.latestCalculatedDate())) {
            LocalDate next = c.periodDate().plusDays(1);
            if (ChronoUnit.DAYS.between(c.originDate(), next) > maxCascadeDays) {
                capExceeded = true;
                staleFrom = next;
            } else {
                jobs.add(new JobRequest(c.farmId(), c.moduleKey(), c.subjectType(), c.subjectId(), next,
                        c.originDate(), "cascade"));
            }
        }
        return new CascadeDecision(List.copyOf(jobs), capExceeded, staleFrom);
    }
}
