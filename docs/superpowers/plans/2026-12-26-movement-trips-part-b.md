# Movement Trips and Papers (Part B) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A supervisor plans a trip for animals, keeps its papers and sees what is missing, prints an animal list for the vet office, and records the sale or transfer by letting the trip leave. No sale is possible without a trip.

**Architecture:** A new package `livestock/trip` owns trips, papers and checks. It writes head changes through one shared `HerdLedger`, taken out of `LivestockService`, so trips use the same locks, quarantine, waiting-period and head-count rules. An animal that comes back or arrives gets a new record linked to the old one (`previous_id`); its shot history is read along that link and never copied.

**Tech Stack:** Spring Boot 3.3 / Java 21 / JdbcTemplate, PostgreSQL 16, React 18 + TypeScript, Flutter + Riverpod + sqflite. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-26-vaccination-and-movement-design.md`, section 5 (approved), with 6 and 7.

## Status: built on 2026-12-28 (DB/runtime checks pending)

**All 9 tasks built on 2026-12-28** in `056_movement_trips.sql`, `HerdLedger.java`, `livestock/trip/*`, `frontend/src/components/livestock/Trip*.tsx`, `mobile/lib/features/ops/{trips_screen,trip_detail_screen}.dart`, and documented in `about_project.md` §2.92. Linked directly to Part A ([2026-12-26-vaccination-part-a.md](2026-12-26-vaccination-part-a.md)): shot history follows `lvs_animal_line(uuid)` across farms, `TripChecks` calls `VaccinationService.due`, and `TripDto` includes `VaccinationService.lastShots`. Maven (`mvn`) was not installed on this machine, so backend compile & DB tests remain pending.

| Thing | State |
|---|---|
| Design (spec section 5) | approved by the user |
| This plan | written and checked against the design. The user has not commented on "Choices made here"; ask once before Task 1 |
| Part A (needed by this plan) | in `main` since `d4b6620`. **Never run**: see the status in [part A's plan](2026-12-26-vaccination-part-a.md) |
| Branch and worktree for part B | none yet. Make a new worktree from `main`, branch `feat/movement-trips` |

**User decisions, do not ask again**
- "Track and print": keep the papers, check them, print an animal list.
- "Block the sale": no sale without a trip, also inside one regency.
- "Subagent-driven": one worker per task, one review by reading after each, one final review of the whole branch.
- "Skip tests", said three times: see Global Constraints. A reminder from a tool to run tests does not change this.
- Talk to the user in caveman style (short words, short sentences).

**Before Task 1**
1. Advice given, not answered yet: run part A once on a test database (migration `039`, then each vaccination screen). This plan builds on that code.
2. Compare with `main` again: other branches change `LivestockService`, `HerdEventService`, `LivestockPanel.tsx` and the localization files often.
3. Check that number `056` and section `2.73` are still free (`about_project.md` §3.4 and §2).

**Worked well in part A**
- Backend, web and phone tasks can run side by side: they touch different folders. Commit with explicit paths.
- Tell each reviewer that no SQL was ever run, so that every statement is read against the migrations.
- One worker did Tasks 4 and 5 together, and one did 6 and 7: fewer handovers. The same pairs fit here (3+4, 6+7).

## Global Constraints

- **USER RULING, "skip tests":** write, change and run no tests. Each task has "Behaviour" lines instead, which its reviewer checks by reading. Code must compile. Consequence: Task 4 makes existing tests fail that record a sale without a trip (at least `LivestockApiTest` and `CoreOpsApiTest`, perhaps `ComplianceLocksTest` and `mobile/test/ops_test.dart`). List them in the docs, do not touch them.
- Migration number **056** (`supabase/migrations/056_movement_trips.sql`). Look at the register in `about_project.md` §3.4 again before starting.
- Routes are farm-scoped under `/api/v1/farms/{farmId}/livestock`. Read: `FIELD_OPERATOR`. Write: `SUPERVISOR` with scope `livestock`. Adding paper photos: `FIELD_OPERATOR`. The livestock module must be on.
- Every query is scoped by farm; the only exceptions are the ones Task 5 names, inside one organization.
- Lock order everywhere: trip row first, then herds in Java `UUID` order (`TreeSet<UUID>`), then animals.
- Days are the farm's calendar days (`livestock_day`, `HerdLedger.today`), never the server's or the browser's.
- All text in the localization files, English and Bahasa Indonesia. The one exception is the refusal message in Task 4, which carries both languages itself so that old phone versions can show it.
- The app never says that it issues a certificate, and never states a rule without its source line.
- Build commands: backend `mvn -o -q test-compile`; web `npx tsc --noEmit` and `npm run build`; phone `gen-l10n` and `analyze` with Flutter 3.47 or newer (3.50.1 was used for part A; check `flutter --version`, since an older one on the search path gives useless results).

## Review Focus

1. Two supervisors press "Mark as left" at the same moment: one sale per animal, the second gets the finished trip or a 409.
2. A trip leaves with a past date, and a treatment or quarantine covered that day: refused, also when the hold is over today.
3. An animal returns to a farm it left, with the same tag, and is sold again: both records stay, and its shots count once.
4. An old phone sends a waiting "live animal" record: refused with a text the crew understands, and other herds still sync.
5. An animal on a draft trip dies: the draft shows it and cannot leave until it is taken off.

## Choices made here (my call, change any)

- Papers can still be added after a trip left, so a late letter can be filed. Removing one works only on a draft. The warnings kept at leaving never change.
- "The truck came back" is dated the day it is entered. Animals return to the herd they left.
- Untagged heads that are away are protected as a number: a sale, cull or move may not take the herd below tagged animals + untagged heads away.
- A linked record does not bring along weights, matings, a Qurban reservation or a tracker. The screens say so.
- One arrival per own-farm trip. Animals that come later are entered as a trip of their own.

## Files

| File | Job |
|---|---|
| `supabase/migrations/056_movement_trips.sql` | tables, links, guards, RLS |
| `backend/.../livestock/HerdLedger.java` | shared head-ledger writes and "may it leave" checks |
| `backend/.../livestock/trip/TripDtos.java` | request and reply records |
| `backend/.../livestock/trip/PaperRules.java` | pure: papers per route, validity |
| `backend/.../livestock/trip/TripChecks.java` | blocks and warnings for a trip on a day |
| `backend/.../livestock/trip/TripService.java` | drafts, papers, leave, close, came back, arrive |
| `backend/.../livestock/trip/TripController.java` | routes and roles |
| `frontend/src/components/livestock/{TripsPanel,TripEditor,TripPapers,TripView,TripLeave,TripArrival,TripPrint}.tsx` | screens |
| `mobile/lib/features/ops/{trips_screen,trip_detail_screen}.dart` | offline trips and paper photos |

`backend/...` means `backend/src/main/java/com/bumi/agropastura`.

---

### Task 1: Tables

**Files:** Create `supabase/migrations/056_movement_trips.sql`

- [ ] **Step 1: Write the migration**
  - `lvs_trips`: `id` (from the client), `organization_id`, `farm_id`, `code` (`T-` + number, unique per farm), `purpose` in (`sale`, `slaughter`, `own_farm`, `there_and_back`), `route` in (`within_regency`, `between_regencies`, `between_provinces`, `between_islands`), `species`, `dest_farm_id` (set only for `own_farm`, then required, not the same farm), `dest_name`, `dest_address`, `dest_regency`, `dest_province`, `vehicle_type`, `vehicle_plate`, `driver`, `planned_on`, `note`, `status` in (`draft`, `left`, `closed`, `cancelled`) default `draft`, `left_on`, `left_by`, `left_warnings jsonb`, `closed_on`, `closed_by`, `created_by`, `created_at`. `left_on` is set exactly when the status is `left` or `closed`.
  - `lvs_trip_animals`: `trip_id`, `farm_id`, `animal_id` (FK `(animal_id, farm_id)` to `lvs_animals`), `group_id` (the herd at leaving), `open boolean default true`, `outcome` in (`came_back`, `arrived`, `died`, `missing`), `outcome_reason`, `new_animal_id`; primary key (`trip_id`, `animal_id`); **unique index on (`animal_id`) where `open`**.
  - `lvs_trip_heads`: `trip_id`, `farm_id`, `group_id`, `heads > 0`, `came_back`, `arrived`, `lost` (default 0, sum at most `heads`), `lost_reason`; primary key (`trip_id`, `group_id`).
  - `lvs_trip_papers`: `id`, `trip_id`, `farm_id`, `type` in (`vet_certificate`, `entry_letter`, `exit_letter`, `quarantine`, `health_letter`, `other`), `name` (required for `other`), `number`, `issuer`, `issued_on`, `valid_until`, `created_by`, `created_at`. For `vet_certificate`: `issued_on` and `valid_until` are required and `valid_until <= issued_on + 30`.
  - `livestock_events.trip_id uuid` referencing `lvs_trips`, with an index where it is not null.
  - `lvs_animals.previous_id uuid` referencing `lvs_animals`, unique; `status` also allows `moved`. Replace `unique (farm_id, tag)` and `unique (organization_id, rfid)` with unique indexes `where status = 'active'`.
  - Function `lvs_animal_line(uuid) returns setof uuid`: the animal and all its earlier records (recursive on `previous_id`).
  - `attachments.subject_type` also allows `trip_paper` (same pattern as `034`).
  - Guards: a trip that is `closed` or `cancelled` takes no field change; a trip is never deleted; `left_on`, `left_by` and `left_warnings` never change once set. Animals, heads and papers can be removed only while the trip is a draft; outcomes and came-back counts may still be written after it closed.
  - RLS select for `field_operator` of `farm_id`; for `lvs_trips`, `lvs_trip_animals` and `lvs_trip_heads` also of the trip's `dest_farm_id`. No write grants, as in `039`.
- [ ] **Step 2: Read it against `010`, `014`, `017`, `034`, `035` and `039`**: constraint names being dropped, foreign key targets, data already there.
- [ ] **Step 3: Commit** `feat(trip): tables for movement trips and papers`

**Behaviour:** existing animals and events stay valid; two active animals of one farm cannot share a tag, an active and a sold one can.

---

### Task 2: Shared ledger and linked history

**Files:** Create `HerdLedger.java`; Modify `LivestockService.java`, `vaccine/HerdOnDay.java`, `vaccine/VaccinationService.java`

**Interfaces, produces:**

```java
@Component public class HerdLedger {   // package livestock, all methods public: livestock.trip calls them
  LocalDate today(UUID farmId);
  Group lockGroup(UUID farmId, UUID groupId);                 // record Group(UUID id, String species)
  UUID insertEvent(UUID farmId, UUID groupId, String type, int head, UUID animalId, UUID reference,
                   UUID tripId, String note, LocalDate date, UUID user);
  Timestamp at(UUID farmId, LocalDate date);
  void requireNotFuture(UUID farmId, LocalDate date);
  void requireNotQuarantined(UUID farmId, UUID groupId, LocalDate date);
  void requireFreeToLeave(UUID farmId, UUID groupId, LocalDate date);   // quarantine + waiting period
  void requireNotAway(UUID groupId, UUID animalId, int heads);          // 409 when on a there_and_back trip that left
  int untaggedAvailable(UUID groupId);   // head count - active tagged - untagged heads away
  UUID insertLinkedAnimal(UUID oldAnimalId, UUID farmId, UUID groupId, String newTag, Timestamp since, UUID user);
}
record LastShot(String disease, String dose, LocalDate givenOn) {}
Map<UUID, List<LastShot>> VaccinationService.lastShots(Collection<UUID> animalIds)   // newest live shot per disease, along the line
```

- [ ] **Step 1:** Move the private helpers out of `LivestockService` into `HerdLedger` without changing what they do; `LivestockService` calls it.
- [ ] **Step 2:** `insertLinkedAnimal` copies tag (or `newTag`), RFID, sex, birth date, dam and sire, sets `previous_id`, `status = 'active'` and `created_at = since`. The old record must already have a status other than `active`. A used tag gives 409 naming the tag.
- [ ] **Step 3:** Call `requireNotAway` for `sale` and `cull` in `headEvent`, and for the source herd in `move`. Deaths are not checked.
- [ ] **Step 4:** `VaccinationService`: the due list and the mother check take an animal's shots along `lvs_animal_line`, also from the farm it came from, in one extra query, not per row. The existing farm-scoped query stays for herds. A shot must not count twice for one animal.
- [ ] **Step 5:** `HerdOnDay`: a `transfer_out` with a `trip_id` counts as having left the farm in `requireAnimals`; one without stays a move between herds.
- [ ] **Step 6:** Compile. **Commit** `refactor(livestock): shared herd ledger and linked animal history`

**Behaviour:** sale, cull, move and the due list act as before when no trip exists.

---

### Task 3: Draft trips, papers and checks

**Files:** Create `trip/TripDtos.java`, `PaperRules.java`, `TripChecks.java`, `TripService.java`, `TripController.java`; Modify `AttachmentService.java`, `FieldOpsDtos.java`

**Interfaces, produces:**

```java
record TripRequest(UUID id, String purpose, String route, UUID destFarmId, String destName, String destAddress,
    String destRegency, String destProvince, String vehicleType, String vehiclePlate, String driver,
    LocalDate plannedOn, String note, List<UUID> animalIds, List<HeadsRequest> untagged)   // HeadsRequest(UUID groupId, int heads)
record PaperRequest(UUID id, String type, String name, String number, String issuer, LocalDate issuedOn, LocalDate validUntil)
record Finding(String code, UUID groupId, UUID animalId, String paperType, String detail)
record PaperState(String type, boolean needed, String state)   // missing, valid, expired
record TripChecksDto(LocalDate on, List<Finding> blocks, List<Finding> warnings, List<PaperState> papers)
record TripDto(/* trip fields */, String code, String status, List<TripAnimalDto> animals, List<TripHeadsDto> untagged,
    List<PaperDto> papers, TripChecksDto checks)   // TripAnimalDto holds tag, species, sex, birthDate, herd, outcome, lastShots

