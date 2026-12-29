package com.bumi.agropastura.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Action;
import com.bumi.agropastura.engine.alert.AlertLifecycle.LiveAlert;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Transition;
import com.bumi.agropastura.engine.alert.AlertLifecycle.Update;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Runs one subject module for one farm-local day: config version of the date -> resolved inputs -> pure module -> one
 * calculation_runs row + one calculation_results row (the DB trigger keeps is_latest_accepted) -> alert actions.
 * Append-only and idempotent. A run only ever plans over live alerts that its own module raised for its own subject,
 * and only for codes it actually evaluated.
 */
@Component
public class ModuleRunRecorder {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    public record Outcome(UUID runId, String status, boolean replayed, UUID resultId) {}

    /** @param allowFuture the day may lie ahead (planned irrigation); measured modules need a started day */
    public record Request(String moduleKey, UUID farmId, String subjectType, UUID subjectId, LocalDate date,
                          String idempotencyKey, UUID requestedBy, boolean allowFuture, Integer moduleVersion) {
        /** The module version is the one of the config in force on the date. */
        public Request(String moduleKey, UUID farmId, String subjectType, UUID subjectId, LocalDate date,
                       String idempotencyKey, UUID requestedBy, boolean allowFuture) {
            this(moduleKey, farmId, subjectType, subjectId, date, idempotencyKey, requestedBy, allowFuture, null);
        }
    }

    /** The day being calculated; the resolver adds provenance (stored in outputs) and input references. */
    public record Day(Farm farm, ZoneId tz, LocalDate date, Instant start, Instant end, Instant evalAt,
                      CalcConfigVersion config, Map<String, Object> provenance, List<RunInputRef> refs) {
        public boolean closed() {
            return !evalAt.isBefore(end);
        }

        public void ref(String type, UUID id, Map<String, Object> detail) {
            RunInputRef r = new RunInputRef();
            r.setRefType(type);
            r.setRefId(id);
            r.setDetail(detail);
            refs.add(r);
        }
    }

    /**
     * Where a run's alerts live.
     *
     * @param zoneId          the zone; null for a farm-level alert, or, with {@code raise} false, for no alert at all
     * @param closedDayOnly   only a run of a finished day may auto-resolve (a partial day proves nothing cleared)
     * @param perDay          one alert per code and day (plans): days do not touch each other's alerts
     * @param blocked         codes this run may neither raise nor touch (another module's newer alert describes them)
     */
    public record AlertScope(UUID zoneId, boolean raise, boolean closedDayOnly, boolean perDay,
                             Set<String> blocked, UnaryOperator<AlertDraft> decorate, Function<String, String> dedupKey) {
        static AlertScope zone(UUID zoneId, boolean closedDayOnly) {
            return new AlertScope(zoneId, true, closedDayOnly, false, Set.of(), d -> d, code -> zoneId + ":" + code);
        }
    }

    /** @param after runs in the same transaction once the result and its alerts are stored; may be null */
    public record Prepared(TelemetryModule module, AlertScope alerts, Consumer<Stored> after) {}

    public record Stored(UUID runId, TelemetryResult result) {}

    private final FarmMapper farms;
    private final ConfigResolver configResolver;
    private final ModuleRegistry registry;
    private final CalculationRunMapper runs;
    private final CalculationResultMapper results;
    private final RunInputRefMapper refs;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier alertApplier;
    private final LockMapper locks;
    private final CalculationEngine engine;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;

    public ModuleRunRecorder(FarmMapper farms, ConfigResolver configResolver, ModuleRegistry registry,
                             CalculationRunMapper runs, CalculationResultMapper results, RunInputRefMapper refs,
                             AnomalyAlertMapper alerts, AlertPlanApplier alertApplier, LockMapper locks,
                             CalculationEngine engine, JdbcTemplate jdbc, ObjectMapper json, Clock clock,
                             PlatformTransactionManager txm) {
        this.farms = farms;
        this.configResolver = configResolver;
        this.registry = registry;
        this.runs = runs;
        this.results = results;
        this.refs = refs;
        this.alerts = alerts;
        this.alertApplier = alertApplier;
        this.locks = locks;
        this.engine = engine;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.tx = new TransactionTemplate(txm);
    }

