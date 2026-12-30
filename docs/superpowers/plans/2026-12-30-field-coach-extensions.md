# Field Coach Extensions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** slices A (tasks 1 and 2), B (tasks 3 and 4), and C (tasks 5, 6, and 7) are built.

**Goal:** Add common-mistake hints to work-order checklist items, offline Field Coach packs for post-harvest work, and opt-in sharing of drill badges with supervisors.

**Architecture:** Three independent slices, each on its own branch and shippable alone. Slice A adds one nullable column that travels through the existing work-order API. Slice B is phone-only content on the existing `field_coach/` structures. Slice C adds two small tables, three endpoints and one web tab, and uses the existing offline queue.

**Tech Stack:** PostgreSQL migrations, Spring Boot (`JdbcTemplate`), React + Vitest, Flutter + Riverpod.

**Spec:** the three "Worker Mastery" items in [about_project.md §4.3](../../../about_project.md#s-4-3). The design decisions below complete that spec.

## What the code shows

- **There are no work-order checklist templates.** `work_order_checklist_items` holds the items of one order. Reusable steps exist only in the web alert playbooks (`frontend/src/lib/alertPlaybooks.ts`). On the phone, supervisors type each item. The web "New order" form always sends an empty checklist.
- Drill progress is stored per user in the phone's `app_settings` and is deleted at sign-out. `completedAt` changes on every attempt, so it means "last practised", not "date earned".
- Zones on the phone carry `cropCode`, so the harvest form can choose the right guide. `COCOA`, `COFFEE` and `PADI` are existing crop codes (`086`).
- The phone has no carcass, cold-room or compost form, so those guides need another entry point.
- Crew workers have an optional `user_id`, but the web form for adding a worker does not send one. Readiness is therefore shown per farm member, not per crew.

## Decisions

| # | Decision | Reason |
|---|---|---|
| 1 | The hint belongs to the checklist item. No template library is built. | A template library is a larger feature than the idea describes. |
| 2 | A hint is plain text in one language, like the item label. Playbook hints use the language of the person creating the order. | Same behaviour as labels today. |
| 3 | The web "New order" form does not gain a checklist editor. | It has none today, and the idea does not ask for one. |
| 4 | Coach packs contain **no numeric limits** (temperature, moisture, days). They point to the farm's own limit. | Limits need expert sign-off, and a wrong number in a drill teaches a wrong habit. |
| 5 | New drills form a separate "Post-harvest" group with its own count. The profile tile still counts the core six. | Otherwise a palm worker with all badges drops from 6/6 to 6/10. |
| 6 | Sharing is off by default and is set per person and per farm. Turning it off deletes the shared rows. | The rows are voluntary personal data, not an operational record. This is a deliberate exception to append-only. |
| 7 | Only earned badges are shared. Scores and failed attempts stay on the phone. | Coaching, not surveillance. |
| 8 | A member who does not share is shown as "Not shared", never as untrained. Badges do not affect task assignment, pay or ranking. | Absence of data is not a failure. |

## Global Constraints

- Every user-facing string goes in `mobile/lib/l10n/app_en.arb` and `app_id.arb`, or `frontend/src/i18n/en.ts` and `id.ts`, with full EN/ID key parity. Playbook text stays in `alertPlaybooks.ts`, which already holds both languages.
- `field_coach/` imports no network code; an existing test checks this. Slice C sync code lives outside that folder.
- Advisory only and non-diagnostic. No guide declares meat, grain or compost safe or fit for sale.
- Touch targets are at least 48dp. No overflow at text scale 1.5 on a 360×640 screen.
- Migrations use the next free number at merge time (`115` and `116` when this was written) and end with `call public.apply_api_policies();`.
- New tables and columns get rows in `supabase/seed/099_full_demo_dev_seed.sql` (fixed UUIDs, `on conflict do nothing`).
- When a slice ships, move its description to Part 2 of `about_project.md`, add its migration to Part 1, and delete its item from §4.3.
- Tests: `flutter test <file>` in `mobile/`; `npx vitest run <file>` in `frontend/`; `mvn test -Dtest=<Class>` in `backend/`. API tests need `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER` and `BUMI_IT_DB_PASSWORD`.

## Review Focus

1. A badge upload waiting in the queue is sent after the person turned sharing off: nothing is stored (Task 5).
2. A person signs out, signs in again and earns one badge: badges shared earlier are kept (Task 5).
3. A phone holds a cached work order or draft saved before the update: it opens with no hint and no error (Task 2).
4. A newer phone shares a drill the web does not know: the web shows "Other drill", never the raw code (Task 7).
5. A shared phone changes user: the second person's sharing switch is off (Task 6).

---

## Slice A: hints on checklist items (`S`)

### Task 1: Store and return the hint, and fill it from playbooks

**Files:**
- Create: `supabase/migrations/115_checklist_item_hints.sql`
- Modify: `backend/src/main/java/com/bumi/agropastura/dto/FieldOpsDtos.java`, `backend/src/main/java/com/bumi/agropastura/service/WorkOrderService.java`
- Modify: `frontend/src/types/api.ts`, `frontend/src/lib/alertPlaybooks.ts`, `frontend/src/components/AlertsPanel.tsx`
- Modify: `supabase/seed/099_full_demo_dev_seed.sql`
- Test: `FieldOpsApiTest.java`, `ContractTest.java`, `alertPlaybooks.test.ts`, `AlertsPanel.test.tsx`

**Interfaces:**
- Produces: column `watch_out text`, null or 1–200 characters after trimming
- Produces: `ChecklistItemDto(UUID id, int position, String label, boolean required, boolean done, OffsetDateTime doneAt, String watchOut)`
- Produces: `ChecklistItemRequest(String label, Boolean required, @Size(max = 200) String watchOut)`
- Produces: JSON key `watchOut`, and `AlertPlaybook.watchOut?: Record<Locale, readonly (string | null)[]>`, matched to `steps` by index

- [ ] **Step 1: Write the failing API test** `create_checklistHint_isTrimmed_andBlankBecomesNull`: create an order with hints `"  Do not guess  "`, `"   "` and none. Expect `$.checklist[0].watchOut` = `"Do not guess"`, and null for the other two. A 201-character hint returns 400.
- [ ] **Step 2: Run it.** `mvn test -Dtest=FieldOpsApiTest`. Expected: the new test fails.
- [ ] **Step 3: Write the migration and update the DTOs and `WorkOrderService`** (`create` and `item`).

```sql
alter table work_order_checklist_items
    add column watch_out text
        check (watch_out is null or length(btrim(watch_out)) between 1 and 200);
call public.apply_api_policies();
```

- [ ] **Step 4: Write the failing web tests.** In `alertPlaybooks.test.ts`: where `watchOut` exists, its EN and ID arrays have the same length as `steps`, nulls sit at the same positions, and every hint is at most 200 characters. In `AlertsPanel.test.tsx`: creating an order from `FEED_RUNWAY_LOW` sends the hint on item 1 and `watchOut: null` on item 2.
- [ ] **Step 5: Add `watchOut: string | null` to `ChecklistItem` in `api.ts`, and add these playbook hints.** All other steps are null.

| Playbook | Step | EN | ID |
|---|---|---|---|
| `FAUNA_HEAT_CRITICAL` | 2 | A full trough can still be too hot or dirty. Touch and look. | Bak penuh bisa saja panas atau kotor. Sentuh dan lihat airnya. |
| `FAUNA_HEAT_WARNING` | 3 | Write down what you saw, not what you think the illness is. | Catat yang terlihat, bukan dugaan penyakitnya. |
| `CRITICAL_DEFICIT` | 1 | No reading is not the same as zero rain. | Tidak ada data bukan berarti hujan nol. |
| `LOW_MOISTURE_WARN` | 1 | Do not check only the edge of the plot. | Jangan hanya memeriksa pinggir petak. |
| `FEED_RUNWAY_LOW` | 1 | Count opened sacks by weight, not as full sacks. | Timbang karung yang sudah dibuka, jangan dihitung penuh. |
| `VACCINATION_DUE` | 2 | Do not leave the vaccine box open while you check labels. | Jangan biarkan kotak vaksin terbuka saat memeriksa label. |

- [ ] **Step 6: Add a dev seed order** in `099` with three items, two of them with hints.
- [ ] **Step 7: Run** `mvn test -Dtest=FieldOpsApiTest+ContractTest` and `npx vitest run src/lib/alertPlaybooks.test.ts src/components/AlertsPanel.test.tsx`. Expected: all pass.
- [ ] **Step 8: Commit** `feat(work-orders): optional common-mistake hint on checklist items`.

### Task 2: Enter and show the hint on the phone

**Files:**
- Modify: `mobile/lib/features/work/work_models.dart`, `mobile/lib/features/work/work_order_screen.dart`, `mobile/lib/features/tasks/create_work_order_screen.dart`, both `.arb` files
- Test: `mobile/test/field_work_test.dart`, `mobile/test/work_screens_widget_test.dart`, `mobile/test/alert_detail_and_supervisor_tools_test.dart`

**Interfaces:**
- Consumes: JSON key `watchOut` from Task 1
- Produces: `ChecklistItem.watchOut` (`String?`), kept by `copyWith`, `toJson` and `fromJson`

- [ ] **Step 1: Write the failing tests.**
  - `checklist item keeps watchOut through json and copyWith`; JSON without the key gives null.
  - `work order shows hint only where one exists`: two items, one hint; `find.text('Hindari: Jangan ditebak')` finds one widget in ID.
  - `create order sends trimmed hint and omits blank`: the queued body has `watchOut` on item 1 and no such key on item 2.
  - `draft saved without watchOut still opens`: the label is restored and the hint field is empty.
- [ ] **Step 2: Run them.** Expected: they fail.
- [ ] **Step 3: Show the hint** under the required/optional line in the `CheckboxListTile` subtitle, with a warning icon and `context.colors.warningDark`. String `workWatchOut`: EN `Watch out: {hint}`, ID `Hindari: {hint}`.
- [ ] **Step 4: Add an optional second text field** (maximum 200 characters) under each item in the create screen, and include it in `_ChecklistDraft`, the saved draft and the request body. String `woCreateChecklistWatchOut`: EN `Common mistake to avoid (optional)`, ID `Kesalahan yang perlu dihindari (opsional)`.
- [ ] **Step 5: Run the three test files and `l10n_parity_test.dart`.** Expected: all pass.
- [ ] **Step 6: Commit** `feat(mobile): show and enter checklist hints`.

---

## Slice B: post-harvest Field Coach packs (`M`, estimated `S` in §4.3)

The code is small; writing and reviewing about 150 strings in two languages is the larger part. The implementer writes the Indonesian text and wrong answers from the English facts below. An agronomist and a meat or cold-chain specialist must review the text before field use (§4.1, `A1`).

### Task 3: Five SOPs and four visual guides

**Files:**
- Modify: `mobile/lib/features/field_coach/sop_data.dart`, `mobile/lib/features/ops/ops_screen.dart`, `mobile/lib/features/help/care_guide_screen.dart`, both `.arb` files
- Create: `mobile/lib/features/field_coach/post_harvest_guides.dart`
- Test: `mobile/test/field_coach_test.dart`, `mobile/test/care_guide_test.dart`, `mobile/test/typography_contrast_test.dart`

**Interfaces:**
- Produces: `FieldCoachTopic` values `cocoaFermentation`, `coffeeFermentation`, `paddyDrying`, `carcassChilling`, `compostTurning`
- Produces: `FieldCoachTopic? postHarvestTopicForCrop(String? cropCode)`: `COCOA`, `COFFEE` and `PADI` map to their topic; anything else gives null
- Produces: `enum PostHarvestGuide { cocoaCutTest, paddyDryness, carcassCondition, compostSqueeze }` and `Future<void> showPostHarvestGuideSheet(BuildContext context, PostHarvestGuide guide)`. One data-driven sheet draws all four.

**SOP content**

| Topic | Four steps | Watch out |
|---|---|---|
| Cocoa fermentation | Use ripe, healthy pods and remove placenta and spoiled beans. Fill a clean box with drain holes and cover it. Turn the whole mass on the farm's schedule, moving outside beans to the middle. Check by cutting sample beans, then dry at once. | Do not mix beans from different days in one box. |
| Coffee fermentation | Sort out unripe and floating cherries. Pulp on the day of picking. Ferment in clean water or a clean tank until the slippery layer rubs off. Wash well and dry in a thin layer. | Do not leave it overnight unchecked; too long gives a sour taste. |
| Paddy drying | Thresh soon after cutting. Spread evenly on a clean mat or floor. Stir often and cover before rain. Measure several samples with a meter before storing. | Do not judge dryness by hand feel alone or store warm grain. |
| Carcass chilling | Wash hands and tools and keep the carcass off the floor. Move it to the chiller without delay. Hang with space between carcasses. Record the time and temperature against the farm's limit. | Do not load warm carcasses against cold ones. |
| Compost turning | Measure temperature deep in several places. Do the squeeze test for moisture. Turn so the outside goes to the middle. Record the date, temperature and smell. | Do not measure only the surface, or call it ready because it looks dark. |

**Visual guide rows**

| Guide | Rows (what you see → what to do) |
|---|---|
| `cocoaCutTest` | Slate grey and solid → under-fermented, tell the supervisor. Mostly violet → partly fermented, keep checking. Brown with open cracks → well fermented, go to drying. Very dark with a bad smell → over-fermented, keep separate. |
| `paddyDryness` | Green, chalky grain → not mature, keep separate. Bends or dents when bitten → still wet, keep drying. Breaks cleanly → may be ready, confirm with a meter. Musty or discoloured → keep separate, tell the supervisor. |
| `carcassCondition` | Dry surface, normal smell → continue and record. Wet or dripping surface → check spacing and airflow. Dirt or hair visible → hold, tell the supervisor. Sticky surface, green colour or bad smell → hold, do not sell, call the authorised inspector. |
| `compostSqueeze` | Crumbles, no moisture → too dry. Holds shape with a few drops → suitable. Water runs out → too wet, add dry material and turn. Rotten or ammonia smell → turn and tell the supervisor. |

- [x] **Step 1: Write the failing tests.**
  - Each new topic has four non-empty steps and a watch-out in EN and ID.
  - `postHarvestTopicForCrop` returns the mapped topics, and null for `OIL_PALM` and null.
  - `post-harvest text contains no digits`: no step, watch-out or guide row matches `[0-9]` in EN or ID.
  - The harvest form shows a second chip for a `PADI` zone and only the existing chip for a zone without a crop code.
  - The Care Guide lists all five SOPs and four guides, and a tap opens the sheet.
  - The four guides join the existing 1.3, 1.4 and 1.5 text-scale loop.
- [x] **Step 2: Run them.** Expected: they fail.
- [x] **Step 3: Add the SOPs and guides.** `FieldCoachChip` gains an optional `label`, so the second harvest chip can name its topic. Every guide row has text, so colour is never the only signal. The carcass sheet states that it does not replace meat inspection.
- [x] **Step 4: Add a "Post-harvest guides" (*Panduan pascapanen*) section** to `CareGuideScreen`, visible in the `all` domain. This is the only entry point for carcass and compost.
- [x] **Step 5: Run the three test files and `l10n_parity_test.dart`.** Expected: all pass.
- [x] **Step 6: Commit** `feat(mobile): post-harvest Cara Benar guides`.

### Task 4: Four post-harvest drills

**Files:**
- Modify: `drill_data.dart` and `field_drills_screen.dart` in `mobile/lib/features/field_coach/drills/`, `mobile/lib/features/profile/profile_screen.dart`, both `.arb` files
- Test: `mobile/test/field_drills_test.dart`

**Interfaces:**
- Produces: `enum DrillPack { core, postHarvest }`, and `FieldDrill.pack` with default `DrillPack.core`
- Produces: drill ids `cocoa_coffee_fermentation`, `paddy_drying`, `carcass_chilling`, `compost_turning`. These are permanent because Slice C stores them.

| Drill | Question → correct answer |
|---|---|
| `cocoa_coffee_fermentation` | Why turn the cocoa box? → So all beans ferment evenly. / New beans arrive tomorrow? → Use a separate box. / When is coffee ready to wash? → When the slippery layer rubs off. |
| `paddy_drying` | Rain is coming? → Cover the grain now. / How do you confirm dryness? → Meter readings from several samples. / Meter not available? → Record it as not measured; do not guess. |
| `carcass_chilling` | Where does a warm carcass go? → In the chiller with space around it. / The temperature is above the farm's limit? → Record it and tell the supervisor now. / A carcass smells bad? → Hold it and call the authorised inspector. |
| `compost_turning` | Where do you measure temperature? → Deep, in several places. / Water runs out when squeezed? → Add dry material and turn. / The pile looks dark? → Still wait for the quality check. |

- [x] **Step 1: Write the failing tests.** The catalog has 10 drills with unique ids, 6 core and 4 post-harvest; each has 3 questions with 3 options in EN and ID. The hub shows `6 / 6` for core and `0 / 4` for post-harvest when only the core badges are earned. The profile tile shows `6 / 6`. Correct answers within one new drill are not all at the same position.
- [x] **Step 2: Run them.** Expected: they fail. Also update the existing tests that expect exactly six drills.
- [x] **Step 3: Add the drills and a second hub section** titled "Post-harvest" (*Pascapanen*). The summary card and the profile tile count `DrillPack.core` only.
- [x] **Step 4: Run** `flutter test test/field_drills_test.dart test/typography_contrast_test.dart test/l10n_parity_test.dart`. Expected: all pass.
- [x] **Step 5: Commit** `feat(mobile): post-harvest field drills`.

---

## Slice C: opt-in badge sharing (`M`, estimated `S` in §4.3)

This touches the database, server, phone and web, so it is more than one day. Build it after Slice B if both are approved, so the web labels cover all ten drills.

### Task 5: Tables and API

**Files:**
- Create: `supabase/migrations/116_field_drill_sharing.sql`
- Create: `FieldDrillController.java`, `FieldDrillService.java`, `FieldDrillDtos.java` in `backend/src/main/java/com/bumi/agropastura/fielddrills/`
- Modify: `supabase/seed/099_full_demo_dev_seed.sql`
- Test: `backend/src/test/java/com/bumi/agropastura/fielddrills/FieldDrillApiTest.java`

**Interfaces** (all under `/api/v1/farms/{farmId}/field-drills`, scope `field_ops`, access check as in `CrewController.require`):
- `POST /sharing` `{enabled: boolean}` → `MyDrillsDto`. Field operator or above, own row only.
- `POST /badges` `{badges: [{drillId, lastPractisedAt}]}` (maximum 50) → `MyDrillsDto`. Own rows only.
- `GET /mine` → `MyDrillsDto(boolean sharing, List<DrillBadgeDto> badges)`
- `GET /readiness` → `List<MemberReadinessDto(UUID userId, String displayName, boolean sharing, List<DrillBadgeDto> badges)>`. Supervisor or above; active members only, from `MemberService.list`.
- `DrillBadgeDto(String drillId, OffsetDateTime lastPractisedAt)`

```sql
create table field_drill_shares (
    farm_id    uuid not null references farms(id),
    user_id    uuid not null references auth.users(id),
    shared_at  timestamptz not null default now(),
    primary key (farm_id, user_id)
);
create table field_drill_badges (
    farm_id           uuid not null,
    user_id           uuid not null,
    drill_id          text not null check (drill_id ~ '^[a-z0-9_]{1,40}$'),
    last_practised_at timestamptz not null,
    primary key (farm_id, user_id, drill_id),
    foreign key (farm_id, user_id)
        references field_drill_shares(farm_id, user_id) on delete cascade
);
```

Enable row level security on both tables and `grant select … to authenticated`, as `112` does. Select is allowed for the person's own rows (`user_id = auth.uid()`) or for `auth_has_farm_role(farm_id, 'supervisor')`. End the file with `call public.apply_api_policies();`.

- [ ] **Step 1: Write the failing tests.**
  - `sharing_isOffByDefault`: `/mine` gives `sharing: false` and no badges.
  - `badges_withoutSharing_storeNothing`: 200, and `/mine` is still empty.
  - `badges_merge_andKeepLatestDate`: posting A then B keeps both; an older date for A does not replace the newer one.
  - `turningOff_deletesBadges`: turning sharing on again starts empty.
  - `readiness_supervisorOnly_andFarmIsolated`: operator 403, another farm 403, supervisor sees non-sharers with `sharing: false`.
  - `badges_refusesBadIdAndFutureDate`: `"Bad Id"` gives 400, and so does a date one day ahead (use `WorkOrderService.deviceTime`).
- [ ] **Step 2: Run** `mvn test -Dtest=FieldDrillApiTest`. Expected: they fail.
- [ ] **Step 3: Write the migration, service and controller.** `/badges` locks the share row first (`select … for update`) and returns without writing if it is missing. The upsert uses `greatest(old, new)`. Both POST endpoints use `IdempotencyService.executeAtomic`.
- [ ] **Step 4: Add seed rows** in `099`: one sharing operator with three badges and one sharing supervisor with none.
- [ ] **Step 5: Run the test again.** Expected: all pass. Regenerate the OpenAPI file if `OpenApiTest` reports a difference.
- [ ] **Step 6: Commit** `feat(field-drills): opt-in badge sharing API`.

### Task 6: Sharing switch and offline queue on the phone

**Files:**
- Create: `mobile/lib/features/work/drill_sharing.dart`
- Modify: `field_drills_screen.dart` and `drill_runner_screen.dart` in `mobile/lib/features/field_coach/drills/`, `mobile/lib/features/work/field_work_controller.dart`, `mobile/lib/features/work/sync_sheet.dart`, `mobile/lib/features/profile/profile_screen.dart`, `mobile/lib/features/farm_context/farm_context_provider.dart`, the API client in `mobile/lib/core/network/`, both `.arb` files
- Test: `mobile/test/drill_sharing_test.dart`

**Interfaces:**
- Consumes: the endpoints from Task 5
- Produces: `drillSharingProvider`, a `StateNotifierProvider<DrillSharingController, bool>` with `Future<void> setSharing(bool on)` and `Future<void> onBadgesChanged(Map<String, DrillProgress> progress)`
- Produces: setting key `drill_share:<userId>:<farmId>`, and queue types `field_drill_sharing` and `field_drill_badges`, both in group `field_drills` with `holdOnRefusal: false`

- [ ] **Step 1: Write the failing tests.**
  - `sharing is off for a new user and nothing is queued when a badge is earned`
  - `turning on queues sharing then earned badges only`: a drill with `passed: false` is not in the body.
  - `earning a badge while sharing queues one badge upload`
  - `turning off queues sharing false after earlier uploads`
  - `sign-out removes the setting, and the next user starts off`
  - `opening the hub online takes the switch state from /mine`, unless a `field_drill_sharing` record is still queued. Then the local value wins.
- [ ] **Step 2: Run** `flutter test test/drill_sharing_test.dart`. Expected: they fail.
- [ ] **Step 3: Build the controller** on two new public methods of `FieldWorkController`, `queueDrillSharing(bool enabled)` and `queueDrillBadges(List<Map<String, Object?>> badges)`, which call its private `_enqueue`. `lastPractisedAt` is `DrillProgress.completedAt`. The runner calls `onBadgesChanged` after `recordResult`. `signOut` deletes every `drill_share:<userId>:` key, next to `DrillProgressStore.wipe`.
- [ ] **Step 4: Add the switch** under the summary card in the hub, visible only when the active farm has the `field_ops` module and scope. Add labels for both queue types in `sync_sheet.dart` and `profile_screen.dart`.

| Key | EN | ID |
|---|---|---|
| `fdShareTitle` | Share my badges with my supervisor | Bagikan lencana saya ke supervisor |
| `fdShareBody` | Off by default. Only earned badges and the last practice date are shared for this farm, never scores. Turn it off to delete them. | Awalnya nonaktif. Hanya lencana yang diraih dan tanggal latihan terakhir yang dibagikan untuk kebun ini, bukan nilai. Matikan untuk menghapusnya. |

- [ ] **Step 5: Run** the new test with `field_drills_test.dart`, `field_coach_test.dart`, `sync_engine_test.dart`, `local_database_wipe_test.dart` and `l10n_parity_test.dart`. Expected: all pass, including the "no network code" check.
- [ ] **Step 6: Commit** `feat(mobile): opt-in badge sharing`.

### Task 7: Crew readiness on the web

**Files:**
- Create: `frontend/src/components/DrillReadiness.tsx`, `frontend/src/components/DrillReadiness.test.tsx`
- Modify: `frontend/src/components/FieldDataPages.tsx`, `frontend/src/api/client.ts`, `frontend/src/types/api.ts`, `frontend/src/i18n/en.ts`, `frontend/src/i18n/id.ts`

**Interfaces:**
- Consumes: `GET /readiness` from Task 5
- Produces: `api.drillReadiness(farmId): Promise<MemberReadiness[]>` and `DrillReadinessView({ members, locale })`
- Produces: a supervisor-only `readiness` tab in the Work page, next to `crews`

- [ ] **Step 1: Write the failing tests.**
  - One row per member, with badge labels and last-practised dates.
  - A non-sharing member shows "Not shared" (*Tidak dibagikan*); a sharing member without badges shows "No badges yet" (*Belum ada lencana*).
  - The coverage line for 5 members with 3 sharing and 2 holding `safe_spraying` reads "2 of 3 sharing members" (*2 dari 3 anggota yang berbagi*).
  - With nobody sharing, an empty state explains how a worker turns sharing on, and no percentage appears.
  - An unknown `drillId` shows "Other drill" (*Latihan lain*).
  - A field operator does not see the tab.
- [ ] **Step 2: Run** `npx vitest run src/components/DrillReadiness.test.tsx`. Expected: they fail.
- [ ] **Step 3: Build the view.** Members keep the server's name order; there is no sorting by badge count. Above the table: "Badges support coaching. They are not a certificate or a performance score." (*Lencana untuk pembinaan, bukan sertifikat atau penilaian kinerja.*)
- [ ] **Step 4: Run** `npx vitest run` and `npm run build`. Expected: all pass.
- [ ] **Step 5: Commit** `feat(web): crew readiness from shared badges`.

---

## Order and open points

Recommended order: **A, B, C**. A and B are independent and can run side by side, but both edit the `.arb` files, so merge one before the other. C comes last.

| Who | What | Blocks |
|---|---|---|
| Owner | Review the decisions, mainly 1 (no template library), 4 (no numbers) and 6 (opt-out deletes) | everything |
| Agronomist; meat or cold-chain specialist | Review the Slice B text | field use of Slice B |
| Anyone | Check on a physical phone: glove-size targets, sunlight contrast, offline then online | release of A, B and C |
