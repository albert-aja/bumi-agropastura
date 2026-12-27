# Vaccination (Part A) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Record PMK and LSD shots per animal or per head count, work out what is due, and show and alert on it, on web and phone.

**Architecture:** Each shot stays one `vaccination` row in the append-only `livestock_events` ledger, with a detail row and named animals beside it. One pure Java class (`VaccineRules`) works out every due state; the due list, the alerts and (in part B) trip warnings all call it through `VaccinationService.due`. The phone only caches and shows the server's list.

**Tech Stack:** Java 21, Spring Boot 3.3.5, `JdbcTemplate`, PostgreSQL 16; React 18, TypeScript, Vitest; Flutter, Riverpod, sqflite.

**Spec:** `docs/superpowers/specs/2026-12-26-vaccination-and-movement-design.md`, sections 4, 6, 7, 8. Part B (trips, papers, sale block) gets its own plan after this one lands, because it builds on the names made here.

## Status: built, in `main`, reviewed & linked to Part B

**All 9 tasks were built on 2026-12-26 and merged into `main` (`d4b6620`).** Reviewed on 2026-12-28 alongside Part B ([2026-12-26-movement-trips-part-b.md](2026-12-26-movement-trips-part-b.md)): `VaccinationService.liveShots` now merges prior-farm shots via `previous_id` in one extra query (deduplicated by `shotId:rootId`), `VaccinationService.lastShots` exposes newest live shots per disease for trips, and `HerdOnDay.requireAnimals` treats `transfer_out` with non-null `trip_id` as leaving the farm. The check boxes below were not ticked one by one, because every test step was dropped at the user's word ("skip tests", said three times). Where the text below differs from this section, this section is right. The feature is explained in `about_project.md` §2.72.

| Task | Commits |
|---|---|
| 1 Tables | `0a4e97d`, `94e8adb` |
| 2 Due rules | `5a1ef9d`, `e914533`, `94e8adb` |
| 3 Record shots | `d8d53f1`, `13ec2aa` |
| 4 Schedules and due list | `4be794d`, `0678f99` |
| 5 Alerts | `1ea4697`, `0678f99` |
| 6 and 7 Web | `6f990fe`, `5ebf0c8`, `aa56ee5` |
| 8 Phone | `b5ec7bf`, `c6c6b06`, `71490ca`, `88284cd` |
| 9 Docs, final review | `ce76a6a`, `0b94199`, `09e1514` (merge of `main`), `6d224ce` |

**Checked:** server compile, web type check and build, phone analyze (1 old notice), a review by reading per task, one final review.

**Never done**
- No test was run on the finished code. `VaccinationSchemaTest` has never been seen passing; `VaccineRules` has no tests.
- No query of this feature has run on a database, except that an early form of migration `050` was applied once to a scratch database.
- No web or phone screen was opened.
- `docs/api/openapi.json` lacks the 9 new routes, so `OpenApiTest` will fail.
- The scheduler pool (15 threads) does not count the new hourly job.

**Next step:** run migration `039` on a fresh test database and walk through: turn on PMK, register an animal, record its shot, see it leave the due list and the alert close. A database that already has `053` needs `050` added out of order.

**Decisions made while building (each can be changed)**

| Decision | Cost if wrong |
|---|---|
| Untagged heads are kept in groups with a next dose and date, not in "rounds". Heads that leave are taken from the group with the latest date | too loud, never hidden |
| A mother without a recorded shot is "unknown": the later first age is used | a calf of a truly unvaccinated mother gets its date too late. **Ask a vet** |
| Turning a schedule off cancels later versions; turning it on replaces later "off" days | a planned stop must be set again |
| A start date older than the version in force is refused | none known |
| Shots given elsewhere are held against today's head count | small |
| The phone gets waiting days from the schedule, through the due list | one more field in the reply |
| The phone stamps an earlier shot day at 21:00 phone time | the meat hold can end up to 3 hours early |
| Other vaccines stay in the general herd form, without due dates | none known |
| The Livestock page opens on Herds; Vaccination is the third tab | the design had Vaccination first |

**Known gaps, left for later**
- Phone: a refused shot can only be discarded and entered again; a late entry cannot name an animal that has left (`AnimalDto` has no leaving date); the shot day follows the phone's time zone; the old list is not marked when its refresh fails after a send.
- Web: a voided shot cannot be named again; buttons also show for users without the `livestock` scope (the server refuses them); an open shot form is lost when leaving the page.
- Alerts: if someone acknowledges an alert during the hourly check, that farm's check can fail until the next hour; with the module off, open alerts stay open.
- Due list: tagging a calf born untagged after the herd's last shots can leave a "partly done" row until postponed or the next full round.
- The PMK numbers come from search summaries and need a vet.

## Global Constraints