    /**
     * Idempotent: the same (farm, key) returns the original run and creates nothing new. A resolver returning null
     * means the module does not apply to this subject and day: no run is recorded (outcome {@code skipped}).
     */
    public Outcome run(Request q, Function<Day, Prepared> resolver) {
        return run(q, resolver, false);
    }

    /**
     * @param skipUnchanged store nothing when an open day's result and alerts are what is already stored (outcome
     *                      {@code unchanged}). Nothing stored is ever removed: this only avoids writing it again.
     */
    public Outcome run(Request q, Function<Day, Prepared> resolver, boolean skipUnchanged) {
        try {
            return tx.execute(s -> doRun(q, resolver, skipUnchanged));
        } catch (DuplicateKeyException race) {
            CalculationRun existing = findByKey(q.farmId(), q.idempotencyKey());
            if (existing == null) throw race;
            return replay(existing);
        }
    }

    private Outcome doRun(Request q, Function<Day, Prepared> resolver, boolean skipUnchanged) {
        Farm farm = farms.selectById(q.farmId());
        if (farm == null) throw new IllegalStateException("farm " + q.farmId() + " not found");

        // zone subjects share the water_balance lock key, so no module reads a half-written water day
        locks.lock(q.subjectId().toString());

        CalculationRun existing = findByKey(q.farmId(), q.idempotencyKey());
        if (existing != null) {
            if (!q.moduleKey().equals(existing.getModule()) || !q.subjectId().equals(existing.getSubjectId())
                    || !q.date().equals(existing.getCalcDate())) {
                throw new IllegalArgumentException("idempotency key already used for a different module/subject/date");
            }
            return replay(existing);
        }

        CalcConfigVersion cfg = q.moduleVersion() == null
                ? configResolver.resolve(q.moduleKey(), q.date(), farm.getOrganizationId())
                : configResolver.resolveVersion(q.moduleKey(), q.moduleVersion(), q.date(), farm.getOrganizationId());
        if (registry.find(q.moduleKey(), cfg.getModuleVersion()).isEmpty()) {
            throw new UnregisteredModuleVersionException(q.moduleKey(), cfg.getModuleVersion());
        }

        ZoneId tz = ZoneId.of(farm.getTimezone());
        Instant start = q.date().atStartOfDay(tz).toInstant();
        Instant end = q.date().plusDays(1).atStartOfDay(tz).toInstant();
        Instant now = clock.instant();
        if (!q.allowFuture() && !start.isBefore(now))
            throw new IllegalArgumentException(q.moduleKey() + ": " + q.date() + " has not started yet");
        Day day = new Day(farm, tz, q.date(), start, end, now.isBefore(end) ? now : end, cfg, new LinkedHashMap<>(),
                new ArrayList<>());

        Prepared p = resolver.apply(day);
        if (p == null) return new Outcome(null, "skipped", false, null);
        CalculationContext ctx = engine.run(p.module(), p.module().newContext());
        TelemetryResult res = p.module().resultOf(ctx);

        Map<String, Object> outputs = new LinkedHashMap<>(res.outputs());
        outputs.put("provenance", day.provenance());
        Map<String, Object> flags = new LinkedHashMap<>(res.flags());
        flags.put("evaluatedCodes", List.copyOf(res.evaluatedCodes()));
        flags.put("periodClosed", day.closed());

        if (skipUnchanged && !day.closed() && !p.alerts().perDay() && p.after() == null
                && sameAsStored(q, cfg, start, res.acceptance(), outputs, flags, res.completeness())) {
            List<Action> actions = planAlerts(q, day, p.alerts(), ctx.alerts(), res);
            if (onlyRefreshes(actions, q.date())) {
                refreshAlerts(actions);
                return new Outcome(null, "unchanged", false, null);
            }
        }

        CalculationRun run = new CalculationRun();
        run.setFarmId(q.farmId());
        run.setZoneId("zone".equals(q.subjectType()) ? q.subjectId() : null);
        run.setSubjectType(q.subjectType());
        run.setSubjectId(q.subjectId());
        run.setCalcDate(q.date());
        run.setModule(q.moduleKey());
        run.setModuleVersion(cfg.getModuleVersion());
        run.setCalcConfigVersionId(cfg.getId());
        run.setIdempotencyKey(q.idempotencyKey());
        run.setSupersedesRunId(chainHead(q));
        run.setRequestedBy(q.requestedBy());
        run.setStatus(res.accepted() ? "completed" : "incomplete");
        runs.insert(run);

        day.ref("calc_config_version", cfg.getId(),
                Map.of("version", cfg.getVersion(), "moduleVersion", cfg.getModuleVersion()));
        for (RunInputRef ref : day.refs()) {
            ref.setRunId(run.getId());
            refs.insert(ref);
        }

        CalculationResult row = new CalculationResult();
        row.setRunId(run.getId());
        row.setFarmId(q.farmId());
        row.setModuleKey(q.moduleKey());
        row.setSubjectType(q.subjectType());
        row.setSubjectId(q.subjectId());
        row.setPeriodStart(start.atOffset(ZoneOffset.UTC));
        row.setPeriodEnd(end.atOffset(ZoneOffset.UTC));
        row.setAcceptanceStatus(res.acceptance());
        row.setOutputs(outputs);
        row.setFlags(flags);
        row.setCompleteness(res.completeness());
        row.setCalculationTraceJson(ctx.traceV2().stream().map(t -> json.convertValue(t, MAP)).toList());
        results.insert(row); // DB trigger decides is_latest_accepted

        if (p.alerts().perDay()) applyPerDay(q, day, p.alerts(), run.getId(), ctx.alerts(), res);
        else applyAlerts(q, day, p.alerts(), run.getId(), ctx.alerts(), res);
        if (p.after() != null) p.after().accept(new Stored(run.getId(), res));
        return new Outcome(run.getId(), run.getStatus(), false, row.getId());
    }

