# Phase 2B — Unify Ops: design

Date: 2026-12-24. Status: **draft, waiting for review**. No product code changed.

The requirements are the user's Phase 2B brief (screens and checklist copied into the appendix). The rest of
this file records what the repository audit changes or adds. Where the two disagree, the sections above the appendix win. Items marked *(my call)* were not discussed in detail.

## Intent

Work orders, field reports, livestock and equipment exist only as APIs and mobile screens. Supervisors and
managers need them on the web, with photos viewable and report choices readable in English and Indonesian.
Everything stays advisory and record-keeping only.

## Guardrails (from the brief, unchanged)

- No equipment, pump, valve or machine control commands anywhere.
- Never mutate or delete `field_report_templates`, `field_reports`, `livestock_events`, `equipment_logs`.
  Work orders and quarantine holds only move forward. Templates publish new versions.
- A blank numeric input stays `NULL` or is rejected. It never becomes `0`.
- Every endpoint is under `/api/v1/farms/{farmId}/`, checked by `FarmAccessGuard` + tenant module + farm scope + role.
- Web uses `components/ui/` and `theme/colors.ts`; mobile uses `app_colors.dart`. EN/ID key parity on both.
- All user text lives in `en.ts` / `id.ts` / `app_en.arb` / `app_id.arb`.
- `ContractTest` stays green.

## Approaches

- **One branch, all six sections.** Least overhead; problems surface late.
- **Three slices (chosen):** backend, then web, then mobile. Each is verified before the next starts.

## Audit findings that change the brief

| Finding | Decision |
|---|---|
| Mobile reads `options` as `String` (`work_models.dart`); objects would crash installed apps | Keep `options: string[]`, add `optionLabels` |
| Templates are append-only and the seed uses `on conflict do nothing` | Seed adds version 2 rows |
| Attachment status is `complete`, not `completed` | Use `complete` |
| Equipment log type is `hours`, not `engine_hours` | Use `hours` |
| Pens have no capacity | New nullable column |
| Work orders only target a zone | Add equipment and herd targets |
| Work orders store no GPS | Dropped from the work order detail; reports keep GPS |
| No display names anywhere | New `user_profiles` table and member list |
| Blank `initialHours` is stored as `0`; blank `initialHead` likely binds to `0` | Both become required |
| Web does not load modules or scopes | Use the existing `GET /me/bootstrap` |
| Mobile has no field report list or detail | Build both |

## Slice 1 — backend

### Migration `026_unify_ops.sql`

`036` is claimed by the Phase 2A weather design (`2026-12-24-weather-bundle-design.md`, awaiting review).
If 2A has not landed, the gap is harmless because the scratch script applies files in name order.

- `livestock_pens.capacity int null check (capacity > 0)`.
- `work_orders.equipment_id uuid`, `work_orders.group_id uuid`, each a composite foreign key with `farm_id`;
  a check that at most one of `zone_id`, `equipment_id`, `group_id` is set.
- `attachments.storage_provider text not null default 'local' check (in ('local','s3'))`,
  `attachments.storage_key text null`. Null key means the attachment id (all existing rows).
- `user_profiles (user_id uuid primary key, display_name text not null, updated_at timestamptz)`.
  RLS enabled with no policies (backend only). No foreign key to `auth.users`.

### Attachment storage

- `AttachmentStorage`: `put(key, stagedFile, contentType)`, `open(key)`, delete is not needed.
- Chunks always go to the local staging directory (`bumi.attachments.dir`), because S3 cannot append.
  `complete` verifies size and SHA-256, then hands the file to the configured storage.
- `local`: the staged file is already in place. `s3`: upload as `{farmId}/{id}`, then delete the staged file.
- Both implementations stay available for reading: each row is read with its own `storage_provider`,
  so switching the setting does not strand old rows.
- A failed S3 upload returns `502` and leaves the row `pending`; calling `complete` again retries.
- Uses AWS SDK for Java v2 (`s3`), path-style addressing. Startup fails if `s3` is selected and a setting is blank.
- Settings: `bumi.attachments.storage` (`local` default), `bumi.attachments.s3.endpoint|region|bucket|access-key|secret-key`,
  from `BUMI_ATTACHMENTS_STORAGE`, `BUMI_S3_ENDPOINT`, `BUMI_S3_REGION`, `BUMI_S3_BUCKET`,
  `BUMI_S3_ACCESS_KEY`, `BUMI_S3_SECRET_KEY`. The bucket is private.
