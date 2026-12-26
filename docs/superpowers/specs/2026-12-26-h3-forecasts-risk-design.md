# H3 Slice 10 Design — Forecasts & Risk

Date: 2026-12-26
Branch: `merge/h2-h3-slices-5-10` (merges into local `main`)
Migration: **none** (pure read-only computation over `trace_lots`, `batches`, `livestock_events`, and `crop_observations`)

## Goal
Provide range-based output forecasts (`crop_yield`, `forage`, `milk`, `egg`) and advisory unusual-value risk flags for supervisors, managers, and owners.

## Rules
- **Insufficient history stays missing:** streams with `< 4` samples or `< 28` days span return `sufficientData: false`, `reason: "insufficient_history"`, and `null` estimates (never fake `0`).
- **80% statistical range:** weekly bucket mean ± `1.28 * sampleStd` projected across `horizonDays / 7.0`, floored at `0`, plus second-half vs first-half `trendPct`.
- **Advisory unusual-value flags** (never diagnoses disease):
  - `HIGH_REJECT_RATE` (`WARNING` > 15%, `CRITICAL` > 30%)
  - `OUTPUT_OUTLIER_HIGH` / `OUTPUT_OUTLIER_LOW` (`|z| >= 2.5` warning, `>= 3.5` critical)
  - `MORTALITY_SPIKE` (7-day rolling group sum `>= 3` head warning, `>= 5` critical)
  - `EXTREME_WATER_CHEMISTRY` (`pH < 4.5` / `> 8.5` or `EC > 4.0 mS/cm`, warning)
- **Access:** `Role.SUPERVISOR` + operational scope (`crop`, `livestock`, `inventory`, `field_ops`, `water`); `sensors`-only and `field_operator` denied (`403`).
- All UI text lives in both `en.ts` and `id.ts`.

## API (`/api/v1/farms/{farmId}/forecasts`)
- `GET /summary?lookbackDays=180&horizonDays=30`
