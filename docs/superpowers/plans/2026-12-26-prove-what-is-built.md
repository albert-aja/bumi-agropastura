# Prove What Is Built Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to work through this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Know, from real runs, which features on `main` work, and have one list of the faults that remain.

**Architecture:** No new feature. First the automatic tests on a clean database, then a walk through the features nobody has ever opened, then a real phone. Every fault gets one row in a results file; only small faults are fixed here.

**Tech Stack:** Maven / JUnit, PostgreSQL 16 in Docker, Vitest, Flutter 3.47 or newer, Supabase local stack for sign-in.

**Spec:** No separate spec. Source: `about_project.md` §3.6, §4.2 ("Make the server tests green", "Run the full phone tests", "Test on a real Android and iPhone") and §4.3 (vaccination, biogas, ration, fire watch step 1).

## Status

Written 26 December 2026. **Planning only:** the owner asked for plans, not building. No task is started, nothing was run. `main` was at `d36a286`.

**Update, same day, `main` at `2438abf`:** the rest of harvest reconciliation, fruit bunch delivery, UI gaps, daily NPK, scope checks, NFC tags and pen QR labels came in too. Add them to the walk in Task 3, with a user of narrow scope for the scope checks. Other sessions were repairing the outdated server tests and the service reminder fault in the main folder, not committed yet. Look at `git log` before Task 1 and skip what is done.

**Why this matters:** biogas, fertilizer follow-ups, vaccination, ration and the server part of harvest reconciliation all reached `main` in one day. No full test run has been done since. Three files were merged by hand: `FertilizerBatchService.java`, `client.ts`, `FertilizerPanel.tsx`.

## Decisions (please check these)

1. **Order:** Task 1 comes before the [January safety](2026-12-26-january-safety.md) build, so old faults and new faults do not mix. Tasks 2 to 6 may come after it. If time is short, January safety wins, because of its date.
2. **New vaccination tests need your word.** You said "skip tests" for that feature three times. This plan therefore walks through it by hand and writes no tests for it. The todo item "write the missing tests" stays open.
3. **Fix here only what is small:** at most about 20 changed lines and no database change. Anything larger becomes a todo item.
4. **Fire watch tasks 1 to 3 stay in [their own plan](2026-12-26-fire-watch-follow-ups.md).** This plan only says when they run.
5. **No real farm data and no production system.** Only the throwaway database and a local Supabase stack with demo users.

## Global Constraints

- Work in a new worktree from `main`, branch `chore/prove-built`.
- Own database container: `BUMI_PG_NAME=bumi-pg-prove BUMI_PG_PORT=55450`. The script deletes a container of the same name, so never reuse another session's name.
- **Skipped is not passed.** Database tests skip silently without their variables. Write down run, failed and skipped every time.
- A result is written only after it was seen. "Not tried" is a valid result.
- Two test runs never share one database at the same time.
- Never put a key or password in the results file, in git or in chat.

## Results file

`docs/test-results/2026-12-prove-built.md`, made in Task 1. One table for counts, one for faults:

| Column | Content |
|---|---|
| No. | F1, F2, … |
| Where | page, route or test |
| Did | exact steps |
| Expected / Seen | both, short |
| Weight | blocks use, wrong result, or cosmetic |
| Outcome | fixed (commit), or link to the todo item |

---

### Task 1: The automatic tests on `main`

**Files:** create the results file. Modify `test/ApiFlowTest.java`, `test/ContractTest.java`, `docs/api/openapi.json`. (`test/...` means `backend/src/test/java/com/bumi/agropastura/...`.)

- [ ] **Step 1:** Start the database and load its variables:

```bash
export BUMI_PG_NAME=bumi-pg-prove BUMI_PG_PORT=55450
bash scripts/scratch-db.sh && source scripts/scratch-db.env
export BUMI_IT_DB_URL='jdbc:postgresql://localhost:55450/postgres?stringtype=unspecified' BUMI_IT_SEEDED=1
```

Expected: every migration from `001` to `048` applies.

- [ ] **Step 2:** Run at the same time, since they share nothing: `mvn -f backend/pom.xml test "-DexcludedGroups=e2e"`; `npx vitest run` and `npm run build` in `frontend`; `flutter analyze` and `flutter test` in `mobile`, with `C:/Users/Albert/flutter/bin/flutter`. Write the counts down.
- [ ] **Step 3:** Compare the failures with this list. Each other failure is a new fault.

| Known failure | What to do |
|---|---|
| `EquipmentApiTest.serviceInterval…` | leave; fixed by January safety Task 2 |
| `ApiFlowTest.http_roleBoundaries…` | Step 4 |
| `ContractTest.frontendRoutes…` | Step 4 |
| `ContractTest.everyControllerRoute…` | Step 4 |
| `OpenApiTest.savedCopy…` | Step 5 |

- [ ] **Step 4:** Correct the three outdated tests. An operator's plan proposal answers 200 or 201 and is stored as `pending_approval`. The route reader recognizes `PUT`. The controller reader joins the address on the class with the one on the method. Do not weaken any other check in them.
- [ ] **Step 5:** `BUMI_WRITE_API_DOCS=1 mvn -f backend/pom.xml test -Dtest=OpenApiTest`. Read the diff: only routes added since the last copy may appear.
- [ ] **Step 6:** Run the end-to-end test alone on a freshly made database: `mvn -f backend/pom.xml test -Dgroups=e2e`.
- [ ] **Step 7:** Run the full server tests again. Expected: only the `EquipmentApiTest` case fails. Commit: `test: bring server tests up to date; first results`.