    // ------------------------------------------------------------------ alerts

    /**
     * Date rules (a run for day D):
     * <ul>
     *   <li>a live alert last seen on a day after D belongs to a newer day: D's run neither updates, resolves,
     *       re-opens nor duplicates it;</li>
     *   <li>when a newer, fully closed day already has the latest accepted result that evaluated a code, D's run
     *       does not raise or touch that code at all (the newer day decides the current state);</li>
     *   <li>auto-resolve needs an accepted run and, where the scope says so, a closed day.</li>
     * </ul>
     */
    private void applyAlerts(Request q, Day day, AlertScope scope, UUID runId, List<AlertDraft> fired,
                             TelemetryResult res) {
        alertApplier.apply(q.farmId(), scope.zoneId(), q.date(), runId, planAlerts(q, day, scope, fired, res),
                scope.dedupKey());
    }

    private List<Action> planAlerts(Request q, Day day, AlertScope scope, List<AlertDraft> fired, TelemetryResult res) {
        Set<String> decidedByNewerDay = newerClosedEvaluatedCodes(q, day.start());
        boolean mayResolve = res.accepted() && (day.closed() || !scope.closedDayOnly());
        Set<String> blocked = new HashSet<>(decidedByNewerDay);
        blocked.addAll(scope.blocked());
        List<LiveAlert> here = new ArrayList<>();
        List<Action> actions = new ArrayList<>();
        for (AnomalyAlert a : ownLiveAlerts(q)) {
            if (a.getLastSeenDate().isAfter(q.date()) || decidedByNewerDay.contains(a.getCode())
                    || scope.blocked().contains(a.getCode())) {
                blocked.add(a.getCode());      // a newer day owns it: leave it exactly as it is
                continue;
            }
            if (scope.raise() && Objects.equals(scope.zoneId(), a.getZoneId())) {
                // only codes this run decided may be updated or auto-resolved
                if (res.evaluatedCodes().contains(a.getCode())) here.add(live(a));
            } else if (res.accepted()) {
                // a device moved away (or was detached): its alert on the old zone no longer describes that zone
                actions.add(new Transition(a.getId(), a.getStatus(), AlertLifecycle.RESOLVED, "system",
                        "device no longer attached to this zone"));
            }
        }
        if (scope.raise()) {
            List<AlertDraft> drafts = fired.stream().filter(d -> !blocked.contains(d.code())).map(scope.decorate()).toList();
            actions.addAll(0, AlertLifecycle.plan(here, drafts, mayResolve));
        }
        return actions;
    }

