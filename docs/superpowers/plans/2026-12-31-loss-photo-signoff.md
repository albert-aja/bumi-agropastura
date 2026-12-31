# Photo and Sign-Off for Costly Losses Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An organization can require that a large cattle death, pond mortality, harvest write-off or cold-room spoilage gets a photo and a supervisor's sign-off.

**Architecture:** The loss is recorded and changes counts immediately, as it does today. When a rule applies, one `loss_reviews` row marks it "not final"; a supervisor approves or rejects it in `loss_decisions`; a rejection appends a reversing entry. Both tables are append-only.

**Tech Stack:** Spring Boot + JdbcTemplate, PostgreSQL migrations, React + TypeScript, Flutter.

**Spec:** this file (sections "What the code shows" and "Decisions"). Item: `about_project.md` §4.3.

## What the code shows

| Loss | State on `main` |
|---|---|
| Cattle death | Two write paths: `HerdEventService.record` (phone and herd events, type `mortality`, client-chosen id) and `LivestockService.headEvent` (web, type `death`, stored as `mortality`). Field operator, no review. |
| Pond mortality | `AquacultureService.record` appends to `aqua_cohort_events`. Server-chosen id. A correction row must still carry a positive count or weight, so it cannot cancel a death. |
| Harvest write-off | Created only when a supervisor resolves `HARVEST_NOT_COLLECTED` (`HarvestReviewService.resolve`). Append-only. |
| Cold-room spoilage | `cold_lot_movements` (`092`) has no spoilage type. There is no web or phone form that adds a movement. |
| Photos | None of the four accepts a photo. The web cannot upload to `attachments` at all. |
| Organization settings | `org_settings` (`085`), edited by owner or manager (`CalcConfigService`). |

## Decisions

| # | Decision | Reason |
|---|---|---|
| 1 | The loss changes counts and stock at once. | Chosen by the owner. Dead animals must not stay in feed advice. |
| 2 | Rules are off by default, set per organization and per loss type: `cattle_death`, `pond_mortality`, `harvest_writeoff`, `cold_spoilage`. | The item says optional. |
| 3 | Limits: cattle in head (default `1`); pond in head and/or kilograms; harvest in bunches; cold room in kilograms. A rule with no limit cannot be switched on. No limit is invented. | "Mass" mortality depends on the farm. |
| 4 | The limit is compared with the farm-local day's total for the same herd, cohort, zone or cold lot. When the total reaches it, every unflagged entry of that day is flagged. | Stops one loss being split into small entries. |
| 5 | Cattle means species `cattle` and `buffalo`, event `mortality`. Culls, sales and deaths recorded during a transport trip are not included. | The item says death. Trips have their own review. |
| 6 | Sign-off needs supervisor or higher with the same module and scope as the record. The recorder may sign, and the record then shows "Recorded and approved by the same person". | Same rule as procurement decision 6. |
| 7 | A photo may arrive after the entry. Approval without a finished photo needs a written reason. Rejection needs a note. At most 5 photos per record. | Fields are offline and cameras fail. |
| 8 | Rejection appends, never edits: cattle `adjustment` with `reference_id`; pond a voided correction row; harvest the decision itself excludes the write-off; cold room a `REVERSAL` movement. | Existing append-only rule. |
| 9 | Changing a rule never flags or clears old records. | No surprises. |
| 10 | No accusation, score or payment. Text says "not final", "approved", "rejected". | Platform guardrails. |

## Global Constraints

- All user text in `frontend/src/i18n/en.ts` and `id.ts`, and `mobile/lib/l10n/app_en.arb` and `app_id.arb`, with equal keys.
- New tables: row level security on, `authenticated` may only select, then `call public.apply_api_policies();`.
- The migration takes the next free number at merge time (`135` or later). Start after `worktree-procurement` is merged: both change `attachments_subject_type_check`, `AttachmentService.init`, the pattern in `FieldOpsDtos` and `099_full_demo_dev_seed.sql`. Check `feat/care-cues` too, which changes aquaculture and livestock code.
- Run only the tests affected by a task. `*ApiTest` needs Docker.

## Review Focus

1. A death is rejected after the herd or animal changed again (sold, moved): the reversal is refused with a clear `409` or restores the count without reviving an animal that left for another reason. (Task 4)
2. A rejected harvest write-off: the bunches wait again **and** the alert can reappear, although `reviewedCodes` blocks alerts a user already resolved. (Task 4)
3. A pond mortality under review is corrected: the old review disappears from the list and the correction is judged again. (Tasks 2, 4)
4. A phone retries the same entry: exactly one review and one decision exist. (Tasks 2, 4)
5. The photo reaches the server before its record has synced: the upload waits and is not refused for good. (Tasks 3, 6)

---

### Task 1: Tables and rules

