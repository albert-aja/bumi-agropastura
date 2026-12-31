# Drafts and Photo Recovery for Secondary Forms: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mill ticket, truck load, fire stop, pond preparation and stock usage keep half-typed input, and camera photos survive Android killing the app.

**Architecture:** The five forms adopt the existing `FormDraftMixin` (`mobile/lib/features/work/form_draft.dart`), which already serves `OpsScreen`, `ReportScreen` and two aquaculture forms. Photo recovery is added once, inside that mixin, with a stored marker naming the form that opened the camera. The four full-screen forms also get `UnsavedChangesGuard`.

**Tech Stack:** Flutter, Riverpod, encrypted sqflite, `image_picker`.

**Spec:** the `P2` item "Extend drafts to remaining secondary forms" in [about_project.md §4.2](../../../about_project.md#s-4-2). There is no separate design document; the decisions are below.

**Status:** tasks 1 to 6 built and tested; task 7 step 2 (check on a real Android phone) is open, no phone was attached.

## What the code does today

- **Photo recovery is not connected.** `recoverLostCameraPhoto()` (`mobile/lib/core/utils/photo_recovery.dart`) has no caller except a test. `about_project.md` says `OpsScreen` and `CreateWorkOrderScreen` use it, but neither takes photos.
- **"Discard" does not discard.** `UnsavedChangesGuard` only closes the screen. The draft stays and returns when the form is next opened.
- `ReportScreen` has drafts and photos, but no recovery.
- `StockScreen` itself is only a list. The form is `StockUseScreen` in the same file.

## Decisions

| # | Decision | Reason |
|---|---|---|
| 1 | Use `FormDraftMixin`; leave `CreateWorkOrderScreen` on its own draft code | The mixin is the majority pattern. Moving a working screen adds risk without benefit. |
| 2 | Store which form opened the camera | Android returns a lost photo without saying who asked for it. Without a marker, a mill ticket could receive a fire photo. |
| 3 | Include `ReportScreen` in photo recovery | It already uses the mixin, so it needs only two small changes. |
| 4 | "Discard" deletes the draft, also in `OpsScreen` and `CreateWorkOrderScreen` | The button should do what it says. This changes existing behaviour. |
| 5 | A restored form keeps its original time, and a fire stop its original position | These forms do not show a time. A ticket typed on Monday and saved on Tuesday would otherwise be recorded as weighed on Tuesday. |
| 6 | Pond preparation gets a draft but no Back dialog | It is one tab of five; the sibling tabs have no dialog, and the draft already protects the input. |

**Out of scope:** `AquaHealthVisitForm`, `InternalTransferFormScreen`, `SoilTestFormScreen`, `MaterialRequestScreen`, `LineAttributeFormScreen`, `PowerLimitFormScreen` (not named in the item); lost photos in `WorkOrderScreen` and `TripDetailScreen` (they queue the photo at once and have no form draft); possible duplicate records when a record is queued but its photo copy then fails.

## Global Constraints

- No new user-facing strings. Reuse `draftRestored`, `draftClear`, `unsaved*`, `localSaveFailed`. If one becomes necessary, add it to both `app_en.arb` and `app_id.arb`.
- No database migration, server change or new dependency.
- A draft problem must never stop a form from opening or saving.
- Call `finishDraft()` only after the record is queued successfully.
- Every new draft must be cleared by `FormDraftStore.wipeAll` (keep the `draft:` prefix).
- Run commands from `mobile/`. Do not include unrelated working-tree changes in commits.

## Review Focus

1. **A saved choice is no longer offered** (truck load closed, zone or item removed): the form must not submit the hidden value. Tasks 2, 3 and 4.
2. **Two forms, one lost photo:** only the form that opened the camera receives it. Task 1.
3. **Draft from an earlier patrol:** a new patrol starts empty. Task 5.
4. **Draft saved, then restored a day later:** original time and position are sent. Tasks 2, 3, 5 and 6.
5. **Photo file removed by Android since the draft was saved:** the form opens without the photo. Tasks 2 and 5.

---

### Task 1: Shared photo recovery and a working "Discard"

**Files:**
- Modify: `mobile/lib/core/db/form_draft_store.dart`, `mobile/lib/features/work/form_draft.dart`, `mobile/lib/features/work/field_work_controller.dart`, `mobile/lib/widgets/ui/unsaved_changes_guard.dart`, `mobile/lib/features/work/report_screen.dart`, `mobile/lib/features/ops/ops_screen.dart`, `mobile/lib/features/tasks/create_work_order_screen.dart`
- Test: `mobile/test/form_draft_test.dart`, `mobile/test/wave_2b_followup_test.dart`

**Interfaces (produced):**

```dart
// FormDraftStore; one marker per person, under draft:<userId>:pending_photo
Future<void> markPhotoPending(String formKey);
Future<bool> takePendingPhoto(String formKey); // true and removed only if the marker names formKey
Future<void> clearPendingPhoto();

// field_work_controller.dart, next to photoCaptureProvider
final lostPhotoProvider = Provider<Future<CapturedPhoto?> Function()>(...); // wraps recoverLostCameraPhoto()

// FormDraftMixin
Future<CapturedPhoto?> captureDraftPhoto();       // replaces direct use of photoCaptureProvider
void applyRecoveredPhoto(CapturedPhoto photo) {}  // forms with photos override this

// form_draft.dart; photos as {'path', 'mimeType'}, null if malformed or the file is gone
Map<String, Object?> encodePhoto(CapturedPhoto photo);
CapturedPhoto? decodePhoto(Object? value);

// UnsavedChangesGuard
final Future<void> Function()? onDiscard;         // awaited before the pop
```

- [ ] **Step 1: Write the failing tests**
  - `pending photo belongs to one form`: after `markPhotoPending('a:f')`, `takePendingPhoto('b:f')` is false, `takePendingPhoto('a:f')` is true, and a second call is false.
  - `wipeAll drops the pending photo marker`.
  - `report gets back a photo lost to a killed app`: store the marker for `report:inspection::f`, override `lostPhotoProvider` with a temporary file, open `ReportScreen(kind: 'inspection')`, then `(await store.read('report:inspection::f'))!['photos']` has one entry.
  - `no marker means the camera is not asked`: `lostPhotoProvider` is called 0 times.
  - `Discard runs onDiscard, then closes`: extend the guard test in `wave_2b_followup_test.dart`.
  - `a discarded irrigation entry does not come back`: type `45`, go back, tap **Discard**, reopen; `find.text('45')` finds nothing.
- [ ] **Step 2:** Run `flutter test test/form_draft_test.dart test/wave_2b_followup_test.dart`. Expected: the new tests fail.
- [ ] **Step 3: Implement the interfaces**
  - `captureDraftPhoto()`: mark, capture, and clear the marker in `finally`. The marker then survives only a killed process. With drafts unavailable, only capture. A marker failure must not stop the camera.
  - `_openDraft()`: after the draft is applied and `mounted` is checked, call `takePendingPhoto`. If true, read `lostPhotoProvider` and, if a photo is returned, call `applyRecoveredPhoto` inside `setState`. This must also run when no draft data exists.
  - Share the PNG/JPEG decision between `photoCaptureProvider` and `lostPhotoProvider`.
- [ ] **Step 4: Connect the existing screens**
  - `ReportScreen`: use `captureDraftPhoto()`, override `applyRecoveredPhoto`, use `encodePhoto`/`decodePhoto`.
  - `OpsScreen`: `onDiscard: finishDraft`. `CreateWorkOrderScreen`: `onDiscard: _clearDraft`.
- [ ] **Step 5:** Run the Step 2 command and `flutter test test/work_screens_widget_test.dart`. Expected: all pass.
- [ ] **Step 6:** Commit: `feat(mobile): recover lost camera photos and make Discard drop the draft`

### Task 2: Mill ticket

**Files:**
- Modify: `mobile/lib/features/harvest/mill_ticket_screen.dart`
- Test: create `mobile/test/secondary_form_drafts_test.dart`

**Interfaces:** consumes Task 1. The test file provides `openDb`, `settleDb` and `formApp(Widget form, {FieldWorkState? work, List<Override> overrides})`, following the helpers in `form_draft_test.dart`; Tasks 3 to 6 use them. Open the form by pushing it from a start page so that closing it can be tested.

- [ ] **Step 1: Write the failing tests**
  - `mill ticket comes back`: enter ticket number `T-9` and gross `8000`, remove the widget, reopen; both values and `Draft restored` are shown. **Clear** removes them.
  - `recovered ticket photo is attached`: with the marker for `millTicket:f`, `Ticket photo attached` is shown.
  - `missing photo file is ignored`: a draft with a nonexistent path opens with `Add ticket photo`.
  - `closed load blocks Save`: a complete draft whose `loadId` is not in `openLoads` has a disabled Save button.
  - `restored ticket keeps its time`: a complete draft with `at: '2026-12-01T03:00:00.000Z'` queues a body whose `weighedAt` is that instant.
  - `saved ticket leaves no draft` and `Back asks before leaving`.
- [ ] **Step 2:** Run `flutter test test/secondary_form_drafts_test.dart`. Expected: FAIL.
- [ ] **Step 3: Implement**
  - `draftName`: `'millTicket'`.
  - Draft keys: `loadId`, `millId`, `ticketNo`, `gross`, `tare`, `deduction`, `gradeKg` and `gradePct` (maps by reason), `photo`, `at`. Leave out blanks. `at` alone does not count as input: return `{}`.
  - Time: `DateTime? _restoredAt`, set in `applyDraft` and cleared in `resetForm`. Write `at` as `_restoredAt ?? DateTime.now()` in UTC; build `weighedAt` from the same expression.
  - `_build()` passes `loadId` and `millId` only if they are currently offered in the lists.
  - Put `draftGeneration` in the dropdown keys; show `DraftBanner` first; wrap the `Scaffold` in `UnsavedChangesGuard(isDirty: !_busy && draftData().isNotEmpty, onDiscard: finishDraft)`.
  - Call `finishDraft()` between `submitMillTicket` and `pop`.
- [ ] **Step 4:** Run the Step 2 command and `flutter test test/harvest_test.dart`. Expected: all pass.
- [ ] **Step 5:** Commit: `feat(mobile): keep mill ticket drafts and photos`

### Task 3: Truck load

**Files:**
- Modify: `mobile/lib/features/harvest/truck_load_screen.dart`
- Test: `mobile/test/secondary_form_drafts_test.dart`

- [ ] **Step 1: Write the failing tests**
  - `truck load comes back`: plate `BK 1` and 120 bunches for zone `z1` are restored.
  - `removed zone is not sent`: a draft with `z1: '120'` and `gone: '50'`, with only `z1` in `work.zones`, queues lines for `z1` only.
  - `restored load keeps its time`: as in Task 2, for `loadedAt`.
  - `failed save keeps the draft`: `submitTruckLoad` throws; `localSaveFailed` is shown, Save is enabled again, and the draft still exists.
- [ ] **Step 2:** Run `flutter test test/secondary_form_drafts_test.dart`. Expected: the new tests fail.
- [ ] **Step 3: Implement**
  - `draftName`: `'truckLoad'`. Draft keys: `plate`, `driver`, `zones` (zone id to text), `at` (same rule as Task 2).
  - Filter zones in `_build()`, not in `applyDraft`: after a cold start the zone list may load later than the draft.
  - Add the `try`/`catch` that `MillTicketScreen._save` already has; it is missing here, so a failed save leaves the button disabled.
  - Banner, guard and `finishDraft()` as in Task 2.
- [ ] **Step 4:** Run the Step 2 command. Expected: all pass.
- [ ] **Step 5:** Commit: `feat(mobile): keep truck load drafts`

### Task 4: Stock usage

**Files:**
- Modify: `mobile/lib/features/stock/stock_screen.dart` (`StockUseScreen` only)
- Test: `mobile/test/secondary_form_drafts_test.dart`

- [ ] **Step 1: Write the failing tests**
  - `stock usage comes back`: quantity `5`, target type and target are restored.
  - `each item has its own draft`: a draft for `item-1` does not appear for `item-2`.
  - `opening an item is not input`: `StockUseScreen(itemId: 'item-1')` left untouched stores no draft, and Back does not ask.
  - `finished work order is not sent`: a draft whose target is no longer offered shows `opsInvalid` on Save and does not call `consume`.
  - `failed save keeps the draft`: as in Task 3.
- [ ] **Step 2:** Run `flutter test test/secondary_form_drafts_test.dart`. Expected: the new tests fail.
- [ ] **Step 3: Implement**
  - `draftName`: `'stockUse:${widget.itemId ?? ''}'`. Draft keys: `item` (only if different from `widget.itemId`), `type`, `target`, `quantity`.
  - Move the `targets` map into a method that both `build` and `_submit` use; `_submit` treats an item or target that is not offered as missing.
  - The quantity field has no controller: set `initialValue: _quantity` and wrap the input column in `KeyedSubtree(key: ValueKey('stock#$draftGeneration'))`. Keep the existing field keys; `stock_test.dart` uses them.
  - Replace `navigator.maybePop()` with `navigator.pop()`, so a successful save cannot open the discard dialog. Add the same `try`/`catch` as in Task 3.
  - Banner, guard and `finishDraft()` as in Task 2.
- [ ] **Step 4:** Run the Step 2 command and `flutter test test/stock_test.dart`. Expected: all pass.
- [ ] **Step 5:** Commit: `feat(mobile): keep stock usage drafts`

### Task 5: Fire patrol stop

**Files:**
- Modify: `mobile/lib/features/fire/stop_form.dart`, `mobile/lib/features/work/field_work_controller.dart`
- Test: `mobile/test/secondary_form_drafts_test.dart`

**Interfaces (produced):** `addPatrolStop(..., DateTime? at)`; without `at` the current time is sent, as today.

- [ ] **Step 1: Write the failing tests**
  - `fire stop comes back`: two answers and a note are restored; unanswered questions stay empty.
  - `another patrol starts empty`: a draft for patrol `p1` does not appear when the active patrol is `p2`.
  - `restored stop keeps its place, point and time`: the draft has position `1.5, 102.1`, point `a` and `at`; `gpsReaderProvider` returns `2.0, 103.0`. The queued body has the draft's `lat`, `lon`, `pointId` and `at`.
  - `recovered fire photo is added`, but `a fourth photo is not`.
  - `missing photo file is ignored`: the other photos remain.
  - `only a position is not input`: a resolved GPS fix and automatically chosen point store no draft.
- [ ] **Step 2:** Run `flutter test test/secondary_form_drafts_test.dart`. Expected: the new tests fail.
- [ ] **Step 3: Implement**
  - `draftName`: `'fireStop:$patrolId'` from `fieldWorkProvider.activePatrol`; null without a patrol.
  - Draft keys: `answers`, `note`, `photos`, `pointId`, `gps` (`[lat, lon, accuracyM]`), `at`. Return `{}` unless there is an answer, note or photo.
  - `GpsFix? _restoredGps` takes priority over the live fix in the display, in the draft and on save. Restoring sets `_userPickedPoint = true`, so a late fix cannot change the point. `resetForm` clears both and returns to the live fix.
  - Add `saveDraft` as a listener on `_note`, and rebuild so that the guard sees typed text.
  - Use `captureDraftPhoto()`. Banner, guard and `finishDraft()` as in Task 2.
- [ ] **Step 4:** Run the Step 2 command and `flutter test test/fire_test.dart`. Expected: all pass.
- [ ] **Step 5:** Commit: `feat(mobile): keep fire stop drafts and photos`

### Task 6: Pond preparation

**Files:**
- Modify: `mobile/lib/features/aquaculture/aqua_prep_form.dart`
- Test: `mobile/test/secondary_form_drafts_test.dart`

- [ ] **Step 1: Write the failing tests**
  - `pond preparation comes back after changing tabs`: in `AquacultureScreen`, enter quantity `25`, open the last tab, return; `25` is shown.
  - `removed pond falls back to the first pond`, with both cohort choices empty.
  - `restored preparation keeps its time`: as in Task 2, for `performedAt`; a second entry saved from the same open form uses the current time.
  - `saving clears the draft`: after Save, `store.read('aquaPrep:f')` is null.
- [ ] **Step 2:** Run `flutter test test/secondary_form_drafts_test.dart`. Expected: the new tests fail.
- [ ] **Step 3: Implement**
  - Follow `AquaEventForm` in `aqua_forms.dart`: a `_textInputs` map with `saveDraft` listeners and `draftGeneration` in the dropdown keys.
  - `draftName`: `'aquaPrep'`. Draft keys: `quantity`, `uom`, `exchangePct`, `notes`, `previousCohortId`, `nextCohortId`, plus `unitId`, `activityType` and `at`. The last three alone do not count as input.
  - Restore cohorts only if they belong to the restored pond.
  - The form stays open after saving, so do not call `finishDraft()`: clearing the fields and `_restoredAt` removes the draft.
- [ ] **Step 4:** Run the Step 2 command. Expected: all pass.
- [ ] **Step 5:** Commit: `feat(mobile): keep pond preparation drafts`

### Task 7: Full check and documentation

**Files:**
- Modify: `about_project.md`, `docs/superpowers/plans/README.md`, this file (status)

- [ ] **Step 1:** Run `flutter analyze` and `flutter test`. Expected: no new findings and no new failures compared with a run on `main` before Task 1.
- [ ] **Step 2: Check on the real Android phone.** Turn on **Developer options > Don't keep activities**. For the mill ticket, fire stop and report: type something, take a photo, accept it, and return to the form. Input and photo must be there. That setting only destroys the screen, so also test a killed process: with the camera open, run `adb shell am kill <application id>`, accept the photo, reopen the app and the form. Record any step not done as open.
- [ ] **Step 3: Update `about_project.md`**
  - Part 2, "Crash-safe drafts": add the five forms, photo recovery with its marker, and the Discard behaviour.
  - Part 3 §3.4: delete the "Remaining follow-up" line about secondary screens. If the phone check was not done, list it as unverified.
  - Part 4 §4.2: delete the `P2` item.
  - Check anchors, internal links and `<details>` balance.
- [ ] **Step 4:** Move this plan to "Plans already built" in the plan index.
- [ ] **Step 5:** Commit: `docs: record drafts and photo recovery for secondary forms`

## Order and overlap

Task 1 comes first. Tasks 2 to 6 depend only on Task 1 and the test helpers from Task 2, but share one test file, so run them in sequence. The unmerged branch `perf/sync-and-web-load` also edits `field_work_controller.dart`; the changes here are small, but expect a possible conflict there.