- Chunk staging is per server instance; running several instances is out of scope.

### API additions and changes

Each new endpoint uses the same module and scope gate as its neighbours.

| Endpoint | Role | Notes |
|---|---|---|
| `GET /attachments/{id}/content` | field_operator+, `field_ops` | Other farm: `403`. Pending: `409`. Missing object: `404`. `Content-Type` from the row, `Content-Disposition: inline`, `Cache-Control: private, max-age=300` |
| `GET /members` | field_operator+ | `userId`, `role`, `displayName` (null if unknown). Farm members plus org managers and owners |
| `POST /work-orders/{id}/cancel` | supervisor+, `field_ops` | Only from `assigned` or `in_progress`, else `409`; bumps `updated_at` |
| `GET /report-templates?all=true` | field_operator+ | Every visible version, not just the latest; DTO gains `global` |
| `GET /animal-groups/{id}/events` | as the group list | Chronological, read only |
| `GET /animal-groups/{id}/quarantine` | as the group list | Hold history |
| `POST /equipment/{id}/retire` | supervisor+, `equipment` | One way; already retired: `409` |

DTO changes:

- `WorkOrderDto`: `equipmentId`, `groupId`, `targetName` (name of the zone, equipment or herd, so clients need
  no extra scope or cache to show it) *(my call)*, `createdAt`, `attachments[]`.
- `WorkOrderRequest`: `equipmentId`, `groupId`, validated to belong to the farm; at most one target.
- `FieldReportDto`: `createdAt` (server time), `attachments[]`.
- `attachments[]` items: `id`, `fileName`, `contentType`, `byteSize`; only `complete` ones.
- Completing a work order attachment bumps that order's `updated_at` so incremental sync sees the photo.
- `PenRequest` / `PenDto`: `capacity` (nullable). Display only: set when the pen is created, no limit is
  enforced, no pen editing, so existing pens stay blank *(my call)*.
- `GroupRequest.initialHead` becomes required (`Integer`, `@NotNull`).
- `EquipmentRequest.initialHours` is required unless the category is `facility`.
- `TemplateFieldDto.optionLabels`: nullable map `code -> {labelEn, labelId}`. Every key must be in `options`;
  either label may be blank. Stored in the existing `fields` jsonb, so old rows are unchanged.
- Field report answers stay the raw code.

### Display names *(my call)*

`GET /me/bootstrap` upserts the caller's row from the sign-in token: `user_metadata.full_name`, else `name`,
else the part of the email before `@`. A member who has not signed in since this ships shows as role plus a
short id. There is no name editing screen.

### Seed

`008_field_operations_seed.sql` adds version 2 of `PROBLEM` (with `optionLabels`) and keeps version 1.
`PUMP_CHECK` has no choice field and stays at version 1. Demo users get `user_profiles` rows.
The global templates exist only through this seed (as the brief asked), so a deployed database gets version 2
by running the seed file again.

### Tests

Storage local and S3 (client mocked), content endpoint farm isolation and role checks, each new endpoint's
happy path and refusal, legacy and labelled template options, required head count and hours, `ContractTest`.
`api.ts` and `client.ts` are updated in this slice so the contract test passes.

## Slice 2 — web

- `AppShell` gains `Field Ops`, `Livestock`, `Equipment` with routes `#/field-ops`, `#/livestock`, `#/equipment`.
  All three are single-farm views.
- Visibility for the selected farm, from `/me/bootstrap`: Field Ops needs module `field_ops`; Livestock needs
  module `livestock` and scope `livestock`; Equipment needs module `field_ops` and scope `equipment`.
