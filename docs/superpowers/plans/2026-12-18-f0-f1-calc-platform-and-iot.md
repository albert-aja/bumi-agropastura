# F0 Calculation Platform + F1 IoT Ingestion and Simulator: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give every future formula module a generic, versioned, cascading run platform (F0). Get device data into
the system through one authenticated ingestion path, with hourly and daily features, driven by a deterministic
simulator because there are no physical devices yet (F1).

**Architecture:** Extend the existing Spring Boot modular monolith. F0 adds schema (generic runs/results, config
effective dates, zone attribute versions, product profiles, a job queue), trace v2 in the pure engine, a module
registry, a pure cascade planner and a job worker. F1 adds a device registry, `POST /api/v1/ingest` with per-device
keys, an aggregation job that builds features, and a simulator package that only talks HTTP to the ingest endpoint.

**Tech Stack:** Java 21, Spring Boot 3.3.5, MyBatis-Plus 3.5.7, PostgreSQL 16 / Supabase (RLS, `btree_gist`),
JUnit 5 + Mockito + MockMvc, SnakeYAML (bundled with Spring Boot), React 18 + TypeScript + Vite + Vitest.

**Spec:** `docs/superpowers/specs/2026-12-18-calculation-layer-design.md` (sections 2, 3, 4, 7, 8, 11) and
`docs/superpowers/specs/2026-12-18-bumi-agropastura-concept-design.md`.

## Global Constraints

- Java 21, Spring Boot 3.3.5, MyBatis-Plus 3.5.7; frontend React 18 + TypeScript strict + Vite 5 + Vitest 2.
- Advisory only: no endpoint, job or simulator command may control a pump, valve or actuator.
- Missing stays missing: never store or emit `0`, `NaN` or `Infinity` for an unknown value; `value IS NULL` ⇔ quality `missing`.
- Provenance values exactly `manual | weather_api | simulated | iot_sensor`; quality values exactly
  `measured | imported | estimated | carried_forward | missing`.
- Units: `mm`, `°C`, `m²`, `L/min`, `kg`, `kWh`, `kPa`, `%`, `V`, `L`.
- User endpoints stay farm-scoped under `/api/v1/farms/{farmId}/...` and call `FarmAccessGuard` first. The only
  exception is `POST /api/v1/ingest`, which uses device keys, never user JWTs.
- Every new table gets RLS enabled with farm-member read policies; calculated and telemetry tables get no user write
  policies (the backend writes them).
- Results and raw telemetry are append-only; corrections are new rows (`revision`, `supersedes_run_id`).
- `is_latest_accepted` is unique per (module_key, subject, period), not per module version.
- The existing `ContractTest`, `WaterBalanceGoldenTest`, `ApiFlowTest` and `SeedSmokeTest` must keep passing.
- Out of scope for this plan: `water_balance@2` and every formula module (F2+), cold-room/tank/herd-pen attachments,
  aquaculture and cold-chain scenarios, MQTT, gap-filling (features are `measured` or `missing` only), i18n.

## Commands used throughout

```bash
MVN="/c/Program Files/JetBrains/IntelliJ IDEA Community Edition 2025.2.6.2/plugins/maven/lib/maven3/bin/mvn.cmd"
source scripts/scratch-db.env      # created in Task 0; exports BUMI_IT_DB_URL/_USER/_PASSWORD, BUMI_IT_SEEDED=1
```
DB-backed tests are skipped unless those env vars are set (existing pattern: `@EnabledIfEnvironmentVariable`).

## Review Focus

1. **Device clock ahead of server:** a reading stamped in the future must not become a "measured" value. It is
   stored as quality `missing` with reason `future_timestamp` when `ts > now + 5 min` (Task 11 test
   `futureTimestamp_isStoredMissing`).
2. **Day boundaries in the farm's timezone:** a reading at 23:30 Asia/Jakarta belongs to that local day, not the UTC
   day. Nightly jobs target the farm's local yesterday (Task 7 `nightly_usesFarmLocalDate`, Task 12
   `dailyFeature_usesFarmTimezone`).
3. **Sensor moved mid-period:** readings are attributed to the attachment valid at the reading's timestamp (Task 12
   `readingsFollowAttachmentAtTimestamp`).
4. **Gateway resends a batch after a timeout:** duplicates are counted, not stored twice, and do not inflate sums
   (Task 11 `resentBatch_isIdempotent`, Task 14 `e2e_duplicateResend_doesNotChangeFeatures`).
5. **Very old correction:** late data 200 days back must enqueue at most `max_cascade_days` (60) cascade jobs and
   raise `RECALC_WINDOW_EXCEEDED` once (Task 6 `cascade_isCappedAndAlertsOnce`).

---

## File structure

```
supabase/migrations/002_calc_platform.sql          F0 schema
supabase/migrations/003_iot.sql                    F1 schema + device-type seed + aggregation config
supabase/seed/002_iot_dev_seed.sql                 simulated devices with dev keys (local only)
scripts/scratch-db.sh, scripts/scratch-db.env      throwaway Postgres for DB tests

backend/src/main/java/com/bumi/agropastura/
  engine/trace/TraceValue.java, TraceStep.java     trace v2 types
  engine/CalculationContext.java                   + step(...) for v2, NaN guard
  platform/ModuleDescriptor.java, ModuleRegistry.java
  platform/ConfigResolver.java                     config + module version by date
  platform/ZoneAttributeService.java
  platform/jobs/JobRequest.java, CascadePlanner.java (pure), JobQueue.java, JobWorker.java,
               CascadeService.java, NightlyScheduler.java, ClockConfig.java
  iot/DeviceKeys.java, DeviceService.java, DeviceController.java
  iot/ingest/IngestController.java, IngestService.java, DeviceAuthService.java
  iot/agg/AggregationService.java, FeatureMath.java (pure)
  simulator/ (ScenarioSpec, ScenarioLoader, Simulation, generators/*, IngestSink, HttpIngestSink, SimulatorMain, CsvReplay)
  entity/ + mapper/                                new entities and mappers per new table
backend/src/main/resources/sim/scenarios/*.yaml
frontend/src/components/TraceViewer.tsx            v1 + v2 traces
frontend/src/components/DevicesPanel.tsx           devices screen
```

---

### Task 0: Repository and scratch database tooling

**Files:**
- Create: `scripts/scratch-db.sh`, `scripts/scratch-db.env`
- Modify: `.gitignore`

**Interfaces:**
- Produces: `bash scripts/scratch-db.sh` starts container `bumi-pg` on port 55432, waits until ready, applies the
  `auth` stub, every file in `supabase/migrations/` in name order, then every file in `supabase/seed/` in name order,
  and exits non-zero on the first SQL error. `scripts/scratch-db.env` exports
  `BUMI_IT_DB_URL='jdbc:postgresql://localhost:55432/postgres?stringtype=unspecified'`, `BUMI_IT_DB_USER=postgres`,
  `BUMI_IT_DB_PASSWORD=pw`, `BUMI_IT_SEEDED=1`.

