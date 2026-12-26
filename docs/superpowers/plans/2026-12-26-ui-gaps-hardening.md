# UI Gaps Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close what is really left of the four "UI gaps" items: lists that reach every row, correct CSV files, trustworthy stale markers, and a web app that works on a phone.

**Architecture:** A first version of all four items is already on `main` (§2.69, commit `6e11336`). This plan fixes and extends it; it does not rebuild it. The server gains optional filter and offset parameters on three existing list endpoints. The web moves list logic into small pure functions, because its tests run in Node without a DOM. Phone layout is CSS plus one menu state in `AppShell`.

**Tech Stack:** Java 21 / Spring Boot, MyBatis-Plus + `JdbcTemplate`, Postgres 16 (Supabase migrations), React 18 + TypeScript + Vitest, Tailwind 4 layers.

**Spec:** No separate spec. The source is `about_project.md`: the "UI gaps" line in §4, known issues D9, R4 and W1 in §3.3, and §2.69 for what exists. The todo items were first written under "High Priority — UI Gaps & F0/F1/H1 Hardening", a heading that no longer exists.

## Status (stopped 2026-12-26, before Task 1)

**No task is started. No app code is changed.** Resume at Task 1.

- **Execution method chosen by the user:** native. One session builds all tasks, then one fresh review of the whole branch (`superpowers:executing-plans`).
- **Done:** this plan, and a web baseline on `main` at `317dca3`: `npm ci` then `npx vitest run` in `frontend` gave 31 files and 167 tests, all passing.
- **Not done:** backend baseline. No scratch database was started and `mvn` tests were not run. `tsc -b` was last checked before the latest merges.
- **Setup when resuming:** create branch `feat/ui-gaps-hardening` in a new worktree from `main`, then run `npm ci` in `frontend` (about 5 minutes on this machine). Run the database commands below from the repository root.
- **Shared interfaces, checked:** Task 1 (`toCsv`, `CsvRow`) feeds Task 5; Task 2 parameters feed Tasks 4 and 6; Task 3 parameters feed Task 5; Task 4 (`mergePage`, `fetchAll`, `AlertActionDialog`) feeds Tasks 5, 6, 7 and 9. No conflicts found.
- **Migration number:** `064`. `054` to `062` are reserved in `about_project.md` §3.4, and the start-without-SQL plan uses `063`. `064` is **not yet in the register**: add it there first.

## What the code shows (2026-12-26, `a45f69a`)

| Todo item | Already there | Really missing |
|---|---|---|
| Inventory: movements, bin stock, CSV | Three tabs and an export button | Issues export as text (`'-5`), because the formula guard also hits negative numbers. Search and category do nothing on two tabs. Only the last 200 movements are reachable. Movement types show as raw codes |
| Search, filter, pagination | Filters and pages on all four lists | Filtering happens in the browser over at most 200 rows, so older alerts and snapshots cannot be found. An old critical alert can drop off Today. The zone list has only a text search and jumps to page 1 on refresh |
| Phone layout and polish | Rules at 900 px and 640 px | Search is hidden below 900 px (`.icon-btn { display: none }`). 20 menu items sit in one sideways scroller. The 640 px rules for `.page`, `.kpi-grid` and `.form-grid` never apply: they are in the `legacy` layer and `components` wins. Queue cards show severity by border colour only |
| Per-day stale marker | Notice and a "Possibly stale" tag per row | Takes the first matching alert of any module, so a salinity alert can mark water days. Lost if the alert is past row 200. No marker on the chart, zone header or zone list |

Also found on the way, and fixed here because the same lines change:

- The Alerts page resolves without asking for a reason, but the server requires one for the three codes in `lib/compliance.ts`.
- The Alerts page shows raw alert codes instead of translated labels.
- The colour test cannot see CSS: Vitest returns an empty string for `style.css?raw` (checked: length 0). `style.css` holds `#222` and `rgb(...)` unnoticed.

## Todo item to task

| Todo item | Tasks |
|---|---|
| Inventory page follow-ups | 1, 3, 5 |
| Search, filter & pagination | 2, 3, 4, 5, 6 |
| Per-day staleness indicator | 4, 7 |
| Responsive layout & theme polish | 8, 9 |
| All: browser check and docs | 10 |

## Decisions (please check these)

