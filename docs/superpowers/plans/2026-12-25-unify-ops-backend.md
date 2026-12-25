# Unify Ops, Slice 1 (Backend) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the web and mobile slices every endpoint, field and storage backend they need.

**Architecture:** One migration adds the missing columns and `user_profiles`. Existing JdbcTemplate services and controllers gain the new reads and two one-way actions. Photo bytes move behind an `AttachmentStorage` interface; chunks still stage on local disk.

**Tech Stack:** Java 21, Spring Boot 3.3.5, JdbcTemplate, PostgreSQL 16, AWS SDK for Java v2 (`s3`), JUnit 5, MockMvc.

**Spec:** `docs/superpowers/specs/2026-12-24-unify-ops-design.md`

Slices 2 (web) and 3 (mobile) get their own plans after this slice is verified.

## Global Constraints

- No equipment, pump, valve or machine control commands anywhere.
- Never mutate or delete `field_report_templates`, `field_reports`, `livestock_events`, `equipment_logs`. Work orders and quarantine holds only move forward.
- A blank numeric input stays `NULL` or is rejected. It never becomes `0`.
- Every endpoint is under `/api/v1/farms/{farmId}/`, checked by `FarmAccessGuard` + tenant module + farm scope + role (copy the gate of the neighbouring endpoint in the same controller).
- Migration number is `037`; `036` belongs to the weather design. Do not edit earlier migrations.
- `ContractTest` stays green.
- Paths below are relative to `backend/src/main/java/com/bumi/agropastura/` (main) and `backend/src/test/java/com/bumi/agropastura/` (test) unless they start with a top-level folder.
- DB tests: from the repo root run `bash scripts/scratch-db.sh` once, then in Git Bash `source scripts/scratch-db.env && cd backend && mvn test -Dtest=<Class>`. A DB test that reports "skipped" means the env was not sourced; that is not a pass.
- New test classes copy the annotations, `@DynamicPropertySource` and `send(...)` helper of `FieldOpsApiTest`.
- Seed ids: farm ALPHA `c0000000-0000-0000-0000-000000000001`, BRAVO `…0002`; users `b0000000-0000-0000-0000-00000000000{1 owner,2 manager,3 supervisor,4 operator}`.
- Commit on a new branch `feat/unify-ops` cut from the current HEAD; commit by path.

## Review Focus

1. A work order assigned to a user who is not a member of the farm: expect `400`, nothing stored (Task 5).
2. A work order target that belongs to another farm: expect `403`, nothing stored (Task 5).
3. A work order with two targets: expect `400`, not a database error (Task 5).
4. `optionLabels` with a key that is not in `options`, or published by an older client with no `optionLabels` at all: first `400`, second accepted (Task 6).
5. A photo row whose bytes are gone from storage (disk wiped, object deleted): expect `404`, not `500` (Task 8).

Known and accepted: with `BUMI_FLYWAY_ENABLED=true`, if `037` is applied before `036` exists, Flyway will reject `036` as out of order. Say so in the final report.

---

### Task 1: Migration 037 and seed

**Files:**
- Create: `supabase/migrations/037_unify_ops.sql`
- Modify: `supabase/seed/008_field_operations_seed.sql`
- Test: `UnifyOpsSchemaTest.java`

**Interfaces — Produces:**
- `livestock_pens.capacity int null check (capacity > 0)`
- `work_orders.equipment_id uuid`, `work_orders.group_id uuid`; FKs `(equipment_id, farm_id) -> equipment(id, farm_id)`, `(group_id, farm_id) -> animal_groups(id, farm_id)`; `constraint ck_work_orders_one_target check (num_nonnulls(zone_id, equipment_id, group_id) <= 1)`
- `attachments.storage_provider text not null default 'local' check (storage_provider in ('local','s3'))`, `attachments.storage_key text null`
- `user_profiles (user_id uuid primary key, display_name text not null check (length(btrim(display_name)) between 1 and 100), updated_at timestamptz not null default now())`; RLS enabled, no policy, no grant
- Seed template `PROBLEM` version 2, id `00000000-0000-0000-0010-000000000011`, same fields as version 1 plus `optionLabels`:

| code | labelEn | labelId |
|---|---|---|
| pest | Pest | Hama |
| disease | Disease | Penyakit |
| leak | Leak | Kebocoran |
| damage | Damage | Kerusakan |
| other | Other | Lainnya |

- Seed `user_profiles`: users 1–4 as `Demo Owner`, `Demo Manager`, `Demo Supervisor`, `Demo Operator` (`on conflict do nothing`, placed in `008`).

- [ ] **Step 1: Write the failing test** (`@Transactional`, `JdbcTemplate` only)

```java
@Test void newColumnsAndSeedExist() {
    assertEquals(2, jdbc.queryForObject("select max(version) from field_report_templates where code='PROBLEM' and organization_id is null", Integer.class));
    assertEquals("Hama", jdbc.queryForObject("select fields->0->'optionLabels'->'pest'->>'labelId' from field_report_templates where code='PROBLEM' and version=2", String.class));
    jdbc.queryForList("select capacity from livestock_pens");
    jdbc.queryForList("select equipment_id, group_id from work_orders");
    jdbc.queryForList("select storage_provider, storage_key from attachments");
    assertEquals(4, jdbc.queryForObject("select count(*) from user_profiles", Integer.class));
}
@Test void workOrderTakesOneTargetOnly() {
    assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
        "update work_orders set equipment_id='00000000-0000-0000-0020-000000000001' where id='00000000-0000-0000-0010-000000000101'"));
}
```

- [ ] **Step 2: Run** `mvn test -Dtest=UnifyOpsSchemaTest`. Expected: FAIL (column does not exist).
- [ ] **Step 3:** Write the migration and seed rows as listed above.
- [ ] **Step 4:** `bash scripts/scratch-db.sh` (expect `scratch db ready`), then rerun the test. Expected: PASS. Then `mvn test -Dtest=FieldOpsApiTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(db): 037 unify ops columns, user profiles, labelled problem template`

### Task 2: Livestock — capacity, required head count, history reads

**Files:**
- Modify: `dto/CoreOpsDtos.java`, `service/HerdEventService.java`, `controller/CoreOpsController.java`
- Test: `CoreOpsApiTest.java`

**Interfaces — Produces:**
- `PenRequest(String code, String name, boolean quarantine, @Positive Integer capacity)`; `PenDto(UUID id, String code, String name, boolean quarantine, Integer capacity)`
- `GroupRequest.initialHead` becomes `@NotNull @PositiveOrZero Integer`
- `LivestockEventDto(UUID id, String type, Integer head, BigDecimal quantity, String uom, String item, String product, UUID fromPenId, UUID toPenId, Integer withdrawalDays, String note, OffsetDateTime observedAt, UUID recordedBy, UUID animalId)`
- `QuarantineHoldDto(UUID id, String reason, OffsetDateTime startsAt, OffsetDateTime releasedAt, UUID createdBy, UUID releasedBy)`
- `HerdEventService.events(UUID farmId, UUID groupId): List<LivestockEventDto>` — newest 500, returned oldest first
- `HerdEventService.holds(UUID farmId, UUID groupId): List<QuarantineHoldDto>` — newest first
- `GET /farms/{farmId}/animal-groups/{id}/events`, `GET /farms/{farmId}/animal-groups/{id}/quarantine` (gate: `stock(auth, farmId, Role.FIELD_OPERATOR)`; unknown or other-farm group: `403`)

- [ ] **Step 1: Write failing tests**
  - `pen_capacityIsOptional_andNeverZero`: create without capacity → `201`, list shows `capacity` null; with `"capacity":0` → `400`; with `40` → `40`.
  - `group_requiresHeadCount`: create without `initialHead` → `400`; with `0` → `201`.
  - `events_andHolds_areReadable`: on group `00000000-0000-0000-0012-000000000101` post a health event, a quarantine and a release; `GET …/events` has it with `type` `health`; `GET …/quarantine` has one hold with `releasedAt` set.
  - `history_isFarmScoped`: both GETs under BRAVO with an ALPHA group → `403`.