    // ------------------------------------------------------------------ unchanged intraday results

    /** Values that move with the clock alone. Everything else in the result counts as a change. */
    private static final List<String> CLOCK_OUTPUTS = List.of("evaluatedAt", "minutesSinceLastSeen", "lastReceivedAt");
    private static final List<String> CLOCK_PROVENANCE = List.of("closedHoursUntil", "batteryWindow", "featureIds");

    private boolean sameAsStored(Request q, CalcConfigVersion cfg, Instant periodStart, String acceptanceStatus,
                                 Map<String, Object> outputs, Map<String, Object> flags,
                                 Map<String, Object> completeness) {
        List<Map<String, Object>> stored = jdbc.queryForList("""
                select r.acceptance_status, r.outputs::text as outputs, r.flags::text as flags,
                       r.completeness::text as completeness
                from calculation_results r join calculation_runs c on c.id = r.run_id
                where r.module_key = ? and r.subject_type = ? and r.subject_id = ? and r.period_start = ?
                  and r.farm_id = ? and c.calc_config_version_id = ? and c.module_version = ?
                order by c.created_at desc, r.created_at desc, r.id desc
                limit 1""",
                q.moduleKey(), q.subjectType(), q.subjectId(), Timestamp.from(periodStart),
                q.farmId(), cfg.getId(), cfg.getModuleVersion());
        if (stored.size() != 1) return false;
        Map<String, Object> latest = stored.get(0);
        return sameSemanticResult(
                (String) latest.get("acceptance_status"),
                (String) latest.get("outputs"),
                (String) latest.get("flags"),
                (String) latest.get("completeness"),
                acceptanceStatus, outputs, flags, completeness);
    }

    /**
     * Compares a candidate run against the latest stored run for the same config &amp; module version.
     * Matches both {@code accepted} and repeated {@code incomplete} runs while ignoring clock-only output fields.
     */
    public boolean sameSemanticResult(String storedStatus, String storedOutputs, String storedFlags,
                                      String storedCompleteness, String acceptanceStatus,
                                      Map<String, Object> outputs, Map<String, Object> flags,
                                      Map<String, Object> completeness) {
        if (!Objects.equals(storedStatus, acceptanceStatus)) return false;
        try {
            return comparable(json.writeValueAsString(outputs)).equals(comparable(storedOutputs))
                    && json.readTree(json.writeValueAsString(flags))
                            .equals(json.readTree(storedFlags))
                    && json.readTree(json.writeValueAsString(completeness))
                            .equals(json.readTree(storedCompleteness));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("result is not serializable", e);
        }
    }

    private JsonNode comparable(String outputs) throws JsonProcessingException {
        ObjectNode o = (ObjectNode) json.readTree(outputs);
        CLOCK_OUTPUTS.forEach(o::remove);
        if (o.get("provenance") instanceof ObjectNode provenance) CLOCK_PROVENANCE.forEach(provenance::remove);
        // the runway counts down with the clock: only a change of a whole day is news
        if (o.hasNonNull("batteryRunwayDays"))
            o.put("batteryRunwayDays", Math.floor(o.get("batteryRunwayDays").asDouble()));
        return o;
    }

    /** True when the plan opens, resolves, re-opens or re-grades nothing: it only restates alerts already seen today. */
    private boolean onlyRefreshes(List<Action> actions, LocalDate date) {
        return actions.stream().allMatch(a -> {
            if (!(a instanceof Update u)) return false;
            AnomalyAlert current = alerts.selectById(u.alertId());
            return current.getSeverity().equals(u.severity()) && current.getLastSeenDate().equals(date);
        });
    }

    /** Keeps a live alert's wording current ("no telemetry for N min") without recording another occurrence. */
    private void refreshAlerts(List<Action> actions) {
        for (Action a : actions) {
            Update u = (Update) a;
            AnomalyAlert current = alerts.selectById(u.alertId());
            current.setMessage(u.message());
            current.setDetails(u.details());
            alerts.updateById(current);
        }
    }

