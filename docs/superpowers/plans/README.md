# Plan index and build order

Snapshot updated **27 December 2026** (`origin/main` at `f2c5dcc`). This file maps the todo list in [about_project.md §4](../../../about_project.md) to the plan files, and gives a proposed order. Details stay in §4 and in each plan. The order is a **proposal**; the product owner has not approved it.

Migration files run from `001` to `048` without gaps, plus `049`–`054`, `057`–`071`, and `081` (`055`, `056`, and `072`–`080` reserved/planned). A new file takes the next free number when its branch is merged. The register and the list of old numbers are in about_project.md §3.4.

Plans live in this folder. Designs live in [../specs](../specs/). All of them are in the main folder.

## 1. Plans that still have work

Checkboxes inside the plans are not reliable: finished plans were never ticked. Use this table and the status note in each plan.

| Plan | Done | Left | Migration | Waits for |
|---|---|---|---|---|
| [January safety](2026-12-26-january-safety.md) | built, on `main` | cut-over check and a test run not confirmed | `053` | **apply to the real database before 1 January 2027** |
| [Prove what is built](2026-12-26-prove-what-is-built.md) | 0 of 7 | all; task 1 (tests on `main`) first | none | owner's review; a phone for task 6 |
| [Biogas and manure](2026-12-26-biogas-and-manure.md) | **all 5 tasks done** (API, web + tests, offline phone + tests) | browser, real-phone & Docker DB check | `040` | Docker DB / real phone |
| [Phone safety](2026-12-26-phone-safety.md) | parts of tasks 6 and 7 | tasks 1 to 5 and 8, rest of 6 and 7; **D1 first** | none | owner's review; a phone for task 8 |
| [Security before a customer](2026-12-26-security-before-customer.md) | tasks 1, 2, 3, 4, 5 done; task 6 migration written (`082_api_role.sql`) | Docker DB run for `ApiRoleSchemaTest`, task 7 (`BUMI_DB_RLS_ROLE=bumi_api` default flip) | `082` | Docker DB |
| [Start without SQL, slices B to D](../specs/2026-12-26-start-without-sql-design.md) | slice A on `main` (`054`); team scope editing (`764610c`) on `main` | B (rest of team invites), C, D; no plans yet | none yet | owner's go |
| [Fire watch follow-ups](2026-12-26-fire-watch-follow-ups.md) | code of all tasks on `main` | checks a person must do (see "Resume here") | `049` to `052`, used | FIRMS key, phone, Firebase project |
| [Movement trips, part B](2026-12-26-movement-trips-part-b.md) | 0 of 9 | all | `056` | a real run of vaccination part A (advised) |
| [Business horizons H2 to H6](2026-12-26-business-horizons-roadmap.md) | **all 20 slices (H2–H6) built & on `main`** (`057`–`070`; offline backend/web tests & builds pass) | Docker DB tests (`*ApiTest` for slices 4–20), `OpenApiTest` regen, manual browser check | `057`–`070` | Docker Desktop & browser check |
| [Feeding, feed holds and species profiles](2026-12-26-feeding-and-species-profiles.md) | PR 0 test run done | feature PRs | planned | owner's go |
| [Aquaculture, phases 2 to 4](2026-12-27-aquaculture-next-phases.md) | Phase 1 on `main` (`071`); 0 of 8 in phases 2–4 | all in phases 2–4 (Task 2 absorbed into Slice 2 below) | `076` to `080` | owner's go; task 4 waits for the feeding plan, task 8 for expert figures |
| [F4–F7 calculations and irrigation planner](2026-12-28-f4-f7-and-irrigation-planner.md) | **approved 28 Dec 2026**; 0 of 8 slices | Slices 1, 2, 3A, 3B, 4A, 4B, 5A, 5B (1 worktree/PR per slice) | `086`+ (next free on `main`) | ready to start Slice 1 on owner trigger |
| [Field Coach extensions](2026-12-30-field-coach-extensions.md) | slice A (tasks 1 and 2 of 7) | slices B (post-harvest packs) and C (badge sharing) | `115` used; slice C takes the next free one | owner's go; expert review of slice B text |
| [Biological care and stage-aware cues](2026-12-31-biological-care-cues.md) | 13 of 13 on local `main` | browser and phone checks (with an airplane-mode pass); expert values for several cues | `139`–`144` | merged into local `main`; not pushed |
| [B2B document pack](2027-01-02-b2b-document-pack.md) | 8 of 8 on `feat/b2b-document-pack` | browser and phone checks | `168` | merge approval |
| [Phone sync traffic](2026-12-31-phone-sync-traffic.md) | 4 of 5 and docs | server before app | none | physical phone check |
| [First web load](2026-12-31-first-web-load.md) | 4 of 4 | none | none | photo credit for `plant-soil.jpg` |
| [Procurement workflow and supplier scorecards](2026-12-31-procurement-workflow.md) | 9 of 9 on local `main` | browser and phone checks | `136`–`138` | merged into local `main`; not pushed |
| [Cycle post-mortem scorecard](2026-12-31-cycle-scorecard.md) | 8 of 8, on local `main` | browser check | none | browser check |
| [Observability and maintainability](2026-12-31-observability-and-maintainability.md) | all 5 tasks (the last two file splits arrive with `feat/care-cues`) | none | `126` and `127` used | nothing |
| [Photo and sign-off for costly losses](2026-12-31-loss-photo-signoff.md) | 7 of 7 built | browser and phone checks | `146` | nothing |
| [Colonies, forage and strata](2027-01-01-colonies-forage-strata.md) | 0 of 9 | all; three separate pull requests | next three free numbers | owner's review of D1 to D7 |