- [ ] **Step 2: Run** `mvn test -Dtest=CoreOpsApiTest`. Expected: new tests FAIL.
- [ ] **Step 3:** Implement. `lockGroup` uses `for update`; for reads check the group with a plain `select 1 … where id=? and farm_id=?`.
- [ ] **Step 4: Run** `mvn test -Dtest=CoreOpsApiTest,LivestockApiTest`. Expected: PASS. Fix any existing test that omitted `initialHead`.
- [ ] **Step 5: Commit** `feat(livestock): pen capacity, required head count, event and hold history`

### Task 3: Equipment — required start hours, retire

**Files:**
- Modify: `service/EquipmentService.java`, `controller/EquipmentController.java`
- Test: `EquipmentApiTest.java`

**Interfaces — Produces:**
- `EquipmentService.retire(UUID farmId, UUID equipmentId): void` — unknown unit `AccessDeniedException`; already retired `ConflictException("equipment is already retired")`
- `POST /farms/{farmId}/equipment/{id}/retire` (`Role.SUPERVISOR`, `200`, no body)
- `create` throws `IllegalArgumentException("initialHours is required")` when category is not `facility` and `initialHours` is null

- [ ] **Step 1: Write failing tests**
  - `create_requiresStartHours_exceptFacility`: pump without hours → `400`; pump with `0` → `201`; facility without → `201`.
  - `retire_isSupervisorOnly_andOneWay`: operator → `403`; supervisor → `200`; list shows `status` `retired`; again → `409`; under BRAVO → `403`.
- [ ] **Step 2: Run** `mvn test -Dtest=EquipmentApiTest`. Expected: FAIL.
- [ ] **Step 3:** Implement. Update the existing request at `EquipmentApiTest.java:89` if it relies on missing hours (it must still test what it tested).
- [ ] **Step 4: Run** again. Expected: PASS.
- [ ] **Step 5: Commit** `feat(equipment): retire action, start hours required`

### Task 4: Members and display names

**Files:**
- Create: `service/MemberService.java`, `dto/MemberDtos.java`, `controller/MemberController.java`
- Modify: `controller/ApiController.java` (`bootstrap`)
- Test: `MemberApiTest.java`

**Interfaces — Produces:**
- `MemberDto(UUID userId, String role, String displayName)`
- `MemberService.list(UUID farmId): List<MemberDto>` — users with a `farm_memberships` row on the farm plus org `owner`/`manager`s of the farm's organization, all requiring an `organization_memberships` row; role is the higher of the two as `FarmAccessGuard.effectiveRole` computes it; ordered by `display_name nulls last, user_id`
- `MemberService.isMember(UUID farmId, UUID userId): boolean`
- `MemberService.remember(Jwt jwt): void` — upsert `user_profiles`; name = `user_metadata.full_name`, else `user_metadata.name`, else the part of `email` before `@`; trimmed, cut to 100; does nothing when all are blank
- `GET /farms/{farmId}/members` (`Role.FIELD_OPERATOR`, no module gate)

- [ ] **Step 1: Write failing tests**
  - `members_listFarmAndOrgManagers`: operator on ALPHA sees users 1–4 with roles `owner`, `manager`, `supervisor`, `field_operator` and seeded names.
  - `members_areFarmScoped`: a random subject → `403`.
  - `bootstrap_remembersName`: `GET /api/v1/me/bootstrap` with `jwt().jwt(j -> j.subject(OPERATOR).claim("user_metadata", Map.of("full_name", "Siti")))` → members shows `Siti`; with only `.claim("email", "budi@example.com")` → `budi`; with neither, the stored name is unchanged.
- [ ] **Step 2: Run** `mvn test -Dtest=MemberApiTest`. Expected: FAIL (404).
- [ ] **Step 3:** Implement; `bootstrap` calls `members.remember(jwt)`.
- [ ] **Step 4: Run** `mvn test -Dtest=MemberApiTest,H1MobileApiTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(members): farm member list and display names`

### Task 5: Work orders — targets, cancel, assignee check

**Files:**
- Modify: `dto/FieldOpsDtos.java`, `service/WorkOrderService.java`, `controller/FieldOpsController.java`
- Test: `FieldOpsApiTest.java`