1. **Scope is the four UI items.** R4 also names harvests, reports, plans, events, work orders and animals. This plan covers only the alert, snapshot and movement lists; the rest of R4 stays open.
2. **"Load more", not a total count.** The endpoints keep returning a plain array, so the mobile app is untouched. A full page of 200 means there may be more.
3. **Alert text search stays in the browser**, over loaded rows, because alert text is translated there. Status, severity and dates go to the server.
4. **A resolved stale alert clears the marker**, as the todo item says ("when active"). Days recalculated later stay marked until then; over-reporting is the existing backend rule.
5. **Tables scroll sideways on a phone** inside their card. They are not turned into stacked cards.
6. **Phone menu is a drawer** opened by a menu button. The tablet and desktop sidebar stay as they are above 900 px.

## Global Constraints

- UI text lives only in `frontend/src/i18n/{en,id}.ts`, in both languages.
- Colours only through `--c-*` variables; hex and `rgb()` only in `theme/colors.ts`.
- New layout rules go in the `components` layer of `theme/theme.css`. `style.css` is the `legacy` layer and loses to it.
- No new npm or Maven dependency.
- New query parameters are optional. Without them each endpoint answers as today (alerts 200 rows, snapshots `limit`, movements `limit`).
- Row access rules do not change: `FIELD_OPERATOR` reads, `SUPERVISOR` acts.
- Every task ends by updating `about_project.md`: how it works goes in §2.69; the "UI gaps" line in §4 and issues D9, R4 and W1 in §3.3 change only when really fixed.

## Before starting

- Branch `feat/ui-gaps-hardening` in a new worktree from `main`. Another session was changing the main checkout on 2026-12-26.
- This plan uses migration `064`. Add it to the register in `about_project.md` §3.4, and recheck it is free, before writing the file.
- Baseline: 167 web tests pass (see Status).
- `AppShell.tsx`, `App.tsx`, `style.css`, `en.ts` and `id.ts` are likely to conflict with the other open branches. Merge `main` before Tasks 8 and 9.
- `mvn` is not on the PATH on this machine and the repo has no wrapper. Put the cached Maven 3.9.16 on it: `export PATH="$(ls -d ~/.m2/wrapper/dists/apache-maven-3.9.16/*/bin | head -1):$PATH"`.
- DB tests skip silently without a database. Use your own container (Git Bash):

```bash
export BUMI_PG_NAME=bumi-pg-ui BUMI_PG_PORT=55434
bash scripts/scratch-db.sh && source scripts/scratch-db.env
# scratch-db.env hardcodes port 55432
export BUMI_IT_DB_URL='jdbc:postgresql://localhost:55434/postgres?stringtype=unspecified'
```

## Review Focus

1. **More than 200 open alerts**: an old CRITICAL one must still reach Today. (Task 4)
2. **An alert raised between two "Load more" clicks**: rows shift; none may show twice. (Task 4)
3. **Stale alert of another module on the same zone**: water days must not be marked. (Task 7)
4. **A movement at 00:30 farm time**: the date filter uses the farm's day, not UTC. (Task 3)
5. **An item named `=SUM(A1)` or `-5 mm mesh`**: still escaped, while the number `-5` is not. (Task 1)

## File map

| File | Role |
|---|---|
| `frontend/src/lib/csv.ts` (new) | CSV text and download |
| `frontend/src/lib/paging.ts` (new) | merge pages, load all pages |
| `frontend/src/lib/staleness.ts` (new) | stale start date per zone |
| `frontend/src/lib/zoneFilter.ts` (new) | zone list filters and page of a zone |
| `frontend/src/components/InventoryMovements.tsx` (new) | movement tab with its own loading |
| `frontend/src/components/AlertActionDialog.tsx` (new) | one confirm-with-reason dialog |
| `frontend/src/components/QueueCard.tsx` (new) | one alert card for Today and Zones |
| `supabase/migrations/064_list_indexes.sql` (new) | indexes for the paged lists |
| `AlertService`, `QueryService`, `ApiController`, `InventoryService`, `InventoryController` | filters and offset |
| `App.tsx`, `AppShell.tsx`, `ZoneWorkspace.tsx`, `ZoneList.tsx`, `DevicesPanel.tsx`, `InventoryPanel.tsx`, `OperationsPages.tsx`, `AlertsPanel.tsx`, `ActionQueue.tsx`, `Dashboard.tsx` | use the above |