- [ ] **Step 1:** `git init`; add `scripts/*.local` to `.gitignore`; commit the current tree as `baseline v1 phase 3`.
- [ ] **Step 2:** Write `scripts/scratch-db.sh`. The `auth` stub must create `auth.users(id uuid primary key)`,
  `auth.uid()` reading `request.jwt.claim.sub`, and role `authenticated`. Use `MSYS_NO_PATHCONV=1` and
  `cygpath -m` for host paths under Git Bash.
- [ ] **Step 3:** Run `bash scripts/scratch-db.sh` then `source scripts/scratch-db.env && "$MVN" -q -B test` in
  `backend/`. Expected: 71 tests, 0 failures, 0 skipped.
- [ ] **Step 4:** Commit `scratch db tooling`.

---

### Task 1: F0 schema (002_calc_platform.sql) and entities

**Files:**
- Create: `supabase/migrations/002_calc_platform.sql`
- Create: entities + mappers `CalculationResult`, `ZoneAttributeVersion`, `ProductProfile`, `ProductProfileVersion`,
  `CalcJob`
- Modify: entities `CalculationRun` (+`moduleVersion`, `subjectType`, `subjectId`), `CalcConfigVersion`
  (+`effectiveFrom`, `moduleVersion`), `Farm` (+`latitude`, `longitude`, `elevationM`)
- Test: `backend/src/test/java/com/bumi/agropastura/platform/CalcPlatformSchemaTest.java` (DB-gated)

**Interfaces:**
- Produces (SQL):
  - `calculation_runs`: + `module_version int not null default 1`, `subject_type text not null default 'zone'`
    (check in `zone, batch, herd, lot, cold_room, device, irrigation_line, pump, farm`), `subject_id uuid not null`
    (backfilled from `zone_id`; the migration disables then re-enables `trg_runs_append_only` around the backfill),
    `zone_id` nullable, check `(subject_type = 'zone') = (zone_id is not null)` and
    `subject_type <> 'zone' or subject_id = zone_id`.
  - `calc_config_versions`: + `effective_from date not null default '2026-01-01'`, `module_version int not null default 1`.
  - `farms`: + `latitude numeric(9,6)` (−90..90), `longitude numeric(9,6)` (−180..180), `elevation_m numeric(7,1)`, all nullable.
  - `calculation_results`: `id uuid pk, run_id uuid unique not null → calculation_runs, farm_id, module_key text,
    subject_type, subject_id uuid, period_start timestamptz, period_end timestamptz (> start), acceptance_status
    (accepted|incomplete), is_latest_accepted bool, outputs jsonb, flags jsonb, completeness jsonb,
    calculation_trace_json jsonb, created_at`. Partial unique index on
    `(module_key, subject_type, subject_id, period_start, period_end) where is_latest_accepted`. Same two triggers as
    `water_balance_snapshots` (set-latest on insert; only `is_latest_accepted` true→false may change; no delete).
  - `zone_attribute_versions`: `id, farm_id, zone_id, effective_from date, exposure_index numeric(5,3) not null
    check > 0, f_cover numeric(4,3) not null check 0..1, notes, created_by, created_at`,
    `unique (zone_id, effective_from)`, composite FK `(zone_id, farm_id)`, `forbid_mutation` trigger.
  - `product_profiles(id, code unique, name, category)`, `product_profile_versions(id, product_profile_id, version,
    params jsonb, notes, created_at, unique (product_profile_id, version))` + `forbid_mutation`. No seed rows.
  - `calc_jobs`: `id bigserial pk, farm_id, module_key, subject_type, subject_id uuid, period_date date, origin_date
    date not null, reason text check in ('nightly','late_data','cascade','dependency','manual'), status text check in
    ('pending','running','done','failed') default 'pending', attempts int default 0, last_error text, run_id uuid,
    created_at, started_at, finished_at`; partial unique index
    `(module_key, subject_type, subject_id, period_date) where status in ('pending','running')`.
  - RLS: enable on all new tables; `select` for `auth_has_farm_role(farm_id,'field_operator')` (product tables:
    `to authenticated using (true)`); `zone_attribute_versions` insert for `manager`; no other write policies.

- [ ] **Step 1: Write the failing DB tests** in `CalcPlatformSchemaTest` (class pattern copied from `MapperSmokeTest`):

```java
@Test void existingRuns_wereBackfilledAsZoneSubjects()      // every pre-002 run: subject_type='zone', subject_id=zone_id, module_version=1
@Test void nonZoneRun_needsNoZoneId_zoneRunNeedsMatchingSubject()  // subject 'device' + null zone_id OK; 'zone' with subject_id != zone_id -> DataIntegrityViolationException
@Test void calculationResults_latestFlagMovesOnlyOnAccepted() // accepted A, incomplete B, accepted C for same key+period: latest A, then A, then C; A row unchanged except flag
@Test void calculationResults_contentIsImmutable()          // update outputs -> exception; delete -> exception
@Test void zoneAttributeVersions_areImmutable_andUniquePerDate()
@Test void calcJobs_dedupeOnlyWhileLive()                   // 2nd pending same key -> DuplicateKeyException; after status 'done' a new pending is allowed
@Test void farmLocation_rangeChecked()                      // latitude 91 -> exception
```

- [ ] **Step 2:** Run `bash scripts/scratch-db.sh` (fails: migration missing) and the test class. Expected: FAIL.
- [ ] **Step 3:** Write `002_calc_platform.sql` and the entity/mapper changes listed above (generated-style Lombok
  entities extending `BaseEntity`; `CalcJob` uses `@TableId(type = IdType.AUTO) Long id` and does not extend
  `BaseEntity`).
- [ ] **Step 4:** Re-run `bash scripts/scratch-db.sh` and the full backend suite with the env. Expected: all pass.
- [ ] **Step 5:** Commit `F0 schema: generic runs, results, config dates, zone attributes, product profiles, jobs`.

---

### Task 2: Module registry and config/version by date

**Files:**
- Create: `platform/ModuleDescriptor.java`, `platform/ModuleRegistry.java`, `platform/ConfigResolver.java`
- Modify: `service/RunService.java` (use `ConfigResolver`; set `moduleVersion`, `subjectType="zone"`, `subjectId`)
- Test: `platform/ModuleRegistryTest.java` (unit), `platform/ConfigResolverTest.java` (DB-gated)

**Interfaces:**
- Produces:
  - `record ModuleDescriptor(String key, int version, String subjectType, List<String> dependsOn, Set<String> consumesChannels)`
  - `@Component ModuleRegistry(List<ModuleDescriptor> descriptors)`: `Optional<ModuleDescriptor> find(String key, int version)`,
    `List<ModuleDescriptor> dependentsOf(String key)`, `List<ModuleDescriptor> consumersOf(String channel)`.
    A `@Bean` registers `water_balance@1` (subject `zone`, no deps, no channels).
  - `@Component ConfigResolver`: `CalcConfigVersion resolve(String moduleKey, LocalDate date)` = row with the latest
    `effective_from <= date`, ties broken by highest `version`; throws `IllegalStateException` when none.

- [ ] **Step 1: Write failing tests**