- Phase 4 is on `origin/main` since 2026-12-26 (`8a46c5a`); local `main` is behind it. Start only when the work on `feat/new-web-menus` is committed and merged there too. Build in a new worktree from `origin/main`.
- Migration is `039_vaccination.sql`. Before Task 1, list migrations on all branches; if 050 is taken, use the next free number everywhere below.
- Livestock module and `livestock` scope needed for writes. Roles: record = `field_operator`; void, postpone, name an old shot, register an animal = `supervisor`; schedules = `manager`.
- "The app never states a due date worked out from a guess": missing facts give `UNKNOWN` or a `missing` marker.
- Days are the farm's calendar days (`farms.timezone`, SQL `livestock_day`).
- All text in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb`, both languages. No text in `.dart` or `.tsx`.
- The old phone call `POST /animal-groups/{id}/events` with type `vaccination` must keep working unchanged.
- Disease codes: `PMK`, `LSD`. Dose codes: `first`, `second`, `repeat`.

**Test database** (own container, so other sessions are not disturbed):

```bash
BUMI_PG_NAME=bumi-vacc BUMI_PG_PORT=55440 bash scripts/scratch-db.sh
export BUMI_IT_DB_URL=jdbc:postgresql://127.0.0.1:55440/postgres?stringtype=unspecified BUMI_IT_DB_USER=postgres BUMI_IT_DB_PASSWORD=pw
```

Rerun the script after any edit to the migration.

## Review Focus

1. The same shot sent twice (phone retry): one event, one detail, same id back. Test in Task 3.
2. A shot synced after its animal moved herd or was sold: accepted, and the new herd is held too. Test in Task 3.
3. A herd with no schedule turned on: the list says "no schedule", never "all up to date". Tests in Tasks 4 and 7.
4. A farm far from UTC near midnight: due day uses the farm's day. Test in Task 4.
5. A tagged animal voided off its only shot: goes back to due or unknown, and the alert follows. Tests in Tasks 4 and 5.

## Files

| File | Job |
|---|---|
| `supabase/migrations/039_vaccination.sql` | tables, guards, RLS |
| `backend/.../livestock/vaccine/VaccineRules.java` | pure due rules |
| `backend/.../livestock/vaccine/VaccinationDtos.java` | request and reply records |
| `backend/.../livestock/vaccine/VaccinationService.java` | writes, history, due list |
| `backend/.../livestock/vaccine/VaccineScheduleService.java` | schedules and drafts |
| `backend/.../livestock/vaccine/VaccinationController.java` | routes and roles |
| `backend/.../livestock/vaccine/VaccinationAlerts.java` | hourly alerts |
| `frontend/src/components/livestock/LivestockPage.tsx` | tabs: Vaccination, Qurban |
| `frontend/src/components/livestock/{VaccinationPanel,VaccinationForm,VaccineSchedules,AnimalForm}.tsx` | screens |
| `mobile/lib/features/ops/vaccination_due_screen.dart` | offline due list |

`backend/...` means `backend/src/main/java/com/bumi/agropastura`; tests mirror it under `src/test`.

---

### Task 1: Tables

**Files:** Create `supabase/migrations/039_vaccination.sql`; Test `backend/.../livestock/vaccine/VaccinationSchemaTest.java`

**Interfaces, produces:**

| Table | Columns |
|---|---|
| `lvs_vaccine_schedules` | `id`, `farm_id`, `disease`, `active boolean`, `species text[]`, `first_age_days`, `first_age_dam_days`, `dose2_gap_days` null, `repeat_days`, `withdrawal_days` null, `vet_name`, `confirmed_on`, `valid_from`, `created_by`, `created_at` |
| `lvs_vaccinations` | `id`, `event_id`, `farm_id`, `group_id`, `disease`, `dose`, `vaccine`, `batch_no` null, `vaccine_expires_on` null, `given_on date`, `given_by` null, `elsewhere boolean`, `untagged_heads int`, `untagged_total int`, `created_by`, `created_at`, `voided_at`, `voided_by`, `void_reason` |
| `lvs_vaccination_animals` | `vaccination_id`, `animal_id`, `from_untagged boolean`; primary key on the first two |
| `lvs_vaccine_postponements` | `id`, `farm_id`, `disease`, `group_id` null, `animal_id` null (exactly one set), `until_on`, `reason`, `created_by`, `created_at` |

`untagged_total` = all untagged heads in the herd on that day, kept at write time (>= `untagged_heads`). `from_untagged` = the head got its tag after the shot.

Rules in SQL: ages and `withdrawal_days` >= 0; `dose2_gap_days` and `repeat_days` > 0; `untagged_heads` >= 0; unique `event_id` where `voided_at is null`; schedules, animals rows and postponements use `forbid_mutation()`; `lvs_vaccinations` has a guard like `guard_lvs_grazing` that allows only setting the three void columns, once. `group_id` and `animal_id` use the `(id, farm_id)` foreign keys. RLS select policy and grant as at the end of `017_livestock.sql`; `lvs_vaccination_animals` checks the farm through its parent row.

- [ ] **Step 1: Write failing tests** (setup copied from `LivestockApiTest`):
  - `detailCanOnlyBeVoidedOnce`: update `dose` throws; first void works; second void throws.
  - `oneLiveDetailPerEvent`: second insert for one event throws; after void it works.
  - `schedulesAreAppendOnly`: update and delete throw.
  - `otherFarmCannotReadShots`: as role `authenticated` with another farm's user, `select count(*)` is 0 on all four tables.
- [ ] **Step 2: Run** `cd backend && mvn -q test -Dtest=VaccinationSchemaTest`. Expected: FAIL, relation does not exist.
- [ ] **Step 3: Write the migration.** Rebuild the scratch database.
- [ ] **Step 4: Run again.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(vaccine): shot, schedule and postponement tables`

