# H2 Slice 2: Crews & Attendance (D5)

Date: 2026-12-26. Branch: `feat/h2-crews-attendance`. Migration: `058_crews_attendance.sql`.

## Why

Labour cost and attendance are core inputs for farm margin (H2 Slice 8) and external payroll export. This app records work, rates, and calculated earnings only — no banking or payment disbursement.

## Scope

1. **Tables (`058_crews_attendance.sql`):**
   - `crews` (farm-scoped crew groups).
   - `crew_workers` (employees and external contractors, `pay_basis` in `daily|piece|mixed`, optional `daily_rate_idr`).
   - `crew_piece_rates` (append-only versioned rates by `effective_from`, optional `crew_id` override).
   - `crew_attendance` (append-only daily records with `corrects_id`, `voided`, and `current_crew_attendance` view).
   - `crew_piece_entries` (append-only piece-rate outputs with `corrects_id`, `voided`, and `current_crew_piece_entries` view).
2. **Visibility & missing-rate rules:**
   - Supervisors (scope `field_ops`) manage crews/workers (no pay rates), daily attendance, and piece-rate output.
   - Managers/Owners (scope `field_ops`) set wage/piece rates, inspect earnings summary, and export formula-safe CSV for external payroll.
   - Missing daily or piece rate marks the worker `incomplete: true` with `null` amount — never coerced to `0`.
3. **Web UI:** new **Crews** tab inside the **Work** page (`CrewsPanel.tsx`), keeping the sidebar count unchanged.