---

### Task 1: CSV with real numbers

**Files:**
- Create: `frontend/src/lib/csv.ts`, `frontend/src/lib/csv.test.ts`
- Modify: `frontend/src/components/InventoryPanel.tsx` (remove the local `downloadCsv`)

**Interfaces:**
- Produces: `type CsvRow = Record<string, string | number | null>`; `toCsv(rows: CsvRow[]): string`; `downloadCsv(filename: string, rows: CsvRow[]): void` (moved as is, now calls `toCsv`)

- [ ] **Step 1: Write the failing tests**

```ts
it('keeps negative numbers as numbers', () => {
  expect(toCsv([{ item: 'Urea', quantity: -5 }])).toBe('"item","quantity"\r\n"Urea",-5')
})
it('escapes text that a spreadsheet would run', () => {
  for (const text of ['=SUM(A1)', '+1', '-5 mm mesh', '@x', '\t=1', '\r=1'])
    expect(toCsv([{ name: text }])).toContain(`"'${text}"`)
})
it('doubles quotes and leaves null empty', () => {
  expect(toCsv([{ a: 'say "hi"', b: null }])).toBe('"a","b"\r\n"say ""hi""",""')
})
it('returns an empty string for no rows', () => expect(toCsv([])).toBe(''))
```

- [ ] **Step 2:** Run `npx vitest run src/lib/csv.test.ts` in `frontend`. Expected: FAIL, module not found.
- [ ] **Step 3:** Implement. The guard applies to strings only; numbers are written unquoted. `downloadCsv` still adds the BOM.
- [ ] **Step 4:** Run it again, then `npx tsc -b`. Expected: PASS, no type errors.
- [ ] **Step 5:** Commit `fix(web): export negative quantities as numbers`.

### Task 2: Filters and offset for alerts and snapshots

**Files:**
- Create: `supabase/migrations/064_list_indexes.sql`
- Modify: `backend/src/main/java/com/bumi/agropastura/service/AlertService.java`, `service/QueryService.java`, `controller/ApiController.java`
- Test: `backend/src/test/java/com/bumi/agropastura/ApiFlowTest.java`

**Interfaces:**
- Produces: `record AlertFilter(UUID zoneId, boolean includeResolved, OffsetDateTime updatedSince, String status, String severity, LocalDate from, LocalDate to, int limit, int offset)` nested in `AlertService`; `List<AnomalyAlertDto> list(Collection<UUID> farmIds, AlertFilter f)`; the two old `list` overloads delegate to it with limit 200, offset 0
- Produces: `List<SnapshotDto> zoneSnapshots(UUID zoneId, int limit, int offset)`; the two-argument form delegates with offset 0
- HTTP: `GET /farms/{farmId}/alerts` adds `status`, `severity`, `from`, `to`, `limit` (default 200), `offset` (default 0). `GET /farms/{farmId}/zones/{zoneId}/snapshots` adds `offset`

Rules: limit is clamped to 1..200, offset to 0 or more. `status` wins over `includeResolved`. A status outside `OPEN, ACKNOWLEDGED, RESOLVED` or a severity outside `INFO, WARNING, CRITICAL` answers 400. Dates match what the page does now: `last_seen_date >= from` and `first_seen_date <= to`. Add `id desc` as the last sort key on both lists, or offsets are not stable.

- [ ] **Step 1: Write the failing tests** in `ApiFlowTest`, raising alerts with `alertService.raiseSystemAlert(farm.getId(), zone.getId(), key, code, severity, "m", Map.of(), date)`:

| Test | Asserts |
|---|---|
| `alertsPageWithoutGapsOrRepeats` | 5 alerts on the same date; `limit=2` with offsets 0, 2, 4 gives 2, 2, 1 rows and 5 distinct ids |
| `alertsFilterByStatusSeverityAndDate` | `severity=CRITICAL` returns only the critical one; `status=RESOLVED` returns a resolved one without `includeResolved`; an alert seen 03-05 to 03-08 matches `from=2026-03-08&to=2026-03-08`, not `from=2026-03-09` |
| `alertsRefuseUnknownStatus` | `status=DONE` answers 400 |
| `alertsStayInsideTheFarm` | an alert on `farm2` never shows for `operator` on `farm`, with any filter |
| `snapshotsPageWithOffset` | 3 days run; `limit=2&offset=2` returns the oldest day only |