```java
// ModuleRegistryTest
@Test void dependentsAndConsumers_areLookedUpByKey()
    // registry of a(zone), b(zone, dependsOn a), c(device, consumes "soil_moisture_mm")
    // dependentsOf("a") == [b]; consumersOf("soil_moisture_mm") == [c]; find("a",1) present; find("a",2) empty
// ConfigResolverTest (DB)
@Test void picksVersionEffectiveOnDate()
    // insert water_balance v2 effective 2026-04-01 (module_version 2)
    // resolve(.., 2026-03-31).getVersion()==1 ; resolve(.., 2026-04-01).getModuleVersion()==2
@Test void runRecordsSubjectAndModuleVersion()
    // RunService.run on a seeded zone -> calculation_runs row: subject_type 'zone', subject_id == zone id, module_version 1
```

- [ ] **Step 2:** Run; expected FAIL (classes missing).
- [ ] **Step 3:** Implement the three classes; replace RunService's "latest config" query with `ConfigResolver.resolve(MODULE, date)`.
- [ ] **Step 4:** Run the full backend suite with the env. Expected: PASS (including `ApiFlowTest`, `SeedSmokeTest`).
- [ ] **Step 5:** Commit `F0 module registry and config-by-date`.

---

### Task 3: Trace v2 in the engine

**Files:**
- Create: `engine/trace/TraceValue.java`, `engine/trace/TraceStep.java`
- Modify: `engine/CalculationContext.java`, `engine/CalculationEngine.java`
- Test: `engine/TraceV2Test.java` (unit)

**Interfaces:**
- Produces:
  - `record TraceValue(Double value, String unit, String source, String quality)`; factory `TraceValue.of(double v, String unit)`.
  - `record TraceStep(int seq, String step, String formula, Map<String, TraceValue> inputs, List<String> flagsApplied, Double outputValue, String unit, String note)`.
  - `CalculationContext.step(String step, String formula, Map<String, TraceValue> inputs, List<String> flagsApplied, double outputValue, String unit)`:
    appends a `TraceStep`; throws `IllegalStateException("non-finite output in step <name>")` if `outputValue` is NaN
    or infinite, or if any input value is NaN/infinite.
  - `List<TraceStep> CalculationContext.traceV2()`. `CalculationEngine` records halted steps as
    `TraceStep(seq, name, "skipped", {}, [], null, null, "skipped: <reason>")` when the module declares
    `traceVersion() == 2` (new default method on `CalculationModule`, default `1`). v1 behaviour is unchanged.

- [ ] **Step 1: Write failing tests**

```java
@Test void stepRecordsOneOutputWithUnit()         // ctx.step("crop_et","ET_c = ...", Map.of("ET0", TraceValue.of(5.1,"mm")), List.of("HEAT_STRESS"), 6.202, "mm")
                                                   // traceV2().get(0): seq 1, outputValue 6.202, unit "mm", flagsApplied ["HEAT_STRESS"]
@Test void nonFiniteOutput_isRejected()           // step(..., Double.NaN, "mm") -> IllegalStateException; Double.POSITIVE_INFINITY too
@Test void nonFiniteInput_isRejected()
@Test void haltedV2Module_tracesSkippedStepsWithNullOutput() // module traceVersion 2, step1 halts -> step2 entry outputValue null, note starts "skipped:"
@Test void traceV2_serialisesWithSpecFieldNames() // Jackson JSON of a TraceStep has keys seq, step, formula, inputs, flagsApplied, outputValue, unit, note
```

- [ ] **Step 2:** Run `"$MVN" -q -B test -Dtest=TraceV2Test`. Expected: FAIL (classes missing).
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Re-run; then the whole suite (no env needed). Expected: PASS; `WaterBalanceGoldenTest` unchanged.
- [ ] **Step 5:** Commit `F0 trace v2`.

---

### Task 4: Zone attribute versions and farm location API

**Files:**
- Create: `platform/ZoneAttributeService.java`
- Modify: `dto/ApiDtos.java` (+`ZoneAttributeRequest`, `ZoneAttributeDto`, `FarmLocationRequest`; `FarmDto` gains
  `latitude`, `longitude`, `elevationM`), `controller/ApiController.java`, `frontend/src/types/api.ts`
- Test: extend `ApiFlowTest` (DB-gated), `ContractTest` passes unchanged in method

**Interfaces:**
- Produces:
  - `ZoneAttributeService.add(Zone zone, ZoneAttributeRequest r, UUID userId) -> UUID`;
    `Optional<ZoneAttributeVersion> resolve(UUID zoneId, LocalDate date)` = latest `effective_from <= date`.
  - `record ZoneAttributeRequest(@NotNull UUID zoneId, @NotNull LocalDate effectiveFrom, @NotNull @DecimalMin("0.001") BigDecimal exposureIndex, @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal fCover, String notes)`
  - `record ZoneAttributeDto(UUID id, UUID zoneId, LocalDate effectiveFrom, BigDecimal exposureIndex, BigDecimal fCover, String notes)`
  - `record FarmLocationRequest(@DecimalMin("-90") @DecimalMax("90") BigDecimal latitude, @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude, BigDecimal elevationM)`
  - Routes: `POST /farms/{farmId}/zone-attributes` (MANAGER), `GET /farms/{farmId}/zones/{zoneId}/attributes`
    (FIELD_OPERATOR), `POST /farms/{farmId}/location` (MANAGER; updates the three `farms` columns only).

- [ ] **Step 1: Write failing tests** in `ApiFlowTest`:

```java
@Test void zoneAttributes_resolveByDate_andOnlyManagersWrite()
    // supervisor POST -> 403; owner POST effectiveFrom 2026-03-01 exposure 1.2 fCover 0.4 -> 201
    // owner POST same zone+date again -> 409; resolve(zone, 2026-02-28) empty; resolve(zone, 2026-03-05).exposureIndex == 1.2
@Test void farmLocation_validatesRanges()
    // latitude 95 -> 400; valid lat/long -> 200; GET /farms shows latitude
```

- [ ] **Step 2:** Run with env. Expected: FAIL (404).
- [ ] **Step 3:** Implement; add `ZoneAttributeDto` + `FarmDto` fields to `api.ts` so `ContractTest` stays green.
- [ ] **Step 4:** Run the full backend suite with env and `npm test` + `npx tsc -b` in `frontend/`. Expected: PASS.
- [ ] **Step 5:** Commit `F0 zone attribute versions and farm location`.

---

### Task 5: Job queue and worker

**Files:**
- Create: `platform/jobs/JobRequest.java`, `platform/jobs/JobQueue.java`, `platform/jobs/JobWorker.java`,
  `platform/jobs/ClockConfig.java`; mapper method on `CalcJobMapper`
- Modify: `application.yml` (`bumi.jobs.enabled: ${BUMI_JOBS_ENABLED:true}`, `bumi.jobs.max-cascade-days: 60`)
- Test: `platform/jobs/JobQueueTest.java` (DB-gated; tests set `bumi.jobs.enabled=false` and call the worker directly)