---

### Task 2: Due rules, pure

**Files:** Create `VaccineRules.java`; Test `VaccineRulesTest.java`

**Interfaces, produces:**

```java
public final class VaccineRules {
    public static final int SOON_DAYS = 14;
    public enum State { OVERDUE, DUE_SOON, PARTLY_DONE, UNKNOWN, POSTPONED, UP_TO_DATE }
    public enum Dam { VACCINATED, NOT_VACCINATED, UNKNOWN }
    public record Schedule(String disease, Set<String> species, int firstAgeDays, int firstAgeDamDays,
                           Integer dose2GapDays, int repeatDays, Integer withdrawalDays) {}
    /** heads and herdHeads (all untagged heads in the herd that day) are only used for untagged shots. */
    public record Shot(String dose, LocalDate givenOn, int heads, int herdHeads) {}
    public record Birth(LocalDate on, int heads) {}
    /** missing: null, "birthDate", "dam" or "history". covered and needed: untagged rows only. */
    public record Due(State state, String dose, LocalDate dueOn, Integer covered, Integer needed, String missing) {}

    public static Due animal(Schedule s, LocalDate birth, Dam dam, List<Shot> shots, LocalDate postponedUntil, LocalDate today);
    public static Due untagged(Schedule s, int heads, List<Birth> births, List<Shot> shots, LocalDate postponedUntil, LocalDate today);
}
```

- [ ] **Step 1: Write failing tests.** `TODAY = 2027-03-01`; `PMK = (90, 90, 28, 180)`; `LSD = (0, 180, null, 365)`.

| Test | Input | Expected |
|---|---|---|
| `noShotDueAtFirstAge` | PMK, born 2026-12-01 | `first`, due 2027-03-01, DUE_SOON |
| `noShotNoBirthDate` | PMK | UNKNOWN, due null, missing `birthDate` |
| `damUnknownUsesLaterAge` | LSD, born 2026-12-01, dam UNKNOWN | due 2027-05-30, UP_TO_DATE, missing `dam` |
| `damNotVaccinatedUsesFirstAge` | LSD, born 2026-12-01 | due 2026-12-01, OVERDUE |
| `damVaccinatedUsesDamAge` | LSD, born 2026-12-01 | due 2027-05-30 |
| `firstThenSecond` | PMK, first on 2027-02-01 | `second`, due 2027-03-01 |
| `lateSecondStaysSecond` | PMK, first on 2026-06-01 | `second`, due 2026-06-29, OVERDUE |
| `singleDoseGoesToRepeat` | LSD, first on 2026-03-01 | `repeat`, due 2027-03-01 |
| `repeatFromLastShot` | PMK, repeat on 2026-09-02 | `repeat`, due 2027-03-01 |
| `soonEdge` | due today + 14, then + 15 | DUE_SOON, then UP_TO_DATE |
| `yesterdayIsOverdue` | due today - 1 | OVERDUE |
| `postponedUntilTomorrow` | overdue, until 2027-03-02 | POSTPONED |
| `postponeEndsOnItsDay` | overdue, until 2027-03-01 | OVERDUE |
| `untaggedNoRound` | 25 heads | UNKNOWN, missing `history` |
| `untaggedFullRound` | 25 heads, first 25/25 on 2027-02-20 | `second`, due 2027-03-20, UP_TO_DATE |
| `untaggedPart` | 25 heads, first 18/25 on 2027-02-20 | PARTLY_DONE, `first`, 18 of 25 |
| `lateFirstDoses` | 25 heads, first 18/25 on 2027-01-10, first 7/25 on 2027-02-20 | OVERDUE, `second`, due 2027-02-07, 7 of 25 |
| `newbornsWait` | 26 heads, birth 1 on 2027-02-01, first 25/26 on 2027-02-20 | UP_TO_DATE, `second` due 2027-03-20, 25 of 25 |
| `grownNewborn` | 26 heads, birth 1 on 2026-11-01, repeat 25/26 on 2027-01-10 | OVERDUE, `first`, due 2027-01-30, 25 of 26 |
| `calfNormalCourse` | 26 heads, birth 1 on 2026-11-01; first 25/26 on 2026-12-13, second 25/26 on 2027-01-10, first 1/26 on 2027-01-31, second 1/26 on 2027-02-28 | UP_TO_DATE, `repeat` due 2027-07-09, 26 of 26 |
| `startedLateStaysOverdue` | 25 heads, repeat 25/25 on 2026-08-01, repeat 1/25 on 2027-02-20 | OVERDUE, due 2027-01-28, 1 of 25 |
| `headsLeavingHideNothing` | 18 heads, repeat 25/25 on 2026-08-01, repeat 18/25 on 2027-02-20 | OVERDUE, due 2027-01-28, 11 of 18 |
| `wholeHerdRestart` | 25 heads, repeat 25/25 on 2025-08-01, first 25/25 on 2027-02-20 | UP_TO_DATE, `second` due 2027-03-20 |
| `movedInHeads` | 30 heads, repeat 25/25 on 2027-01-10 | PARTLY_DONE, 25 of 30 |
| `newbornMotherUnknown` | LSD, 26 heads, birth 1 on 2027-02-28, repeat 25/25 on 2027-01-10 | UP_TO_DATE, `first` due 2027-08-27, 25 of 25 |
| `onlyNewborns` | 3 heads, birth 3 on 2027-02-01 | `first`, due 2027-05-02, UP_TO_DATE |
| `noHeads` | 0 heads | UP_TO_DATE, due null |