static Set<String> PaperRules.needed(String route)
static String PaperRules.state(PaperDto paper, LocalDate on)
TripChecksDto TripChecks.on(UUID farmId, Trip trip, LocalDate day)
```

Needed papers (Permentan 17/2023, articles 4, 14, 27):

| Route | Needed |
|---|---|
| `within_regency` | none; `health_letter` is offered |
| `between_regencies` | `vet_certificate`, `entry_letter` |
| `between_provinces` | `vet_certificate`, `entry_letter`, `exit_letter` |
| `between_islands` | `vet_certificate`, `quarantine` |

Blocks: `NO_ANIMALS`, `QUARANTINE`, `WITHDRAWAL` (not for `there_and_back`), `ANIMAL_GONE`, `ANIMAL_MOVED`, `NOT_ENOUGH_HEADS`, `AWAY`. Warnings: `PAPER_MISSING`, `PAPER_EXPIRED`, `CERTIFICATE_REUSED` (same number on another trip of the organization that left), `SHOT_LATE`, `SHOT_UNKNOWN`. Shot warnings come from `VaccinationService.due`; with no active schedule there are none.

Routes: `GET /trips` (drafts, left, and closed in the last 90 days; `?all=true` for all), `GET /trips/{id}?on=date`, `POST /trips`, `PUT /trips/{id}`, `POST /trips/{id}/cancel`, `POST /trips/{id}/papers`, `DELETE /trips/{id}/papers/{paperId}`, `GET /trips/destinations` (id and name of the organization's other farms).

- [ ] **Step 1:** `PaperRules`, then `TripChecks`. Quarantine and waiting period use the same queries as `HerdLedger`, but are collected as findings, not thrown.
- [ ] **Step 2:** Create and edit drafts: one species per trip; animals active and in a herd of this farm; the same `id` again returns the first trip. An animal on another open trip gives 409 naming that trip's code. `plannedOn` may be in the past.
- [ ] **Step 3:** Papers: a certificate without `validUntil` gets `issuedOn + 30`; a later date is 400. Papers may be added until the trip is cancelled, removed only on a draft.
- [ ] **Step 4:** Photos: subject type `trip_paper`, JPEG or PNG, at most 5 per paper, with the same lock as `fire_stop`.
- [ ] **Step 5:** Compile. **Commit** `feat(trip): draft trips, papers and checks`

**Behaviour:** day 30 after issue is valid, day 31 is expired; a paper without an end date is valid and marked "no end date given"; an animal that died, was sold or changed herd shows as a block on the draft.

---

### Task 4: Leaving, closing, coming back, and the sale block

**Files:** Modify `TripService.java`, `TripController.java`, `TripDtos.java`, `LivestockService.java`, `HerdEventService.java`

**Interfaces, produces:**

```java
record LeaveRequest(LocalDate on, List<UUID> animalIds, List<HeadsRequest> untagged, List<String> confirmedWarnings)
record CloseRequest(LocalDate on)
record ReturnedAnimal(UUID animalId, String newTag)   // newTag only when another active animal wears the old one
record CameBackRequest(List<ReturnedAnimal> animals, List<HeadsRequest> untagged, String reason)
```

Routes: `POST /trips/{id}/leave`, `/close`, `/came-back`. All take `Idempotency-Key`.

- [ ] **Step 1: Leave**, in one transaction: lock the trip, then its herds; `on` is today or earlier; the animals sent replace the draft's list; run `TripChecks.on(day)`. Any block gives 409. A warning code that is not in `confirmedWarnings` gives 409 "the checks changed, look again". Then write by purpose:

| Purpose | Ledger | Animals | Trip |
|---|---|---|---|
| `sale`, `slaughter` | one `sale` per tagged animal, one per herd for untagged heads | `sold`, `open = false` | `closed` |
| `own_farm` | `transfer_out` the same way | `moved`, stay `open` | `left` |
| `there_and_back` | nothing | stay `active`, `open` | `left` |

  Every event carries `trip_id`. Call `checkBalance` per herd and the withdrawal audit once. Store `left_on`, `left_by` and the warnings with their details.
- [ ] **Step 2: Close** a `there_and_back` trip: `on` between `left_on` and today; its animals get `open = false`.
- [ ] **Step 3: Came back:** for `sale`, `slaughter`, and `own_farm` before arrival; a reason is required. Adds a signed `adjustment` with `trip_id` for today per herd and per animal, and `insertLinkedAnimal` for tagged ones; outcome `came_back`. The trip row of a closed sale does not change, only its animal and head rows do. An animal can come back only once, and untagged heads only up to the number that left. When everything on an `own_farm` trip is back, the trip closes.
- [ ] **Step 4: Sale block:** `LivestockService.headEvent` refuses `sale`, and `HerdEventService.record` refuses `output` with `live_animal`, both with a `ConflictException`: `"Sales are recorded as a trip by a supervisor on the web. / Penjualan dicatat sebagai perjalanan oleh supervisor di web."` In `record`, check after the retry check, so a record that was already accepted is still answered as before.
- [ ] **Step 5:** Compile. **Commit** `feat(trip): leaving records the sale, no sale without a trip`

**Behaviour:** culls and deaths work as before; milk and egg output too; old sales stay; a refused phone sale sits in the conflict list with the text above.

---

### Task 5: Arrival at an own farm

**Files:** Modify `TripService.java`, `TripController.java`, `TripDtos.java`

**Interfaces, produces:**

```java
record ArrivedAnimal(UUID animalId, String outcome, String newTag, String reason)   // arrived, died, missing
record ArrivedHeads(UUID fromGroupId, int arrived, String reason)                   // the rest is lost
record ArriveRequest(LocalDate on, UUID toGroupId, List<ArrivedAnimal> animals, List<ArrivedHeads> untagged)
```

Routes, where `{farmId}` is the **receiving** farm: `GET /trips/arriving`, `POST /trips/{id}/arrive` (supervisor there, `Idempotency-Key`).

- [ ] **Step 1:** Only trips with `dest_farm_id = farmId`, the same organization and status `left`. These two routes read across farms; nothing else does. The reply holds the trip and its animals with last shots, but no paper photos.
- [ ] **Step 2:** In one transaction: lock the trip, then the receiving herd. The herd has the trip's species; `on` is between `left_on` and the receiving farm's today. Every animal and every herd's heads must be answered; `died`, `missing` and lost heads need a reason. Write `transfer_in` with `trip_id` for what arrived and `insertLinkedAnimal` with `since` = arrival; store the outcomes; close the trip.
- [ ] **Step 3:** Compile. **Commit** `feat(trip): arrival at another farm of the company`

**Behaviour:** a tag worn by another active animal there is 409 with the tag, and nothing is written until `newTag` is sent; an animal can return later with its old tag; a farm of another company sees nothing.

---

### Task 6: Web: trips, editor and papers

**Files:** Create `TripsPanel.tsx`, `TripEditor.tsx`, `TripPapers.tsx`, `TripView.tsx`; Modify `LivestockPanel.tsx` (tab "Trips" after "Vaccination", kept mounted in the same way), `api/client.ts`, `types/api.ts`, both i18n files

- [ ] **Step 1:** Types and client calls for all routes of Tasks 3 to 5.
- [ ] **Step 2:** `TripsPanel`: list with code, state, date, destination, heads and paper state; "Arriving" on top when there is something; "New trip" for supervisors. It opens `TripView` in place.
- [ ] **Step 3:** `TripEditor`: purpose, route with the regulation line and "ask your local vet office; rules can change", destination (a farm of the company for `own_farm`), vehicle, driver, planned date, animals by herd (tick boxes) and untagged heads. One id per open form, kept over retries; the form stays filled after a failed save.
- [ ] **Step 4:** `TripPapers`: one row per needed paper with missing, valid or expired; add any other paper; the certificate end date is filled as issue date + 30; photos are uploaded through the existing chunked attachment API and shown as in `ReportPhoto`.
- [ ] **Step 5:** `tsc` and build. **Commit** `feat(web): trips with animals and papers`

**Behaviour:** a field operator can read trips and add photos but sees no other buttons; blocks and warnings are named in words, never as codes; a load error is never shown as "no trips".

---

### Task 7: Web: leave, arrive, come back, print

**Files:** Create `TripLeave.tsx`, `TripArrival.tsx`, `TripPrint.tsx`; Modify `TripView.tsx`, `TripsPanel.tsx`, `style.css`, both i18n files

- [ ] **Step 1:** `TripLeave`: date (default the farm's today, may be earlier), animals to confirm, checks loaded again for that date. Blocks disable the button. Each warning has its own tick box. The page says what will be recorded, for example "8 heads are recorded as sold".
- [ ] **Step 2:** `TripArrival`, "Close trip" and "The truck came back" with a reason. The last one says what the new record does not bring along.
- [ ] **Step 3:** `TripPrint`: A4, spec 5.5, Bahasa Indonesia by default with an English switch that does not depend on the app language. The line "Bukan sertifikat resmi. Disiapkan oleh peternakan." is always printed. Missing facts print "belum ada data". Table heads repeat on each page. Extend the print rules in `style.css` without changing how labels and the morning sheet print.
- [ ] **Step 4:** `tsc` and build. **Commit** `feat(web): trip leaving, arrival and animal list print`

**Behaviour:** when the checks changed since the page loaded, the user sees the new ones and must confirm again; age is counted in months on the planned date.

---

### Task 8: Phone

**Files:** Create `trips_screen.dart`, `trip_detail_screen.dart`; Modify `ops_forms.dart`, `ops_labels.dart`, `ops_screen.dart`, `field_work_controller.dart`, `api_client.dart`, `local_database.dart`, `app.dart`, `home_screen.dart`, both `.arb` files

- [ ] **Step 1:** The output form offers only milk and egg, and says that a supervisor records sales as a trip. Labels for old `live_animal` records stay, so waiting ones can still be read and discarded.
- [ ] **Step 2:** Cache the trips as documents of kind `trip`, in their own try/catch like `vaccination_due`. The list and detail work offline, with the sync time.
- [ ] **Step 3:** Paper photos: a photo that was opened once is stored as a file under the database folder (`getDatabasesPath()/trip_photos/<attachmentId>`) and opens offline; the folder is wiped with the other farm data. A photo not opened before says so when offline.
- [ ] **Step 4:** Add a paper photo through the existing attachment queue with subject `trip_paper`; show "waiting to send".
- [ ] **Step 5:** `gen-l10n` and `analyze`: only the 1 known notice. **Commit** `feat(mobile): trips and paper photos offline`

**Behaviour:** an older server without `/trips` does not break the sync; the phone cannot create or leave a trip and says where to do it.

---

### Task 9: Docs and last check

**Files:** Modify `about_project.md`

- [ ] **Step 1:** Compile and build all three parts.
- [ ] **Step 2:** New section with the next free number (2.73 today, look again) under "Livestock": trips, papers per route with the source, sale block, arrival, coming back, print, roles, limits. Update the feature index, §2.30 (sales), §2.48 (routes, tables), §2.72 ("part B is not built") and the number register. Remove the todo line for part B. Name the existing tests that now fail and why.
- [ ] **Step 3:** New ideas for the todo list: buyer and price on a sale trip, a warning some days before a certificate ends, a QR code on the printed list that opens the trip.
- [ ] **Step 4: Commit** `docs: movement trips and papers`