**Files:**
- Create: `supabase/migrations/135_loss_signoff.sql`; `backend/src/main/java/com/bumi/agropastura/loss/{LossDtos,LossRuleService,LossController}.java`
- Test: `backend/src/test/java/com/bumi/agropastura/loss/LossRuleServiceTest.java`

**Interfaces — produces:**
- Tables: `loss_rules(organization_id, loss_type, enabled, min_quantity, min_kg, updated_at, updated_by)`, primary key `(organization_id, loss_type)`; `loss_reviews(id, farm_id, loss_type, record_id, subject_id, loss_day, quantity, kg, recorded_by, created_at)`, unique `(loss_type, record_id)`; `loss_decisions(id, review_id unique, farm_id, decision in ('approved','rejected'), note, no_photo_reason, self_signed, reversal_id, decided_by, decided_at)`.
- `aqua_cohort_events.voided boolean not null default false`, allowed only for `mortality` with `corrects_event_id` set.
- `cold_lot_movements` movement type adds `SPOILAGE_OUT`.
- `attachments.subject_type` adds `livestock_event`, `aqua_event`, `harvest_write_off`, `cold_movement`; `attachments_sel` requires supervisor for `harvest_write_off`.
- `LossRuleService.rules(UUID orgId): List<LossRuleDto>` and `save(UUID userId, UUID orgId, LossRuleDto)`.
- `GET/PUT /api/v1/organizations/{orgId}/loss-rules` (owner or manager); `GET /api/v1/farms/{farmId}/loss-rules` (field operator).

- [ ] **Step 1:** Write failing tests: `rulesAreOffByDefault` (four types, all disabled, cattle `min_quantity` 1); `enablingWithoutALimitIsRefused` (pond with both limits null → `IllegalArgumentException`); `onlyOwnerOrManagerMaySave` (supervisor → `AccessDeniedException`).
- [ ] **Step 2:** `cd backend; mvn -q -Dtest=LossRuleServiceTest test` → fails to compile.
- [ ] **Step 3:** Write the migration and the service.
- [ ] **Step 4:** Run again → passes.
- [ ] **Step 5:** Commit `feat(loss): rules and review tables`.

### Task 2: Flag losses when recorded

**Files:**
- Create: `loss/LossReviewService.java`
- Modify: `service/HerdEventService.java`, `livestock/LivestockService.java`, `aquaculture/{AquacultureService,AquacultureDtos}.java`, `harvest/HarvestReviewService.java`, `coldchain/{ColdChainService,ColdChainDtos}.java`
- Test: `loss/LossReviewServiceTest.java`, `loss/LossFlagApiTest.java`

**Interfaces — produces:**
- `LossReviewService.onRecorded(UUID farmId, LossType type, UUID recordId, UUID subjectId, LocalDate day, BigDecimal quantity, BigDecimal kg, UUID user)`; called inside the writer's transaction, after the insert.
- `CohortEventRequest` gains optional `UUID id`; a repeated id returns the stored event.
- `ColdLotMovementCreateRequest.movementType` accepts `SPOILAGE_OUT`, which requires negative `quantityKg` and a non-blank `reason`.

- [ ] **Step 1:** Write failing tests: `offRuleFlagsNothing`; `daySumReachingLimitFlagsAllOfThatDay` (limit 3, entries 1+1+1 → 3 reviews); `otherHerdAndOtherDayDoNotCount`; `goatDeathIsNotFlagged`; `retryMakesOneReview`; one API test per write path (both cattle paths, pond, harvest, cold) asserting one review and unchanged count behaviour; `spoilageNeedsReason` (`400`); `correctionOfFlaggedDeathIsJudgedAgain`.
- [ ] **Step 2:** `mvn -q -Dtest='LossReviewServiceTest,LossFlagApiTest' test` → fails.
- [ ] **Step 3:** Implement and add the five calls.
- [ ] **Step 4:** Run again → passes.
- [ ] **Step 5:** Commit `feat(loss): flag costly losses for review`.

### Task 3: Photos on loss records

**Files:**
- Modify: `service/AttachmentService.java`, `dto/FieldOpsDtos.java`, `controller/FieldOpsController.java`
- Test: `loss/LossPhotoApiTest.java`

**Interfaces — produces:** subject types above, `subjectId` = the source record's id (flagged or not). Upload and download use the role, scope and module of the source record.

- [ ] **Step 1:** Write failing tests: upload succeeds for each type; other farm → `403`; record not yet synced → `403` with nothing stored; 6th photo → `409`; field operator cannot read a `harvest_write_off` photo; an operator without aquaculture scope cannot upload `aqua_event`.
- [ ] **Step 2:** `mvn -q -Dtest=LossPhotoApiTest test` → fails.
- [ ] **Step 3:** Implement. Check how the phone uploader treats `403` (`attachment_uploader.dart`) and keep it retrying.
- [ ] **Step 4:** Run again → passes.
- [ ] **Step 5:** Commit `feat(loss): photos on loss records`.

### Task 4: Sign-off and reversal

