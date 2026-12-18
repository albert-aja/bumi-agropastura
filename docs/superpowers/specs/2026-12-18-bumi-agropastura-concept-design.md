# Bumi Agropastura: system concept (full farm ERP)

Date: 2026-12-18. Status: draft, waiting for approval. Imaginary project: all open choices were delegated to the
builder and are marked **(call)**.

## 1. Intent

Bumi Agropastura is a **full farm ERP** for plantation and livestock companies: water and irrigation, crops and harvest,
livestock, stock and purchasing, field work, sales and dispatch, cold chain and meat processing, telemetry, assets,
and finance. All of it runs on one foundation
where every number can be traced back to the inputs, people and rule versions that produced it.

**Main focus: the scientific formula path and IoT integration** (see the calculation-layer design). The ERP modules
exist to feed and use those calculations. There are no IoT devices yet; a device simulator stands in for them through
the same ingestion path.

The scope is the whole ERP now. It is **built module by module** in dependency order, because later modules consume what
earlier ones record (costs need stock issues and labor; sales need harvest; livestock feed needs stock). The
water-balance core (v1 phases 1 to 3) already exists and is the first module.

## 2. Users

| Role (RBAC, exists) | Who | Device | Typical day |
|---|---|---|---|
| `field_operator` | field crew, harvesters, stockmen, store keepers | phone, often offline | log readings, irrigation, harvest, head counts, stock issues |
| `supervisor` | estate / farm assistant, foreman | tablet or laptop | clear **Today**, approve plans and work, acknowledge alerts |
| `manager` | farm manager, store manager | laptop | farm status, purchasing, budgets, setup |
| `owner` | head office, finance | laptop | compare farms, approve big spend, close the month, publish rules |
| platform admin (new, outside orgs) **(call)** | the people running Bumi itself | laptop | maintain the global template catalogue |

Languages: **Bahasa Indonesia and English**, switchable per user; field roles default to Bahasa. Every screen, alert
message, report and validation error is translatable from day one. Alert and error *codes* stay English constants;
only their display text is translated.

## 3. Principles (every module)

1. **Advisory only for physical control.** No pump, valve or actuator commands, ever.
2. **Ledger, not overwrite.** Every changing quantity (soil water, stock, feed, fuel, harvest, head count, money) is an
   opening balance plus append-only movements with reason, source and actor. Corrections are reversing or new
   movements, never edits. Money follows double-entry.
3. **Never guess.** Missing stays missing (null + quality `missing`) and makes results `incomplete`. Provenance
   (`manual | weather_api | simulated | iot_sensor`) and quality (`measured | imported | estimated | carried_forward | missing`)
   travel with inputs.
4. **Versioned rules.** Crop, soil, species, calculation and price/rate rules are immutable versions; results record the
   version used.
5. **Planned, actual and calculated stay separate** in every module (irrigation, harvest targets, budgets, purchase vs receipt).
6. **Farm-scoped tenancy.** `/api/v1/farms/{farmId}/...`, checked in the backend on every call; Supabase RLS as a second
   wall. Org-level things (finance, purchasing across farms) live under `/api/v1/orgs/{orgId}/...` with org roles.
7. **One person, one login.** No shared accounts; every movement names a real person.
8. **Offline-first field entry.** Field screens save locally and send later; the server stays the judge.
9. **Modular monolith.** One Spring Boot app, one Postgres; each module owns its tables and service; modules talk
   through service interfaces and a domain-event (outbox) table, never by writing each other's tables.

## 4. Goals, non-goals, anti-goals

**Goals**
- Each role starts the day on **Today** and can clear it.
- A field operator records any field fact on a phone, offline, in under a minute.
- Cost per zone, batch, herd and farm comes from real movements (stock issued, labor, water, depreciation).
- Month-end close produces a trial balance per organization from the built-in ledger.
- Any figure can be traced to its inputs, people and rule versions.

**Non-goals**
- Statutory payroll (tax, BPJS filing): Bumi computes earnings and exports them.
- Tax filing and e-invoicing integrations.
- Native apps: a mobile-first PWA instead.
- Weather forecasting models: weather is imported, not modelled.

**Anti-goals**
- Anything that commands equipment.
- Silently filled, rounded or defaulted data.
- Shared logins, or records without a named actor.
- A module that skips the farm or org access check because it "only reads".
- A module that writes another module's tables directly.

## 5. Approaches considered