- [ ] **Step 2:** Run `mvn -q -f backend/pom.xml test -Dtest=ApiFlowTest`. Expected: the new tests FAIL. If it reports skipped tests, the DB variables are not set.
- [ ] **Step 3:** Write the migration, rerun `scripts/scratch-db.sh`, then implement.

```sql
create index ix_alerts_farm_seen on anomaly_alerts (farm_id, last_seen_date desc, created_at desc, id desc);
create index ix_inv_ledger_farm_created on inv_ledger (farm_id, created_at desc, id desc);
```

- [ ] **Step 4:** Run it again. Expected: PASS, 0 skipped.
- [ ] **Step 5:** Commit `feat(api): filter and page alerts and snapshots`.

### Task 3: Filters and offset for stock movements

**Files:**
- Modify: `backend/src/main/java/com/bumi/agropastura/inventory/InventoryService.java:307`, `inventory/InventoryController.java:174`
- Test: `backend/src/test/java/com/bumi/agropastura/inventory/InventoryApiTest.java`

**Interfaces:**
- Produces: `record MovementFilter(String q, String category, String type, LocalDate from, LocalDate to, int limit, int offset)`; `List<MovementDto> movements(UUID farmId, MovementFilter f)`
- HTTP: `GET /farms/{farmId}/inventory/movements` adds `q`, `category`, `type`, `from`, `to`, `offset`. `limit` keeps its default and its cap of 500

Rules: `q` matches item code, item name or lot code, ignoring case, with `position(lower(?) in lower(...)) > 0`, so `%` and `_` are plain characters. `from` and `to` compare `(l.created_at at time zone f.timezone)::date` (join `farms f`). Blank text parameters count as absent. All values are bound parameters.

- [ ] **Step 1: Write the failing tests**

| Test | Asserts |
|---|---|
| `movementsFilterByTextAndType` | after a receipt and an issue of a new item: `q=<its code in lower case>` gives 2 rows, plus `type=issue` gives 1 with a negative quantity |
| `movementsTreatPercentAsText` | `q=%25` (a `%`) gives 0 rows for items without that character |
| `movementsUseTheFarmDay` | insert one ledger row with `created_at = '2026-03-04T17:30:00Z'` (00:30 on 03-05 in Asia/Jakarta); `from=2026-03-05&to=2026-03-05` includes it, `to=2026-03-04` does not. Set the farm's timezone to `Asia/Jakarta` in the test |
| `movementsPageWithoutRepeats` | 3 receipts; `limit=2` with offsets 0 and 2 gives 3 distinct ids |

- [ ] **Step 2:** Run `mvn -q -f backend/pom.xml test -Dtest=InventoryApiTest`. Expected: the new tests FAIL.
- [ ] **Step 3:** Implement. Build the SQL by appending fixed clauses and an argument list.
- [ ] **Step 4:** Run it again. Expected: PASS, 0 skipped.
- [ ] **Step 5:** Commit `feat(inventory): filter and page stock movements`.

### Task 4: Alerts on the web reach every row

**Files:**
- Create: `frontend/src/lib/paging.ts`, `lib/paging.test.ts`, `components/AlertActionDialog.tsx`, `components/AlertActionDialog.test.tsx`
- Modify: `api/client.ts:321`, `App.tsx:172`, `components/OperationsPages.tsx:23-167`, `components/AlertsPanel.tsx`, `components/ActionQueue.tsx`, `i18n/en.ts`, `i18n/id.ts`

**Interfaces:**
- Consumes: Task 2 parameters
- Produces: `PAGE_LIMIT = 200`; `mergePage<T extends { id: string }>(current: T[], next: T[]): T[]`; `fetchAll<T extends { id: string }>(page: (offset: number) => Promise<T[]>, limit?: number, maxPages?: number): Promise<{ rows: T[]; complete: boolean }>` (defaults 200 and 25)
- Produces: `interface AlertQuery { zoneId?: string; includeResolved?: boolean; status?: string; severity?: string; from?: string; to?: string; offset?: number }`; `api.alerts(farmId: string, query?: AlertQuery): Promise<Alert[]>`. Update all three callers
- Produces: `<AlertActionDialog alert verb={'acknowledge' | 'resolve'} place?: string locale onConfirm={(reason?: string) => void} onClose />`

