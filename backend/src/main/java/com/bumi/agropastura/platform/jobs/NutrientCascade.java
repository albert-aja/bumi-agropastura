package com.bumi.agropastura.platform.jobs;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.entity.CalculationResult;
import com.bumi.agropastura.mapper.CalculationResultMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.bumi.agropastura.service.ModuleRunRecorder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The next-day step of flora.npk, whose closing pools are the next day's opening. Planned by CascadePlanner like
 * water_balance, but up to yesterday (a day may never have been calculated yet). Runs inside the job's transaction.
 */
@Component
public class NutrientCascade {

    private static final List<String> CARRIED = List.of("nCloseKgHa", "pCloseKgHa", "kCloseKgHa", "nOrgCloseKgHa");

    private final CalculationResultMapper results;
    private final FarmMapper farms;
    private final JobQueue queue;
    private final ModuleRegistry registry;
    private final CascadeService cascade;
    private final Clock clock;
    private final int maxCascadeDays;

    public NutrientCascade(CalculationResultMapper results, FarmMapper farms, JobQueue queue, ModuleRegistry registry,
                    CascadeService cascade, Clock clock,
                    @Value("${bumi.jobs.max-cascade-days:60}") int maxCascadeDays) {
        this.results = results;
        this.farms = farms;
        this.queue = queue;
        this.registry = registry;
        this.cascade = cascade;
        this.clock = clock;
        this.maxCascadeDays = maxCascadeDays;
    }

    /** What the day hands to the next one, from its accepted result; empty when there is none. Call before the run. */
    public List<Double> carried(CalcJob job) {
        CalculationResult row = results.selectOne(new LambdaQueryWrapper<CalculationResult>()
                .eq(CalculationResult::getModuleKey, job.getModuleKey())
                .eq(CalculationResult::getSubjectId, job.getSubjectId())
                .eq(CalculationResult::getPeriodStart, job.getPeriodDate().atStartOfDay(zone(job.getFarmId()))
                        .toInstant().atOffset(ZoneOffset.UTC))
                .eq(CalculationResult::getIsLatestAccepted, true));
        if (row == null) return List.of();
        Map<String, Object> out = row.getOutputs();
        return CARRIED.stream().map(k -> out.get(k) instanceof Number n ? n.doubleValue() : null).toList();
    }

    public void afterRun(CalcJob job, ModuleRunRecorder.Outcome o, Object before) {
        boolean accepted = "completed".equals(o.status());
        boolean changed = accepted && !o.replayed() && !Objects.equals(before, carried(job));
        LocalDate yesterday = LocalDate.now(clock.withZone(zone(job.getFarmId()))).minusDays(1);
        CascadePlanner.CascadeDecision decision = CascadePlanner.plan(new CascadePlanner.ResultChange(
                job.getModuleKey(), job.getSubjectType(), job.getSubjectId(), job.getFarmId(), job.getPeriodDate(),
                job.getOriginDate(), accepted, changed, yesterday, job.getReason()), registry, maxCascadeDays);
        decision.jobs().forEach(queue::enqueue);
        if (decision.capExceeded()) {
            cascade.reportWindowExceeded(job.getSubjectId(), job.getModuleKey(), job.getOriginDate(),
                    decision.staleFrom(), maxCascadeDays);
        }
    }

    private ZoneId zone(UUID farmId) {
        return ZoneId.of(farms.selectById(farmId).getTimezone());
    }
}