- [ ] **Step 2: Run** `mvn -q test -Dtest=VaccineRulesTest`. Expected: FAIL, does not compile.
- [ ] **Step 3: Implement.** Untagged heads are kept in groups, not rounds. This working sketch fixes the rule (`s` = first age, first age dam, gap, repeat); write it as clear Java with small named methods:

```python
# group = [dose, due, heads]; dose None = history unknown
def fit(g,total,births,s,after,day):
    have=sum(x[2] for x in g)
    if have>total:                                   # heads left: who is not known, so keep the late ones
        cut=have-total
        for x in sorted([x for x in g if x[1]],key=lambda x:x[1],reverse=True)+[x for x in g if not x[1]]:
            n=min(cut,x[2]); x[2]-=n; cut-=n
    else:
        new=total-have
        for d,n in sorted(births,reverse=True):
            if after<d<=day and new>0:
                k=min(n,new); g.append(['first',d+T(max(s[0],s[1])),k]); new-=k
        if new: g.append([None,None,new])
    g[:]=[x for x in g if x[2]>0]
def give(g,dose,on,heads,s):
    def rank(x):
        if x[0]==dose and x[1]<=on+T(14): return (0,x[1])
        if x[0] is None: return (1,D.min)
        if x[0]==dose: return (2,x[1])
        return (3,x[1])
    nxt=['second',on+T(s[2])] if dose=='first' and s[2] else ['repeat',on+T(s[3])]
    left=heads
    for x in sorted(g,key=rank):
        n=min(left,x[2]); x[2]-=n; left-=n
    g[:]=[x for x in g if x[2]>0]+[nxt+[heads-left]]
def row(s,h,births,shots):
    g=[]; prev=D.min
    for dose,on,heads,total in sorted(shots,key=lambda x:(x[1],['first','second','repeat'].index(x[0]))):
        fit(g,total,births,s,prev,on); give(g,dose,on,heads,s); prev=on
    fit(g,h,births,s,prev,TODAY)
    young=sum(x[2] for x in g if x[0]=='first' and x[1]>TODAY)
    late=sorted([x for x in g if x[1] and x[1]<TODAY],key=lambda x:x[1]); unk=sum(x[2] for x in g if not x[0])
    need=h-young; cov=need-sum(x[2] for x in late)-unk
    if h==0: return 'UP_TO_DATE'
    if late: return 'OVERDUE',late[0][0],str(late[0][1]),cov,need
    if unk: return ('UNKNOWN' if unk==need else 'PARTLY','first',cov,need)
    x=min(g,key=lambda x:x[1]); return 'SOON' if x[1]<=TODAY+T(14) else 'OK',x[0],str(x[1]),cov,need
```

  Postponed is checked before the state, and keeps dose, date and counts. OVERDUE rows take dose and date of the oldest late group; if several share the date, the one with most heads.
