# H3 Slice 10 Plan — Forecasts & Risk

- [x] Integrate H2 Slices 5–8 (`061`–`064`) and H3 Slice 9 on `merge/h2-h3-slices-5-10`
- [x] Add `backend/.../forecast/{ForecastDtos,ForecastService,ForecastController}.java` (no new migration)
- [x] Register `StreamForecast`, `UnusualValueFlag`, `ForecastRiskSummary` in `ContractTest.java`
- [x] Add offline unit test `ForecastMathTest.java` and DB test `ForecastApiTest.java`
- [x] Add web types, API client method, `ForecastRiskSection.tsx` (`ForecastRiskView`), embed in `Dashboard.tsx`, EN/ID i18n, and `ForecastRiskSection.test.tsx`
- [x] Run full combined offline verification (`ContractTest`, `ForecastMathTest`, `tsc`, `vitest`, `npm run build`)
- [ ] Run DB integration tests (`060`–`064` + `HealthAuditApiTest`, `PlantationApiTest`, `HorticultureApiTest`, `FinanceApiTest`, `RoleDashboardApiTest`, `ForecastApiTest`) and regenerate `docs/api/openapi.json` (`OpenApiTest`) once Docker Desktop is running
