# H3 Slice 9 Design — Role Dashboards

Date: 2026-12-26
Branch: `feat/h3-role-dashboards` (stacked on `feat/h2-budgets-margin` `65aaf66`)
Migration: **none** (pure read-only aggregation over H2 records + `FaunaAnalyticsService`)

## Goal
Deliver role-scoped dashboards for **Owner**, **Manager**, and **Supervisor**, including the **Pen Heat Stress** advisory dashboard view built on `FaunaAnalyticsService`.

## Rules
- **Supervisor zero-money guarantee:** `SupervisorDashboardDto` and the Supervisor UI tab contain no cost, pay rate, income, budget, or margin numbers.
- **Incomplete cost propagation:** If any farm or cost source has missing costs, `totalCostIdr` and `marginIdr` stay `null` with `incomplete: true` (never coerced to `0`).
- **Advisory pen heat stress:** Displays THI max/mean, mild/critical hours, head count, and stocking utilization without controlling barn equipment.
- **Role/scope/org enforcement:** Owner requires `Role.OWNER` (aggregates same-organization farms only); Manager requires `Role.MANAGER` + operational scope; Supervisor requires `Role.SUPERVISOR` + operational scope (`sensors`-only denied).
- All UI text lives in both `en.ts` and `id.ts`.

## API (`/api/v1/farms/{farmId}/dashboards`)
- `GET /supervisor?date=`
- `GET /manager?from=&to=`
- `GET /owner?from=&to=`