    /** Each day has its own alerts. An accepted run also closes those of days that are over: nothing is left to plan. */
    private void applyPerDay(Request q, Day day, AlertScope scope, UUID runId, List<AlertDraft> fired,
                             TelemetryResult res) {
        LocalDate today = LocalDate.now(clock.withZone(day.tz()));
        List<LiveAlert> here = new ArrayList<>();
        List<Action> passed = new ArrayList<>();
        for (AnomalyAlert a : ownLiveAlerts(q)) {
            LocalDate seen = a.getLastSeenDate();
            if (seen.equals(q.date())) {
                if (res.evaluatedCodes().contains(a.getCode())) here.add(live(a));
            } else if (res.accepted() && seen.isBefore(q.date()) && seen.isBefore(today)) {
                passed.add(new Transition(a.getId(), a.getStatus(), AlertLifecycle.RESOLVED, "system",
                        "the planned day has passed"));
            }
        }
        List<Action> actions = new ArrayList<>(AlertLifecycle.plan(here, fired.stream().map(scope.decorate()).toList(),
                res.accepted()));
        actions.addAll(passed);
        alertApplier.apply(q.farmId(), scope.zoneId(), q.date(), runId, actions, scope.dedupKey());
    }

    private static LiveAlert live(AnomalyAlert a) {
        return new LiveAlert(a.getId(), a.getCode(), a.getSeverity(), a.getStatus());
    }

    /** Codes evaluated by the latest accepted result of a later, fully closed day of this module and subject. */
    private Set<String> newerClosedEvaluatedCodes(Request q, Instant periodStart) {
        return new HashSet<>(jdbc.queryForList("""
                select distinct c.code from calculation_results r
                cross join lateral jsonb_array_elements_text(coalesce(r.flags->'evaluatedCodes', '[]'::jsonb)) c(code)
                where r.module_key = ? and r.subject_type = ? and r.subject_id = ? and r.is_latest_accepted
                  and r.period_start > ? and coalesce((r.flags->>'periodClosed')::boolean, false)""", String.class,
                q.moduleKey(), q.subjectType(), q.subjectId(), Timestamp.from(periodStart)));
    }

    /** Live alerts raised by runs of this module for this subject; other modules' and system alerts are never touched. */
    private List<AnomalyAlert> ownLiveAlerts(Request q) {
        List<UUID> ids = jdbc.queryForList("""
                select a.id from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                where a.farm_id = ? and a.status in ('OPEN', 'ACKNOWLEDGED') and r.module = ?
                  and r.subject_type = ? and r.subject_id = ?
                order by a.created_at, a.id""", UUID.class, q.farmId(), q.moduleKey(), q.subjectType(), q.subjectId());
        return ids.isEmpty() ? List.of() : alerts.selectBatchIds(ids).stream()
                .sorted(Comparator.comparing(a -> ids.indexOf(a.getId()))).toList();
    }

    // ------------------------------------------------------------------ helpers

    /** The run of this module/subject/date that nothing supersedes yet (rows of one transaction share now()). */
    private UUID chainHead(Request q) {
        List<UUID> head = jdbc.queryForList("""
                select r.id from calculation_runs r
                where r.module = ? and r.subject_type = ? and r.subject_id = ? and r.calc_date = ?
                  and not exists (select 1 from calculation_runs s where s.supersedes_run_id = r.id)
                order by r.finished_at desc, r.started_at desc limit 1""", UUID.class,
                q.moduleKey(), q.subjectType(), q.subjectId(), java.sql.Date.valueOf(q.date()));
        return head.isEmpty() ? null : head.get(0);
    }

    private CalculationRun findByKey(UUID farmId, String key) {
        return runs.selectOne(new LambdaQueryWrapper<CalculationRun>()
                .eq(CalculationRun::getFarmId, farmId).eq(CalculationRun::getIdempotencyKey, key));
    }

    private Outcome replay(CalculationRun r) {
        CalculationResult res = results.selectOne(new LambdaQueryWrapper<CalculationResult>()
                .eq(CalculationResult::getRunId, r.getId()));
        return new Outcome(r.getId(), r.getStatus(), true, res == null ? null : res.getId());
    }
}