**Interfaces:**
- Produces:
  - `record JobRequest(UUID farmId, String moduleKey, String subjectType, UUID subjectId, LocalDate periodDate, LocalDate originDate, String reason)`
  - `JobQueue.enqueue(JobRequest r) -> boolean` (false when a live duplicate exists; uses
    `insert ... on conflict do nothing` against the partial unique index).
  - `CalcJobMapper.claim(int max) -> List<CalcJob>`: `update calc_jobs set status='running', started_at=now(),
    attempts=attempts+1 where id in (select id from calc_jobs where status='pending' order by period_date, id
    for update skip locked limit #{max}) returning *`.
  - `JobWorker.runOnce(int max) -> int`: claims jobs and processes each in its own transaction. Only
    `water_balance` / `zone` is executable in F0: it calls `RunService.run(zone, periodDate, "job:" + id, null)`.
    Success → `done` with `run_id`. Exception → back to `pending` with `last_error` if `attempts < 3`, else `failed`.
    After each `done` it calls `CascadeService.afterRun(job, runResult)` (Task 6; a no-op stub until then).
  - `@Scheduled(fixedDelayString = "PT30S")` wrapper calls `runOnce(50)` only when `bumi.jobs.enabled` is true.
  - `ClockConfig`: a `java.time.Clock` bean (`Clock.systemUTC()`); every time-dependent F0/F1 class takes it.

- [ ] **Step 1: Write failing tests**

```java
@Test void enqueue_dedupesLiveJobs()                       // same request twice -> true, false; 1 row
@Test void worker_runsWaterJob_andLinksRun()               // seeded Z-CORN-01, 2026-03-01 -> status done, run_id set, calculation_runs.idempotency_key == "job:"+id
@Test void worker_isIdempotentOnRetry()                    // runOnce twice on the same done job -> still 1 run row
@Test void failingJob_retriesThenFails()                   // job for a zone with no batch on that date: RunService records 'failed' run -> job done (a failed run is a result, not an exception)
                                                           // job with unknown subject id -> exception -> pending, attempts 1 ... after 3 runOnce -> 'failed', last_error not null
@Test void concurrentWorkers_doNotDoubleClaim()            // two threads runOnce(10) on 10 pending jobs -> each job processed exactly once
```

- [ ] **Step 2:** Run with env. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the full suite with env. Expected: PASS.
- [ ] **Step 5:** Commit `F0 job queue and worker`.

---

### Task 6: Cascade planner and service

**Files:**
- Create: `platform/jobs/CascadePlanner.java` (pure), `platform/jobs/CascadeService.java`
- Modify: `service/AlertService.java` (+`raiseSystemAlert`)
- Test: `platform/jobs/CascadePlannerTest.java` (unit), `platform/jobs/CascadeServiceTest.java` (DB-gated)

**Interfaces:**
- Consumes: `ModuleRegistry.dependentsOf`, `JobQueue.enqueue`, `JobRequest`.
- Produces:
  - `record ResultChange(String moduleKey, String subjectType, UUID subjectId, UUID farmId, LocalDate periodDate, LocalDate originDate, boolean accepted, boolean changed, LocalDate latestCalculatedDate)`
  - `record CascadeDecision(List<JobRequest> jobs, boolean capExceeded, LocalDate staleFrom)`
  - `CascadePlanner.plan(ResultChange c, ModuleRegistry r, int maxCascadeDays) -> CascadeDecision`. Rules:
    no jobs unless `accepted && changed`; then one `dependency` job per dependent module for the same subject and
    date; plus, if `periodDate < latestCalculatedDate`, a `cascade` job for `periodDate + 1` with the same
    `originDate`, unless `periodDate + 1 - originDate > maxCascadeDays`, in which case no job,
    `capExceeded = true`, `staleFrom = periodDate + 1`.
  - `CascadeService.afterRun(CalcJob job, RunResultDto result)`: computes `changed` by comparing the new latest
    accepted snapshot of that zone-date with the one that was latest before the run (closing, water status and
    `outputs` equal ⇒ unchanged). `latestCalculatedDate` is the max `snapshot_date` for the zone. Enqueues the
    decision's jobs. On `capExceeded`, calls `AlertService.raiseSystemAlert(zone, "RECALC_WINDOW_EXCEEDED", "WARNING", message, Map.of("staleFrom", ...), today)`.
  - `AlertService.raiseSystemAlert(Zone zone, String code, String severity, String message, Map<String,Object> details, LocalDate date) -> UUID`:
    reuses the live alert for `zone:code` if one exists (Update semantics: count + 1), else creates it with a
    `null -> OPEN` system transition and no run id.

- [ ] **Step 1: Write failing tests**

```java
// CascadePlannerTest
@Test void incompleteOrUnchanged_stopsTheCascade()          // accepted=false -> no jobs; changed=false -> no jobs
@Test void changed_enqueuesNextDay_withSameOrigin()          // date 03-02, latest 03-05, origin 03-02 -> one cascade job 03-03 origin 03-02
@Test void lastCalculatedDay_endsTheCascade()                // date == latest -> no cascade job
@Test void dependents_getADependencyJobForTheSameDate()      // registry a <- b ; change on a 03-02 -> dependency job (b, 03-02)
@Test void cap_isMeasuredFromOrigin()                        // origin 01-01, date 03-01 (59 days), max 60 -> job 03-02; date 03-02 (60 days) -> capExceeded, staleFrom 03-03
// CascadeServiceTest (DB)
@Test void lateCorrection_reRunsLaterDays_untilUnchanged()   // seed runs Z-CORN-01 03-01..03-05; correct 03-01 rainfall; job for 03-01 -> runOnce until empty:
                                                             // 03-02 and 03-05 re-ran (superseding), 03-03/03-04 stay incomplete; no job beyond 03-05
@Test void unchangedRerun_createsNoCascade()                 // re-run 03-02 with identical inputs -> 0 new pending jobs
@Test void cascade_isCappedAndAlertsOnce()                   // Review Focus 5: max-cascade-days=2, origin 03-01, latest 03-05 -> jobs 03-02, 03-03 only;
                                                             // one OPEN RECALC_WINDOW_EXCEEDED alert with details.staleFrom=2026-03-04; re-trigger -> occurrence_count 2, still 1 live alert
```

- [ ] **Step 2:** Run (unit without env, DB tests with env). Expected: FAIL.
- [ ] **Step 3:** Implement and wire `JobWorker` to `CascadeService.afterRun`.
- [ ] **Step 4:** Run the full suite with env. Expected: PASS.
- [ ] **Step 5:** Commit `F0 cascade planner and service`.

---

### Task 7: Nightly scheduling and late-data triggers

**Files:**
- Create: `platform/jobs/NightlyScheduler.java`
- Modify: `service/InputService.java` (enqueue after `saveReading`, `saveEvent`, `savePlan`, `saveBaseline`)
- Test: `platform/jobs/TriggersTest.java` (DB-gated, fixed `Clock`)

**Interfaces:**
- Consumes: `JobQueue.enqueue`, `Clock`.
- Produces:
  - `NightlyScheduler.tick() -> int` (jobs enqueued). For every farm: `localNow = clock.instant()` in
    `farms.timezone`. If local time ≥ 01:00, target = local date − 1. Enqueue `nightly` water jobs for each active
    zone that has an active whole-zone batch covering the target, unless a `nightly` job for
    (zone, target) already exists in any status. `@Scheduled(cron = "0 */15 * * * *")` calls it when jobs are enabled.
  - `InputService` after each save: if any `calculation_runs` row exists for the zone with `calc_date >= date`,
    enqueue `late_data` for (zone, date, origin = date).