## 2. Plans already built

Code is in `main`; leftovers are in §4.

- [Drafts for secondary forms](2026-12-31-drafts-for-secondary-forms.md): phone check still open
- [Calculation platform and IoT (F0, F1)](2026-12-18-f0-f1-calc-platform-and-iot.md), [hardening brief](../../phase1-hardening-brief.md)
- Phone: [phase 2](2026-12-23-mobile-phase2-field-ops.md), [phase 3](2026-12-23-mobile-phase3-core-ops.md), [phase 4](2026-12-23-mobile-phase4-equipment.md), [UI revamp](2026-12-24-mobile-ui-revamp.md)
- Web: [UI revamp part 1](2026-12-24-web-ui-revamp-part1.md)
- Sensors: [simulator part 1](2026-12-24-iot-simulator-part1.md), [part 2 screens](2026-12-24-iot-part2-sensor-screens.md), [part 3 GPS](2026-12-25-iot-simulator-part3-gps.md)
- [Mobile maps, media and reports](2026-12-30-mobile-maps-media-reports.md): offline map waits for a licence check, never run against a real server
- [Unify ops](2026-12-25-unify-ops-backend.md), [fire watch](2026-12-25-fire-watch.md)
- [Fertilizer follow-ups](2026-12-26-fertilizer-follow-ups.md): last tests were written but never run
- [Vaccination part A](2026-12-26-vaccination-part-a.md): never run on a database
- [January safety](2026-12-26-january-safety.md) (`053`) and [start without SQL, slice A](2026-12-26-start-without-sql-a.md) (`054`)
- [Harvest reconciliation](2026-12-25-harvest-reconciliation.md) (`041`), [fruit bunch delivery](2026-12-26-fruit-bunch-delivery.md) (`046`), [UI gaps](2026-12-26-ui-gaps-hardening.md) (`013`), [daily NPK](2026-12-26-flora-npk-phase4c.md) (`032`, `047`): state of testing in about_project.md §2
- **Business roadmap H2–H6 (code on `main`, DB tests & browser check pending Docker):**
  - H2: [production lots](2026-12-26-h2-production-lots.md) (`057`), [crews & attendance](2026-12-26-h2-crews-attendance.md) (`058`), [stock & machine cost](2026-12-26-h2-stock-machine-cost.md) (`059`), [transfers](2026-12-26-h2-transfers.md) (`060`), [scouting & health](2026-12-26-h2-scouting-health.md) (`061`), [plantation & nursery](2026-12-26-h2-plantation-nursery.md) (`062`), [garden & hydroponics](2026-12-26-h2-garden-hydroponics.md) (`063`), [budgets & margin](2026-12-26-h2-budgets-margin.md) (`064`)
  - H3: [role dashboards](2026-12-26-h3-role-dashboards.md) (no migration), [forecasts & risk](2026-12-26-h3-forecasts-risk.md) (no migration)
  - H4: [post-production](2026-12-26-h4-post-production.md) (`065`–`067`, off by default)
  - H5: [commerce & B2B selling](2026-12-26-h5-commerce.md) (`068`–`070`, off by default)
  - H6: [whole company analytics](2026-12-27-h6-company-analytics.md) (no migration)

## 3. Proposed order

**Since this order was written:** waves 1 and 4 (fire watch part) have their code on `main`, as has slice A and part of waves 3B and 3C. The text below is the original proposal.

