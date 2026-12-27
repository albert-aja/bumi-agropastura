# H6: Whole Company Analytics — Implementation Plan & Status

**Branch:** `feat/h6-company-analytics` (from `main` `449680a`)
**Spec:** `docs/superpowers/specs/2026-12-27-h6-company-analytics-design.md`

## Checklist

- [x] Create isolated worktree `.claude/worktrees/h6-company-analytics` from `main`.
- [x] Add `CompanyAnalyticsDtos`, `CompanyAnalyticsService`, and `CompanyAnalyticsController` (`/api/v1/farms/{farmId}/company/...`, zero actuator words, zero new migrations).
- [x] Register 8 DTO pairs in `ContractTest`, add offline `CompanyAnalyticsMathTest` and DB `CompanyAnalyticsApiTest`.
- [x] Add TypeScript interfaces, `api/client.ts` methods, EN/ID localization (`nav.company`, `h6.*`), `CompanyAnalyticsPanel.tsx`, `CompanyAnalyticsPanel.test.tsx`, and `AppShell`/`App` role gating.
- [ ] Run `CompanyAnalyticsApiTest` and `OpenApiTest` once Docker Desktop is available.
- [ ] Manual browser check as `supervisor`, `manager`, and `field_operator`.
- [ ] Merge to `main` (requires user approval).
