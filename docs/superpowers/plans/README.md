# Plan index and build order

Snapshot of 26 December 2026. This file maps the todo list in [about_project.md §4](../../../about_project.md) to the plan files, and gives a proposed order. Details stay in §4 and in each plan. The order is a **proposal**; the product owner has not approved it.

Plans live in this folder. Designs live in [../specs](../specs/). All of them are in the main folder.

## 1. Plans that still have work

Checkboxes inside the plans are not reliable: finished plans were never ticked. Use this table and the status note in each plan.

| Plan | Done | Left | Migration | Waits for |
|---|---|---|---|---|
| [January safety](2026-12-26-january-safety.md) | 0 of 6 | all, **before 1 January 2027** | `065` | owner's review |
| [Prove what is built](2026-12-26-prove-what-is-built.md) | 0 of 7 | all; task 1 (tests on `main`) first | none | owner's review; a phone for task 6 |
| [Biogas and manure](2026-12-26-biogas-and-manure.md) | tasks 1 to 3 of 5; 4 (web) built, not reviewed or tested; all in `main` | review and test 4, build 5 (phone) | `051` | a full test run on `main` |
| [Harvest reconciliation](2026-12-25-harvest-reconciliation.md) | tasks 1 to 6 of 12, in `main` | 7 to 12; hiding its alerts from field operators (task 8) is **needed before any deploy** | `052` | a full test run on `main` |
| [Daily NPK, `flora.npk@1`](2026-12-26-flora-npk-phase4c.md) | backend draft on `feat/flora-npk`, never tested; paused | read inputs from the fertilizer ledger, screens, review | `043` | owner's go; the ledger is now in `main` |
| [UI gaps](2026-12-26-ui-gaps-hardening.md) | 0 of 10 | all | `064` | nothing |
| [Start without SQL, slice A](2026-12-26-start-without-sql-a.md) | 0 of 8 | all | `063` | owner's review |
| [Fire watch follow-ups](2026-12-26-fire-watch-follow-ups.md) | 0 of 11 | all | `054` to `057` | owner's review; key, phone and Firebase project for tasks 3 and 7 |
| [Movement trips, part B](2026-12-26-movement-trips-part-b.md) | 0 of 9 | all | `062` | a real run of vaccination part A (advised) |
| [Fruit bunch delivery](2026-12-26-fruit-bunch-delivery.md) | 0 of 7 | all | `061` | harvest reconciliation, 3 to 5 real mill tickets |
| [Business horizons H2 to H6](2026-12-26-business-horizons-roadmap.md) | 0 of 20 slices | all; each slice needs its own plan | none yet | its "Gate 0": scope checks and the setup wizard |

## 2. Plans already built

Code is in `main`; leftovers are in §4.

- [Calculation platform and IoT (F0, F1)](2026-12-18-f0-f1-calc-platform-and-iot.md), [hardening brief](../../phase1-hardening-brief.md)
- Phone: [phase 2](2026-12-23-mobile-phase2-field-ops.md), [phase 3](2026-12-23-mobile-phase3-core-ops.md), [phase 4](2026-12-23-mobile-phase4-equipment.md), [UI revamp](2026-12-24-mobile-ui-revamp.md)
- Web: [UI revamp part 1](2026-12-24-web-ui-revamp-part1.md)
- Sensors: [simulator part 1](2026-12-24-iot-simulator-part1.md), [part 2 screens](2026-12-24-iot-part2-sensor-screens.md), [part 3 GPS](2026-12-25-iot-simulator-part3-gps.md)
- [Unify ops](2026-12-25-unify-ops-backend.md), [fire watch](2026-12-25-fire-watch.md)
- [Fertilizer follow-ups](2026-12-26-fertilizer-follow-ups.md): last tests were written but never run
- [Vaccination part A](2026-12-26-vaccination-part-a.md): never run on a database

## 3. Proposed order

"No plan" means a plan must be written first. Items in one wave can run side by side unless a note says otherwise.

### Wave 0: close what is open

1. Biogas and manure is merged, but `main` was not tested after that merge. Run the full server and web tests on `main` first, then review task 4 and build task 5.
2. Harvest reconciliation is merged up to task 6. Finish tasks 7 to 12, with task 8 first or before any deploy.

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
| B. Security | §4.2 Security; scope checks (S3) first, then direct writes (S5), then the restricted role (S4) | none |
| C. Data and phone | §4.2 Data and Phone; queue ownership (D1) first | none |
| D. Running it | §4.2 Running it; CI first, because it protects every later wave | none |
| E. Web lists and small screens | §4.3 UI gaps | ready |

### Wave 4: features with a plan

1. Movement trips and papers (part B)
2. Fire watch tasks 4 to 11
3. Daily NPK on the fertilizer ledger
4. Fruit bunch delivery tasks 4 to 7

### Wave 5: polish and calculations (no plan)

- Web §4.5: grouped menu, accessibility, faster load, then single pages
- Phone §4.6: freshness and drafts first, then new screens
- Calculations §4.7: expert review first, then F4 to F7
- Server §4.8 and map §4.9

### Wave 6: business roadmap

H2 slices 1, 2, 3 and 6 first (they do not depend on each other), then 4, 5 and 7, then 8. H3 to H6 follow. Pick ideas from §4.11 only after this order is agreed.

## 4. Overlaps to settle

| Overlap | Proposal |
|---|---|
| Fruit bunch tasks 2 and 3 **change** harvest code that is already in `main` | its handover note covers this: do fruit bunch task 2 before harvest tasks 9 to 11, so the screens show the right counts |
| Phone "Push messages" (§4.6) and fire tasks 5 to 7 | build push once, in the fire plan; other alerts reuse it |
| "Pages for long lists" (R4) and UI gaps | UI gaps covers alerts, snapshots and movements; R4 keeps the rest |
| "Palms per hectare" (§4.11) and H2.6 | add `palm_count` once, in H2.6 or earlier |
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
| Owner | review of the slice A and fire watch decisions | waves 3 and 4 |
| Owner | 3 to 5 real mill tickets | fruit bunch task 4 |
| Owner | Firebase project, FIRMS key | fire tasks 3 and 7 |
| Agronomist | placeholder water, crop and fertilizer values; fire class limits | trust in results |
| Vet | PMK and LSD schedules | real use of vaccination |
| Anyone | one Android phone and one iPhone | wave 2 |