- [ ] **Step 1: Write failing tests**

```java
@Test void nightly_usesFarmLocalDate()        // Review Focus 2: clock 2026-03-05T17:30Z (= 00:30 Jakarta 03-06) -> 0 jobs;
                                              // clock 2026-03-05T18:30Z (= 01:30 Jakarta) -> jobs for 2026-03-05 for Alpha zones with active batch
@Test void nightly_isIdempotentAcrossTicks()  // tick twice -> second returns 0
@Test void nightly_skipsZonesWithoutActiveBatch()
@Test void lateReading_enqueuesLateDataJob()  // run 03-01..03-02 exist; saveReading(03-01) -> 1 pending late_data job (03-01, origin 03-01)
@Test void newDayReading_enqueuesNothing()    // saveReading for a date after the last run -> 0 jobs
```

- [ ] **Step 2:** Run with env. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the full suite with env. Expected: PASS.
- [ ] **Step 5:** Commit `F0 nightly and late-data triggers`.

---

### Task 8: Trace v2 in the frontend

**Files:**
- Modify: `frontend/src/types/api.ts` (`TraceValue`, `TraceStepV2`, `Snapshot.trace: (TraceEntry | TraceStepV2)[]`),
  `frontend/src/components/TraceViewer.tsx`, `frontend/src/components/TraceViewer.test.tsx`,
  `backend/src/test/java/com/bumi/agropastura/ContractTest.java` (`TraceStepV2` ↔ `TraceStep`, `TraceValue` ↔ `TraceValue`)

**Interfaces:**
- Produces: `isTraceV2(e): e is TraceStepV2` (has `outputValue` key). v2 rows show `outputValue unit`, input values
  with unit and a source/quality badge when present, `flagsApplied` as badges; `null` output shows `—`.

- [ ] **Step 1: Write failing tests** in `TraceViewer.test.tsx`:

```tsx
it('renders a v2 trace step with value, unit and applied flags')          // output "6.202 mm", badge "HEAT_STRESS"
it('renders a skipped v2 step with an em dash, never null/NaN/undefined')
it('renders a mixed list (old snapshot v1 + v2) without crashing')
```

- [ ] **Step 2:** Run `npm test` in `frontend/`. Expected: FAIL.
- [ ] **Step 3:** Implement; extend `ContractTest.dtoFieldNames_matchTypescriptInterfaces`.
- [ ] **Step 4:** `npm test && npx tsc -b && npx vite build`; backend `"$MVN" -q -B test -Dtest=ContractTest`. Expected: PASS.
- [ ] **Step 5:** Commit `F0 trace v2 rendering`.

---

### Task 9: F1 schema (003_iot.sql) and entities

**Files:**
- Create: `supabase/migrations/003_iot.sql`; entities + mappers `DeviceType`, `DeviceTypeVersion`, `Device`,
  `DeviceAttachment`, `TelemetryReading`, `TelemetryFeature`, `AggregationState`; `config/UuidArrayTypeHandler.java`
- Test: `iot/IotSchemaTest.java` (DB-gated)

**Interfaces:**
- Produces (SQL):
  - `device_types(id, code unique, name)`; `device_type_versions(id, device_type_id, version, channels jsonb not null,
    sample_interval_s int > 0, stale_after_min int > 0, battery jsonb not null default '{}', created_at,
    unique(device_type_id, version))` + `forbid_mutation`.
    `channels` = array of `{"channel","unit","min","max","agg":[...],"threshold"?}`; `agg` ⊆ `min,max,mean,sum,time_above`.
  - `devices(id, farm_id, device_type_version_id, serial text unique, name, status check in ('active','retired'),
    is_simulated bool not null, key_hash text not null, key_rotated_at timestamptz, created_at, unique(id, farm_id))`.
  - `device_attachments(id, farm_id, device_id, target_type check in ('zone','irrigation_line','pump','cold_room','tank','herd_pen'),
    target_id uuid not null, meter_role check in ('line_meter','zone_meter') null, valid_during tstzrange not null,
    exclude using gist (device_id with =, valid_during with &&))`, composite FK `(device_id, farm_id)`.
  - `telemetry_readings(id bigserial pk, farm_id, device_id, channel text, ts timestamptz, seq int not null default 0,
    value numeric, raw_value numeric, unit text, source text check in ('iot_sensor','simulated'), quality text check
    in ('measured','missing'), reject_reason text, received_at timestamptz default now(),
    unique(device_id, channel, ts, seq), check ((quality = 'missing') = (value is null)))`, index
    `(device_id, channel, ts)`, index `(received_at)`, `forbid_mutation` trigger.
  - `telemetry_features(id bigserial pk, farm_id, subject_type, subject_id, channel, period_type check in ('hour','day'),
    period_start timestamptz, period_end timestamptz, revision int, is_current bool, min_value, max_value, mean_value,
    sum_value numeric, time_above_min numeric, sample_count int, expected_count numeric, completeness numeric(5,4),
    quality check in ('measured','missing'), device_ids uuid[], first_reading_id bigint, last_reading_id bigint,
    created_at, unique(subject_type, subject_id, channel, period_type, period_start, revision))`, partial unique on
    the same columns minus revision `where is_current`; only `is_current` true→false may change.
  - `aggregation_state(id int primary key check (id = 1), last_received_at timestamptz, last_hour_end timestamptz)`.
  - Seed: device types `WEATHER_STATION` (`temp_c °C -20..60 [min,max,mean]`, `rh_pct % 0..100 [min,max,mean]`,
    `rain_mm mm 0..200 [sum]`, `leaf_wetness_pct % 0..100 [mean,time_above] threshold 50`, `battery_v V 0..15 [min]`;
    interval 300 s, stale 30 min), `SOIL_PROBE` (`soil_moisture_mm mm 0..500 [min,max,mean]`,
    `soil_ec_ds_m dS/m 0..20 [mean]`, `battery_v`; interval 900 s, stale 60 min), `FLOW_METER`
    (`flow_l_min L/min 0..5000 [mean,max]`, `volume_l L 0..1000000 [sum]`, `pressure_kpa kPa 0..1000 [mean,min,max]`,
    `battery_v`; interval 60 s, stale 15 min); battery `{"v_min":3.3,"v_max":4.2}`.
    Calc config `telemetry_aggregation` v1 `{"min_completeness":0.8,"future_skew_min":5,"max_batch":1000}`.
  - RLS: select for farm members on devices, attachments, readings, features; device/attachment writes `manager`;
    no user writes on readings/features.

- [ ] **Step 1: Write failing DB tests**

```java
@Test void attachmentsCannotOverlapPerDevice()           // [t0,t2) then [t1,t3) -> exception; [t2,∞) OK
@Test void readings_valueNullIffMissing_andAppendOnly()  // value null + measured -> exception; update -> exception
@Test void readings_uniqueOnDeviceChannelTsSeq()
@Test void features_onlyCurrentFlagMayChange()
@Test void deviceTypeSeeds_present()                     // 3 types; WEATHER_STATION channel temp_c unit "°C"
```

