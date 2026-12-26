# H4 Plan — After Harvest / Post-Production (Slices 11–13)

- [x] Branch `feat/h4-post-production` from `main` (`ad95efc`)
- [x] Add `065_post_production_storage.sql`, `066_post_production_processing.sql`, `067_post_production_quality_recall.sql`
- [x] Add `POST_PRODUCTION_PROCESSED`, `BULK_HANDOFF_DISPATCHED`, `LOT_RECALL_QUARANTINED` outbox constants
- [x] Add `backend/.../postproduction/{PostProductionDtos,PostProductionService,PostProductionController}.java`
- [x] Register 9 DTOs in `ContractTest.java`; add offline `PostProductionMathTest.java` and DB `PostProductionApiTest.java`
- [x] Add web types, API client methods, feature-gated `PostProductionPanel.tsx` (`PostProductionView`), `AppShell.tsx` + `App.tsx` switch gating, EN/ID i18n, and `PostProductionPanel.test.tsx`
- [ ] Run DB migrations `065`–`067`, `PostProductionApiTest`, and regenerate `docs/api/openapi.json` (`OpenApiTest`) once Docker Desktop is running
