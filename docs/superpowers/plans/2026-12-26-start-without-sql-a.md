# Start Without SQL, Slice A Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A new customer with a one-time code sets up company, farm, blocks, zones, crops and water lines in the web app, with no SQL.

**Architecture:** A new backend package `setup` holds the code, company and farm setup services behind one controller. A small command-line class makes codes. The web gets a wizard that resumes from a server-side progress count, and a getting-started list on Today that uses the same count.

**Tech Stack:** Java 21, Spring Boot 3.3, JdbcTemplate, PostgreSQL 16 + PostGIS, React 18 + TypeScript, MapLibre, vitest.

**Spec:** `docs/superpowers/specs/2026-12-26-start-without-sql-design.md`

## Resume here

**State on 2026-12-26:** planning only. No task is started, no code is written, no test was run, and the branch `feat/setup-wizard` does not exist yet. All boxes below are open.

**Decided by the product owner:** a new company gets in with a one-time code, not by open sign-up.

**Not confirmed yet.** The product owner stopped before reviewing this plan. Ask first:
1. Is the plan right? These choices were made without them: the code is valid 14 days; only the four Indonesian time zones are listed; a crop may not begin in the future; zones need soil (no hydroponics); sign-in accounts are still made by hand in Supabase until slice B.
2. How to build: subagent-driven (recommended, because a mistake in Tasks 1 to 4 could show one company's data to another) or native in one session.

**To begin:**
1. Work in an own worktree from `main`; other sessions use the main folder.
2. The migration is `054`. Check that `054` is still free: `about_project.md` §3.4 and `supabase/migrations` on every open branch.
3. Start at Task 1. Do Tasks 1 to 4 in order, then 5, then 6 and 7, then 8.

**Checked in the code on 2026-12-26** (look again if `main` has moved):
- No route creates an organization, farm, block, zone, batch, pump, manifold or line. The map importer only matches existing zones and blocks by code.
- Crop templates `OIL_PALM`, `CORN`, `NAPIER_GRASS` and the soil templates come from migration `001`, so a database without demo seeds has them. The hydroponic ones exist only in the demo seeds.
- A new organization gets its module switches from the trigger `trg_orgs_default_modules`.
- `api_idempotency_keys` needs a farm, so making a company or a farm cannot use it. The code itself and the unique farm code protect those two.
- `POST` routes with `pump` in the name are refused by `ContractTest`; that is why the route is called `water-lines`.
- `QueryService.zoneSummaries` looks up a soil template for every zone (D12), so never create a zone without one.
- Nothing turns a `planned` batch into an `active` one.
- Five server tests failed on `main` before this work; see `about_project.md` §3.6.

**After slice A:** slices B, C and D of §4.4 need their own design and plan. B must first close S2 (a farm manager can raise their own rights).

## Global Constraints

- Branch `feat/setup-wizard` from `main`. Migration number `054` (register in `about_project.md` §3.4).
- `backend/...` means `backend/src/main/java/com/bumi/agropastura/...`; `test/...` means `backend/src/test/java/com/bumi/agropastura/...`.
- Web text only in `frontend/src/i18n/en.ts` and `id.ts`, same keys in both.
- Check the caller's role first, then that every id in the body belongs to that farm. Unknown and foreign ids both give 403.
- Route names may not contain `pump`, `valve`, `actuator`, `relay`, `switch`, `start`, `stop`, `open` or `close` (`ContractTest`).
- Code: 12 characters from `23456789ABCDEFGHJKMNPQRSTUVWXYZ`, shown as `XXXX-XXXX-XXXX`, valid 14 days, single use, stored only as a SHA-256 hash.
- Never change existing rows of crop, soil or calculation templates.
- DB tests: `bash scripts/scratch-db.sh && source scripts/scratch-db.env`, then `cd backend && mvn test -Dtest=<Class>`. Copy the class header (annotations, `@DynamicPropertySource`, fixtures) from `test/iot/PlaceApiTest.java`.
- Web tests: `cd frontend && npx vitest run <file>`.

## Review Focus

1. The reply to "use code" is lost and the person presses again: same company, not an error and not a second company. (Task 1)
2. Two people use one code at the same moment: exactly one gets a company. (Task 1)
3. An id from another company's farm in a zone, crop or water body: 403 and nothing saved. (Tasks 3, 4)
4. The border overlaps a neighbour: no zone is left behind without its border. (Task 3)
5. The page is reloaded halfway: the wizard opens at the first empty step of that farm. (Task 6)

---

### Task 1: One-time code and company

**Files:**
- Create: `supabase/migrations/054_setup_codes.sql`
- Create: `backend/setup/SetupCodes.java`, `SetupCodeMain.java`, `SetupException.java`, `SetupDtos.java`, `CompanyService.java`, `SetupController.java`
- Modify: `backend/controller/ApiExceptionHandler.java`, `test/ContractTest.java`, `README.md`
- Test: `test/setup/SetupCodesTest.java`, `test/setup/CompanyApiTest.java`

**Interfaces:**
- Produces:
  - `SetupCodes.generate(): String`, `SetupCodes.normalize(String): String`, `SetupCodes.hash(String): String` (hash of the normalized code; reuse `IdempotencyService.sha256Hex`)
  - `SetupException(String code, String message)` → HTTP 422, problem property `code`
  - `CompanyService.redeem(String code, String companyName, UUID userId): UUID`
  - `POST /api/v1/setup-codes/redeem` body `RedeemRequest(@NotBlank @Size(max=64) String code, @NotBlank @Size(max=120) String companyName)` → 201 `IdDto` (organization id)

- [ ] **Step 1: Write the migration**

```sql
create table setup_codes (
    id              uuid primary key default gen_random_uuid(),
    code_hash       text not null unique,
    note            text,
    created_at      timestamptz not null default now(),
    expires_at      timestamptz not null,
    used_at         timestamptz,
    used_by         uuid references auth.users(id),
    organization_id uuid references organizations(id),
    check ((used_at is null) = (used_by is null)),
    check ((used_at is null) = (organization_id is null))
);
-- backend only: no policy on purpose
alter table setup_codes enable row level security;
```

- [ ] **Step 2: Write the failing tests**

`SetupCodesTest`:

```java
assertTrue(SetupCodes.generate().matches("[2-9A-HJKMNP-Z]{4}(-[2-9A-HJKMNP-Z]{4}){2}"));
assertNotEquals(SetupCodes.generate(), SetupCodes.generate());
assertEquals(SetupCodes.hash("K7QF-2MXR-9TBD"), SetupCodes.hash(" k7qf 2mxr9tbd "));
```

`CompanyApiTest` (helper `code(OffsetDateTime expiresAt)` inserts a hash and returns the plain code):
- `redeem_makesOwnerAndModules`: 201; one `organization_memberships` row with role `owner`; 10 `org_module_configs` rows.
- `redeem_againBySameUser_returnsSameCompany`: both calls 201, same `id`, `select count(*) from organizations where name = 'PT Baru'` is 1.
- `redeem_usedByOther_expired_unknown`: each 422 with `$.code` = `SETUP_CODE_INVALID`; no new organization. All three give the same answer.
- `redeem_needsSignIn`: no JWT → 401.
- `redeem_twoUsersAtOnce_oneWins`: call `CompanyService.redeem` from two threads with committed fixtures (class without `@Transactional`; delete the rows afterwards). One id, one `SetupException`.

- [ ] **Step 3: Run them to see them fail**

Run: `mvn test -Dtest='SetupCodesTest,CompanyApiTest'` — Expected: compile error, classes missing.

- [ ] **Step 4: Implement**

`redeem` is one transaction: lock the row with `select ... where code_hash = ? for update`. If `used_by` equals the caller, return the stored `organization_id`. If missing, used or expired, throw `SetupException("SETUP_CODE_INVALID", ...)`. Otherwise insert the organization and the `owner` membership, call `select pin_water_balance_v1(?)` for the new organization (until `water_balance@2` is confirmed, add a test in `CompanyApiTest` verifying the `2027-01-01` v1 pin row), then fill `used_at`, `used_by` and `organization_id`. `generate` uses `SecureRandom`.

- [ ] **Step 5: Add `SetupCodeMain`**

Plain JDBC, no Spring. Reads `SUPABASE_DB_URL`, `SUPABASE_DB_USER`, `SUPABASE_DB_PASSWORD`. Options `--days=14` (1 to 90) and `--note=<text>`. Prints the code once and its expiry. Add to `README.md`:

```powershell
cd backend; mvn -q compile exec:java "-Dexec.mainClass=com.bumi.agropastura.setup.SetupCodeMain" "-Dexec.args=--days=14 --note=PT-Contoh"
```

- [ ] **Step 6: Repair the two route checks in `ContractTest`**

They fail on `main` already and would hide mistakes in our routes.
- `everyControllerRoute_...`: put the class-level `@RequestMapping` path (without `/api/v1`) before the method path. A method mapping with no value counts as an empty path. Allow `/setup-codes/redeem` and `/organizations/{organizationId}/farms` next to `/farms` and `/me/bootstrap`.
- `frontendRoutes_...`: use the same full path; do not count `request<...>(..., { method: 'PUT' ...` as a `GET`.

- [ ] **Step 7: Run and see them pass**

Run: `mvn test -Dtest='SetupCodesTest,CompanyApiTest,ContractTest'` — Expected: PASS. Run the README command against the scratch database — Expected: a code is printed and `setup_codes` has one row without the plain code.

- [ ] **Step 8: Commit** — `feat: one-time setup code creates a company`

### Task 2: Farm, company list and progress

**Files:**
- Modify: `backend/setup/CompanyService.java`, `SetupController.java`, `SetupDtos.java`, `backend/dto/ApiDtos.java`, `backend/controller/ApiController.java`, `frontend/src/types/api.ts`
- Create: `backend/setup/FarmSetupService.java`
- Test: `test/setup/FarmSetupApiTest.java`

**Interfaces:**
- Produces:
  - `BootstrapDto` gets a last field `List<OrganizationDto> organizations`; `OrganizationDto(UUID id, String name, String role)`; the same in `api.ts` (`Bootstrap.organizations: OrganizationInfo[]`)
  - `POST /organizations/{organizationId}/farms` body `FarmCreateRequest(@NotBlank @Size(max=40) String code, @NotBlank @Size(max=120) String name, @NotBlank String timezone, BigDecimal latitude, BigDecimal longitude, BigDecimal elevationM)` → 201 `IdDto`. Same limits on the coordinates as `FarmLocationRequest`
  - `GET /farms/{farmId}/setup-progress` (supervisor) → `SetupProgressDto(boolean location, int blocks, int zones, int crops, int waterLines, boolean baseline, boolean device, boolean reading)`

- [ ] **Step 1: Write the failing tests**
- `owner_addsFarm_andSeesIt`: 201, then `GET /farms` lists it with role `owner`.
- `manager_and_stranger_cannotAddFarm`: 403 both; an unknown organization also 403.
- `badTimezone`: `Asia/Jakrta` → 422 `TIMEZONE_UNKNOWN`; no farm row.
- `sameCode_twice`: 409.
- `halfLocation`: only `latitude` → 400.
- `bootstrap_listsCompanyWithoutFarms`: `$.farms` empty, `$.organizations[0].role` = `owner`.
- `progress_newFarm`: all counts 0 and all flags false.
- `progress_counts`: insert one row of each; every count 1, every flag true. A retired device and a reading whose three required values are all `missing` count as false.
- `progress_operator`: 403.

- [ ] **Step 2: Run** `mvn test -Dtest=FarmSetupApiTest` — Expected: FAIL.

- [ ] **Step 3: Implement**

A time zone is valid when `ZoneId.getAvailableZoneIds()` contains it **and** `pg_timezone_names` has it. `crops` counts batches with status `active`. `reading` looks at current `field_readings` where rainfall, temperature or ET0 has a value. The company list is one query on `organization_memberships`.

- [ ] **Step 4: Run** `mvn test -Dtest='FarmSetupApiTest,H1MobileApiTest,ContractTest'` — Expected: PASS.

- [ ] **Step 5: Commit** — `feat: create farms and report setup progress`

### Task 3: Blocks and zones

**Files:**
- Modify: `backend/setup/FarmSetupService.java`, `SetupController.java`, `SetupDtos.java`, `backend/gis/dto/GisDtos.java`, `backend/gis/service/GisImportExportService.java`
- Test: `test/setup/ZoneSetupApiTest.java`

**Interfaces:**
- Consumes: `GisService.saveFeatureVersion(farmId, "zone", zoneId, FeatureVersionCreateRequest, userId, importId)`, `GisService.syncZoneArea(farmId, zoneId)`
- Produces (all manager, scope `crop`, through `guard.requireScope`):
  - `GET /farms/{farmId}/setup-options` → `SetupOptionsDto(List<BlockDto> blocks, List<SoilOption> soils, List<CropOption> crops)`; `BlockDto(UUID id, String code, String name)`, `SoilOption(UUID versionId, String code, String name)`, `CropOption(UUID versionId, String code, String name, List<String> stages)`
  - `POST /farms/{farmId}/blocks` body `BlockCreateRequest(code, name, @Positive BigDecimal areaM2)` → 201 `IdDto`
  - `POST /farms/{farmId}/zones` body `ZoneCreateRequest(code, name, UUID blockId, @NotNull UUID soilProfileVersionId, @Positive BigDecimal areaM2, Map<String,Object> boundary)` → 201 `IdDto`
  - `FarmSetupService.createZone(UUID farmId, ZoneCreateRequest r, UUID userId): UUID`
  - `ImportCommitRequest` gets a last field `UUID newZoneSoilProfileVersionId` (null = today's behaviour)
- `code` is `@NotBlank @Size(max=40)` and `name` is `@NotBlank @Size(max=120)` everywhere.

- [ ] **Step 1: Write the failing tests**
- `options_onlyUsableTemplates`: soils are the newest version of every global template and of the farm's own company, never another company's. Crops contain `CORN` with stages `seedling`, `growing`, `harvest_ready` in the order of `lifecycle` when present. A template with one stage without a numeric `kc` is absent.
- `zone_typedArea`: 201; `GET /farms/{farmId}/zones` shows it.
- `zone_border`: a square polygon without `areaM2` → `area_m2` equals the current feature version's `area_m2`.
- `zone_borderAndArea`: the typed area stays.
- `zone_neither`: 422 `ZONE_NEEDS_AREA`. A `Point` as border: 422 `ZONE_NEEDS_AREA`.
- `zone_overlap_leavesNothing`: 422 `ZONE_OVERLAP`, and the zone count did not change.
- `zone_foreignBlock`, `zone_foreignSoil` (another company's template): 403, nothing saved.
- `supervisor_cannot`: 403 on all three routes.
- `sameKey_twice`: two zone posts with the same `Idempotency-Key` give one zone and the same id.
- `import_createsMissingZones`: a GeoJSON with two polygons, one with an existing code. Commit with `linkExistingByCode=true` and a soil id makes one new zone with its own area, and both have borders. Without the soil id: 400 as today.

- [ ] **Step 2: Run** `mvn test -Dtest=ZoneSetupApiTest` — Expected: FAIL.

- [ ] **Step 3: Implement**

`createZone` is one transaction. With a border and no area, insert `area_m2 = 1`, save the border, then call `syncZoneArea`; the 1 is never visible outside. Turn the `ZONE_OVERLAP:` message from `GisService` into `SetupException("ZONE_OVERLAP", ...)`. That must roll the insert back. Both POST routes use `IdempotencyService.executeAtomic`. The importer makes a missing zone through the same insert, then its existing `saveFeatureVersion` call and `syncZoneArea`; the name falls back to the code.

- [ ] **Step 4: Run** `mvn test -Dtest='ZoneSetupApiTest,GisApiTest,ContractTest'` — Expected: PASS.

- [ ] **Step 5: Commit** — `feat: create blocks and zones, typed, drawn or imported`

### Task 4: Crops and water lines

**Files:**
- Modify: `backend/setup/FarmSetupService.java`, `SetupController.java`, `SetupDtos.java`
- Create: `backend/setup/WaterNetworkService.java`
- Modify: `docs/api/openapi.json` (written by the test)
- Test: `test/setup/CropWaterSetupApiTest.java`

**Interfaces:**
- Produces (manager, scope `crop`, `Idempotency-Key` through `executeAtomic`):
  - `POST /farms/{farmId}/crop-batches` body `CropBatchRequest(@NotNull UUID zoneId, @NotNull UUID cropProfileVersionId, @NotBlank String stage, @NotNull LocalDate startDate)` → 201 `IdDto`
  - `GET /farms/{farmId}/water-network` → `WaterNetworkDto(List<PumpDto> pumps, List<ManifoldDto> manifolds)`; `ManifoldDto(UUID id, String code, String name)`; `PumpDto` from `PlaceDtos`
  - `POST /farms/{farmId}/water-lines` body `WaterLineRequest(UUID pumpId, String pumpCode, String pumpName, UUID manifoldId, String manifoldCode, String manifoldName, String code, String name, @NotNull @Positive BigDecimal flowRateLMin, @NotEmpty @Valid List<ZoneShare> zones)`; `ZoneShare(@NotNull UUID zoneId, @NotNull BigDecimal share)` with share above 0 and at most 1 → 201 `IdDto` (line id)

- [ ] **Step 1: Write the failing tests**
- `crop_active`: starting on the farm's today → 201, status `active`; the zone list shows `CORN` and the stage.
- `crop_future`: the farm's tomorrow → 422 `CROP_START_FUTURE`. Use a fixed time where the farm's date (Asia/Jayapura) is already a day ahead of UTC and check that the farm's today is accepted.
- `crop_unknownStage`: 422 `CROP_STAGE_UNKNOWN`.
- `crop_zoneBusy`: a second one → 422 `ZONE_HAS_CROP`.
- `crop_foreignZone`, `crop_foreignTemplate`: 403.
- `water_allNew`: 201; one pump, manifold, line and both links, and two `zone_irrigation_lines` rows with 0.6 and 0.4. `GET /farms/{farmId}/irrigation-lines` lists the line.
- `water_reusesPump`: a second line with `pumpId` and `manifoldId` adds no pump, no manifold and no second link between them.
- `water_sharesOver`: 0.6 + 0.5 → 422 `WATER_SHARE_OVER`, and no pump, manifold or line is left.
- `water_pumpTwice`: `pumpId` together with `pumpCode`, or neither → 400. Same for the manifold.
- `water_foreignPump`, `water_foreignZone`: 403, nothing saved.
- `nightlyPicksItUp`: after a zone and a crop that began two days ago, `NightlyScheduler.tick()` at farm time 02:00 enqueues a job for that zone.

- [ ] **Step 2: Run** `mvn test -Dtest=CropWaterSetupApiTest` — Expected: FAIL.

- [ ] **Step 3: Implement**

The farm's today comes from the injected `Clock` and the farm's time zone. Take a row lock on the zone (`select ... for update`) before looking for an existing planned or active batch.

- [ ] **Step 4: Write the API description and run everything**

Run: `BUMI_WRITE_API_DOCS=1 mvn test -Dtest=OpenApiTest`, then `mvn test`. Expected: PASS except `EquipmentApiTest.serviceInterval…` (D11) and `ApiFlowTest.http_roleBoundaries…`, both listed in `about_project.md` §3.6 unless fixed by then. List any other failure in the hand-over.

- [ ] **Step 5: Commit** — `feat: create crop batches and water lines`

### Task 5: Web logic and API calls

**Files:**
- Create: `frontend/src/lib/wizard.ts`, `frontend/src/lib/wizard.test.ts`
- Modify: `frontend/src/api/client.ts`, `frontend/src/types/api.ts`

**Interfaces:**
- Produces:

```ts
export type StartScreen = 'app' | 'code' | 'farm' | 'askOwner'
export function startScreen(farmCount: number, orgs: OrganizationInfo[]): StartScreen
export type WizardStep = 'farm' | 'blocks' | 'zones' | 'crops' | 'water' | 'done'
export function nextStep(p: SetupProgress | null): WizardStep
export function canOpen(step: WizardStep, p: SetupProgress | null): boolean
export function hectaresToM2(ha: number): number
export function sharesOk(shares: number[]): boolean
export function setupErrorKey(e: unknown): string | null   // i18n key; null = show the server text
export function openChecklist(p: SetupProgress): ('location' | 'baseline' | 'device' | 'reading')[]
export const TIME_ZONES = ['Asia/Jakarta', 'Asia/Pontianak', 'Asia/Makassar', 'Asia/Jayapura']
export const WIZARD_FIELDS: Record<'code' | 'farm' | 'block' | 'zone' | 'crop' | 'line', FieldSpec[]>
```

  - `api.redeemCode`, `createFarm`, `setupProgress`, `setupOptions`, `createBlock`, `createZone`, `createCropBatch`, `waterNetwork`, `createWaterLine`. The farm-scoped creates take the idempotency key as last argument. Paths are written as literal template strings, so `ContractTest` sees them.

- [ ] **Step 1: Write the failing tests**

```ts
expect(startScreen(2, [])).toBe('app')
expect(startScreen(0, [])).toBe('code')
expect(startScreen(0, [{ id: 'o', name: 'PT', role: 'owner' }])).toBe('farm')
expect(startScreen(0, [{ id: 'o', name: 'PT', role: 'supervisor' }])).toBe('askOwner')

const none = { location: false, blocks: 0, zones: 0, crops: 0, waterLines: 0, baseline: false, device: false, reading: false }
expect(nextStep(null)).toBe('farm')
expect(nextStep(none)).toBe('blocks')
expect(nextStep({ ...none, blocks: 1 })).toBe('zones')
expect(nextStep({ ...none, zones: 1 })).toBe('crops')              // blocks were skipped
expect(nextStep({ ...none, zones: 1, crops: 1 })).toBe('water')
expect(nextStep({ ...none, zones: 1, crops: 1, waterLines: 1 })).toBe('done')
expect(canOpen('crops', none)).toBe(false)
expect(canOpen('zones', none)).toBe(true)

expect(hectaresToM2(1.23456)).toBe(12345.6)
expect(sharesOk([0.7, 0.2, 0.1])).toBe(true)                       // floating point sum
expect(sharesOk([0.6, 0.5])).toBe(false)
expect(sharesOk([])).toBe(false)

expect(setupErrorKey(new ApiError(422, 'x', 'ZONE_OVERLAP'))).toBe('wizard.err.ZONE_OVERLAP')
expect(setupErrorKey(new ApiError(409, 'already exists'))).toBe('wizard.err.duplicate')
expect(setupErrorKey(new Error('offline'))).toBeNull()
expect(openChecklist({ ...none, location: true })).toEqual(['baseline', 'device', 'reading'])
```

- [ ] **Step 2: Run** `npx vitest run src/lib/wizard.test.ts` — Expected: FAIL.
- [ ] **Step 3: Implement** the functions, types and API calls.
- [ ] **Step 4: Run** the test again, then `npm run build` and `mvn test -Dtest=ContractTest` — Expected: PASS.
- [ ] **Step 5: Commit** — `feat(web): setup wizard rules and API calls`

### Task 6: Wizard screens

**Files:**
- Create: `frontend/src/components/setup/SetupWizard.tsx`, `CodeStep.tsx`, `FarmSteps.tsx`, `MapPicker.tsx`, `SetupWizard.test.tsx`
- Modify: `frontend/src/App.tsx`, `frontend/src/components/SetupPanel.tsx`, `frontend/src/components/map/ImportWizardModal.tsx`, `frontend/src/i18n/en.ts`, `id.ts`

**Interfaces:**
- Consumes: everything from Task 5; `ApiForm`; `buildMapStyle`, `buildDraftGeometry`, `estimateAreaM2`, `formatArea` from `components/map/mapGeometry.ts`; the map loading pattern of `FireMap.tsx`
- Produces:
  - `SetupWizard({ organizationId, farm, locale, onChanged, onFinish }: { organizationId: string; farm: Farm | null; locale: Locale; onChanged: (farmId?: string) => void; onFinish: () => void })`
  - `CodeStep({ locale, onDone }: { locale: Locale; onDone: () => void })`
  - `MapPicker({ mode, center, value, onChange, locale }: { mode: 'point' | 'polygon'; center: [number, number] | null; value: [number, number][]; onChange: (coords: [number, number][]) => void; locale: Locale })`
  - `ImportWizardModal` gets an optional `zoneSoils?: [string, string][]`. When given, the target is fixed to zones, matching by code is on, and a required soil choice is sent as `newZoneSoilProfileVersionId`

- [ ] **Step 1: Write the failing tests** with `react-dom/server` `renderToString`, in both languages
- `SetupWizard` without a farm shows the farm step, and the other steps are disabled.
- With a farm and progress `{blocks: 1, zones: 0}` it opens on zones. For this, export the inner `WizardView` that takes `progress` as a prop.
- `CodeStep` renders the code and company fields and a sign-out hint.
- No rendered text contains `wizard.` (a missing translation).

- [ ] **Step 2: Run** `npx vitest run src/components/setup` — Expected: FAIL.

- [ ] **Step 3: Build the screens**

```
Set up your farm                              [ Finish later ]
 (1) Farm ✓ — (2) Blocks ✓ — (3) Zones — (4) Crops — (5) Water
 ----------------------------------------------------------------
 A zone is one field that gets the same crop and water.
 Code [Z-01]  Name [North field]  Block [B-01 v]  Soil [Loam v]
 ( ) Type the area  [ 2.5 ] ha
 ( ) Draw it on the map   [ map: click corners · Undo · Clear ]
 [ Save zone ]   [ Import from a file ]
 Added: Z-01 North field · Z-02 South field     [ Next: crops → ]
```

- Every form saves and stays on its step, lists what was added, and offers **Next**. Blocks and Water also offer **Skip**.
- Errors go through `setupErrorKey`; keep what the user typed.
- The map is never the only way. Latitude and longitude can be typed, and an area can be typed. Without WebGL the wizard still works.
- Water: choose "new" or an existing pump and manifold, then rows of zone and share. Save is off until `sharesOk`.
- One help line per step in plain words. Mark the templates as "example values, to be confirmed by an agronomist".

- [ ] **Step 4: Wire it into `App.tsx`**
- Load bootstrap together with `loadAll`, and keep `organizations`. Decide with `startScreen` only after both answered without an error, so an outage never shows the code screen.
- `code` → `CodeStep`; `farm` → `SetupWizard` with no farm; `askOwner` → a notice "Ask your company owner to add you to a farm".
- After a farm is created, choose it (`chooseFarm`) and keep the wizard open.
- `SetupPanel` gets two buttons: **Setup wizard** (manager) and **Add a farm** (owner).

- [ ] **Step 5: Run** `npx vitest run` and `npm run build` — Expected: PASS, including the EN/ID parity test.

- [ ] **Step 6: Commit** — `feat(web): setup wizard from code to water lines`

### Task 7: Getting-started list on Today

**Files:**
- Create: `frontend/src/components/GettingStarted.tsx`, `GettingStarted.test.tsx`
- Modify: `frontend/src/App.tsx`, `frontend/src/i18n/en.ts`, `id.ts`

**Interfaces:**
- Consumes: `openChecklist`, `nextStep`, `api.setupProgress`
- Produces: `ChecklistCard({ farm, progress, locale, onGo }: { farm: Farm; progress: SetupProgress; locale: Locale; onGo: (to: 'wizard' | 'location' | 'baseline' | 'device' | 'reading') => void })`; the default export loads the progress of each farm shown

- [ ] **Step 1: Write the failing tests**
- All four done → renders an empty string.
- Only the location done → three open items and one ticked.
- `nextStep` is not `done` → a "Continue setup" button, for managers only.
- A supervisor sees the location and device items without a button (those pages need a manager).

- [ ] **Step 2: Run** `npx vitest run src/components/GettingStarted.test.tsx` — Expected: FAIL.
- [ ] **Step 3: Implement**

Put it above `Dashboard`, for farms where the role is supervisor or higher. Go to: Setup on `location` or `baseline` (widen `setupStart.action` to `SetupAction`), Devices, or Zones on the daily input tab. Load again when `loadAll` finishes. If the progress cannot be loaded, show nothing.

- [ ] **Step 4: Run** `npx vitest run` and `npm run build` — Expected: PASS.
- [ ] **Step 5: Commit** — `feat(web): getting-started list on Today`

### Task 8: Prove it from an empty database, then document

**Files:**
- Modify: `about_project.md`

- [ ] **Step 1: Walk through it once in a browser**

Use a local Supabase stack with all migrations and **no** seeds, and one new user. Make a code with the README command. Go through: code, farm with a map point, one block, one typed zone, one drawn zone, one imported zone, a crop, a water line with two shares. Reload in the middle once. Do it in both languages. Then log a baseline and a reading and run the calculation for the zone. Expected: a water result, and the list on Today shrinks. If no sign-in stack is available, say so in `about_project.md` as "not tried in a browser".

- [ ] **Step 2: Update `about_project.md`**

New section in §2 (next free number) in the usual form: plain explanation, then technical detail (routes, `054`, codes, limits from the spec). Take the wizard and the getting-started list out of §4.4. Update the Setup row in the page table, §3.4 (branch and number), and the three rows for `ContractTest` and `OpenApiTest` in §3.6. The "Make the server tests green" item in §4.2 then only has `ApiFlowTest` left.

- [ ] **Step 3: Commit** — `docs: record the setup wizard`

## Order and risk

Tasks 1 to 4 are the server, in order. Task 5 needs 1 to 4; Tasks 6 and 7 need 5. `about_project.md`, `client.ts`, `en.ts`, `id.ts` and `openapi.json` are also changed on other open branches. Merge one at a time, and write `openapi.json` again after each merge instead of solving its conflicts by hand.