### Task 2: A place where one can sign in

The throwaway database has no login, so pages need the Supabase stack.

- [ ] **Step 1:** `supabase start`. Apply all migrations in name order, then the seeds, as README §1 says. Write down each command that differs from the README and correct the README.
- [ ] **Step 2:** Start backend and web as in README §2 and §4, with `BUMI_WEATHER_ENABLED=false` and `BUMI_FIRE_ENABLED=false`. Start the backend once with the `dev-seed` profile.
- [ ] **Step 3:** The owner signs in as each demo user (owner, manager, supervisor, operator). Expected: each sees the farms that `001_v1_dev_seed.sql` gives them.

### Task 3: Walk through the new features on the web

For every row: do it as the named user, in English and once in Bahasa Indonesia, and look for raw codes, missing text and console errors.

**Vaccination** (§2.72)

| As | Do | Expect |
|---|---|---|
| manager | turn on the PMK schedule | herds appear in the due list with dates |
| supervisor | register a tagged animal, record its shot | it leaves the due list, or gets the next date |
| supervisor | record a shot for an untagged group, for part of the heads | "partly done", correct number left |
| supervisor | void that shot | the group is due again, no second herd event |
| operator | open the page | reads, cannot record |
| anyone | wait for the hourly check, or restart | alert opens for an overdue herd and closes after the shot |
| supervisor | offer LSD for a goat herd | not offered |

**Biogas, manure and fertilizer** (§2.73 and its [plan](2026-12-26-biogas-and-manure.md))

| As | Do | Expect |
|---|---|---|
| supervisor | collect manure from a pen, feed part to a digester, use part in a fertilizer batch | the amount left is right after each step |
| supervisor | try to use more than is left | refused, reason readable |
| supervisor | record manure, leave the tab halfway, come back, send | recorded once |
| supervisor | take out digestate, log gas | totals and trace show the origin |
| manager | set company quality limits, add a block entry with P and K as element, then as oxide | both are labelled; an entry without a label is marked |
| manager | make a season plan larger than the fertilizer on hold | shortfall shown, alert after the daily run |

This is also the first real use of the hand-merged fertilizer code.

**Ration** (§2.71)

| As | Do | Expect |
|---|---|---|
| supervisor | set a ration for a herd, log feeding for a closed day | expected and actual feed shown, trace opens |
| supervisor | log a feeding in litres | the day shows no figure, never a partial sum |
| manager | set pen area | crowding figure appears |

- [ ] **Step 1:** Vaccination table. - [ ] **Step 2:** Biogas and fertilizer table. - [ ] **Step 3:** Ration table.
- [ ] **Step 4:** Review the biogas web screen by reading `git diff 10657ff 6d1baf1`, and write the missing `ManurePanel.test.tsx` as that plan's Task 4 says.
- [ ] **Step 5:** Fix small faults, each with a test (not for vaccination, see decision 2). Commit per fault.

### Task 4: Open every other page once

- [ ] **Step 1:** As owner, open all menu pages and every tab with demo data, at 1440 px and 390 px wide, light and dark. Write down errors, endless loading, raw codes and overflow. Do not report again what W1 to W7 in §3.3 already say.
- [ ] **Step 2:** Stop the backend and reload three pages. Expected: a readable message. Start it again and write down which pages recover.

### Task 5: Fire watch

- [ ] **Step 1:** Do Tasks 1 and 2 of the [fire plan](2026-12-26-fire-watch-follow-ups.md), including fault D10.
- [ ] **Step 2:** Its Task 3 waits for a person with a FIRMS key and a phone. It can share the phone session in Task 6.

### Task 6: A real phone

*Needs a person with an Android phone; an iPhone if there is one.*

- [ ] **Step 1:** Install a debug build that points to the computer's address (README §5). Sign in as operator, set a PIN.
- [ ] **Step 2:** Flight mode on. Record a daily reading, a field report with two photos, a stock use, a vaccination shot (as supervisor) and a fire patrol stop. Close the app fully, open it with the PIN.
- [ ] **Step 3:** Flight mode off, sync. Expected on the web: each record once, with the time it was made, and all photos.
- [ ] **Step 4:** Send a report, cut the signal while it uploads, sync again. Expected: no double record.
- [ ] **Step 5:** Sign out with records waiting, sign in as another user. Write down what happens. This is issue D1; do not fix it here.
- [ ] **Step 6:** Write down phone model, system version and results.

### Task 7: Close

- [ ] **Step 1:** Every fault has an outcome. Open faults become todo items in `about_project.md` §4 with an ID in §3.3.
- [ ] **Step 2:** Rewrite §3.6 with the new counts and the commit. Remove "never run" from §2.59, §2.71, §2.72 and §2.73 only where Tasks 1 to 6 proved it. Take the finished items out of §4.2 and §4.3.
- [ ] **Step 3:** Update the biogas and vaccination plan status notes. Remove the container `bumi-pg-prove`. Commit, and ask before merging.

## Needs a person

| Who | What |
|---|---|
| Owner | decisions 1 and 2; sign in for Task 3 |
| Anyone with an Android phone | Tasks 5 and 6 |
| Owner | FIRMS key |
| Vet | the PMK and LSD numbers; a working screen does not make them right |

## Not in this plan

- A real MQTT broker, S3 photo storage, real sensors and trackers. They belong with the "Running it" work in §4.2.
- Automatic end-to-end browser tests and CI: own plan.
- Walking through harvest reconciliation: it has no screens yet, so only the automatic tests in Task 1 cover it.
- New features, and the biogas phone screen (Task 5 of its plan).