- [ ] **Step 2:** Run `bash scripts/scratch-db.sh` + tests. Expected: FAIL.
- [ ] **Step 3:** Write the migration and entities. `TelemetryReading`/`TelemetryFeature` use `Long` auto ids and a
  `UuidArrayTypeHandler` for `device_ids`.
- [ ] **Step 4:** Re-run scratch DB + full suite with env. Expected: PASS.
- [ ] **Step 5:** Commit `F1 schema: devices, attachments, telemetry`.

---

### Task 10: Device management API

**Files:**
- Create: `iot/DeviceKeys.java`, `iot/DeviceService.java`, `iot/DeviceController.java`; DTOs in `dto/IotDtos.java`
- Modify: `ContractTest` (scan every `@RestController` except `IngestController` for farm scoping and actuator words)
- Test: `iot/DeviceKeysTest.java` (unit), `iot/DeviceApiTest.java` (DB-gated, MockMvc)

**Interfaces:**
- Produces:
  - `DeviceKeys.generate() -> String` (`"bk_" + base64url(32 SecureRandom bytes)`), `hash(String key) -> String`
    (lowercase hex SHA-256), `matches(String key, String hash) -> boolean` (constant-time via `MessageDigest.isEqual`).
  - DTOs: `record DeviceCreateRequest(@NotBlank @Size(max=64) String serial, @NotBlank String name, @NotBlank String deviceTypeCode, boolean simulated)`;
    `record DeviceCreatedDto(DeviceDto device, String apiKey)`; `record AttachRequest(@NotNull @Pattern(regexp="zone|irrigation_line|pump") String targetType, @NotNull UUID targetId, @Pattern(regexp="line_meter|zone_meter") String meterRole, @NotNull OffsetDateTime from)`;
    `record AttachmentDto(String targetType, UUID targetId, String targetName, String meterRole, OffsetDateTime from)`;
    `record DeviceDto(UUID id, String serial, String name, String typeCode, String status, boolean simulated, AttachmentDto attachment, OffsetDateTime lastSeenAt, BigDecimal lastBatteryV)`.
  - Routes: `GET /farms/{farmId}/devices` (FIELD_OPERATOR), `POST /farms/{farmId}/devices` (MANAGER, 201, key shown
    once), `POST /farms/{farmId}/devices/{id}/rotate-key` (MANAGER, returns `{apiKey}`),
    `POST /farms/{farmId}/devices/{id}/attachments` (MANAGER: closes the open attachment at `from`, inserts the new
    one; the target must exist in the same farm, and `meterRole` is only allowed for `irrigation_line`/`zone`),
    `POST /farms/{farmId}/devices/{id}/retire` (MANAGER).
  - Target types `cold_room`, `tank`, `herd_pen` → 400 `"attachment target not available yet"`.

- [ ] **Step 1: Write failing tests**

```java
// DeviceKeysTest
@Test void keysAreUniquePrefixedAndOnlyHashStored()  // 1000 keys distinct; start "bk_"; hash != key; matches(key, hash(key)); !matches("bk_x", hash(key))
// DeviceApiTest
@Test void create_returnsKeyOnce_andListHidesIt()     // POST 201 has apiKey; GET list JSON contains no "apiKey" and no key_hash
@Test void onlyManagersManageDevices()                // supervisor POST -> 403; operator GET -> 200
@Test void rotateKey_invalidatesOldKey()              // old key -> 401 at /api/v1/ingest after rotate (needs Task 11; mark @Disabled until then, enable in Task 11)
@Test void attach_movesDeviceAndKeepsHistory()        // attach zone A from t0, zone B from t1 -> 2 rows; first upper bound == t1
@Test void attach_rejectsForeignTargets()             // zone of farm 2 -> 403; cold_room -> 400
```

- [ ] **Step 2:** Run with env. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the full suite with env. Expected: PASS (`ContractTest` covers `DeviceController`).
- [ ] **Step 5:** Commit `F1 device management`.

---

### Task 11: Ingestion endpoint

**Files:**
- Create: `iot/ingest/DeviceAuthService.java`, `iot/ingest/IngestService.java`, `iot/ingest/IngestController.java`
- Modify: `security/SecurityConfig.java` (`/api/v1/ingest` permitted without JWT; JWT still required everywhere else)
- Test: `iot/ingest/IngestTest.java` (DB-gated, MockMvc)

**Interfaces:**
- Produces:
  - `POST /api/v1/ingest`, headers `X-Device-Serial`, `X-Device-Key`, body
    `{"readings":[{"deviceSerial","channel","ts","value","unit","seq"}]}`.
    Response `200 {"accepted":n,"duplicates":n,"rejected":[{"index":i,"reason":"..."}]}`.
  - `DeviceAuthService.authenticate(String serial, String key) -> Device`: unknown serial or wrong key → 401 (same
    body for both); retired → 403.
  - `IngestService.ingest(Device d, List<IngestReading> rs, Instant now) -> IngestResult`. Rules, in order per reading:
    1. empty batch or more than `max_batch` (1000) → whole request 400;
    2. `deviceSerial != d.serial` → rejected `device_mismatch` (not stored);
    3. channel not in the type version → rejected `unknown_channel` (not stored);
    4. stored with quality `missing`, `value` null, `raw_value` kept and `reject_reason` set when: value null
       (`null_value`), unit ≠ channel unit (`unit_mismatch`), outside `[min,max]` (`out_of_range`),
       `ts > now + future_skew_min` (`future_timestamp`); otherwise quality `measured`;
    5. `source` = `simulated` if `d.is_simulated` else `iot_sensor`; `farm_id` from the device;
    6. insert with `on conflict (device_id, channel, ts, seq) do nothing`; conflicts count as `duplicates`.
    Stored-missing rows count as `accepted` and also appear in `rejected` with their reason.

- [ ] **Step 1: Write failing tests**

```java
@Test void wrongKeyOrUnknownSerial_is401_sameBody()
@Test void retiredDevice_is403()
@Test void validBatch_isStoredMeasured_withDeviceSource()  // simulated device -> source 'simulated'
@Test void outOfRangeAndUnitMismatch_storedMissingWithRawValue()
@Test void futureTimestamp_isStoredMissing()                 // Review Focus 1: ts = now + 10 min -> quality missing, reason future_timestamp
@Test void foreignSerialInBody_isRejectedNotStored()
@Test void resentBatch_isIdempotent()                        // Review Focus 4: same batch twice -> 2nd: accepted 0, duplicates n; row count unchanged
@Test void batchLimits()                                     // 0 and 1001 readings -> 400
@Test void userJwt_isNotAcceptedForIngest()                  // JWT but no device headers -> 401
```

- [ ] **Step 2:** Run with env. Expected: FAIL.
- [ ] **Step 3:** Implement; re-enable `DeviceApiTest.rotateKey_invalidatesOldKey`.
- [ ] **Step 4:** Run the full suite with env. Expected: PASS.
- [ ] **Step 5:** Commit `F1 ingestion endpoint`.

---

### Task 12: Aggregation into hourly and daily features