| | Approach | Trade-off | Decision |
|---|---|---|---|
| A | Water first, ERP later, scope decided later | safest, but ERP shape stays vague and foundations may need rework | rejected: user wants full ERP |
| B | Full ERP scope now, built module by module in dependency order | big design up front; each module ships whole and is usable | **picked** |
| C | Build all modules in parallel | fastest on paper, but costs/finance would be built before the data they need exists | rejected |

## 6. Modules, menus and build order

| # | Module | Menu | Main records | Depends on |
|---|---|---|---|---|
| M0 | **Platform** | Setup, Profile | orgs, farms, blocks, zones, people, roles, i18n, offline sync, outbox, template catalogue | — |
| M1 | **Water & Irrigation** (core built) | Today, Field Log, Water, Irrigation | weather, readings, plans with time windows, events, runs, snapshots, alerts | M0 |
| MT | **Telemetry** | Devices | device registry, time-series readings, device health | M0 |
| M2 | **Crops & Harvest** | Crops, Harvest | batches, stage history, harvest records, harvest rounds, yield | M0, M1 |
| M3 | **Inventory & Purchasing** | Stores, Purchasing | items, stores, stock ledger, purchase requests/orders, receipts, suppliers | M0 |
| M4 | **Livestock** | Livestock | herds, head-count ledger, weighings, grazing, forage balance, feeding, water, health; aquaculture behind a feature flag | M0, M2, M3 |
| M5 | **Work** | Work | work orders, crews, attendance, piece-rate output, earnings export | M0 |
| M6 | **Sales & Dispatch** | Sales | customers, contracts, dispatch/weighbridge tickets, invoices | M2, M4 |
| M7 | **Assets & Maintenance** | Assets | assets (pumps, lines, cold rooms, vehicles, machines), versioned specs, downtime, maintenance, depreciation | M0, M3 |
| M10 | **Cold Chain & Processing** | Cold Chain, Processing | cold rooms in use, product lots, chill/shrink movements, slaughter lots, carcass yield | M3, M4, M7, MT |
| M8 | **Finance** | Finance | chart of accounts, journal (double-entry), cost centres, budgets, AP/AR, month close | all above |
| M9 | **Reports & Analytics** | Reports | cross-module reports, audit exports | all above |

Build order: **formula and IoT first.** The calculation layer's F0-F7 sequence (calculation platform, IoT ingestion and
simulator, water balance v2, telemetry, flora, fauna, cold chain and carcass, circular and costing) comes first, with
minimal entry forms standing in for ERP inputs. The full ERP modules follow in the order **M3 -> M4 -> M2 -> M5 -> M6 ->
M7 -> M10 -> M8 -> M9**, replacing those minimal forms. Each module gets its
own detailed design and plan when its turn comes; this document fixes scope, boundaries and shared rules.

### Menu tree (what users see; hidden per role, enforced by backend)

```
Today                 my action queue across modules
Field Log             offline entry: rain gauge, irrigation done, harvest, head count, stock issue, problem report
Water                 zone soil-water, snapshots, trace
Irrigation            suggested/approved plans, plan vs actual vs effective, pump-line map, capacity
Crops                 batches, stages, harvest records, yield
Livestock             herds, counts, weights, grazing, forage balance, feeding, water, health
Cold Chain            rooms, lots in storage, temperatures, shrink, storage cost
Processing            slaughter lots, carcass yield predicted vs actual vs accepted
Devices               sensors and meters, data freshness, battery
Stores                items, stock on hand, issues, transfers, stock counts
Purchasing            requests, orders, receipts, suppliers
Work                  work orders, crews, attendance, piece-rate output
Sales                 customers, contracts, dispatch tickets, invoices
Assets                assets, downtime, maintenance
Finance               journal, accounts, cost centres, budgets, payables, receivables, month close
Reports               per module and cross-module, audit export
Setup                 org, farms, blocks, zones, pipes, people and roles, rules and versions
```

## 7. Tasks by role

| Role | Daily | Weekly / monthly |
|---|---|---|
| Field operator | log irrigation, rain gauge, harvest (bunches/kg), head counts, stock issues, problems; works offline | stock count when asked |
| Supervisor | clear Today; approve irrigation plans and work orders; acknowledge alerts; record stage changes; check harvest totals | approve purchase requests (small); review data gaps |
| Manager | farm status; purchase orders; receipts; dispatch | budgets vs actual; setup; staff and roles |
| Owner | — | approve large spend; month close; compare farms; publish rules |