- [ ] **Step 4: Run again.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(vaccine): pure due-date rules`

---

### Task 3: Recording shots

**Files:** Create `VaccinationDtos.java`, `VaccinationService.java`, `VaccinationController.java`; Modify `HerdEventService.java` (no change to `record`; make `requireGroup` package-visible or add a public `species(farmId, groupId)`), `LivestockDtos.java`, `LivestockService.registerAnimal`; Test `VaccinationApiTest.java`

**Interfaces, consumes:** `HerdEventService.lockGroup(farmId, groupId)`, `WithdrawalAuditService.onTreatment(farmId, eventId)`, `DomainEventPublisher.publish(...)`, `WorkOrderService.deviceTime` (make public).

**Produces** (all under `/api/v1/farms/{farmId}/livestock`):

```java
record VaccinationRequest(@NotNull UUID id, @NotNull UUID groupId, @NotNull String disease, @NotNull String dose,
    @NotBlank String vaccine, String batchNo, LocalDate vaccineExpiresOn, @NotNull OffsetDateTime givenAt,
    String givenBy, @Min(0) @Max(3650) Integer withdrawalDays, boolean elsewhere,
    List<UUID> animalIds, @PositiveOrZero Integer untaggedHeads, String note)
record DetailRequest(String disease, String dose, List<UUID> animalIds, Integer untaggedHeads)
record VoidRequest(@NotBlank String reason)
record PostponeRequest(String disease, UUID groupId, UUID animalId, LocalDate untilOn, @NotBlank String reason)
record VaccinationDto(UUID id, UUID eventId, UUID groupId, String disease, String dose, String vaccine, String batchNo,
    LocalDate givenOn, boolean elsewhere, int untaggedHeads, List<UUID> animalIds, boolean vaccineExpired,
    OffsetDateTime voidedAt, String voidReason)
record UnnamedShotDto(UUID eventId, UUID groupId, String item, LocalDate givenOn, String note)
```

| Route | Role | Service method |
|---|---|---|
| `POST /vaccinations` → 201 `VaccinationDto` | field_operator | `record(farmId, user, VaccinationRequest)` |
| `GET /vaccinations?groupId=` | field_operator read | `history(farmId, groupId)` |
| `GET /vaccinations/unnamed` | field_operator read | `unnamed(farmId)` |
| `POST /vaccinations/unnamed/{eventId}` | supervisor | `nameOld(farmId, user, eventId, DetailRequest)` |
| `POST /vaccinations/{id}/void` | supervisor | `voidShot(farmId, user, id, VoidRequest)` |
| `POST /vaccinations/postpone` | supervisor | `postpone(farmId, user, PostponeRequest)` |

`AnimalRequest` gains `List<UUID> vaccinationIds` (may be null).

Decisions:
- The detail row's `id` and the event's `id` are both the request `id`. A retry by the same user with the same herd returns the first result; any other reuse is 409.
- The event gets `item = vaccine`, `observed_at = givenAt`, `head` null, `withdrawal_days` null when `elsewhere`.
- An animal is accepted if it belongs to the farm, has no `mortality`, `sale`, `cull` or live-animal `output` event dated before `givenOn`, and either stands in `groupId` now or has a `transfer_out` from `groupId` on or after `givenOn`. Else 409 naming the tag.
- If a waiting period applies and an active animal stands in another herd now, write a second `vaccination` event on that herd with `reference_id` = the first event. `unnamed` lists only events with no detail row at all and no `reference_id`. An old shot named wrongly is voided, then named again from the herd's history (`nameOld` accepts an event whose detail is voided). Lock herds in id order, as `LivestockService.move` does.
- Untagged heads on a day = head count at the end of that day minus the tagged animals in the herd that day (animals active there now, undone by named transfers and removals dated after it).
- `untagged_total` is that count. A `second` dose is refused (400) when the disease's active schedule has no second dose.
- `registerAnimal`: each `vaccinationIds` entry must be a live shot of that herd with untagged heads left; insert `from_untagged = true` rows. History shows `untagged_heads` minus its `from_untagged` rows. The due rules get the full `untagged_heads` and `untagged_total` as recorded, since the tagged head leaves the untagged count later.
- At least one animal or one untagged head is needed (400).

- [ ] **Step 1: Write failing tests** in `VaccinationApiTest` (helpers copied from `LivestockApiTest`):
  - `recordsNamedAnimalsAndHeads`: 201; history shows 2 animal ids and `untaggedHeads` 3.
  - `sameShotTwiceIsOneShot`: second post 201 with the same id; one row in both tables.
  - `idUsedForAnotherHerdIsConflict`: 409.
  - `oldPhoneCallStillWorks`: `fieldEvent(g, "vaccination", "'item':'Aftopor'")` is 201 and shows in `/unnamed`.
  - `supervisorNamesOldShotOnce`: 201, leaves `/unnamed`; second time 409; operator 403.
  - `voidedShotStaysVisible`: `voidedAt` set, event row still there.
  - `tooManyUntaggedHeads`: herd 5 heads, 2 tagged, 4 untagged asked: 409.
  - `wrongSpeciesRefused`: LSD on a goat herd: 409.
  - `futureShotRefused`: 400.
  - `expiredVaccineSavedWithFlag`: 201 and `vaccineExpired` true.
  - `waitingPeriodBlocksMilk`: `withdrawalDays` 21, then `output` milk: 409.
  - `elsewhereHoldsNothing`: `elsewhere` true, then milk: 201.
  - `lateShotAfterMoveHoldsNewHerd`: move animal A to B, then record the shot dated before: 201, and milk from B: 409.
  - `lateShotAfterSaleAccepted`: sold today, shot dated 3 days ago: 201.
  - `shotAfterDeathRefused`: died 3 days ago, shot today: 409.
  - `taggingAsksForRounds`: register with `vaccinationIds`: the animal has the shot; the round's untagged count is one lower.
  - `otherFarmAnimalRefused`: 403 or 409, nothing written.
- [ ] **Step 2: Run** `mvn -q test -Dtest=VaccinationApiTest`. Expected: FAIL, 404 on the routes.
- [ ] **Step 3: Implement** DTOs, service, controller (guard methods as in `LivestockController`), `registerAnimal` change.
- [ ] **Step 4: Run** `mvn -q test -Dtest='VaccinationApiTest,LivestockApiTest,CoreOpsApiTest,ComplianceLocksTest'`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(vaccine): record, name, void and postpone shots`