**Files:**
- Create: `iot/agg/FeatureMath.java` (pure), `iot/agg/AggregationService.java`
- Test: `iot/agg/FeatureMathTest.java` (unit), `iot/agg/AggregationTest.java` (DB-gated, fixed `Clock`)

**Interfaces:**
- Consumes: `ModuleRegistry.consumersOf(channel)`, `JobQueue.enqueue`, `ConfigResolver.resolve("telemetry_aggregation", date)`.
- Produces:
  - `record Sample(long readingId, UUID deviceId, Instant ts, Double value)` (null value = missing sample).
  - `record ChannelSpec(String channel, String unit, Set<String> agg, Double threshold, int sampleIntervalS)`.
  - `record FeatureValues(Double min, Double max, Double mean, Double sum, Double timeAboveMin, int sampleCount, double expectedCount, double completeness, String quality)`.
  - `FeatureMath.compute(List<Sample> samples, ChannelSpec spec, double expectedCount, double minCompleteness) -> FeatureValues`:
    usable = non-null samples; `completeness = min(1, usable / expectedCount)`; below `minCompleteness` → quality
    `missing` and all value fields null; otherwise only the aggregations listed in `spec.agg` are filled;
    `timeAboveMin = count(value > threshold) * sampleIntervalS / 60`. `expectedCount <= 0` → quality `missing`.
  - `AggregationService.runOnce() -> int` (features written). Each pass:
    (a) every hour that closed since `last_hour_end`, for every attachment active in it;
    (b) every hour and farm-local day touched by readings with `received_at > last_received_at` (late data);
    (c) every farm-local day that closed in the farm timezone since the last pass.
    Samples are attributed to the attachment valid at each reading's `ts`. `expectedCount` = Σ over attached devices
    of (overlap seconds / `sample_interval_s`). A new feature row is written only when the computed values differ
    from the current row (new `revision`, old `is_current = false`). For each changed **daily** feature, enqueue a
    `late_data` job for every `consumersOf(channel)` module with the subject's farm-local date. Advances
    `aggregation_state` at the end. `@Scheduled(fixedDelayString = "PT5M")` when jobs are enabled.

- [ ] **Step 1: Write failing tests**

```java
// FeatureMathTest
@Test void fullHour_measured()                 // 12 samples @300 s of 10..21 -> min 10, max 21, mean 15.5, completeness 1.0
@Test void sparseHour_isMissing_notZero()      // 9/12 samples, min 0.8 -> quality missing, mean null
@Test void sumOnlyWhenRequested()              // spec.agg {sum} -> min/max/mean null, sum set
@Test void timeAboveThreshold()                // 4 of 12 above 50 @300 s -> 20.0 min
@Test void missingSamplesLowerCompleteness()   // 12 samples, 3 null -> completeness 0.75 -> missing
// AggregationTest (DB)
@Test void hourAndDay_featuresWritten()
@Test void dailyFeature_usesFarmTimezone()               // Review Focus 2: reading 2026-03-01T16:30Z (23:30 Jakarta) counts in day 2026-03-01
@Test void readingsFollowAttachmentAtTimestamp()          // Review Focus 3: device moves zone A -> B at 12:00; morning samples in A's feature, afternoon in B's
@Test void silentSensor_producesMissingFeature()          // attached, 0 readings -> feature quality missing, completeness 0
@Test void lateReadings_createNewRevision_andEnqueueConsumers()  // register test descriptor consuming soil_moisture_mm; late batch -> revision 2 current, 1 late_data job
@Test void unchangedRecompute_writesNothing()
```

- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement (DB tests register the extra descriptor via a `@TestConfiguration` `ModuleDescriptor` bean).
- [ ] **Step 4:** Run the full suite with env. Expected: PASS.
- [ ] **Step 5:** Commit `F1 telemetry aggregation`.

---

### Task 13: Simulator core (pure, deterministic)

**Files:**
- Create: `simulator/ScenarioSpec.java`, `simulator/ScenarioLoader.java`, `simulator/SimReading.java`,
  `simulator/Simulation.java`, `simulator/generators/{WeatherGenerator,SoilProbeGenerator,FlowMeterGenerator}.java`
- Create: `backend/src/main/resources/sim/scenarios/{normal_week,heatwave,clogged_line,pipe_burst,battery_drain,sensor_silent,sensor_bias,late_data}.yaml`
- Test: `simulator/SimulationTest.java` (unit)

**Interfaces:**
- Produces:
  - `record SimReading(String deviceSerial, String channel, Instant ts, Double value, String unit, int seq, Instant deliverAt)`
  - `ScenarioSpec` (YAML-mapped): `name`, `seed` (long), `start` (ISO date), `days` (int), `timezone`,
    `devices: [{serial, key, type: WEATHER_STATION|SOIL_PROBE|FLOW_METER, params: map}]`,
    `events: [{type: heatwave|clog|burst|silence|bias|battery_drain|late, device, from, to, magnitude}]`.
  - `ScenarioLoader.load(String classpathOrFile) -> ScenarioSpec`; unknown event type or device → `IllegalArgumentException`.
  - `Simulation.run(ScenarioSpec s) -> List<SimReading>` sorted by `(deliverAt, deviceSerial, channel, ts)`;
    uses only `SplittableRandom(seed)`, no wall clock. Units match the seeded device-type channels exactly.
  - Generator behaviour (parameters with defaults in `params`):
    - Weather: `temp_c` diurnal sine, min at 06:00 local (`t_min`, default 23), max at 14:00 (`t_max`, default 32),
      noise σ 0.3; `rh_pct` inverse of temperature (95 at min, 60 at max) clamped to 0..100; rain events with
      daily probability `rain_p` (0.3), 1–3 h long, 0.1–5 mm per 5 min; `leaf_wetness_pct` 90 when raining or RH > 90,
      else 10; `heatwave` adds `magnitude` °C to `temp_c` inside the window.
    - Soil probe: `soil_moisture_mm` starts at `m0` (120), loses `et_mm_day` (5) spread over daylight hours, gains
      0.8 × the weather rain of the scenario's first weather station, clamped to 0..`fc` (150); noise σ 0.5;
      `bias` adds `magnitude` mm inside the window.
    - Flow meter: irrigation windows from `schedule` (list of `{start: "HH:mm", minutes}`), `expected_l_min`
      (100), `pressure_kpa` (250); `flow_l_min` = expected × (1 ± 2% noise) inside windows and 0 outside;
      `volume_l` = flow per minute; `clog` multiplies flow by (1 − magnitude) and pressure by (1 + magnitude);
      `burst` multiplies flow by (1 + magnitude) and pressure by (1 − magnitude).
    - All types: `battery_v` hourly, from 4.2 V losing 0.002 V/h (`battery_drain` multiplies the loss by
      `magnitude`); `silence` emits nothing for the device inside the window; `late` sets `deliverAt = to` for
      readings inside the window (otherwise `deliverAt = ts`).

- [ ] **Step 1: Write failing tests**

