# H3 Slice 9 Plan — Role Dashboards

- [x] Branch `feat/h3-role-dashboards` from `feat/h2-budgets-margin` (`65aaf66`)
- [x] Add `backend/.../dashboard/{RoleDashboardDtos,RoleDashboardService,RoleDashboardController}.java` (no new migration)
- [x] Register 7 dashboard DTOs in `ContractTest.java` and add `RoleDashboardApiTest.java`
- [x] Add web types, API client methods, `RoleDashboardSection.tsx` (`RoleDashboardView`), embed in `Dashboard.tsx`, EN/ID i18n, and `RoleDashboardSection.test.tsx`
- [ ] Run DB integration test (`RoleDashboardApiTest`) and regenerate `docs/api/openapi.json` (`OpenApiTest`) once Docker Desktop is running
