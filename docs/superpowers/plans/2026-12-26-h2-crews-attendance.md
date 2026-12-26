# H2 Slice 2: Crews & Attendance Implementation Plan

**Branch:** `feat/h2-crews-attendance` | **Migration:** `058_crews_attendance.sql` | **Spec:** `docs/superpowers/specs/2026-12-26-h2-crews-attendance-design.md`

- [x] Step 1: Migration `058_crews_attendance.sql` (`crews`, `crew_workers`, `crew_piece_rates`, `crew_attendance`, `crew_piece_entries`, views, triggers, RLS).
- [x] Step 2: Backend `crews` package (`CrewDtos`, `CrewService`, `CrewController`) + `ContractTest` registrations.
- [x] Step 3: `CrewsApiTest` covering rate visibility, append-only corrections/voids, crew rate overrides, missing-rate `incomplete` flags, idempotency, cross-farm/role/scope refusals.
- [x] Step 4: Web **Crews** tab in `WorkPage` (`CrewsPanel.tsx`, `CrewsPanel.test.tsx`, `api.ts`, `client.ts`, `en.ts`, `id.ts`).
- [x] Step 5: Verify DB/Maven (incl. OpenAPI regen & `ContractTest`) and frontend (`tsc`, `vitest`, `build`).
  - PostGIS DB: 55 migrations + seeds OK (`bumi-pg-crews` removed).
  - Backend: `CrewsApiTest` 5/5, `OpenApiTest` 3/3 (after `BUMI_WRITE_API_DOCS=1` regen), `ContractTest` 4/4.
  - Frontend: `tsc --noEmit` 0 errors, `vitest` 251/251 passed, `npm run build` (`tsc -b && vite build`) passed.
  - Not tried in a browser (no local Supabase Auth stack).
- [x] Step 6: Update roadmap, `about_project.md`, and commit on `feat/h2-crews-attendance`.