---

### Task 4: Schedules and due list

**Files:** Create `VaccineScheduleService.java`; Modify `VaccinationService.java`, `VaccinationController.java`, `VaccinationDtos.java`; Test `VaccinationDueApiTest.java`

**Interfaces, produces:**

```java
record ScheduleRequest(String disease, boolean active, Set<String> species, int firstAgeDays, int firstAgeDamDays,
    Integer dose2GapDays, int repeatDays, Integer withdrawalDays, String vetName, LocalDate confirmedOn, LocalDate validFrom)
record ScheduleDto(/* same fields */, boolean draft, UUID id)
record DueRowDto(String disease, UUID groupId, String groupName, UUID animalId, String tag, String dose, LocalDate dueOn,
    String state, Integer covered, Integer needed, String missing, LocalDate postponedUntil)
record DueListDto(LocalDate asOf, List<String> activeDiseases, List<DueRowDto> rows)

Optional<VaccineRules.Schedule> VaccineScheduleService.current(UUID farmId, String disease, LocalDate day)
DueListDto VaccinationService.due(UUID farmId, LocalDate today)   // today = the farm's day
```

Routes: `GET /vaccinations/due` (field_operator read), `GET /vaccine-schedules` (read; gives the current one, or the draft with `draft: true`), `POST /vaccine-schedules` (manager).

Drafts, exact values:

| | species | first | first, dam | gap | repeat | waiting |
|---|---|---|---|---|---|---|
| PMK | cattle, buffalo, goat, sheep, pig | 90 | 90 | 28 | 180 | null |
| LSD | cattle, buffalo | 0 | 180 | null | 365 | 21 |

Decisions: an active schedule needs `vetName` and `confirmedOn` not in the future (400). The newest `valid_from <= day` wins, then newest `created_at`; if it has `active = false`, there is no schedule. Rows: one per active tagged animal and one per herd with untagged heads, for covered species only. Load the farm's animals, shots, births and postponements in one query each, not per row. The newest postponement per target wins. Dam is VACCINATED if she has a live shot of that disease before the birth date, UNKNOWN if none is recorded. Births for untagged heads = birth heads minus tagged animals of that herd born that day. Sort: OVERDUE, PARTLY_DONE, DUE_SOON, UNKNOWN, POSTPONED, UP_TO_DATE; then due date; then tag.

- [ ] **Step 1: Write failing tests:**
  - `noScheduleMeansNoRows`: `activeDiseases` empty, `rows` empty; `/vaccine-schedules` returns 2 drafts with the values above.
  - `scheduleNeedsVetAndManager`: without `vetName` 400; supervisor 403; manager 201.
  - `dueRowsForTaggedAndUntagged`: herd 5, 2 tagged (one with birth date 100 days ago, one without): rows are OVERDUE, UNKNOWN and one untagged UNKNOWN.
  - `coveredSpeciesOnly`: goat herd has a PMK row and no LSD row.
  - `soldAnimalLeavesList`.
  - `voidBringsAnimalBack`: shot, UP_TO_DATE; void, OVERDUE.
  - `postponedRowReturns`: until tomorrow POSTPONED; until today not.
  - `newScheduleVersionFromItsDate`: version with `validFrom` tomorrow changes nothing today.
  - `turnedOffSchedule`: `active: false` removes its rows.
  - `usesFarmDay`: farm timezone `Pacific/Kiritimati`; `asOf` equals `LocalDate.now(ZoneId.of("Pacific/Kiritimati"))`.