"No plan" means a plan must be written first. Items in one wave can run side by side unless a note says otherwise.

### Wave 0: close what is open

1. Biogas and manure is merged, but `main` was not tested after that merge. Run the full server and web tests on `main` first, then review task 4 and build task 5.
2. Fire watch follow-ups: tasks 1, 2 and 4 to 7 (code) are merged; task 3 waits for a person. Tasks 8 to 11 are left; `feat/fire-watch-and-nfc` (`cb219b0`) holds drafts for 8 and 10 and is otherwise superseded.

### Wave 1: before 1 January 2027 (§4.1)

[January safety](2026-12-26-january-safety.md). It can run beside wave 0:

| Item | Note |
|---|---|
| `water_balance@2` decision (A1) | dated 1 January; the plan proposes to stay on version 1 |
| "Placeholder values" label (A1) | |
| Approval bypass (S1), self-made scopes (S2) | one migration; S2 also blocks the team page |
| Time zone guard (R1) | |
| Service reminder fault (D11) | |

### Wave 2: prove what is built

[Plan](2026-12-26-prove-what-is-built.md). Its task 1 runs before wave 1 is built, if time allows.

- Vaccination part A, fertilizer follow-ups, ration: every query and screen
- Fire watch tasks 1 and 2, including the distance fault (D10)
- The outdated server tests, then the full server, web and phone test runs
- A real phone and a FIRMS key: fire task 3 and the phone item in §4.2

### Wave 3: ready for a first customer

| Track | Todo items | Plan |
|---|---|---|
| A. Setup | §4.4 slice A, then B (team), C and D | slice A ready; B, C and D have none |
| B. Security | §4.2 Security: uploads and limits, seeds, phone, then the database role | [ready](2026-12-26-security-before-customer.md) |
| C. Data and phone | §4.2 Phone, with queue ownership (D1) first; then §4.2 Data for server and web | phone [ready](2026-12-26-phone-safety.md); server and web none |
| D. Running it | §4.2 Running it; CI first, because it protects every later wave | none |

### Wave 4: features with a plan

1. Movement trips and papers (part B)
2. Fire watch tasks 8 to 11, from the plan's "Resume here"

### Wave 5: polish and calculations (no plan)

- Web §4.5: grouped menu, accessibility, faster load, then single pages
- Phone §4.6: freshness and drafts first, then new screens
- Calculations §4.7: expert review first, then F4 to F7
- Server §4.8 and map §4.9

### Wave 6: business roadmap

**Built & merged on `main`:** all 20 slices across H2–H6 (code + offline tests/builds pass; DB integration tests for slices 4–20, `OpenApiTest` regen, and browser check still pending Docker Desktop). Pick ideas from §4.11 after DB verification.

## 4. Overlaps to settle

| Overlap | Proposal |
|---|---|
| Security task 6 closes tables to direct writers | every later migration with a new table ends with `call apply_api_policies();` |
| Phone "Push messages" (§4.6) and fire tasks 5 to 7 | build push once, in the fire plan; other alerts reuse it |
| "Pages for long lists" (R4) and UI gaps | UI gaps did alerts, snapshots and movements; R4 keeps the rest |
| "Palms per hectare" (§4.11) and H2.6 | **done on `main`** (`081_block_palm_count.sql`, commit `811439d`) |
| "Module switches" (§4.4) and "Grouped menu" (§4.5) | one rule decides which pages show; build it with the menu |
| "Spraying records" and "Evidence folder" (§4.11), and H2.5 | plan them together |
| "Origin statement" (§4.11) and H2.1 | needs production lots first |
| "Milk and egg curves" (§4.11) and H3 | curves first, forecast later |
| "Purchase requests" (§4.11), H2.3 and H5 | keep receipt cost in H2.3; supplier parts wait for H5 |
| "Weekly digest", "Reports by schedule", "WhatsApp messages" (§4.11) | one delivery service, after push |

## 5. Needs a person

| Who | What | Blocks |
|---|---|---|
| Owner | `water_balance@2` decision | wave 1 |
| Owner | review of the January, phone, security, slice A and fire watch decisions | waves 1, 3 and 4 |
| Owner | 3 to 5 real mill tickets | trust in the fruit bunch figures |
| Owner | Firebase project, FIRMS key | fire tasks 3 and 7 |
| Agronomist | placeholder water, crop and fertilizer values; fire class limits | trust in results |
| Vet | PMK and LSD schedules | real use of vaccination |
| Anyone | one Android phone and one iPhone | wave 2 |