- [ ] **Step 1: Write the failing tests**

```ts
it('drops rows that moved to the next page', () => {
  expect(mergePage([{ id: 'a' }, { id: 'b' }], [{ id: 'b' }, { id: 'c' }]).map((r) => r.id)).toEqual(['a', 'b', 'c'])
})
it('reads on until a short page', async () => {
  const all = Array.from({ length: 5 }, (_, i) => ({ id: String(i) }))
  const got = await fetchAll(async (offset) => all.slice(offset, offset + 2), 2)
  expect(got).toEqual({ rows: all, complete: true })
})
it('says when it stopped early', async () => {
  let n = 0
  const got = await fetchAll(async () => [{ id: String(n++) }], 1, 3)
  expect([got.rows.length, got.complete]).toEqual([3, false])
})
```

`AlertActionDialog.test.tsx` (`renderToString`): resolving `PHI_CONFLICT_ON_HARVEST` with no note renders a `disabled` confirm button and the `alerts.reasonRequired` text; resolving `HEAT_STRESS` does not.

- [ ] **Step 2:** Run `npx vitest run src/lib/paging.test.ts src/components/AlertActionDialog.test.tsx`. Expected: FAIL.
- [ ] **Step 3:** Implement the helpers, the dialog and `api.alerts`.
- [ ] **Step 4:** `App.loadAll` uses `fetchAll` for each farm's open alerts, so Today and the stale marker see all of them.
- [ ] **Step 5:** `AlertsPage`:
  - Status, severity, farm and dates refetch from offset 0. Ignore answers from an older filter, as the existing `current` flag does.
  - Fetch farms with `Promise.allSettled`; name each failed farm in a notice and show the rest.
  - "Load more" (`ui.loadMore`: "Load more" / "Muat lagi") shows while any farm's last page was full, and calls `mergePage`.
  - When more rows exist and the text box is in use, show `alerts.searchLoadedOnly`: "Search covers the {count} loaded alerts." / "Pencarian mencakup {count} peringatan yang sudah dimuat."
  - Use `formatEnumLabel` for the code, in the row and in the history title.
  - Use `AlertActionDialog` for both actions. Replace the inline dialogs in `AlertsPanel` and `ActionQueue` with it too.
- [ ] **Step 6:** Run `npx vitest run` and `npx tsc -b`. Expected: PASS.
- [ ] **Step 7:** Commit `feat(web): reach all alerts and ask for a reason everywhere`.

### Task 5: Movement and bin tabs follow the filters

**Files:**
- Create: `frontend/src/components/InventoryMovements.tsx`, `components/InventoryMovements.test.tsx`
- Modify: `components/InventoryPanel.tsx`, `lib/inventory.ts`, `api/client.ts:226`, `i18n/en.ts`, `i18n/id.ts`

**Interfaces:**
- Consumes: `toCsv`/`downloadCsv` (Task 1), Task 3 parameters, `mergePage`, `fetchAll` (Task 4)
- Produces: in `lib/inventory.ts`: `interface MovementQuery { q?: string; category?: string; type?: string; from?: string; to?: string }`; `MOVEMENT_TYPES = ['receipt', 'issue', 'transfer_in', 'transfer_out', 'adjustment']`; `filterBinStock(rows: InvBinStock[], items: InvItem[], q: string, category: string): InvBinStock[]`; `movementCsvRows(rows: InvMovement[], locale: Locale): CsvRow[]`
- Produces: `api.invMovements(farmId: string, query?: MovementQuery, offset?: number)`; `<InventoryMovements farmId query category refreshKey locale />`; exported `MovementTable({ rows, locale })`

- [ ] **Step 1: Write the failing tests**
  - `filterBinStock` keeps only rows whose item code or name matches and whose item has the chosen category.
  - `MovementTable` in `id` shows "Pengeluaran" for `issue` and never the raw `transfer_out`.
  - `movementCsvRows` keeps `quantity: -5` as a number and has both `referenceType` and `referenceId`.
