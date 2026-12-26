# H2 Slice 7 Plan — Garden & Hydroponics (D2b)

- [x] Branch `feat/h2-garden-hydroponics` from `main` (`f3830d5`)
- [x] Add `supabase/migrations/063_garden_hydroponics.sql` (4 global media seeds, `hort_cycles`, append-only `hort_nutrient_readings`, view, RLS)
- [x] Add `backend/.../horticulture/{HorticultureDtos,HorticultureService,HorticultureController}.java`
- [x] Register `GrowingMedium`, `HortCycle`, `NutrientReading`, `HortSummary` in `ContractTest.java` and add `HorticultureApiTest.java`
- [x] Add web types, API client methods, `HorticultureSection.tsx` (`HorticultureView`), `Garden & Hydro` tab in `CropsPage`, EN/ID i18n, and `HorticultureSection.test.tsx`
- [ ] Run DB integration tests (`HorticultureApiTest`, migration `063`) and regenerate `docs/api/openapi.json` (`OpenApiTest`) once Docker Desktop is running