**Interfaces:**
- Consumes: `MemberService.isMember`
- Produces: `WorkOrderDto(UUID id, UUID zoneId, UUID equipmentId, UUID groupId, String targetName, String title, String description, String status, String priority, UUID assignedTo, LocalDate dueDate, OffsetDateTime createdAt, OffsetDateTime startedAt, OffsetDateTime completedAt, String completionNote, OffsetDateTime updatedAt, List<ChecklistItemDto> checklist)` (Task 8 appends `attachments`)
- `WorkOrderRequest(UUID zoneId, UUID equipmentId, UUID groupId, String title, String description, String priority, UUID assignedTo, LocalDate dueDate, List<ChecklistItemRequest> checklist)` with existing validation
- `WorkOrderService.cancel(UUID farmId, UUID id): WorkOrderDto`; `POST /farms/{farmId}/work-orders/{id}/cancel` (`Role.SUPERVISOR`)
- `targetName`: zone `name`, equipment `name` or group `name` via left joins; null without a target

- [ ] **Step 1: Write failing tests**
  - `create_withEquipmentOrHerdTarget_returnsTargetName`: equipment `00000000-0000-0000-0020-000000000001` → `targetName` `Tractor 1`; group `…0012-000000000101` → `Dairy herd A`.
  - `create_refusesBadTargetsAndAssignee`: two targets → `400`; ALPHA equipment posted under BRAVO by the manager → `403`; `assignedTo` = random uuid → `400`.
  - `cancel_onlyFromOpenStates`: operator → `403`; supervisor on order `…0102` → `200`, `status` `cancelled`; again → `409`; on a completed order → `409`; operator `begin` on the cancelled order → `409`.
- [ ] **Step 2: Run** `mvn test -Dtest=FieldOpsApiTest`. Expected: FAIL.
- [ ] **Step 3:** Implement. Lock the row `for update` in `cancel`; set `status`, `updated_at = now()`. Target checks query with `id = ? and farm_id = ?` and throw `AccessDeniedException`, the same as `requireZone`. Mind the two `order(...)`/`list` queries: both need the joins, and `updated_at`/`farm_id` filters must be qualified.
- [ ] **Step 4: Run** again. Expected: PASS.
- [ ] **Step 5: Commit** `feat(work-orders): equipment and herd targets, cancel, member-only assignee`

### Task 6: Template option labels and version history

**Files:**
- Modify: `dto/FieldOpsDtos.java`, `service/FieldReportService.java`, `controller/FieldOpsController.java`
- Test: `FieldOpsApiTest.java`

**Interfaces — Produces:**
- `OptionLabelDto(@Size(max = 100) String labelEn, @Size(max = 100) String labelId)`
- `TemplateFieldDto(String key, String type, boolean required, String labelEn, String labelId, List<String> options, Map<String, @Valid OptionLabelDto> optionLabels)` — serialize with `@JsonInclude(NON_NULL)` on `optionLabels`
- `TemplateDto(UUID id, String code, int version, String kind, String nameEn, String nameId, List<TemplateFieldDto> fields, boolean global)`
- `FieldReportService.templates(UUID organizationId, boolean all)`; `GET /report-templates?all=true` returns every global and own-org version ordered `code, organization_id nulls last, version desc`

- [ ] **Step 1: Write failing tests**
  - `templates_latestCarriesLabels_allKeepsHistory`: default list: `PROBLEM` version `2`, `global` true, `fields[0].options[0]` `pest`, `fields[0].optionLabels.pest.labelId` `Hama`; `?all=true` also contains version `1` without `optionLabels`.
  - `publish_optionLabels`: manager publishes a choice field with no `optionLabels` → `201`; with a blank `labelId` → `201`; with a key not in `options` → `400`; supervisor → `403`.
  - `submit_acceptsRawCodeOnly`: report on template `…0010-000000000011` with `"category":"pest"` → `201`; `"Hama"` → `400`.