- [ ] **Step 2:** Run `npx vitest run src/components/InventoryMovements.test.tsx`. Expected: FAIL.
- [ ] **Step 3:** Implement.
  - Movements leave `InventoryPanel`'s `Data` and its `Promise.all`; the new component loads them only when its tab is open. `refreshKey` goes up after each saved entry.
  - It adds a type select and two dates. Wait 300 ms after typing before fetching.
  - Labels `inv.movementType.*`: Receipt / Penerimaan, Issue / Pengeluaran, Transfer in / Transfer masuk, Transfer out / Transfer keluar, Adjustment / Penyesuaian.
  - Movement CSV uses `fetchAll` with the current filters, so the file holds every match. If `complete` is false, show `inv.exportCut`: "Only the first {count} rows were exported. Narrow the dates." / "Hanya {count} baris pertama yang diekspor. Persempit tanggalnya."
- [ ] **Step 4:** Run `npx vitest run` and `npx tsc -b`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(web): filter, page and fully export stock movements`.

### Task 6: Zone, snapshot and device lists

**Files:**
- Create: `frontend/src/lib/zoneFilter.ts`, `lib/zoneFilter.test.ts`
- Modify: `components/ZoneList.tsx`, `components/ZoneWorkspace.tsx:42`, `components/DevicesPanel.tsx:92`, `App.tsx:205`, `api/client.ts:319`, `i18n/en.ts`, `i18n/id.ts`
- Test: `components/DevicesPanel.test.tsx`

**Interfaces:**
- Consumes: Task 2 `offset`, `mergePage`, `PAGE_LIMIT`
- Produces: `interface ZoneFilter { query: string; status: '' | 'OK' | 'STRESS' | 'CRITICAL' | 'none'; alertsOnly: boolean }`; `filterZones(zones: ZoneSummary[], f: ZoneFilter): ZoneSummary[]`; `pageOf(zones: ZoneSummary[], id: string | null, size: number): number` (1 when not found). Check the status values against `WaterStatus` in `types/api.ts` and use that type
- Produces: `api.zoneSnapshots(farmId, zoneId, limit?, offset?)`; `Snapshots` gains `hasOlder: boolean` and `onLoadOlder: () => void`
- Produces: `DevicesPanel` gains `timeZone?: string`, passed from the farm in `App.tsx`

- [ ] **Step 1: Write the failing tests**
  - `filterZones`: `none` keeps zones with a null `latestWaterStatus`; `alertsOnly` keeps `openAlertCount > 0`; filters combine.
  - `pageOf`: the 13th zone at size 12 is on page 2; an unknown id gives 1.
  - Device date filter: `lastSeenAt: '2026-03-04T17:30:00Z'` counts as 2026-03-05 for `Asia/Jakarta`. Export the check as `seenBetween(lastSeenAt: string | null, from: string, to: string, timeZone: string): boolean` and test it directly; use `farmLocalDate`.
- [ ] **Step 2:** Run `npx vitest run src/lib/zoneFilter.test.ts src/components/DevicesPanel.test.tsx`. Expected: FAIL.
- [ ] **Step 3:** Implement. In `ZoneList`, go to page 1 only when a filter changes, and to `pageOf(selected)` when the selection changes. A plain data refresh leaves the page alone.
- [ ] **Step 4:** In `App.tsx`, keep `hasOlder` true while the last snapshot page was full. `onLoadOlder` fetches the next offset and merges; drop the answer if the zone changed meanwhile. The button text is `workspace.loadOlder`: "Load older days" / "Muat hari sebelumnya".
- [ ] **Step 5:** Run `npx vitest run` and `npx tsc -b`. Expected: PASS.
- [ ] **Step 6:** Commit `feat(web): zone filters, older snapshots and farm-day device dates`.

### Task 7: Stale marker that can be trusted

**Files:**
- Create: `frontend/src/lib/staleness.ts`, `lib/staleness.test.ts`
- Modify: `App.tsx:200-203`, `components/ZoneWorkspace.tsx`, `components/ZoneList.tsx`, `i18n/en.ts`, `i18n/id.ts`

**Interfaces:**
- Consumes: the full alert list from Task 4
- Produces: `waterStaleFrom(alerts: Alert[], zoneId: string): string | null`; `isStale(date: string | null, staleFrom: string | null): boolean`
- Produces: `ZoneHeader` gains `staleFrom?: string | null`; `ZoneList` gains `staleByZone: Record<string, string>` (default `{}`)

Rules: count alerts of that zone with code `RECALC_WINDOW_EXCEEDED`, status not `RESOLVED`, and `details.moduleKey` equal to `water_balance` or missing. Return the earliest valid `staleFrom`; ignore values that are not `YYYY-MM-DD`.

- [ ] **Step 1: Write the failing tests**

```ts
it('ignores another module on the same zone', () =>
  expect(waterStaleFrom([stale('flora.salinity', '2026-03-01')], 'z')).toBeNull())