## 8. Cross-cutting decisions **(calls)**

1. **Weather.** Weather is farm-level, imported daily from an online weather service that provides rain, max
   temperature and FAO-56 ET0 (e.g. Open-Meteo), tagged `weather_api / imported`. A farm can have rain gauges per block;
   a gauge reading overrides imported rain for zones in that block (`manual / measured`). Zones inherit their farm's
   weather. Field Log no longer asks for ET0 or temperature. Import failures leave values missing (never zero).
2. **Tenancy model.** Multi-company platform. A **global template catalogue** (crop, soil, species, calc config,
   default chart of accounts) is maintained by platform admins. Each organization gets **its own versions**, copied from
   the template on creation; owners publish new org versions. Runs resolve org versions only. This replaces today's
   global-only profiles (schema change in M0).
3. **Sign-in.** Office staff: email + password. Field crew: phone number + SMS one-time code. Every person has their own
   account; supervisors can invite crew to their farm. No shared logins.
4. **Offline.** Field Log is a PWA with a local queue. Each record gets a client-generated UUID and an idempotency key;
   the server accepts, rejects with a reason, or marks a conflict for a supervisor. Late data re-triggers affected
   calculations. Everything outside Field Log is online.
5. **Languages.** Bahasa Indonesia and English with i18n from M0; translation files per module.
6. **Calculations.** Nightly per farm in the farm's timezone, plus re-runs when late data arrives; manual re-run stays.
7. **Domain events.** Modules publish events (e.g. `stock.issued`, `harvest.recorded`, `work.completed`) to an outbox
   table; Finance and Reports consume them to post journal entries and build figures. Posting is idempotent per event.
8. **Finance depth.** Bumi keeps its own double-entry ledger (accounts, journals, cost centres = farm/zone/batch/herd,
   AP/AR, month close, budgets) and exports to an external accounting system as CSV. No tax filing.
9. **Currency.** IDR as the base currency; foreign currency allowed on purchase/sales documents with a rate
   recorded per document.

## 9. M1 completion (next build after M0 changes)

1. **Today:** open alerts, zones missing today's field data, plans to approve, incomplete runs, stage changes due.
2. **Irrigation planner:** each accepted run that ends in stress creates a *suggested* plan (mm -> minutes using line
   flow, zone share and application efficiency). Plan states `suggested -> approved | rejected`, plus `superseded` and
   `cancelled`; an edit creates a new plan that supersedes the old one; only approved plans count as "planned".
   Existing `planned` rows migrate to `approved`.
3. **Capacity:** plans get a start time and duration; the check sums flow per pump and power per supply for every
   overlapping window (`hydraulics.capacity`). Plans without a start time are checked against a daily hours budget and
   flagged `CAPACITY_UNCHECKED`. A pump without rated flow is "unknown", never assumed.
4. **Stage due:** the supervisor sets the expected date of the next stage on the batch; Today lists it when due.
5. **Reports v1:** daily water report, water use per zone, data gaps, run audit export.

## 10. Calculation layer

All formulas (water balance v2, flora, fauna, carcass, cold storage, telemetry, hydraulics, circular, costing) are
specified in `2026-12-18-calculation-layer-design.md`: pure, versioned modules with trace v2, flags and alerts.
Calculations never post ledger movements; the owning module posts `RECEIVE`, `CONSUME`, `TRANSFER`, `HARVEST_IN`,
`PROCESS_OUT`, `CHILL_IN`, `SHRINK_ADJ`, `DISPATCH_OUT`, `RETURN_IN`. Units add `kg` and `kWh` to the standard set.

## 11. Architecture (kept from v1)

Java 21, Spring Boot, MyBatis-Plus, Supabase Postgres + RLS, React + TypeScript + Vite. Calculated state append-only
with idempotency; alerts `OPEN -> ACKNOWLEDGED -> RESOLVED` with audited transitions; farm-scoped API; JWT verified in
the backend.

## 12. Left to the builder

- Screen layouts and components, as long as Today is home and leads with actions.
- Table and column names; event names.
- Over-budget display (warning vs block) in the capacity check, as long as nothing reaches equipment.
- Report file formats (CSV first).
- Which weather provider, as long as it supplies daily rain, max temperature and ET0.
- Each module's detailed design, done when that module is next.
