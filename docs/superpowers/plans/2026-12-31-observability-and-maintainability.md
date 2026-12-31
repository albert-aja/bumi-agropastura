# Observability & Maintainability Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** slice A (tasks 1 and 2) and slice B (tasks 3 and 4) are built and on `main` as of 31 December 2026, with migrations `126` and `127`. The route that closes a follow-up is `…/{visitId}/complete`, not `…/close` as written below. Task 5 (file splits) is open and runs only when one of those files is next changed.

**Goal:** Make a failed request traceable to its log lines, make a silently failing worker visible, show veterinary follow-ups that are due, and split five oversized files safely when each is next changed.

**Architecture:** A servlet filter gives every request an ID, which goes into the log context, a response header, and error bodies. Spring already reports every `@Scheduled` run to Micrometer, so one observation handler records all workers without touching each one; workers that swallow failures report them with one static call. Vet follow-ups are calculated from `current_vet_visits` plus a small append-only table of manual closures, and feed a web list and an hourly alert sweep modelled on `VaccinationAlerts`.

**Tech Stack:** Spring Boot 3.3.5 (Spring 6.1.14, Micrometer), `JdbcTemplate`, PostgreSQL migrations, React + Vitest, Flutter.

**Spec:** the three items under "Observability & Maintainability" in [about_project.md §4.2](../../../about_project.md#s-4-2). The decisions below complete that spec.

## What the code shows

| Item says | State on `main` |
|---|---|
| "log unexpected errors in `ApiExceptionHandler.java`" | **Partly done.** `unexpected()` already logs with a stack trace. Still silent: `storageFailure`, `responseStatus` with a 5xx status, and `integrity` (a database constraint that slipped past validation). |
| (not in the item) | `unexpected()` also catches Spring's own 404, 405, and 415 exceptions, so an unknown URL answers 500 and logs a false error. Task 1 fixes this, or the new logs would be noisy. |
| "add a request ID" | Nothing exists: no MDC use, no request ID header. |
| Failures in three named workers are only log lines | True, and wider: 18 places in 16 worker classes catch and log. `WeatherSyncService.java:88` and `OrgDigestService.java:158,200` swallow failures **below** the worker, so recording only at the three named lines would show a healthy weather worker while Open-Meteo is down. |
| `HealthService.java:47,325` stores an unused follow-up date | True. The web form saves it; no table, list, or alert shows it. Phones have no vet visit screen. |
| Split five files | 972 to 1,281 lines each. Two are being changed now: `CommercePanel.tsx` on `feat/contract-farming-kemitraan` (uncommitted) and `field_work_controller.dart` on `perf/sync-and-web-load` (unmerged). |

## Decisions

| # | Decision | Reason |
|---|---|---|
| 1 | The header is `X-Request-Id`. A client value is accepted only if it matches `[A-Za-z0-9-]{8,64}`; otherwise the server makes a UUID. | Free text in a log line allows forged log entries. |
| 2 | Error bodies carry `requestId`. The web shows it only for 5xx errors, as "Reference: …". | A 4xx message already tells the user what to fix. |
| 3 | Worker runs are kept in one table, `worker_runs`, with one row per worker, updated in place. | The last success must survive a restart. It is technical state like `aggregation_state`, not a business record, so it is not append-only. |
| 4 | A run in which any farm failed does **not** count as a success. | Otherwise one working farm hides nineteen failing ones. |
| 5 | Failures that a queue already records (`calc_jobs`, outbox, push deliveries, raster runs) are not reported again. | `OperationalMetrics` already counts them. |
| 6 | A worker is overdue after twice its own interval plus 10 minutes. The interval is read from Spring's task list. | No second list of schedules to maintain. |
| 7 | Worker health appears in `/actuator/health` details and `/actuator/metrics`. The overall status stays `UP`. There is no new screen. | Same rule as `OperationalHealthIndicator`: a failed worker must not take the API out of service. |
| 8 | Only the exception class name is stored, never its message. | Messages can contain personal data or SQL. The run ID leads to the full log line. |
| 9 | A follow-up closes when a later visit to the same animal or herd takes place no earlier than 3 days before the due date, or sets a follow-up date of its own. A supervisor or vet can also close it with a note. | An unrelated visit the next day must not hide it, and a follow-up handled by phone needs a way out. |
| 10 | Manual closing uses a new table, not a correction of the visit. | A correction would change the visit's ID and break links from `lvs_care_cases.vet_visit_id`. Voiding would delete a true record. |
| 11 | Overdue and next-14-day follow-ups are listed. The alert is `WARNING` and is raised on the due date. | 14 days matches the vaccination list. |
| 12 | Follow-ups for animals that are sold, dead, or culled are left out. | Nothing is left to visit. |
| 13 | File splits are pure moves in their own commits, done just before the next change to that file. No split starts now. | Required by the item. A split now would conflict with two open branches. |

## Global Constraints

- Every user-facing string goes in `frontend/src/i18n/en.ts` and `id.ts`, or `mobile/lib/l10n/app_en.arb` and `app_id.arb`, with full EN/ID key parity.
- Migrations take the next free number at merge time (`124` is the last on `main`; `125` is used on `feat/care-cues`) and end with `call public.apply_api_policies();`.
- New farm tables are append-only (`forbid_mutation()`), have row-level security, and get rows in `supabase/seed/099_full_demo_dev_seed.sql`.
- `spring.task.scheduling.pool.size` must equal the number of `@Scheduled` methods (`ApplicationConfigTest`). It is 22 today; Task 4 makes it 23.
- Advisory only: no text names a diagnosis or a dose.
- Regenerate `docs/api/openapi.json` after every endpoint or DTO change.
- When a part ships, update `about_project.md`: describe it in Part 2, update Part 1 (migrations, worker count), and delete its §4.2 item. Keep the file-split item until all five files are split, and remove each file name as it is done.
- Tests: `mvn test -Dtest=<Class>` in `backend/`; `npx vitest run <file>` in `frontend/`; `flutter test <file>` in `mobile/`. `*ApiTest` classes need `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER`, and `BUMI_IT_DB_PASSWORD`, and are skipped without them. Report skipped tests as skipped.

## Review Focus

1. The database is down while a worker finishes: recording fails quietly with a log line and never breaks the worker (Task 2).
2. A client sends a request ID with a line break or 5,000 characters: it is replaced, not logged (Task 1).
3. A visit is voided or corrected: its follow-up disappears, and the corrected date counts (Task 3).
4. The farm is in `Asia/Jayapura` (UTC+9): a follow-up becomes due at local midnight (Task 3).
5. The `health_biosecurity` module is turned off while an alert is open: the alert resolves at the next sweep (Task 4).

## Order

| Slice | Tasks | Branch |
|---|---|---|
| A. Request tracing and worker health | 1, 2 | `feat/request-and-worker-tracing` |
| B. Vet follow-ups | 3, 4 | `feat/vet-follow-ups` |
| C. File splits | 5 | none of its own; runs inside the next change to each file |

A and B do not depend on each other. If both are open, whichever merges second takes the next migration number and regenerates `openapi.json`.

---

### Task 1: Request ID and error logging

**Files:**
- Create: `backend/src/main/java/com/bumi/agropastura/ops/RequestIdFilter.java`
- Create: `backend/src/main/java/com/bumi/agropastura/controller/RequestIdAdvice.java`
- Modify: `controller/ApiExceptionHandler.java`, `security/SecurityConfig.java:108`, `security/RateLimitFilter.java:55`, `iot/ingest/IngestBodyLimitFilter.java:38` (all under the same package root), `backend/src/main/resources/application.yml`
- Modify: `frontend/src/api/client.ts` (`ApiError`, `toApiError`), `frontend/src/i18n/en.ts`, `id.ts`
- Test: `backend/src/test/java/com/bumi/agropastura/ops/RequestIdFilterTest.java`, `controller/ApiExceptionHandlerTest.java`, `frontend/src/api/client.error.test.ts`

**Interfaces:**
- Produces: `RequestIdFilter.HEADER = "X-Request-Id"`, `RequestIdFilter.MDC_KEY = "requestId"`, `static String RequestIdFilter.current()` (null outside a request). Task 2 writes the same MDC key for worker runs.

- [ ] **Step 1: Write the failing server tests**

`RequestIdFilterTest` uses `MockHttpServletRequest`, `MockHttpServletResponse`, and a chain that captures `MDC.get("requestId")`:

```java
@Test void makesAnId_putsItInMdcAndHeader_andClearsMdc()   // captured id equals the header; MDC is null afterwards
@Test void keepsAValidClientId()                            // "phone-1234abcd" is returned unchanged
@Test void replacesUnsafeClientIds()                        // "short", "a".repeat(65), "abc\ndef12345" are replaced by a UUID
@Test void clearsMdcWhenTheChainThrows()
```

In `ApiExceptionHandlerTest`, build `MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ApiExceptionHandler(), new RequestIdAdvice()).addFilters(new RequestIdFilter())` around a small test controller:

```java
@Test void errorBodyCarriesTheRequestIdOfTheHeader()        // $.requestId equals the X-Request-Id response header
@Test void wrongMethodIs405_notAnInternalError()            // POST to a GET route: 405, code "HTTP_405"
@Test void serverSideFailuresAreLogged()                    // OutputCaptureExtension: a storage failure with 5xx, ResponseStatusException(503),
                                                            // and DataIntegrityViolationException each write one log line
@Test void clientErrorsAreNotLogged()                       // ResponseStatusException(404) writes none
```

- [ ] **Step 2: Run them and see them fail**

Run: `mvn test -Dtest=RequestIdFilterTest,ApiExceptionHandlerTest`
Expected: compilation failure for the missing classes.

- [ ] **Step 3: Implement the filter and the advice**

`RequestIdFilter extends OncePerRequestFilter`, `@Component`, `@Order(Ordered.HIGHEST_PRECEDENCE)`, so it also covers security refusals and the slow-request log. It sets the response header before calling the chain and removes the MDC key in `finally`.

`RequestIdAdvice implements ResponseBodyAdvice<Object>` (`@RestControllerAdvice`): when the body is a `ProblemDetail` and `RequestIdFilter.current()` is not null, it sets property `requestId`.

- [ ] **Step 4: Complete the exception handler**

- `unexpected(Exception e)`: if `e instanceof org.springframework.web.ErrorResponse r`, answer with `r.getStatusCode()`, that status's reason phrase, and `codeForStatus(...)`. Log only when the status is 5xx. All other exceptions behave as today.
- `responseStatus` and `storageFailure`: `log.error` with the exception when the status is 5xx.
- `integrity`: `log.warn` with the exception. The response text stays the same.

- [ ] **Step 5: Cover the remaining responses and the log format**

- Add `requestId` to the two hand-written JSON bodies (429 and 413).
- Add `X-Request-Id` to `setExposedHeaders`.
- In `application.yml`, set `logging.pattern.correlation: "[%X{requestId:-}] "`.

- [ ] **Step 6: Run the server tests**

Run: `mvn test -Dtest=RequestIdFilterTest,ApiExceptionHandlerTest,RateLimitFilterTest`
Expected: PASS.

- [ ] **Step 7: Web test, then code**

```ts
it('adds the reference to a 5xx message', ...)   // body { code: 'INTERNAL_ERROR', requestId: 'req-12345678' }, status 500
                                                 // → error.requestId === 'req-12345678' and message contains 'req-12345678'
it('keeps a 4xx message unchanged', ...)         // requestId is set, message does not contain it
it('works without a requestId', ...)
```

`ApiError` gets a fourth optional argument, `requestId?: string`. New key `apiError.reference`: EN `Reference: {id}`, ID `Referensi: {id}`.

Run: `npx vitest run src/api/client.error.test.ts`, then `npx tsc --noEmit`
Expected: PASS, no type errors.

- [ ] **Step 8: Commit**

`git commit -m "feat(api): trace each request with an ID in logs and error responses"`

---

### Task 2: Worker health

**Files:**
- Create: `supabase/migrations/<next>_worker_runs.sql`
- Create in `backend/src/main/java/com/bumi/agropastura/ops/`: `WorkerRun.java`, `WorkerRunHandler.java`, `WorkerRunStore.java`, `WorkerHealth.java`
- Modify: `ops/OperationalHealthIndicator.java` and the workers in Step 5
- Test: `ops/WorkerRunHandlerTest.java`, `ops/WorkerHealthTest.java`, `ops/WorkerRunStoreApiTest.java`

**Interfaces:**
- Consumes: `RequestIdFilter.MDC_KEY` from Task 1.
- Produces:
  - `static void WorkerRun.failed(Throwable t)`: counts a swallowed failure in the current run; does nothing outside a run.
  - `record WorkerStatus(String worker, String state, Instant lastSuccessAt, Instant lastFailureAt, String lastError, int failedItems)`, with `state` one of `OK`, `FAILING`, `OVERDUE`, `WAITING`.
  - `List<WorkerStatus> WorkerHealth.statuses()`

- [ ] **Step 1: Write the migration**

```sql
create table worker_runs (
    worker           text primary key,          -- e.g. WeatherSyncWorker.scheduledForecasts
    last_started_at  timestamptz not null,
    last_success_at  timestamptz,
    last_failure_at  timestamptz,
    last_error       text,                      -- exception class name only
    last_run_id      text,                      -- the ID printed in the log lines of that run
    failed_items     int not null default 0 check (failed_items >= 0)
);
alter table worker_runs enable row level security;   -- no policy: only the server reads it
call public.apply_api_policies();
```

- [ ] **Step 2: Write the failing unit tests**

`WorkerRunHandlerTest` runs a real `ScheduledMethodRunnable` with an `ObservationRegistry` that holds the handler, and a mocked `WorkerRunStore`:

```java
@Test void normalRunIsASuccess()
@Test void escapedExceptionIsAFailure()                     // error "IllegalStateException", failedItems 1
@Test void swallowedFailuresMakeTheRunAFailure()            // the method calls WorkerRun.failed twice → failedItems 2, no success
@Test void aFailureDoesNotLeakIntoTheNextRunOnTheSameThread()
@Test void storeFailureNeverReachesTheWorker()              // store throws → run() returns normally
@Test void fastWorkersWriteAtMostOncePerMinute_butAChangeOfOutcomeIsWrittenAtOnce()
@Test void logLinesOfARunCarryItsRunId()                    // MDC value starts with "job-" during the run and is null after it
```

`WorkerHealthTest` uses a fixed clock:

```java
@Test void overdueAfterTwiceTheIntervalPlusTenMinutes()     // 15-minute cron: 40 min → OK, 41 min → OVERDUE
@Test void failingWhenTheLastFailureIsNewerThanTheLastSuccess()
@Test void waitingWhenTheWorkerHasNoRowYet()
```

- [ ] **Step 3: Run them and see them fail**

Run: `mvn test -Dtest=WorkerRunHandlerTest,WorkerHealthTest`
Expected: compilation failure.

- [ ] **Step 4: Implement**

- `WorkerRunHandler implements ObservationHandler<ScheduledTaskObservationContext>` as a `@Component`. Spring Boot registers it and already connects scheduled tasks to the registry (`ScheduledTasksObservabilityAutoConfiguration`). The worker name is `method.getDeclaringClass().getSimpleName() + "." + method.getName()`. `onStart` opens a thread-local run and sets the MDC key to `job-` plus 8 random characters. `onStop` closes both and stores the outcome.
- `WorkerRunStore.save(...)` is one `insert ... on conflict (worker) do update`. A failure leaves `last_success_at` unchanged. A success leaves `last_failure_at` and `last_error` unchanged and sets `failed_items` to 0.
- `WorkerHealth` reads the table with a 30-second cache and takes intervals from `ScheduledTaskHolder`: `IntervalTask.getIntervalDuration()`, or for a `CronTask` the gap between its next two run times. It registers two gauges per worker: `bumi.worker.seconds_since_success` (`-1` if there was none) and `bumi.worker.failing` (0 or 1). If the holder is missing or empty (workers are switched off), it returns an empty list.

- [ ] **Step 5: Report swallowed failures**

Add `WorkerRun.failed(e);` next to the existing log line in each `catch`. Constructors do not change.

| File | Catch at line |
|---|---|
| `company/OrgDigestScheduler` | 23 |
| `company/OrgDigestService` | 158, 200 |
| `fertilizer/FertilizerExpiryAlerts` | 108 |
| `fertilizer/NutrientPlanAlerts` | 84 |
| `fire/FireSyncWorker` | 44, 60 |
| `fire/HotspotSyncService` | 78 |
| `gis/service/SatelliteWorker`, `TerrainWorker` | 63 (dispatch only) |
| `iot/PaddockAlarmService` | 121 |
| `iot/agg/AggregationService` | 194, 201 |
| `livestock/vaccine/VaccinationAlerts` | 83 |
| `manure/BiogasDropAlerts` | 78 |
| `platform/jobs/FaunaScheduler`, `FieldModuleScheduler`, `NightlyScheduler`, `TelemetryAnalyticsScheduler` | 56, 73, 63, 79 |
| `platform/jobs/JobWorker` | 102 |
| `weather/WeatherSyncService` | 88, 180 |
| `weather/WeatherSyncWorker` | 57 |

Do not add it to `OutboxDispatcher:84`, `DeliveryWorker:84`, `JobWorker:83`, or the raster run catches (decision 5). `WeatherSyncService`, `HotspotSyncService`, and `OrgDigestService` also run from web requests; there the call does nothing.

In `OrgDigestScheduler`, also pass the exception itself to `log.warn`, so its stack trace is kept.

- [ ] **Step 6: Show it in the health details**

`OperationalHealthIndicator` adds `workers`: one entry per `WorkerStatus`, and `workerStatus`: `degraded` if any worker is `FAILING` or `OVERDUE`, otherwise `ok`. The health status stays `UP`.

- [ ] **Step 7: Run the tests**

Run: `mvn test -Dtest=WorkerRunHandlerTest,WorkerHealthTest,OperationalMetricsTest,ApplicationConfigTest`
Expected: PASS, pool size still 22.

Run with a database: `mvn test -Dtest=WorkerRunStoreApiTest` (`failureKeepsTheLastSuccess`, `successClearsFailedItems`)
Expected: PASS, or reported as skipped.

- [ ] **Step 8: Check it on a running server**

Start the server with workers on and `BUMI_OPEN_METEO_URL=http://127.0.0.1:1/v1/forecast`. After about a minute, call `/actuator/health` with a valid token.
Expected: `WeatherSyncWorker.scheduledForecasts` is `FAILING`, `JobWorker.scheduled` is `OK`, and the log lines of the failed run show its `job-…` ID.

- [ ] **Step 9: Seed, document, commit**

`worker_runs` needs no demo rows because running workers fill it; add a one-line comment to `099_full_demo_dev_seed.sql` that says so.

`git commit -m "feat(ops): record the last success and failure of every background worker"`

---

### Task 3: Vet follow-up list

**Files:**
- Create: `supabase/migrations/<next>_vet_follow_up_closures.sql`
- Create: `backend/src/main/java/com/bumi/agropastura/health/VetFollowUpService.java`
- Modify: `health/HealthDtos.java`, `health/HealthController.java`
- Create: `frontend/src/components/VetFollowUps.tsx`
- Modify: `frontend/src/components/VetVisitsSection.tsx`, `frontend/src/api/client.ts`, `frontend/src/types/api.ts`, `frontend/src/i18n/en.ts`, `id.ts`, `supabase/seed/099_full_demo_dev_seed.sql`
- Test: `backend/src/test/java/com/bumi/agropastura/health/VetFollowUpApiTest.java`, `frontend/src/components/VetFollowUps.test.tsx`

**Interfaces:**
- Produces:
  - `record VetFollowUpDto(UUID visitId, UUID groupId, String groupCode, UUID animalId, String animalTag, LocalDate visitDate, LocalDate followUpDate, int daysOverdue, String vetName, String reason, String advisoryNote)`; `daysOverdue` is negative before the due date.
  - `List<VetFollowUpDto> VetFollowUpService.open(UUID farmId, LocalDate today, int horizonDays)`
  - `LocalDate VetFollowUpService.today(UUID farmId)` in the farm's time zone
  - `GET /farms/{farmId}/health/vet-follow-ups`: same access rule as `GET /vet-visits`
  - `POST /farms/{farmId}/health/vet-follow-ups/{visitId}/close` with `VetFollowUpCloseRequest(@NotNull UUID id, @NotBlank @Size(max = 500) String note)`: same access rule as `POST /vet-visits`, with an idempotency key

- [ ] **Step 1: Write the migration**

```sql
create table vet_follow_up_closures (
    id         uuid primary key,
    farm_id    uuid not null references farms(id),
    visit_id   uuid not null unique references vet_visits(id),
    note       text not null check (length(btrim(note)) between 1 and 500),
    closed_by  uuid not null,
    created_at timestamptz not null default now()
);
create index ix_vet_visits_follow_up on vet_visits (farm_id, follow_up_date) where follow_up_date is not null;
```

Add the `forbid_mutation()` trigger, row-level security, and a select policy for `field_operator`, as `061` does for `vet_visits`. The service checks that the visit belongs to the farm. End with `call public.apply_api_policies();`.

- [ ] **Step 2: Write the failing server tests**

`VetFollowUpApiTest` follows the setup of `CareCaseApiTest`:

```java
@Test void listsOverdueAndNextFourteenDays_oldestFirst()    // due today-3, today+14 are in; today+15 is out
@Test void laterVisitNearTheDueDateClosesIt()               // visit on due-3 closes; visit on due-4 without a follow-up date does not
@Test void earlierVisitWithItsOwnFollowUpReplacesIt()       // only the new date is listed
@Test void visitToAnotherAnimalOfTheHerdDoesNotCloseIt()
@Test void voidedVisitIsGone_andACorrectedDateCounts()
@Test void soldAnimalIsLeftOut()
@Test void closingNeedsANote_andIsRefusedTwice()            // blank → 400; second close with another key → 409
@Test void fieldOperatorCanReadButNotClose()                // 200, then 403
@Test void visitOfAnotherFarmCannotBeClosed()               // 403
@Test void dueDateFollowsTheFarmTimeZone()                  // Asia/Jayapura
```

- [ ] **Step 3: Run and see them fail**

Run: `mvn test -Dtest=VetFollowUpApiTest`
Expected: FAIL (404), or skipped without a database. If skipped, start one before going on: these rules live in SQL.

- [ ] **Step 4: Implement the service and endpoints**

A follow-up is open when this holds:

```sql
from current_vet_visits v
left join lvs_animals a on a.id = v.animal_id
where v.farm_id = ? and v.follow_up_date is not null and v.follow_up_date <= ?   -- today + horizon
  and (a.id is null or a.status = 'active')
  and not exists (select 1 from vet_follow_up_closures c where c.visit_id = v.id)
  and not exists (
      select 1 from current_vet_visits n
       where n.farm_id = v.farm_id
         and n.observed_at > v.observed_at
         and n.animal_id is not distinct from v.animal_id
         and (v.animal_id is not null or n.group_id is not distinct from v.group_id)
         and (n.follow_up_date is not null or n.visit_date >= v.follow_up_date - 3))
order by v.follow_up_date, v.id
```

- [ ] **Step 5: Run the server tests**

Run: `mvn test -Dtest=VetFollowUpApiTest,HealthAuditApiTest,CareCaseApiTest`
Expected: PASS.

- [ ] **Step 6: Web test, then code**

`VetFollowUpsView({ locale, rows, canManage, onClose })` is a table card above the visit form in `VetVisitsSection`. It shows herd or animal tag, due date, vet, reason, and advice, with a red "Overdue by {n} days" or amber "Due in {n} days" / "Due today" badge. "Mark as done" asks for the note.

```tsx
it('shows overdue, today, and upcoming badges in both languages', ...)   // daysOverdue 3, 0, -5
it('hides "Mark as done" from people who cannot manage', ...)
it('shows an empty text when nothing is due', ...)
```

The list reloads after a visit is saved, voided, or closed. In the visit table, add a "Follow-up date" column (existing key `health.followUpDate`), and add `followUpDate` to the CSV export. New keys in both languages: `health.followUps`, `health.followUpsEmpty`, `health.followUpOverdue`, `health.followUpToday`, `health.followUpIn`, `health.followUpClose`, `health.followUpCloseNote`.

Run: `npx vitest run src/components/VetFollowUps.test.tsx src/components/HealthRecords.test.tsx`, then `npx tsc --noEmit`
Expected: PASS.

- [ ] **Step 7: Seed, OpenAPI, commit**

Seed three vet visits on the demo farm: one follow-up overdue by 2 days, one due in 5 days, and one closed with a note. Use dates relative to `current_date`. Regenerate `openapi.json`.

`git commit -m "feat(health): list veterinary follow-ups that are due"`

---

### Task 4: Vet follow-up alert

**Files:**
- Create: `backend/src/main/java/com/bumi/agropastura/health/VetFollowUpAlerts.java`
- Modify: `backend/src/main/resources/application.yml` (pool size 23 and the comment that lists the workers)
- Modify: `frontend/src/lib/format.ts:88`, `frontend/src/lib/alertPlaybooks.ts`, `frontend/src/i18n/en.ts`, `id.ts`
- Modify: `mobile/lib/features/alerts/alert_text.dart:39,249`, `mobile/lib/core/theme/enum_formatter.dart:131`, `mobile/lib/l10n/app_en.arb`, `app_id.arb`
- Test: `backend/src/test/java/com/bumi/agropastura/health/VetFollowUpAlertsApiTest.java`, `frontend/src/lib/alertPlaybooks.test.ts`, `mobile/test/alerts_role_widget_test.dart`

**Interfaces:**
- Consumes: `VetFollowUpService.open(farmId, today, 0)` and `today(farmId)` from Task 3; `WorkerRun.failed(Throwable)` from Task 2 if slice A is merged, otherwise the second branch to merge adds the call.
- Produces: alert code `VET_FOLLOW_UP_DUE`, one alert per visit, dedup key `farmId:VET_FOLLOW_UP_DUE:visitId`, details `target`, `followUpDate`, `reason`, `visitId`.

- [ ] **Step 1: Write the failing test**

```java
@Test void raisesOneWarningOnTheDueDate_andNotBefore()
@Test void runningTwiceKeepsOneAlert()
@Test void resolvesWhenTheFollowUpIsClosedOrVisited()
@Test void resolvesWhenTheModuleIsTurnedOff()
@Test void oneBrokenFarmDoesNotStopTheOthers()
```

- [ ] **Step 2: Implement**

Follow the structure of `VaccinationAlerts`: `@Scheduled(cron = "0 50 * * * *")`, one transaction per farm, and `AlertLifecycle.plan` with `AlertPlanApplier`. The herd locks are not needed. Check farms that have a visit with a follow-up date **or** a live `VET_FOLLOW_UP_DUE` alert. When `health_biosecurity` is off for the organization, plan with an empty list so live alerts resolve. `target` is the animal tag, else the herd code, else `null`.

- [ ] **Step 3: Add the texts**

| Key | English | Indonesian |
|---|---|---|
| Title | Vet follow-up due | Tindak lanjut dokter hewan jatuh tempo |
| Message | Follow-up for {target} was due on {followUpDate}: {reason}. | Tindak lanjut untuk {target} jatuh tempo pada {followUpDate}: {reason}. |
| Message without a target | A vet follow-up was due on {followUpDate}: {reason}. | Tindak lanjut dokter hewan jatuh tempo pada {followUpDate}: {reason}. |

Playbook steps (web), in both languages: check the last visit's advice; contact the veterinarian and agree on a date; record the new visit or mark the follow-up as done.

- [ ] **Step 4: Run the tests**

These do not depend on each other, so run them side by side:
- `mvn test -Dtest=VetFollowUpAlertsApiTest,ApplicationConfigTest`
- `npx vitest run src/lib/alertPlaybooks.test.ts src/components/AlertsPanel.test.tsx`
- `flutter gen-l10n`, then `flutter test test/alerts_role_widget_test.dart`

Expected: PASS, pool size 23.

- [ ] **Step 5: Commit**

`git commit -m "feat(health): raise an alert when a veterinary follow-up is due"`

---

### Task 5: Split oversized files, one at a time

**Done:** all five files are split. `CommerceService`, `FinanceService`, and `farm_map_screen.dart` were split on 31 December 2026; `CommercePanel.tsx` and `field_work_controller.dart` were split on `feat/care-cues`. Two points differ from the table below. The queue and submit methods are a mixin (`FieldWorkActions`), not an extension, because test fakes replace some of them and an extension method cannot be replaced; the sync body is a second mixin (`FieldWorkSync`). Each commerce tab stays mounted while another tab shows, so typed form values are kept; the busy flag and idempotency keys are shared through `formContext.ts`.

Each row runs **only** when its trigger is met. It is not one block of work.

| File (lines) | Trigger | New files | What stays |
|---|---|---|---|
| `frontend/src/components/CommercePanel.tsx` (1,242) | first change after `feat/contract-farming-kemitraan` merges | `frontend/src/components/commerce/`: `commerceMath.ts` (pure helpers and `OrderLineDraft`), `ContactsTab.tsx`, `OrdersTab.tsx`, `WeighbridgeTab.tsx`, `InvoicesTab.tsx`, `ExportsTab.tsx`. Each tab owns its form state and submit functions. | data loading, tab choice, summary; re-exports the names used by `CommercePanel.test.tsx` |
| `backend/.../commerce/CommerceService.java` (1,037) | next change; the Kemitraan branch changes `CommerceDtos`, so check it first | `CommerceMath` (static validators), `CounterpartyService` (counterparties, contracts, quotes), `OrderDispatchService` (orders, weighbridge, dispatch), `InvoiceExportService` (invoices, exports), `CommerceRows` (row mappers and `require…` checks, package-private) | `CommerceService` as a thin facade, so `CommerceController` and `Wave1bDbIntegrationTest` do not change. `CommerceMathTest` points to `CommerceMath`. |
| `backend/.../finance/FinanceService.java` (972) | next change | `FinanceLedgerService` (allocation policy, expenses, income, budgets: lines 38–338), `FinanceMarginCalculator` (bundle, variance, allocation: lines 339–933) | `FinanceService` as a facade with the same public methods and the nested `FarmFinanceBundle` record, because `RoleDashboardService`, `CompanyAnalyticsService`, and a mock in `RoleDashboardOwnerBatchTest` use them |
| `mobile/lib/features/work/field_work_controller.dart` (1,281) | first change after `perf/sync-and-web-load` merges | `field_capture.dart` (`GpsFix`, `CapturedPhoto`, their providers), `field_work_state.dart` (`FieldWorkState`), `field_work_sync.dart` (body of `_syncOnce`), `field_work_actions.dart` (queue and submit methods as an extension) | the controller, `load`, `_enqueue`, the provider; it exports the new files, so its 69 importers do not change |
| `mobile/lib/features/map/farm_map_screen.dart` (1,257) | next change | `map_drawing.dart` (color expressions, `_pinPng`, `_emojiPng`, feature enrichment), `map_layer_sheet.dart` (`_openLayerSheet`), `map_feature_detail.dart` (`_buildFeatureRow`, `_buildDetail`, `_DetailMetric`) | the screen and its map controller state |

Steps for each file:

- [ ] **Step 1:** Run the tests that cover the file and note the result.
- [ ] **Step 2:** Move the code without changing any behavior, name, query, or text. Widen `private` only where the move requires it.
- [ ] **Step 3:** For the two Java services, keep `@Transactional` on the public method that owns the write. A call inside the same class skips Spring's transaction, so check every moved method that used to be called through the bean.
- [ ] **Step 4:** Run the same tests plus the type check (`mvn test-compile`, `npx tsc --noEmit`, or `flutter analyze`). The results must match Step 1.
- [ ] **Step 5:** Check the move with `git diff --color-moved=dimmed-zebra`: only imports, visibility, and wiring may show as new.
- [ ] **Step 6:** Commit alone (`refactor: split <file> without behavior changes`), before the feature change that triggered it. Remove the file name from the §4.2 item.

Covering tests: `CommercePanel.test.tsx`; `CommerceMathTest` and `Wave1bDbIntegrationTest` (database); `RoleDashboardOwnerBatchTest` and the finance API tests (database); every phone test that imports the controller; `equipment_map_test.dart` and `map_offline_test.dart`.

---

## Not in this plan

- A worker health screen, or email or push when a worker fails. External alerting is a separate open item (`R8`).
- Sending request IDs from the phone, or showing them there.
- Locks for running more than one server (separate `P2` item).
- A vet visit screen on the phone. The alert reaches phones; closing a follow-up is done on the web.