it('takes the earliest open date', () =>
  expect(waterStaleFrom([stale('water_balance', '2026-03-09'), stale('water_balance', '2026-03-04')], 'z')).toBe('2026-03-04'))
it('ignores resolved alerts, other zones and broken dates', () =>
  expect(waterStaleFrom([
    { ...stale('water_balance', '2026-03-01'), status: 'RESOLVED' },
    { ...stale('water_balance', '2026-03-01'), zoneId: 'other' },
    stale('water_balance', 'soon'),
  ], 'z')).toBeNull())
it('marks the first stale day itself', () => {
  expect(isStale('2026-03-04', '2026-03-04')).toBe(true)
  expect(isStale('2026-03-03', '2026-03-04')).toBe(false)
  expect(isStale(null, '2026-03-04')).toBe(false)
})
```

`stale(moduleKey, staleFrom)` is a helper in the test file that builds an OPEN alert for zone `z`.

- [ ] **Step 2:** Run `npx vitest run src/lib/staleness.test.ts`. Expected: FAIL.
- [ ] **Step 3:** Implement, then show the marker:
  - Chart: a Recharts `ReferenceArea` from the first visible stale date to the last visible date, filled with `var(--c-warnSoft)`, with the `workspace.staleDay` label. None when no visible day is stale.
  - Zone header: a `WARNING` badge beside the moisture value when `latestSnapshotDate` is stale.
  - Zone list: the same badge on the zone's row.
- [ ] **Step 4:** Add a `renderToString` test that `ZoneHeader` shows "Possibly stale" for a stale latest day and not for a fresh one. Run `npx vitest run` and `npx tsc -b`. Expected: PASS.
- [ ] **Step 5:** Commit `fix(web): mark stale water days from water alerts only`.

### Task 8: Phone and tablet shell

`about_project.md` §4.5 proposes a grouped menu that touches the same code. It is not approved: do not build it here, but ask if it has been approved since.

**Files:**
- Modify: `frontend/src/components/shell/AppShell.tsx`, `frontend/src/theme/theme.css`, `frontend/src/style.css`, `App.tsx` (`openZone`), `i18n/en.ts`, `i18n/id.ts`
- Create: `frontend/src/components/shell/AppShell.test.tsx`

**Interfaces:**
- Produces: `AppShell` keeps its props. New classes: `.menu-btn` (shown at 900 px and below), `.collapse-btn` (hidden there), `.shell.nav-open`

- [ ] **Step 1: Write the failing test.** `renderToString(<AppShell …/>)` has a button with `aria-expanded="false"`, `aria-controls="main-nav"` and the `ui.menu` label ("Menu" / "Menu"), and the search button does not have the `collapse-btn` class.
- [ ] **Step 2:** Run `npx vitest run src/components/shell/AppShell.test.tsx`. Expected: FAIL.
- [ ] **Step 3:** Implement the menu.
  - At 900 px and below the sidebar is a fixed left drawer, 280 px wide, with a backdrop, and full labels in one column.
  - Choosing a view, pressing Escape or tapping the backdrop closes it. Focus moves into the drawer on open and back to the button on close.
  - Closed, it is `visibility: hidden`, so the Tab key skips it.
  - Replace `.icon-btn { display: none }` with `.collapse-btn { display: none }`, which brings search back. Keep the status dot visible and hide only its text, which stays for screen readers.
- [ ] **Step 4:** Implement the layout, all in the `components` layer:
  - Move the 640 px rules for `.page`, `.kpi-grid`, `.form-grid` and `.filter-row` out of `style.css`: 14 px page padding, two KPI columns, one form column. Delete the dead copies.
  - `@media (pointer: coarse)`: buttons, inputs and selects get `min-height: 44px`; inputs get `font-size: 16px`, so iOS does not zoom. Leave map tools and switches alone.
  - Use `100dvh` with a `100vh` fallback for `.shell`.
- [ ] **Step 5:** `openZone` scrolls `.right` into view when `matchMedia('(max-width: 900px)')` matches, because the workspace sits below the list there.
- [ ] **Step 6:** Run `npx vitest run` and `npx tsc -b`. Expected: PASS. Look at Dashboard, Zones and Inventory at 375 x 812: the page itself must not scroll sideways (`document.documentElement.scrollWidth <= innerWidth`), and search must open.
- [ ] **Step 7:** Commit `feat(web): phone menu, search and touch sizes`.

### Task 9: Queue cards and a colour test that sees CSS

**Files:**
- Create: `frontend/src/components/QueueCard.tsx`, `components/QueueCard.test.tsx`
- Modify: `components/ActionQueue.tsx`, `components/Dashboard.tsx:67-77`, `App.tsx` (`onOpenAlerts`), `theme/theme.css`, `theme/theme.test.ts`, `style.css:166,173,181,182`, `i18n/en.ts`, `i18n/id.ts`

**Interfaces:**
- Consumes: `QueueItem` from `ActionQueue.tsx`, `AlertActionDialog` (Task 4)
- Produces: `<QueueCard item={QueueItem} locale onOpen?={(zoneId: string) => void} actions?={ReactNode} />`; `queueCounts(items: QueueItem[]): Record<Severity, number>` in `QueueCard.tsx`

- [ ] **Step 1: Write the failing tests**
  - `QueueCard` shows the severity as text ("Critical" / its `id` label), the zone code, and the last seen date. A farm-level alert (`zoneId: null`) renders no button.
  - `queueCounts` returns 0 for missing severities.
  - Colour test: read `style.css` and `theme/theme.css` with `readFileSync(new URL('../style.css', import.meta.url), 'utf8')` and assert the length is above 0. Skip `var(...)` and `color-mix(...)`; fail on hex and `rgb(`.
- [ ] **Step 2:** Run `npx vitest run src/components/QueueCard.test.tsx src/theme/theme.test.ts`. Expected: FAIL, with `style.css` named as an offender.
- [ ] **Step 3:** Implement. Card order: severity badge and zone on the first line, alert name as the title, explanation, last seen date, then actions. The title is the largest text on the card.
- [ ] **Step 4:** Dashboard: show the counts per severity above the first 6 cards. When there are more, the button reads `dash.viewAllAlerts` ("View all {count} alerts" / "Lihat semua {count} peringatan") and opens the Alerts page through a new `onOpenAlerts` prop. Tapping a card opens its zone.
- [ ] **Step 5:** Replace the literal colours in `style.css` with `var(--c-ink)` or `color-mix(in srgb, var(--c-ink) 45%, transparent)`. Check that the printed daily sheet is still dark on white in dark mode; if not, set light values for it inside `@media print` using variables from `theme/colors.ts`.
- [ ] **Step 6:** Run `npx vitest run` and `npx tsc -b`. Expected: PASS.
- [ ] **Step 7:** Commit `feat(web): clearer queue cards and a real colour check`.

### Task 10: Check in the browser and write it down

**Files:**
- Modify: `about_project.md`

- [ ] **Step 1:** Run these at the same time: `npx vitest run`, `npm run build` (both in `frontend`), and `mvn -q -f backend/pom.xml test`. Expected: all pass, and the DB tests are not skipped.
- [ ] **Step 2:** Start the backend and web against the scratch database. At 375 x 812, 768 x 1024 and 1280 x 800, in both languages and both themes, check Dashboard, Alerts, Zones, Inventory and Devices:
  - no sideways page scroll; menu, search and sign-out can be reached
  - an issue exported to CSV opens as a negative number in a spreadsheet
  - "Load more" adds rows without repeats (seed more than 200 alerts in the scratch database)
  - a stale zone shows its marker in the list, header, table and chart
- [ ] **Step 3:** In `about_project.md`, describe the new parameters, the 200-row pages, the stale rules and the phone layout in §2.69. Remove D9 and W1 from §3.3 and shorten R4 to the lists still cut. Remove the "UI gaps" line from §4 and this plan from the list of plans not started.
- [ ] **Step 4:** Add to the todo list what this plan leaves out: total counts for lists, server-side alert text search, and stacked cards for wide tables on phones.
- [ ] **Step 5:** Commit `docs: record UI gaps hardening`.