- [ ] **Step 2: Run** `mvn -q test -Dtest=VaccinationDueApiTest`. Expected: FAIL, 404.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run again.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(vaccine): schedules and due list`

---

### Task 5: Alerts

**Files:** Create `VaccinationAlerts.java`; Modify `frontend/src/lib/{alertText,format}.ts`, `frontend/src/i18n/{en,id}.ts`, `mobile/lib/core/theme/enum_formatter.dart`, `mobile/lib/features/alerts/alert_text.dart`, both `.arb` files; Test `VaccinationAlertsTest.java`, `frontend/src/lib/format.test.ts`, `mobile/test/alerts_role_widget_test.dart`

**Interfaces:** follow `FertilizerExpiryAlerts` line for line in shape: `static final String CODE = "VACCINATION_DUE"`, `@Scheduled(cron = "0 35 * * * *")`, `void sweep()`, one transaction and one try/catch per farm, skip when the `livestock` module is off or `bumi.jobs.enabled` is false. Lock the `animal_groups` row before reading live alerts. Dedup key `farmId:VACCINATION_DUE:groupId:disease`. Details: `groupId`, `groupName`, `disease`, `overdue`, `dueSoon`, `partlyDone` (counts of rows).

Level: CRITICAL if `overdue > 0`; WARNING if `dueSoon + partlyDone > 0`; else close.

Copy:
- EN title "Vaccination due"; text "{disease} vaccination in {groupName}: {overdue} overdue, {dueSoon} due within 14 days, {partlyDone} partly done."
- ID title "Vaksinasi jatuh tempo"; text "Vaksinasi {disease} di {groupName}: {overdue} terlambat, {dueSoon} jatuh tempo dalam 14 hari, {partlyDone} belum selesai."

- [ ] **Step 1: Write failing tests:** `raisesOnePerHerdAndDisease`, `warningBecomesCritical`, `closesWhenShotRecorded`, `reopensWhenShotVoided`, `unknownAndPostponedAreSilent`, `moduleOffRaisesNothing`, `secondSweepSameDayDoesNotCountTwice`; web and phone tests that both languages show the text above from the details.
- [ ] **Step 2: Run** `mvn -q test -Dtest=VaccinationAlertsTest`, `npx vitest run src/lib/format.test.ts`, `flutter test test/alerts_role_widget_test.dart`. Expected: FAIL.
- [ ] **Step 3: Implement**, then `flutter gen-l10n`.
- [ ] **Step 4: Run the three again.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(vaccine): due alerts in both languages`

---

### Task 6: Web: tabs, register animal, schedules

**Files:** Create `LivestockPage.tsx`, `AnimalForm.tsx`, `VaccineSchedules.tsx` in `frontend/src/components/livestock/`; Modify `App.tsx` (view `Livestock` shows `LivestockPage`), `api/client.ts`, `types/api.ts`, both i18n files; Test `LivestockPage.test.tsx`, `VaccineSchedules.test.tsx`

**Interfaces, produces:** types `VaccineSchedule`, `VaccinationDue`, `VaccinationDueRow`, `Vaccination`, `UnnamedShot`, `Animal` matching the DTOs; client calls `vaccinationDue(farmId)`, `vaccinations(farmId, groupId)`, `unnamedShots(farmId)`, `recordVaccination(farmId, body)`, `nameOldShot(farmId, eventId, body)`, `voidVaccination(farmId, id, reason)`, `postponeVaccination(farmId, body)`, `vaccineSchedules(farmId)`, `saveVaccineSchedule(farmId, body)`, `animals(farmId)`, `registerAnimal(farmId, body)`.

`LivestockPage` uses `SegmentedTabs` with `vaccination` (first) and `qurban`; `LivestockPanel` is moved in unchanged. `AnimalForm` (supervisor): herd, tag, RFID, sex, birth date, mother; if the herd has live untagged shots it lists them as tick boxes, none ticked, under "Which shots did this animal get?". `VaccineSchedules` shows one card per disease with a "Draft" badge, the source line and "Confirm with your vet"; the save button is hidden below manager.

Source lines (localized): PMK "Based on Ditjen PKH field guide 2025 and a ministerial decision; dose 2 differs between them (3–4 or 4–5 weeks)." LSD "Based on the Ausvet LSD vaccine sheet, 2023."

