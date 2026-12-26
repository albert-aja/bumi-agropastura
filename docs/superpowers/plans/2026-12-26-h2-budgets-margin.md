# H2 Slice 8 Plan — Budgets & Margin (D9)

- [x] Branch `feat/h2-budgets-margin` from `main` (`f3830d5`)
- [x] Add `supabase/migrations/064_budgets_margin.sql` (`finance_allocation_policies`, append-only `farm_expenses`/`farm_income` + views, `farm_budgets`, manager-only RLS)
- [x] Add `backend/.../finance/{FinanceDtos,FinanceService,FinanceController}.java`
- [x] Register 7 finance DTOs in `ContractTest.java` and add `FinanceApiTest.java`
- [x] Add web types, API client methods, `FinancePanel.tsx` (`FinanceView`), manager-only `Finance` route in `AppShell.tsx` + `App.tsx`, EN/ID i18n, and `FinancePanel.test.tsx`
- [ ] Run DB integration tests (`FinanceApiTest`, migration `064`) and regenerate `docs/api/openapi.json` (`OpenApiTest`) once Docker Desktop is running