- Actions above the user's role are hidden. `403` and `409` server messages are shown in the drawer or dialog.
- Photos are fetched with the bearer token and shown from object URLs, revoked on close.
- Screens, tabs and drawers are as in the brief, with these adjustments:
  - Work order drawer: target is one of none, zone, equipment, herd. Equipment and herd appear only if the
    user has that module and scope. Cancel button for supervisor+. No GPS block.
  - Field report list shows the newest 100 and says so.
  - The publish drawer says the template applies to the whole organization. Each report renders with the
    template version it was submitted against.
  - "Active herds" means live head count above zero *(my call)*.
  - ADG, FCR and ration come from one call per herd and show a dash when absent.
- Blank numeric inputs are omitted from requests, never sent as `0`.
- Tests: hex colour guard, EN/ID parity, one component test file per new screen; `tsc -b && vite build`.

## Slice 3 — mobile

- Choice labels: `labelId` or `labelEn` by locale, falling back to the code; the code is submitted.
- Authenticated photo thumbnail and full view in the work order screen.
- The work order screen and list show `targetName`.
- New field report list and detail screens, reached from Field Ops, online only *(my call)*: an offline
  state says so instead of showing stale data.
- `docs/mobile-device-test-checklist.md` as listed in the brief. It is written, not executed.
- Tests: `flutter analyze` clean, `flutter test` including theme, l10n parity and choice labels.

## Finishing each slice

Update `about_project.md` (feature detail on top, todo at the bottom) and report exact pass and fail counts.

## Not in scope

Web photo upload, editing or deleting records, work order editing or reassignment, name editing,
pagination, multi-instance upload staging, a live Supabase Storage test (no credentials in the repository).

## Coordination

The weather design also edits `api.ts`, `client.ts`, `en.ts` and `id.ts`. Do not build both at the same time.

## Appendix: screens and checklist from the brief

### Field Ops (`#/field-ops`), three tabs

1. **Work orders.** List filterable by status (`assigned`, `in_progress`, `completed`, `cancelled`), priority,
   overdue badge and assignee. Create drawer (supervisor+): title, description, priority, due date, assignee,
   target, checklist items with a `required` toggle. Detail drawer: checklist progress, start and completion
   times, note, photo gallery. Web does not start, tick or complete orders.
2. **Field reports.** List with template name, author, device and server time, GPS indicator. Drawer view with
   translated choice labels and photos in a lightbox. Web does not submit reports.
3. **Report templates.** Active and historical versions. Publish New Version drawer (manager+) with `text`,
   `number`, `boolean` and `choice` fields; choice rows are `code`, `labelEn`, `labelId`.

### Livestock (`#/livestock`), two or three tabs

1. **Herds and pens.** KPI strip: active herds, total head, quarantined herds, withdrawal-locked herds.
   Herd table: code and name, species, pen, live head count, quarantine and withdrawal badges, ADG, FCR, daily
   ration. Pen list: code, name, capacity, quarantine badge. Create pen and create herd drawers (supervisor+).
2. **Quarantine and events.** Place and release a hold (supervisor+, with a reason when placing), showing
   `409` explanations. Read-only event timeline per herd (feeding, weighing, health, treatment, vaccination,
   birth, mortality, movement, output) with EN/ID labels. Web does not record events.

### Equipment (`#/equipment`)

1. **Registry.** Tiles: total, operational, under repair, retired. Search, filter by type (`tractor`, `vehicle`,
   `pump`, `generator`, `implement`, `facility`, `other`) and status. Register drawer (supervisor+), retire
   confirmation (supervisor+).
2. **Detail and logs drawer.** Status, engine hours (hidden for `facility`), chronological logs (`hours`,
   `fuel`, `maintenance`, `breakdown`, `repair`). Add log form (field_operator+): no hours or fuel for
   facilities, a repair can be marked "back in service", `409` hour meter errors shown.

### Device checklist (`docs/mobile-device-test-checklist.md`)

Short step-by-step QA on a physical Android or iOS phone against live Supabase and backend: sign-in; offline
shift PIN unlock (12 h grace); GPS only on tap; camera capture surviving background and process death; QR scan
(`bumi://v1/{type}/{id}`); offline queueing; sync on reconnect; side-by-side conflict compare.

### Exit criteria

Report exact pass and fail counts for: `scripts/scratch-db.sh`; `mvn test -DexcludedGroups=e2e`; `npm test` and
`tsc -b && vite build`; `flutter analyze` and `flutter test`. Summarize changed files, storage environment
variables and new routes.
