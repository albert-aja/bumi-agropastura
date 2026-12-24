# Web UI Revamp, Part 1 (unclaimed files) Implementation Plan

**Goal:** Apply the approved design to every web file no other agent branch has changed.

**Spec:** `docs/superpowers/specs/2026-12-24-web-ui-revamp-design.md`

**Execution:** native, in this session (the product owner said to start). Branch `feat/web-revamp`.

## Global constraints
- Do not edit files changed on unmerged branches: `index.html`, `App.tsx`, `api/client.ts`, `types/api.ts`,
  `i18n/en.ts`, `i18n/id.ts`, `style.css`, `ActionQueue*`, `ApiForm`, `DeviceAdmin*`, `FertilizerPanel*`,
  `SetupPanel*`, `Login`, `lib/{deviceAdmin,fertilizer,forms,setup}.ts`.
- Hex codes only in `src/theme.css`; a test enforces it (held files listed as temporary exceptions).
- No new user-visible strings (language files are held). No behaviour changes.

## Review focus
1. Held pages must still look and work as before or better once Tailwind's reset is loaded.
2. Label printing output unchanged.
3. Map click, measure, draw and drawers still work after restyling.
4. 360 px width: tables scroll, nothing clipped.
5. Status stays colour plus word.

## Tasks
1. **Theme:** add Tailwind 4, lucide-react, clsx, tailwind-merge. `theme.css` holds tokens and layer order
   `theme, base, legacy, components, utilities`, importing `style.css` into `legacy`. `main.tsx` imports it.
   Test `theme.test.ts`: no hex in `src` outside `theme.css` and the held list.
2. **Components:** `components/ui/` with `cn`, `Button`, `Card`, `StatusBadge`, `PageHeader`, `Field`,
   `DataTable`, `Tabs`, `EmptyState`, `Notice`.
3. **Pages:** Devices, Inventory, Labels, zone list, alerts, alert history, daily input, calculation trace.
4. **Map:** restyle `.map-*` / `.hyd-*` classes from `theme.css`; replace inline styles in `components/map/`.
5. **Verify:** `npm test`, `npm run build`, browser check of each page at 1280 and 360 px, EN and ID.

## Part 2 (after the branches merge)
Side menu and routes, Dashboard, zone charts, farm selector, Login, Setup, Fertilizer, device admin,
action queue, deleting `style.css`, `about_project.md`.