- [ ] **Step 1: Write failing tests:** `opens on Vaccination and switches to Qurban`; `register form lists herd shots unticked and sends only ticked ids`; `draft shows badge and confirm text`; `cannot turn on without vet name`; `supervisor sees no save button`.
- [ ] **Step 2: Run** `npx vitest run src/components/livestock`. Expected: FAIL, module not found.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same plus `npx vitest run src/i18n` and `npx tsc --noEmit`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): livestock tabs, animal registration, vaccine schedules`

---

### Task 7: Web: due list and shot form

**Files:** Create `VaccinationPanel.tsx`, `VaccinationForm.tsx`; Modify `FieldDataPages.tsx` (take `vaccination` out of the herd event form's choices and link to the tab), both i18n files; Test `VaccinationPanel.test.tsx`, `VaccinationForm.test.tsx`

**Behavior:** counters Overdue, Due soon, Partly done, Unknown; filters disease, herd, and "Needs action" (default: everything except UP_TO_DATE and POSTPONED) or "All". Columns as in spec 4.4. Row text: `n days late`, `18 of 25 heads`, `Birth date missing`, `Mother unknown`, `No shot history`. Rows can be ticked only within one herd, disease and dose; "Record shots" then opens the form filled in. Below: old shots with "disease unknown" and a "Name it" button; per-herd history with "Void". The form makes one `crypto.randomUUID()` when it opens and keeps it for retries.

- [ ] **Step 1: Write failing tests:** `no active schedule shows link to schedules, not an all-clear`; `shows counters and hides up to date by default`; `cannot mix herds in one selection`; `selection fills herd, disease, dose and animals`; `waiting days come from schedule and can be changed`; `warns that the whole herd is held when waiting days > 0`; `failed save keeps the form and the same id`; `expired vaccine shows a warning after save`; `operator sees no void, postpone or name button`.
- [ ] **Step 2: Run** `npx vitest run src/components/livestock`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npx vitest run` and `npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): vaccination due list and shot form`

---

### Task 8: Phone

**Files:** Create `mobile/lib/features/ops/vaccination_due_screen.dart`; Modify `ops_forms.dart`, `ops_labels.dart`, `ops_screen.dart`, `api_client.dart` (`vaccinationDue(farmId)`), `field_work_controller.dart`, router, both `.arb` files; Test `mobile/test/vaccination_test.dart`, `mobile/test/ops_test.dart`

**Interfaces:** new `FieldKind.animals` (many tags of the picked herd; value `List<String>`). `OpsAction.health` with type `vaccination` shows: `disease`, `dose`, `item` (vaccine), `batchNo`, `vaccineExpiresOn`, `animalIds`, `untaggedHeads`, `withdrawalDays`, `note`. `buildRequest` then gives path `/livestock/vaccinations`, `recordType: 'livestock_event'`, `group: groupId`, `holdOnRefusal: true`, and body keys `id, groupId, disease, dose, vaccine, batchNo, vaccineExpiresOn, givenAt, withdrawalDays, elsewhere: false, animalIds, untaggedHeads, note`. Health and treatment requests do not change.

Cache: the due reply is stored as one document, type `vaccination_due`, id `due`, in its own try/catch like `fire_summary`, so an older server cannot fail the sync. The screen shows the last sync time, `asOf`, and "recorded, not sent" on animals named in a queued shot. It works out no dates.

- [ ] **Step 1: Write failing tests:** `vaccination request goes to the new path with blanks left out`; `health and treatment requests unchanged`; `needs an animal or a head count`; `untagged heads 0 with animals is allowed`; `due list reads from cache offline with sync time`; `queued shot marks its animals`; `no schedule shows its own message`; `sync still succeeds when the due call returns 404`.
- [ ] **Step 2: Run** `flutter test test/vaccination_test.dart test/ops_test.dart`. Expected: FAIL.
- [ ] **Step 3: Implement**, then `flutter gen-l10n`.
- [ ] **Step 4: Run** `flutter analyze` and `flutter test`. Expected: no issues, all PASS.
- [ ] **Step 5: Commit** `feat(mobile): record shots and see due list offline`

---

### Task 9: Whole check and docs

**Files:** Modify `about_project.md`

- [ ] **Step 1:** Fresh scratch database, then at the same time: `mvn -q test` (backend), `npx vitest run && npm run build` (web), `flutter analyze && flutter test` (phone). Expected: all pass. Read every skipped test and say why it was skipped.
- [ ] **Step 2:** Run the app. As manager turn on PMK; as supervisor register an animal; as operator record its shot; see the row leave the list and the alert close. Check both languages.
- [ ] **Step 3:** In `about_project.md` add a section in §2 explaining tables, rules, routes, roles, screens and limits (draft numbers need a vet; an untagged newborn's second dose is not followed). Correct §2.26 "no individual animal registry" and §2.30 "Not done". Change the todo to "Movement trips and papers (part B)", with sales blocked unless made by a trip. Add ideas found on the way.
- [ ] **Step 4: Commit** `docs: vaccination part A`