```java
@Test void sameSeed_sameOutput_differentSeed_differentOutput()
@Test void allScenarioFilesLoad()                         // the 8 YAML files load and run with no exception
@Test void unitsMatchDeviceTypeSeeds()                    // every SimReading unit equals the channel unit seeded in Task 9
@Test void clog_lowersFlowRaisesPressure_onlyInWindow()   // clogged_line: mean flow in window ≈ expected*(1-m) ±3%; outside unchanged
@Test void burst_raisesFlowLowersPressure()
@Test void silence_emitsNothingInWindow()
@Test void bias_offsetsSoilMoisture()                     // mean delta in window ≈ magnitude ±0.5
@Test void late_deliversWindowAtItsEnd()
@Test void heatwave_raisesDailyMax()
@Test void valuesAlwaysFinite_andInRange()                // no NaN/∞; every value inside its channel [min,max]
```

- [ ] **Step 2:** Run `"$MVN" -q -B test -Dtest=SimulationTest`. Expected: FAIL.
- [ ] **Step 3:** Implement generators and the 8 scenario files. They use serials `SIM-WS-01`, `SIM-SP-CORN-01` and
  `SIM-FM-LA-01`, the keys from Task 14's dev seed, and start on 2026-03-01 in Asia/Jakarta.
- [ ] **Step 4:** Re-run. Expected: PASS.
- [ ] **Step 5:** Commit `F1 simulator core and scenarios`.

---

### Task 14: Simulator runner, CSV replay, dev seed, end-to-end

**Files:**
- Create: `simulator/IngestSink.java`, `simulator/HttpIngestSink.java`, `simulator/SimulatorMain.java`, `simulator/CsvReplay.java`,
  `supabase/seed/002_iot_dev_seed.sql`, `backend/src/test/resources/sim/replay_sample.csv`
- Test: `simulator/SimulatorE2ETest.java` (DB-gated)

**Interfaces:**
- Consumes: `Simulation.run`, `ScenarioLoader.load`, `/api/v1/ingest` contract from Task 11.
- Produces:
  - `interface IngestSink { IngestResultDto send(String serial, String key, List<SimReading> batch); }` and
    `record IngestResultDto(int accepted, int duplicates, List<Map<String,Object>> rejected)`.
  - `HttpIngestSink(URI ingestUrl)` implements it with `java.net.http.HttpClient` + Jackson; a 5xx is retried up to
    3 times with the **same** batch.
  - `SimulatorMain.main(String[] args)`: plain Java, **no Spring context** (the app's MyBatis wiring needs a database
    at startup, the simulator must not). Args: `--scenario=<classpath or file>`, `--ingest-url=` (default
    `http://localhost:8080/api/v1/ingest`), `--mode=fast|realtime`, `--replay=<csv>` (keys still come from the
    scenario's devices). Sends in `deliverAt` order, batches of at most 500 per device; `realtime` sleeps until each
    `deliverAt` relative to the scenario start. Prints accepted/duplicates/rejected per batch; exits 1 if anything
    was rejected. Static `run(ScenarioSpec, IngestSink, Mode)` holds the logic so tests can call it.
  - pom: add `exec-maven-plugin` (3.5.0) so it runs with `mvn exec:java`.
  - `CsvReplay.read(Path csv) -> List<SimReading>`; header `device_serial,channel,ts,value,unit,seq`; empty `value`
    → null.
  - Dev seed `002_iot_dev_seed.sql` (repeatable, local only): devices `SIM-WS-01` (WEATHER_STATION, attached to
    zone Z-CORN-01), `SIM-SP-CORN-01` (SOIL_PROBE, zone Z-CORN-01), `SIM-FM-LA-01` (FLOW_METER, irrigation_line L-A,
    `line_meter`), all `is_simulated = true`, attachments from `2026-03-01T00:00+07`, keys
    `bk_dev_sim_ws_01`, `bk_dev_sim_sp_corn_01`, `bk_dev_sim_fm_la_01` stored as SHA-256 hex.

- [ ] **Step 1: Write failing tests** (the test implements `IngestSink` with MockMvc and calls `SimulatorMain.run`)

```java
@Test void e2e_cloggedLine_showsInHourlyFeatures()            // run clogged_line, ingest, AggregationService.runOnce with clock at scenario end:
                                                               // hourly flow mean in clog window ≈ 100*(1-m) ±3%; pressure mean higher than outside
@Test void e2e_sensorSilent_dailyFeatureMissing()             // silent day -> soil_moisture daily feature quality missing
@Test void e2e_lateData_createsRevisionAfterFirstPass()       // late scenario: first pass then deliver late window, second pass -> revision 2 current
@Test void e2e_duplicateResend_doesNotChangeFeatures()        // Review Focus 4: send all twice -> duplicates == first accepted; features identical
@Test void csvReplay_matchesExpectedRows()                    // replay_sample.csv (10 rows, 1 empty value) -> 10 accepted, 1 stored missing
@Test void simulatorUsesOnlyTheIngestPath()                   // with a SecurityConfig-protected app: sending with a wrong key -> 401, nothing stored
```

- [ ] **Step 2:** `bash scripts/scratch-db.sh` (applies the new seed), run with env. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the full suite with env. Then smoke-run the real process against a running backend:
  `"$MVN" -q exec:java -Dexec.mainClass=com.bumi.agropastura.simulator.SimulatorMain -Dexec.args="--scenario=sim/scenarios/normal_week.yaml --mode=fast"`.
  Expected: exit code 0, every batch reports `rejected: []`.
- [ ] **Step 5:** Commit `F1 simulator runner, replay, dev seed, e2e`.

---

### Task 15: Devices screen

**Files:**
- Create: `frontend/src/components/DevicesPanel.tsx`, `frontend/src/components/DevicesPanel.test.tsx`
- Modify: `frontend/src/types/api.ts` (`Device`, `Attachment`), `frontend/src/api/client.ts` (`devices(farmId)`),
  `frontend/src/App.tsx` (header toggle "Zones | Devices"; Devices shows one panel per visible farm),
  `ContractTest` (pairs `Device` ↔ `DeviceDto`, `Attachment` ↔ `AttachmentDto`)

**Interfaces:**
- Consumes: `GET /farms/{farmId}/devices` → `DeviceDto[]`.
- Produces: `DevicesPanel({ devices, now }: { devices: Device[]; now: Date })`. Each row shows serial, type,
  attachment target, last seen as relative time, battery V or `—`, a `simulated` badge, and a `stale` badge when
  `now - lastSeenAt` > 30 min or `lastSeenAt` is null. Health logic beyond this belongs to F3.

- [ ] **Step 1: Write failing tests**

```tsx
it('shows a simulated badge and the attachment')
it('marks a device stale when last seen > 30 min ago or never')
it('shows — for unknown battery, never 0 or NaN')
```

- [ ] **Step 2:** `npm test`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `npm test && npx tsc -b && npx vite build`; backend `ContractTest`. Expected: PASS.
- [ ] **Step 5:** Commit `F1 devices screen`.

---

## Done when

- `bash scripts/scratch-db.sh && source scripts/scratch-db.env && "$MVN" -B test` in `backend/` is green with 0 skipped.
- `npm test && npx tsc -b && npx vite build` in `frontend/` is green.
- Running the backend plus the simulator (`normal_week`, `fast`) produces hourly and daily features for
  Z-CORN-01 and line L-A, and the Devices screen shows three simulated devices as fresh.
