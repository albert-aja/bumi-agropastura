# Web UI/UX revamp: design

Date: 2026-12-24. Status: approved. Mobile gets its own design doc.
Mockups (local, not committed): `<main checkout>/.superpowers/mockups/web-revamp.html`.

## Intent

The web app looks dated ("web from the 90s") and fixing it is a priority. Make it modern, minimal and professional,
with good data visualisation. The web app is the desk view; field workers use the Flutter mobile app.
References supplied by the product owner: farm dashboards with a dark green side menu, white rounded cards, large KPI
numbers, a map-centred home and a photo-style login.

## Goals

- One visual system across every web screen.
- A new Dashboard that answers "what needs me today" without clicking.
- Water data shown as charts and gauges, not only tables.
- Usable from 1280 px desktop down to a 768 px tablet; no broken layout at 360 px.

## Non-goals

- The mobile app.
- Backend, schema or API changes.
- New features (weather forecast, tasks, soil pH, social or OTP login). Weather forecast is a later feature.
- Dark mode (tokens must allow it later).

## Anti-goals

- No invented or placeholder data, and no controls that do nothing.
- No loss of an existing function, role restriction or translation.

## Start condition

Implementation starts only after the other agents' branches are merged into `main`
(`feat/iot-simulator-base`, `agent-d/fertilizer-dispatch-expiry`, `feat/f2-water-balance-v2`, `feat/mobile-stock`).
The implementation plan is written only after that merge, with the screen inventory taken again from `main`.

## Required by the product owner (approved 2026-12-24)

- **Every screen is redesigned:** all pages in the merged `main`, including login, each map panel, drawer and modal,
  dialogs, and loading, empty and error states. The plan lists them one by one and each is ticked off.
- **Consistent:** screens are built only from the shared components; no per-screen styling of buttons, cards, tables,
  forms, tabs, badges or dialogs, and no inline `style={{…}}` for appearance.
- **One colour file:** every hex code lives in `frontend/src/theme/colors.ts` (TypeScript so the map layers can use
  it too); CSS reads them as variables. A test fails if a hex code appears elsewhere in `frontend/src`.
- **Global components:** shared components live in `frontend/src/components/ui/` and are reused everywhere.

The farm selector below is approved as written.

## Approaches

| Approach | For | Against |
|---|---|---|
| **Tailwind + shadcn/ui, Recharts, Lucide (picked)** | Closest to the references; we own the component code | Most rework |
| Mantine with its charts | Ready-made, faster | Looks more stock |
| Current plain CSS + Recharts | Smallest change | Every component hand-built; drifts again |

Picked by the product owner on 2026-12-24.

## Constraints

- React 18, TypeScript, Vite, MapLibre stay.
- Every user-visible string comes from `frontend/src/i18n/en.ts` and `id.ts`.
- Numbers keep their real precision and units; `null` shows as "—", never 0.
- Advisory only: no control may suggest the app drives pumps or valves.
- Fonts and assets are bundled, not loaded from third-party hosts.

## Design

### Visual system
- Colours as CSS variables: page `#f6f7f4`, card white, border `#e6e9e2`, text `#17231a`, brand `#1f6b3a`,
  side menu `#122a1c`, water `#2477b3`, OK `#2e8b4f`, warning `#c77d0a`, critical `#c0392b`.
- Status is always colour plus a word.
- Inter (bundled), 14 px base, tabular numbers in tables. Card radius 14 px.
- Use the logo already added on the fertilizer branch once merged.

### Frame
- Left side menu grouped Monitor (Dashboard, Zones, Map, Devices), Operate (Inventory, Fertilizer, Labels),
  Admin (Setup). Items appear under the same role rules as today.
- Top bar: page title, farm selector, EN/ID switch, user menu with sign out.
- Farm selector: one app-wide, remembered choice. Dashboard, Zones and Devices
  also offer "All farms"; screens that act on one farm (Map, Inventory, Labels, Setup, Fertilizer) require one.
- Below 900 px the side menu becomes a top strip (mockup) or drawer.
- Each screen has its own URL (React Router), so back and refresh work. Builder's call on route names.

### Screens
- **Dashboard (new, default):** four KPI cards (zones, zones in stress or critical, open alerts, devices reporting);
  field map coloured by water status; "Needs action" list with acknowledge and resolve; zone table with a
  wilting-point-to-field-capacity bar. Scoped to the selected farm, with an "All farms" choice.
- **Zones:** zone list, then zone page: soil-water line chart over snapshot history with field-capacity and
  wilting-point lines (gaps for incomplete days), gauge of available water `(closing − WP) / (FC − WP)` clamped to
  0–100 % with the real mm beside it, planned/actual/effective irrigation bars, history table, calculation trace,
  alerts, daily input in a side sheet.
- **Map:** same functions and MapLibre; toolbar, layer panel and drawers restyled with the shared components.
- **Devices, Inventory, Labels, Setup, Fertilizer:** same functions on shared table, form, tab, dialog and
  empty-state components. Empty states say what to do first (e.g. Inventory: warehouse, bin, item, then receive).
  Label print output is unchanged.
- **Login:** split screen, illustration left (swap for a licensed or own farm photo when one exists), form right.
- **Tagline** (system-wide, shown on login): "Crops, herds, and field proof in one place." /
  "Tanaman, ternak, dan bukti lapangan dalam satu tempat."

### Code shape
- `components/ui/` for shadcn components; one shared chart wrapper and status badge.
- `App.tsx` is split into a layout, routes and one component per screen.
- `style.css` shrinks to tokens, Tailwind entry, print rules and map overrides.
- Existing logic in `lib/` and the API client stay as they are.

## Order of work

1. Tokens, Tailwind, shared components, frame and routes.
2. Login and Dashboard.
3. Zones.
4. Devices, Inventory, Labels, Setup, Fertilizer.
5. Map.

Each step leaves the app working.

## Verification

- `npm test` and `npm run build` pass; existing tests are updated only where markup changed, not behaviour.
- Each screen checked in the browser in EN and ID, at 1280, 768 and 360 px, as owner and as supervisor.
- `about_project.md` updated after each step.

## Left to the builder

Route names, chart styling details, component file layout, loading skeletons.