- [ ] **Step 2: Run** `mvn test -Dtest=FieldOpsApiTest`. Expected: FAIL.
- [ ] **Step 3:** Implement. Also reject `optionLabels` on a non-choice field.
- [ ] **Step 4: Run** again. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): bilingual choice labels and template history`

### Task 7: Attachment storage

**Files:**
- Create: `storage/AttachmentStorage.java`, `storage/LocalAttachmentStorage.java`, `storage/S3AttachmentStorage.java`, `storage/AttachmentStorageConfig.java`
- Modify: `backend/pom.xml`, `backend/src/main/resources/application.yml`, `service/AttachmentService.java`
- Test: `storage/AttachmentStorageTest.java` (no database)

**Interfaces — Produces:**

```java
public interface AttachmentStorage {
    String provider();                                        // "local" | "s3"
    void put(String key, Path staged, String contentType);    // UncheckedIOException / SdkException on failure
    Optional<InputStream> open(String key);                   // empty when the object is missing
}
```

- `LocalAttachmentStorage(Path root)`: `put` moves `staged` to `root/key`, a no-op when they are the same file.
- `S3AttachmentStorage(S3Client client, String bucket)`: `put` does not delete `staged`; `open` maps `NoSuchKeyException` to empty.
- `AttachmentStorageConfig`: always builds the local bean; builds the S3 bean when all five `bumi.attachments.s3.*` values are non-blank; `bumi.attachments.storage=s3` with any blank value fails startup with a message naming the missing keys. Path-style access on.
- `application.yml` under `bumi.attachments`: `storage: ${BUMI_ATTACHMENTS_STORAGE:local}`, `s3.endpoint: ${BUMI_S3_ENDPOINT:}`, `region: ${BUMI_S3_REGION:}`, `bucket: ${BUMI_S3_BUCKET:}`, `access-key: ${BUMI_S3_ACCESS_KEY:}`, `secret-key: ${BUMI_S3_SECRET_KEY:}`; `dir` keeps default `data/attachments`.
- `AttachmentService.complete`: after the checksum, key = id for local, `{farmId}/{id}` for s3; on `put` failure throw `ResponseStatusException(BAD_GATEWAY)` and leave the row `pending`; on success update `status`, `completed_at`, `storage_provider`, `storage_key`, then delete the staged file if the provider is s3.
- `AttachmentService.chunk` and `init` are unchanged.
- pom: `software.amazon.awssdk:s3` with the `software.amazon.awssdk:bom` import; use the newest 2.x the build resolves and record the version.

- [ ] **Step 1: Write failing tests**
  - `local_putThenOpen_returnsSameBytes`, `local_openMissing_isEmpty` (`@TempDir`).
  - `s3_putSendsBucketKeyAndType` (Mockito `S3Client`, capture `PutObjectRequest`), `s3_openMissingKey_isEmpty` (client throws `NoSuchKeyException`).
  - `config_s3SelectedWithBlankBucket_fails` (`ApplicationContextRunner`; message contains `bumi.attachments.s3.bucket`).
- [ ] **Step 2: Run** `mvn test -Dtest=AttachmentStorageTest`. Expected: compile FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4: Run** `mvn test -Dtest=AttachmentStorageTest,FieldOpsApiTest`. Expected: PASS (the resumable upload test is the regression check).
- [ ] **Step 5: Commit** `feat(attachments): pluggable local and S3 storage`

### Task 8: Photo download and attachment lists

**Files:**
- Modify: `service/AttachmentService.java`, `service/WorkOrderService.java`, `service/FieldReportService.java`, `controller/FieldOpsController.java`, `dto/FieldOpsDtos.java`
- Test: `FieldOpsApiTest.java`

**Interfaces — Produces:**
- `AttachmentRefDto(UUID id, String fileName, String contentType, long byteSize)`
- `WorkOrderDto` gains last component `List<AttachmentRefDto> attachments`
- `FieldReportDto` gains `OffsetDateTime createdAt, List<AttachmentRefDto> attachments`
- `AttachmentService.refs(UUID farmId, String subjectType): Map<UUID, List<AttachmentRefDto>>` — `complete` only, oldest first, one query per list call
- `AttachmentService.content(UUID farmId, UUID id): Content` where `record Content(String contentType, String fileName, long byteSize, InputStream body)`; row not on this farm `AccessDeniedException`; `pending` `ConflictException("upload is not complete")`; missing object `ResponseStatusException(NOT_FOUND)`; reads with the row's `storage_provider`, key `storage_key` or the id
- `GET /farms/{farmId}/attachments/{id}/content` → `ResponseEntity<InputStreamResource>` with `Content-Type`, `Content-Length`, `Content-Disposition: inline`, `Cache-Control: private, max-age=300`

- [ ] **Step 1: Write failing tests** (reuse the upload steps of `upload_resumesByOffset_andChecksHash` in a helper `uploadPhoto(subjectType, subjectId): String id`)
  - `content_streamsBytesWithHeaders`: body equals the uploaded bytes; headers exactly as above; a supervisor (not the uploader) also gets `200`.
  - `content_isFarmScoped_andNeedsCompletion`: under BRAVO → `403`; random subject → `403`; pending upload → `409`; delete the stored file, then → `404`.
  - `lists_exposeCompletePhotosOnly`: work order list shows the completed photo under `attachments` and not the pending one; `updatedAt` moved after `complete`; a field report with a photo lists it and has `createdAt`.
- [ ] **Step 2: Run** `mvn test -Dtest=FieldOpsApiTest`. Expected: FAIL.
- [ ] **Step 3:** Implement. `complete` on a `work_order` subject also runs `update work_orders set updated_at = now()`.
- [ ] **Step 4: Run** again. Expected: PASS.
- [ ] **Step 5: Commit** `feat(attachments): authenticated photo download and attachment lists`

### Task 9: Web contract, docs, full verification

**Files:**
- Modify: `frontend/src/types/api.ts`, `frontend/src/api/client.ts`, `ContractTest.java`, `about_project.md`

**Interfaces — Produces** (slice 2 builds on these names):
- Types with field names equal to the Java records: `WorkOrder`, `ChecklistItem`, `AttachmentRef`, `FieldReport`, `ReportTemplate`, `TemplateField`, `Member`, `Pen`, `AnimalGroup`, `LivestockEvent`, `QuarantineHold`, `Equipment`, `EquipmentLog`. Each added to the `ContractTest` pairs map. `Attachment` already exists for IoT and is left alone.
- `api.workOrders`, `createWorkOrder`, `cancelWorkOrder`, `members`, `fieldReports`, `reportTemplates(farmId, all)`, `publishTemplate`, `attachmentContent(farmId, id): Promise<Blob>`, `pens` (retype existing), `createPen`, `animalGroups`, `createGroup`, `groupEvents`, `groupHolds`, `quarantine`, `releaseQuarantine`, `groupRation`, `groupPerformance`, `equipment`, `createEquipment`, `retireEquipment`, `equipmentLogs`, `addEquipmentLog`, `bootstrap`
- Read the existing `LivestockDtos.RationDto` / `PerformanceDto` and `ApiDtos.BootstrapDto` for `Ration`, `HerdPerformance`, `Bootstrap`, `BootstrapFarm`; add them to the pairs too.

- [ ] **Step 1:** Add the `ContractTest` pairs. **Run** `mvn test -Dtest=ContractTest`. Expected: FAIL (`TS interface missing`).
- [ ] **Step 2:** Add types and client functions, following the existing `request<T>` / `post<T>` style so `frontendRoutes_existInTheController` checks them.
- [ ] **Step 3: Run** `mvn test -Dtest=ContractTest` (PASS), then `cd frontend && npm test && npx tsc -b && npx vite build` (all pass).
- [ ] **Step 4:** `about_project.md`: add a section for this slice with full feature detail (new columns, endpoints, storage and its env vars); in section 3 update "Mobile Backends Without Web UI"; keep the todo list at the bottom with the web and mobile slices listed.
- [ ] **Step 5: Full verification** (record exact counts): `bash scripts/scratch-db.sh`, `source scripts/scratch-db.env`, `cd backend && mvn test -DexcludedGroups=e2e`; frontend as above. `flutter` checks are not affected by this slice; do not claim them.
- [ ] **Step 6: Commit** `feat(web): API types and client for unify ops; docs`
