# Mobile UI/UX revamp: design

Date: 2026-12-24. Status: awaiting approval.
Mockups (local, not committed): `<main checkout>/.superpowers/mockups/mobile-revamp.html`.
Companion to `2026-12-24-web-ui-revamp-design.md`.

## Intent

The web app is being redesigned. The Flutter field app must look like the same product: modern, minimal, professional,
and easy to use outdoors.

## Goals

- One visual system with the web app: same hex colours, same status language.
- Home answers "what needs me today" without tapping.
- Every screen built from the same global widgets.

## Non-goals

- Web, backend, schema, API, sync or database changes.
- New features or new data on any screen.
- Dark mode (colour names must allow it later).

## Anti-goals

- No invented or placeholder data, and no controls that do nothing.
- No loss of a function, role restriction, module or scope gate, offline behaviour or translation.

## Start condition

No app code until `feat/mobile-stock` and `agent-d/fertilizer-dispatch-expiry` are merged into `main`.
Both are in `origin/main` as of 2026-12-24 (local `main` is behind). The implementation branch starts from
`origin/main`, and the screen inventory is taken again from it.

## Approaches

| Approach | For | Against |
|---|---|---|
| A: new look, same layouts | Least work | Home and Field Ops stay long lists |
| **B: new look, rebuilt Home and Field Ops (picked)** | Better first screen and faster action finding; same four tabs | More work |
| C: B plus a "Record" button replacing the Field Ops tab | Fastest logging | Changes field workers' habits |

B picked by the product owner on 2026-12-24.

## Design

### One colour file and theme

- `mobile/lib/core/theme/app_colors.dart` is the only file with `Color(0x…)` or `Colors.*`. A test fails otherwise.
- Values: page `#f6f7f4`, card `#ffffff`, border `#e6e9e2`, text `#17231a`, muted `#69766b`, brand `#1f6b3a`,
  side (top bar) `#122a1c`, water `#2477b3`, ok `#2e8b4f`, warning `#c77d0a`, critical `#c0392b`,
  ok tint `#e8f4ec`, warning tint `#fdf1dd`, critical tint `#fbe9e7`, track `#eceee9`.
  Info tint `#e6f0f7` is new (builder's mockup call; the web spec has none).
- `core/theme/app_theme.dart` builds `ThemeData` from those colours: card radius 14, control radius 8,
  buttons at least 48 dp high, inputs, app bar, navigation bar, chips, dialogs, sheets, snack bars.
  Screens take styling from the theme and do not restyle locally.
- Inter, bundled as an asset (not fetched at runtime), tabular figures for numbers.
- Outdoor readability: warning text on its tint is low contrast. Web colours are kept; check on a real phone in sunlight.

### Global widgets (`core/widgets/`)

| Widget | Use |
|---|---|
| `AppCard` | every boxed block, with info, warning and error variants |
| `StatusChip` | status as colour plus a word |
| `KpiTile` | Home numbers |
| `ActionTile` | Field Ops grid |
| `ListRowCard` | rows: work, stock, equipment, sync items |
| `SectionHeader`, `PageTitle` | headings |
| `PrimaryButton`, `SecondaryButton`, `BottomActionBar` | actions; replaces `OutdoorButton` |
| `EmptyState`, `ErrorBanner`, `LoadingState` | states |
| `AppDialog`, `AppSheet` | confirmations and sheets |

Existing `SyncStatusPill` and `TriStateNumberField` are restyled, behaviour unchanged.
Form inputs are styled by the theme.

### Frame

- Dark green top bar: farm selector, sync pill (opens sync sheet), scan button, overflow menu with language and sign out.
- Bottom bar unchanged: My Work, Tasks, Field Ops, Alerts, with the alert badge.
- Full-screen pages use a white app bar with back; the main action sits in a bottom bar.

### Screens (all of them; the plan ticks each off)

- **Login:** green banner with the logo, form below; offline PIN link and language switch stay.
- **PIN unlock:** same components, centred.
- **Home:** auth-pause banner when it applies, title and role, four number tiles (queued, conflicts, open alerts,
  zones), my work, active alerts. The "Field Ops" shortcut button goes: the tab does the same.
  The no-farm-access state stays.
- **Tasks, work order, new report:** shared cards and chips; start, complete and save in the bottom bar.
- **Field Ops:** two-column tile grid under the same sections and the same gates. Farm Map and Scan stay here too.
- **Entry forms** (the one `OpsScreen` for every action): shared inputs, tri-state field restyled, Save in bottom bar.
- **Alerts:** severity chip, status, acknowledge and resolve under the same role rule; restyled dialogs.
- **Sync sheet and conflict compare, sign-out dialog, pickers and snack bars:** shared dialog and sheet.
- **Stock lookup, log consumption, equipment (and its sheet), map (and area sheet), scan (and its sheet):**
  same functions on shared widgets. Map layer colours come from `app_colors.dart`.

The mockups show layout; sample data in them is not real. Where a mockup and the current app disagree about
what a screen contains, the app wins, except for the Home and Field Ops changes above.

### Text

All user-visible text comes from `app_en.arb` and `app_id.arb`; the generated files are not edited by hand.
Text still hard-coded in a touched screen moves to the ARB files.

## Order of work

1. Colours, theme, font, global widgets, colour test.
2. Frame, login, PIN.
3. Home, Tasks, work order, report.
4. Field Ops, entry forms, alerts, sync sheet.
5. Stock, equipment, map, scan.

Each step leaves the app working.

## Verification

- `flutter analyze` and `flutter test` pass, including l10n parity; tests change only where layout changed.
- Each screen checked in EN and ID on a 360 dp wide phone, also with large system text, as field operator and supervisor.
- `about_project.md` updated after each step.

## Left to the builder

Widget file layout and parameters, spacing, icons, loading indicators.
