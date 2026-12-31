# First Web Load Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** built and checked in a local browser.

**Goal:** The sign-in page downloads about a quarter of today's script and a photo of about 120 KB instead of 3.2 MB.

**Architecture:** Pages that are not needed at sign-in load on demand, as 26 others already do. Each language becomes its own file, and only the one in use is loaded before the first render. A small script checks the build so the size cannot grow back unnoticed.

**Tech Stack:** React 18, Vite 5, Vitest.

**Spec:** "Shrink the first web load" in [about_project.md §4.2](../../../about_project.md#s-4-2). The decisions below complete it.

## Measured

Taken from a production build of `main` and a trial build of tasks 2 and 3 in a scratch copy:

| Main script | Size | Gzip |
|---|---|---|
| Today | 1,523 KB | 448 KB |
| Pages on demand | 811 KB | 250 KB |
| Pages on demand and languages split | 388 KB | 119 KB |

One language adds roughly 65 KB gzip, so sign-in downloads about 185 KB of script instead of 448 KB. The photo at 1600 px and quality 72 is 123 KB; today it is 3,312 KB at 5184 × 3456.

## Decisions

1. **`IncompleteQueue` gets its own file.** It is shown on Today but lives in `DailyAndComparison.tsx` beside the charts and the care encyclopedia. Making that file load on demand without moving it would still download all of it on the first screen after sign-in.
2. **The entry stays one file with `App.tsx`.** Splitting `Workspace` out of `App.tsx` would save little more and move 600 lines.
3. **`t()` stays synchronous.** The language is loaded before it is used, so the roughly 170 files that call `t()` do not change.
4. **If the chosen language cannot be loaded,** the other one is tried at start. When switching later, the page keeps its current language.

## Global Constraints

- No hardcoded user-facing strings; `en.ts` and `id.ts` keep identical keys.
- No external image URLs; photos stay under `frontend/src/assets/`.
- The Content Security Policy in `index.html` does not change.
- No new dependencies.

## Review Focus

1. The first sign-in of a field operator with no stored language switches to Bahasa Indonesia without showing raw keys such as `nav.map`. (Task 3)
2. A person who picks a language while the role's default is still loading keeps their own choice. (Task 3)
3. A report template published from an Indonesian page still gets an English label, not the Indonesian text twice. (Task 3)
4. The setup code screen and the setup wizard render outside the page's `Suspense`; they must show a loading state, not crash. (Task 2)
5. Switching a zone tab must not blank the zone list on the left. (Task 2)

---

### Task 1: Size check and smaller photo

**Files:**
- Create: `frontend/scripts/check-bundle.mjs`
- Modify: `frontend/package.json` (script `check:bundle`), `frontend/vite.config.ts` (`build.manifest: true`)
- Modify: `frontend/src/assets/plant-soil.jpg`, `frontend/src/assets/CREDITS.md`

**Interfaces:**
- Produces: `npm run check:bundle`, run after `npm run build`. It exits 1 and prints each broken limit.

- [ ] **Step 1: Write the check.** Read `dist/.vite/manifest.json`, start at `index.html`, and follow `imports` (not `dynamicImports`) to get the files loaded at start. Limits:
  - all start scripts together: at most 430,000 bytes uncompressed
  - no image in `dist/assets` above 400,000 bytes
  - no start script contains the text `recharts-surface`, a class name of the chart library

- [ ] **Step 2: Run it and see it fail.** In `frontend/`: `npm run build` then `npm run check:bundle`. Expected: three failures: about 1,523,000 bytes of script, `plant-soil` at 3,312,235 bytes, and charts in the start script.

- [ ] **Step 3: Replace the photo** with a copy 1600 px wide (1600 × 1067), JPEG quality 72, progressive, metadata removed. Look at it full-screen at 1920 px. The original stays in git history. Add its row to `CREDITS.md`; the photographer is not recorded in the repository, so ask the owner and do not guess.

- [ ] **Step 4: Run again.** Expected: the photo limit passes; the two script limits still fail. They pass after Tasks 2 and 3, so do not add `check:bundle` to any automatic step before then.

- [ ] **Step 5: Commit** `perf(web): shrink the sign-in photo and add a bundle size check`

---

### Task 2: Load pages on demand

**Files:**
- Create: `frontend/src/components/IncompleteQueue.tsx` (moved from `DailyAndComparison.tsx:310` to the end of that component)
- Modify: `frontend/src/components/DailyAndComparison.tsx`, `frontend/src/App.tsx:22-69, 444-481, 658-703`
- Test: `frontend/src/components/IncompleteQueue.test.tsx`

**Interfaces:**
- Produces: `export default function IncompleteQueue(props)` with the same props as today.

- [ ] **Step 1: Write the test** `lists zones without a reading and says when a farm failed`, with a mocked `api` as in the neighbouring component tests: one zone without a reading appears by its code, and a second farm whose calls reject shows the `ui.farmFailed` text. It fails because the file does not exist.

- [ ] **Step 2: Move the component** without changing its behaviour. Import `today.css` in the new file if it uses those classes. Remove imports the old file no longer needs.

- [ ] **Step 3: Make these `lazy`** in `App.tsx`. For named exports use `lazy(() => import('./components/X').then((m) => ({ default: m.Name })))`.
  - default exports: `AlertsPanel`, `DevicesPanel`, `DailyInputForm`, `ZoneNpkCard`, `ZoneDiagnosticsCard`, `CodeStep`, `SetupWizard`
  - named exports: `ZoneHeader` and `Snapshots` (`ZoneWorkspace`); `AlertsPage`, `CropsPage`, `IrrigationPage` (`OperationsPages`); `ReportsPage`, `WorkPage` (`FieldDataPages`); `MorningRound`, `ZoneComparison`, `FieldGuide` (`DailyAndComparison`)
  - stay static: `Dashboard`, `GettingStarted`, `IncompleteQueue`, `ActionQueue`, `ZoneList`, `LookAhead`, `QuickSearch`, `Login`, `AppShell`, `AssetPassportDrawer` (`ZoneList` already imports it)

- [ ] **Step 4: Add `Suspense` boundaries**, each with the existing `SkeletonLoader` and the `ui.loading` label:
  - around `CodeStep` and around `SetupWizard`, which return before the page's boundary
  - inside `<section className="right">` around the zone content, so the left column stays visible while a tab loads

- [ ] **Step 5: Run** `npx tsc -b`, `npm test`, `npm run build`, `npm run check:bundle`. Expected: types and tests pass; the script total is about 811,000 bytes, still over the limit; the chart limit passes.

- [ ] **Step 6: Commit** `perf(web): load pages, charts and the care encyclopedia on demand`

---

### Task 3: Load one language

**Files:**
- Modify: `frontend/src/i18n/index.ts`, `frontend/src/main.tsx`, `frontend/src/App.tsx:111-131, 172-173, 229-233, 278-281`, `frontend/src/components/FieldDataPages.tsx:406-411`, `frontend/vite.config.ts`
- Create: `frontend/src/test/setup.ts`
- Test: `frontend/src/i18n/loadLocale.test.ts`

**Interfaces:**
- Produces, in `i18n/index.ts`:
  - `loadLocale(locale: Locale): Promise<void>`: loads the file once; calls at the same time share one request; a failed load can be tried again
  - `loadStartLocale(): Promise<Locale>`: loads `loadStoredLocale() ?? 'en'`, or the other language if that fails, and returns the one loaded; throws if both fail
  - `t(...)`, same signature: the asked language, then any loaded language, then the key
- Removed: the export `dictionaries`; only `i18n/index.ts` uses it.

- [ ] **Step 1: Write the failing tests.** Use `vi.resetModules()` and `vi.doMock` for `./en` and `./id` so each test starts with nothing loaded:
  - before loading, `t('en', 'nav.map')` is `'nav.map'`; after `loadLocale('en')` it is `'Map'`
  - with only `en` loaded, `t('id', 'nav.map')` is `'Map'`; after `loadLocale('id')` it is `'Peta'`
  - with `id` stored and its file failing, `loadStartLocale()` returns `'en'`
  - a failed `loadLocale('id')` rejects, and a second call succeeds once the file is available

- [ ] **Step 2: Run and see them fail.** `npx vitest run src/i18n/loadLocale.test.ts`. Expected: `loadLocale` is not a function.

- [ ] **Step 3: Implement** with `import('./en')` and `import('./id')`; keep only `import type { TranslationKey } from './en'` at the top. In `src/test/setup.ts` await both `loadLocale` calls, and set `test.setupFiles` to it, so existing tests keep working unchanged.

- [ ] **Step 4: Load before the first render.** In `main.tsx`, call `startTheme()`, await `loadStartLocale()`, then render `<App startLocale={locale} />`. `App` passes it to `Workspace`; both use it as the initial language instead of `loadStoredLocale() ?? 'en'`.

- [ ] **Step 5: Load before switching.** Sign-in toggle, shell toggle and the role default all await `loadLocale(next)` before setting state. The toggles store the choice only after the load succeeds; on failure nothing changes. Use `createLatest` from `lib/loads.ts` in `Workspace`, so a role default that arrives late cannot replace a manual choice. Do not make `loadAll` wait for the language.

- [ ] **Step 6: Fix the template label.** In `publish`, await `loadLocale('en')` and `loadLocale('id')` inside the existing `try`, before building `fields`. Without this, `t()` falls back and the wrong language would be saved. Then run `git grep -nE "t\('(en|id)'" -- frontend/src` and confirm this is the only place outside tests that uses a fixed language.

- [ ] **Step 7: Run** `npx tsc -b`, `npm test`, `npm run build`, `npm run check:bundle`. Expected: all pass, the script total is about 388,000 bytes, and `en` and `id` are separate files in `dist/assets`.

- [ ] **Step 8: Commit** `perf(web): load only the language in use`

---

### Task 4: Check in the browser and record it

**Files:** Modify `about_project.md`, `docs/superpowers/plans/README.md`, and the status line of this plan.

- [ ] **Step 1: Try the production build** with `npm run preview` and an empty cache:
  - sign-in loads one language file, no `recharts`, and the small photo
  - switching the language on sign-in and in the shell changes all text, and a reload keeps it
  - Today, Zones (all three tabs), Alerts, Crops, Irrigation, Work, Reports, Morning, Compare and Guide open without a console error
  - with the network set to offline, switching to the language not yet loaded keeps the page readable
- [ ] **Step 2: Update `about_project.md`:** loading on demand, language files and the size check in §2.40, then delete the finished item from §4.2. If the browser check was not done, say so in Part 3.
- [ ] **Step 3: Check the document** as `CLAUDE.md` rule 6 asks: unique headings and anchors, working links, balanced `<details>`.
- [ ] **Step 4: Commit** `docs: record the smaller first web load`