**Files:**
- Modify: `loss/{LossReviewService,LossController,LossDtos}.java`; readers: `forecast/ForecastService.java`, `livestock/vaccine/HerdOnDay.java`, `aquaculture/{CohortPerformanceService,AquaGrowthService}.java`, `harvest/{HarvestRunner,HarvestJobs,HarvestReviewService}.java`, `audit/AuditLogService.java`
- Test: `loss/LossDecisionApiTest.java`

**Interfaces — produces:**
- `GET /api/v1/farms/{farmId}/loss-reviews?status=pending|approved|rejected` → `List<LossReviewDto>` (type, record id, subject label, day, quantity, kg, recorder, photos, status, decision, `selfSigned`). Only types the caller's scope allows; reviews of superseded pond events are hidden.
- `POST /api/v1/farms/{farmId}/loss-reviews/{id}/decision` with `{decision, note, noPhotoReason}`, `Idempotency-Key`.

- [ ] **Step 1:** Write failing tests: `fieldOperatorCannotDecide`; `approveWithoutPhotoNeedsReason`; `rejectNeedsNote`; `secondDecisionIsConflict`; `selfSignIsRecorded`; `rejectCattleRestoresHeadAndAnimal`; `rejectAfterAnimalLeftDoesNotReviveIt`; `rejectPondRestoresSurvival`; `rejectHarvestMakesBunchesWaitAndAlertReturn`; `rejectColdRestoresKg`; `rejectedDeathIsNotInForecastMortality`.
- [ ] **Step 2:** `mvn -q -Dtest=LossDecisionApiTest test` → fails.
- [ ] **Step 3:** Implement decision 8. Lock the herd or cohort as the writers do, then call `HerdEventService.checkBalance` for cattle. Before editing readers, grep for every query that reads `mortality` or `harvest_write_offs` and add the exclusion to each.
- [ ] **Step 4:** Run the new test plus the existing tests of the edited readers → pass.
- [ ] **Step 5:** Commit `feat(loss): sign off or reject a loss`.

### Task 5: Web

**Files:**
- Create: `frontend/src/components/LossReviewPanel.tsx` (+ test), `frontend/src/lib/uploadAttachment.ts` (+ test)
- Modify: `components/SettingsPanel.tsx` (rules), `lib/menuRegistry.ts`, `App.tsx`, `api/client.ts`, `types/api.ts`, `i18n/{en,id}.ts`, the herd event, pond event, harvest write-off and cold lot views; `LivestockEventDto` and `CohortEventDto` gain `lossStatus` (`null|pending|approved|rejected`)

- [ ] **Step 1:** Write failing tests: chunked upload sends 256 KiB chunks then `complete`; review list shows photo, asks for a reason when there is none, shows the same-person line; rules form blocks enabling without a limit.
- [ ] **Step 2:** `cd frontend; npm test -- LossReview uploadAttachment SettingsPanel` → fails.
- [ ] **Step 3:** Build: review page (menu item, supervisor), pending count on **Today**, "Add photo" on each loss record, "Record spoilage" form on a cold lot (kg, reason, photo), status badge on records.
- [ ] **Step 4:** Tests, `npm run build` and the i18n parity check pass. Check the page in the browser.
- [ ] **Step 5:** Commit `feat(loss): web review, rules and photo upload`.

### Task 6: Phone

**Files:**
- Modify: `mobile/lib/features/ops/ops_forms.dart`, `features/aquaculture/aqua_forms.dart`, `features/work/field_work_controller.dart`, `core/network/api_client.dart`, `l10n/app_{en,id}.arb`
- Test: `mobile/test/loss_photo_test.dart`

Phone covers cattle death and pond mortality only; harvest write-off and cold spoilage are web actions.

- [ ] **Step 1:** Write failing tests: death form queues an attachment with `subjectType` `livestock_event` and `subjectId` equal to the event id; pond mortality sends its own `id` and queues `aqua_event`; photo hint shows only when the cached rule is on; the uploader does not send while the record is unsent.
- [ ] **Step 2:** `cd mobile; flutter test test/loss_photo_test.dart` → fails.
- [ ] **Step 3:** Implement with the existing `queuePhoto` and draft photo recovery; cache `GET /farms/{farmId}/loss-rules`. The photo stays optional.
- [ ] **Step 4:** Test passes, `flutter analyze` is clean.
- [ ] **Step 5:** Commit `feat(loss): phone photo on deaths and pond mortality`.

### Task 7: Seed and documentation

**Files:** `supabase/seed/099_full_demo_dev_seed.sql`, `about_project.md`

- [ ] **Step 1:** Seed one enabled cattle rule with one pending and one approved review.
- [ ] **Step 2:** Update `about_project.md` per `CLAUDE.md` rules 3 to 6: new §2 section, migration table, delete the §4.3 item, add open gaps (trip deaths, culls) to §3.
- [ ] **Step 3:** Verify anchors and links, then commit `docs: record loss sign-off`.
