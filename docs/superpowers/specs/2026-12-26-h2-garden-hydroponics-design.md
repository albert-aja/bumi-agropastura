# H2 Slice 7 Design — Garden & Hydroponics (D2b)

Date: 2026-12-26
Branch: `feat/h2-garden-hydroponics` (from `main` `f3830d5`)
Migration: `063_garden_hydroponics.sql`

## Goal
Track short-cycle garden beds, greenhouse soil, and hydroponic systems by reusing `growing_medium_profiles` / `growing_medium_profile_versions` (`009`), adding short crop cycles (`hort_cycles`), and recording append-only nutrient and reservoir readings (`hort_nutrient_readings`) with advisory EC/pH target-range flags.

## Constraints
- Advisory only: EC and pH out-of-range flags compare logged readings against each cycle's target bounds and never diagnose plant disease.
- Append-only readings: edits and voids create new rows linked by `corrects_id`; `forbid_mutation()` blocks `UPDATE` and `DELETE`.
- Module gate: requires `horticulture_hydroponics` enabled on the organization.
- Scope & roles: requires `crop` scope; Field Operator reads + logs readings, Supervisor creates/updates cycles, Manager adds org growing media.
- All UI text lives in both `en.ts` and `id.ts`.

## Schema (`063_garden_hydroponics.sql`)
- Seeds 4 global medium templates (`nft_leafy`, `dwc_raft`, `coco_drip`, `rockwool_slab`) with v1 default EC/pH/temperature params.
- `hort_cycles`: zone-scoped short cycle records with system kind, optional growing medium version, dates, plant count, inherited or overridden EC/pH targets, status, and harvested yield (kg).
- `hort_nutrient_readings` + `current_hort_nutrient_readings` view: append-only EC, pH, water temperature, dissolved oxygen, reservoir action, and solution volume.
- RLS enabled on both tables with read-only `field_operator` select policies.

## API (`/api/v1/farms/{farmId}/horticulture`)
- `GET /media`, `POST /media` (`MANAGER`, idempotent)
- `GET /cycles`, `POST /cycles` (`SUPERVISOR`, idempotent), `PATCH /cycles/{cycleId}` (`SUPERVISOR`)
- `GET /readings`, `POST /readings` (`FIELD_OPERATOR`, idempotent)
- `GET /summary` (`FIELD_OPERATOR`)
