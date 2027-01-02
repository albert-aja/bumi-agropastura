# 🌱 Bumi Agropastura

**Bumi Agropastura is an advisory-only farm and estate operations platform for plantation, horticulture, livestock, aquaculture, post-production, and B2B agricultural businesses in Indonesia.** It captures field observations from offline mobile crews, laboratory logs, weather feeds, and IoT sensors, executes versioned scientific and cost calculations with full provenance, and surfaces bilingual (English and Bahasa Indonesia) operational guidance without ever actuating physical equipment or executing financial payments.

## Table of Contents

| Part | Scope | Key Sections |
|---|---|---|
| [**1. System Overview, Architecture, Formulas & Schema**](#s-1) | Product purpose, invariants, stack, module/scope matrix, biological catalog, verified math, and migrations | [Roles](#s-1-1) · [Invariants](#s-1-2) · [Architecture](#s-1-3) · [Modules & Scopes](#s-1-4) · [Biological Catalog](#s-1-5) · [Formula Reference](#s-1-6) · [Migrations & Seeds](#s-1-7) |
| [**2. Features**](#s-2) | Complete capability reference of `main`, organized across 10 domains (`§2.1`–`§2.72`) | [Foundation](#domain-1) · [Calc & Alerts](#domain-2) · [IoT & GIS](#domain-3) · [Land, Water & Crops](#domain-4) · [Livestock](#domain-5) · [Aquaculture](#domain-6) · [Post-Prod & Cold Chain](#domain-7) · [Ops, Stock & Finance](#domain-8) · [Web Guide](#domain-9) · [Mobile Guide](#domain-10) |
| [**3. Open Risks & Known Gaps**](#s-3) | Current scientific sign-offs, operational readiness items, server/UI gaps, open defects, and unverified hardware | [Agronomic Sign-Offs](#s-3-1) · [Operational Readiness](#s-3-2) · [Server/UI Gaps](#s-3-3) · [Known Open Issues](#s-3-4) · [Live Hardware & Services](#s-3-5) |
| [**4. Todo List & Future Ideas**](#s-4) | Strictly unfinished engineering work, pre-pilot checklists, and unscheduled product ideas (`💡`) | [Pre-Pilot & Sign-Off](#s-4-1) · [Active Engineering Backlog](#s-4-2) · [Future Ideas (`💡`)](#s-4-3) |

> [!IMPORTANT]
> **Open Pre-Pilot Gates:** (1) Thirty-eight global calculation configurations and Tier 2 biological/cold-chain profile templates carry `is_placeholder = true` (`PLACEHOLDER` notes) and require domain-expert review before pilot sign-off; `water_balance@1` remains pinned by default until an agronomist approves `water_balance@2` parameters ([§3.1](#s-3-1)). (2) The restricted PostgreSQL role `bumi_api` (`BUMI_DB_RLS_ROLE`) is opt-in in `application.yml` pending a live browser and physical-phone smoke pass ([§3.2](#s-3-2)).

### Project in Numbers

| Backend & Engine | Web Application | Mobile Application | Data & IoT Catalog |
|---|---|---|---|
| **625** API endpoints across **73** REST controllers (+ **3** exception advice handlers) | **39** registered views across **6** navigation groups (`menuRegistry.ts`) | **40** feature screens & **33** offline-queued mutation types | **270** PostgreSQL + PostGIS tables (+ **23** views) |
| **29** calculation module descriptors (**26** keys; `water_balance` `@1` & `@2`, `fauna.ration` `@1`–`@3`) | **5,890** translation keys with 100% EN/ID parity (`en.ts` / `id.ts`) | **1,948** translation keys with 100% EN/ID parity (`app_en.arb` / `app_id.arb`) | **151** SQL migration files (`001`–`054`, `056`–`128`, `131`–`154`; `055`, `129`, `130` unused) + **16** dev-only seed files |
| **23** `@Scheduled` background workers | Light & dark design-token theme (`theme/colors.ts`), lazy-loaded views | Offline SQLCipher DB, Shift PIN + biometric unlock, offline Field Coach & 10-drill hub | **19** sensor & GPS tracker types; **93** seeded global crop, soil, medium, species, aqua, product, crop-protection & bioconversion profiles |

---

<a id="s-1"></a>

## 1. System Overview, Architecture, Formulas & Database Schema

<a id="s-1-1"></a>

### 1.1 Purpose, Daily Workflow & User Roles

Agricultural estates and integrated livestock or aquaculture operations frequently split operational records across paper notebooks, chat messages, and disconnected spreadsheets. Bumi Agropastura consolidates field observations, sensor streams, stock ledgers, and lot genealogy into one tenant-isolated record so teams can answer four operational questions every day:

1. **What needs attention right now?** Stressed irrigation zones, heat-stressed or overcrowded pens, out-of-band pond water quality, silent sensors, expiring inputs, active withdrawal holds, or overdue work orders.
2. **What advisory action is recommended?** Quantified guidance—such as recommended irrigation depth and line run minutes, hydroponic Stock A/B top-up or dilution volume, daily cohort feed advice, or batch break-even pricing—backed by step-by-step calculation traces.
3. **What actually happened in the field?** Signed, timestamped entries with farm-local dates, operator attribution, offline sync provenance, and verified photo attachments.
4. **Can every figure be audited?** Immutable input references (`run_input_refs`), versioned biological and calculation parameters, and append-only inventory and traceability ledgers.

| Role | Typical Persona | Primary Surface | Core Responsibilities & Permissions |
|---|---|---|---|
| `field_operator` | Field, pen, pond, or warehouse crew | Mobile (offline-first) & Web | Log readings, harvests, animal/cohort events, patrol stops, stock usage, shift handovers, and photos; propose irrigation plans (`pending_approval`); execute assigned work orders. Default locale: Bahasa Indonesia (`id`). |
| `supervisor` | Block, section, or shift head | Web & Mobile | All `field_operator` actions, plus trigger manual calculation runs, approve/cancel irrigation plans, acknowledge/resolve alerts, place/release inventory holds, manage crews/attendance, and create work orders or movement trips. |
| `manager` | Estate or operations manager | Web | All `supervisor` actions, plus configure devices, edit GIS layers, clone/publish organization profiles, schedule calculation config versions, release commercial fertilizer batches, and access finance, margin, and batch costing views. Default locale: English (`en`). |
| `owner` | Organization executive | Web | Unrestricted organization-wide access across all farms, plus owner-only **Team** membership/invite administration and **Modules** feature-switch management. Default locale: English (`en`). |

Roles form a strict 4-tier ladder (`field_operator < supervisor < manager < owner`) alongside two non-hierarchical parallel specialist roles (`vet`, `agronomist`) that never inherit ladder access. Within a farm, access is further intersected with explicit **farm scopes**, optional membership expiry (`expires_at`), and organization-level **module switches** ([§1.4](#s-1-4)).

<a id="s-1-2"></a>

### 1.2 Core Non-Negotiable Invariants

1. **Advisory-only & non-diagnostic:** Zero endpoints, MQTT topics, or background jobs actuate pumps, valves, aerators, feeders, chillers, or relays. Agronomic microclimate indices and animal/aquaculture health logs are strictly operational and non-diagnostic—never a substitute for licensed agronomic or veterinary diagnosis.
2. **Purely operational & money-management records (not a banking app):** Budgets, expenses, B2B invoices, mill settlements, batch costing, and accounting CSV exports are management records only. The platform never connects to payment rails, executes disbursements, holds balances, or underwrites credit.
3. **Zero-vs-missing integrity:** Unmeasured or blank inputs remain `NULL` / `missing` (rendered in the UI as `—`) and are never silently coerced to `0`, `NaN`, or `Infinity`. When a required input is missing, the calculation engine records `incomplete` with an explicit `missing` list rather than fabricating a fallback value.
4. **Append-only ledgers & immutable effective-dated versions:** Telemetry readings, calculation runs/results, alert transitions, stock ledgers, lot movements, shift handovers, and `*_profile_versions` / `calc_config_versions` rows are protected by `forbid_mutation()` triggers. Historical corrections are recorded as superseding runs, reversal/void entries, or new effective-dated versions—never in-place mutations.
5. **Separated irrigation semantics:** Planned irrigation (`irrigation_plans`), actual applied water (`irrigation_events` or metered flow), and root-zone effective water (`I_eff`) are stored and traced separately.
6. **Defense-in-depth multi-tenancy:** Every API request verifies organization membership, farm membership, minimum role, domain scope, and active module switches in Java (`FarmAccessGuard`), backed by PostgreSQL Row-Level Security (RLS) policies and the non-superuser `bumi_api` database role (`082`, `087`).
7. **Farm-timezone calendar integrity:** Daily cutoffs, expiry checks, late-data triggers, and UI date defaults evaluate against each farm's configured IANA timezone (`farms.timezone`), never the server host clock or browser local timezone.
8. **Offline-first user isolation:** Mobile SQLite queues bind every unsent record and attachment to the authenticated `user_id`, refuse cross-user sync leakage on shared devices, and unlock offline via a PBKDF2-hashed 6-digit Shift PIN (with optional OS biometric unlock).
9. **100% bilingual EN/ID & token-only styling:** All user-facing strings live in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb` with automated key-parity tests. All UI colors come exclusively from `frontend/src/theme/colors.ts` and `mobile/lib/core/theme/app_colors.dart` (zero raw hex codes in components).

**Scope boundaries for B2B trade and labor cost:**

1. **In scope — physical chain of custody:** what was loaded, what left the farm, and what the buyer received (loading sheet, delivery note, handover receipt, §2.83).
2. **Out of scope — payment execution:** no bank transfers, virtual accounts, payment gateways, balances or underwriting.
3. **Out of scope — HR and payroll:** no recruitment, employment contracts, leave, BPJS, PPh 21, payslips or net salary. The labor export carries gross cost only.
4. **Out of scope — statutory ledger and tax:** no double-entry general ledger, audited statements, depreciation, or e-Faktur/PPN filing.

<a id="s-1-3"></a>

### 1.3 Architecture, Tech Stack & Repository Layout

```mermaid
flowchart LR
  subgraph Field["Field & Edge"]
    M["Mobile App (Flutter)<br/>Offline SQLCipher + Shift PIN"]
    D["Sensors, Probes & GPS Trackers<br/>or Multi-Domain Simulator"]
    GW["MQTT Broker"]
  end
  W["Web App (React + Vite)<br/>34 Role/Scope/Module-Gated Views"]
  MB["MQTT Bridge (Eclipse Paho)"]
  subgraph Backend["Spring Boot Backend (Java 21)"]
    API["REST API (/api/v1)<br/>JWT + FarmAccessGuard + RateLimitFilter"]
    ING["Telemetry & Position Ingest<br/>Device-Key Auth"]
    SCH["22 Scheduled Workers<br/>Calc Jobs, Aggregation, Sync, Alerts"]
    ENG["Pure Calculation Engine<br/>27 Versioned Modules + Trace v2"]
    OUT["Domain Events Outbox"]
  end
  DB[("PostgreSQL 16 + PostGIS 3.4<br/>RLS + bumi_api Role")]
  OM["Open-Meteo Weather API"]
  NF["NASA FIRMS Hotspot API"]

  M --> API
  W --> API
  D --> ING
  GW --> MB --> ING
  API --> DB
  ING --> DB
  SCH --> DB
  SCH --> ENG
  API --> ENG
  DB --> OUT --> SCH
  OM --> SCH
  NF --> SCH
```

```mermaid
flowchart LR
  IN["Manual Entry, IoT Feature,<br/>or Weather Sync"] --> ST["Stored with Source,<br/>Quality & Farm Date"]
  ST --> CHK{"Period Already<br/>Calculated?"}
  CHK -- "Yes" --> LD["Enqueue late_data<br/>Recalculation Job"]
  CHK -- "No" --> NT["Scheduled / On-Demand<br/>Module Run"]
  LD --> MOD["Pure CalculationModule<br/>(Effective-Dated Config)"]
  NT --> MOD
  MOD --> RES["Immutable Run + Result<br/>+ run_input_refs + Trace v2"]
  RES --> CAS["CascadePlanner<br/>Next-Day & Same-Subject Dependents"]
  RES --> ALT["Alert Open / Escalate /<br/>Auto-Resolve + Playbook"]
  RES --> UI["Web Views, TraceDrawer<br/>& Mobile Advisories"]
  ALT --> UI
```

| Layer | Technologies Used |
|---|---|
| **Backend** | Java 21, Spring Boot 3.3.5, MyBatis-Plus 3.5.7, Spring Security (Supabase JWKS / HS256 JWT validation), springdoc OpenAPI (`BUMI_API_DOCS`), Flyway (optional standalone mode via `BUMI_FLYWAY_ENABLED`), Eclipse Paho MQTT client |
| **Database** | PostgreSQL 16 with PostGIS 3.4 (`supabase/migrations/`), Row-Level Security, `forbid_mutation()` immutability triggers, PostgreSQL advisory locks |
| **Geospatial** | PostGIS + JTS Topology Suite; built-in pure-Java readers/exporters for GeoJSON, KML, Shapefile (`.zip`), and GeoPackage (`.gpkg`) without external GDAL/GeoServer dependencies |
| **Web Frontend** | React 18, TypeScript 5.6, Vite 5, Tailwind CSS 4, MapLibre GL 4.7, Recharts, Lucide icons, Vitest |
| **Mobile App** | Flutter 3.47+ (Dart 3.14), Riverpod, `go_router`, `dio`, `sqflite` / SQLCipher, MapLibre, `local_auth` biometrics |

```text
bumi-agropastura/
├── backend/                  # Spring Boot REST API, pure calculation engine, 22 schedulers, simulator & MQTT bridge
├── frontend/                 # React + TypeScript web app (components/ui/, theme/colors.ts, i18n/{en,id}.ts, lib/menuRegistry.ts)
├── mobile/                   # Flutter Android/iOS app (lib/core/, lib/features/, lib/widgets/ui/, lib/l10n/app_{en,id}.arb)
├── supabase/
│   ├── migrations/           # 141 ordered SQL migrations (001_v1_schema.sql .. 144_ration_stage_factors.sql)
│   └── seed/                 # 16 repeatable LOCAL DEV / DEMO seeds (never apply to production)
├── docs/
│   ├── api/openapi.json      # Generated OpenAPI 3.0 contract verified by OpenApiTest & ContractTest
│   └── manual-field-test-checklist.md
├── scripts/scratch-db.sh     # Spins up an isolated local Docker PostGIS 16-3.4 database with migrations (+ optional seeds)
└── assets/                   # Brand marks and local estate/livestock photography
```

**Key Runtime Configuration (`backend/src/main/resources/application.yml`):**
- **Database & RLS:** `SUPABASE_DB_URL` (requires `?stringtype=unspecified` for JSONB binding), `SUPABASE_DB_USER`, `SUPABASE_DB_PASSWORD`, and `BUMI_DB_RLS_ROLE` (optional restricted role such as `bumi_api` for per-transaction `SET LOCAL ROLE` enforcement; blank by default).
- **Authentication, Bootstrap & CORS:** `SUPABASE_JWKS_URI` or `SUPABASE_JWT_SECRET` (startup fails closed if both are blank); `SUPABASE_URL` and `SUPABASE_ANON_KEY` (powering `/api/v1/auth/*` so neither web nor mobile clients talk directly to Supabase); `BUMI_BOOTSTRAP_KEY` (blank by default, disabling `/api/v1/admin/bootstrap/**` with `503`); `BUMI_ALLOWED_ORIGINS` (default `http://localhost:5173`). SMS sign-in also needs the phone provider and an SMS sender enabled in Supabase Auth.
- **Offline Map Packs:** `BUMI_MAP_PACKS_SOURCE` (blank by default, feature off), `BUMI_MAP_PACKS_DIR`, `BUMI_MAP_PACKS_TOOL`, `BUMI_MAP_PACKS_MAX_BYTES` ([§2.55](#s-2-55)).
- **Attachments, Rate Limits & Quotas:** `BUMI_ATTACHMENTS_BACKEND` (`local` default, `supabase`, or `s3`), `BUMI_ATTACHMENTS_DIR` (`data/attachments`), `BUMI_ATTACHMENTS_SUPABASE_URL` / `BUMI_ATTACHMENTS_SUPABASE_SERVICE_KEY` / `BUMI_ATTACHMENTS_SUPABASE_BUCKET` (`bumi-attachments`), `BUMI_ATTACHMENTS_DAILY_MAX_COUNT` (`300`), `BUMI_ATTACHMENTS_DAILY_MAX_BYTES` (`1 GiB`), `BUMI_LIMIT_USER_PER_MINUTE` (`600`), `BUMI_LIMIT_DEVICE_PER_MINUTE` (`120`).
- **Health, Retention, External Feeds & Docs:** Spring Boot Actuator exposes `/actuator/health` (with liveness/readiness probes and `show-details: when-authorized`); `BUMI_TELEMETRY_RETENTION_DAYS` (`180` default; `<= 0` disables nightly batched purging of aged raw `telemetry_readings` and `device_positions`); `BUMI_TECHNICAL_ROWS_RETENTION_DAYS` (`180` default; `<= 0` keeps finished technical rows); `BUMI_TELEMETRY_RETENTION_MAX_BATCHES` (`20` batches per table and night); `BUMI_FIRMS_MAP_KEY` (enables NASA FIRMS hotspot polling when set), `BUMI_FCM_PROJECT` / `BUMI_FCM_CREDENTIALS` (enables Firebase Cloud Messaging push dispatch), and `BUMI_API_DOCS` (`false` by default; setting `true` exposes `/v3/api-docs` and `/swagger-ui.html`, used to regenerate `docs/api/openapi.json`).

<a id="s-1-4"></a>

### 1.4 Module Switches & Farm Scope Matrix

Access to domain capabilities requires **both** an enabled organization module switch (`org_module_configs`, managed by owners on the **Modules** view) **and** a matching farm membership scope (`farm_memberships.scopes`, constrained by `ck_fm_scopes`, managed on **Team** and **Setup**). The token `all` grants all farm scopes; adding new domain scopes never silently widens an explicit scope array.

| Organization Module Key | Default | Status on `main` | Backend Controllers / Services Gated | Web Views Gated |
|---|---|---|---|---|
| `crop_plantation` | Enabled (`true`) | **Active gate** | `CoreOpsController`, `FieldOpsController`, `PlantationController`, `PalmHarvestController`, `HarvestController`, `DeliveryController`, `SoilNutrientController` | `Crops`, `Palm`, `Harvest` |
| `horticulture_hydroponics` | Enabled (`true`) | **Active gate** | `HorticultureController`, `HydroSolutionService`, horticulture hooks in `TransferService`, `FinanceService`, `ForecastService` | Horticulture & hydroponics sub-panels (under `Crops`) |
| `livestock` | Enabled (`true`) | **Active gate** | `LivestockController`, `ForageController`, `FeedNutrientController`, `FeedMillController`, `FeedingController`, `VaccinationController`, `TripController`, `HealthController`, `ManureController`, `ColdChainController` (`meat.carcass@1`) | `Livestock` |
| `aquaculture` | **Opt-in (`false`)** | **Active gate** | `AquacultureController`, `AquaFeedingService`, `AquaGrowthService`, `AquaWaterQualityService`, `CohortPerformanceService`, `ProbeReadings`, `WaterLimitAlerts` | `Aquaculture` |
| `field_ops` | Enabled (`true`) | **Active gate** | `FieldOpsController` (work orders/reports), `CrewController`, `EquipmentController`, `FireController` | `Fire`, `Work`, `Reports` |
| `inventory` | Enabled (`true`) | **Active gate** | `InventoryController`, `FertilizerController`, `TransferController`, feeding/stock links | `Fertilizer`, `Inventory` |
| `post_production` | **Opt-in (`false`)** | **Active gate** | `PostProductionController` (bulk storage, grading, processing runs, CoA, recall, handoffs) | `PostProd` |
| `commerce_b2b` | **Opt-in (`false`)** | **Active gate** | `CommerceController` (counterparties, contracts, quotes, orders, weighbridge, invoices, CSV exports), `DispatchDocumentController` (loading sheets, delivery notes, handover receipts), `PartnershipController` (kemitraan: *inti–plasma* & *titip ternak / gaduhan* agreements, input advances, returns, management settlements), commercial fertilizer sales | `Commerce` |
| `ag_business` | Enabled (`true`) | **Active gate** | `FinanceController` (budgets, expenses, margin, `costing.batch@1`), `CompanyAnalyticsController`, `RoleDashboardService` | `Finance`, `Company` |
| `water_iot` | Enabled (`true`) | **Active gate** | `DeviceController`, `SensorController`, `PositionController`, `PlaceController` (`tanks`, `cold-rooms`, `pumps`) | `Sensors`, `Devices`, device-health polling & quick search |
| `health_biosecurity` | Enabled (`true`) | **Active gate** | `HealthController` (`scouting`, `vet-visits`, `audit-pack`), `GateLogController` (`gate-logs`, [§2.72](#s-2-72)), `CoreOpsController` quarantine endpoints (`GET`/`POST .../quarantine`, `POST .../quarantine/release`) | Pest scouting tab (`Crops`), vet visits tab (`Livestock`), `GateLog`, phone **Gate check-in** |

**Farm Scope Tokens (`13` values in `ck_fm_scopes`):** `all`, `water`, `sensors`, `map`, `crop`, `livestock`, `aquaculture`, `field_ops`, `inventory`, `equipment`, `post_production`, `commerce`, `bioconversion`.

<a id="s-1-5"></a>

### 1.5 Biological, Soil & Product Catalog

Global templates (`organization_id IS NULL`) provide starter parameters and can be cloned into private, organization-scoped effective-dated versions (`organization_id = <org>`) on the **Profiles** page without affecting other tenants.

| Catalog Table | Count | Tier 1 Global Profiles | Tier 2 Indonesian Profiles (`086`, `092`, `105`) | Guardrails & Notes |
|---|---:|---|---|---|
| `crop_profiles` | **30** | `OIL_PALM`, `CORN`, `NAPIER_GRASS` | `PADI`, `RUBBER`, `COCOA`, `COFFEE`, `COCONUT`, `CASSAVA`, `CHILI`, `SHALLOT`, `BANANA` (`086`); `CITRUS`, `DURIAN`, `AVOCADO`, `PINEAPPLE`, `MANGO`, `GINGER`, `TURMERIC`, `BLACK_PEPPER`, `GRAPES`, `STRAWBERRY`, `LETTUCE`, `PAK_CHOI`, `KALE`, `SPINACH_BAYAM`, `KANGKUNG` (`105`) | `OIL_PALM` includes `age_band_rules` (`084`); `CORN`, `NAPIER_GRASS`, and `OIL_PALM` carry `crop_agronomy_param_versions` (`090`). Hydroponic leafy greens work with soilless `hort_cycles`. Field-grown Wheat is excluded (post-production input only). |
| `soil_profiles` | **8** | `clay`, `loam`, `sandy` | `peat` (Gambut), `ultisol` (PMK), `latosol`, `andosol`, `alluvial` | Nullable on soilless/hydroponic zones (`zones.soil_profile_version_id IS NULL`). |
| `growing_medium_profiles` | **4** | `nft_leafy`, `dwc_raft`, `coco_drip`, `rockwool_slab` | — | Used by `hort_cycles` and `flora.hydro_solution@1` (`063`, `091`). |
| `species_profiles` | **14** | `CATTLE`, `GOAT`, `CATTLE_BEEF`, `CATTLE_DAIRY`, `POULTRY_BROILER`, `POULTRY_LAYER` | `BUFFALO`, `SHEEP`, `POULTRY_KAMPUNG`, `DUCK`, `QUAIL`, `PIG` (`086`); `BEE_TRIGONA` (Lebah Kelulut), `BEE_HONEY` (Lebah Madu) (`105`) | Includes breeding calendar traits (`084`) and dated herd assignments (`075`). Bees use `tracking_mode = 'colony'`, `tracking_unit = 'colony'`, `uses_feed = false`, `feed_mode = 'none'`, `harvest_mode = 'recurring'`, `output_types = ['honey', 'beeswax']`, and `NULL` gestation/estrus traits (`105`). **Luwak** and **Crocodile** are permanently excluded. **`PIG` is strictly opt-in multi-tenant only** and must never be enabled on Halal estates or linked into shared downstream food supply chains. |
| `aqua_profiles` | **16** | `CATFISH` (Lele), `BANDENG`, `KERAPU`, `KAKAP`, `VANNAMEI`, `LOBSTER`, `GREEN_MUSSEL`, `COTTONII`, `GRACILARIA` | `TILAPIA` (Nila), `GURAME`, `PATIN`, `CARP` (`086`); `EEL_SIDAT` (Sidat), `EEL_BELUT` (Belut), `OYSTER` (Tiram) (`105`) | Database constraint `ck_aqua_profiles_feed` enforces `uses_feed = false` for `bivalve` (`GREEN_MUSSEL`, `OYSTER`) and `macroalgae` (`COTTONII`, `GRACILARIA`). Global water-quality and density limits default to `NULL` until expert-confirmed. |
| `product_profiles` | **5** | — | `BEEF_CARCASS`, `GOAT_SHEEP_CARCASS`, `POULTRY_CARCASS`, `CHILLED_MILK`, `FRESH_PRODUCE` | Effective-dated `PLACEHOLDER` dressing, shrink, and temperature-band templates for `meat.carcass@1` and `cold.*@1` (`092`, `093`). |

<a id="s-1-6"></a>

### 1.6 Scientific & Operational Formula Reference

Every calculation engine module registered in `ModuleRegistry` (`27` descriptors) is a pure deterministic Java component with zero direct clock, network, or database calls. Below are the exact equations implemented on `main`.

> [!WARNING]
> **Placeholder Parameter Notice:** Unless an organization publishes expert-verified overrides, `37` seeded configurations in `calc_config_versions` and Tier 2 profile versions carry `is_placeholder = true` ([§3.1](#s-3-1)).

#### 1.6.1 Soil Water Balance (`water_balance@1` & `water_balance@2`)

**Active Default — `water_balance@1` (subject: `zone`, pinned by `053`):**

$$
R_{\text{runoff}} = R \times f_{\text{runoff}}, \qquad R_{\text{eff}} = R - R_{\text{runoff}}, \qquad ET_c = ET_0 \times K_c
$$

$$
W_{\text{avail}} = S_{\text{open}} + R_{\text{eff}} + I_{\text{eff}} - ET_c, \qquad E = \max(0,\ W_{\text{avail}} - FC), \qquad D = \min(E,\ D_{\text{max}}), \qquad W_{\text{surplus}} = E - D
$$

$$
S_{\text{close}} = \max(0,\ W_{\text{avail}} - D - W_{\text{surplus}}) \in [0,\ FC], \qquad T = FC - RAF \times (FC - WP)
$$

$$
\text{SENSOR\_DRIFT when } |\theta_{\text{measured}} - S_{\text{close}}| > \text{sensor\_drift\_mm}
$$

- **Variables & units:** $R$ daily rainfall ($\text{mm}$), $f_{\text{runoff}}$ surface runoff fraction ($-$), $ET_0$ reference evapotranspiration ($\text{mm}$), $K_c$ single crop coefficient ($-$), $S_{\text{open}}, S_{\text{close}}$ opening/closing root-zone water storage ($\text{mm}$), $I_{\text{eff}}$ effective irrigation ($\text{mm}$), $FC$ field capacity ($\text{mm}$), $WP$ wilting point ($\text{mm}$), $D_{\text{max}}$ daily drainage cap ($\text{mm}$), $RAF$ readily available fraction ($-$), $T$ stress threshold ($\text{mm}$), $\theta_{\text{measured}}$ soil probe moisture ($\text{mm}$), $\text{sensor\_drift\_mm}$ drift tolerance (default $20\text{ mm}$).

**Staged FAO-56 Dual-$K_c$ Model — `water_balance@2` (subject: `zone`, inactive until cutover date is unpinned):**

Hargreaves $ET_0$ fallback (used only when measured $ET_0$ is absent) and microclimate heat/exposure multiplier $HM$ (heat term omitted when Hargreaves fallback is used):

$$
ET_0 = \max\!\left(0,\ 0.0023\,R_a \left(\frac{T_{\text{max}}+T_{\text{min}}}{2} + 17.8\right)\sqrt{T_{\text{max}}-T_{\text{min}}}\right)
$$

$$
HM = \max\!\left(0,\ 1 + \alpha_{\text{heat}}\max(0,\ T_{\text{max}}-T_{\text{thresh}}) + \alpha_{\text{exp}}(\text{ExposureIndex}-1)\right)
$$

Surface evaporation reduction $K_r$, soil evaporation coefficient $K_e$, root-zone stress coefficient $K_s$ ($RAW = p \cdot TAW$), separated actual transpiration $T_{\text{act}}$, surface depletion close $D_e$, and recommended line run duration:

$$
K_r = \begin{cases} 1 & D_{e,\text{open}} \le REW \\ \dfrac{TEW - D_{e,\text{open}}}{TEW - REW} & \text{otherwise} \end{cases}, \qquad K_e = \max\!\left(0,\ \min\!\big(K_r(K_{c,\text{max}}-K_{cb}),\ f_{ew}K_{c,\text{max}}\big)\right)
$$

$$
K_s = \begin{cases} 1 & D_r \le RAW \\ \operatorname{clamp}_{[0,1]}\!\left(\dfrac{TAW - D_r}{(1-p)\,TAW}\right) & \text{otherwise} \end{cases}, \qquad T_{\text{act}} = ET_0\,K_s\,K_{cb}\,HM, \qquad ET_c = ET_0 \cdot \min(K_s\,K_{cb}\,HM + K_e,\ K_{c,\text{max}})
$$

$$
D_e = \min\!\left(TEW,\ \max\!\left(0,\ D_{e,\text{open}} - R_{\text{eff}} - \frac{I_{\text{applied}}}{f_w}\right) + \frac{E}{f_{ew}}\right), \qquad t_{\text{rec,min}} = \frac{I_{\text{rec}} \cdot A_{\text{zone}}}{Q_{\text{line}} \cdot \eta}
$$

- **Variables & units:** $R_a$ extraterrestrial radiation ($\text{mm}\,\text{d}^{-1}$ equiv.), $T_{\text{max}}, T_{\text{min}}$ air temperatures (°C), $K_{cb}$ basal crop coefficient ($-$), $REW, TEW$ readily/total evaporable water ($\text{mm}$), $TAW, RAW$ total/readily available root-zone water ($\text{mm}$), $D_r$ root-zone depletion ($\text{mm}$), $f_w, f_{ew}$ wetted/exposed-and-wetted soil fractions ($-$), $A_{\text{zone}}$ area ($\text{m}^2$), $Q_{\text{line}}$ nominal flow ($\text{L}\,\text{min}^{-1}$), $\eta$ application efficiency ($-$). *Carries placeholder crop/soil water parameters (`021`, `053`).*

#### 1.6.2 Salinity & Irrigation Hydraulics (`flora.salinity@1`, `hydraulics.line@1`, `hydraulics.capacity@1`)

$$
LR = \frac{EC_w}{5\,EC_{e,\text{thresh}} - EC_w}, \qquad EC_{\text{excess}} = EC_e - EC_{e,\text{thresh}}
$$

$$
V_{\text{exp}} = Q_{\text{line}} \cdot t_{\text{run}}, \qquad V_{\text{act}} = \overline{Q}_{\text{metered}} \cdot t_{\text{metered}}, \qquad Q_{\text{ratio}} = \frac{V_{\text{act}}}{V_{\text{exp}}}, \qquad P_{\text{ratio}} = \frac{P_{\text{actual}}}{P_{\text{nominal}}}
$$

$$
\text{flow\_ratio} = \frac{\sum Q_{\text{lines}}}{\sum Q_{\text{max}}}, \qquad \text{power\_ratio} = \frac{\sum P_{\text{pumps}}}{P_{\text{max}}}
$$

- **Variables & units:** $EC_w, EC_e, EC_{e,\text{thresh}}$ irrigation-water, saturated-paste soil, and crop-threshold electrical conductivity ($\text{dS}\,\text{m}^{-1}$; leaching impossible when $5\,EC_{e,\text{thresh}} - EC_w \le 0$ or $LR \ge 1$); $V_{\text{exp}}, V_{\text{act}}$ expected/actual line volume ($\text{L}$); $P_{\text{actual}}, P_{\text{nominal}}$ line pressure ($\text{bar}$); $\sum P_{\text{pumps}}, P_{\text{max}}$ simultaneous pump demand and supply ceiling ($\text{kW}$). *`flora.salinity@1` and `hydraulics.line@1` defaults are `PLACEHOLDER`.*

#### 1.6.3 Telemetry Analytics, Terrain & Farm Benchmark (`telemetry.health@1`, `telemetry.dewpoint@1`, `telemetry.residual@1`)

$$
\text{Runway}_{\text{days}} = \frac{V_{\text{latest}} - V_{\text{min}}}{|m_{\text{discharge}}|}, \qquad \gamma = \ln\!\left(\frac{RH}{100}\right) + \frac{bT}{c + T}, \qquad T_d = \frac{c\gamma}{b - \gamma}
$$

$$
r_d = \overline{\theta}_d - S_{\text{close},d}, \qquad TWI = \ln\!\left(\frac{a}{\tan(\max(\beta,\ 0.005))}\right), \qquad \text{alertsPer100Ha} = \frac{N_{\text{alerts}}}{A_{\text{mapped,ha}}} \times 100
$$

- **Variables & units:** $V_{\text{latest}}, V_{\text{min}}$ battery voltage ($\text{V}$, linear regression slope $m_{\text{discharge}} < 0$ over $n \ge 24$ samples); Magnus constants $b = 17.62$, $c = 243.12$ °C (condensation warning when $T_{\text{min}} - T_d \le 1.0$ °C); $r_d$ daily soil moisture residual ($\text{mm}$, persistent bias flagged when $|\overline{r}| > 15\text{ mm}$ and $|\overline{r}| > 3 s / \sqrt{n}$); $a$ upslope contributing area per unit contour ($\text{m}$), $\beta$ slope angle ($\text{rad}$); $A_{\text{mapped,ha}} = \sum A_{\text{zone}} / 10000$ ($\text{ha}$). *`telemetry.*@1` thresholds are `PLACEHOLDER`.*

#### 1.6.4 Crop Agronomy, Circular NPK & Hydroponic Solution (`flora.npk@1`, `flora.gdd@1`, `flora.vpd@1`, `flora.disease@1`, `flora.yield@1`, `flora.hydro_solution@1`)

**Circular Soil & Block Nutrient Balance (`flora.npk@1`, subject: `zone`, & block ledger):**

$$
P = 0.4364 \times \text{P}_2\text{O}_5, \qquad K = 0.8301 \times \text{K}_2\text{O}
$$

$$
N_{\text{leached}} = N_{\text{mineral,avail}} \cdot \min\!\left(1,\ \max\!\left(0,\ \frac{k_{\text{leach}} \cdot D}{W_{\text{close}} + D}\right)\right)
$$

$$
U_x = \min(A_x,\ \text{Demand}_x), \qquad \text{Shortfall}_x = \max(0,\ \text{Demand}_x - A_x), \qquad C_x = A_x - U_x
$$

$$
B_{\text{block,close}} = B_{\text{baseline}} + F_{\text{homemade,net}} + F_{\text{purchased}} - R_{\text{crop}}
$$

- **Variables & units:** All nutrient pools in $\text{kg}\,\text{ha}^{-1}$ elemental $\text{N}, \text{P}, \text{K}$; $k_{\text{leach}}$ leaching sensitivity ($-$), $D$ daily drainage ($\text{mm}$), $W_{\text{close}}$ closing soil water ($\text{mm}$), $A_x, U_x, C_x$ available, uptake, and closing pool for nutrient $x \in \{N, P, K\}$. *`flora.npk@1` rates are `PLACEHOLDER`.*

**Thermal Time (`flora.gdd@1`, subject: `batch`), Vapor Pressure Deficit (`flora.vpd@1`, subject: `zone`), Non-Diagnostic Microclimate Risk (`flora.disease@1`, subject: `zone`) & FAO-33 Yield (`flora.yield@1`, subject: `batch`):**

$$
GDD_{\text{day}} = \max\!\left(0,\ \frac{\min(T_{\text{max}},\ T_{\text{upper}}) + T_{\text{min}}}{2} - T_{\text{base}}\right), \qquad GDD_{\text{cum},d} = GDD_{\text{cum},d-1} + GDD_{\text{day}}
$$

$$
e^{\circ}(T) = 0.6108\,\exp\!\left(\frac{17.27\,T}{T + 237.3}\right), \qquad e_s = \frac{e^{\circ}(T_{\text{max}}) + e^{\circ}(T_{\text{min}})}{2}, \qquad VPD = \max(0,\ e_s - e_a)
$$

$$
I_{\text{risk}} = \sum_{h \in W_{\text{wet}}} w(T_h), \qquad \frac{Y_a}{Y_m} = \left[\prod_{s} \left(1 - K_{y,s}\left(1 - \frac{\sum_{d \in s} T_{\text{act},d}}{\sum_{d \in s} T_{\text{pot},d}}\right)\right)\right] (1 - p_{\text{heat}})
$$

- **Variables & units:** $GDD$ in °C·d; $e_s, e_a, VPD$ in $\text{kPa}$ (uses $RH_{\text{min}}/RH_{\text{max}}$ when measured, or flags `VPD_RH_MEAN_FALLBACK` with `estimated` quality); $I_{\text{risk}}$ dimensionless wet-hour triangular temperature index (`nonDiagnostic = true`); $Y_a, Y_m$ forecast and potential yield ($\text{kg}\,\text{ha}^{-1}$), $K_{y,s}$ stage yield-response factor ($-$), $T_{\text{act}} / T_{\text{pot}}$ separated transpiration from `water_balance@2` (`flora.yield@1` returns `incomplete` under `water_balance@1`), $p_{\text{heat}}$ rolling heat-stress penalty ($-$). *All four `090` configs are `PLACEHOLDER`.*

**Hydroponic Nutrient Solution (`flora.hydro_solution@1`, subject: `hort_cycle`):**

$$
EC_{25} = \frac{EC_{\text{raw}}}{1 + \alpha_T (T_{\text{sol}} - 25)}, \qquad V_{\text{Stock A}} = V_{\text{Stock B}} = (EC_{\text{target}} - EC_{25}) \cdot V_L \cdot k_{AB}
$$

$$
V_{\text{replace}} = V_L \cdot \frac{EC_{25} - EC_{\text{target}}}{EC_{25} - EC_{\text{source}}} \quad (\text{constant-volume drain-and-replace when } EC_{25} > EC_{\text{max}} \text{ and } EC_{\text{source}} < EC_{\text{target}})
$$

- **Variables & units:** $EC_{25}, EC_{\text{target}}, EC_{\text{source}}$ electrical conductivity ($\text{mS}\,\text{cm}^{-1}$; temperature compensation skipped when `ec_already_compensated = true`); $V_L$ reservoir capacity ($\text{L}$); $k_{AB}$ concentrate dosing factor ($\text{mL}\,\text{L}^{-1}$ per $\text{mS}\,\text{cm}^{-1}$); $V_{\text{Stock A}}, V_{\text{Stock B}}$ equal-part concentrate additions ($\text{mL}$, never mixed neat); $V_{\text{replace}}$ volume drained and refilled with source water ($\text{L}$). pH advisories emit direction only without guessing acid/base volume. *`PLACEHOLDER` pending hydroponic review.*

#### 1.6.5 Oil Palm Harvest Reconciliation & Mill Delivery (`harvest.trip@1`, `harvest.block@1`)

$$
W_{\text{exp}} = \sum_{b} \left(N_{\text{bunches},b} \times \overline{w}_{\text{bunch},b}\right), \qquad \text{gap\_pct} = \frac{W_{\text{net}} - W_{\text{exp}}}{W_{\text{exp}}} \times 100
$$

$$
W_{\text{payable}} = W_{\text{net}} - W_{\text{deduction}}, \qquad \text{Amount} = W_{\text{payable}} \times P_{\text{kg}}
$$

- **Variables & units:** $N_{\text{bunches},b}$ loaded bunches from block $b$, $\overline{w}_{\text{bunch},b}$ sampled average bunch weight ($\text{kg}$), $W_{\text{net}}$ weighbridge net FFB mass ($\text{kg}$), $W_{\text{deduction}}$ grading deduction mass ($\text{kg}$), $P_{\text{kg}}$ dated mill ticket price per $\text{kg}$. `harvest.block@1` allocates loads and write-offs FIFO against daily harvested bunches to flag overloaded surplus and uncollected bunches older than `uncollected_days`. *`harvest.*@1` thresholds are `PLACEHOLDER`.*

#### 1.6.6 Livestock Heat Stress, Stocking, Ration & Biogas (`fauna.thi@1`, `fauna.stocking@1`, `fauna.ration@1` / `@2` / `@3`)

$$
THI = (1.8\,T + 32) - (0.55 - 0.0055\,RH)(1.8\,T - 26), \qquad U_{\text{pen}} = \sum_{g} \frac{L_g}{A_{\text{pen}} \cdot \rho_{\text{max},g}}
$$

$$
F_{\text{expected}} = N_{\text{heads}} \cdot \left(\sum_{i} r_i\right) \cdot f_{\text{heat}} \cdot f_{\text{stage}}, \qquad \text{Runway}_{\text{days}} = \frac{\max(0,\ S_{\text{avail,kg}})}{D_{\text{farm,kg}}}, \qquad FCR = \frac{\sum F_{\text{actual,kg}}}{(W_{\text{last}} - W_{\text{first}}) \times \overline{N}_{\text{heads}}}
$$

$$
f_{\text{stage}} = \frac{n_{\text{late}} \cdot f_{\text{late}} + n_{\text{lact}} \cdot f_{\text{lact}} + (N_{\text{heads}} - n_{\text{late}} - n_{\text{lact}})}{N_{\text{heads}}}
$$

$$
\text{DMI} = \sum_{i} q_i \cdot \frac{DM_i}{100}, \qquad CP = \sum_{i} q_i \cdot \frac{DM_i}{100} \cdot \frac{CP_i}{100}, \qquad \text{Deficit}_{\text{\%}} = \frac{\text{Target} - \text{Actual}}{\text{Target}} \times 100
$$

$$
Y_{\text{biogas}} = \frac{V_{\text{gas,m}^3}}{M_{\text{fed,kg}}}, \qquad s_{\text{draw,\%}} = \frac{Q_{\text{draw}}}{Q_{\text{lot}}} \times 100
$$

$$
\text{IDR}_{\text{day}} = V_{\text{gas}} \cdot p_{\text{m}^3} + E_{\text{kWh}} \cdot p_{\text{kWh}}, \qquad \text{kWh}_{\text{day}} = V_{\text{gas}} \cdot e_{\text{m}^3} + E_{\text{kWh}}, \qquad \text{Drop}_{\text{\%}} = \frac{\overline{V}_{\text{before}} - \overline{V}_{\text{recent}}}{\overline{V}_{\text{before}}} \times 100
$$

- **Biogas value:** $p_{\text{m}^3}$, $e_{\text{m}^3}$ and $p_{\text{kWh}}$ come from the rate in force on the day. Flared gas counts as $0$. For an entry with electricity and use `generator` or none, $V_{\text{gas}}$ is taken as $0$ so the same gas is not counted twice. $\overline{V}$ averages only the days that have a reading (recent 3 days, at least 2; the 14 before, at least 7; alert at a $30\%$ drop, all `PLACEHOLDER`).

- **Variables & units:** $T$ pen temperature (°C), $RH$ relative humidity ($\%$); $L_g$ group load (heads or live biomass $\text{kg}$), $A_{\text{pen}}$ pen area ($\text{m}^2$), $\rho_{\text{max},g}$ species/profile density ceiling; $r_i$ ration item rate ($\text{kg}\,\text{head}^{-1}\,\text{d}^{-1}$), $f_{\text{heat}}$ heat-stress intake factor ($-$), $f_{\text{stage}}$ herd pregnancy and lactation feed factor ($-$), which is $1$ unless `fauna.ration@3` has a factor set; $n_{\text{late}}$ and $n_{\text{lact}}$ are late-pregnant and lactating dams, and $f_{\text{late}}$, $f_{\text{lact}}$ their factors ($1.0$–$2.0$, empty counts as $1$), $S_{\text{avail,kg}}$ FEFO warehouse feed stock ($\text{kg}$), $D_{\text{farm,kg}}$ daily farm demand ($\text{kg}\,\text{d}^{-1}$). Weight-gain $FCR$ runs only for terminal/meat herds (`harvest_mode = terminal`). *`fauna.*@1` thresholds are `PLACEHOLDER`.*

#### 1.6.7 Aquaculture Growth & Emerson Ammonia (`aqua.growth@1`, `aqua.water_quality@1`)

$$
\hat{w}_t = w_{\text{sample}} \cdot \left(1 + \frac{g_{\text{day}}}{100}\right)^{\Delta d}, \qquad \hat{B}_{\text{kg}} = \frac{\hat{w}_t \cdot N_{\text{alive}}}{1000}, \qquad F_{\text{advice,kg}} = \hat{B}_{\text{kg}} \cdot \frac{r_{\text{bw}}}{100}, \qquad \text{StockDays} = \frac{S_{\text{feed,kg}}}{F_{\text{advice,kg}}}
$$

$$
pK_a = 0.09018 + \frac{2729.92}{T_c + 273.15}, \qquad f = \frac{1}{10^{(pK_a - \text{pH})} + 1}, \qquad \text{NH}_3\text{-N} = \text{TAN} \times f
$$

- **Variables & units:** $w_{\text{sample}}, \hat{w}_t$ sampled and projected mean weight ($\text{g}$), $\Delta d$ days since sample ($\le \text{max\_sample\_age\_days}$), $g_{\text{day}}$ weight-band daily growth ($\%$), $r_{\text{bw}}$ daily feed rate ($\%\text{ BW}\,\text{d}^{-1}$; suppressed to $0$ when `waterUnsafe = true`); Emerson (1975) ionization evaluated strictly on **nitrogen basis** ($\text{TAN}$ in $\text{mg}\,\text{L}^{-1}\text{ TAN}$, simultaneous $T_c$ in °C and $\text{pH}$ from the same reading, yielding $\text{NH}_3\text{-N}$ in $\text{mg}\,\text{L}^{-1}\text{ NH}_3\text{-N}$). *Both `080` and `089` configs are `PLACEHOLDER`.*

#### 1.6.8 Carcass Yield & Cold Storage Physics (`meat.carcass@1`, `cold.heat_load@1`, `cold.storage@1`, `cold.unit_cost@1`)

**Carcass Dressing & Mass Balance (`meat.carcass@1`, subject: `lot`):**

$$
LW_{\text{shrunk}} = LW \cdot (1 - s_{\text{transport}}), \qquad HCW = LW_{\text{shrunk}} \cdot d_{\text{dress}}, \qquad CCW = HCW \cdot (1 - s_{\text{cooler}})
$$

$$
\text{MASS\_BALANCE\_MISMATCH when } \big|CCW - (M_{\text{saleable}} + M_{\text{bone}} + M_{\text{trim}})\big| > \varepsilon_{\text{mass}}
$$

**Cold Room Heat Load (`cold.heat_load@1`), Mean Kinetic Temperature & Shrink (`cold.storage@1`), and Mass-Day Costing (`cold.unit_cost@1`, subject: `cold_room`):**

$$
Q_{\text{trans}} = \sum_{i} U_i A_i \max(0,\ T_{\text{out}} - T_{\text{room}}), \qquad Q_{\text{inf}} = \frac{ACH \cdot V_{\text{room}} \cdot \rho_{\text{air}} \cdot \max(0,\ h_{\text{out}} - h_{\text{room}}) \cdot 1000}{86400}
$$

$$
P_{\text{req,W}} = \frac{Q_{\text{daily,kWh}} \times 1000}{t_{\text{comp,h}}}, \qquad MKT = \frac{\Delta H / R}{-\ln\!\left(\dfrac{1}{n}\sum_{k=1}^{n} \exp\!\left(-\dfrac{\Delta H / R}{T_{K,k}}\right)\right)} - 273.15
$$

$$
S_{\text{lot},d} = M_{\text{open},d} \cdot s_{\text{daily}} \quad (d > d_{\text{entry}}), \qquad C_{\text{day}} = E_{\text{kWh}} \cdot p_{\text{kWh}} + C_{\text{maint}} + C_{\text{labor}}, \qquad c_{\text{kg}\cdot\text{day}} = \frac{C_{\text{day}}}{\sum_{\ell} M_{\text{open},\ell}}
$$

- **Variables & units:** Masses in $\text{kg}$ ($\varepsilon_{\text{mass}} = 0.5\text{ kg}$ default); $U_i$ surface transmittance ($\text{W}\,\text{m}^{-2}\,\text{K}^{-1}$), $A_i$ area ($\text{m}^2$), $ACH$ air changes per hour ($\text{h}^{-1}$), $h$ moist-air enthalpy ($\text{kJ}\,\text{kg}^{-1}$ converted $\times 1000$ to $\text{J}\,\text{kg}^{-1}$), $t_{\text{comp,h}}$ daily compressor run hours ($1\text{–}24\text{ h}$); kinetic activation energy $\Delta H = 83.144\text{ kJ}\,\text{mol}^{-1}$, gas constant $R = 8.314462\times 10^{-3}\text{ kJ}\,\text{mol}^{-1}\,\text{K}^{-1}$, $T_{K,k}$ hourly Kelvin readings (temperature excursions inside scheduled defrost windows emit `DEFROST_CYCLE_NORMAL` instead of `TEMP_OUT_OF_BAND`); $S_{\text{lot},d}$ compounding storage shrink posted idempotently strictly after entry date (`ux_cold_shrink_per_day`). *All `092`–`093` configs and product profiles are `PLACEHOLDER`.*

#### 1.6.9 Circular Compost Curing & Batch Costing (`circular.compost@1`, `costing.batch@1`)

**Compost Mass & Nutrient Balance (`circular.compost@1`, subject: `fertilizer_batch`):**

$$
N_{\text{in}} = \sum_{i} M_i \frac{n_i}{100}, \qquad N_{\text{cured}} = N_{\text{in}} (1 - f_{\text{vol,cure}}), \qquad P_{\text{cured}} = P_{\text{in}}, \qquad K_{\text{cured}} = K_{\text{in}}
$$

$$
N_{\text{field,avail}} = N_{\text{cured}} (1 - f_{\text{vol,field}})
$$

**Batch Cost Rollup, Break-Even & Primary Margin (`costing.batch@1`, subject: `batch`):**

$$
C_{\text{total}} = C_{\text{stock}} + C_{\text{labor}} + C_{\text{equip}} + C_{\text{transfers}} + C_{\text{cold}} + C_{\text{direct}} + C_{\text{overhead}}
$$

$$
c_{\text{unit}} = \frac{C_{\text{total}}}{M_{\text{primary,kg}}}, \qquad P_{\text{breakeven}} = c_{\text{unit}} \left(1 + \frac{m_{\text{target,\%}}}{100}\right), \qquad \text{Margin}_{\text{primary}} = R_{\text{primary}} - C_{\text{total}}
$$

- **Variables & units:** $M_i$ feedstock mass ($\text{kg}$), $f_{\text{vol,cure}}$ curing nitrogen volatilization fraction ($-$), $f_{\text{vol,field}}$ field spreading volatilization fraction ($-$; P and K conserved on elemental basis); costs and revenues in organization currency (`IDR` default), $M_{\text{primary,kg}}$ harvested primary output ($\text{kg}$; by-product revenue is reported on a separate line and never netted into $c_{\text{unit}}$). *Both `094` and `095` configs are `PLACEHOLDER`.*
- **What is counted:** $M_{\text{primary,kg}}$ is, for a crop batch, the weight of its non-voided harvest lots; for a pond, the current cutting and full harvest events; for a herd, output recorded in $\text{kg}$ only. It stays empty when any harvest of a batch or pond has no weight. $C_{\text{equip}}$ is $0$: equipment logs carry no link to a zone, herd or pond. An equal overhead split counts the batches and cohorts that existed in the period, plus all herds.

#### 1.6.10 Harvest & Milestone Date Estimates (`MilestoneEstimatorMath`)

**Crop Harvest From Remaining Growing Degree Days (`crop_harvest`):**

$$
\text{GDD}_{\text{rem}} = \text{harvest\_window\_gdd} - \text{GDD}_{\text{cum}}, \qquad \bar{g}_{14} = \frac{1}{n} \sum_{i=1}^{n} g_i, \qquad d_{\text{est}} = d_{\text{latest}} + \left\lceil \frac{\text{GDD}_{\text{rem}}}{\bar{g}_{14}} \right\rceil
$$

- Requires $n \ge 3$ accepted `flora.gdd` daily values within 14 days of `asOf` and $\bar{g}_{14} > 0$. If $\text{GDD}_{\text{rem}} \le 0$, status is `ready` on `asOf`. Never reads `weather_forecasts`.

**Oil Palm Next Harvest Round (`oil_palm_next_round`):**

$$
d_{\text{next}} = d_{\text{last}} + r_{\text{target}}, \qquad \text{daysRemaining} = d_{\text{next}} - d_{\text{asOf}}
$$

- Uses block-level `target_rotation_days` when set, otherwise `plantation.harvest_planner` config default. Returns `missing_data` when no harvest history exists.

**Poultry Flock Lifecycle Milestones (`poultry_point_of_lay`, `poultry_peak_lay`, `poultry_culling`, `poultry_hatch`):**

$$
d_{\text{milestone}} = d_{\text{placed}} + T_{\text{milestone}}, \qquad d_{\text{hatch}} = d_{\text{set}} + T_{\text{incubation}}
$$

- `placed_on` never falls back to `created_at`, and unassigned poultry flocks never guess a global profile. Missing traits or dates remain `null` (`—`).

**Pond Target Harvest Size (`pond_target_size`, fed cohorts only):**

$$
w_{k} = w_{k-1} \left(1 + \frac{g(w_{k-1})}{100}\right), \qquad d_{\text{target}} = d_{\text{sample}} + \min\{k \in [1, 730] : w_k \ge W_{\text{target}}\}
$$

- Steps across `aqua.growth@1` weight bands ($g(w)$ in `%/day`) from the latest non-superseded `sampling` event within `max_sample_age_days` (`30` days default). Returns `missing_data` when `target_harvest_weight_g`, growth bands, or a recent sample is missing.

#### 1.6.11 Backup-Power Readiness & Fuel Runtime Estimation (`BackupPowerReadinessMath`)

**Inventory Fuel Conversion & Tank Estimate:**

$$
V_{\text{inv,L}} = q_{\text{avail}} \cdot f_{\text{base}} \quad (\text{volume UOM only}), \qquad V_{\text{tank,L}} = C_{\text{tank,L}} \cdot \frac{\text{clamp}(p_{\text{level}}, 0, 100)}{100}
$$

- Unusable stock (expired or held lots) and active `inv_reservations` are deducted before computing $q_{\text{avail}}$. Non-volume fuel items keep $V_{\text{inv,L}} = \text{NULL}$ (`non_volume_uom`). Missing tank capacity or missing measured `fuel_level_pct` telemetry keeps $V_{\text{tank,L}} = \text{NULL}$.

**Standalone & Shared-Pool Runtime:**

$$
t_{\text{solo}} = \frac{V_{\text{eff,L}}}{b_g}, \qquad t_{\text{pool}} = \frac{V_{\text{eff,L}}}{\sum_{j \in P} b_j} \quad (b_j > 0 \text{ for all active } j \in P)
$$

- When any non-retired peer generator $j$ sharing the same `fuel_item_id` lacks a recorded burn rate ($b_j$), `sharedPoolIncomplete = true` and $t_{\text{pool}} = \text{NULL}$ rather than substituting `0`.

**Connected Load Utilization:**

$$
L_{\text{known}} = \sum_{a \in \text{linked},\, L_a \neq \text{NULL}} L_a, \qquad u = \frac{L_{\text{known}}}{P_{\text{rated,kW}}} \cdot 100\%
$$

- Each linked asset uses manual `estimated_load_kw` first, falling back to `cold_room_spec_versions.installed_capacity_w / 1000` (cold rooms) or `pump_power_versions.rated_power_w / 1000` (pumps). If any linked asset lacks a kW load, `loadSumIncomplete = true` and `totalConnectedLoadKw = NULL`. Overload warnings trigger when $L_{\text{known}} > P_{\text{rated,kW}}$.

#### 1.6.12 Production Cycle Results (Cycle Scorecard)

$$
D = d_{\text{last}} - d_{\text{first}} + 1
$$

$$
S_{\text{pond}} = \frac{N_{\text{harvested}}}{N_{\text{stocked}}} \cdot 100\%, \qquad S_{\text{flock}} = \left(1 - \frac{N_{\text{deaths}}}{N_{\text{initial}} + N_{\text{incoming}}}\right) \cdot 100\%
$$

$$
c_{\text{kg}} = \frac{C_{\text{cycle}}}{W_{\text{yield,kg}}}
$$

- $D$ counts the first and the last day. $C_{\text{cycle}}$ is the total of `costing.batch@1` over the cycle dates. A missing or zero input leaves the figure empty with a reason.

#### 1.6.13 Days of Grazing Left (`ForageMath`)

$$
G = \max(0,\ F - F_{\min}) \cdot \frac{A}{10000}, \qquad Q = \sum_{i} N_i \cdot q_i, \qquad T = \max\left(0,\ \frac{G}{Q} - t\right)
$$

- $G$ is the usable grass in kg of dry matter, $F$ the measured grass and $F_{\min}$ the grass that must stay (both kg of dry matter per hectare), and $A$ the paddock area in m². $Q$ is the daily need of all herds in the paddock, from heads $N_i$ and the entered need $q_i$ per head. $t$ is the number of days since the measurement.
- $G / Q$ is rounded down to one decimal. Grass growth is not counted. A missing input leaves the result empty with a reason.

<a id="s-1-7"></a>

### 1.7 Database Schema, Migrations & Seed Reference

All schema objects, Row-Level Security policies, triggers, views, and global starter profiles live in `supabase/migrations/` (`166` SQL files numbered `001`–`054`, `056`–`128`, and `131`–`169`; `055`, `129`, and `130` are unused). Migrations are strictly immutable once merged—every schema or policy change takes the next free numeric prefix.

| Migration | File | What it adds or changes |
|---|---|---|
| `001` | `001_v1_schema.sql` | Core multi-tenant schema (`organizations`, `farms`, memberships, `blocks`, `zones`, irrigation network, `batches`, `field_readings`, `storage_baselines`, `irrigation_plans`, `irrigation_events`, `calculation_runs`, `run_input_refs`, `water_balance_snapshots`, `anomaly_alerts`, `alert_transitions`), `forbid_mutation()`, RLS helpers, and Tier 1 crop/soil/species/`water_balance@1` seeds. |
| `002` | `002_calc_platform.sql` | Generic calculation engine tables (`calculation_results`, `zone_attribute_versions`, `product_profiles`, `product_profile_versions`, `calc_jobs`), effective-dated `calc_config_versions`, and farm timezone support. |
| `003` | `003_iot.sql` | IoT foundation (`device_types`, `device_type_versions`, `devices`, `device_attachments`, append-only `telemetry_readings`, `telemetry_features`, `aggregation_state`, `aggregation_requests`) and starter `WEATHER_STATION`, `SOIL_PROBE`, and `FLOW_METER` types. |
| `004` | `004_gis_foundation.sql` | PostGIS spatial hierarchy (`spatial_hierarchy_nodes`, `spatial_assets`, `spatial_imports`, `spatial_feature_versions`, `spatial_layers`) and farm SRID/projection metadata. |
| `005` | `005_gis_default_layers.sql` | Trigger and backfill function seeding default `spatial_layers` whenever a farm is created. |
| `006` | `006_gis_hydraulics.sql` | Explicit spatial hydraulic topology (`water_sources`, `hydraulic_nodes`, `hydraulic_edges`) linked to operational pumps, manifolds, and lines. |
| `007` | `007_gis_terrain.sql` | Digital Elevation Model registry (`terrain_datasets`, `spatial_processing_runs`, `zone_terrain_stats` for elevation, slope, aspect, and TWI). |
| `008` | `008_gis_satellite.sql` | Remote-sensing observation metadata (`satellite_observations`) and per-zone vegetation index storage (`vegetation_index_results`: NDVI, NDRE, NDWI, EVI). |
| `009` | `009_h1_foundation_hooks.sql` | Cross-domain foundation (`growing_medium_profiles`, `org_module_configs`, `uom_definitions`, `trace_lots`, `trace_lot_edges`, `internal_transfers`, `domain_events_outbox`, `api_idempotency_keys`, initial `ck_fm_scopes`). |
| `010` | `010_field_operations.sql` | Work management and photo attachments (`work_orders`, `work_order_checklist_items`, `field_report_templates`, `field_reports`, `attachments`). |
| `011` | `011_fertilizer_dual_track.sql` | Dual-track internal/commercial homemade fertilizer schema (`fertilizer_batches`, `fertilizer_bom_lines`, `fertilizer_qa_logs`, `fertilizer_lot_transitions`, `fertilizer_skus`, `fertilizer_packaging_boms`, `fertilizer_packing_runs`, `fertilizer_reservations`, `fertilizer_stock_movements`, `fertilizer_nutrient_credits`). |
| `012` | `012_inventory_ledger.sql` | Append-only warehouse stock ledger (`inv_warehouses`, `inv_bins`, `inv_items`, `inv_lots`, `inv_ledger`, `inv_reservations`). |
| `013` | `013_list_indexes.sql` | Composite B-tree indexes supporting paginated alert and inventory movement queries. |
| `014` | `014_core_operations.sql` | Field crop and herd operational tables (`crop_observations`, `harvest_reports`, `livestock_pens`, `animal_groups`, `livestock_events`, `quarantine_holds`). |
| `015` | `015_telemetry_analytics.sql` | Calculation config seeds and constraints for `telemetry.health@1`, `telemetry.dewpoint@1`, and `telemetry.residual@1`. |
| `016` | `016_equipment_operations.sql` | Farm machinery and facility registry (`equipment`, `equipment_logs`). |
| `017` | `017_livestock.sql` | Individual animal registry, ration plans, breeding, and grazing tables (`lvs_animals`, `lvs_ration_plans`, `lvs_matings`, `lvs_grazing`). |
| `018` | `018_iot_devices.sql` | Storage asset tables (`tanks`, `cold_rooms`), warehouse device attachments, and 13 additional sensor device types (`RAIN_GAUGE`, `WATER_QUALITY`, `PUMP_MONITOR`, `TANK_LEVEL`, `WATER_METER`, `COLD_ROOM_SENSOR`, `SILO_SENSOR`, `PEN_CLIMATE`, `ANIMAL_SCALE`, `WIND_SENSOR`, `SUNLIGHT_SENSOR`, `FUEL_TANK`, `EGG_COUNTER`). |
| `019` | `019_fertilizer_sale_dispatch.sql` | Commercial fertilizer shipment ledger (`fertilizer_dispatches`) drawing down customer reservations. |
| `020` | `020_farm_level_alerts.sql` | Nullable `zone_id` and subject polymorphism on `anomaly_alerts` to support farm-, device-, batch-, and pen-level alerts. |
| `021` | `021_water_balance_v2.sql` | FAO-56 dual-$K_c$ parameter tables (`irrigation_line_attribute_versions`, `crop_water_param_versions`, `soil_water_param_versions`) and `water_balance@2` configuration. |
| `022` | `022_flora_salinity.sql` | Soil electrical-conductivity laboratory records (`soil_tests`) and `flora.salinity@1` configuration. |
| `023` | `023_hydraulics_line.sql` | Nominal irrigation line pressure/flow attributes and `hydraulics.line@1` configuration. |
| `024` | `024_hydraulics_capacity.sql` | Scheduled irrigation time windows, electrical supply limits (`power_supplies`, `power_supply_versions`, `pump_power_versions`), and `hydraulics.capacity@1` configuration. |
| `025` | `025_weather_bundle.sql` | Open-Meteo forecast cache and sync state (`weather_forecasts`, `weather_sync_status`) plus imported weather source tags. |
| `026` | `026_unify_ops.sql` | User display profiles (`user_profiles`) and unified operational query indexes. |
| `027` | `027_phase1_hardening.sql` | Subject-type constraints, RLS policy tightening on irrigation approvals and membership scopes, and telemetry lookup indexes. |
| `028` | `028_phase3_bridge_infra.sql` | Hydraulic topology link uniqueness and idempotent outbox consumer tracking (`domain_event_consumptions`). |
| `029` | `029_compliance_locks.sql` | Spray/treatment records (`crop_treatments`), Pre-Harvest Interval (PHI) locks, and retroactive conflict audit table (`compliance_conflicts`). |
| `030` | `030_iot_positions.sql` | Append-only GPS fix ledger (`device_positions`) and `ANIMAL_COLLAR` / `TRACTOR_TRACKER` device types. |
| `031` | `031_fauna_thi_stocking.sql` | `herd_pen` calculation subject support, pen area attributes, and `fauna.thi@1` / `fauna.stocking@1` configurations. |
| `032` | `032_flora_npk_balance.sql` | Circular soil nutrient balance parameters and `flora.npk@1` configuration. |
| `033` | `033_irrigation_plan_cancel.sql` | Cancellation actor, timestamp, and reason columns on `irrigation_plans`. |
| `034` | `034_fire_watch.sql` | Fire Watch tables (`fire_rain_days`, `fire_hotspots`, `fire_sync_status`, `fire_patrols`, `fire_patrol_stops`). |
| `035` | `035_qurban_planner.sql` | Livestock Qurban projection plans and scoped buyer reservations (`lvs_qurban_plans`, `lvs_qurban_reservations`). |
| `036` | `036_oil_palm_harvest.sql` | Oil palm block/zone harvest entries (`palm_harvest_entries`) with loose-fruit (*brondolan*) and ripeness breakdowns. |
| `037` | `037_web_menu_operations.sql` | Per-farm crop stage duration overrides (`farm_crop_stage_durations`) and operator plan-proposal status support. |
| `038` | `038_equipment_service_intervals.sql` | Hour-meter and calendar preventive maintenance interval columns on `equipment`. |
| `039` | `039_vaccination.sql` | Livestock vaccination schedules, dose records, per-animal links, and postponements (`lvs_vaccine_schedules`, `lvs_vaccinations`, `lvs_vaccination_animals`, `lvs_vaccine_postponements`). |
| `040` | `040_manure_and_biogas.sql` | Pen manure collection lots, movements, digesters, and daily gas/power logs (`manure_lots`, `manure_movements`, `biogas_digesters`, `biogas_logs`). |
| `041` | `041_harvest_reconciliation.sql` | FFB transport and mill weighbridge reconciliation (`mills`, `truck_loads`, `truck_load_lines`, `mill_tickets`, `bunch_weights`, `harvest_write_offs`, `harvest_settings`), current-revision views, and `harvest.trip@1` / `harvest.block@1`. |
| `042` | `042_fauna_ration.sql` | Herd feed efficiency, appetite-drop, and feed runway configuration (`fauna.ration@1`). |
| `043` | `043_fertilizer_policies.sql` | Effective-dated block nutrient ceiling and application rules (`fertilizer_policy_versions`). |
| `044` | `044_block_nutrient_entries.sql` | Append-only block fertilizer and crop-removal ledger (`block_nutrient_entries`) with reversal support. |
| `045` | `045_block_nutrient_plans.sql` | Seasonal block N/P/K application targets (`block_nutrient_plans`). |
| `046` | `046_fruit_delivery.sql` | Mill grading cuts (`mill_ticket_gradings`), effective-dated FFB prices (`ticket_prices`), and `current_ticket_prices` view. |
| `047` | `047_flora_npk_ledger.sql` | Bridges `block_nutrient_entries` and `fertilizer_nutrient_credits` into `flora.npk@1` zone runs. |
| `048` | `048_scope_tokens.sql` | Expands `ck_fm_scopes` with `water`, `sensors`, `map`, and `field_ops` tokens without widening explicit member arrays. |
| `049` | `049_fire_settings.sql` | Per-organization hotspot monitoring radius and dry-day danger thresholds (`fire_settings`). |
| `050` | `050_notifications.sql` | In-app notification inbox and push device token registry (`notifications`, `push_tokens`). |
| `051` | `051_fire_patrol_points.sql` | Fixed geospatial fire patrol checkpoints (`fire_patrol_points`) linked to `fire_patrol_stops`. |
| `052` | `052_fire_weather.sql` | Daily Canadian Forest Fire Weather Index inputs and computed codes (`fire_weather_days`). |
| `053` | `053_january_safety.sql` | Pins `water_balance` on `@1` past 2027-01-01 until explicit agronomic cutover, and adds generated `is_placeholder` columns across config and profile version tables. |
| `054` | `054_setup_codes.sql` | Redeemable onboarding codes (`setup_codes`) for guided farm provisioning without manual SQL. |
| `056` | `056_movement_trips.sql` | Inter-farm, sale, slaughter, and temporary livestock trips with paper gates (`lvs_trips`, `lvs_trip_animals`, `lvs_trip_heads`, `lvs_trip_papers`). |
| `057` | `057_production_lots.sql` | Links crop harvests, palm harvests, and livestock output events directly to `trace_lots`. |
| `058` | `058_crews_attendance.sql` | Field crews, workers, daily attendance, piece-rate schedules, and piecework output (`crews`, `crew_workers`, `crew_piece_rates`, `crew_attendance`, `crew_piece_entries`). |
| `059` | `059_stock_machine_cost.sql` | Unit-cost valuation on `inv_ledger` and fuel/stock draw links on `equipment_logs`. |
| `060` | `060_internal_transfers.sql` | Valued circular internal transfers across livestock, fertilizer, crops, horticulture, and warehouses (`internal_transfers`, `manure_movements`). |
| `061` | `061_scouting_health.sql` | Structured pest scouting logs and veterinary visit records (`pest_scouting_records`, `vet_visits`). |
| `062` | `062_plantation_nursery.sql` | Perennial stands, palm stand counts, pre-/main-nursery batches, culling/transplant movements, and replanting plans (`plantation_stands`, `plantation_palm_counts`, `nursery_batches`, `nursery_movements`, `replanting_plans`). |
| `063` | `063_garden_hydroponics.sql` | Horticulture/hydroponic production cycles, nutrient/EC/pH logs, and 4 growing-medium templates (`hort_cycles`, `hort_nutrient_readings`). |
| `064` | `064_budgets_margin.sql` | Cost-allocation policies, seasonal farm budgets, operational expenses, and non-banking income records (`finance_allocation_policies`, `farm_budgets`, `farm_expenses`, `farm_income`). |
| `065` | `065_post_production_storage.sql` | Silo/warehouse bulk storage units, mass movements, and lot grading runs (`pp_storage_units`, `pp_storage_movements`, `pp_grading_runs`, `pp_grading_outputs`). |
| `066` | `066_post_production_processing.sql` | Multi-input/multi-output post-harvest processing runs with mass-balance tracking (`pp_processing_runs`, `pp_processing_inputs`, `pp_processing_outputs`). |
| `067` | `067_post_production_quality_recall.sql` | Certificates of Analysis, lot recall/quarantine queries, and commercial bulk handoffs (`pp_coa_records`, `pp_bulk_handoffs`, `pp_bulk_handoff_lots`). |
| `068` | `068_commerce_contacts_contracts.sql` | B2B buyers/suppliers, supply contracts, and price quotes (`com_counterparties`, `com_contracts`, `com_quotes`). |
| `069` | `069_commerce_orders_dispatch.sql` | Sales orders, order lines, commercial weighbridge tickets, and traceable lot dispatches (`com_orders`, `com_order_lines`, `com_weighbridge_tickets`, `com_lot_dispatches`). |
| `070` | `070_commerce_invoices_export.sql` | Advisory B2B invoices and idempotent accounting CSV export batches (`com_invoices`, `com_export_batches`, `com_export_batch_items`). |
| `071` | `071_aquaculture_foundation.sql` | Opt-in aquaculture module, `aquaculture` scope token, 9 starter `aqua_profiles`, `aqua_profile_versions`, `water_units`, polyculture `aqua_cohorts`, `water_quality_readings`, and `aqua_cohort_events`. |
| `072` | `072_feeding_stock.sql` | Unified livestock feed-from-stock entries, FEFO ledger links, and unsettled shortfall view (`lvs_feeding_stock_entries`, `lvs_feeding_ledger_links`, `current_lvs_feeding_stock`). |
| `073` | `073_inventory_lot_holds.sql` | Append-only warehouse lot quarantine/release events and trace-lot hold links (`inv_lot_hold_events`, `inv_lot_trace_links`). |
| `074` | `074_species_traits.sql` | Purpose-specific `species_profiles` (`CATTLE_BEEF`, `CATTLE_DAIRY`, `POULTRY_BROILER`, `POULTRY_LAYER`), private org profile RLS, and nullable soil profile on hydroponic zones. |
| `075` | `075_herd_profile_assignments.sql` | Effective-dated, append-only `herd_profile_assignments` with species validation trigger and `species_profile_version` provenance refs. |
| `076` | `076_aqua_profile_changes.sql` | Append-only audit log of explicit aquaculture cohort profile-version switches (`aqua_cohort_profile_changes`). |
| `077` | `077_aqua_feeding_stock.sql` | Aquaculture feed-from-stock ledger links and unsettled shortfall view (`aqua_feeding_stock_entries`, `aqua_feeding_ledger_links`, `current_aqua_feeding_stock`). |
| `078` | `078_aqua_harvest_lots.sql` | Traceable aquaculture harvest lot generation and size-grade distributions (`aqua_harvest_grades`). |
| `079` | `079_water_probes.sql` | Attaches `WATER_QUALITY` IoT probes to `water_units` and permits sensor-originated `water_quality_readings` (`recorded_by IS NULL` iff `source = 'iot_sensor'`). |
| `080` | `080_aqua_growth.sql` | Registers `aqua_cohort` calculation subject and seeds weight-band `aqua.growth@1` configuration. |
| `081` | `081_block_palm_count.sql` | Adds `blocks.palm_count` for palms-per-hectare density and FFB yield-per-palm metrics. |
| `082` | `082_api_role.sql` | Creates non-superuser `bumi_api` database role and `apply_api_policies()` procedure enforcing RLS on backend API transactions. |
| `083` | `083_team_memberships.sql` | Soft membership revocation (`revoked_at`), `user_profiles.email`, updated active-member RLS predicates, and `org_member_invites`. |
| `084` | `084_profile_breeding_and_palm_traits.sql` | Adds livestock gestation/estrus/weaning traits to `species_profile_versions` and oil palm `age_band_rules` to `crop_profile_versions`. |
| `085` | `085_calc_settings_and_org_defaults.sql` | Organization defaults table (`org_settings`), RLS hardening on `calc_config_versions`, and 7 operational threshold configs (`iot.*`, `forecast.risk@1`, `company.machine_risk@1`, `fire.dry_day@1`, `livestock.*`). |
| `086` | `086_indonesian_seeds_and_shift_handover.sql` | Seeds Tier 2 Indonesian crop, soil, livestock, aquaculture, and trade-UOM profiles, plus append-only `shift_handovers`. |
| `087` | `087_api_role_post082_grants.sql` | Refreshes `bumi_api` table/sequence grants and write RLS policies for all tables introduced after `082`. |
| `088` | `088_irrigation_planner.sql` | Adds `suggested_by_run_id`, rejection metadata, and replacement lineage on `irrigation_plans` for auto-suggested plans. |
| `089` | `089_aqua_water_quality_calc.sql` | Adds `tan_mg_l` (`mg/L TAN`) to `water_quality_readings`, `water_unit` calculation subject, and `aqua.water_quality@1` configuration. |
| `090` | `090_flora_agronomy_modules.sql` | Effective-dated `crop_agronomy_param_versions` (`CORN`, `NAPIER_GRASS`, `OIL_PALM`) and `flora.gdd@1`, `flora.vpd@1`, `flora.disease@1`, and `flora.yield@1` configs. |
| `091` | `091_hydro_nutrient_solution.sql` | Adds `reservoir_capacity_l`, nullable `source_water_ec_ms_cm`, and `flush_interval_days` on `hort_cycles`, plus `flora.hydro_solution@1`. |
| `092` | `092_carcass_and_cold_lots.sql` | Seeds 5 `product_profiles`, creates `cold_chain_lots` and append-only `cold_lot_movements` (`ux_cold_shrink_per_day`), and seeds `meat.carcass@1`. |
| `093` | `093_cold_storage_physics.sql` | Effective-dated `cold_room_spec_versions`, `cold_room_rate_versions`, `cold_room_energy_logs`, and `cold.heat_load@1`, `cold.storage@1`, `cold.unit_cost@1`. |
| `094` | `094_circular_compost_calc.sql` | Adds nullable `feedstock_type`, `cn_ratio`, and `moisture_pct` on `fertilizer_bom_lines`, `fertilizer_batch` calculation subject, and `circular.compost@1`. |
| `095` | `095_costing_batch_calc.sql` | Extends `run_input_refs` for finance/transfer/ledger cost lineage and seeds `costing.batch@1`. |
| `096` | `096_restore_run_input_ref_types.sql` | Restores `'fertilizer_nutrient_credit'`, `'block_nutrient_entry'`, and `'species_profile_version'` in `run_input_refs_ref_type_check` alongside all `001`–`095` reference types. |
| `097` | `097_base_integrity_hardening.sql` | Adds `pk_unit` (`'element' \| 'oxide'`) to `block_nutrient_plans`, `halal_designated` & `allow_porcine` guards on `farms`, `ix_device_positions_received_id`, controlled `forbid_telemetry_mutation()` retention trigger on raw telemetry/positions, and drops duplicate `idx_telemetry_readings_received`. |
| `098` | `098_pond_prep_logs.sql` | Adds append-only `aqua_pond_prep_logs` per water unit for pond drying, liming, and water-exchange preparation records (advisory/records only). |
| `099` | `099_zone_nutrient_and_palm_sync.sql` | Adds optional validated `zone_id` on `block_nutrient_entries` for zone-targeted nutrient credits and read-only `current_block_palm_counts` view deriving effective palm counts from `plantation_palm_counts`. |
| `100` | `100_vaccination_inv_link.sql` | Adds optional `inv_item_id` on `lvs_vaccine_schedules` and `lvs_vaccinations`, append-only `lvs_vaccination_stock_entries` / `lvs_vaccination_ledger_links` + `current_lvs_vaccination_stock` view, and `lvs_mating_birth_links`. |
| `101` | `101_company_analytics_and_ispo.sql` | Adds `company_whatif_presets`, `inv_items.reorder_threshold`, `org_digest_schedules`, append-only `org_digest_deliveries`, nullable `ppe_checklist_json` / `rei_hours` / `reentry_allowed_at` on `crop_treatments`, org-scoped RLS, and `call public.apply_api_policies();`. |
| `102` | `102_oil_palm_harvest_enhancements.sql` | Adds `mill_tickets.split_sequence` (`1..2`), nullable `freight_deduction_idr` / `withholding_tax_pct` / `withholding_tax_idr` on `ticket_prices`, refreshes `current_mill_tickets` and `current_ticket_prices`, adds append-only `mill_settlement_matches` (generated `variance_idr`, `manager` RLS) and `block_peat_water_table_logs` (`field_operator` RLS), and runs `call public.apply_api_policies();`. |
| `103` | `103_livestock_curves_and_grazing.sql` | Adds optional nullable `rest_target_days` on `blocks` and `lvs_grazing` plus nullable `residual_forage_kg_dm_ha` on `lvs_grazing` for paddock rest-day and residual-forage tracking. |
| `104` | `104_aqua_health_visits.sql` | Adds append-only `aqua_health_visits` protected by `forbid_mutation()` and read-only RLS (observational, non-diagnostic records only). |
| `105` | `105_tier2_biological_catalog_part2.sql` | Widens `animal_groups.species` and `species_profiles.species_key` for `'bee'`, `species_profiles.purpose` for `'honey'`, and `livestock_events.product` / `species_profile_versions.output_types` for `'honey'` and `'beeswax'`; seeds 15 Tier 2 `crop_profiles` (10 fruits/spices + 5 hydroponic greens), 2 colony-tracked `uses_feed = false` bee `species_profiles` (`BEE_TRIGONA`, `BEE_HONEY`), and 3 `aqua_profiles` (`EEL_SIDAT`, `EEL_BELUT`, `OYSTER` with `uses_feed = false` and `NULL` water-quality limits), all v1 `PLACEHOLDER`; runs `call public.apply_api_policies();`. |
| `106` | `106_biogas_valuation_and_iot.sql` | Append-only `biogas_energy_rates`, `BIOGAS_METER` device type and `biogas_digester` attachment target, `manure_lot_id` as the second source of `fertilizer_nutrient_credits`, and `biogas_output_alert` thresholds. |
| `107` | `107_phi_stock_hold_and_product_catalog.sql` | Adds `reason_code` (`MANUAL_HOLD`, `QA_HOLD`, `PHI_HOLD`, `RETRO_PHI_HOLD`, `RETRO_WITHDRAWAL_HOLD`, `RELEASE`), `reference_type`, and `reference_id` to `inv_lot_hold_events`; updates `inv_lot_block_reason(p_lot)` to surface `RETRO_PHI_HOLD`/`PHI_HOLD`; creates RLS-protected `crop_protection_products` and immutable `crop_protection_product_versions` (`forbid_mutation()`, generated `is_placeholder`); adds nullable provenance links `crop_treatments.product_version_id` and `inv_items.crop_protection_product_id`; seeds 8 global `PLACEHOLDER` crop-protection templates; ends with `call public.apply_api_policies();`. |
| `108` | `108_block_device_attachment_target.sql` | Widens `device_attachments_target_type_check` to include `'block'` alongside `'biogas_digester'` and existing targets so `RAIN_GAUGE` devices can attach directly to blocks. |
| `109` | `109_same_date_config_supersede.sql` | Adds `revision` (`integer not null default 1 check (revision > 0)`) and `supersedes_id` FK to `calc_config_versions`, replaces strict `ux_calc_config_scope_effective` with revisioned `ux_calc_config_scope_effective_rev`, keeps `forbid_mutation()` untouched, and calls `public.apply_api_policies()`. |
| `110` | `110_harvest_round_planner_config.sql` | Seeds the global `PLACEHOLDER` defaults of `plantation.harvest_planner@1` in `calc_config_versions`. |
| `111` | `111_automated_npk_ledger_feeds.sql` | Adds provenance/idempotency columns (`source_type`, `source_id`, `source_revision_no`, `is_placeholder`, `metadata`) and unique partial index `ux_block_nutrient_source_idempotent` on `block_nutrient_entries`; adds nullable NPK composition columns (`n_pct`, `p_pct`, `k_pct`, `pk_unit`) on `inv_items`; creates append-only, read-only-RLS `crop_nutrient_removal_versions` with 10 global `PLACEHOLDER` crop seeds (`OIL_PALM`, `CORN`, `NAPIER_GRASS`, `PADI`, `CASSAVA`, `CHILI`, `COCOA`, `COFFEE`, `COCONUT`, `BANANA`) and runs `call public.apply_api_policies();`. |
| `112` | `112_livestock_feeding_phase2.sql` | Adds append-only `feed_nutrient_specs`, `feed_mill_mix_runs` and `feed_mill_mix_inputs` with RLS; seeds the `fauna.ration@2` configuration with `PLACEHOLDER` deficit thresholds; allows `feed_nutrient_spec` as a calculation input reference; runs `call public.apply_api_policies();`. |
| `113` | `113_bioconversion_substrate_catalog.sql` | Adds `bioconversion_substrate_profiles`, immutable `bioconversion_substrate_profile_versions` (3 global v1 `PLACEHOLDER` seeds: `BSF_MAGGOT`, `JAMUR_TIRAM`, `JAMUR_MERANG`), `bioconversion_lots`, and append-only `bioconversion_lot_outputs`; runs `call public.apply_api_policies();`. |
| `114` | `114_bioconversion_substrate.sql` | Adds opt-in module `bioconversion_substrate` (default `false`), farm/invite scope token `bioconversion` (13 scopes), `inv_ledger` reference type `bioconversion_batch`, `bioconversion_profiles`, immutable `bioconversion_profile_versions` (3 global v1 `PLACEHOLDER` seeds: `BSF_MAGGOT`, `JAMUR_TIRAM`, `JAMUR_MERANG`), `substrate_units`, `bioconversion_batches`, append-only `bioconversion_events`, and append-only `substrate_climate_readings` (SELECT-only RLS on append-only tables, direct writes revoked); runs `call public.apply_api_policies();`. |
| `115` | `115_checklist_item_hints.sql` | Optional `watch_out` common-mistake hint (1–200 characters) on `work_order_checklist_items`. |
| `116` | `116_field_drill_sharing.sql` | Adds opt-in `field_drill_shares` and `field_drill_badges` (`on delete cascade` when sharing is turned off) with RLS (`user_id = auth.uid()` or `supervisor+`); runs `call public.apply_api_policies();`. |
| `117` | `117_attachment_supabase_provider.sql` | Allows `supabase` as an `attachments.storage_provider`, so photo uploads work with Supabase Storage. |
| `118` | `118_org_wide_api_policies.sql` | Updates `public.apply_api_policies()` so tables with both `organization_id` and nullable `farm_id` (such as `org_digest_schedules`, `biogas_energy_rates`, and `domain_events_outbox`) allow `bumi_api` reads and writes when `farm_id IS NULL` for authorized organization members while keeping strict farm-level isolation when `farm_id IS NOT NULL`; upgrades previously generated `*_api_*` policies and runs `call public.apply_api_policies();`. |
| `119` | `119_animal_care_cases.sql` | Adds append-only `lvs_care_cases` and `lvs_care_case_events` (both protected by `forbid_mutation()`) plus `security_invoker` view `current_lvs_care_cases` joining latest status, effective vet/supervisor instructions, ear tag, pen name, active quarantine, active withdrawal end date, and linked work order status. |
| `120` | `120_cold_room_nullable_inputs.sql` | Drops `NOT NULL` and `DEFAULT 0` on `cold_room_spec_versions` (`ach_per_day`, `equip_load_w`, `defrost_heat_kwh_day`) and `cold_room_rate_versions` (`maintenance_per_day`, `labor_per_day`) so blank unrecorded cold-room inputs remain `NULL` instead of being coerced to `0`. |
| `121` | `121_security_hardening_rls.sql` | Enables `security_invoker = true` on `current_block_palm_counts`, replaces blanket `true` policies from `082_api_role.sql` on `user_profiles`, `push_tokens`, `run_input_refs`, and `lvs_vaccination_animals` with explicit user-/parent-scoped policies, and updates `apply_api_policies()` to fail closed (`false`) instead of generating blanket `true` policies on tables without `farm_id`/`organization_id`. |
| `122` | `122_work_order_checklist_farm_idx.sql` | Adds composite index `ix_work_order_checklist_items_farm_order (farm_id, work_order_id, position)` so page-scoped work-order checklist fetches avoid full-table scans. |
| `123` | `123_specialist_roles_and_expiry.sql` | Extends `farm_memberships.role` and `org_member_invites.farm_role` CHECK constraints to allow parallel specialist roles (`vet`, `agronomist`, `role_rank = 0`), adds optional `farm_memberships.expires_at`, enforces expiry in `auth_farm_role_rank`/`auth_has_farm_scope`, adds `auth_is_farm_specialist`/`auth_has_farm_role_or_specialist` RLS helpers, configures explicit vet/agronomist RLS policies, and re-runs `apply_api_policies()`. |
| `124` | `124_water_network_unified_model.sql` | Converges operational water tables (`pumps`, `manifolds`, `irrigation_lines`) and GIS hydraulic topology (`water_sources`, `hydraulic_nodes`, `hydraulic_edges`) non-destructively: adds soft-retire `status` columns on operational tables, adds farm-scoped link trigger `check_hydraulic_node_linked_farm()` and lookup indexes, idempotently backfills missing GIS node/edge projections with `NULL` geometry for unplaced assets, updates hydraulic RLS policies for `supervisor+` writes, and calls `apply_api_policies()`. |
| `125` | `125_contract_farming_kemitraan.sql` | Contract farming and livestock caretaking (*kemitraan*: *inti–plasma* & *titip ternak / gaduhan*): extends `com_counterparties.party_kind` with `'partner'`, adds `ownership_mode` (`own`, `inti_plasma`, `gaduhan`) and farm-scoped `partner_id` to `blocks`, `animal_groups`, and `water_units`, creates `com_partnerships` (with farm-scoped polymorphic asset trigger `check_com_partnership_asset_farm()`) and append-only `com_partnership_advances`, `com_partnership_returns`, and `com_partnership_settlements` (management records only, zero payment columns), enables RLS, and calls `apply_api_policies()`. |
| `126` | `126_worker_runs.sql` | `worker_runs`: one row per background worker with its last start, success, and failure ([§2.57](#s-2-57)). Updated in place; row-level security lets only the server's `bumi_api` role read it. |
| `127` | `127_vet_follow_up_closures.sql` | `vet_follow_up_closures`: append-only record of a veterinary follow-up marked as done by hand, one per visit ([§2.58](#s-2-58)). |
| `128` | `128_weather_hourly_forecasts.sql` | `weather_hourly_forecasts`: hourly Open-Meteo precipitation, rain probability, and wind cache (48-hour look-ahead, NULL-preserving, read-only RLS for `field_operator+` or `agronomist` with `water`/`sensors` scope) powering sub-6-hour spray/fertilizer wash-off and drift timing ([§2.12](#s-2-12)). |
| `131` | `131_org_member_invites_owner_write.sql` | Restores the owner-only insert and update policies and the no-delete policy on `org_member_invites` for `bumi_api`, which `118` had replaced with policies open to every organization member. |
| `132` | `132_milestone_date_traits.sql` | Nullable poultry milestone day traits (`point_of_lay_days`, `peak_lay_days`, `culling_days`, `incubation_days`) on `species_profile_versions` with range/ordering checks, nullable `placed_on`/`hatch_set_on` on `animal_groups`, nullable `target_harvest_weight_g` on `aqua_profile_versions`, and appended global `PLACEHOLDER` versions for poultry profiles plus `CATFISH`, `BANDENG`, and `VANNAMEI` ([§2.59](#s-2-59)). |
| `133` | `133_resistance_rotation_warning.sql` | Optional `mode_of_action_group` on `crop_protection_products` (starter FRAC/IRAC/HRAC groups on the 8 global templates) and `inv_items` (veterinary and spray stock), plus chronological treatment lookup indexes for block/zone and herd rotation checks ([§2.60](#s-2-60)). |
| `134` | `134_backup_power_readiness.sql` | Record-only backup-power readiness tables: append-only `generator_spec_versions`, farm-scoped polymorphic `generator_asset_links` (one-way soft unlink), and append-only `generator_transfer_drills` with triggers validating generator category, fuel item/tank references, and cross-farm asset ownership, plus read-only RLS and `apply_api_policies()` ([§2.61](#s-2-61)). |
| `135` | `135_contractor_jobs.sql` | Contractor (*borongan*) job records, append-only photo-backed progress logs, supervisor sign-off decisions, `contractor_progress` attachment subject type, and sign-off-before-expense `contractor_job_id` link on `farm_expenses` and `current_farm_expenses` ([§2.62](#s-2-62)). Record-only with zero payments. |
| `136` | `136_procurement_receipts.sql` | Purchase orders for stock items (`com_order_lines.inv_item_id`, closed-short reason), append-only-guarded `prc_goods_receipts` and `prc_goods_receipt_lines`, delivery photos, the `goods_receipt` ledger reference, and field-operator read access to purchase orders and suppliers. |
| `137` | `137_purchase_requests.sql` | `prc_purchase_requests` and their lines with draft-only line edits, and the link from an order line to the request line it fulfils. |
| `138` | `138_stock_counts.sql` | Blind physical stock counts (`inv_stock_counts`, lines, and append-only postings) and the `stock_count` ledger reference. |
| `139` | `139_care_cues.sql` | Seeds the global `PLACEHOLDER` row of `care.cues@1` in `calc_config_versions` (care reminder windows and thresholds) and lets an agronomist specialist read `crop_treatments` for the spray cues. No new tables. |
| `140` | `140_aqua_planned_harvest.sql` | Adds nullable `aqua_cohorts.planned_harvest_on` (not before `start_date`), used by the fasting reminder before harvest. |
| `141` | `141_flock_placement.sql` | Adds `animal_groups.placed_age_days` (`0`–`1000`, default `0`), the age of a flock on its `placed_on` date (`132`), used by the flock age reminders. |
| `142` | `142_weaning_age.sql` | Adds nullable `species_profile_versions.weaning_age_days`, used by the post-weaning watch. |
| `143` | `143_pregnancy_checks.sql` | Adds the append-only `lvs_pregnancy_checks` table (written by `supervisor+` or `vet`), the nullable profile traits `dry_off_days_before_due`, `lactation_days` and `rebreed_after_days`, and new global cattle and goat profile versions with the mother-care traits empty. |
| `144` | `144_ration_stage_factors.sql` | Seeds the global `PLACEHOLDER` `fauna.ration@3` configuration: the `@2` thresholds plus `late_pregnancy_factor` and `lactation_factor`, both empty. No new tables. |
| `145` | `145_cycle_scorecards.sql` | Append-only per-cycle targets (`cycle_targets`) and saved scorecards (`cycle_scorecards`) for ponds, crop batches and flocks (manager-only direct read), and `animal_groups.closed_on` / `sold_weight_kg`. |
| `146` | `146_loss_signoff.sql` | Loss rules per organization (`loss_rules`), append-only `loss_reviews` and `loss_decisions`, voided pond corrections (`aqua_cohort_events.voided`), the `SPOILAGE_OUT` cold-lot movement, four photo subject types for loss records, and the way back for a tagged animal whose death was rejected ([§2.65](#s-2-65)). |
| `147` | `147_commodity_reference_prices.sql` | Government reference prices: append-only `commodity_reference_prices`, the run log `commodity_feed_sync_runs`, the view `current_commodity_reference_prices` (all global and read-only for API callers), and `farms.province_code` ([§2.67](#s-2-67)). |
| `148` | `148_parasite_control.sql` | Livestock Parasite Control V1: append-only `lvs_parasite_schedules` and `lvs_parasite_cue_events` with `forbid_mutation()` triggers and `vet` + `livestock` RLS policies ([§2.68](#s-2-68)). |
| `149` | `149_parasite_control_v2.sql` | Livestock Parasite Control V2: adds optional post-paddock-move and seasonal window trigger columns to `lvs_parasite_schedules`, index `ix_lvs_grazing_farm_group_entered`, and read-only `lvs_grazing_spec_sel` policy for active `vet` specialists with `livestock` scope ([§2.68](#s-2-68)). |
| `150` | `150_org_nutrient_item_mappings.sql` | Org-scoped `org_nutrient_item_mappings` table mapping each nutrient (`N`, `P`, `K`) to a preferred `inv_items` row with optional `sack_weight_kg`, read-only RLS for `field_operator+`, writes via `bumi_api`, ending with `call public.apply_api_policies();` ([§2.54](#s-2-54)). |
| `151` | `151_run_ref_animal_group.sql` | Adds `animal_group` to the allowed `run_input_refs.ref_type` values, so a herd `costing.batch@1` run can be saved. |
| `154` | `154_biosecurity_gate_logs.sql` | Append-only farm gate and visitor log: `biosecurity_gate_logs` (check-in) and `biosecurity_gate_checkouts` (one departure per check-in), both blocking update and delete ([§2.72](#s-2-72)). |
| `155` | `155_rain_delay_tags.sql` | Nullable rain-delay metadata on `work_orders` (`delay_reason`, `delay_rainfall_mm`, `delayed_at`, `delayed_by`) and append-only `palm_harvest_rain_delays` event table for oil palm harvest rounds ([§2.73](#s-2-73)). |
| `156` | `156_asset_soft_retire.sql` | Non-destructive `is_active` and `retired_at` columns on `blocks`, `zones` (`retired_at` only), and `irrigation_lines`, plus partial index `ix_batches_planned_start` for scheduled auto-activation of `planned` crop batches ([§2.74](#s-2-74)). |
| `157` | `157_bioconversion_feed_stock.sql` | Substrate-feed stock draw: append-only `bioconversion_feed_stock_entries` (one outcome per event) and `bioconversion_feed_ledger_links` to the `inv_ledger` issue lines, SELECT-only RLS; runs `call public.apply_api_policies();`. |
| `158` | `158_retire_bioconversion_113.sql` | Makes the four `113` bioconversion tables read-only history: a statement trigger refuses every insert, update, and delete. |
| `159` | `159_access_change_log.sql` | Append-only `access_change_logs` of module switches and team, farm access and invitation changes, written only by triggers ([§2.4](#s-2-4)). |
| `160` | `160_cohort_lineage.sql` | Append-only `cohort_lineage_links` (parent and child cohort, `link` or `unlink`), view `current_cohort_lineage`, SELECT-only RLS; runs `call public.apply_api_policies();`. |
| `161` | `161_bee_colonies.sql` | Adds nullable `lvs_animals.parent_colony_id` (the hive a split came from) and append-only `colony_inspections`, readable by farm members and vets with livestock scope; runs `call public.apply_api_policies();`. |
| `162` | `162_strata.sql` | Adds nullable `batches.stratum` (`canopy`, `middle`, `ground`) with `subarea_key` consistency check and `uq_batches_id_farm`, nullable `harvest_reports.batch_id` FK to `batches(id, farm_id)`, and nullable `aqua_cohorts.water_layer` (`surface`, `midwater`, `bottom`) restricted to `polyculture`. |
| `163` | `163_forage_measurements.sql` | Append-only `forage_measurements` (grass per paddock) and `herd_forage_needs` (daily dry matter per head), nullable `blocks.min_residual_kg_dm_ha`, SELECT-only RLS for farm members and vets with livestock access; runs `call public.apply_api_policies();`. |
| `164` | `164_specialist_farm_reads.sql` | Row security policies, for the API database role only, that let `vet` and `agronomist` memberships read and record what the routes open to them allow. Reads and writes are limited by scope and membership period; rows they only lock (`farms`, `animal_groups`, `inv_lots`) cannot be changed; harvest alerts and harvest write-offs stay hidden. Also grants `current_lvs_care_cases`, which no role could read; runs `call public.apply_api_policies();`. |
| `167` | `167_scorecard_links_and_subjects.sql` | Adds nullable `aqua_cohort_id` and `animal_group_id` linkage on `crew_attendance` and `crew_piece_entries`, plus nullable `aqua_cohort_id`, `animal_group_id`, and `batch_id` on `equipment_logs`; recreates `current_crew_attendance` and `current_crew_piece_entries` views (`security_invoker = true`); extends `cycle_targets` and `cycle_scorecards` `subject_type` check constraints and RLS policies to support `hort_cycle`, `bioconversion_batch`, and `palm_block`; runs `call public.apply_api_policies();`. |
| `168` | `168_b2b_document_pack.sql` | Loading sheets, delivery notes, handover receipts, labor cost lines in the export batch, and operator read policies on sales orders; runs `call public.apply_api_policies();`. |
| `169` | `169_vaccination_animals_read_policy.sql` | Restores direct signed-in read access to `lvs_vaccination_animals`, following the parent vaccination's farm, role and scope rules. |

#### Local Development & Demo Seeds (`supabase/seed/` — Non-Production Only)

> [!CAUTION]
> **Never apply `supabase/seed/` to staging or production databases.** These `16` repeatable scripts (`ON CONFLICT DO NOTHING`) contain deterministic UUIDs, sample demo credentials, and public simulated device keys solely for local development and automated integration testing. Backend startup refuses demo seed state if a production profile guard is active.

| Seed File | Purpose (Local Dev / Scratch DB Only) |
|---|---|
| `001_v1_dev_seed.sql` | Demo organization, Farm ALPHA & BETA, demo users across all 4 roles, blocks, zones, batches, irrigation network, readings, and initial snapshots. |
| `002_iot_dev_seed.sql` | Simulated weather station, soil probes, and flow meters attached to Farm ALPHA zones and lines. |
| `003_gis_dev_seed.sql` | Sample UTM/WGS84 spatial hierarchy polygons and mapped farm boundaries. |
| `004_gis_hydraulics_seed.sql` | Sample spatial water source, hydraulic nodes, and pipe edges linked to Farm ALPHA's network. |
| `005_gis_terrain_seed.sql` | Sample Copernicus GLO-30 and DEMNAS terrain dataset metadata and zone terrain statistics. |
| `006_gis_satellite_seed.sql` | Sample Sentinel-2 L2A scene metadata and zone NDVI/NDRE/NDWI/EVI time series. |
| `007_h1_foundation_seed.sql` | Default `org_module_configs`, base UOM definitions, and starter warehouse catalog for the demo org. |
| `008_field_operations_seed.sql` | Bilingual field report templates and sample work orders on Farm ALPHA. |
| `009_core_operations_seed.sql` | Sample livestock pens and starter ruminant herds on Farm ALPHA. |
| `010_equipment_seed.sql` | Sample tractors, pumps, and facility records with hour-meter logs. |
| `011_iot_devices_seed.sql` | Sample tanks, cold rooms, warehouse attachments, and multi-channel simulated sensors. |
| `012_gps_iot_devices_seed.sql` | Simulated livestock GPS collars, tractor trackers, and paddock geofence tracks. |
| `013_soil_npk_seed.sql` | Sample block fertilizer entries, organic nutrient credits, and seasonal nutrient plans. |
| `014_fauna_ration_seed.sql` | Sample ration plans, feed warehouse lots, and animal weighing series for `fauna.ration@1`. |
| `015_mixed_pilot_test_seed.sql` | Mixed integrated farm test data seeder for local development and scratch PostGIS databases. |
| `099_full_demo_dev_seed.sql` | Catch-all idempotent local dev seed supplementing `001`–`015` for newer domain tables, including sample *kemitraan* (*inti–plasma* block and *gaduhan* herd) counterparties, agreements, input advances, returns/offspring splits, management settlements, 12 upcoming hours of Farm ALPHA `weather_hourly_forecasts`, and a cattle loss rule with one death waiting for sign-off and one approved. |

**Local Scratch Database & OpenAPI Contract Tooling:**
- `scripts/scratch-db.sh` provisions an ephemeral Docker `postgis/postgis:16-3.4` container, applies all files in `supabase/migrations/` in numeric order, and optionally loads `supabase/seed/*.sql` for local development or integration testing.
- `docs/api/openapi.json` stores the checked-in OpenAPI 3.0 specification for all `/api/v1` endpoints. Launching the backend with `BUMI_API_DOCS=true` serves `/v3/api-docs` and `/swagger-ui.html`; `OpenApiTest` and `ContractTest` enforce route and DTO alignment between Java controllers and TypeScript clients.

---

<a id="s-2"></a>

## 2. Features

Every capability below reflects the live state of `main`, grouped into 10 functional domains (`§2.1`–`§2.72`). Each section begins with a plain-English summary followed by a single expandable technical reference covering database objects, invariants, API routes, and client surfaces.

| Domain | Sections | Focus |
|---|---|---|
| [**1. Foundation, Tenancy, Access & Setup**](#domain-1) | [§2.1](#s-2-1)–[§2.4](#s-2-4), [§2.71](#s-2-71) | Auth proxy, roles, scopes, module switches, setup wizard, team/invites, settings, profiles, audit log, OpenAPI |
| [**2. Core Calculation Platform & Alerts**](#domain-2) | [§2.5](#s-2-5)–[§2.8](#s-2-8), [§2.49](#s-2-49) | Pure engine, Trace v2, config resolution, job queue, late-data cascades, alerts, playbooks, shift handover |
| [**3. Telemetry, Weather, IoT & Geospatial**](#domain-3) | [§2.9](#s-2-9)–[§2.16](#s-2-16) | 19 device types, ingest, sensor trust, MQTT bridge, simulator, weather, PostGIS map, terrain, satellite, Fire Watch, GPS |
| [**4. Land, Water & Crops**](#domain-4) | [§2.17](#s-2-17)–[§2.22](#s-2-22) | Water balance `@1`/`@2`, irrigation planner, hydraulics, salinity, agronomy (`GDD`/`VPD`/risk/yield), NPK, PHI, oil palm, hydroponics |
| [**5. Livestock & Animal Health**](#domain-5) | [§2.23](#s-2-23)–[§2.26](#s-2-26), [§2.47](#s-2-47), [§2.68](#s-2-68) | Herds, breeding, weights, dated species profiles, THI/stocking/ration, feeding stock, vet/PHI, vaccination, parasite control cues, movement trips, Qurban, feed nutrients and feed mill |
| [**6. Aquaculture**](#domain-6) | [§2.27](#s-2-27)–[§2.29](#s-2-29), [§2.66](#s-2-66) | Water units, polyculture cohorts, profile limits, probes, Emerson `NH3-N`, alerts, feed from stock, `aqua.growth@1`, harvest grades, FCR |
| [**7. Post-Production, Cold Chain & Commerce**](#domain-7) | [§2.30](#s-2-30)–[§2.33](#s-2-33), [§2.83](#s-2-83) | Trace lots, lot holds, bulk storage, grading, processing mass balance, CoA/recall, `meat.carcass@1`, `cold.*@1`, B2B commerce & CSV export |
| [**8. Operations, Inventory, Equipment, Circular & Finance**](#domain-8) | [§2.34](#s-2-34)–[§2.38](#s-2-38), [§2.63](#s-2-63), [§2.64](#s-2-64), [§2.65](#s-2-65), [§2.67](#s-2-67) | Work orders, photos, QR/NFC labels, equipment, crews/piecework, FEFO inventory, manure/biogas, fertilizer/compost, budgets & `costing.batch@1`, biological care cues, sign-off of costly losses |
| [**9. Web App Guide**](#domain-9) | [§2.39](#s-2-39)–[§2.40](#s-2-40) | Complete 39-view `menuRegistry.ts` reference across 6 groups, design tokens, EN/ID localization, lazy loading, Error Boundary |
| [**10. Mobile App Guide**](#domain-10) | [§2.41](#s-2-41)–[§2.43](#s-2-43) | 34 screens & 30 offline mutation types, alert detail & supervisor tools, Shift PIN + biometrics, user-isolated sync queue, offline Field Coach & 60-second drills |

---

<a id="domain-1"></a>

### Domain 1 — Foundation, Tenancy, Access & Setup

<a id="s-2-1"></a>

#### §2.1 Multi-Tenant Organizations, Farms, Authentication & RBAC

Every user signs in through the backend auth proxy (`/api/v1/auth/*`, which issues and refreshes Supabase JWTs validated by JWKS or HS256 secret so neither web nor mobile clients hold Supabase URLs or keys) and operates strictly inside their assigned organizations and farms. Access is enforced twice: first in Java (`FarmAccessGuard`) by intersecting role hierarchy, farm membership scopes, and active module switches, and second in PostgreSQL via Row-Level Security policies and the restricted `bumi_api` database role.

<details><summary>Technical detail</summary>

- **Tables & security objects:** `organizations`, `organization_memberships`, `farms` (with IANA `timezone` and UTM `srid`), `farm_memberships` (`role`, `scopes` constrained by `ck_fm_scopes`, `revoked_at`), `user_profiles`, `api_idempotency_keys`, and non-superuser PostgreSQL role `bumi_api` managed by `apply_api_policies()` (`001`, `009`, `026`, `048`, `071`, `082`, `083`, `087`).
- **Rules & invariants:**
  - Ranked ladder roles: `field_operator < supervisor < manager < owner`. Organization `owner` membership implicitly grants owner privileges across every farm in that organization.
- Parallel specialist roles (`vet`, `agronomist`, `role_rank = 0`) are assignable only on `farm_memberships` (with optional `expires_at` timestamp). They never satisfy generic `minRole >= field_operator` or `minRole >= supervisor` checks and are authorized only on explicit specialist-enabled endpoints and RLS policies with matching domain scopes (`livestock` for `vet`, `crop`/`water`/`sensors` for `agronomist`).
- Row security gives a specialist no ladder rank, so each farm table that a specialist route touches needs its own policy (`123`, `164`). A table without a `SELECT` policy returns no rows and no error, a refused insert fails the request, and `select ... for update` returns nothing unless an update policy also covers the row. A new specialist route needs these for every farm table it uses; `SpecialistRowSecurityTest` and `SpecialistWriteRowSecurityTest` cover the existing ones.
  - Twelve scope tokens (`all`, `water`, `sensors`, `map`, `crop`, `livestock`, `aquaculture`, `field_ops`, `inventory`, `equipment`, `post_production`, `commerce`). New tokens never auto-append to explicit member scope arrays.
  - `RateLimitFilter` enforces in-memory token buckets (`600 req/min` per authenticated user; `120 req/min` per IoT device key).
  - `IdempotencyService.execute` claims `(farm_id, idempotency_key)` atomically inside the business transaction; reusing a key with a different payload returns `409 Conflict` (`IDEMPOTENCY_KEY_REUSED`).
- **API routes:** `/api/v1/auth/{login,refresh,logout}` and `/api/v1/auth/otp/{request,verify}` (`AuthController`, `§2.53`), `/api/v1/me` and `/api/v1/farms` (`ApiController`).
- **Web & mobile surfaces:** Web login screen, farm selector in `AppShell.tsx`, and mobile `LoginScreen` routing all authentication traffic exclusively through the Spring Boot API.

</details>

<a id="s-2-2"></a>

#### §2.2 Organization Module Switches, Team Memberships & Invites

Organization owners control which domain modules are active for their company and manage team memberships, per-farm role assignments, 12-token scope permissions, soft access revocation, and email invitations from dedicated administration screens.

<details><summary>Technical detail</summary>

- **Tables:** `org_module_configs` (`organization_id`, `module_key`, `enabled`, `updated_by`), `organization_memberships` (`revoked_at`), `farm_memberships` (`scopes`, `revoked_at`), `org_member_invites` (`009`, `071`, `083`).
- **Rules & invariants:**
  - Eleven module keys: `crop_plantation`, `horticulture_hydroponics`, `livestock`, `water_iot`, `field_ops`, `inventory`, `health_biosecurity` (default `true`), plus opt-in `post_production`, `commerce_b2b`, and `aquaculture` (default `false`), and `ag_business` (default `true`).
  - Revoking a member stamps `revoked_at` (preserving historical `created_by` / `recorded_by` audit foreign keys) while immediately blocking API and RLS access. Owners cannot revoke the last active owner of an organization.
- **API routes:** `GET` / `PUT /api/v1/organizations/{organizationId}/modules` (`OrgModuleController`); `GET /api/v1/organizations/{organizationId}/team`, `POST .../invites`, `DELETE .../invites/{inviteId}`, `PUT .../members/{userId}`, `POST .../members/{userId}/revoke` (`OrgTeamController`); farm scope updates via `MemberController`.
- **Web surfaces:** Owner-only **Modules** (`ModulesPanel.tsx`) and **Team** (`TeamPanel.tsx`) views under the **Company** navigation group, mirrored client-side by `menuRegistry.ts`.

</details>

<a id="s-2-3"></a>

#### §2.3 Setup Wizard & Master-Data Provisioning

New farms can be provisioned end-to-end through the browser without running manual SQL. Users redeem a setup code or select an organization to create farms, blocks, soil or hydroponic zones, starter crop batches, and operational water networks (pumps, manifolds, and irrigation lines) guided by a live readiness checklist.

<details><summary>Technical detail</summary>

- **Tables:** `setup_codes`, `farms`, `blocks`, `zones`, `batches`, `pumps`, `manifolds`, `irrigation_lines`, `pump_manifold_links`, `manifold_line_links`, `zone_irrigation_lines` (`001`, `054`).
- **Rules & invariants:**
  - Platform operators can mint single-use `setup_codes` tokens or provision organizations via `/api/v1/admin/bootstrap/{setup-codes,organizations}` gated by constant-time verification of `X-Bumi-Bootstrap-Key` (`BUMI_BOOTSTRAP_KEY`), failing closed (`503` when unset, `403` on mismatch).
  - Creating a farm automatically seeds its default PostGIS `spatial_layers` (`005`) and organization module rows (`071`).
  - Hydroponic/soilless zones allow `soil_profile_version_id IS NULL` (`074`), whereas field soil zones require an active soil profile version.
  - Setup endpoints validate timezone strings, positive areas/flow rates, and duplicate codes (`422 Unprocessable Entity` via `SetupException`).
- **API routes:** `POST /api/v1/admin/bootstrap/setup-codes` and `POST /api/v1/admin/bootstrap/organizations` (`AdminBootstrapController`); `POST /api/v1/setup-codes/redeem`, `POST /api/v1/organizations/{organizationId}/farms`, `GET /api/v1/farms/{farmId}/setup-progress`, `GET /api/v1/farms/{farmId}/setup-options`, and `POST /api/v1/farms/{farmId}/{blocks,zones,crop-batches,water-lines}` (`SetupController`).
- **Web surfaces:** **Setup** view (`SetupPanel.tsx`) and dashboard getting-started checklist card (`GettingStarted.tsx`).

</details>

<a id="s-2-4"></a>

#### §2.4 Organization Settings, Versioned Profiles, Audit Log & OpenAPI

Managers can inspect and schedule effective-dated calculation thresholds, clone global biological or soil templates into private organization-owned profile versions, configure organization defaults, and review a unified farm audit trail. A complete OpenAPI 3.0 contract documents all `/api/v1` routes.

<details><summary>Technical detail</summary>

- **Tables:** `org_settings`, `calc_config_versions` (including `revision` and `supersedes_id` for same-start-date corrections), `crop_profiles` / `crop_profile_versions`, `soil_profiles` / `soil_profile_versions`, `species_profiles` / `species_profile_versions`, `aqua_profiles` / `aqua_profile_versions`, `product_profiles` / `product_profile_versions`, `uom_definitions` (`001`, `002`, `053`, `071`, `074`, `084`, `085`, `086`, `092`, `109`).
- **Rules & invariants:**
  - Every `*_profile_versions` and `calc_config_versions` row is immutable (`forbid_mutation()`) and exposes a generated `is_placeholder` boolean (`notes ILIKE '%PLACEHOLDER%'`).
  - Publishing a `calc_config_versions` row on an already-used `(module, organization_id, effective_from)` auto-increments `revision` and records `supersedes_id` pointing to the prior row (`CalcConfigService`); `ConfigResolver` orders deterministically by `effective_from desc, organization_id nulls last, revision desc, created_at desc, id desc` so past runs retain exact `calc_config_version_id` provenance.
  - `ApiExceptionHandler` and `ConflictException` emit stable `UPPER_SNAKE_CASE` `code` fields on all `409`/`422` refusals (including `CONFLICT`, `DUPLICATE_CODE`, `VALIDATION_ERROR`, `INSUFFICIENT_STOCK`, `LOT_HELD`, `PHI_HOLD_ACTIVE`, `WITHDRAWAL_HOLD_ACTIVE`, and `INVALID_STATE_TRANSITION`), translated client-side via `apiError.*` keys in `frontend/src/i18n/{en,id}.ts`.
  - Organization clones set `organization_id` to the tenant UUID and enforce private tenant RLS so competitors never see custom breeding, palm age-band, or water-limit parameters.
  - `AuditLogService` unions the history tables into one read-only stream for a farm: alert, fertilizer and stock movements, lot holds, pond profile changes, loss decisions, calculation runs, irrigation plan approvals, rejections and cancellations, and module and team changes (`access_change_logs`, migration `159`, filled by triggers on the module and membership tables). Organization-wide entries show on every farm of that organization; farm access entries show on that farm only.
- **API routes:** `/api/v1/organizations/{organizationId}/settings` and `/api/v1/organizations/{organizationId}/calc-configs` (`CalcConfigController`); `/api/v1/organizations/{organizationId}/profiles/*` (`OrgProfileController`); `GET /api/v1/reference/lists` (`ReferenceController`); `GET /api/v1/farms/{farmId}/audit-log` (`AuditLogController`); `/actuator/health` (`liveness`/`readiness` probes, unauthenticated `status` only); `/v3/api-docs` when `BUMI_API_DOCS=true`.
- **Web surfaces:** Manager+ **Settings** (including `"Correction rev. N"` badges and same-date superseding hints), **Profiles**, and **Audit log** views under **Company**, plus `UnconfirmedNotice` banners whenever a calculation cites a placeholder version.

</details>

---

<a id="s-2-53"></a>

#### §2.53 Phone (SMS) Sign-In & Display Names

Crew members can sign in on web and mobile with a 6-digit code sent to their phone, as an alternative to email and password. Everyone can edit their own display name. Only accounts that already exist can use SMS sign-in.

<details><summary>Technical detail</summary>

- **SMS sign-in (`AuthController`):** `POST /api/v1/auth/otp/request` takes `{phone}` and `POST /api/v1/auth/otp/verify` takes `{phone, token}`. Numbers are normalized to E.164, reading a leading `0` or `62` as Indonesia. Supabase is called with `create_user: false`, and `verify` returns the same session shape as `login`. Both routes answer `503` when `SUPABASE_URL` or `SUPABASE_ANON_KEY` is blank.
- **No account disclosure:** `request` always answers `202` and does not wait for Supabase, so neither status nor timing shows whether a number is registered. Phone numbers, codes and tokens are not logged.
- **Limits (`OtpThrottle`):** in each 15-minute window, `request` allows 3 calls per phone and 10 per IP address, and `verify` allows 5 per phone and 20 per IP address. Refusals answer `429` with `Retry-After`.
- **Display name:** `PATCH /api/v1/me/profile` changes only the caller's own `user_profiles.display_name` (1 to 80 characters, no control characters, `422 VALIDATION_ERROR` otherwise). `GET /api/v1/me/bootstrap` returns `displayName`. Sign-in fills the name only when none is stored, so an edited name is kept.
- **Clients:** web offers an Email or Phone (SMS) switch on the login screen and a display-name dialog in the sidebar footer. Mobile offers the same switch on `LoginScreen` and a display-name card on `ProfileScreen`, which is disabled offline and shows the last known name. SMS sign-in leads into the same farm sync and Shift PIN flow as password sign-in.

</details>

---

<a id="domain-2"></a>

### Domain 2 — Core Calculation Platform & Alerts

<a id="s-2-5"></a>

#### §2.5 Versioned Calculation Engine, Provenance & Trace v2

All 27 scientific, hydraulic, biological, cold-chain, circular, and costing models run through a single pure execution pipeline. Every run resolves the profile and configuration versions effective on the target farm date, records exact input row references, and stores a step-by-step Trace v2 explanation with units, inputs, formulas, flags, and completeness metadata.

<details><summary>Technical detail</summary>

- **Tables:** `calculation_runs` (with `supersedes_run_id` chain verified by `check_run_supersedes`), `calculation_results` (`outputs jsonb`, `trace jsonb`, `flags text[]`, `status` in `accepted | incomplete | failed`), `run_input_refs` (`ref_type` widened across `001`–`096`), `water_balance_snapshots` (`001`, `002`, `053`, `096`).
- **Rules & invariants:**
  - `ModuleRegistry` registers 27 descriptors across 12 subject types: `zone`, `batch`, `hort_cycle`, `irrigation_line`, `farm`, `device`, `herd_pen`, `herd`, `truck_load`, `water_unit`, `aqua_cohort`, `lot`, `cold_room`, and `fertilizer_batch`.
  - Concurrent runs for the same subject and date serialize via PostgreSQL transaction advisory locks (`LockMapper`).
  - `ModuleRunRecorder.sameSemanticResult(...)` compares scheduled intraday runs (including `telemetry.dewpoint@1` and repeated `incomplete` runs) against the latest stored run for the same `(module_key, module_version, subject_type, subject_id, period_start, calc_config_version_id)` ignoring clock-only fields; identical runs skip writing duplicate rows while keeping `Outcome(null, "unchanged", false, null)`.
  - Zero-vs-missing enforcement: missing required inputs skip dependent `FormulaStep` nodes (`c.skipV2(...)`) and mark the run `incomplete` with explicit missing keys rather than substituting `0`.
- **API routes:** `POST /api/v1/farms/{farmId}/runs` (requires `supervisor+` and `Idempotency-Key`), `GET /api/v1/farms/{farmId}/runs/{runId}` (`ApiController`), plus domain-specific `.../run` and analysis endpoints.
- **Web surfaces:** Reusable `TraceDrawer.tsx` accessible from zone cards, agronomy/hydroponic cards, cold-chain panels, compost analysis, and batch costing views, displaying formula steps, cited input IDs, estimated-input badges, and placeholder warnings.

</details>

<a id="s-2-6"></a>

#### §2.6 Background Job Queue, Late-Data Detection & Recalculation Cascades

When backdated readings, delayed sensor packets, or retroactive profile assignments arrive for an already-calculated day, the platform automatically enqueues recalculation jobs and cascades changes forward day-by-day so downstream balances stay consistent without human intervention.

<details><summary>Technical detail</summary>

- **Tables:** `calc_jobs` (`status` in `queued | running | succeeded | failed`, `reason` in `nightly | manual | late_data | cascade | dependency`, `lease_until`, `attempts`), `domain_events_outbox`, `domain_event_consumptions` (`002`, `009`, `028`).
- **Rules & invariants:**
  - Twenty-two `@Scheduled` methods run on a dedicated 22-thread scheduler pool (`JobWorker` every `30 s` with `PT15M` orphan lease recovery, `NightlyScheduler`, `FieldModuleScheduler`, `TelemetryAnalyticsScheduler`, `FaunaScheduler`, `AggregationService`, `WeatherSyncWorker` ×2, `FireSyncWorker` ×2, `TerrainWorker`, `SatelliteWorker`, `PaddockAlarmService`, `OutboxDispatcher`, `DeliveryWorker`, `FertilizerExpiryAlerts`, `NutrientPlanAlerts`, `BiogasOutputAlerts`, `VaccinationAlerts`, `AttachmentCleanup`, `TelemetryRetentionWorker`, `OrgDigestScheduler`). `TerrainWorker` and `SatelliteWorker` dispatch heavy DEM/Sentinel raster work onto a dedicated bounded `gisRasterExecutor` pool (`core=1`, `max=2`, `queue=16`, `AbortPolicy`, `gis-raster-` threads, configurable via `bumi.gis.raster-executor.*`) with overlapping-poll guards so saturated raster work never stalls the core scheduler pool; claim/attempt persistence and failure recording stay decoupled in separate `REQUIRES_NEW` transactions so uncaught job failures roll back only job work while preserving `attempt_count`.
  - `CascadePlanner` enqueues same-subject dependent modules on accepted output changes and chains next-day `cascade` jobs up to `bumi.jobs.max-cascade-days` (`60` days). When an accepted, changed `water_balance@2` (`zone`) run finishes, `CascadeService` also queries active `batches` on that date (`status = 'active'`, `start_date <= date`, `end_date is null or end_date > date`) and enqueues cross-subject `flora.yield@1` (`batch`, `dependency`) jobs; `water_balance@1` runs never enqueue `flora.yield@1`.
- **API routes:** `GET /api/v1/farms/{farmId}/jobs` (`ApiController`).
- **Web surfaces:** Job queue status indicators and recalculation triggers across **Zones**, **Settings**, and domain analytics cards.

</details>

<a id="s-2-7"></a>

#### §2.7 Alert Lifecycle, Bilingual Playbooks & Notifications

Calculation flags, limit breaches, compliance conflicts, and geofence alarms open structured alerts with severity levels, deduplicated lifecycles, immutable transition histories, bilingual advisory playbooks, and in-app/push notification delivery.

<details><summary>Technical detail</summary>

- **Tables:** `anomaly_alerts` (nullable `zone_id` for farm-, pen-, unit-, lot-, or device-scoped alerts; `severity` in `INFO | WARNING | CRITICAL`; `status` in `OPEN | ACKNOWLEDGED | RESOLVED`), `alert_transitions` (`forbid_mutation()`), `notifications`, `push_tokens` (`001`, `020`, `050`).
- **Rules & invariants:**
  - Identical active alert keys on the same subject deduplicate or escalate severity rather than spamming duplicate open alerts; recovery runs auto-resolve open condition alerts and append an `alert_transitions` row.
  - Alert titles, descriptions, and structured operator playbooks (*Likely causes*, *What to check in the field*, *Advisory next steps*) render dynamically in English and Bahasa Indonesia (`alertPlaybooks.ts`, `flag_explainers.dart`).
  - `DeliveryWorker` dispatches queued notifications via Firebase Cloud Messaging HTTP v1 when `BUMI_FCM_PROJECT` and `BUMI_FCM_CREDENTIALS` are configured.
- **API routes:** `GET /api/v1/farms/{farmId}/alerts` (offset-paginated with severity/status filters), `GET .../alerts/{alertId}/transitions`, `POST .../alerts/{alertId}/{acknowledge,resolve}` (`ApiController`); `/api/v1/notifications/*` (`NotificationController`).
- **Web & mobile surfaces:** Web **Alerts** view (`AlertsPanel.tsx`, `AlertHistory.tsx`, notification bell inbox) and mobile `AlertsScreen` with acknowledge/resolve actions that need a connection, and *"Why did this flag?"* expanders.

</details>

<a id="s-2-8"></a>

#### §2.8 Append-Only Shift Handover & Care Encyclopedia

Outgoing crews and supervisors record structured, immutable shift handover notes tied to a farm date and shift window, while operators on both web and mobile can consult an offline-capable bilingual Care Encyclopedia covering supported crops, soils, livestock species, and aquaculture commodities.

<details><summary>Technical detail</summary>

- **Tables:** `shift_handovers` (`organization_id`, `farm_id`, `handover_date`, `shift_code` in `morning | afternoon | night | general`, `summary`, `blockers`, `watch_items`, `created_by`, protected by `forbid_mutation()`, `086`).
- **Rules & invariants:**
  - Append-only: posted handover notes cannot be edited or deleted; follow-up clarifications are posted as new entries on the shift timeline.
  - The Care Encyclopedia (`careEncyclopedia.ts` on Web, `CareGuideScreen` on Mobile) presents non-diagnostic husbandry ranges, harvest/storage tips, and placeholder disclaimers in EN and ID without network dependency on mobile.
- **API routes:** `GET` / `POST /api/v1/farms/{farmId}/shift-handovers` (`ShiftHandoverController`).
- **Web & mobile surfaces:** Handover composer and recent shift feed on Web **Morning round** (`Morning`), **Field guide** (`Help`) under **Company**, and mobile `CareGuideScreen`.

</details>

---

<a id="s-2-49"></a>

#### §2.49 List Pagination, Total Counts & Server-Side Alert Search

Long lists now load page by page and report how many records match, and alerts can be searched and filtered on the server.

<details><summary>Technical detail</summary>

- **Envelope:** `PageResponse` (`items`, `limit`, `offset`, `totalCount`, `hasMore`) is returned when a request sends `paged=true`. Without it, routes keep returning a plain array and add `X-Total-Count`, `X-Limit`, `X-Offset` and `X-Has-More` headers. The default page size is 50 and the maximum is 200; the alert list keeps a default of 200.
- **Alert search:** the alert list accepts `q`, `status`, `severity`, `from` and `to`. Search text is matched with `ILIKE` on the alert code, message and zone, with wildcard characters escaped.
- **Covered lists:** alerts, harvests, palm harvests, field reports, plans, work orders, inputs and animals.
- **Web surfaces:** Alerts search and paging controls, plus paging on the field data, irrigation plan and operations pages.

</details>

<a id="s-2-76"></a>

#### §2.76 Cross-Engine Trait Profiles

One read-only API describes the biological profiles of the crop, livestock, aquaculture, and bioconversion engines with the same trait names. A trait an engine does not declare is reported as missing; nothing is guessed from a species or profile name.

<details>
<summary>Technical detail</summary>

- **API:** `GET /api/v1/farms/{farmId}/trait-profiles/{engine}?asOf=` (`TraitContractController`), engine `crop_plantation`, `livestock`, `aquaculture`, or `bioconversion_substrate`. It needs `field_operator` or above, the engine's farm scope, and the engine's organization module. There is no web or mobile screen.
- **Shape:** profile identity and `source` (`global` or `org`), `category`, `purpose`, `trackingMode`, `trackingUnit`, `capacityBasis`, `usesFeed`, `feedMode`, `harvestMode`, `outputTypes`, `enabledCalcModules`, and `missingTraits`.
- **Where traits come from:** livestock declares them on `species_profile_versions`; aquaculture declares `usesFeed` and `capacityBasis` (the stocking unit); bioconversion declares tracking unit, harvest mode, and output types; crop declares none of the shared traits.
- **Resolution:** global seeds and the organization's own copies are listed side by side, and a copy does not hide its source. The newest version is used, except for aquaculture, whose dated versions use the newest one in force on `asOf`. Values are limited by database constraints and by `OrgProfileService` checks when a profile is written.
- **Calculation modules:** each key in `enabledCalcModules` is resolved with `ConfigResolver` on `asOf`, so an organization override applies. A key with no configuration in force has a `null` module version.
- **Baseline for later hooks:** `ownership_mode` (blocks, animal groups, water units), `harvestMode`, colony and other non-head tracking units, and aquaculture capacity basis exist, and cohort lineage is described in [§2.77](#s-2-77). `stratum_key` does not exist yet, and capacity basis is not declared by the other engines. The planned follow-up order is colonies, forage capacity, then strata.

</details>

<a id="domain-3"></a>

### Domain 3 — Telemetry, Weather, IoT & Geospatial

<a id="s-2-9"></a>

#### §2.9 IoT Devices, Telemetry Ingestion & Aggregation

Farms register sensors, meters, and probes across 19 standardized device types, attach them to zones, lines, pumps, tanks, cold rooms, pens, warehouses, animals, equipment, biogas digesters, or aquaculture water units, and ingest high-frequency readings via per-device API keys into append-only storage with automated 15-minute and daily feature rollups.

<details><summary>Technical detail</summary>

- **Tables:** `device_types`, `device_type_versions`, `devices` (hashed device key, status, firmware, metadata), `device_attachments` (temporal place history with non-overlapping active intervals, `meter_role`, and nullable stationary pin columns `install_lat`, `install_lon`, `landmark_note` added in `166` so moving a sensor preserves historical pin intervals), `telemetry_readings` (`forbid_mutation()`, `quality` in `measured | missing`), `telemetry_features` (`15m` and `1d` rollups with `revision`), `aggregation_state`, `aggregation_requests`, `tanks`, `cold_rooms` (`003`, `018`, `030`, `079`, `166`).
- **Nineteen seeded device types** (monitoring and metering only; advisory-only, with no downward actuator commands in core flows, keeping `source = 'simulated'` distinct from live hardware and blank/missing values as `NULL` / `—`, never `0`):
  - `WEATHER_STATION`: rooftop or mast station logging ambient air temperature, humidity, wind, sunlight, and rain for evapotranspiration, condensation, and spray-window context ([§2.12](#s-2-12)).
  - `SOIL_PROBE`: buried root-zone probe tracking volumetric soil moisture (and EC/temperature where equipped) to check water-balance drift against modeled storage ([§2.10](#s-2-10)).
  - `FLOW_METER`: inline pipe meter measuring irrigation or line flow rate and total volume delivered to zones or blocks (pair with valves/sprinklers for observation only; no remote control).
  - `RAIN_GAUGE`: tipping-bucket or optical gauge measuring rainfall depth per interval to feed block/zone precipitation precedence and future rain-spell summaries.
  - `WATER_QUALITY`: pond, biofloc, or RAS probe tracking dissolved oxygen, pH, temperature, salinity, or ammonia limits to protect aquatic stock.
  - `PUMP_MONITOR`: clamp or controller sensor watching pump status, motor temperature, current draw, or run hours to spot dry-run, overload, or overheating risk.
  - `TANK_LEVEL`: ultrasonic or pressure sensor measuring liquid depth/volume in water, fertigation, or mixing tanks to flag low reserves or unexpected drops.
  - `WATER_METER`: cumulative supply or utility meter tracking total water extracted or distributed across a farm line or facility.
  - `COLD_ROOM_SENSOR`: probe guarding post-harvest cold-room temperature/humidity bands and door-open state to flag thermal excursions before spoilage.
  - `SILO_SENSOR`: bin or silo sensor watching bulk grain/feed temperature, humidity, or fill level to catch spoilage risk and restock timing early.
  - `PEN_CLIMATE`: barn or livestock-house sensor monitoring temperature, humidity, and air conditions (e.g., THI/heat-stress context) for housed animals.
  - `ANIMAL_SCALE`: walk-over or platform scale capturing livestock body-weight readings to track growth and feed conversion without manual re-keying.
  - `WIND_SENSOR`: anemometer measuring wind speed and direction to warn of spray drift or storm gusts on open blocks.
  - `SUNLIGHT_SENSOR`: pyranometer or solar-radiation sensor measuring light intensity for crop canopy growth and evapotranspiration context.
  - `FUEL_TANK`: level probe tracking diesel or fuel storage volume to compare tank drops against equipment logs and generator runs.
  - `EGG_COUNTER`: inline belt or nest sensor counting egg output per house or shift for flock productivity tracking.
  - `ANIMAL_COLLAR`: wearable GPS collar tracking individual livestock positions for grazing/paddock-exit alarms and trail history ([§2.16](#s-2-16)).
  - `TRACTOR_TRACKER`: cab/chassis GPS tracker recording tractor and vehicle routes to verify field passes, coverage, and work hours ([§2.16](#s-2-16)).
  - `BIOGAS_METER`: gas flow meter measuring digester methane/biogas output per interval in $\text{m}^3$; attaches only to a digester.
- **Rules & invariants:**
  - Out-of-range channel payloads are stored with `quality = 'missing'` and `reject_reason` rather than dropped silently; blank values never coerce to `0`.
  - `AggregationService` (every `5 min`) computes `min`, `max`, `mean`, `sum`, and `time_above` features; late packets trigger bumped feature revisions and downstream `late_data` calculation jobs.
  - `TelemetryRetentionWorker` runs nightly to purge raw `telemetry_readings` and `device_positions` older than `bumi.telemetry.retention-days` (default `180`, disabled when `<= 0`) in small `REQUIRES_NEW` batches using a session-local trigger gate (`bumi.telemetry_retention_purge = 'on'`), while keeping `UPDATE` and ad-hoc `DELETE` strictly forbidden (`097`).
  - The same nightly run removes technical rows older than `bumi.technical-rows.retention-days` (default `180`): `done` and `failed` `calc_jobs` (the latest finished job of each device stays), `api_idempotency_keys`, `published` outbox events with their consumption marks, and `sent`, `failed` or `expired` `notification_deliveries`. Pending work and failed outbox events stay. A table that reaches the nightly batch limit is logged as a warning.
  - The phone removes accepted records and uploaded photo entries older than 30 days when the app opens its database. Unsent, refused and conflicting entries stay.
- **API routes:** `POST /api/v1/ingest/telemetry` (`IngestController`, device-key authenticated); `/api/v1/farms/{farmId}/devices/*` (`DeviceController`, including `GET /api/v1/farms/{farmId}/devices/{id}/attachments` for full attachment history covering `active`, `ended`, and `cancelled` empty-range moves, and `PATCH /api/v1/farms/{farmId}/devices/{id}/pin` for updating active install GPS coordinates + landmark note), `/api/v1/farms/{farmId}/places/*` (`PlaceController`), `/api/v1/farms/{farmId}/sensors/*` (`SensorController`).
- **Web & mobile surfaces:** Web **Sensors** (`SensorsPage.tsx`, `SensorDrawer.tsx`) and **Devices** (`DevicesPanel.tsx`, `DeviceAdmin.tsx`, `DeviceDetailDrawer.tsx`) with direct `ANIMAL_COLLAR` (active animals) and `TRACTOR_TRACKER` (active non-retired tractor/vehicle equipment, respecting `409 EQUIPMENT_RETIRED`) attachment and a full attachment-history timeline/table preserving active, ended, and cancelled moves; mobile `SensorsScreen` and `SensorDetailScreen`.
- **Phone device health & commissioning:** `DeviceHealthScreen`, opened from the Sensors screen with the `water_iot` module and `sensors` scope, lists devices needing battery service first, then silent ones, then the rest, with battery voltage, days left and the simulated label. A saved copy more than three minutes old no longer shows "Reporting". `ScanTarget` parses `bumi://v1/device/{id}` and `DeviceCommissioningSheet` (`mobile/lib/features/sensors/device_commissioning_sheet.dart`) shows first-packet status (never counting `simulated` traffic as hardware-verified), `—` for missing readings/battery/pins, install GPS pin + landmark note, and quick offline-safe action triggers (**Log Reading**, **Log Battery Swap**, **Log Cleaning**).

</details>

<a id="s-2-10"></a>

#### §2.10 Sensor Trust, Dew Point, Soil Probe Bias & Device Health

Every 15 minutes, telemetry analytics evaluate device staleness and battery discharge runway, compute zone dew point and canopy condensation risk, and cross-check soil moisture probes against modeled water-balance storage to flag persistent calibration drift.

<details><summary>Technical detail</summary>

- **Calculation modules & tables:** `telemetry.health@1` (subject `device`), `telemetry.dewpoint@1` (subject `zone`), and `telemetry.residual@1` (subject `zone`), writing to `calculation_runs`, `calculation_results`, and `anomaly_alerts` (`015`).
- **Rules & invariants:**
  - `telemetry.health@1` flags `DEVICE_STALE` when elapsed minutes exceed `stale_after_min` and estimates remaining battery days via ordinary least squares when voltage slope $< 0$ over $\ge 24$ samples.
  - `telemetry.dewpoint@1` applies the Magnus formula ([§1.6.3](#s-1-6)) and raises condensation warnings when $T_{\text{min}} - T_d \le 1.0$ °C.
  - `telemetry.residual@1` flags `SENSOR_BIAS_SUSPECT` when mean probe-minus-model residual exceeds both $15\text{ mm}$ and $3 s / \sqrt{n}$.
- **API routes:** Exposed via `GET /api/v1/farms/{farmId}/devices/health` (`DeviceController`, including `batterySeries` and `batteryVMin` cutoff from `device_type_versions.battery`), `GET /api/v1/farms/{farmId}/zones/{zoneId}/telemetry-diagnostics` (`SensorController`, returning the latest `telemetry.dewpoint` and `telemetry.residual` series), and `ApiController` zone diagnostics.
- **Web surfaces:** Battery runway, staleness badges, and an expandable **Battery Discharge Chart** (`DiagnosticCharts.tsx`, plotting hourly voltage against `V_min` and showing `—` when `< 24` samples or non-negative slope) in `DeviceDetailDrawer.tsx`; **Condensation Risk Chart** (`T_min` vs. dew point `T_d`, highlighting hours where $T_{\text{min}} - T_d \le 1.0$ °C) and **Soil Probe Bias / Residual Chart** (measured vs. modeled water-balance closing storage plus daily residual with $\pm 15\text{ mm}$ threshold lines) inside `ZoneDiagnosticsCard.tsx`, linked directly from `CONDENSATION_RISK` and `SENSOR_BIAS_SUSPECT` alerts in `AlertsPanel.tsx`.

</details>

<a id="s-2-11"></a>

#### §2.11 MQTT Bridge & Multi-Domain Farm Simulator

An embedded or standalone Eclipse Paho MQTT bridge translates broker topics into authenticated HTTP batch ingest calls, while a deterministic multi-domain farm simulator replays CSV traces or generates realistic diurnal weather, soil, flow, cold-room, pen-climate, water-probe, and GPS collar streams for local testing.

<details><summary>Technical detail</summary>

- **Components:** `backend/.../mqtt/` (`MqttBridge`, `MqttBridgeMain`, per-device key lookup via `mqtt-keys.properties`), `backend/.../simulator/` (`SimulatorMain`, `CsvReplay`, `HttpIngestSink`, `simulator/farm/` continuous physics engine with `SimulatorState`), and the standalone dev-only interactive sandbox (`tools/iot-sandbox/` + `backend/.../sandbox/`).
- **Standalone dev-only IoT sandbox (`tools/iot-sandbox/` + `backend/.../sandbox/`):** Gated behind `@ConditionalOnProperty(name = "bumi.sandbox.enabled", havingValue = "true")` (default `false` in `application.yml`, returning `404` when disabled and excluded from `docs/api/openapi.json`), `SandboxController` exposes `/api/v1/farms/{farmId}/sandbox/{catalog,inject-telemetry,inject-position,evaluate}` (`FarmAccessGuard` `manager+` with `sensors` scope). `SandboxService` delegates to `IngestService.ingestWithSource` and `PositionIngestService.ingestWithSource` with `source = 'simulated'` (without mutating `devices` rows) and runs bounded synchronous evaluation (`AggregationService.runOnce` with 3 s budget, `PaddockAlarmService.evaluate`, and up to 15 passes / 5 s of `JobWorker.runOnce`). The standalone Vite + React + TypeScript app in `tools/iot-sandbox/` (port `5174`, proxying `/api` to `http://localhost:8080`, zero changes to `frontend/` or `mobile/`) covers all 19 device types across 7 domain tabs, Sandbox vs. Raw Device-Key ingest modes, an interactive SVG paddock geofence mini-map, global fault injection (24 h battery slope, stale/silent, impossible value `quality = 'missing'`, duplicate packet, `401` wrong device key), and a live system impact feed. See `tools/iot-sandbox/README.md` for local startup steps (`BUMI_SANDBOX_ENABLED=true` on `:8080`, main web on `:5173`, sandbox on `:5174`).
- **Rules & invariants:**
  - The MQTT bridge subscribes in one batch to `bumi/+/readings`, `bumi/+/positions`, `bumi/v1/+/readings`, and `bumi/v1/+/positions`, forwarding telemetry to `POST /api/v1/ingest` and GPS fixes to `POST /api/v1/ingest/positions`. It validates coordinate ranges (`|lat| <= 90`, `|lon| <= 180`), non-negative nullable `accuracyM` (missing stays `NULL`), required timestamps, and allowed `source` values (`iot_sensor` or `simulated`).
  - Per-message and per-device errors (malformed payloads, unknown device keys, unauthorized responses, unexpected sink exceptions) are isolated with structured per-device counters (`accepted`, `dropped`, `retried`, `failures`) and bounded exponential retries (default max 8 retries, capped at 60 s wait) so one bad device never drops the subscription or starves others.
  - All simulated payloads tag `source = 'simulated'` so safety-critical alert writers (such as aquaculture `WaterLimitAlerts` when configured to exclude simulated streams) and audit trails distinguish synthetic traffic from live `iot_sensor` hardware.
  - Opt-in simulator state persistence (`--state-file=<json>` with `--mode=live`) atomically snapshots and reloads battery voltage, tank levels, soil moisture, cold-room temperature, pump motor temperature, recipe drift, `nextSlot`, and last collar/tracker positions via temp-file writes, falling back cleanly to cold defaults when missing or corrupt.
  - The `--escape=SIM-COL-01` live-mode scenario schedules an arming window inside the 50 m paddock, a sustained exit past the 5 m margin, and a return back inside, keeping missing `accuracyM` values `NULL` through JSON serialization.
  - The MQTT bridge strictly consumes telemetry and position data and never publishes downward actuator commands (for example, it never switches sprinklers, irrigation valves, or pumps on or off; any future opt-in actuation stays strictly isolated under `§4.3`).
- **Interfaces:** CLI flags and Spring profiles in `backend/` (no public user-facing REST endpoints).

</details>

<a id="s-2-12"></a>

#### §2.12 Weather Forecasts & Automated Daily Weather Import

A background weather worker polls Open-Meteo using each farm's centroid coordinates and timezone to cache 7-day daily forecasts and backfill yesterday's rainfall, temperature, and reference evapotranspiration ($ET_0$) for zones lacking manual gauge or local weather-station measurements.

<details><summary>Technical detail</summary>

- **Tables:** `weather_forecasts`, `weather_hourly_forecasts` (`128`), `weather_sync_status`, `field_readings` (`source = 'weather_api'`, `025`), `device_attachments` (`'block'` target added in `108`).
- **Rules & invariants:**
  - Forecast sync runs every `PT6H` (configurable via `bumi.weather.forecast-interval`); actuals check runs every `15 min` and imports completed farm-local days shortly after midnight farm time.
  - **Hourly forecast sync:** `OpenMeteoWeatherProvider.fetchBundle` requests `precipitation`, `precipitation_probability`, and `wind_speed_10m` in the same HTTP call as the daily forecast, converts farm-local timestamps to UTC, keeps omitted/out-of-range values `NULL`, upserts hours within `[nowHour, nowHour + 48h]` into `weather_hourly_forecasts`, and prunes rows older than `24 h`.
  - **Rainfall precedence** (per zone, per farm-local date): zone `manual` reading > zone-attached `RAIN_GAUGE` / `WEATHER_STATION` daily total > block-attached `RAIN_GAUGE` daily total (deterministic mean of valid non-simulated per-device sums via `RainGaugeLookup`) > farm-centroid Open-Meteo `weather_api` fallback. When `AggregationService` writes or revises a daily `gauge_rain_mm` feature on a `block`, `RainGaugeLookup.applyBlockGaugeToZones` overrides `missing` or `weather_api` rainfall on active zones in that block (never overwriting `manual` or zone-level `iot_sensor` rainfall) and triggers `late_data` water-balance recalculation via `InputService.saveReading`.
  - **Daily `temp_min_c` & `rh_mean_pct` import:** `WeatherReadingMerger` merges Open-Meteo `temperature_2m_min` and `relative_humidity_2m_mean` field-by-field alongside `rainfall_mm`, `temp_max_c`, and `et0_mm`, filling only missing or earlier `weather_api` fields, preserving `NULL` for omitted provider values, and enforcing `temp_min_c <= temp_max_c`.
  - **Automatic multi-day outage backfill:** `WeatherBackfillPlanner` computes the missing completed farm-local range `[startDate, yesterday]` from `weather_sync_status.last_actuals_date`, clamped to `bumi.weather.backfill-max-days` (default `14`, multi-day backfill disabled when `<= 1`). `WeatherSyncService` fetches the missing window plus the 7-day forecast in one batched Open-Meteo `start_date`/`end_date` request, imports days chronologically with full gauge precedence, a day the provider lacks or one that fails is skipped (never stored as `0`) while later days still import, advances `last_actuals_date` only up to the first such gap so it is retried while it is inside the window, and leaves state untouched on HTTP timeout/5xx so the next run recovers the gap. Re-running on already-imported days is an idempotent no-op.
- **API routes:** `GET /api/v1/farms/{farmId}/weather/forecast`, `POST /api/v1/farms/{farmId}/weather/sync` (`WeatherController`), and `GET /api/v1/farms/{farmId}/sensors/rain-events?days=7&dryGapMinutes=60&includeSimulated=false` (`SensorController`, segmenting measurable `RAIN_GAUGE` / `WEATHER_STATION` intervals via `RainEventSegmenter` into `startedAt`, `endedAt`, `durationMin`, `totalMm`, `peakIntensityMmHr`, `source`, and `includesSimulated`, preserving `null` for missing intervals and excluding `simulated` rows by default).
- **Web & mobile surfaces:** 7-day weather strip and sync status banner on **Today** (`Dashboard`), **Morning round**, and **Forecasts & risk**, plus the offline mobile **Today** `WeatherStrip` (caching daily rows including `windMaxKmh` and hourly rows in SQLite `cached_weather_hourly`, schema version 6).
- **Spray & fertilizer timing badges:** `sprayAdvisoryDetail` / `sprayAdvisory` (`frontend/src/lib/sprayAdvisory.ts`) and `evaluateSprayAdvisory` (`mobile/lib/features/home/spray_advisory.dart`) derive *Good spray window*, *High wind drift risk*, and *Rain wash-off risk* from cached forecasts. When exact UTC hourly slots match the next 6 hours starting at the current hour (`hourly_6h`), wind flags any hour `>= 15 km/h`, wash-off flags cumulative rain `>= 1 mm` or any hour `>= 60%` chance, and a good window requires all 6 slots complete, calm, dry, and under `40%` rain chance. When no hourly slot matches (absent or stale hourly cache), evaluation falls back to farm-local today and tomorrow (`daily`), matching by `date` (never array position). Missing wind, rain, or probability values are never treated as calm or dry, so gaps can only withhold the good badge. Shown on web **Today** (inside the forecast card), **Crops**, and **Fertilizer**, and on mobile **Today** inside `WeatherStrip` (bilingual EN/ID, showing the hourly or daily advisory note). Thresholds are `PLACEHOLDER` guidance (`SPRAY_LIMITS` / `SprayLimits`), advisory only.

</details>

<a id="s-2-13"></a>

#### §2.13 PostGIS Spatial Foundation, Multi-Format Import/Export & Interactive Map

Farms maintain versioned, projected geospatial boundaries for estates, divisions, blocks, zones, paddocks, ponds, buildings, and explicit hydraulic pipe topologies, viewable and editable in an interactive MapLibre workspace with pure-Java import and export across four industry GIS formats.

<details><summary>Technical detail</summary>

- **Tables:** `spatial_hierarchy_nodes`, `spatial_assets`, `spatial_imports`, `spatial_feature_versions` (immutable geometry history), `spatial_layers`, `water_sources`, `hydraulic_nodes`, `hydraulic_edges` (`004`, `005`, `006`, `028`, `124`).
- **Rules & invariants:**
  - Geometries store in WGS84 (`EPSG:4326`) and compute metric areas/lengths in the farm's local UTM SRID (`farms.srid`, e.g., `EPSG:32748`–`32750`), flagging discrepancies $> 2\%$ against declared operational area.
  - Pure-Java parsers and writers support **GeoJSON**, **KML**, **Shapefile (`.zip`)**, and **GeoPackage (`.gpkg`)** with CRS validation, topology self-intersection checks, and preview-before-commit staging.
  - Hydraulic network topology connects water sources through junctions/valves/manifolds (`hydraulic_nodes`) and directional pipe segments (`hydraulic_edges`) independently of mere polygon adjacency.
- **API routes:** 47 endpoints under `/api/v1/farms/{farmId}/gis/*` (`GisController`, gated by `map` scope).
- **Web & mobile surfaces:** Web **Map** view (`FarmMapView.tsx` orchestrating `MapToolbar.tsx`, `MapLayerPanel.tsx`, `MapDrawer.tsx`, `FeatureInspector.tsx`, `MeasureDrawToolbar.tsx`, `TrackerCard.tsx`, `ImportWizardModal.tsx`, `WaterNetworkPanel.tsx`, `waterNetworkGeoJson.ts`, `mapLayers.ts`, `useFarmMapData.ts`, `useFarmMapOverlays.ts`, `useMapDrawMeasure.ts`, and `useTrackerLayer.ts`, plus domain panels for hydraulics, water-network topology editing, terrain, satellite, and digital twin) and mobile `FarmMapScreen` (cached zone polygons, GPS location pin, and one pin per zone for its open alerts and work orders). A pin carries the number of items and the colour of the worst one, and opens a list of them. Field operators see only their own and unassigned work orders; supervisors and above see all. Items with no zone or no zone shape are counted on the zone list instead of being placed.

</details>

<a id="s-2-14"></a>

#### §2.14 Terrain Analysis, Satellite Indices, Digital Twin & Farm Benchmark

Background geospatial workers derive per-zone elevation, slope, aspect, and Topographic Wetness Index ($TWI$) from uploaded Digital Elevation Models and compute vegetation indices ($NDVI$, $NDWI$, $EVI$) from Sentinel-2 scenes, feeding a per-zone Digital Twin inspector, stored history selectors inside **Map**, and a single-query multi-farm benchmark and trend view with CSV export.

<details><summary>Technical detail</summary>

- **Tables:** `terrain_datasets`, `spatial_processing_runs`, `zone_terrain_stats`, `satellite_observations`, `vegetation_index_results` (`007`, `008`).
- **Rules & invariants:**
  - Source DEM rasters (Copernicus GLO-30, Indonesian DEMNAS, or drone GeoTIFFs) stay strictly separated from derived `zone_terrain_stats` (`TWI` clamped at $\beta \ge 0.005\text{ rad}$, [§1.6.3](#s-1-6)). **Map** exposes a DEM dataset/run version selector backed by stored `spatial_processing_runs` (`runId` query parameter) without recalculating terrain metrics in the browser.
  - Sentinel-2 L2A stored index rows expose $NDVI$, $NDWI$, and $EVI$ (`NDRE` is not stored in the current schema) alongside capture date and cloud-cover metadata; heavily clouded, missing, or out-of-footprint zones display explicit skipped/incomplete badges and em dashes (`—`), never `0`.
  - Multi-farm benchmark (`FarmBenchmarkService`, `FarmBenchmarkDao`) uses set-based PostgreSQL CTEs and `GROUP BY farm_id` (`ANY(?::uuid[])`) to execute in constant database round-trips across all farms accessible to the caller (including estates with $> 25$ farms), normalizing active alerts per 100 mapped hectares, stressed-zone share, sensor staleness, and water-balance completeness while keeping zero-denominator values `NULL`.
  - All web header and view photography is bundled locally under `frontend/src/assets/` with zero runtime dependency on external stock image URLs.
- **API routes:** Terrain, satellite, and digital-twin endpoints on `GisController`; `GET /api/v1/farms/benchmark` and `GET /api/v1/farms/benchmark/trends?granularity=weekly|seasonal&weeks=12` (`FarmBenchmarkController`).
- **Phone comparison:** `FarmCompareScreen`, opened from Profile by a supervisor or above with more than one farm, shows one card per farm, ordered by name: open alerts, alerts per 100 ha, zones short of water, sensors not reporting and water data completeness. Missing figures show a dash. The last answer is kept for use without a connection.
- **Web surfaces:** Zone Digital Twin drawer and terrain/satellite history panels inside **Map** (`TerrainIntelligencePanel.tsx`, `SatelliteIntelligencePanel.tsx`), and **Zone comparison** (`Compare`) view under **Land & water** hosting `FarmBenchmarkPanel.tsx` with a **Weekly / Seasonal** trend toggle, Recharts trend chart, and RFC 4180 formula-injection-safe CSV export (`benchmarkCsv.ts`).

</details>

<a id="s-2-15"></a>

#### §2.15 Fire Watch & Canadian FWI Danger Rating

Fire Watch combines daily rainfall tracking, full Canadian Forest Fire Weather Index ($FWI$) calculations, optional NASA FIRMS satellite thermal hotspot polling, configurable geofence radii, and offline-capable mobile fire patrols with fixed checkpoint verification.

<details><summary>Technical detail</summary>

- **Tables:** `fire_settings`, `fire_rain_days`, `fire_weather_days` (`ffmc`, `dmc`, `dc`, `isi`, `bui`, `fwi`, `danger_class`), `fire_hotspots`, `fire_sync_status`, `fire_patrol_points`, `fire_patrols`, `fire_patrol_stops` (`034`, `049`, `051`, `052`).
- **Rules & invariants:**
  - Missing midday temperature, relative humidity, wind speed, or rainfall keeps `fire_weather_days` incomplete rather than assuming zero wind or rain.
  - When `BUMI_FIRMS_MAP_KEY` is configured, `FireSyncWorker` polls NASA FIRMS within the organization's `fire_settings` buffer radius around mapped farm geometry and raises high-priority alerts on nearby thermal anomalies.
  - Field patrol stops record GPS coordinates, optional `fire_patrol_point_id`, status (`clear | smoke | hotspot_confirmed`), and photo evidence; patrol "stops" are inspection checkpoints, never hardware actuators.
- **API routes:** 13 endpoints under `/api/v1/farms/{farmId}/fire/*` (`FireController`, gated by `field_ops` module + `field_ops` scope).
- **Web & mobile surfaces:** Web **Fire watch** view (`FireWatchPage.tsx`, `FireMap.tsx`) and mobile `FireScreen` / `StopForm` with full offline patrol queueing.

</details>

<a id="s-2-16"></a>

#### §2.16 GPS Animal Collars, Tractor Trackers & Paddock Exit Alarms

GPS trackers attached to individual livestock (`ANIMAL_COLLAR`) or machinery (`TRACTOR_TRACKER`) stream timestamped coordinates into an append-only position ledger, while a background geofence monitor raises and auto-resolves paddock exit alerts whenever collared animals stray outside their assigned grazing polygon.

<details><summary>Technical detail</summary>

- **Tables:** `device_positions` (`device_id`, `farm_id`, `ts`, `lat`, `lon`, `accuracy_m`, `source`, `forbid_mutation()`), `device_attachments` (`target_type` in `'animal' | 'equipment'`), `lvs_grazing`, `spatial_feature_versions` (`030`, `085`).
- **Rules & invariants:**
  - `PaddockAlarmService` runs every `5 min`, intersecting latest non-stale collar fixes against the active grazing paddock polygon (with accuracy/buffer tolerance from `iot.paddock_alarm@1`), opening a farm-level alert on exit and resolving it upon confirmed return.
  - `CollarImmobilityDetector` evaluates recent append-only `device_positions` fixes (newest-first, up to 24 h) for `ANIMAL_COLLAR` devices against configurable default thresholds (`120 min` stationary within an `8.0 m` Haversine GPS jitter radius). Movement beyond the jitter radius resets the timer; missing `accuracy_m` and timestamps stay `NULL` / `—`, and `source` (`iot_sensor` vs. `simulated`) is preserved. Non-diagnostic operational cue only — never clinical or veterinary diagnosis.
  - `RainExposureEvaluator` pairs fresh `ANIMAL_COLLAR` fixes with sustained live rain intervals (`15 min` default debounce via `RainEventSegmenter`), excluding `simulated` rain by default and returning `outsideShelter = null` when no shelter/barn polygon is mapped (advisory-only cue, zero gate/barn actuation).
- **API routes:** `POST /api/v1/ingest/positions` (`IngestController`), `GET /api/v1/farms/{farmId}/positions` (returning `immobile`, `stationaryMinutes`, `lastKnownFixAt`, `lastLat`, `lastLon`, `accuracyM`, and `source` alongside each tracker), trail queries, and `GET /api/v1/farms/{farmId}/positions/{deviceId}/paddock-alerts` (`PositionController`).
- **Web surfaces:** Live collar and tractor trail overlays on **Map** (`FarmMapView.tsx`), **Stationary cue** badges + durations in **Watch Station** (`WatchStationMap.tsx` & `WatchStationPanel.tsx`), tracker status and direct collar/tracker attachment on **Devices**, and a **Paddock-exit history** table inside `DeviceDetailDrawer.tsx` for `ANIMAL_COLLAR` devices showing active and resolved alerts (auto-resolved vs. manual reason).

</details>

<a id="s-2-81"></a>

#### §2.81 IoT Watch Station (Advisory-Only)

Dedicated **Watch Station** monitor (`land_water` navigation group) combining device-health KPIs, a live pin map of collared animals and tractor trackers, a prioritized **Needs Attention** queue, and contextual advisory suggestions with one-click **Approve Plan & Dispatch Crew** actions. Strictly advisory-only: no pump, valve, sprinkler, or fan commands are ever issued.

<details><summary>Technical detail</summary>

- **Frontend composition (zero new tables or actuator endpoints):** `frontend/src/components/WatchStationPanel.tsx` and `frontend/src/components/WatchStationMap.tsx`, registered as `WatchStation` in `frontend/src/lib/menuRegistry.ts` (`land_water`, `minRole: 'field_operator'`, `specialists: ['agronomist']`, `scopes: ['sensors']`, `modules: ['water_iot']`, `singleFarm: true`).
- **Reused APIs:** `GET /api/v1/farms/{farmId}/devices/health`, `GET /api/v1/farms/{farmId}/positions`, `GET /api/v1/farms/{farmId}/irrigation-plans`, `POST /api/v1/farms/{farmId}/irrigation-plans/{planId}/approve` (`supervisor+` with `water` scope), and `POST /api/v1/farms/{farmId}/work-orders` (optional `Idempotency-Key` header, `supervisor+` with `field_ops` module + scope).
- **Invariants & UX:**
  - KPI strip shows total, online, stale, low-battery (`batteryServiceDue`), and simulated counts; unloaded or missing values render as `—`, never `0`.
  - Live map plots `ANIMAL_COLLAR` and `TRACTOR_TRACKER` fixes colored by health/geofence state (dashed border + `Simulated` badge for `source = 'simulated'`), tracks unmapped count, and opens `DeviceDetailDrawer` on click.
  - **Needs Attention** queue reuses `sortDevices` (battery service due first, then stale/silent, then remaining), matching mobile `DeviceHealthScreen`.
  - Contextual advisory suggestions surface `suggested` / `pending_approval` irrigation plans, farm-scoped stress/heat/dry-soil/paddock-exit alerts, and `STRESS` / `CRITICAL` water-balance zones with clear non-actuation disclosure and bilingual EN/ID strings (`nav.watchStation`, `watch.*`).

</details>

<a id="s-2-82"></a>

#### §2.82 Opt-In Remote & Automated Actuation (`iot_actuation`)

Separate, opt-in hardware control console and backend module (**default `false` / off**) gated behind the `iot_actuation` organization module switch, `manager+` role with `sensors` scope, fail-safe interlocks, and append-only audit ledgers. Existing advisory-only flows (`BA-08-013`, irrigation plan approval, `WatchStation`, and `MqttBridge` telemetry-only subscriptions) stay completely unchanged.

<details><summary>Technical detail</summary>

- **Migration & tables (`165_iot_actuation.sql`):** extends `org_module_configs` and `seed_default_org_modules()` with `'iot_actuation'` (`false` default), adds `actuation_rules` (rules default `enabled = false`), and three `forbid_mutation()` append-only ledgers: `actuation_commands`, `actuation_command_events`, and `actuation_rule_evaluations` (preserving `NULL` `observed_value`). Ends with `call public.apply_api_policies();`.
- **Backend (`iot/actuation/`):** `ActuationController` (`/api/v1/farms/{farmId}/actuation/...` requiring `Role.MANAGER`, `sensors` scope, and `iot_actuation` enabled), `ActuationSafetyService` (module, emergency stop, `crop_treatments` PHI hold, `quarantine_holds`, missing/stale/simulated telemetry, debounce, cooldown, runtime cap `1..3600s`, and `FLOW_METER`/`PUMP_MONITOR` feedback reconciliation), `ActuationService`, and `ActuationPublisher` (default `NoOpActuationPublisher` dry-run log; `MqttBridge` never publishes downward commands).
- **Web UI:** `ActuationPanel.tsx` registered as `Actuation` in `menuRegistry.ts` (`land_water`, `minRole: 'manager'`, `scopes: ['sensors']`, `modules: ['iot_actuation']`, `singleFarm: true`), featuring the **NON-ADVISORY** badge, two-step **Emergency Stop**, manual command dispatch with runtime cap, rules toggle table, and immutable command/ACK audit log with bilingual EN/ID parity (`modules.*.iot_actuation`, `nav.actuation`, `actuation.*`).
- **Dev seed (`099_full_demo_dev_seed.sql`):** adds one disabled demo heat-sprinkler rule (`temp_c > 45.0`) while leaving `iot_actuation` switched off.

</details>

---

<a id="s-2-55"></a>
#### §2.55 Offline Farm Map on the Phone

A field worker can download a street map of one farm and use it without a connection, with their own position, the farm shapes and the pins drawn on top. The server cuts the file from a regional map that the operator provides; the feature is off until then.

<details><summary>Technical detail</summary>

- **Server (`gis/`):** `GET /api/v1/farms/{farmId}/map-pack` returns `{available, reason, version, byteSize, sha256}` and `GET .../map-pack/{version}/content` returns the file, both for farm members from `field_operator` up. `MapPackService` pads the farm's current shapes by 2 km and runs `pmtiles extract` to zoom 15 (argument list, 60-second limit, two farms at most at once, a failed cut retried after 5 minutes). The version comes from the bounds and the source file, so a changed farm or a new source gives a new file and removes the old one.
- **Settings:** `BUMI_MAP_PACKS_SOURCE` (blank turns the feature off), `BUMI_MAP_PACKS_DIR` (`data/map-packs`), `BUMI_MAP_PACKS_TOOL` (`pmtiles`), `BUMI_MAP_PACKS_MAX_BYTES` (100 MB). Runbook: `docs/ops/offline-map-packs.md`.
- **Phone:** the map's layer sheet offers download (with the size, asking again on mobile data), update and delete. A download replaces the earlier map only after its checksum matches. The offline basemap draws the saved file with bundled label glyphs and shows the OpenStreetMap credit; if the connection drops with the map open, a button switches to it. Signing out removes the files. `GeoBearing` (`mobile/lib/core/geo_bearing.dart`) computes offline Haversine distance, 8-point compass bearing, and external maps handoff URLs while keeping missing/invalid coordinates `null` / `—` (never `0, 0`).

</details>

---

<a id="domain-4"></a>

### Domain 4 — Land, Water & Crops

<a id="s-2-17"></a>

#### §2.17 Daily Field Readings, Water Balance (`@1` / `@2`) & January Safety Pin

Crews and weather feeds record daily rainfall, $ET_0$, maximum/minimum temperature, and soil moisture per zone. The calculation engine runs the single-$K_c$ water balance (`water_balance@1`) by default while keeping the FAO-56 dual-$K_c$ model (`water_balance@2`) safely pinned inactive until an agronomist signs off on site-specific crop and soil parameters.

<details><summary>Technical detail</summary>

- **Tables:** `field_readings`, `storage_baselines`, `water_balance_snapshots`, `crop_water_param_versions`, `soil_water_param_versions`, `calc_config_versions` (`001`, `021`, `053`).
- **Rules & invariants:**
  - Migration `053_january_safety.sql` keeps `water_balance@1` in force across date boundaries so `water_balance@2` never activates automatically on placeholder parameters.
  - `water_balance@1` tracks opening storage, runoff, effective irrigation, $ET_c$, bounded drainage, closing storage, water-stress thresholds (`BELOW_WILTING_POINT`, `WATER_STRESS`), advisory refill depth, and probe drift (`SENSOR_DRIFT`, [§1.6.1](#s-1-6)).
  - `water_balance@2` adds Hargreaves $ET_0$ fallback, heat/exposure multipliers, surface evaporation layer ($REW$, $TEW$, $K_r$, $K_e$), separated actual transpiration ($T_{\text{act}}$), and per-line run duration recommendations.
- **API routes:** `/api/v1/farms/{farmId}/readings`, `/api/v1/farms/{farmId}/baselines`, `/api/v1/farms/{farmId}/zones` (`ApiController`).
- **Web & mobile surfaces:** Web **Zones** (`DailyAndComparison.tsx`, `DailyInputForm.tsx`), **Today**, and **Morning round**; mobile `OpsScreen` offline `field_reading` entry.

</details>

<a id="s-2-18"></a>

#### §2.18 Irrigation Planner, Events, Line Hydraulics, Pump Capacity & Salinity

Water-balance runs can automatically propose draft irrigation plans linked to the triggering run; operators and supervisors review, approve, reject-and-replace, or cancel plans with full lineage, log actual irrigation applications, and evaluate line clog/leak ratios, simultaneous pump/power ceilings, and soil salinity leaching requirements.

<details><summary>Technical detail</summary>

- **Tables & modules:** `irrigation_plans` (`status` in `suggested | pending_approval | planned | rejected | cancelled | superseded`, `source_snapshot_id`, `superseded_by_plan_id`, cancellation/rejection/replacement audit columns), `irrigation_events`, `irrigation_line_attribute_versions`, `power_supplies`, `power_supply_versions`, `pump_power_versions`, `soil_tests`; modules `hydraulics.line@1`, `hydraulics.capacity@1`, and `flora.salinity@1` (`001`, `022`, `023`, `024`, `027`, `033`, `088`).
- **Rules & invariants:**
  - Field operators may propose plans (`pending_approval`) or log actual `irrigation_events`, while only `supervisor+` may approve, reject-and-replace (`088`), or cancel plans (`027` RLS + Java guard).
  - `hydraulics.line@1` compares metered vs expected line volume and pressure (`SUSPECT_CLOG_OR_LEAK`); `hydraulics.capacity@1` checks overlapping scheduled line flows and pump kW demand against manifold and power supply limits; `flora.salinity@1` computes leaching requirement $LR$ and flags `SALINITY_EXCESS` or `LEACHING_IMPOSSIBLE` ([§1.6.2](#s-1-6)).
- **Web soil test entry:** **Field setup** (`supervisor+`) and the **Soil test** tab on **Crops** (`supervisor+` or an `agronomist`) use the same form.
- **API routes:** `/api/v1/farms/{farmId}/irrigation-plans/*`, `/api/v1/farms/{farmId}/irrigation-events`, soil test and network attribute routes on `ApiController` and `CoreOpsController`, plus unified water-network topology routes under `/api/v1/farms/{farmId}/water-network` (`WaterNetworkController`: cohesive graph read preserving `pumps`/`manifolds` compatibility for `SetupWizard`, idempotent `supervisor+` CRUD and soft-retire protection with `409 IN_USE_RETIRE_INSTEAD` for sources/nodes/edges/zone-links, append-only `spatial_feature_versions` geometry updates with UTM length calculation, and read-only `/validate` reporting cycles, orphans, disconnected zones, unplaced assets, and link drift). `SetupController`'s `POST /water-lines` bridges into the unified service so setup-created assets appear automatically in the graph with `NULL` geometry until placed on the map.
- **Web & mobile surfaces:** Web **Irrigation** view (`Irrigation`), **Map** unified **Water network** topology editor (`WaterNetworkPanel.tsx`: read-only inspection for `field_operator+`, `supervisor+` add/place/move/draw/edit/zone-link/retire/delete modes mutually exclusive with measure/draw, unplaced-assets tray with **Place on map**, `useConfirm`-guarded soft-retire and `409 IN_USE_RETIRE_INSTEAD` fallback, searchable zone linking, and live `/validate` warning list with focus/pan), zone hydraulic/salinity diagnostic cards, and mobile `IrrigationPlansScreen` + `irrigation_event` / `irrigation_plan` offline forms.

</details>

<a id="s-2-19"></a>

#### §2.19 Crop Batches, Agronomy Modules (`GDD`, `VPD`, Microclimate, FAO-33 Yield) & Circular NPK Balance

Planting batches track crop lifecycle stages from seeding to harvest while pure agronomy modules compute cumulative Growing Degree Days, FAO-56 Vapor Pressure Deficit, non-diagnostic wet-canopy microclimate risk, FAO-33 water-stress yield ratios, and circular daily zone/block Nitrogen–Phosphorus–Potassium balances.

<details><summary>Technical detail</summary>

- **Tables & modules:** `batches`, `farm_crop_stage_durations`, `crop_agronomy_param_versions`, `crop_nutrient_removal_versions`, `fertilizer_policy_versions`, `block_nutrient_entries`, `block_nutrient_plans`, `fertilizer_nutrient_credits`; modules `flora.gdd@1`, `flora.vpd@1`, `flora.disease@1`, `flora.yield@1`, and `flora.npk@1` (`001`, `032`, `037`, `043`, `044`, `045`, `047`, `090`, `111`).
- **Rules & invariants:**
  - `NutrientUnitConverter` converts $\text{P}_2\text{O}_5 \to \text{P}$ ($\times 0.4364$) and $\text{K}_2\text{O} \to \text{K}$ ($\times 0.8301$) so block ledgers and `flora.npk@1` balance strictly on elemental $\text{kg}\,\text{ha}^{-1}$, incorporating homemade compost credits (`fertilizer_nutrient_credits`) and drainage-driven N leaching.
  - `AutomatedNpkFeedService` derives append-only, idempotent elemental NPK rows in `block_nutrient_entries` from warehouse fertilizer stock issues to zones (`source_type = 'inventory_issue'`, using nullable `inv_items` NPK composition) and from `harvest_reports` / `palm_harvest_entries` (`source_type = 'harvest_report' | 'palm_harvest'`, using effective-dated `crop_nutrient_removal_versions` with org override support). Non-mass units, incomplete composition, missing harvest weights, or unseeded removal coefficients are skipped instead of coerced to `0`. Revisions append a `'void'` row for the superseded entry plus a new revision entry, and each posted movement enqueues `flora.npk` (`late_data`) recalculation.
  - `GddCascade` propagates cumulative thermal time day-by-day across `batches` (`STAGE_TRANSITION_DUE`, `HARVEST_WINDOW_OPEN`), skipping perennial crops like `OIL_PALM` that omit GDD traits.
  - `flora.disease@1` explicitly stamps `nonDiagnostic: true` (microclimate suitability index only). `flora.yield@1` requires separated `water_balance@2` transpiration (`tActMm`/`tPotMm`) and honestly returns `incomplete` while `water_balance@1` is pinned.
- **API routes:** `/api/v1/farms/{farmId}/zones/{zoneId}/agronomy` and zone NPK routes (`SoilNutrientController`), `/api/v1/farms/{farmId}/fertilizer/nutrient-entries` and supervisor+ idempotent `POST /api/v1/farms/{farmId}/fertilizer/nutrient-entries/reconcile` (`NutrientController`), crop batch routes (`CoreOpsController`).
- **Web surfaces:** **Crops** view (`ZoneAgronomyCard.tsx`, block nutrient ledger with `Auto · Stock` / `Auto · Harvest` / `Manual` source badges, `Placeholder` disclaimers, and supervisor+ reconcile action, seasonal plan vs actuals, `TraceDrawer` links).

</details>

<a id="s-2-20"></a>

#### §2.20 Pest Scouting, Crop Treatments & Pre-Harvest Interval (PHI) Locks

Field crews log structured pest, weed, and canopy scouting observations alongside spray or soil treatments with mandatory Pre-Harvest Interval (PHI) waiting days. Active PHI windows refuse harvest completion, while backdated treatments overlapping an already-recorded harvest automatically open a retroactive compliance conflict and hold linked lots.

<details><summary>Technical detail</summary>

- **Tables:** `crop_observations`, `pest_scouting_records`, `crop_treatments`, `harvest_reports`, `compliance_conflicts`, `crop_protection_products`, `crop_protection_product_versions` (`014`, `029`, `061`, `101`, `107`).
- **Rules & invariants:**
  - Every `crop_treatments` row records `applied_on` and `phi_days >= 0`, computing `phi_until_date = applied_on + phi_days`. Optional `product_version_id` links to an immutable catalog version; publishing a newer version never retroactively alters `phi_until_date` on historical treatments.
  - Org-overridable crop-protection catalog versions hold `default_phi_days`, optional `default_rei_hours` (nullable; never coerced to `0`), and optional `crop_phi_overrides` JSONB (`crop_profile_code -> phi_days`). Global starter seeds carry `notes = 'PLACEHOLDER pending agronomy & label review'` (`is_placeholder = true`), and the UI treats looked-up values as editable prefills with a label-verification warning. Free-text custom products remain allowed.
  - When `phi_days` is omitted and `product_version_id` is supplied, the server resolves `phi_days` (and `rei_hours` if omitted) for the zone's active crop profile; explicit operator `phi_days` always overrides the catalog default; if neither provides `phi_days`, the request is rejected with `422`.
  - Attempting to log a harvest inside an active PHI window fails closed with `409 Conflict` (`PHI_HOLD_ACTIVE`, returning `phiUntilDate` and `treatmentId`) unless a supervisor explicitly logs an emergency held harvest quarantined from sale/consumption.
  - If a late offline sync posts a backdated `crop_treatments` row whose PHI window covers an existing harvest, the treatment is accepted (preserving truthful field history), an immutable `compliance_conflicts` row (`RETROACTIVE_PHI_CONFLICT`) is created, a critical alert opens, and the harvest `trace_lot`, its active downstream descendants, and all linked `inv_lots` are quarantined/held with `RETRO_PHI_HOLD`.
- **API routes:** `/api/v1/farms/{farmId}/scouting` (`HealthController`), `/api/v1/farms/{farmId}/treatments` and `/api/v1/farms/{farmId}/harvests` (`CoreOpsController`, `HarvestController`), `/api/v1/organizations/{organizationId}/crop-protection-products` (`CropProtectionController`: `GET` `field_operator+`, `POST` `manager+`).
- **Web & mobile surfaces:** Web **Crops** scouting, treatment, and PHI hold panels (`CropTreatmentForm` with searchable catalog combobox, crop-aware prefill, placeholder warning, and custom blank-PHI fallback); mobile `OpsScreen` (`crop_observation`, `crop_treatment`, `harvest_report`) with offline PHI warnings and Field Coach sprayer dilution calculator.

</details>

<a id="s-2-21"></a>

#### §2.21 Oil Palm Plantation, Nursery, Harvest (*Panen*), Reconciliation & Mill Grading

Oil palm estates manage perennial block stands, palm stand counts, pre-/main-nursery seedling batches, replanting schedules, block/zone FFB harvest rounds (*panen* and *brondolan*), truck loading, mill weighbridge tickets, FIFO block-to-mill reconciliation (`harvest.trip@1`, `harvest.block@1`), and grading-cut payable price calculations.

<details><summary>Technical detail</summary>

- **Tables, views & modules:** `plantation_stands`, `plantation_palm_counts`, `blocks.palm_count`, `nursery_batches`, `nursery_movements`, `replanting_plans`, `palm_harvest_entries`, `mills`, `truck_loads`, `truck_load_lines`, `mill_tickets`, `mill_ticket_gradings`, `ticket_prices`, `bunch_weights`, `harvest_write_offs`, `harvest_settings`; views `current_truck_loads`, `current_mill_tickets`, `current_palm_harvest_entries`, `current_harvest_counts`, `placed_palm_harvests`, `unplaced_palm_harvests`, `current_ticket_prices`; modules `harvest.trip@1` and `harvest.block@1` (`036`, `041`, `046`, `062`, `081`, `084`).
- **Rules & invariants:**
  - Append-only revisions: correcting a palm harvest entry, truck load, mill ticket, or dated price inserts a new revision row (`supersedes_id`), surfaced cleanly through `current_*` SQL views.
  - `harvest.trip@1` reconciles weighbridge net weight against loaded bunches $\times$ sampled block average bunch weight (`gap_pct`), checks ticket arrival delay, and verifies recorder independence between loader and ticket clerk.
  - `harvest.block@1` tracks FIFO waiting bunches per block/zone to flag overloaded surplus or uncollected fruit left at the TPH beyond `uncollected_days`.
  - Mill grading deductions (`unripe`, `overripe`, `empty_bunch`, `wet_dirt`, `long_stalk`) compute payable FFB weight and expected settlement value (management record only; zero payment execution).
- **API routes:** `/api/v1/farms/{farmId}/plantation/*` (`PlantationController`), `/api/v1/farms/{farmId}/palm-harvest/*` (`PalmHarvestController`), `/api/v1/farms/{farmId}/harvest-reconciliation/*` (`HarvestController`), `/api/v1/farms/{farmId}/deliveries/*` (`DeliveryController`).
- **Web & mobile surfaces:** Web **Palm harvest** (`Palm`: harvest rounds, stands & age bands with palm count/recount logging for census/infill/mortality/cull/replant clear, nursery, replanting with manager-level plan updates) and **Harvest check** (`Harvest`: loads, tickets, FIFO waiting bunches, grading & expected payout, supervisor+); mobile `palm_harvest`, `TruckLoadScreen`, `MillTicketScreen`, and offline *Fraksi 00–5* visual ripeness guide.

</details>

<a id="s-2-22"></a>

#### §2.22 Horticulture, Hydroponics & Nutrient Solution Advisory

Greenhouse, polyhouse, and hydroponic operations run soilless production cycles on NFT, DWC, coco-peat, or rockwool growing media, log reservoir $EC$, $\text{pH}$, solution temperature, and dissolved oxygen, and receive exact Stock A/B concentrate top-up or constant-volume drain-and-replace dilution guidance.

<details><summary>Technical detail</summary>

- **Tables & module:** `growing_medium_profiles`, `growing_medium_profile_versions` (`nft_leafy`, `dwc_raft`, `coco_drip`, `rockwool_slab`), `hort_cycles` (`reservoir_capacity_l`, nullable `source_water_ec_ms_cm`, `flush_interval_days`), `hort_nutrient_readings`; module `flora.hydro_solution@1` (`009`, `063`, `074`, `091`).
- **Rules & invariants:**
  - Unknown `source_water_ec_ms_cm` stays `NULL` (never assumed `0`): if $EC_{25} > EC_{\text{max}}$ and source-water $EC$ is `NULL`, dilution dosing skips cleanly; if $EC_{\text{source}} \ge EC_{\text{target}}$, dilution skips and flags `HYDRO_SOURCE_WATER_EC_TOO_HIGH`.
  - Below `target_ec_min`, `flora.hydro_solution@1` advises equal Stock A and Stock B mL additions with an explicit safety warning never to mix concentrates neat; pH checks emit direction only (`PH_HIGH` / `PH_LOW`) without guessing acid/base volume ([§1.6.4](#s-1-6)).
- **API routes:** 10 endpoints under `/api/v1/farms/{farmId}/horticulture/*` (`HorticultureController`, gated by `horticulture_hydroponics` module + `crop` scope).
- **Web & mobile surfaces:** Horticulture & hydroponics tabs and `HydroSolutionCard.tsx` (`TraceDrawer` enabled) inside **Crops**; localized mobile alert labels (`hydroFlag*`).

</details>

---

<a id="domain-5"></a>

### Domain 5 — Livestock & Animal Health

<a id="s-2-23"></a>

#### §2.23 Herds, Individual Animals, Breeding, Weights, Grazing & Dated Species Profiles

Livestock operations track pens, multi-species animal groups, ear-tagged individual animals, matings and expected calving/lambing calendars, weighing series, paddock grazing rotations, and effective-dated species profile assignments that adapt analytics to each herd's biological purpose (meat, dairy, or layer).

<details><summary>Technical detail</summary>

- **Tables:** `livestock_pens`, `animal_groups`, `livestock_events`, `lvs_animals`, `lvs_matings`, `lvs_pregnancy_checks`, `lvs_grazing`, `species_profiles`, `species_profile_versions` (with gestation, estrus cycle, dry-off, lactation, weaning age and re-breeding traits), `herd_profile_assignments` (`forbid_mutation()`, `014`, `017`, `074`, `075`, `084`, `086`, `142`, `143`).
- **Rules & invariants:**
  - Direct `sale` or off-farm `live_animal` departures must flow through an approved movement trip (`056`), while `purchase` and positive `adjustment` events remain open on empty herds. Creating new `fish` herds in livestock is permanently refused (`400`), directing users to the Aquaculture module.
  - `guard_herd_profile_assignment()` validates that assigned `species_profile_versions` match `animal_groups.species` and belong to global templates or the same organization; backdated assignments automatically enqueue `fauna.ration@1`, `fauna.thi@1`, and `fauna.stocking@1` recalculations.
  - **Halal-estate & porcine (`PIG`) isolation (`097`):** `farms` enforces `halal_designated` and `allow_porcine` (`CHECK (NOT (halal_designated AND allow_porcine))`). Creating `pig` herds or assigning `PIG` profile versions is refused unless `allow_porcine = true` and `halal_designated = false`, and `ColdChainService` blocks porcine outputs from entering food lots on Halal-designated farms.
- **Pregnancy checks and mother state:** `POST .../livestock/pregnancy-checks` (`supervisor+` or `vet`, `Idempotency-Key`) records `pregnant`, `not_pregnant` or `unsure` for a mating, dated between the mating and today. The latest check date, then the latest record, wins. A `pregnant` check removes the heat check from the breeding calendar and `not_pregnant` removes the expected birth. `MotherCareMath` derives pregnant, lactating and dry states and the dry-off, weaning and next-breeding dates; a missing trait leaves only its own value empty. Global profiles carry no dry-off, lactation, weaning or re-breeding values, and a herd pinned to an older profile version has none until a manager assigns a newer one.
- **API routes:** 29 endpoints under `/api/v1/farms/{farmId}/livestock/*` (`LivestockController`, gated by `livestock` module + `livestock` scope).
- **Mother badges:** female animals carry **Pregnant**, **Lactating**, **Dry** and **Mated, not checked** (an open mating with no check, or an unsure one) on the web animal table and on the web and phone animal passports, offline from the cached animal list. The animal list reads all their states in one query. An animal with no mating or birth has none. Supervisors and vets record checks in a form under the web breeding calendar; field operators see badges only.
- **Web & mobile surfaces:** Web **Livestock** view (`LivestockOperations.tsx`, `HerdIntelligence.tsx`, `SpeciesProfileSelect`, breeding calendar, grazing & weight charts); mobile `OpsScreen` (`livestock_event`) with offline BCS 1–5 visual scoring guide.

</details>

<a id="s-2-24"></a>

#### §2.24 Pen Heat Stress (`THI`), Stocking Density, Ration Efficiency & Unified Feeding Stock

Scheduled fauna analytics evaluate pen Temperature-Humidity Index ($THI$) and multi-herd pen crowding, compare daily feed intake against heat-adjusted ration plans, project warehouse feed stock runway, compute weight-gain $FCR$ for terminal herds, and link daily feedings directly to FEFO warehouse deductions or an explicit unsettled shortfall ledger.

<details><summary>Technical detail</summary>

- **Tables, view & modules:** `lvs_ration_plans`, `lvs_feeding_stock_entries`, `lvs_feeding_ledger_links`, view `current_lvs_feeding_stock`; modules `fauna.thi@1` (`herd_pen`), `fauna.stocking@1` (`herd_pen`), and `fauna.ration@1` (`herd`) (`017`, `031`, `042`, `072`).
- **Rules & invariants:**
  - `fauna.thi@1` classifies hourly pen climate into mild or critical heat stress (`FAUNA_HEAT_MILD`, `FAUNA_HEAT_CRITICAL`). For poultry (`POULTRY_BROILER`, `POULTRY_LAYER`, `POULTRY_KAMPUNG`, `DUCK`, `QUAIL`) and swine (`PIG`), `FaunaHeatIndexHelper` evaluates species-profile thresholds (`PLACEHOLDER` pending veterinary review unless overridden in `calc_config_versions`), computes the NOAA Rothfusz Heat Index alongside THI, records `formulaVariant` and `isPlaceholder` in Trace v2, and respects farm `halal_designated` / `allow_porcine` boundaries; ruminants keep the existing standard THI rules.
  - When a pen has no active `PEN_CLIMATE` attachment for the evaluated day, `fauna.thi@1` skips stale readings, records `sensorAttached = false` and `DATA_INCOMPLETE`, and reports no evaluated alert codes so `FAUNA_HEAT_*` alerts are never falsely raised, escalated, or auto-resolved.
  - On read, `FaunaAnalyticsService.analytics` evaluates cached `weather_forecasts` for farm-local `today + 1` and `today + 2` without mutating calculation runs, emitting an advisory `PEN_HEAT_FORECAST_WARN` (`WARNING` or `CRITICAL`) when fresh forecasts exceed the pen's active threshold; stale (>36 h) or incomplete forecasts (`NULL` temperature/humidity) are skipped cleanly.
  - `fauna.stocking@1` sums head- or biomass-based utilization across all groups occupying a pen (`OVERCROWDING_WARN`, `PEN_SPLIT_RECOMMENDED`).
  - `fauna.ration@1` detects consecutive appetite drops (`APPETITE_DROP_ALERT`), computes warehouse feed runway days, and skips weight-gain $FCR$ cleanly on non-terminal (`dairy` / `eggs`) herds ([§1.6.6](#s-1-6)). `FaunaRationTrigger` refreshes affected active herds (computing live head count from `initial_head` and `livestock_head_delta`) whenever feed inventory is issued, received, adjusted, reserved, released, or put on/off lot hold (`INVENTORY_ISSUED`, `INVENTORY_CHANGED`, `INVENTORY_LOT_HOLD_CHANGED`).
  - `FeedingService` (`072`) records what animals actually ate even if warehouse stock has not yet been booked: FEFO lots are deducted immediately up to available unheld quantity, any unbacked balance is tracked as an unsettled shortfall, and subsequent stock receipts can settle shortfalls idempotently without double-counting intake.
  - **Late-feed rule** (livestock and aquaculture): the automatic draw judges the store as it stood at the end of the farm-local feed day (`InventoryService.issueAsOf`). It draws only stock that had been entered by then, never more than is still on hand, and skips lots held at that time. A retroactive hold (`RETRO_*`) or a quarantined or voided trace lot blocks regardless of date. Settling a shortfall is a later decision and draws from current stock. Stock arrival is the time the receipt was entered, because receipts carry no delivery date.
- **API routes:** Pen analytics and ration endpoints on `LivestockController`; `GET` / `POST /api/v1/farms/{farmId}/livestock/feedings/*` (`FeedingController`).
- **Web & mobile surfaces:** Pen THI/crowding cards (including detached-sensor pills and day-ahead `PEN_HEAT_FORECAST_WARN` badges), ration efficiency charts, and unsettled feed-shortfall settlement drawer in Web **Livestock**; mobile `OpsScreen` feeding form with offline Ration Split Helper.

</details>

<a id="s-2-25"></a>

#### §2.25 Veterinary Health, Withdrawal Locks, Vaccination Schedules & Due Lists

Veterinary visits, medications, quarantine holds, and herd/animal vaccination schedules enforce mandatory meat/milk/egg withdrawal windows, flag retroactive withdrawal conflicts on prior output lots, and generate rolling vaccination due lists with maternal-immunity and age-eligibility rules.

<details><summary>Technical detail</summary>

- **Tables:** `vet_visits`, `quarantine_holds`, `compliance_conflicts`, `lvs_vaccine_schedules`, `lvs_vaccinations`, `lvs_vaccination_animals`, `lvs_vaccine_postponements` (`014`, `029`, `039`, `061`, `085`).
- **Rules & invariants:**
  - Medications carrying `withdrawal_days > 0` block slaughter, sale, milk, or egg release until `treated_on + withdrawal_days`; backdated treatments overlapping prior output events log `RETROACTIVE_WITHDRAWAL_CONFLICT` rows and hold linked `trace_lots`.
  - `VaccineRules` computes first-dose and booster due dates per species (including starter PMK and LSD schedule templates marked `PLACEHOLDER` pending veterinary confirmation), supports supervisor postponements with reason codes, and runs hourly `VaccinationAlerts` checks.
- **API routes:** `/api/v1/farms/{farmId}/health/*` (`HealthController`) and 9 endpoints under `/api/v1/farms/{farmId}/vaccinations/*` (`VaccinationController`).
- **Web & mobile surfaces:** Vaccination schedules, due list, shot recorder, and vet health tabs in Web **Livestock**; mobile `VaccinationDueScreen` and withdrawal conflict banners.
- **Sick Animal Care Plans & Worker Treatment Guides (`119`):** `supervisor+` or a `vet` opens append-only care cases (`lvs_care_cases` + `lvs_care_case_events`, view `current_lvs_care_cases`) on an individual animal or herd with vet-confirmed condition name, severity (`mild`/`moderate`/`critical`), plain-language daily care instructions, optional `isolation_required`, optional links to `vet_visits` / `quarantine_holds`, and optional checklist-backed `work_orders` generation carrying `watch_out` safety hints (reusing `115`). Status transitions (`active -> recovering -> cleared | deceased`), instruction updates, and later work-order links append new immutable events. Strictly non-diagnostic and vet/supervisor authored. Endpoints under `/api/v1/farms/{farmId}/health/care-cases...` (`HealthController` + `CareCaseService`) require module `livestock` and scope `livestock` (or `all`); `field_operator` has read-only access (`403` on writes). A `vet` with the `livestock` scope may open and update cases, but only `supervisor+` may generate a work order from one. Web exposes `SickCareCasesSection` inside **Livestock**; mobile caches active/recovering cases in `cached_docs` (`care_case`), renders a compact read-only **Needs Care Today** card on Home, and hides all mutation controls from workers.
- **Bulk select & 30-day dose forecast:** Web due list and mobile `VaccinationDueScreen` offer "Select all" over the actionable rows (not up to date, not postponed) of one herd/disease/dose group so a whole batch is recorded in one shot. `GET /api/v1/farms/{farmId}/livestock/vaccinations/demand-forecast?days=30` (`VaccinationService.demandForecast`, horizon clamped 1–90) sums remaining doses per disease from due rows falling inside the horizon and compares them with unheld stock of the schedule-linked `inv_items` item; diseases with no linked item return null available/shortfall (unlinked, never 0). Web shows per-disease demand badges; mobile caches the total need and total shortfall with the due list on sync and shows them as chips, hidden on older servers that lack the endpoint.

</details>

<a id="s-2-26"></a>

#### §2.26 Animal Movement Trips, Official Papers & Qurban Planner

Moving animals off a pen for sale, slaughter, inter-farm transfer, or temporary exhibition/grazing requires a structured movement trip that checks active withdrawal/quarantine holds, verifies required Indonesian transport papers by route tier, maintains cross-farm animal history, and prints a transport manifest. A dedicated Qurban planner projects individual animal live weights to Eid al-Adha and manages buyer reservations.

<details><summary>Technical detail</summary>

- **Tables:** `lvs_trips`, `lvs_trip_animals`, `lvs_trip_heads`, `lvs_trip_papers`, `lvs_qurban_plans`, `lvs_qurban_reservations` (`035`, `056`).
- **Rules & invariants:**
  - Trips progress through `draft -> left -> closed` (or `cancelled`). `PaperRules` evaluates required documents (such as *SKKH* veterinary health certificate, vaccination proof, lab test, and transport permit) across `within_regency`, `between_regencies`, `between_provinces`, and `between_islands` routes; animals under active withdrawal or quarantine cannot depart, while missing optional papers record explicit supervisor warnings in `left_warnings`.
  - `own_farm` arrivals transfer tagged `lvs_animals` and head counts atomically into the destination farm while keeping prior farm lineage readable.
  - Qurban projections extrapolate latest weighing ADG to the target festival date and isolate buyer contact fields behind scoped reservation endpoints.
- **API routes:** 13 endpoints under `/api/v1/farms/{farmId}/trips/*` (`TripController`) and Qurban routes on `LivestockController`.
- **Web & mobile surfaces:** **Trips** (`TripsPanel.tsx`, `TripPapers.tsx`, printable `TripPrint.tsx`) and **Qurban** tabs in Web **Livestock**; mobile `TripsScreen` and `TripDetailScreen`.

</details>

---

<a id="s-2-58"></a>

### §2.58 Veterinary Follow-Up Due List

Follow-up dates recorded on vet visits are listed when they are due, and raise an alert on the day.

<details>
<summary>Technical detail</summary>

- **What is open:** calculated from `current_vet_visits`. A follow-up closes when a later visit to the same animal or herd takes place no earlier than 3 days before the due date, or sets a follow-up date of its own, or when a supervisor or vet closes it with a note (`vet_follow_up_closures`, `127`). Animals that are no longer active (sold, dead, culled, or moved to another farm) are left out. A voided or corrected visit no longer counts, and a closure stays with later corrections only while the follow-up date is unchanged.
- **Routes:** `GET /farms/{farmId}/health/vet-follow-ups` (same access as vet visits) returns overdue rows and those due within 14 days of the farm's local date; `POST …/vet-follow-ups/{visitId}/complete` needs `supervisor+` or `vet` and an idempotency key.
- **Alert:** `VetFollowUpAlerts` runs hourly and keeps one `VET_FOLLOW_UP_DUE` warning per open follow-up from its due date. It resolves when the follow-up closes or `health_biosecurity` is switched off.
- **Clients:** the web vet visits page lists the follow-ups above the form and shows the date in the visit table and CSV; the alert also reaches the phone. Phones have no vet visit screen.

</details>

---

<a id="s-2-47"></a>

#### §2.47 Feed Nutrient Tables, Home-Grown Feed QA Hold, Dry-Matter Ration & Feed-Mill Mixing

Supervisors record the dry matter and nutrient content of each feed item, and herd rations are then assessed on a dry-matter basis. Feed grown on the estate stays on hold until a supervisor releases it, and feed-mill runs record which ingredient lots went into each mixed batch.

<details><summary>Technical detail</summary>

- **Tables & module:** `feed_nutrient_specs`, `feed_mill_mix_runs`, `feed_mill_mix_inputs`, all append-only with RLS (`112`); modules `fauna.ration@2` and `@3` (`herd`).
- **Rules & invariants:**
  - A herd uses `fauna.ration@2` when any planned or fed item has a nutrient record, and `fauna.ration@1` otherwise.
  - Managers can set `late_pregnancy_factor` and `lactation_factor` (1.0–2.0) in **Settings**. Both ship empty. When one is set, herds use `fauna.ration@3`: the `@2` checks with the planned amount also multiplied by $f_{\text{stage}}$ ([§1.6.6](#s-1-6)). A dam that is both late-pregnant (within `late_pregnancy_days` of her due date) and lactating counts once, with the higher factor. The 90-day forecast applies the same function to every day, moving a dam from late-pregnant to lactating on her due date. Feed runway, like the heat factor, is not adjusted.
  - The setting carries the warning to leave the factors empty if the ration plan already includes the extra feed.
  - Crude protein and energy (ME or TDN) are computed on a dry-matter basis. The target is the ration plan supply multiplied by head count and the heat factor. Missing values stay `NULL`; a missing dry-matter percentage or an unlinked feeding makes the run `DATA_INCOMPLETE`.
  - `DMI_DEFICIT`, `PROTEIN_DEFICIT` and `ENERGY_DEFICIT` are raised only for a closed day, using `PLACEHOLDER` thresholds of 10%. Profiles with `uses_feed = false` and days with a recorded no-feed reason raise no deficit.
  - A transfer received into a `feed` item places the lot on `QA_HOLD` (`HOME_GROWN_FEED_QA_PENDING`). It cannot be issued or fed until a supervisor releases it.
  - A mixing run draws the chosen ingredient lots, creates one output feed lot, and is idempotent by `Idempotency-Key`. There is no least-cost optimisation.
- **API routes:** `GET` / `POST /api/v1/farms/{farmId}/inventory/feed-nutrients`; `POST /api/v1/farms/{farmId}/livestock/feed-mill/mix` and `GET .../feed-mill/runs` (supervisor and above).
- **Web surfaces:** Feed nutrient and feed-mill panels in **Livestock**, plus dry-matter, protein and energy badges on herd cards. There is no mobile screen for these.

</details>

<a id="s-2-68"></a>

#### §2.68 Livestock Parasite Control V1 & V2 (Advisory Care Cues)

Livestock managers and veterinarians can configure repeatable interval-based antiparasitic review schedules per herd, plus optional post-paddock-move (`lvs_grazing`) and seasonal calendar-window triggers (including cross-year wrap-around seasons such as November–March). The system evaluates dates in the farm's timezone to show advisory `OVERDUE`, `DUE_SOON`, `ON_TRACK`, `DEFERRED`, or `UNSCHEDULED` cues alongside open veterinary follow-up cues (`FOLLOW_UP_DUE`) and mode-of-action (`MoA`) rotation hints (`RESISTANCE_ROTATION_WARNING`). Herds that are unscheduled or have no prior treatment or paddock-move history never show `0` or epoch-overdue dates — missing dates render as `—`. Every action is advisory only and never triggers automatic treatments, stock deductions, or veterinary diagnoses.

<details><summary>Technical detail</summary>

- **Data (`148`, `149`):** `lvs_parasite_schedules` (append-only versioned rules per herd: `enabled`, nullable `interval_days` in `[7, 365]`, `due_soon_days` in `[1, 60]`, optional `target_note`, `paddock_move_enabled` + nullable `paddock_move_offset_days` in `[0, 60]`, and `season_enabled` + nullable `season_start_month`/`day`, `season_end_month`/`day`, `season_label`) and `lvs_parasite_cue_events` (append-only `acknowledge` / `defer` audit log with required `reason` and `defer_until` when deferred). Both tables carry `forbid_mutation()` triggers preventing updates and deletes, plus RLS policies granting access to `field_operator+` (`manager+` for schedules) or active `vet` specialists with `livestock` scope (`expires_at <= now()` fails closed). Migration `149` also adds `ix_lvs_grazing_farm_group_entered` and the read-only `lvs_grazing_spec_sel` policy so active vets with `livestock` scope can inspect grazing moves under `bumi_api`.
- **Evaluation & Alerts (`livestock/parasite/`):** `ParasiteControlMath` computes pure farm-timezone due dates from `livestock_events` (`event_type = 'treatment'`), `lvs_grazing.entered_on`, and leap-day-safe seasonal calendar windows (including wrap-around seasons). `ParasiteControlService` joins latest schedule versions, latest treatments, latest grazing entries (`paddockLabel`), latest cue audit events, open `VetFollowUpService` follow-ups (14-day horizon), and `ResistanceRotationService.previewForHerd(...)` MoA rotation hints. `ParasiteControlAlerts` emits deduplicated `PARASITE_CONTROL_DUE` alerts (`CRITICAL` for `OVERDUE`, `WARNING` for `DUE_SOON`) for `INTERVAL`, `PADDOCK_MOVE`, and `SEASONAL` cues via `AlertPlanApplier`, resolving automatically when treated, deferred, disabled, or when the `livestock` module is off. Veterinary follow-up alerts continue to fire solely through `VetFollowUpAlerts` (`VET_FOLLOW_UP_DUE`) to avoid duplicates.
- **API routes (`/api/v1/farms/{farmId}/livestock/parasite-control`):** `GET /cues`, `GET /schedules`, `POST /schedules` (`manager+` or `vet`, `Idempotency-Key`), `GET /events` (optional `groupId`), `POST /cues/acknowledge` (`field_operator+` or `vet`, `Idempotency-Key`), and `POST /cues/defer` (`supervisor+` or `vet`, `Idempotency-Key`). All routes enforce `FarmAccessGuard.requireRoleOrSpecialist(..., Role.VET, "livestock")` and the `livestock` module switch.
- **Web & Mobile UI:** `ParasiteControlPanel` and `ParasiteCueTable` are mounted as the **Parasite control** tab inside **Livestock** with EN/ID localization, trigger-source badges (`Interval`, `Post-paddock move`, `Seasonal window`, `Vet follow-up`), paddock/season context, and `alertCode.PARASITE_CONTROL_DUE`. The phone downloads the cues during sync (`pullParasiteCues`) and shows the due ones (overdue, due soon, follow-up due) on **My Work** with `ParasiteTodaySection`, also offline, for people with the `livestock` scope and module. **Acknowledge** asks for a reason and queues a `parasite_cue_acknowledge` record; deferring is web only.

</details>

<a id="s-2-72"></a>

### §2.72 Biosecurity Gate & Visitor Log

Farm staff record who came through the gate, by which vehicle, whether the wheels were disinfected, and which farm they visited before. The phone can do this without a network and can fill the form from a scanned pass. It is a record only: it controls no barrier, takes no payment, and diagnoses no disease.

<details>
<summary>Technical detail</summary>

- **Data (`154`):** `biosecurity_gate_logs` holds one row per arrival (gate code and name, visitor category `feed_truck`, `buyer`, `contractor`, `vet`, `visitor` or `other`, visitor name, company, vehicle plate, `wheel_dip_verified`, disinfection method, notes, prior farm visited, risk focus `PMK`/`ASF`/`WSSV`/`GENERAL`, scanned reference, arrival time, source `web` or `mobile`). A visitor name or a plate is required. A departure is a row in `biosecurity_gate_checkouts`, at most one per arrival. Both tables block update and delete with `forbid_mutation()`, so a wrong entry cannot be edited. Missing values stay `NULL`.
- **API:** `GET /api/v1/farms/{farmId}/health/gate-logs` (filters `category`, `vehiclePlate` as a partial match, `from`/`to` in farm days, `onSite`, `limit`, `offset`), `POST .../gate-logs`, and `POST .../gate-logs/{logId}/check-out`. Both writes take an `Idempotency-Key`; a second departure returns `409`. All three need `field_operator` or above, one of the `crop`, `livestock`, `aquaculture` or `field_ops` scopes (or `all`), and the `health_biosecurity` switch; otherwise `403`.
- **Web:** the **Gate log** view has the check-in form, the check-out button, filters, pages of 50, and a formula-safe CSV export of up to 5,000 filtered rows.
- **Phone:** **Gate check-in** queues the arrival offline and keeps a per-farm draft. The wheel-dip switch is never set by a scan. There is no check-out or history on the phone.
- **QR formats:** `bumi://gate/v1?farm=&gate=&pass=&plate=&org=&cat=&risk=`, the JSON envelope `{"v":1,"kind":"biosecurity_gate",...}` (`farmId`, `gateCode`, `vehiclePlate`, `organizationName`, `visitorCategory`, `riskFocus`), or a bare plate scanned from the gate screen. Payloads over 1,024 characters, links and control characters are refused. A pass naming another farm fills nothing. The main scanner opens the form for the first two formats; `bumi://v1/...` asset labels behave as before, and on the gate screen they can be kept as a reference or opened as a passport.

</details>

---

<a id="domain-6"></a>

### Domain 6 — Aquaculture

<a id="s-2-27"></a>

#### §2.27 Aquaculture Water Units, Polyculture Cohorts & Versioned Profile Limits

Opt-in aquaculture management supports freshwater, brackish, and marine ponds, biofloc/RAS tanks, cages, rafts, and seaweed longlines across 13 commodities, enforcing monoculture vs polyculture slot exclusivity, append-only cohort event lifecycles, and active/retroactive treatment withdrawal holds without controlling any aerators, pumps, or feeders.

<details><summary>Technical detail</summary>

- **Tables:** `aqua_profiles` (13 commodities across `finfish_fresh_brackish`, `finfish_marine`, `crustacean`, `bivalve`, `macroalgae`), `aqua_profile_versions` (nullable water-quality & density limits, `is_placeholder`), `water_units`, `aqua_cohorts` (`slot` default `'default'`, states `planned | active | quarantined | harvested | cancelled`), `aqua_cohort_profile_changes`, `aqua_cohort_events` (`forbid_mutation()`, `071`, `076`, `086`).
- **Rules & invariants:**
  - Gated three ways: `org_module_configs.aquaculture = true` (off by default), farm scope `aquaculture` (or `all`), and minimum role.
  - Database constraint `ck_aqua_profiles_feed` forbids feeding events on `bivalve` (`GREEN_MUSSEL`) and `macroalgae` (`COTTONII`, `GRACILARIA`).
  - Partial exclusion constraints prevent two live cohorts from sharing the same `(water_unit_id, slot)` and prevent `'default'` monoculture from coexisting with named polyculture slots.
  - Treatments require `withdrawal_days`; active withdrawal windows block partial/full harvests, while backdated treatments overlapping an existing harvest lot automatically place `RETRO_WITHDRAWAL_HOLD` on the downstream `trace_lots` and `inv_lots`.
- **API routes:** 20 endpoints under `/api/v1/farms/{farmId}/aquaculture/*` (`AquacultureController`).
- **Web & mobile surfaces:** Web **Aquaculture** view (`AquaculturePanel.tsx`, `ProfileLimits.tsx`) and mobile `AquaScreen` / `AquaForms` with full offline event and water-reading queueing.

</details>

<a id="s-2-28"></a>

#### §2.28 Pond Water Quality, IoT Probes, Emerson Ammonia (`aqua.water_quality@1`) & Limit Alerts

Operators and attached `WATER_QUALITY` IoT probes record temperature, dissolved oxygen, $\text{pH}$, salinity, Total Ammonia Nitrogen ($\text{mg/L TAN}$), or unionized ammonia ($\text{mg/L NH}_3\text{-N}$) per water unit. The pure `aqua.water_quality@1` module computes Emerson (1975) unionized ammonia strictly on a nitrogen basis and evaluates the strictest live polyculture limits through a single deduplicated alert path.

<details><summary>Technical detail</summary>

- **Tables & module:** `water_quality_readings` (`temp_c`, `do_mg_l`, `ph`, `salinity_psu`, `tan_mg_l`, `nh3_mg_l`, `revision`, `recorded_by` nullable iff `source = 'iot_sensor'`), `device_attachments` (`target_type = 'water_unit'`); module `aqua.water_quality@1` (`071`, `079`, `089`).
- **Rules & invariants:**
  - Unmeasured channels remain `NULL`; an all-blank reading is rejected/flagged `missing` via `ck_wqr_missing`.
  - `AquaWaterQualityModule` computes Emerson $pK_a$, ionization fraction $f$, and $\text{NH}_3\text{-N} = \text{TAN} \times f$ ([§1.6.7](#s-1-6)) only when `tan_mg_l`, `temp_c`, and `ph` are simultaneously measured on the same reading; missing `temp_c` or `ph` skips ionization and returns `incomplete`.
  - `WaterLimitAlerts` acts as the sole alert writer (`AlertScope.raise = false` on read/manual analysis calls to prevent duplicate alerts), honoring a 24-hour freshness window, excluding `simulated` readings from safety alerts, auto-resolving open alerts when the last live cohort in a unit closes, and displaying a missing-limits UI notice whenever active profiles still have `NULL` water thresholds.
- **API routes:** `/api/v1/farms/{farmId}/aquaculture/water-units/{unitId}/readings` and `.../water-quality/{analysis,run}` (`AquacultureController`).
- **Web & mobile surfaces:** Water quality chart and nitrogen-basis `TAN` / `NH3-N` entry in Web **Aquaculture**; mobile `AquaForms` water reading sheet with offline pond water color & fish-stress visual guide.

</details>

<a id="s-2-29"></a>

#### §2.29 Aquaculture Feed from Stock, Growth Advice (`aqua.growth@1`), Harvest Grades & Cohort FCR

Daily pond feedings draw FEFO warehouse feed lots (or track unsettled feed shortfalls), `aqua.growth@1` projects standing cohort biomass and daily feed rations from weight-band tables, and partial or full harvests mint traceable `trace_lots` with size-grade distributions and realized cohort FCR and feed cost per kilogram.

<details><summary>Technical detail</summary>

- **Tables, view & module:** `aqua_feeding_stock_entries`, `aqua_feeding_ledger_links`, view `current_aqua_feeding_stock`, `aqua_harvest_grades`, `trace_lots`; module `aqua.growth@1` (`077`, `078`, `080`).
- **Rules & invariants:**
  - `AquaFeedingService` mirrors livestock unified feeding (`072`): feedings link to `inv_items`, allocate FEFO stock up to available unheld quantity, record shortfalls honestly when warehouse stock lags behind pond reality, and support idempotent post-receipt settlement. The late-feed rule in [§2.24](#s-2-24) applies.
  - `aqua.growth@1` compounds sampled average weight across days up to `max_sample_age_days` (`30` days default), multiplies by live head count (`stocked - mortality - harvested`) to estimate standing biomass, suppresses feed advice when water alerts mark the unit unsafe, and computes warehouse feed runway days ([§1.6.7](#s-1-6)).
  - Partial, full, and macroalgae cutting/drying harvests generate `trace_lots` and optional `aqua_harvest_grades` rows (checking graded weight sum against total harvest mass) while `CohortPerformanceService` computes cumulative FCR and valued feed cost per harvested kg.
  - Survival is live count $\div$ stocked count; after the full harvest it is harvested count $\div$ stocked count.
- **API routes:** Cohort feeding settlement, growth advice, harvest grading, and performance endpoints on `AquacultureController`.
- **Web & mobile surfaces:** Feeding/shortfall settlement drawer (`AquaUnsettledFeedings.tsx`), growth advice card, harvest grade breakdown, and FCR summary in Web **Aquaculture**; mobile `AquaScreen` cohort summary and harvest forms.

</details>

---

<a id="s-2-66"></a>

### §2.66 Cycle Targets & Scorecards

A supervisor can type what a pond, crop or flock cycle should achieve. When the pond is harvested, or a crop batch or flock is closed, the app saves a permanent comparison of plan and result, so the next cycle can be planned better.

<details><summary>Technical detail</summary>

- **Targets:** planned last day, harvest weight, survival, FCR and cost per kg, each optional and appended to `cycle_targets` (`145`). The profile FCR is prefilled and counts only once saved. Targets lock when the cohort is harvested or cancelled. The cost target needs a manager and the `ag_business` module.
- **Scorecard:** harvesting publishes `CYCLE_CLOSED` to the outbox in the same transaction, and `CycleClosedHandler` stores revision 1 in the append-only `cycle_scorecards`. A failure there never undoes the harvest. A supervisor can add a revision with a written reason, or create the first one for a pond harvested before this feature.
- **Closing a crop:** `POST /api/v1/farms/{farmId}/crop-batches/{batchId}/close` with `{lastDay}` and `Idempotency-Key` (supervisor). It sets the batch to `closed` with an end date the day after `lastDay`, and publishes `CYCLE_CLOSED`. The last day cannot be in the future, before the start, or before a recorded harvest. A harvest synced late still belongs to the batch of its date, zone costs and income in the margin summary follow the batch of their date, and a new crop cannot start inside a closed one (`CROP_START_OVERLAP`).
- **Closing a flock:** `POST /api/v1/farms/{farmId}/animal-groups/{groupId}/close` with `{closedOn, placedOn, soldWeightKg}` and `Idempotency-Key` (supervisor). No head may be left and no trip open, and `closedOn` cannot be before the latest record. `placedOn` is needed only for a flock without a placement date. Closing cannot be undone. Afterwards a record dated after `closedOn` is refused on every write path; an earlier one synced late is accepted only if it does not change the head count, so a late death or a reversed death is refused.
- **Flock results:** duration, live weight, survival, FCR and cost per kg. Survival is `1 − deaths ÷ (initial + incoming heads)`; heads lost on a trip count as deaths; sales, culls and other transfers out do not. The weight is the one typed at closing, otherwise sold heads × the last average weight, marked `yield_estimated`. FCR is the flock's performance figure and needs two weighing days.
- **Crop results:** duration, harvest weight and cost per kg; a crop has no survival or FCR. One harvest without a weight (bunches, crates) leaves the weight empty. Crop costs leave out equipment.
- **Figures:** duration counts the first and last day; survival is harvested over stocked count; cost per kg runs `costing.batch@1` over the cycle dates. A missing input gives an empty value with a reason, never zero. The card lists up to five alert codes of the pond in that period, without costing alerts. Pond costs leave out labour and equipment, and the card says so.
- **API:** `GET`/`PUT /api/v1/farms/{farmId}/cycles/{type}/{subjectId}/targets` and `GET`/`POST .../scorecards`. Any field operator reads; a supervisor writes; cost is removed from the answer without finance access.
- **Web:** the targets form and the result card sit on the pond events tab, the zone snapshot tab (crops) and the herd drawer (flocks), in English and Bahasa Indonesia. A supervisor closes a crop or a flock there. Closed flocks leave the active list and the flock pickers, and appear under "Closed cycles", as closed crops do on their zone.
- **Past cycles:** `GET /api/v1/farms/{farmId}/cycle-history?profileKind=crop|species|aqua&profileId=...` returns the latest scorecard of each cycle that used the profile, newest first, at most 20, without cost below manager. The Profiles page shows it for crop and species profiles, with an average per figure over the cycles that have a value. It changes nothing in a profile.

</details>

---

<a id="domain-7"></a>

### Domain 7 — Post-Production, Cold Chain & Commerce

<a id="s-2-30"></a>

#### §2.30 Production Trace Lots, Genealogy & Inventory Lot Holds

Crop harvests, oil palm harvests, livestock outputs, aquaculture harvests, and homemade fertilizer runs create immutable production trace lots connected by directed genealogy edges. Placing or releasing a compliance or quality hold on any trace lot or warehouse inventory lot propagates across linked downstream lots to prevent accidental dispatch.

<details><summary>Technical detail</summary>

- **Tables:** `trace_lots`, `trace_lot_edges`, `inv_lot_hold_events` (`forbid_mutation()`), `inv_lot_trace_links` (`009`, `057`, `073`, `107`).
- **Rules & invariants:**
  - `trace_lot_edges` enforces acyclic parent-to-child mass lineage across harvesting, storage blending, grading, processing, packing, and internal transfers.
  - `inv_lot_hold_events` records append-only `hold` and `release` events with structured `reason_code` (`MANUAL_HOLD`, `QA_HOLD`, `PHI_HOLD`, `RETRO_PHI_HOLD`, `RETRO_WITHDRAWAL_HOLD`, `RELEASE`), `reference_type`, and `reference_id`. `inv_lot_block_reason(p_lot)` returns `RETRO_PHI_HOLD` or `PHI_HOLD` for automated PHI holds, `'manual'` for manual holds, and `'trace_lot'` when an ancestor trace lot is quarantined/voided, immediately excluding held stock from FEFO issues, feedings, and commercial dispatches.
  - **Bidirectional PHI stock hold propagation:** retroactively, a backdated `crop_treatments` overlap walks `trace_lot_edges` forward (cycle-safe recursive `UNION`), quarantines active descendant `trace_lots`, and appends idempotent `RETRO_PHI_HOLD` rows on linked `inv_lots`. Forward, linking an `inv_lot` to a PHI-quarantined `trace_lot` (or descendant) via `InventoryService.linkTraceLot` (including `TransferService` harvest-to-stock transfers) appends the matching hold event in the same transaction. Holds never auto-release; release requires explicit `supervisor+` confirmation.
- **API routes:** `/api/v1/farms/{farmId}/lots/*` (`LotController`) and lot-hold routes on `InventoryController`.
- **Web surfaces:** **Production lots** (`Lots`) view under **Work & stock** with upstream/downstream lineage explorer, localized quarantine reason labels (preserving raw codes such as `PHI_HOLD` / `RETRO_PHI_HOLD`), and supervisor+ hold controls; **Inventory** displays `Held (PHI conflict)` badges for automated PHI stock holds.

</details>

<a id="s-2-31"></a>

#### §2.31 Post-Production Bulk Storage, Grading, Processing Mass Balance, CoA & Recall

Opt-in post-production operations manage silos and bulk storage rooms, multi-grade sorting runs, multi-input/multi-output processing transformations (such as drying, milling, hulling, or filleting) with strict mass-balance accounting, laboratory Certificates of Analysis (CoA), commercial bulk handoffs, and full forward/backward recall trees.

<details><summary>Technical detail</summary>

- **Tables:** `pp_storage_units`, `pp_storage_movements`, `pp_grading_runs`, `pp_grading_outputs`, `pp_processing_runs`, `pp_processing_inputs`, `pp_processing_outputs`, `pp_coa_records`, `pp_bulk_handoffs`, `pp_bulk_handoff_lots` (`065`, `066`, `067`).
- **Rules & invariants:**
  - Gated by `post_production` module switch (opt-in) + `post_production` scope.
  - Grading and processing runs verify conservation of mass: output mass plus declared moisture/process loss (`shrink_kg` / `waste_kg`) cannot exceed input lot mass, and every output mints child `trace_lots` linked via `trace_lot_edges`.
  - Failed CoA parameters (`pass = false`) or recall triggers traverse `trace_lot_edges` to list every affected storage unit, warehouse bin, bulk handoff, and B2B customer dispatch.
- **API routes:** 15 endpoints under `/api/v1/farms/{farmId}/post-production/*` (`PostProductionController`).
- **Web surfaces:** **Post-production** (`PostProd`) view covering storage balances, storage movements (deposit, withdraw, transfer, loss, adjustment), multi-grade grading runs with live mass-balance checks, processing wizards, CoA registry, recall simulation, and bulk handoff sheets.

</details>

<a id="s-2-32"></a>

#### §2.32 Carcass Yield (`meat.carcass@1`) & Cold Room Physics, MKT and Mass-Day Costing

Slaughter and cold-chain workflows evaluate live-to-hot-to-chilled carcass dressing yields and cut mass balance (`meat.carcass@1`), model cold-room wall transmission, door-infiltration enthalpy, and pull-down compressor capacity (`cold.heat_load@1`), monitor kinetic shelf-life temperature ($MKT$) with defrost-window suppression and idempotent daily shrink (`cold.storage@1`), and allocate daily refrigeration energy, maintenance, and labor costs across stored lots by opening mass-days (`cold.unit_cost@1`).

<details><summary>Technical detail</summary>

- **Tables & modules:** `product_profiles`, `product_profile_versions` (5 seeded templates), `cold_chain_lots`, `cold_lot_movements` (`forbid_mutation()`, `ux_cold_shrink_per_day`), `cold_room_spec_versions`, `cold_room_rate_versions`, `cold_room_energy_logs`; modules `meat.carcass@1`, `cold.heat_load@1`, `cold.storage@1`, and `cold.unit_cost@1` (`092`, `093`).
- **Rules & invariants:**
  - Usable without enabling `post_production` or `water_iot`: carcass routes require `livestock` module + `livestock` scope, while cold-room lot/physics routes accept `inventory`, `sensors`, or `livestock` scope; financial cost outputs are masked to `null` below `manager`.
  - `meat.carcass@1` flags `MASS_BALANCE_MISMATCH` if $|CCW - (\text{saleable} + \text{bone} + \text{trim})| > \varepsilon_{\text{mass}}$ and compares predicted yield against actual `PROCESS_OUT` cuts and `DISPATCH_OUT.buyer_accepted_kg` ([§1.6.8](#s-1-6)).
  - `cold.storage@1` suppresses `TEMP_OUT_OF_BAND` excursions falling inside configured defrost windows (`DEFROST_CYCLE_NORMAL`) and posts at most one `SHRINK_ADJ` movement per `(lot_id, calc_date)` strictly *after* the lot's entry date (preventing double-counting with entry cooler shrink).
- **API routes:** 20 endpoints under `/api/v1/farms/{farmId}/cold-chain/*` (`ColdChainController`).
- **Web & mobile surfaces:** `ColdChainPanel.tsx` and `ColdChainLotsCard.tsx` (*Carcass & Cold Lots*, *Cold Room Physics & MKT*, *Specs & Product Profiles*) with `TraceDrawer` links; localized mobile cold-storage alert labels (`coldFlag*`).

</details>

<a id="s-2-33"></a>

#### §2.33 B2B Commerce, Weighbridge Dispatch, Invoices & Accounting CSV Exports

Opt-in B2B commerce records counterparties, supply contracts, price quotes, multi-line sales orders, weighbridge tickets, traceable lot dispatches, advisory sales invoices, and idempotent CSV export batches for external accounting packages—strictly as operational and commercial records without executing payments.

<details><summary>Technical detail</summary>

- **Tables:** `com_counterparties`, `com_contracts`, `com_quotes`, `com_orders`, `com_order_lines`, `com_weighbridge_tickets`, `com_lot_dispatches`, `com_invoices`, `com_export_batches`, `com_export_batch_items` (`068`, `069`, `070`).
- **Rules & invariants:**
  - Gated by `commerce_b2b` module switch (opt-in) + `commerce` scope.
  - Lot dispatches refuse quarantined or PHI/withdrawal-held `trace_lots` and deduct available lot balance atomically.
  - Accounting CSV export batches track exported invoice/cost items in `com_export_batch_items` so re-downloading a batch is deterministic and already-exported rows are never exported twice by accident. Zero payment-gateway or bank-transfer integration exists by design.
- **Dispatch rules:** dispatches need a sales order in status `confirmed` or `partial`. Held, quarantined and already-dispatched lots are refused.
- **Roles:** field operators with scope `commerce` can read sales orders (never purchase orders, every `*_idr` field `null`) and work with weighbridge tickets. Creating and changing orders needs a manager.
- **API routes:** `/api/v1/farms/{farmId}/commerce/*` (`CommerceController`, and `DispatchDocumentController` for the documents in §2.83).
- **Web surfaces:** **Commerce** (`CommercePanel.tsx`) view under **Work & stock**.

</details>

---

<a id="s-2-83"></a>

#### §2.83 B2B Document Pack and Gross Labor Cost Export

Three documents follow goods from the farm to the buyer: a **Loading Sheet**, a **Delivery Note** and a **Handover Receipt**. Managers can also add gross labor cost to the accounting CSV export.

<details><summary>Technical detail</summary>

- **Tables (`168`):** `com_loading_sheets`, `com_loading_sheet_lines`, `com_delivery_notes` (view `current_com_delivery_notes`), `com_handover_receipts`, `com_handover_receipt_lines`, `com_handover_proof_waivers`, plus labor fields on the export batch and a lock table for exported labor sources.
- **Loading sheet:** `draft` → `checked` → `issued`, or `cancelled` before issue. Lines change only in a draft. A line is either a whole trace lot or live heads tied to a sale or slaughter trip. Checking records who and when.
- **Delivery note:** issued from a checked sheet; it creates the lot dispatches. A trip with live heads must have departed, and its head counts are checked again at issue. A wrong plate, driver, seal or weighbridge ticket is corrected by a new row until a receipt exists. The web page prints it or saves it as PDF.
- **Handover receipt:** append-only, with accepted and rejected amounts per line, receiver name, signature, and a photo or a stated reason for none. The difference stays empty when the rejected amount was not recorded. Files upload after the record; the receipt shows as waiting until they arrive. A stalled upload can be started again by anyone with access, also from the web page, and a promised photo that will never come can be replaced by a reason (`POST /handover-receipts/{id}/no-photo`). A file that has arrived is final, and the amounts never change.
- **Access:** module `commerce_b2b` and scope `commerce`; field operators and above. No document shows a price. Every `POST` takes `Idempotency-Key`.
- **Phone:** the handover receipt works offline: delivery notes waiting for a receipt are cached, and the record, signature and photo are queued.
- **Labor export (managers):** attendance and piecework of a chosen period, approved at export time (`approved_by`, `approved_at`). Each source row is exported once. A worker without a pay rate gives an empty amount, never zero, and stays exportable. A source corrected after export, or voided and entered again, is listed for manual settlement and is not paid again. A period holding only such lines can still be exported, so the manager sees them. Crew names and pay in the batch list need the `field_ops` scope. Contractor jobs are not included; they are farm expenses.
- **Dev seed:** one confirmed sale with a delivered loading sheet in `099_full_demo_dev_seed.sql`.

</details>

---

<a id="domain-8"></a>

### Domain 8 — Operations, Inventory, Equipment, Circular & Finance

<a id="s-2-34"></a>

#### §2.34 Work Orders, Field Reports, Chunked Photo Attachments & QR/NFC Asset Labels

Supervisors assign checklist-backed work orders and customizable bilingual report templates to field crews, attach photos uploaded via resumable magic-byte-verified chunks, and print or scan QR and NFC asset tags (`bumi://v1/{type}/{id}`) to jump straight to zones, pens, ponds, equipment, or lots. A checklist item can carry a one-line *Watch out* hint about a common mistake.

<details><summary>Technical detail</summary>

- **Tables:** `work_orders`, `work_order_checklist_items`, `field_report_templates`, `field_reports`, `attachments` (`010`); `work_order_checklist_items.watch_out` (`115`).
- **Rules & invariants:**
  - A checklist hint (`watchOut`) is optional plain text in one language, like the item label. The server trims it and stores a blank one as `NULL`. Supervisors type it in the mobile create form; work orders raised from a web alert playbook (`playbookChecklist`) copy the hint of the matching step in the creator's language. The web **New order** form has no checklist editor.
  - `AttachmentService` verifies JPEG/PNG/WebP magic bytes (rejecting disguised executables or HTML), enforces SHA-256 content hashes and per-user 24-hour upload quotas (`300` files / `1 GiB` default), stores finalized objects through pluggable `AttachmentStorage` (`local` default, `supabase` private REST bucket keyed as `{organizationId}/{farmId}/{attachmentId}`, or `s3`), streams all downloads server-side without exposing public bucket URLs, and runs daily `AttachmentCleanup` at `03:30` to purge abandoned multi-day partial uploads across both local staging and remote stores.
  - Printable label sheets generate deterministic QR payloads (`bumi://v1/{zone|pen|equipment|lot|water_unit}/{uuid}`) recognized by the mobile camera scanner and NDEF NFC reader.
- **API routes:** 14 endpoints under `/api/v1/farms/{farmId}/ops/*` and `/api/v1/farms/{farmId}/attachments/*` (`FieldOpsController`).
- **Web & mobile surfaces:** Web **Work**, **Reports**, and **Labels**; mobile `TasksScreen`, `WorkOrderScreen`, `ReportScreen`, `ReportListScreen`, `ReportDetailScreen`, `AttachmentUploader`, and `ScanScreen` (camera QR + NFC).
- **Past reports on the phone:** `ReportListScreen` shows waiting reports first, then the 50 newest sent ones. The list and every version of the report forms are saved for offline reading, with the load time, so an old report keeps the labels it was filled in with. A `403` removes the saved copy. A missing answer reads "Not answered", never `0` or "No".
- **Photos on the phone:** every photo thumbnail opens a full-screen, zoomable viewer. A server photo is saved by `AttachmentCache` the first time it is opened, never by scrolling a list, and is removed at sign-out.

</details>

<a id="s-2-35"></a>

#### §2.35 Equipment, Facilities, Service Intervals & Crews / Attendance / Piece Rates

Farms track tractors, pumps, generators, vehicles, and facilities with hour-meter and fuel logs drawn from warehouse stock, receive overdue preventive-maintenance reminders, and record field crew rosters, daily attendance, piece-rate schedules, and piecework output for labor cost attribution.

<details><summary>Technical detail</summary>

- **Tables:** `equipment`, `equipment_logs` (with fuel `inv_ledger` link and unit machine cost), `crews`, `crew_workers`, `crew_piece_rates`, `crew_attendance`, `crew_piece_entries` (`016`, `038`, `058`, `059`).
- **Rules & invariants:**
  - Service status compares cumulative hour-meter readings and elapsed calendar days against `service_interval_hours` and `service_interval_days` (`OK | DUE_SOON | OVERDUE`).
  - Logging fuel consumption on an `equipment_log` atomically issues fuel from `inv_ledger` via FEFO and attaches valued machine cost to the target block, zone, batch, or work order.
  - Crew attendance and piecework logs capture operational labor hours and piece earnings for batch/block costing without executing payroll disbursements.
- **API routes:** 7 endpoints under `/api/v1/farms/{farmId}/equipment/*` (`EquipmentController`) and 12 endpoints under `/api/v1/farms/{farmId}/crews/*` (`CrewController`).
- **Web & mobile surfaces:** Crew, attendance, piecework, and equipment tabs inside Web **Work**—including inline manager editing of worker crew assignment, contractor company, pay basis, daily rate, and active status—and **Company** machine-risk summaries; mobile `EquipmentScreen` and `equipment_log` offline form.

</details>

<a id="s-2-62"></a>

#### §2.62 Contractor (*Borongan*) Progress Log & Sign-Off

Farms can track outsourced contractor (*borongan*) jobs such as clearing, pruning, weeding, and dredging with photo-backed progress logs and supervisor sign-off before a manager records a linked farm expense. The feature is strictly record-only, with no banking or payment execution.

<details><summary>Technical detail</summary>

- **Tables & migration (`135_contractor_jobs.sql`):** `contractor_jobs` (snapshots contractor code, name, and company from `crew_workers` so field operators never join supervisor-only pay rates), append-only `contractor_job_progress` (client-chosen UUIDs for offline mobile sync), and append-only `contractor_job_signoffs` (immutable `approved` or `rejected` decisions with `self_signed` flag and partial unique index on one approval per job). Extends `attachments.subject_type` with `contractor_progress` (max 5 photos per progress entry while the job is `open` or `in_progress`). Adds nullable `contractor_job_id` to `farm_expenses` and appends it to `current_farm_expenses`.
- **Rules & invariants:**
  - `planned_quantity`, `uom_code`, `agreed_amount_idr`, `completed_quantity`, and `due_date` remain `NULL` when unrecorded (rendered as `—`).
  - `check_contractor_job_insert()` requires `crew_workers.worker_kind = 'contractor'` and farm-scoped `work_order_id`; `guard_contractor_job()` forbids deletion and locks jobs once `signed_off` or `cancelled`.
  - Approving a job requires at least one progress entry and at least one completed `contractor_progress` photo, or an explicit `no_photo_reason` when a field photo is unavailable. Rejecting requires a note and leaves the job open for rework.
  - Money fields (`agreedAmountIdr`, `expenseId`, `expenseAmountIdr`, `expenseReceiptRef`) are masked to `null` for non-managers; only managers can set `agreedAmountIdr` or link a farm expense.
  - Defense-in-depth trigger `trg_farm_expenses_contractor_job_signed_off` and `FinanceLedgerService.recordExpense` block any non-voided expense referencing a contractor job unless it is `signed_off` with an `approved` sign-off row, and block duplicate active expenses for the same job.
- **API routes:** 6 endpoints under `/api/v1/farms/{farmId}/crews/contractor-jobs` (`ContractorJobController`: list, detail, create, update/cancel, progress, sign-off), plus `POST /api/v1/farms/{farmId}/finance/expenses` accepting optional `contractorJobId`.
- **Web & mobile surfaces:** **Contractor jobs** tab inside Web **Work orders → Crews** (`ContractorJobsSection.tsx`) with resumable chunked photo upload (`uploadAttachment.ts`, `AttachmentPhoto`), supervisor sign-off, and manager-only **Record expense** action; optional signed-off job picker and badge inside Web **Finance → Expenses** (`FinancePanel.tsx`); offline-first mobile `ContractorJobsScreen` (`/ops/contractor-jobs`) with camera capture, offline `contractor_progress` queueing (holding photos until synced), and online supervisor sign-off.
- **Dev seed:** `supabase/seed/099_full_demo_dev_seed.sql` seeds `BOR-2026-001` (signed off with linked expense) and `BOR-2026-002` (in progress with `NULL` agreed amount, awaiting photos and sign-off).

</details>

<a id="s-2-36"></a>

#### §2.36 Warehouse Inventory Ledger, FEFO Allocation, Reservations & Stock Costing

All feed, seed, fertilizer, crop-protection, veterinary, fuel, packaging, and spare-part stocks live in an append-only warehouse/bin/lot ledger that issues earliest-expiring lots first (FEFO), blocks expired or held lots, enforces consumer-locked reservations, and tracks unit-cost valuation.

<details><summary>Technical detail</summary>

- **Tables:** `inv_warehouses`, `inv_bins`, `inv_items`, `inv_lots`, `inv_ledger` (`forbid_mutation()`, valued `unit_cost`), `inv_reservations` (`012`, `059`, `073`).
- **Rules & invariants:**
  - On-hand stock equals $\sum \text{inv\_ledger.quantity\_delta}$; row-level locking (`SELECT ... FOR UPDATE` on `inv_items`) prevents concurrent stock issues from driving any lot negative.
  - `FefoAllocator` orders eligible lots by earliest `expires_on` (`NULL` expiry last, deterministic tie-break on lot/bin UUID), skipping expired lots (`expires_on < farmToday`) and lots with active `inv_lot_hold_events`.
  - Every stock issue requires an `Idempotency-Key`, validates consumer references (`work_order`, `zone`, `herd`, `equipment`, `aqua_cohort`, `batch`) against the active farm, and enforces reservation consumer matching (`RESERVATION_CONSUMER_MISMATCH`, `409 Conflict`) when drawing against an `inv_reservations` hold.
- **API routes:** 20 endpoints under `/api/v1/farms/{farmId}/inventory/*` (`InventoryController`, gated by `inventory` module + `inventory` scope).
- **Web & mobile surfaces:** Web **Inventory** view (`InventoryPanel.tsx`, paginated movement ledger, FEFO preview, reservations, lot holds); mobile `StockScreen` with offline-queued `consumption_intent`.

</details>

<a id="s-2-37"></a>

#### §2.37 Manure Lots, Biogas Digesters, Homemade Fertilizer, Compost Curing (`circular.compost@1`) & Internal Transfers

Circular farm workflows collect pen manure into traceable lots, feed biogas digesters to log daily methane ($\text{m}^3$), power ($\text{kWh}$), and digestate output, cure homemade compost batches evaluated by `circular.compost@1` for thermophilic pathogen-kill QA and elemental NPK retention, package/sell commercial SKUs or credit field blocks, and book valued internal transfers across farm enterprises.

<details><summary>Technical detail</summary>

- **Tables & module:** `manure_lots`, `manure_movements`, `biogas_digesters`, `biogas_logs`, `fertilizer_batches`, `fertilizer_bom_lines` (`feedstock_type`, `cn_ratio`, `moisture_pct`), `fertilizer_qa_logs`, `fertilizer_lot_transitions`, `fertilizer_skus`, `fertilizer_packaging_boms`, `fertilizer_packing_runs`, `fertilizer_reservations`, `fertilizer_stock_movements`, `fertilizer_dispatches`, `fertilizer_nutrient_credits`, `internal_transfers`, `biogas_energy_rates`; module `circular.compost@1` (`009`, `011`, `019`, `040`, `060`, `094`, `100`).
- **Rules & invariants:**
  - Manure collected from quarantined pens or herds under active veterinary withdrawal is automatically placed on hold so contaminated manure cannot enter field fertilizer batches.
  - `circular.compost@1` models curing nitrogen volatilization while conserving elemental P and K, checks blended C:N target bands (`COMPOST_CN_IMBALANCE`), moisture bands (`COMPOST_MOISTURE_OUT_OF_BAND`), and distinct thermophilic QA days ≥ 55 °C (`COMPOST_THERMOPHILIC_SHORT`), and marks unmeasured feedstock defaults with `MANURE_NUTRIENT_ESTIMATED` without posting duplicate `fertilizer_nutrient_credits` ([§1.6.9](#s-1-6)).
  - Dual-track disposition: batches approved for internal estate use post `fertilizer_nutrient_credits` into `flora.npk@1`; batches released for commercial sale (`manager+`) pack into `fertilizer_skus`, hold via `fertilizer_reservations`, ship via `fertilizer_dispatches`, and trigger hourly farm-timezone `FertilizerExpiryAlerts`. All fertilizer write endpoints (`batches`, `qa-logs`, `disposition`, `internal-transfers`, `skus`, `packing-runs`, `reservations`, `dispatch`) support claim-first `Idempotency-Key` replay via `IdempotencyService`.
  - **Energy value (`100`):** `biogas_energy_rates` rows are append-only and dated; a farm rate overrides the organisation rate. Only the first rate of a scope may start in the past. A day without a rate is unpriced and leaves the totals `NULL`. Values are reported for the estate only and never change a fertilizer batch unit cost. Typed gas entries count first; a gas meter day is used only when nothing was typed and the day passed the telemetry completeness threshold.
  - **`BIOGAS_OUTPUT_DROP`:** one live alert per digester, checked hourly and after each gas entry or void. Unlogged days are skipped, and too few readings neither raise nor resolve it.
  - **Direct spreading:** a `supervisor+` can spread manure or digestate onto a block. One lot draw, one unpriced `manure_to_soil` transfer and one estimated `fertilizer_nutrient_credits` row (`manure_lot_id` set, `batch_id` empty) are written together and feed `flora.npk@1`. A lot without all of N, P and K is refused.
  - **Labels:** every lot returns `bumi://v1/manure_lot/{id}` and the web prints it as a QR sticker.
  - Seasonal `block_nutrient_plans` carry an explicit `pk_unit` (`element` or `oxide`, default `oxide`, `097`) exposed on `PlanCoverageDto`; `NutrientPlanService` rejects mixed-basis P/K comparisons (`MIXED_PK_UNIT_BASIS`, `409 Conflict`) unless entries are converted explicitly.
- **API routes:** 18 endpoints on `ManureController`, 16 endpoints on `FertilizerController` (including `.../batches/{id}/compost-analysis{/run}`), and 3 endpoints on `TransferController`.
- **Web & mobile surfaces:** Manure & biogas panel inside Web **Livestock** (energy value card, rates, low-gas badge, spreading, lot labels), **Fertilizer** view (`CompostAnalysisCard.tsx` with `TraceDrawer`), internal transfers panel in **Inventory**, and mobile `OpsScreen` (`manure`, `digesterFeed`, `gasLog`) offline forms.

</details>

<a id="s-2-38"></a>

#### §2.38 Farm Budgets, Margin, Role Dashboards, Risk Forecasts & Batch Costing (`costing.batch@1`)

Operational finance and executive analytics combine seasonal farm budgets, direct and allocated overhead expenses, non-banking revenue records, tailored Owner/Manager/Supervisor role dashboards, 7-day operational risk forecasts, multi-farm company analytics with what-if sliders, and pure batch unit-cost and break-even calculations (`costing.batch@1`).

<details><summary>Technical detail</summary>

- **Tables & module:** `finance_allocation_policies`, `farm_budgets`, `farm_expenses`, `farm_income`; module `costing.batch@1` (`064`, `095`).
- **Rules & invariants:**
  - Gated by `ag_business` module switch and `manager+` role for financial figures (`RoleDashboardController` adapts cards to `owner`, `manager`, and `supervisor`).
  - `costing.batch@1` queries all seven cost buckets across `batch`, `herd`, `lot`, and `aqua_cohort` subjects (stock issues from `inv_ledger` with unsettled feeding checks, crew labor attendance, equipment logs and internal transfers excluding `inv_ledger_id IS NOT NULL` to prevent double-counting, cold-room holding cost from accepted `cold.unit_cost` runs, direct expenses from `current_farm_expenses`, and overhead allocation via `finance_allocation_policies`). Missing, unpriced, unsettled, or unallocated buckets remain `null` and report `incomplete: true` with explicit `missing` keys instead of coercing to `0`. `CostingBatchTrigger` enqueues idempotent recalculations across all four subject types via multi-subject `ModuleRunner` dispatch when inventory issues, internal transfers, harvests, post-production processing runs, or livestock events occur.
  - Asset Passport (`PassportService`) reads the camelCase `costing.batch` output keys (`unitCostPerKg`, `totalCost`, `breakevenPricePerKg`, with snake_case fallback for legacy rows) and exposes `costRollup` strictly to `manager+` roles with `ag_business` enabled.
  - Primary output unit cost ($c_{\text{unit}}$) and target-margin break-even price ($P_{\text{breakeven}}$) keep by-product income (such as manure or cull sales) on a separate reporting line, with `QUOTE_BELOW_BREAKEVEN` and `NEGATIVE_MARGIN` flags when a supplied quote or realized price falls short. `POST /api/v1/farms/{farmId}/commerce/quotes` returns a non-blocking `QUOTE_BELOW_BREAKEVEN` advisory warning when a sale quote's unit price falls below the linked lot's latest accepted break-even price and `ag_business` is enabled.
- **API routes:** 13 endpoints under `/api/v1/farms/{farmId}/finance/*` (`FinanceController`), `RoleDashboardController` (3 routes), `ForecastController` (1 route), and `CompanyAnalyticsController` (4 routes).
- **Web surfaces:** Role-adaptive cards on **Today** (`Dashboard`, `RoleDashboardSection.tsx`, 7-day risk forecast), **Finance** (including the **Batch costing** tab rendering `BatchCostingCard.tsx` with explicit missing-input notices and one-click `TraceDrawer` access), and **Company** (`CompanyAnalyticsPanel.tsx`).

</details>

<a id="s-2-63"></a>

### §2.63 Procurement, Goods Receipts, Stock Counts & Supplier Scorecards

The farm can ask to buy stock, order it from a supplier, record what arrived with photos, count shelves, and see how each supplier has performed. Suggestions and scorecards are advice: the app never sends an order to a supplier and never pays. Stock changes only when a supervisor confirms a delivery or posts a count.

<details>
<summary>Technical detail</summary>

- **Scope and roles:** everything needs the `inventory` module and scope. Field operators record deliveries and counts, supervisors write purchase requests and confirm deliveries and counts, managers approve requests, create orders, and see purchase prices. The same person may record and approve; the record says so.
- **Orders:** purchase orders reuse `com_orders` with every line linked to a stock item. They can be confirmed, cancelled, or closed short with a reason, and exported as CSV. Quantities stay in the item's own unit; there is no sack or package conversion.
- **Goods receipts:** flags cover short, over, rejected, expired, missing photo, cancelled order, and a repeated delivery-note number. An over-delivery needs a manager and a note, an expired line needs a note, and a missing photo needs a reason. Confirmation books only accepted quantity into the inventory ledger; a second confirmation is refused. A missing price stays empty.
- **Purchase suggestions:** computed on read from reorder levels and the demand forecast, with goods already on the way subtracted. Demand is summed per item before stock is subtracted once. An order-by date appears only when the supplier last used has at least three finished orders.
- **Stock counts:** the phone never shows the book quantity, an empty field means not counted, and zero is a real count. The correction compares with the ledger at count time. If stock moved afterwards, the supervisor says whether that happened before or after the count; a shelf corrected since then must be counted again. Each correction is an `adjustment` ledger row referencing the count.
- **Scorecards:** median lead time, share on time, share of ordered quantity filled, and share of delivery lines with rejects, each with its sample size. There is no combined score, and fewer than three finished orders shows "Not enough data".
- **Surfaces:** web **Inventory → Purchasing** (Requests, Orders, Deliveries, Suppliers) and **Inventory → Stock counts** (`supervisor+`); phone **Receive delivery** and **Count stock** on the stock screen, both working offline with saved drafts.
- **API routes:** `/api/v1/farms/{farmId}/procurement/*` (`ProcurementController`) and `/api/v1/farms/{farmId}/inventory/count-sheet` and `/counts` (`StockCountController`).

</details>

---

<a id="s-2-64"></a>

#### §2.64 Biological Care Cues

The server can turn recorded dates, stages and readings into short care reminders, and the phone and web show the ones that apply now. The phone keeps the list for offline use. Ten kinds of reminder exist: a sprayed zone asks workers not to enter yet, a pond with a reading outside its limits asks for a water check before feeding, a herd or pond cohort asks to hold feed before transport, slaughter or harvest, stocked ponds ask for size grading and feed-tray checks, poultry flocks get age reminders, newly arrived or newly weaned animals get a watch reminder, tree blocks show the care work for their age, a zone whose crop is in a critical stage warns before spraying, and dams get dated reminders for heat checks, births, dry-off, weaning and re-breeding. Truck-load and dispatch screens also show how long ago the fruit, fish, grain or meat was harvested. Reminders never block saving.

<details><summary>Technical detail</summary>

- **Backend (`care/`):** `GET /api/v1/farms/{farmId}/care-cues` is readable by every farm member. `CareCueService` collects every `CueRule` bean, skips rules whose organization module is off or whose farm scope the caller lacks, drops cues that have ended or start beyond `horizon_days`, and logs a failing rule without hiding the others. The answer names the families of failed rules (`failedFamilies`; the spray rule is `spray`) and says whether the caller is sent spray cues at all (`sprayVisible`, false without the `crop` scope). Cues are computed on read, never stored, and raise no alerts. Day-based windows start at midnight in the farm's time zone. The server sends codes and parameters, never sentences.
- **Settings:** `care.cues` (`139`) is a managed `calc_config_versions` module. A missing or `null` key hides the cue that needs it. Publishing is refused when `recent_spray_hours` is missing or any value is not empty or a whole number above 0, and cues built on unconfirmed settings are marked as not yet confirmed by an expert.
- **Phone (`features/care/`):** one `care_cues` sync step caches the list, the time it was computed and `recent_spray_hours`. A `404` from an older server keeps the cached list. `CareTodaySection` on Home shows up to five reminders with *Show all* and opens the subject's passport; `CareCueBanner` sits above the passport header, online and offline. An unknown code draws nothing.
- **Web:** `CareCueList.tsx` on the Dashboard lists re-entry rows first in the critical tone, gives times in the farm's time zone with its name, and says when spray information is unavailable for a farm or is not visible to the caller.
- **Spray and re-entry (`SprayRules`):** read from `crop_treatments` for members with the `crop` scope when crop plantation or horticulture is on. `REENTRY_CAUTION` runs until the recorded re-entry time; `RECENT_SPRAY_NO_REENTRY` covers a spray with no recorded interval for `recent_spray_hours`. A zone gets one cue of each kind, ending with the later spray; an interval of `0` gives none. The phone builds the same cue from a spray recorded on it, both waiting and already sent (kept for 30 days), and ignores the start time of a re-entry cue so a slow clock cannot hide it. Re-entry cues come first on Home and are never collapsed. It shows them on the zone passport, on field forms with a selected zone and on work orders linked to a zone, with a warning icon in the critical tone. These places also show the age of the list, and ask the worker to check with a supervisor before entering after 24 hours or when the phone clock is more than five minutes behind it. They show no list age, but tell the worker to ask the supervisor, when no list has been downloaded, when the server could not compute the spray cues (the phone then keeps the earlier ones), and when the server does not send spray cues to this person. An agronomist reads crop treatments through their own select policy (`139`).
- **Pond water check (`PondRules`, `PondWaterStatusService`):** `POND_WATER_CHECK` compares the latest current, non-simulated oxygen, temperature, pH and salinity readings of the last 24 hours with the strictest limits of the pond's active and quarantined cohorts, and ends 24 hours after the reading. `aqua.growth@1` uses the same service but treats only oxygen and temperature as unsafe. The mobile feeding form shows the banner above the cohort selector with a button to record a water reading, and says when a newer reading is waiting to be sent. A pond whose cohort profiles have no limits gets no cue; the global pond profiles have no oxygen limit yet.
- **Hold feed (`FeedingRules`, `AquaFeedingRules`):** `HOLD_FEED` starts `fasting_days_before` days before the planned date and ends after that day. Herds come from movement trips still in draft (sale, slaughter or own farm, not there-and-back) with a `planned_on` date; when only tagged animals of a herd travel, the cue names their tags. A herd cue also says how many head travel. Ponds come from active cohorts that use feed and have a planned harvest date, set by a supervisor or above on the web cohort table (`PATCH /api/v1/farms/{farmId}/aquaculture/cohorts/{cohortId}/planned-harvest`). The reminder shows above the herd and pond feeding forms; the livestock text says to keep water available, the pond text does not.
- **Grading and feed tray (`PondRules`):** `GRADE_SIZES` appears every `grading_every_days` of the species (draft: catfish 14, tilapia 30) after the stocking date of an active cohort, for three days, on Home, the pond passport and the web Dashboard. `CHECK_FEED_TRAY` covers every active, fed crustacean cohort and appears only on the mobile feeding form. Molting is not recorded, so the text names it without detecting it.
- **Flock age (`FlockRules`):** a supervisor or above records a placement date and the age then (`PATCH /api/v1/farms/{farmId}/livestock/groups/{groupId}/placement`, offered in the web herd form and on the field livestock page for poultry); herd lists return `placedOn`, `ageDays` and `placedAgeDays`. `BROODING_CHECK`, `FEED_STAGE_CHANGE` (three days) and `LATE_GROWTH_HEAT` use `flock.<species profile code>` of the herd's assigned profile. No date, no profile, no setting or zero heads gives no cue, and nothing shows before the placement date. No flock ages are seeded, so these cues stay hidden until an expert sets them. The placement date is the same `placed_on` that the herd dates endpoint and the milestone estimates use ([§2.59](#s-2-59)); clearing it through either endpoint also resets the placement age to 0.
- **New arrivals and weaning (`ArrivalRules`):** `NEW_ARRIVAL_WATCH` runs for `arrival_watch_days` (draft 14) after a purchase or a movement-trip receipt; each arrival day is its own reminder. `POST_WEANING_WATCH` runs for `post_weaning_watch_days` (draft 14) from the birth date plus `weaning_age_days` of the herd's assigned species profile, per active animal; more than five animals of one herd share one reminder. Both appear on Home, the passports, the livestock feeding form and the web Dashboard. `weaningAgeDays` (`1`–`1000`, nullable) is exposed on `OrgProfileService` (list, versions, clone, publish new immutable version) and `HerdProfileService.ProfileOptionDto`. No global profile has a weaning age yet, so the weaning reminder stays hidden until an org manager sets one on a cloned profile version.
- **Mothers (`MotherRules`, `MotherCareReader`):** `HEAT_CHECK_DUE`, `BIRTH_DUE`, `DRY_OFF_DUE`, `WEANING_DUE` and `REBREED_DUE` are about one active female animal. Each starts three days before its date (the heat check uses `heat_check_soon_days`, draft 3) and ends seven days after it; `BIRTH_DUE` starts 14 days before and lasts until a birth is recorded or the calendar's overdue grace ends. Heat and birth dates follow the breeding calendar, a re-breeding reminder stops once a new mating is recorded, and a date that needs an unset profile trait gives no reminder. They show on Home, the animal and herd passports, the livestock feeding form and the web Dashboard.
- **Tree cues (`TreeRules`):** `TREE_IMMATURE_CARE` (*TBM*) and `TREE_MATURE_CARE` (*TM*) use `blocks.planting_year` and the crop's `age_band_rules` (`PlantationService.resolveAgeBands`; only oil palm has a default). The crop comes from the active batches of the block's zones, or is oil palm when the block has palm harvest or stand records. A block with two tree crops, no planting year, a future year or no bands gets none. They appear on the block passport (also offline) and on the phone's palm harvest form, not on Home or the web Dashboard.
- **Critical crop stages (`CropStageRules`):** a crop profile version may name `critical_stages` in `params` (stage name to `transplanting`, `silking`, `flowering` or `fruit_set`; other values are ignored). `CRITICAL_STAGE` covers an active batch in such a stage, and starts three days before the forecast date of an expected one (same forecast as the stage timelines, so it needs stage durations). It shows on Home, the zone passport, work orders, the web Dashboard and both spray forms, and never blocks saving. No global profile names a critical stage; the sheet in `docs/agronomy-stage-sign-off.md` is for the agronomist, and the dev seed has an unassigned demo corn profile.
- **Time since harvest (`PalmHarvestAgeRule`, `AquaHarvestAgeRule`, `CropHarvestAgeRule`, `CarcassAgeRule`):** `SINCE_HARVEST` lasts `harvest_lookback_hours` (72) from a harvest and carries `commodity`, `harvestedAt` or `harvestedOn`, and `targetHours`. Palm gives per block the oldest harvest entry after the last truck load that took fruit from any of its zones; loads are per zone and not linked to entries, so it reads *Oldest harvest not yet loaded*. Fish covers the harvest events of fed cohorts, wet corn and cocoa the harvest reports of the zone's crop, and carcass the meat lots' slaughter or packing date. Ages show in hours below 48 hours and otherwise in days; a date-only source always shows days. No target hours are seeded, so elapsed time shows without a judgement; a passed target shows in the warning tone. It appears only on the phone's truck-load form (which also counts harvests and loads still queued), above the web harvest load list, and on web dispatches (days from harvest to dispatch; a carcass lot's date is known there only while its reminder lasts).

</details>

---

<a id="s-2-65"></a>

#### §2.65 Photo & Sign-Off for Costly Losses

An organization can ask for a photo and a supervisor's sign-off when a large loss is recorded: a cattle or buffalo death or cull, pond mortality, a harvest write-off, or cold-room spoilage. The loss counts at once and is shown as not final until a supervisor approves or rejects it. A rejection never changes the original entry; it adds an entry that cancels it. All rules are off until an owner or manager sets a limit and switches one on.

<details><summary>Technical detail</summary>

- **Rules (`146`, `LossRuleService`):** `loss_rules` holds one row per organization and loss type. Limits are head for cattle, head and/or kilograms for ponds, bunches for harvest, and kilograms for cold rooms; a rule without a limit cannot be switched on. Changing a rule never flags or clears older records.
- **Flagging (`LossReviewService`):** runs in the same transaction as the loss. The limit is compared with the farm-local day's total for the same herd, cohort, zone, or cold lot, and reaching it flags every entry of that day. A corrected pond entry is replaced by its correction, which is judged again. For cattle and buffalo, deaths and culls of a herd count in one day total, together with heads lost on a movement trip, which count on the day the trip arrives at another farm of the organization: tagged animals reported as died, and untagged heads that did not arrive (died or missing). Trip losses are flagged from the outbox (`TRIP_ARRIVED`, `TripLossHandler`), so they appear shortly after the arrival.
- **Decisions (`LossDecisionService`):** need `supervisor+` with the scope and module of the loss itself. An approval without a finished photo needs a reason, a rejection needs a note, and each loss is decided once. The person who recorded a loss may decide it, and the record then says so.
- **What a rejection adds:** cattle get an `adjustment` event that points to the entry that removed them. A dead tagged animal becomes active again unless it left for another reason; a culled animal or one lost on a trip gets a new record linked to the old one, in the sending herd. Ponds get a voided correction. Cold lots get a `REVERSAL` movement for what is not yet given back. A rejected harvest write-off is left out of the reconciliation, so its bunches wait again and the alert can return.
- **Guards on a cattle rejection:** when heads were added by a manual `adjustment` since the loss, the request is refused (`MANUAL_ADJUSTMENT_SINCE_LOSS`) until it carries `confirmManualAdjustment`; the web shows the number and asks first. Adjustments carry no link to a death, so any later positive manual adjustment of the herd triggers the warning. When another active animal holds the tag or RFID, the request is refused (`ANIMAL_TAG_IN_USE`) until it carries `replacementTag` (and optionally `replacementRfid`); the animal then comes back as a new linked record.
- **Cold-lot reversals:** no positive `REVERSAL`, linked or not, can give back more than was taken from the lot and not yet given back by a reversal or return (`COLD_REVERSAL_EXCEEDS_REMOVED`, `ColdLotBalance`).
- **Recalculation after a rejection:** days already calculated from the day of the loss are queued again: `costing.batch@1` of the herd, pond, or cold lot, and `cold.storage@1` and `cold.unit_cost@1` of the lot's cold rooms.
- **Rejected losses do not count** in the mortality forecast, vaccination head on a day, cohort survival, passports, and harvest reconciliation. Decisions appear in the audit log.
- **Photos:** subject types `livestock_event`, `aqua_event`, `harvest_write_off`, and `cold_movement`, at most five per record, with the access of the record itself. The web derives the upload id from the person, record, and photo, so a retry resumes the same upload.
- **Web:** **Loss sign-off** (`LossReviewPanel.tsx`, `supervisor+`), a waiting count on **Today**, the rules in **Settings**, status badges and **Add photo** on herd and pond events, and **Record spoilage** on the lots, inventory, and sensors pages (`ColdSpoilageCard.tsx`).
- **Phone:** optional photos on the death and pond mortality forms, with a hint when the rule is on. Photos wait until their record is on the server, and move to the new record when a refused death is edited and sent again.
- **API routes:** `GET`/`PUT /api/v1/organizations/{organizationId}/loss-rules`, `GET /api/v1/farms/{farmId}/loss-rules`, `GET /api/v1/farms/{farmId}/loss-reviews`, and `POST /api/v1/farms/{farmId}/loss-reviews/{id}/decision` (`LossController`).

</details>
<a id="s-2-67"></a>

#### §2.67 Government Commodity Reference Prices

The web app shows official Indonesian prices next to the farm's own figures on the batch costing, quotes, harvest and aquaculture pages: the price, unit, market level, agency, region and date, with a warning when the price is more than seven days old. The prices come only from Bank Indonesia (PIHPS) and the Ministry of Trade (SP2KP); nobody can type or upload one. They are for comparison only and never change costs, stock, income, quotes or tickets. A commodity that neither source covers, such as oil palm fruit bunches, catfish, tilapia or vannamei shrimp, shows "—".

<details><summary>Technical detail</summary>

- **Data (`147`):** global tables with no organization column. `commodity_reference_prices` is append-only (`forbid_mutation()`) and unique per agency, source variant, price tier, province, age band and day, so repeating a sync adds nothing and a later government revision of the same day is not applied. Callers under `bumi_api` can only read; the background worker writes with no user context. `province_code` is `NATIONAL` or a 2-digit BPS code; `age_band_years` is reserved for oil palm tables.
- **Feeds (`marketprice/`):** `PihpsBiAdapter` asks for 12 commodities in four tiers (traditional market, modern market, wholesale, producer) and keeps the national and province rows. `Sp2kpAdapter` asks for each variant in `Sp2kpVariantCatalog` and stores one provincial price per day, the mean of the positive kabupaten prices. SP2KP gives no national price. Pork (variant `103`) is never requested and is filtered out again for Halal farms. A feed stops after five failed requests in a row.
- **Worker:** `CommodityPriceSyncWorker`, off unless `BUMI_MARKET_PRICES_SYNC_ENABLED=true`; every 6 hours, last 7 days, provinces from `BUMI_MARKET_PRICES_PROVINCES` (default `12`, Sumatera Utara). Each agency is run and logged separately.
- **API:** `GET /api/v1/farms/{farmId}/reference-prices/benchmarks` (field operator and above; optional `commodityCode`, `priceTier`, `asOf`). Per commodity and tier it returns the farm's province price, or else the national one (`isNationalFallback`), with `isStale` and the latest run per agency (`syncHealth`). A requested commodity without a price comes back with `priceIdr: null`. Managers and owners set or clear `farms.province_code` with `PUT /api/v1/farms/{farmId}/settings` (validated against the 34 BPS codes in `Provinces`, never mutating ledgers, costing, or tickets), and `provinceCode` is exposed on `FarmDto` and `BootstrapFarmDto`.
- **Web:** `CommodityBenchmarkBadge` and `ReferencePriceCard` show `National (HNT)` / `Nasional (HNT)` on HNT fallback, `—` when no official price covers the commodity, and a prompt to set the farm province in Setup when unset. `FarmProvinceField` adds a searchable 34-province selector with `Clear` and `Save province` on the Setup Location tab. The aquaculture page takes the commodity from the selected cohort; the other three pages let the reader choose it.

</details>

<a id="s-2-75"></a>

#### §2.75 Advisory Self-Calibrating Profile Diffs

An advisory calibration workflow compares completed cycle outcomes against predictions and proposes manager-approved immutable `*_profile_version` drafts without auto-publishing or altering active pins.

<details>
<summary>Technical detail</summary>

- **Schema (`152_profile_calibration_proposals.sql`):**
  - `profile_calibration_proposals` stores advisory calibration diffs (`pending`, `approved`, `dismissed`) with a partial unique index preventing duplicate pending proposals per `(organization_id, domain, profile_id, base_version_id, module_key)` and optional `source_run_id` for calculation trace linkage.
  - `profile_calibration_audit` is strictly append-only (`forbid_mutation()` trigger) and records every `proposed`, `approved`, and `dismissed` action with `idempotency_key`, actor, note, and minted version lineage.
  - Row-level security restricts both tables to `manager+` (`auth_has_org_role(organization_id, 'manager')`), with direct writes revoked from `authenticated` and API policies applied via `call public.apply_api_policies();`.
- **Service & API (`ProfileCalibrationService`, `ProfileCalibrationController`):**
  - Deterministic divergence evaluator checks completed cycles (aquaculture FCR from `cycle_scorecards` and crop yield from `flora.yield` vs. realized `trace_lots`) against configurable minimum sample count (`minSamples`, default `3`) and divergence threshold (`thresholdPct`, default `10%`). Insufficient samples or missing inputs yield no proposal (never coerced to `0`, `NaN`, or `Infinity`).
  - Proposes a 50% damped parameter adjustment with sample count, mean error, confidence note, and `isPlaceholder` awareness.
  - Org-scoped manager+ endpoints under `/api/v1/organizations/{organizationId}/profiles/calibration-proposals`: `GET`, `GET /{proposalId}`, `GET /{proposalId}/audit`, `POST /scan`, `POST /{proposalId}/approve` (mints a new immutable `*_profile_version` row via `OrgProfileService.publishVersion` or `aqua_profile_versions` insert, leaving existing active assignments untouched until explicitly reassigned), and `POST /{proposalId}/dismiss` (with append-only audit trail). Write endpoints accept `Idempotency-Key` for safe retry replay.
- **Web UI (EN/ID):** `CalibrationProposalsCard` (integrated on `ProfilesPanel.tsx`) shows proposed parameter diffs, sample counts, mean error with `Traceable` linkage when `sourceRunId` is present, placeholder badges, and manager-only **Mint new profile version** (with `useConfirm` dialog) and **Dismiss** actions.

</details>

<a id="s-2-69"></a>

#### §2.69 Shared-Space / Polyculture Cost Splitting

Co-located operations—such as silvopasture (cattle or poultry under oil palm), *mina padi* (rice and fish), and polyculture ponds—can split shared cost pools across layers using explicit allocation rules (`area_share`, `biomass_share`, `head_share`, or explicit `weight_pct`).

<details>
<summary>Technical detail</summary>

- **Schema (`153_shared_space_cost_rules.sql`):** `shared_space_cost_rules` and immutable `shared_space_cost_rule_layers` (append-only via `forbid_mutation()`) model multi-layer cost-sharing across `batch`, `herd`, and `aqua_cohort` subjects linked to `block`, `zone`, `water_unit`, or `hierarchy_node` references. RLS restricts both tables to `manager+` (`auth_has_farm_role(farm_id, 'manager')`), writes are revoked from `authenticated`, and API policies are applied via `call public.apply_api_policies();`.
- **Service & API (`SharedSpaceCostService`, `FinanceController`):** Supports `area_share`, `biomass_share`, `head_share`, and `weight_pct` (weights must sum to `100` within `0.01`). Missing area, biomass, head counts, or zero denominators stay `null` (`incomplete = true`) with explicit missing keys—never coerced to `0`, `NaN`, or `Infinity`. Modeled biomass sets `isEstimated = true`, and remainder rounding ensures complete allocations sum exactly to the pool cost. Exposed at `GET/POST /api/v1/farms/{farmId}/finance/shared-spaces` and `GET .../shared-spaces/{ruleId}/split?from=&to=` (manager+, `ag_business` enabled, `Idempotency-Key` on writes). Non-breaking trailing fields (`allocationBasis`, `isEstimated`, `sharedSpaceSplits`) are attached to `CostingBatchAnalysisDto` without mutating historical `calculation_runs` or `costing.batch@1` rows.
- **Web UI (EN/ID):** `BatchCostingCard` displays allocation basis, space type, estimated/incomplete badges, per-layer shares and costs, and `Traceable` pool cost linkage.

</details>


---

<a id="domain-9"></a>

<a id="s-2-77"></a>

#### §2.77 Cohort Lineage

A cohort can name the cohorts it came from, such as a herd bred from another herd or a field batch transplanted from a nursery batch. The link records origin only and changes nothing on either cohort.

<details>
<summary>Technical detail</summary>

- **Kinds:** animal groups, aquaculture cohorts, crop batches, nursery batches, and bioconversion batches. A parent must be the same kind as its child, except that a nursery batch can be the parent of a crop batch. A cohort can have several parents.
- **History:** `cohort_lineage_links` (`160`) is append-only. A wrong link is withdrawn with an `unlink` row, and the newest row per pair counts. Self-links are refused, and so is any link that would make the lineage circular.
- **API:** `GET /api/v1/farms/{farmId}/lineage/{type}/{id}` returns the direct parents and children (`field_operator`). `POST .../lineage` and `.../lineage/unlink` need `supervisor` or above and an `Idempotency-Key`. Both ends need the cohort kind's farm scope and organization module.
- **Returned for each cohort:** code, its own pinned profile version, start date, and the codes of trace lots made from it (animal groups and crop batches). A value that is not known is `null`.
- **Web:** the herd asset passport shows an "Origin & offspring" section with "Came from" and "Gave rise to". There is no screen for adding a link, and no mobile screen.
- **Not included:** cost is not carried from parent to child.

</details>

<a id="s-2-78"></a>

#### §2.78 Bee Colonies

A bee herd can be managed hive by hive. A supervisor splits a hive into a new one, anyone in the field records what an inspection showed, and honey is credited to the hive it was taken from.

<details>
<summary>Technical detail</summary>

- **A hive is a registered animal:** each hive is a row of `lvs_animals`, and its tag is the hive's name. The herd's head count is the number of hives. This applies to any herd whose assigned species profile has `tracking_mode = 'colony'`, not to a fixed species.
- **Split:** adds a hive with `parent_colony_id` set and one `birth` event for one head, in one transaction under the herd lock. It is refused for a hive that is no longer active, for a date before the hive started, and for a name that an active animal on the farm already has. A hive without a start date cannot be split before the day it was registered.
- **Inspections:** `colony_inspections` (`161`) is append-only and holds queen seen, brood, food stores, temperament, pests, and a note. Every finding is optional, but at least one is needed. A wrong inspection is corrected by a later row that names it, and each row can be corrected once.
- **Honey per hive:** a honey or beeswax `output` event can name a hive in `animal_id`, and the hive stays active. The herd's quarantine and withdrawal rules still apply, and the production lot is made as before. The weight is `null` when nothing was recorded in the period or when part of it was not recorded in kilograms. Honey and inspections dated before the hive started are refused.
- **Lost or merged hives** use the existing head events for a death or a cull. A hive that comes back on the same farm after a rejected loss keeps its parent, honey, and inspections.
- **API:** `GET /api/v1/farms/{farmId}/colonies?from=&to=` (`field_operator` or vet; the last year by default), `POST .../colonies/{colonyId}/split` (`supervisor`), and `POST .../colonies/{colonyId}/inspections` (`field_operator`). Both writes need an `Idempotency-Key`. Honey uses the herd event route.
- **Web:** Livestock has a "Bee colonies" tab. Hives are first registered with the animal form under Operations. The web form does not correct inspections.
- **Not included:** there is no phone screen for hives.

</details>

<a id="s-2-79"></a>

#### §2.79 Multi-Strata Cropping & Pond Water Layers

A land zone with an active main crop can hold additional crop layers (`canopy`, `middle`, `ground`) and record harvests per layer without altering the main crop's water, fertilizer, or stage calculations. Polyculture ponds can also label each cohort with its water layer (`surface`, `midwater`, `bottom`).

<details>
<summary>Technical detail</summary>

- **Crop layers (`batches.stratum`, `162`):** the main crop keeps `stratum = null` and `subarea_key = ''`. Secondary layers use `subarea_key = 'layer:' || stratum` (`canopy`, `middle`, `ground`), so `batches_no_overlap` prevents two active or planned crops in the same layer at the same time.
- **Reader isolation:** water balance, NPK feed, `CropHarvestAgeRule` (for untargeted harvests), `TreeRules`, and `MilestoneEstimatorService` remain scoped to the main crop (`subarea_key = ''`). `CropProtectionCatalogService` checks all active/overlapping layers on the application date and applies the strictest PHI override. `CycleCloseService`, `CostingBatchTrigger`, and `PassportService` list and process every layer with its stratum label.
- **Harvest per layer (`harvest_reports.batch_id`):** optional `batchId` on `HarvestRequest` links a harvest and its `trace_lots.source_batch_id` (and `costing.batch@1` output) to that specific layer, rejecting batches from another zone or dates outside the batch period with `409`. Omitting `batchId` continues to credit the active main crop.
- **Pond water layers (`aqua_cohorts.water_layer`):** optional `surface`, `midwater`, or `bottom` label allowed only when `culture_mode = 'polyculture'` (`400` otherwise). `sub_slot_key` remains the uniqueness key for sharing a pond, so multiple cohorts may share a water layer.
- **API:** `GET /api/v1/farms/{farmId}/zones/{zoneId}/layers` (`field_operator`, `crop` scope, `field_ops` module) and `POST /api/v1/farms/{farmId}/zones/{zoneId}/layers` (`manager`, `Idempotency-Key` required).
- **Web:** `ZoneLayers` in the zone workspace displays all active/planned layers with a notice that water, fertilizer, and stage calculations cover the main crop only, plus a manager form to plant a layer. `AquaculturePanel` adds the water-layer selector for polyculture cohorts and displays it in the cohort table.
- **Not included:** water and fertilizer needs of lower crop layers are not calculated, and there are no phone screens for strata.

</details>

<a id="s-2-80"></a>

#### §2.80 Days of Grazing Left

The paddock table shows for how many more days the grass in a paddock feeds the herds in it. Supervisors record grass measurements, and managers enter the daily need of each herd and the grass that must stay. Nothing is assumed: a missing figure shows `—` with the reason.

<details>
<summary>Technical detail</summary>

- **Recorded facts:** `forage_measurements` and `herd_forage_needs` (`163`) are append-only. A measurement is made by cutting and weighing, with a plate meter, or by eye, and a measured zero is kept as zero. A wrong measurement is replaced by a later row of the same paddock that names it in `corrects_id`, once. For a herd's need, the latest date on or before the day applies, then the latest entry, and every need states its source. The minimum to leave is `blocks.min_residual_kg_dm_ha`.
- **Calculation:** `ForageMath` holds the formula in [Part 1](#s-1-6). All herds in the paddock count together, a herd without heads is ignored, and one herd without a need makes the result unknown.
- **Which measurement counts:** the latest one that is not corrected and was taken on or after the last day a herd entered or left the paddock. An older one is ignored because the grass has been eaten from since.
- **Missing inputs:** `NO_MEASUREMENT`, `NO_MIN_RESIDUAL`, `NO_AREA`, `NO_HERD`, `NO_NEED`. The first one that applies is returned, in this order.
- **API:** `GET /api/v1/farms/{farmId}/forage/budget?asOf=` (the same access as paddock rest), `POST .../forage/measurements` (`supervisor`), `POST .../forage/needs` and `PUT .../forage/paddocks/{blockId}/min-residual` (`manager`). Every write needs an `Idempotency-Key`. Head counts are always the current ones, also for an earlier `asOf`. The current daily need is also applied to the days since the measurement, so a need or head count that changed in between shifts the result.
- **Web:** the paddock rest table under Livestock insights has a "Grazing days left" column, and the three forms are below it.
- **Not included:** grass growth is not estimated, and there is no phone screen.

</details>

### Domain 9 — Web App Guide

<a id="s-2-39"></a>

#### §2.39 Web Navigation Registry, Access Gating & Complete 35-View Reference

A single declarative registry (`frontend/src/lib/menuRegistry.ts`) governs sidebar navigation, URL hash-route guards (`App.tsx`), and `Ctrl+K` Quick Search hits across all **35** web views in **6** navigation groups, hiding any view whose minimum role, farm scopes, active module switches, or single-farm selection requirements are not satisfied.

<details><summary>Technical detail</summary>

- **Client-side gating contract:** `MENU_REGISTRY` mirrors backend `FarmAccessGuard` + `org_module_configs` for clean UX (while backend Java guards and PostgreSQL RLS remain authoritative). `COMPANY_SCOPES` = `crop | livestock | inventory | equipment | field_ops | commerce`; `LOT_SCOPES` = `crop | livestock | post_production | commerce`.
- **Complete 39-view registry (`frontend/src/lib/menuRegistry.ts`):**

| Nav Group | View ID | Menu Label (EN) | Min Role | Required Scopes (`all` or any listed) | Required Module Switch | Single-Farm Required | Primary Purpose |
|---|---|---|---|---|---|---|---|
| `today` | `Dashboard` | Today | `field_operator` | — | — | No | Role-tailored overview, getting-started checklist, weather, 7-day risk forecast, top alerts |
| `today` | `Alerts` | Alerts | `field_operator` | — | — | No | Paginated anomaly & compliance alerts, transition history, bilingual playbooks |
| `today` | `Losses` | Loss sign-off | `supervisor` | `livestock`, `aquaculture`, `crop`, `inventory`, `sensors` | — | Yes | Costly losses waiting for sign-off, their photos, and past decisions |
| `today` | `Morning` | Morning round | `field_operator` | `water` | — | Yes | Missing daily readings, pending irrigation approvals, overdue tasks, shift handovers |
| `today` | `Calendar` | Calendar | `field_operator` | — | — | Yes | Month view of work orders, irrigation plans, and vaccinations due |
| `land_water` | `Zones` | Zones | `field_operator` | `water` | — | No | Zone water-balance snapshots, daily input form, salinity/line diagnostics, `TraceDrawer` |
| `land_water` | `Compare` | Zone comparison | `field_operator` | `water` | — | Yes | Cross-farm normalized KPIs (alerts/100 ha, water stress %, sensor staleness) |
| `land_water` | `Irrigation` | Irrigation | `field_operator` | `water` | — | Yes | Auto-suggested & manual irrigation plans, approval/reject-replace, events, pump/power capacity |
| `land_water` | `Map` | Map | `field_operator` | `map` | — | Yes | PostGIS MapLibre workspace, GeoJSON/KML/SHP/GPKG import-export, hydraulics, terrain, NDVI, GPS trails |
| `land_water` | `Sensors` | Sensors | `field_operator` | `sensors` | — | No | Live/rolled-up telemetry charts, dew point, soil probe residual diagnostics |
| `land_water` | `WatchStation` | Watch Station | `field_operator` | `sensors` | `water_iot` | Yes | Advisory-only IoT monitor: health KPIs, live tracker map, Needs Attention queue, approve-plan & dispatch-crew actions |
| `land_water` | `Actuation` | Actuation | `manager` | `sensors` | `iot_actuation` | Yes | Opt-in non-advisory control console (default OFF): rules, runtime caps, two-step emergency stop, immutable command/ACK log |
| `land_water` | `Fire` | Fire watch | `field_operator` | `field_ops` | `field_ops` | Yes | Canadian FWI danger codes, dry-day counters, NASA FIRMS hotspots, patrol checkpoints & logs |
| `crops` | `Crops` | Crops | `field_operator` | `crop` | `crop_plantation` | Yes | Crop batches, `ZoneAgronomyCard` (`GDD`/`VPD`/risk/FAO-33), NPK ledger, scouting, PHI, hydroponics |
| `crops` | `Palm` | Palm harvest | `field_operator` | `crop` | `crop_plantation` | Yes | Oil palm FFB rounds, yield/palm, rotation, perennial stands & age bands, nursery, replanting |
| `crops` | `Harvest` | Harvest check | `supervisor` | `crop` | `crop_plantation` | Yes | FFB truck loads, mill weighbridge tickets, `harvest.trip@1` / `harvest.block@1`, grading & ticket prices |
| `crops` | `Fertilizer` | Fertilizer | `field_operator` | `inventory`, `crop` | `inventory` | Yes | Homemade compost batches, QA logs, `circular.compost@1` analysis, internal credits, SKU packing & sales |
| `animals` | `Livestock` | Livestock | `field_operator` | `livestock` | `livestock` | Yes | Pens, herds, dated species profiles, THI/crowding, ration/feeding shortfalls, breeding, vaccination, trips, Qurban, manure/biogas, cold-chain carcass |
| `animals` | `Aquaculture` | Aquaculture | `field_operator` | `aquaculture` | `aquaculture` | Yes | Ponds/cages, polyculture cohorts, profile limits, `TAN`/`NH3-N` water quality, feed shortfalls, `aqua.growth@1`, harvest grades & FCR |
| `work_stock` | `Work` | Work | `field_operator` | `field_ops` | `field_ops` | Yes | Work orders, checklists, photos, equipment/service reminders, crews, attendance & piecework |
| `work_stock` | `Reports` | Reports | `field_operator` | `field_ops` | `field_ops` | Yes | Bilingual structured field report templates, submitted reports & photo attachments |
| `work_stock` | `Inventory` | Inventory | `field_operator` | `inventory` | `inventory` | Yes | Warehouses, bins, items, FEFO stock ledger, reservations, lot holds & circular internal transfers |
| `work_stock` | `Lots` | Production lots | `field_operator` | `LOT_SCOPES` | — | Yes | `trace_lots` registry, parent/child genealogy graph, quarantine/hold status |
| `work_stock` | `Bioconversion` | Bioconversion & Mushrooms | `field_operator` | `bioconversion` | `bioconversion_substrate` | Yes | Bioconversion and mushroom substrate batches, events, and outputs ([§2.48](#s-2-48)) |
| `work_stock` | `PostProd` | Post-prod | `field_operator` | `post_production` | `post_production` | Yes | Bulk silos/rooms, grading runs, processing mass balance, CoA records, recall tree & bulk handoffs |
| `work_stock` | `Commerce` | Commerce | `field_operator` | `commerce` | `commerce_b2b` | Yes | Buyers/suppliers, contracts, quotes, sales orders, dispatch documents, weighbridge dispatches, invoices & accounting CSV batches |
| `work_stock` | `Finance` | Finance | `manager` | `COMPANY_SCOPES` | `ag_business` | Yes | Seasonal budgets, expenses, allocation policies, enterprise margin & `costing.batch@1` break-even |
| `company` | `Company` | Company | `manager` | `COMPANY_SCOPES` | `ag_business` | Yes | Multi-farm executive KPIs, cost breakdown, machine risk & interactive what-if margin simulator |
| `company` | `Team` | Team | `owner` | — | — | No | Organization members, email invites, per-farm roles, 12-scope editor & soft revocation |
| `company` | `Modules` | Modules | `owner` | — | — | No | Organization-level switches for all 11 domain modules |
| `company` | `Settings` | Settings | `manager` | — | — | No | Organization defaults (`org_settings`) and effective-dated `calc_config_versions` thresholds |
| `company` | `Profiles` | Profiles | `manager` | — | — | No | Global template viewer and private organization profile cloning/versioning |
| `company` | `AuditLog` | Audit log | `manager` | — | — | Yes | Chronological read-only farm audit feed across runs, approvals, holds, stock & admin changes |
| `company` | `Compliance` | Compliance | `field_operator` | — | — | Yes | Active withdrawal, pre-harvest, and lot holds with CSV export ([§2.51](#s-2-51)) |
| `company` | `Setup` | Field setup | `field_operator` | — | — | Yes | Guided onboarding wizard for farms, blocks, zones, batches & water networks without SQL |
| `company` | `Devices` | Devices | `field_operator` | `sensors` | — | No | IoT device provisioning, key rotation, attachment history, staleness & battery health |
| `company` | `Labels` | Labels | `field_operator` | — | — | Yes | Printable QR asset sticker sheets (`bumi://v1/{type}/{id}`) for zones, pens, ponds, equipment & lots |
| `company` | `Help` | Field guide | `field_operator` | — | — | No | Bilingual non-diagnostic Care Encyclopedia covering crops, soils, livestock & aquaculture |

</details>

<a id="s-2-40"></a>

#### §2.40 Web Design System, Localization, Resilience & Visual Assets

The web interface uses shared accessible UI primitives, light and dark semantic color tokens with zero raw hex codes, 100% English and Bahasa Indonesia translation parity (`5,478` keys), on-demand loading of pages and languages, fault-isolating error boundaries, repeat-safe write keys, and local estate photography. Dialogs keep keyboard focus inside, releasing any hold asks for confirmation first, and **Today** loads each farm from a single overview request. Alert cards and map zone panels open the calculation trace in one click, wide tables turn into stacked cards on narrow screens, and colors and text sizes are built for readability.

<details><summary>Technical detail</summary>

- **Design system & tokens:** Reusable primitives live in `frontend/src/components/ui/` and consume semantic palettes exclusively from `frontend/src/theme/colors.ts` across light and dark modes (persisted per browser with OS preference fallback). Brand SVG marks and curated local farm photo strips (`assets/`) decorate domain headers without external CDN calls.
- **Localization & formatting:** `frontend/src/i18n/en.ts` and `id.ts` maintain `5,478` matching keys verified by `i18n.test.ts`, defaulting `field_operator` sessions to Bahasa Indonesia (`id`) and `manager`/`owner` sessions to English (`en`), paired with locale-aware number, currency, and farm-timezone date formatting (`farmDate.ts`).
- **Resilience & retry safety:** `App.tsx` code-splits heavy views via `React.lazy` + `<Suspense>`, wraps route panels in `ErrorBoundary.tsx` so an isolated render error never blanks the shell, loads farms progressively with per-farm retry banners, drops stale async responses on rapid zone switches, and routes idempotent writes through `sendHeld` (`lib/idempotency.ts`) so retrying a timed-out click reuses the same `Idempotency-Key`.
- **First load:** the sign-in page downloads the app shell and one language. `i18n/index.ts` imports `en.ts` and `id.ts` on demand (`loadLocale`); `t()` stays synchronous, `main.tsx` loads the stored language before the first render, and a switch changes the page only once the other file has arrived, so without a connection the page keeps its language. Publishing a report template loads both, because it stores both labels. Pages, charts and the care encyclopedia load on demand. `npm run check:bundle`, run after a build, fails when the scripts loaded at start exceed 430,000 bytes, a chart library is among them, or an image exceeds 400,000 bytes.
- **Farm overview:** `GET /api/v1/farms/{farmId}/overview` (`FarmAccessGuard`, `map` scope) returns the farm summary, every active zone's latest water balance (read in one statement), unresolved alerts, and irrigation plans waiting for a person (`suggested`, `pending_approval`). Alerts need the `field_ops` scope and plans the `water` scope; a part outside the caller's scope is `null`, and **Today** shows `—` rather than a zero count.
- **Calculation-trace triggers:** `TraceButton` (**View trace** / **Lihat perhitungan**) opens `TraceDrawer` from alert cards, the dashboard action queue, the map zone inspector, and the Digital Twin zone table. The alerts API sends each alert's nullable `lastRunId`; alert cards and the action queue show the button whenever it is present and the user holds the `water` scope on that farm, which opening a trace requires. Formula step titles are localized (`traceStep.*`), and a step without an entry reads as words rather than its snake_case ID.
- **Stacked cards below `640px`:** `TableCard` and `CardTable` (`components/ui/`) copy each column header onto its cells as `data-label`, and `theme.css` shows every row as a card with touch-sized controls. The print-only trip sheet keeps its table layout.
- **Contrast & text scaling:** `theme/contrast.test.ts` checks text tokens at `4.5:1` (WCAG AA) and control borders at `3:1` in both themes. Font sizes are in `rem` with a `0.75rem` minimum, so they follow the browser's font-size setting.
- **Accessibility & labels:** `FocusTrap` (in `components/ui/`) keeps `Tab` / `Shift+Tab` inside open dialogs, closes them on `Escape`, and returns focus to the trigger. `<html lang>` follows the `en`/`id` switch. Releasing a lot, stock, quarantine, fertilizer, or manure hold requires a confirmation dialog. Work-order status and priority are shown as translated labels.

</details>

---

<a id="domain-10"></a>

### Domain 10 — Mobile App Guide

<a id="s-2-41"></a>

#### §2.41 Mobile Screens, Offline SQLite Queue & Sync Conflict Policies

Built for plantations, pens, and ponds without cellular coverage, the Flutter app caches assigned farm master data in an encrypted local SQLite database (`LocalDatabase`), lets crews complete 30 types of field mutations and multi-photo attachments offline across 34 screens, and synchronizes automatically in group order when connectivity returns. **Home** shows a water-advice card per zone and a list of what is still missing today, half-typed forms survive the app being closed, and the sync sheet lists what the server accepted today. Tapping an alert opens **Alert Detail** with live status history, tap-to-open map location fallback, and a pre-filled **Create work order** handoff for supervisors; **Supervisor Tools** in the field launcher adds offline-capable work-order creation, soil test entry, effective-dated irrigation line and power-limit records (manager+), material reservations, and circular internal transfers.

<details><summary>Technical detail</summary>

- **Core mobile screens (`mobile/lib/features/`):**
  - *Home, Navigation & Sync:* `HomeScreen`, `FieldOpsLauncherScreen` (with role-gated **Supervisor Tools** section), `SyncSheet` (`widgets/ui/bumi_sync_banner.dart`, `sync_status_pill.dart`), `ProfileScreen`.
  - *Tasks, Reports, Fire & Scan:* `TasksScreen`, `WorkOrderScreen`, `CreateWorkOrderScreen` (priority `low`/`normal`/`high`, optional assignee via `GET /farms/{farmId}/members`, scoped target picker, dynamic checklist builder, `FormDraftStore` draft persistence), `ReportScreen`, `FireScreen` + `StopForm`, `ScanScreen` (camera QR + NDEF NFC tag dispatch).
  - *Water, Crops & Oil Palm:* `OpsScreen` + `OpsForms` (readings, irrigation events/plans, crop observations, treatments, harvests), `SoilTestFormScreen` (EC_e, available N/P/K, organic N, unit/basis, depth, bulk density; blank stays `null`, all-blank rejected), `LineAttributeFormScreen`, `PowerLimitFormScreen` (supply max kW limit and pump rated kW load converted to W; manager+ & `water` scope), `IrrigationPlansScreen`, `HarvestForms`, `TruckLoadScreen`, `MillTicketScreen`.
  - *Livestock & Aquaculture:* `OpsScreen` livestock/manure/biogas forms, `InternalTransferFormScreen` (`POST /farms/{farmId}/transfers` with `Idempotency-Key`), `VaccinationDueScreen`, `TripsScreen`, `TripDetailScreen`, `AquaScreen`, `AquaForms`.
  - *Alerts, Sensors, Map, Stock, Equipment & Guides:* `AlertsScreen`, `AlertDetailScreen` (severity/status header, `WhyFlagExpander`, cached-geometry tap-to-open map location card with offline fallback, live `GET /farms/{farmId}/alerts/{id}/transitions` timeline with offline fallback, ack/resolve, and pre-filled `CreateWorkOrderScreen` handoff for `supervisor+`), `SensorsScreen`, `SensorDetailScreen`, `FarmMapScreen`, `StockScreen`, `MaterialRequestScreen` (`POST /farms/{farmId}/inventory/reservations` with `Idempotency-Key`), `EquipmentScreen`, `CareGuideScreen`, `FieldDrillsScreen`, `DrillRunnerScreen`.
- **Sync traffic (`phone_cache.dart`, `GET /api/v1/farms/{farmId}/phone-cache`):** one request returns each active zone's moisture reading of the farm-local day and latest accepted water balance, the herds fed that day, and the farm's open and recently closed trips with their detail. A part outside the caller's scope or the organization's modules is `null`, and the phone keeps what it had; an empty list clears it.
- **Retry timer:** the two-minute retry runs only while a queued record or photo could still be sent. A refused record, the records it holds back in its group, and a refused photo wait for a person.
- **Cached lists in memory:** `LocalDatabase` keeps each decoded list until a write or a wipe changes it, so reloading a screen does not decode every list again.
- **Water advice & daily checklist (`features/home/today_logic.dart`, `today_sections.dart`):** each zone card shows soil moisture, recommended irrigation in mm, run minutes, a source badge, and shortcuts to **Log Irrigation** and **Log Reading**; unknown values read `—`, never `0`, and there are no pump controls. **Still missing today** lists zones without a reading and herds without a feeding on the farm-local date, counting cached server records and this phone's queued or accepted entries. Zones are those named by the user's open work orders, or all zones if none is named. Both are only as fresh as the last sync. On Home the list shows three entries of each kind; **Show all** opens the full list in a bottom sheet.
- **Crash-safe drafts (`core/db/form_draft_store.dart`):** daily reading, irrigation, feeding, field report, work-order creation, aquaculture water readings, events and pond preparation, mill ticket, truck load, stock usage, and fire patrol stop forms save each change to the encrypted database under `draft:<userId>:<formKey>`, offer to clear it when reopened (**Draft restored · Clear**), and remove it on save or queue. **Discard** on the unsaved-changes dialog deletes the draft. A restored mill ticket, truck load, pond preparation, or fire stop keeps the time it was typed, and a fire stop also keeps its position (a stop drafted before the GPS fix takes the live position and time); a saved choice that is no longer offered is not sent. A camera photo that Android returns after killing the app goes only to the form that opened the camera (field report, mill ticket, fire stop). Sign-out and user switch wipe all drafts.
- **Sent today:** the sync sheet lists the signed-in user's server-accepted entries of the farm's current day with type, target, time, and a synced badge; photo uploads are not listed.
- **Thirty offline-queued mutation types & conflict policies (`sync_engine.dart`, `sync_sheet.dart`, `aqua_forms.dart`):**
  - *Append-only (`ConflictPolicy.appendOnly`):* `field_reading`, `irrigation_event`, `irrigation_plan`, `crop_observation`, `crop_treatment`, `harvest_report`, `palm_harvest`, `truck_load`, `mill_ticket`, `livestock_event`, `equipment_log`, `field_report`, `fire_patrol`, `fire_stop`, `fire_finish`, `work_order_create`, `soil_test`, `irrigation_line_attribute`, `power_limit`, `power_load`, `internal_transfer`, plus aquaculture water readings and cohort events (`stocking`, `sampling`, `mortality`, `feeding`, `treatment`, `partial_harvest`, `full_harvest`, `cutting_harvest`, `drying_yield`).
  - *Server state-machine (`ConflictPolicy.serverFsm`):* `work_order_start`, `work_order_checklist`, `work_order_complete`, and `alert_action` (the policy exists, but the phone queues no alert action; alerts are acknowledged and resolved online).
  - *Biosecurity / compliance gate (`ConflictPolicy.biosecurityGate`):* `animal_movement`, `harvest_release` (surfaces side-by-side conflict details if a retroactive PHI or withdrawal hold landed while offline).
  - *Stock ledger (`ConflictPolicy.stockLedger`):* `consumption_intent` and `inventory_reservation` send their persisted `Idempotency-Key` header and retry automatically with exponential backoff on transient network drops, timeouts, or `5xx` responses, while stopping immediately on genuine `409` conflicts or `400`/`403`/`404`/`422` server refusals without infinite retry loops.
- **UI & localization:** Reusable primitives in `mobile/lib/widgets/ui/` using light/dark tokens from `app_colors.dart` (zero raw hex) and `1,360` matching EN/ID keys in `mobile/lib/l10n/app_{en,id}.arb`.
- **Typefaces:** the phone app bundles Plus Jakarta Sans for all text and Fraunces for the sign-in headline, the same families as the web, so it looks the same without a connection.
- **Outdoor legibility guardrails (`mobile/test/typography_contrast_test.dart`):** no text is smaller than `12px`, including theme label styles. Tested text token pairs meet `4.5:1` and icon or accent colors meet `3:1` in both themes; status colors used as text take their dark variants, and the light `muted`, `ok`, and `warning` tokens are tuned separately from the web palette. The tappable sync pill is `48dp` high.

</details>

<a id="s-2-42"></a>

#### §2.42 Shift PIN, Biometric Unlock, Queue Ownership & Release Hardening

After one online sign-in, field operators set a 6-digit Shift PIN (and optional OS fingerprint/Face ID unlock) to reopen the app offline across shift restarts. Every queued offline record and cached view is strictly isolated to the signed-in user ID, stale offline caches display explicit age banners, and Android release builds fail closed unless a production signing keystore is configured.

<details><summary>Technical detail</summary>

- **Offline unlock (`offline_pin_screen.dart`):** Derives a `PBKDF2-HMAC-SHA256` verifier with random salt stored in platform secure storage, enforcing exponential cooldowns and wipe-after-max-attempts protection against brute-force guessing, paired with optional `local_auth` biometric unlock.
- **Crew switch (**Profile → Switch person**, also on the sign-in screen):** everyone who signed in on the phone and set a Shift PIN keeps their own PIN, refresh token and farm roles. Switching works offline inside that person's own grace window; five wrong PINs remove them until their next online sign-in. A refresh answer is stored for the account it belongs to, never for whoever holds the phone. Downloaded caches are cleared when the next person's farms, roles or scopes differ. **Sign out** removes only the person signing out.
- **Queue ownership & data freshness:** `LocalDatabase` tags every unsent mutation and staged attachment chunk with `owner_user_id`; signing in as a different user hides and refuses to transmit another operator's pending queue, preventing misattributed audit rows. Cached master data tracks last-sync timestamps and displays a freshness warning banner when offline beyond threshold hours.
- **Release build guard (`mobile/android/app/build.gradle.kts`):** `assembleRelease` and `bundleRelease` refuse to sign with the debug key and abort with a clear configuration error unless `android/key.properties` or `BUMI_KEYSTORE_*` environment variables are supplied.

</details>

<a id="s-2-43"></a>

#### §2.43 Mobile Field Coach, Visual Guides, Mixing Helpers & 60-Second Field Drills

Embedded directly inside offline field forms, the Care Guide, and alert cards, Mobile Field Coach provides just-in-time *"Cara Benar"* SOP drawers (core and post-harvest), offline visual grading cheat sheets, zero-coercion sprayer dilution and feed ration calculators, plain-language *"Why did this flag?"* alert explainers, and ten 60-second bilingual field drills (six core and four post-harvest) with user-scoped local skill badges.

<details><summary>Technical detail</summary>

- **Components (`mobile/lib/features/field_coach/`):**
  - *Just-in-Time `"Cara Benar"` SOP Drawer (`sop_data.dart`, `cara_benar_sheet.dart`):* 48dp+ `FieldCoachChip` (with optional custom `label`) + `BumiBottomSheet` on Livestock Feeding (adapted by herd species/purpose), Crop Spraying, Aquaculture Water Reading, Crop Harvest, and Oil Palm Harvest, plus five post-harvest SOPs (*Cocoa fermentation*, *Coffee fermentation*, *Paddy drying*, *Carcass chilling*, *Compost turning*) mapped from `COCOA`, `COFFEE`, and `PADI` zone `cropCode` via `postHarvestTopicForCrop` on the harvest form and listed under **Post-harvest guides** (*Panduan pascapanen*) in `CareGuideScreen`. Each SOP shows 4 concise steps with no numeric limits, a *"Watch out for..."* (*Hindari kesalahan ini*) warning card, and a deep link to `CareGuideScreen`.
  - *Offline Visual Field Guides (`visual_guides_sheet.dart`, `post_harvest_guides.dart`):* Zero-network vector/swatch sheets for **Body Condition Score (BCS 1–5)** (`BcsGuideSheet`), **Oil Palm FFB Ripeness (*Fraksi 00–5*)** (`PalmFraksiGuideSheet`), and **Pond Water Color & Fish/Shrimp Stress Cues** (`PondWaterGuideSheet`), plus one data-driven `PostHarvestGuideSheet` covering **Cocoa cut test**, **Paddy dryness check**, **Carcass surface check** (explicitly non-diagnostic; does not replace meat inspection), and **Compost squeeze test**, accessible from `CareGuideScreen` when domain is `all`.
  - *Pure Mixing & Ration Split Helpers (`field_coach_math.dart`, `mixing_ration_sheet.dart`):* `SprayerDilutionSheet` (`15 L` / `16 L` / `20 L` knapsack presets + custom tank dose calculator) and `RationSplitSheet` (per-head or total-batch forage/concentrate split) that reject blank/`<= 0`/`NaN` inputs without coercing blanks to `0`, populating form quantity only on explicit user tap.
  - *"Why Did This Flag?" Micro-Explainers (`flag_explainers.dart`, `why_flag_expander.dart`):* Offline EN/ID cause-and-next-step expanders on `AlertsScreen` and PHI/withdrawal hold banners covering 16 compliance, fauna, aquaculture, and water/agronomy flags.
  - *60-Second Field Drills (`drills/`):* Ten 3-question offline drills grouped by `DrillPack` (`core`: *Safe Spraying & PHI*, *Smart Livestock Feeding*, *Heat Stress & Withdrawal Safety*, *Oil Palm Ripeness & Loose Fruit*, *Pond Water & Fish/Shrimp Stress*, *Honest Field Records: Zero vs. Missing*; `postHarvest`: `cocoa_coffee_fermentation`, `paddy_drying`, `carcass_chilling`, `compost_turning` with no numeric limits) persisted per `userId` in `LocalDatabase` (`field_drills:<userId>`, cleared on sign-out). The hub summary card and `ProfileScreen` tile count `DrillPack.core` only so existing core badge counts stay at `6 / 6`, while the **Post-harvest** (*Pascapanen*) hub section tracks its own `0 / 4` count.
  - *Text-scaling guardrails:* widget tests render all 10 drills, all 10 `Cara Benar` sheets, visual guides (including all 4 post-harvest guides), calculators, and the *"Why?"* expander at `1.3x`, `1.4x`, and `1.5x` on a `360×640` screen in EN and ID with no layout overflow, verify zero digits in post-harvest SOP/guide/drill copy, and check that `field_coach/` imports no network code.
  - *Opt-in badge sharing & Crew Readiness (`116`, `fielddrills/`, `drill_sharing.dart`, `DrillReadiness.tsx`):* Off by default per person and per farm (`drill_share:<userId>:<farmId>`, wiped on sign-out). Turning sharing on queues `field_drill_sharing` (`true`) followed by `field_drill_badges` (earned `passed` badges and `lastPractisedAt` only — never scores or failed attempts). Turning sharing off deletes the `field_drill_shares` row and cascades `field_drill_badges` (deliberate exception to append-only for voluntary personal data); `/badges` locks the share row (`for update`) first so queued uploads sent after opt-out store nothing. On web, the supervisor-only **Readiness** (*Kesiapan*) tab in `WorkPage` displays members in server name order with a coaching-only notice, shows **Not shared** (*Tidak dibagikan*) for non-sharers and **Other drill** (*Latihan lain*) for unknown IDs, reports coverage against sharing members only, and renders no percentages when nobody shares.
  - *API routes:* `POST /api/v1/farms/{farmId}/field-drills/sharing`, `POST /api/v1/farms/{farmId}/field-drills/badges`, `GET /api/v1/farms/{farmId}/field-drills/mine` (`field_operator+`, own rows only), `GET /api/v1/farms/{farmId}/field-drills/readiness` (`supervisor+`, active members from `MemberService.list`). Both POST endpoints use `IdempotencyService.executeAtomic`.

</details>

<a id="s-2-44"></a>

#### §2.44 Morning Briefing: WhatsApp Text, A4 Print & Offline Mobile Copy

The web **Today** and **Morning round** pages offer **Copy for WhatsApp** (*Salin untuk WhatsApp*) and **Print A4** (*Cetak A4*), and the mobile Home screen offers **Copy Briefing** (*Salin Ringkasan*) that works offline. The briefing is a concise EN/ID summary of priority alerts, zones needing water, work waiting for action, and missing data. It needs no messaging API key and controls no equipment.

<details><summary>Technical detail</summary>

- **Formatter (`frontend/src/lib/morningBriefing.ts`):** `buildBriefing` produces the localized parts shared by the WhatsApp text (`formatMorningBriefing`) and the A4 sheet, with zero raw enum codes.
  - Non-`RESOLVED` alerts are grouped `CRITICAL` → `WARNING` → `INFO`, then `OPEN` before `ACKNOWLEDGED`, most recently seen date and zone code. Zones needing attention list `CRITICAL` before `STRESS`.
  - Further sections: `suggested` / `pending_approval` irrigation plans, open work orders past the farm-local due date (highest priority first), livestock and aquaculture unsettled feedings, and each farm's latest shift handover note.
  - A section is omitted when empty or when no shown farm has its module, and reads *Unavailable* when it failed to load or the account lacks the role or scope. Unknown values show `—`, never `0`, and the all-clear line appears only when nothing needs action and nothing is unknown.
  - The handover's stored snapshot counts are not repeated, because the server stores `0` for areas it could not count.
- **Data (`frontend/src/lib/briefingData.ts`):** `loadBriefingExtras` fetches the extra sections from existing endpoints according to each farm's modules, scopes, and role. One failed or out-of-scope source makes that whole section unavailable, so a partial list is never shown.
- **Web UI (`components/BriefingActions.tsx`, `MorningBriefingPrint.tsx`, `briefingPrint.css`):** Both buttons stay disabled until the sections have loaded. Printing mounts a monochrome A4 portrait sheet (12 mm margins, page-break guards, advisory footer) that is never visible on screen. Logging a handover on Today refreshes the sections.
- **Mobile (`mobile/lib/features/home/morning_briefing_formatter.dart`):** A pure formatter builds the same localized EN/ID text from cached alerts, zone water advice, overdue work orders, zones and herds still missing today's entry, pending irrigation approvals (`suggested` / `pending_approval`), unsettled feed shortfalls (fetched together for all enabled livestock/aquaculture domains for `supervisor+` accounts with matching scopes, never partially cached), and the latest shift handover note (available to all farm roles without a `field_ops` scope gate). Raw UUIDs and enum codes are resolved to zone codes and localized labels; before the first full download every section is unknown.
- **Tests:** `morningBriefing.test.ts`, `briefingData.test.ts`, `MorningBriefingPrint.test.tsx`, and `mobile/test/morning_briefing_test.dart`.

</details>

<a id="s-2-45"></a>

#### §2.45 Oil Palm Harvest & Mill Delivery Enhancements

Oil palm harvest and mill delivery now support split weighings across up to two mill tickets per truck load, optional freight and withholding-tax deductions, per-mill comparison analytics (average grading cut % and net effective IDR/kg), advisory bank settlement amount matching (management record only — zero payment execution), filtered delivery CSV exports, stale bunch-weight and overdue harvest-round advisories, and append-only per-block peat water-table depth logs for ISPO/RSPO advisory monitoring.

<details><summary>Technical detail</summary>

- **Database (`supabase/migrations/102_oil_palm_harvest_enhancements.sql`):**
  - Preserves the existing `corrects_id` / `root_id` revision pattern and `current_*` views on `truck_loads` and `mill_tickets`.
  - Adds nullable `split_sequence smallint CHECK (split_sequence IS NULL OR split_sequence BETWEEN 1 AND 2)` on `mill_tickets` and nullable `freight_deduction_idr`, `withholding_tax_pct`, and `withholding_tax_idr` on `ticket_prices` (unrecorded inputs remain `NULL`, never coerced to `0`).
  - Adds append-only `mill_settlement_matches` (generated `variance_idr = received_idr - expected_net_idr`, `forbid_mutation()`, RLS `SELECT` for `manager`, direct writes revoked) and `block_peat_water_table_logs` (`forbid_mutation()`, index on `(farm_id, block_id, measured_on DESC)`, RLS `SELECT` for `field_operator`, direct writes revoked), ending with `call public.apply_api_policies();`.
- **Backend (`com.bumi.agropastura.harvest`):**
  - `HarvestRecordService` allows a second active ticket per `load_root_id` when `splitSequence` (`1` or `2`) is supplied; `HarvestRunner` aggregates `net_kg` across all active tickets on `load_root_id` and records `run_input_refs` for each ticket.
  - `DeliveryMath` & `DeliveryService` compute withholding tax (explicit IDR takes precedence over percentage), expected net payout after optional freight and tax deductions, settlement status (`matched` | `short` | `over`), net effective IDR/kg, and peat depth advisory flag (`> 40.0 cm` default).
  - `HarvestEnhancementController` / `HarvestEnhancementService` expose `GET /farms/{farmId}/harvest/mills/comparison`, `GET`/`POST /farms/{farmId}/harvest/settlements` (`manager+`, `Idempotency-Key`), `GET /farms/{farmId}/harvest/deliveries/export.csv` (filtered by date, mill name, block), `GET /farms/{farmId}/harvest/advisories` (stale `bunch_weights` default `90` days, overdue harvest rounds default `14` days via org-scoped `ConfigResolver`), and `GET`/`POST /farms/{farmId}/blocks/{blockId}/peat-water-table` (`field_operator+`, `Idempotency-Key`).
  - `ContractTest` registers `MillComparison`, `SettlementMatch`, `PeatWaterTableLog`, `StaleBunchWeightAlert`, `OverdueHarvestRoundAlert`, and `HarvestAdvisories`.
- **Frontend (`frontend/src/components/harvest/`):**
  - `HarvestEnhancementsSection.tsx` (wired into `HarvestPanel.tsx`) renders stale bunch-weight / overdue round advisory banners, mill comparison table, filtered CSV export link, and `manager+` bank settlement reconciliation with an explicit "Management record only" notice.
  - `PeatWaterTableCard.tsx` (wired into `PalmHarvestPanel.tsx`) logs and lists per-block piezometer readings with advisory threshold badges.
  - Styled strictly with `frontend/src/theme/colors.ts` tokens and full EN/ID key parity in `frontend/src/i18n/en.ts` and `id.ts`.

</details>

---

<a id="s-2-46"></a>

### 2.46 Outbox Admin View, Unit Normalization & Attachment Atomicity

Farm managers can inspect `domain_events_outbox` records (defaulting to `failed`) and safely retry failed deliveries without deleting rows or erasing prior error history. Telemetry ingestion normalizes unambiguous sensor unit spelling/case/symbol variants while preserving unrecognized units untouched. Work-order creation validates and links optional `attachmentIds` atomically in a single transaction, retired equipment targets are rejected across operational write paths, and upstream object-storage failures return structured `UPPER_SNAKE_CASE` HTTP errors.

<details>
<summary>Technical detail</summary>

- **Outbox Admin Viewer & Safe Retry (Backend + Web):**
  - `OutboxAdminController` / `OutboxAdminService` / `OutboxAdminDtos` expose `GET /api/v1/farms/{farmId}/admin/outbox` (`manager+`, paginated: `status` defaulting to `failed`, optional `eventType`, `limit`/`offset`, total count) and `POST /api/v1/farms/{farmId}/admin/outbox/{eventId}/retry` (`manager+`, `Idempotency-Key` via `IdempotencyService.executeAtomic`).
  - Retrying requires `status = 'failed'` (returning `409 Conflict` with `INVALID_STATE_TRANSITION` otherwise), resets `status = 'pending'`, `attempt_count = 0`, and `next_attempt_at = now()`, and preserves prior `last_error` text by prepending an auditable `[RETRY <timestamp> by <userId>; prev_attempts=<n>]` note.
  - `OutboxAdminPanel.tsx` (wired as a tab in `AuditLogPanel.tsx`) uses `theme/colors.ts` tokens and full EN/ID keys in `frontend/src/i18n/{en,id}.ts`. `OutboxEvent` and `OutboxPage` are registered in `ContractTest.java`.
- **Canonical Sensor Unit Normalization:**
  - `UnitNormalizer` trims whitespace, applies Unicode NFC, and maps unambiguous spelling/case/symbol variants (`c`/`°c`/`degc`/`deg c` → `°C`, `pct`/`percent` → `%`, `l/m`/`lpm`/`l/min` → `L/min`, `m3`/`m^3` → `m³`, `ms/cm` → `mS/cm`, `ds/m` → `dS/m`, `ph` → `pH`, `mg/l` → `mg/L`, `kpa` → `kPa`, `mm/h`/`mm/hr` → `mm/h`, `km/h` → `km/h`, `v` → `V`, `w` → `W`, `kw` → `kW`, `w/m2` → `W/m²`, etc.).
  - `IngestService` uses `UnitNormalizer` during unit comparison and persistence; unrecognized units remain untouched (never guessed or coerced) and log a warning when causing `unit_mismatch`.
- **Transactional Work-Order Attachment Linking:**
  - `FieldOpsDtos.WorkOrderRequest` accepts optional `attachmentIds` (`@Size(max = 20)`). `WorkOrderService.create` runs in a single `@Transactional` boundary, verifies every referenced attachment exists on `{farmId}` with `status = 'complete'`, and links them to the new work order—rolling back cleanly if any check or link update fails.
- **Retired-Equipment Rejection & Storage Failure Mapping:**
  - `WorkOrderService.create`, `EquipmentService.log`, `EquipmentService.setServiceInterval`, and `DeviceService.attach` reject writes targeting `equipment` rows with `retired = true` using `409 Conflict` (`EQUIPMENT_RETIRED`), while preserving historical read access.
  - `AttachmentStorageException` and `ApiExceptionHandler` map upstream `AttachmentStorage` failures in `AttachmentService` to `503 Service Unavailable` (`STORAGE_UNAVAILABLE`) for I/O, timeout, unreachable, or 5xx errors; `502 Bad Gateway` (`STORAGE_ERROR`) for other upstream errors; and `404 Not Found` (`ATTACHMENT_NOT_FOUND`) when a requested object is missing. Matching `apiError.*` EN/ID strings are defined in `frontend/src/i18n/{en,id}.ts`.
- **Remote Upload-Part Staging & Cleanup:**
  - When a remote `AttachmentStorage` backend (`supabase` or `s3`) is active, `AttachmentService` stages resumable upload chunks under the tenant-scoped object prefix (`{organizationId}/{farmId}/{attachmentId}/parts/{offset}` for `supabase`, `{farmId}/{attachmentId}/parts/{offset}` for `s3`) with a lightweight `.../parts/manifest` index, avoiding local server disk retention for in-flight uploads. Local disk staging (`data/attachments`) is used only when `local` storage is active.
  - On completion, remote parts are assembled in memory (bounded by `MAX_BYTES`), validated with `PhotoCheck.require(byte[], contentType)` (no temp files), written to the final object key, and then cleaned up along with the manifest. A failed final `put` leaves staged parts intact for retry. `AttachmentCleanup` (`cleanupPending`) deletes stale pending rows and reaps both remote staged parts/manifests and any local staged files idempotently.

</details>

---

<a id="s-2-48"></a>

#### §2.48 Bioconversion & Mushroom Substrate Operations (`bioconversion_substrate`)

Opt-in module for Black Soldier Fly (BSF) maggot waste-to-protein + frass and *Jamur Tiram* / *Jamur Merang* mushroom substrate batches. Tracks spatial units, advisory indoor climate readings (temp, RH, CO₂, substrate moisture), batch lifecycles, waste-to-biomass conversion ratios, traceable primary and separate by-product harvest lots, and automatic `QA_HOLD` on BSF primary harvests received into D6 feed inventory. Strictly advisory and record-keeping only—zero mister, humidifier, fan, heater, or actuator control endpoints.

<details><summary>Technical detail</summary>

- **Schema (`113`, `114`):** `bioconversion_substrate_profiles`, `bioconversion_substrate_profile_versions`, `bioconversion_lots`, and `bioconversion_lot_outputs` (the first catalog and lots from `113`, now read-only history with no API, per `158`); `bioconversion_profiles`, immutable `bioconversion_profile_versions`, `substrate_units` (`tray_rack`, `biopod`, `mushroom_house`, `bunker`), `bioconversion_batches`, append-only `bioconversion_events`, and append-only `substrate_climate_readings` (`114`). All global v1 profile versions are idempotent and marked `PLACEHOLDER pending entomology/mycology review` (or `bioconversion/agronomy review` in `113`) with numeric thresholds `NULL` until expert review. Luwak, Crocodile, and field-grown Wheat remain permanently excluded.
- **3-way gating & immutability:** `org_module_configs.bioconversion_substrate` defaults to `false` (matching `aquaculture`), farm/invite scope token `bioconversion` widens `ck_fm_scopes` and `ck_omi_scopes` to 13 canonical tokens (`FarmScope`, `MemberService`, `TeamScopes`, `menuRegistry`, `EnumParityTest`), and all routes check `FarmAccessGuard` + module + scope + role. `bioconversion_profile_versions`, `bioconversion_events`, and `substrate_climate_readings` enforce `forbid_mutation()` triggers, SELECT-only RLS for active farm members, and direct authenticated writes revoked.
- **Circular feed bridge & by-product isolation:** `harvest_primary` mints a `trace_lots` row; when `invItemId` references a D6 `feed` item, the same transaction inserts `inv_lots`, `inv_ledger` (`reference_type = 'bioconversion_batch'`), `inv_lot_trace_links`, and an automatic `QA_HOLD` in `inv_lot_hold_events` (`HOME_GROWN_FEED_QA_PENDING`) blocking `FefoAllocator`, `FeedingService`, and `FeedMill` until a `supervisor+` releases it. `harvest_byproduct` (`frass` / `spent_substrate`) mints a separate `trace_lots` row (and optional `inv_ledger` receipt) without altering primary harvest totals or unit cost.
- **Substrate feed from stock (`157`):** a `substrate_feed` event that names a kg inventory item draws it FEFO under the late-feed rule in [§2.24](#s-2-24), linked to the batch. The event records `posted`, `short` (drawn and requested quantity kept, plus a held-stock flag), `inventory_off` (module disabled, nothing drawn), or `unlinked` (no item named, nothing drawn). A figure that is not known stays `NULL`. Short feedings have no settlement step. A retry with the same `Idempotency-Key` draws once.
- **API routes & calculations:** `/api/v1/farms/{farmId}/bioconversion/{profiles,units,batches,batches/{batchId}/events,units/{unitId}/climate}` (`BioconversionSubstrateController`, `Idempotency-Key` on batch/event/climate writes). Missing environmental readings stay `NULL` (all-null climate readings are rejected); advisory out-of-band flags stay silent when targets or readings are `NULL`. Conversion ratio (`primaryHarvestKg / totalSubstrateInputKg`) returns `null` when total substrate input is missing or `0`.
- **Web UI:** Lazy-loaded `BioconversionPanel.tsx` (33 views in `menuRegistry.ts`), EN/ID care encyclopedia entries for `BSF_MAGGOT`, `JAMUR_TIRAM`, and `JAMUR_MERANG`, org admin toggle via `ModulesPanel`, and 100% EN/ID key parity in `frontend/src/i18n/{en,id}.ts`.

</details>

---

<a id="s-2-50"></a>

### §2.50 Production Ops Hardening (`S8` / `R8`)

Operational hardening covers mobile release signing templates and iOS backup exclusion, SQLCipher Podfile hygiene, cached Micrometer queue and telemetry-lag gauges, non-destructive PostgreSQL backup/restore verification tooling, and ops runbooks (`docs/ops/`). No schema changes or extra `@Scheduled` threads are introduced.

<details>
<summary>Technical detail</summary>

- **Mobile Signing & Backup Exclusion (`S8`):**
  - Root `.gitignore` and `mobile/android/.gitignore` block `key.properties`, `*.jks`, and `*.keystore`. Non-secret template `mobile/android/key.properties.example` pairs with the existing fail-closed signing guard in `mobile/android/app/build.gradle.kts` (`android/key.properties` or `BUMI_KEYSTORE_*`).
  - `mobile/android/app/src/main/AndroidManifest.xml` enforces `android:allowBackup="false"`, `android:fullBackupContent="false"`, and `android:dataExtractionRules="@xml/data_extraction_rules"`, excluding all app data domains from cloud backup and device transfer.
  - On iOS, `mobile/ios/Runner/AppDelegate.swift` registers the `com.bumi.agropastura/backup_exclusion` MethodChannel, which sets `URLResourceValues.isExcludedFromBackup = true` (`NSURLIsExcludedFromBackupKey`) on `bumi_agropastura.db` and its `-wal` / `-shm` sidecars while safely skipping missing files. `LocalDatabase.open` invokes the hook after opening the database (no-oping safely off iOS and in headless tests).
  - `mobile/ios/Podfile` aligns `IPHONEOS_DEPLOYMENT_TARGET = 13.0`, defines `SQLITE_HAS_CODEC=1` for `sqflite_sqlcipher` / `SQLCipher`, and strips bare `-lsqlite3` / `-lsqlite3.0` linker flags when `SQLCipher` is present.
- **Backend Operational Metrics & Health (`R8`):**
  - `OperationalMetrics` registers on-demand Micrometer gauges backed by a short in-memory TTL cache (`bumi.ops.metrics-cache-ttl`, default `PT30S`) and stale-job cutoff (`bumi.ops.stale-job-after`, default `PT15M`) with zero `@Scheduled` methods: `bumi.jobs.backlog` across `calc_jobs`, `domain_events_outbox`, `spatial_processing_runs`, and `notification_deliveries`; `bumi.telemetry.active_devices`; `bumi.telemetry.ingestion_lag_seconds`; and `bumi.telemetry.aggregation_lag_seconds` (returning `-1` when no active devices or timestamps exist).
  - `OperationalHealthIndicator` (`operational`) reuses the same cached snapshot and always reports `UP` (with `queueStatus`: `ok`, `degraded`, or `unavailable` in details) so background job failures alert monitoring without flapping `/actuator/health/readiness`.
  - `application.yml` exposes `health,metrics` with `show-details: when-authorized`; `/actuator/health` and probes remain public (status-only) while `/actuator/metrics` stays JWT-authenticated under `SecurityConfig`.
  - Graceful shutdown is enabled via `server.shutdown: ${BUMI_SERVER_SHUTDOWN:graceful}`, `spring.lifecycle.timeout-per-shutdown-phase: ${BUMI_SHUTDOWN_TIMEOUT:30s}`, and `spring.task.scheduling.shutdown.await-termination: ${BUMI_SCHEDULER_AWAIT_TERMINATION:true}` (`await-termination-period: ${BUMI_SCHEDULER_AWAIT_PERIOD:30s}`) so in-flight HTTP requests and active scheduled workers drain cleanly on `SIGTERM`. `spring.task.scheduling.pool.size` is set to `24` to give every `@Scheduled` method its own thread.
- **Backup & Restore Verification Drill & Runbooks:**
  - `scripts/backup-restore-drill.sh` supports `SOURCE_DB_URL` or `--self-test` (via `scripts/scratch-db.sh`), takes a custom-format dump (`pg_dump --format=custom --no-owner --no-privileges`), restores it into an ephemeral `postgis/postgis:16-3.4` container, verifies row counts across `farms`, `zones`, `batches`, `calculation_runs`, `water_balance_snapshots`, `inv_ledger`, `anomaly_alerts`, and `trace_lots`, checks `pg_policies` count and `postgis_version()`, and cleans up via `trap`.
  - Ops runbooks live under `docs/ops/`: `mobile-release-runbook.md`, `monitoring-alerting.md` (with Prometheus / Alertmanager rule templates), and `backup-restore-runbook.md` (RPO/RTO targets, encryption notes, and quarterly drill checklist).

</details>

---

<a id="s-2-57"></a>

### §2.57 Request Tracing & Background Worker Health

Every request gets an ID that appears in the server logs and in error messages, so a reported failure can be found. Each background worker records when it last succeeded and failed.

<details>
<summary>Technical detail</summary>

- **Request ID:** `RequestIdFilter` runs before every other filter. It accepts a client `X-Request-Id` only if it matches `[A-Za-z0-9-]{8,64}`, otherwise it makes a UUID; the ID goes into the log context (`logging.pattern.correlation`), the response header (exposed through CORS), and `requestId` in error bodies, including the hand-written `429` and `413` bodies. The web shows it as "Reference: …" for `5xx` errors only.
- **Error logging:** `ApiExceptionHandler` logs unexpected errors, `5xx` statuses, attachment storage failures, and database constraint violations. Spring's own refusals (unknown URL, wrong method or content type) keep their status instead of becoming `500`.
- **Worker records (`126`):** `WorkerRunHandler` observes every `@Scheduled` run and writes `worker_runs`, at most once a minute per worker unless the outcome changes. A worker that catches a failure reports it with `WorkerRun.failed`, so a run in which any farm failed is not a success. Failures that a queue already records (calculation jobs, outbox, push deliveries, raster runs) are not repeated. A worker switched off by its own setting (`bumi.weather.enabled`, `bumi.fire.enabled`, a missing FIRMS key or push configuration) still counts as succeeding. Only the exception class name is stored; the run's `job-…` ID leads to the log lines.
- **Multi-instance coordination:** `OrgDigestScheduler` guards scheduled digest runs with a PostgreSQL session advisory lock (`pg_try_advisory_lock` / `pg_advisory_unlock` on a dedicated connection without holding a transaction across SMTP I/O); when another instance holds the lock, the run skips cleanly and logs without marking `worker_runs` as failed. `DeliveryWorker` runs a lightweight daemon heartbeat while a push batch is in flight to extend `next_attempt_at` leases on unfinished rows (default lease `2 min`, renew interval `40 s`), and guards finalization (`sent`, `TOKEN_GONE`, retry backoff, and `push_tokens` deletion) with a lease-ownership check (`status = 'pending' and next_attempt_at = ?`). After a crash, the heartbeat stops and expired leases remain reclaimable by any instance.
- **Health:** `WorkerHealth` marks each worker `OK`, `FAILING`, `OVERDUE` (more than twice its interval plus 10 minutes since the last success), or `WAITING` (no run yet), with intervals taken from Spring's task list. `/actuator/health` shows them in the authorized `operational` details and stays `UP`; `/actuator/metrics` has `bumi.worker.seconds_since_success` and `bumi.worker.failing`. There is no screen.

</details>

---

<a id="s-2-51"></a>

### §2.51 Unified Compliance View & Commerce Form Builders

Consolidates held-harvest PHI conflicts, retroactive holds, veterinary and aquaculture withdrawal windows, quarantined trace lots, and inventory lot holds into a single read-only web register with UTF-8 CSV export (filtered by enabled organization modules). Also adds inline contract and quote creation forms, a multi-line order builder with live subtotal preview, and searchable dropdown pickers for weighbridge orders and eligible trace lots in `CommercePanel.tsx`. Commercial flows remain record-only with zero payment execution; quarantined and inventory-held lots (`invHeld`) are blocked from dispatch both in the UI and in `CommerceService` (`409 LOT_HELD`).

<details><summary>Technical detail</summary>

- **Backend (`compliance/`):** New read-only `GET /api/v1/farms/{farmId}/compliance/conflicts` (`ComplianceController`, `ComplianceService`, `ComplianceDtos`) gated by `FarmAccessGuard` (`FIELD_OPERATOR+`) with effective domain scope filtering (`crop`, `livestock`, `aquaculture`, `inventory`, `post_production`, `commerce`, `compliance`, or `all`). Aggregates `compliance_conflicts`, `quarantine_holds`, `livestock_events` (withdrawal windows), `aqua_cohorts`, `trace_lots`, and `inv_lot_hold_events` with `type`, `status` (`active` / `resolved`), `from`/`to`, `limit`, and `offset` parameters. Zero SQL migrations and zero auto-release paths.
- **Compliance Web UI:** New lazy-loaded `CompliancePanel.tsx` registered in `menuRegistry.ts` (`Compliance`), `AppShell.tsx`, and `App.tsx`. Missing dates and lot codes render as `—`. One-click UTF-8 CSV export uses `downloadCsv` with RFC 4180 quoting and leading formula-injection neutralization (`=`, `+`, `-`, `@`, tab, CR).
- **Commerce Form Builders (`CommercePanel.tsx` and the tab files in `components/commerce/`):**
  - Inline **Contract** creation form (counterparty dropdown, direction, product, UOM, min/max volume, effective date range validation, optional unit price, notes, toast feedback).
  - Inline **Quote** creation form (counterparty dropdown, optional contract link, quantity `> 0`, optional unit price, valid-until date, notes) surfacing any `QUOTE_BELOW_BREAKEVEN` advisory warning if returned.
  - **Multi-line Order Builder** with dynamic add/remove line rows and live line/order subtotal preview (`tabular-nums`, preserving `null` as `—` for unpriced lines).
  - **Searchable Dropdown Pickers** on weighbridge tickets (`orderId`) and lot dispatches (`orderId`, optional `weighbridgeTicketId`, and `traceLotId` populated from `api.lots(farmId, { limit: 200 })`), disabling and tagging quarantined, voided, or unreleased held trace lots (`[HELD]` / `[DITAHAN]`).
- **Contract & Localization Parity:** `ComplianceConflictItem` and `ComplianceConflictsResponse` are mirrored in `frontend/src/types/api.ts`, `frontend/src/api/client.ts`, and `ContractTest.java`. All new strings have 100% EN/ID parity in `frontend/src/i18n/{en,id}.ts` and use theme tokens only.

</details>

---

<a id="s-2-52"></a>

### §2.52 Single-Page Asset Passport

Provides a read-only single-page Asset Passport across backend, web, and mobile for `block`, `zone`, `animal`, `herd`, and `water_unit` records. Launched from list rows, QR label previews, hash routes (`#/passport/{type}/{id}`), or mobile QR/NFC scans (`bumi://v1/{type}/{id}`), it shows asset identity, chronological lineage and recent lifecycle events, a lightweight yield or growth/ADG curve (`—` when fewer than 2 points), active PHI/withdrawal/quarantine/QA holds, linked `trace_lots`, and (for `manager+` with `ag_business` enabled) the latest `costing.batch@1` rollup with a link to `TraceDrawer`.

<details><summary>Technical detail</summary>

- **Backend (`passport/`):** New read-only `GET /api/v1/farms/{farmId}/passport/{assetType}/{assetId}` (`PassportController`, `PassportService`, `PassportDtos`) with zero SQL migrations and zero mutations. Gated by `FarmAccessGuard` and matching module/scope (`crop`/`water` + `crop_plantation` for `block`/`zone`; `livestock` for `animal`/`herd`; `aquaculture` for `water_unit`). Strict farm tenancy rejects missing or cross-farm IDs with `AccessDeniedException`.
- **Mother and newborns:** an animal passport carries `motherState` and `newborns`, the registered offspring younger than the weaning age of the dam's profile (none while that age is unset), each with its age in days and a link to its own passport. Offline the phone shows the cached badges, not the newborn list.
- **Financial Masking & Zero-vs-Missing Integrity:** `costRollup` (latest `costing.batch@1` `unitCostPerKg`, `totalCost`, `breakevenPricePerKg`, `runId`) is strictly `null` whenever caller role is below `manager` or `ag_business` is disabled. Missing yields, ADG, curve points, or costs stay `null` and render as `—`.
- **Web UI (`AssetPassportDrawer.tsx`):** Reusable slide-over drawer (`SlideOverDrawer` with focus trap and `Escape` close, `Badge`, `Notice`, `Card`, `Button`, `TraceButton`) using theme tokens only and `tabular-nums`, with 100% EN/ID parity in `frontend/src/i18n/{en,id}.ts`. Wired via `PassportButton` onto `ZoneList`, `HerdIntelligence`, `AquaculturePanel`, and `LabelsPanel` (`no-print`), plus hash route `#/passport/{type}/{id}` in `App.tsx`. When `activeCareCases` is non-empty on an animal or herd, renders a prominent **Active Care Plan** card at the top showing condition, severity/status badges, isolation/withdrawal pills, and verbatim supervisor/vet instructions.
- **Mobile UI (`asset_passport_screen.dart`):** Read-only `/passport/:type/:id` screen using `BumiCard`, `BumiStatusBadge`, `context.colors`, and `FontFeature.tabularFigures()`, hiding the cost card when `costRollup` is `null` and falling back to cached local master data with an explicit offline notice when offline. When `activeCareCases` is non-empty (live or from offline `care_case` cache), renders a high-contrast **Under Care / Sick** banner at the top with isolation/withdrawal warnings, full vet/supervisor care instructions, a direct jump button to the linked open care work order (`/work/:id`), and a link to offline `CareGuideScreen`. `ScanTarget` parses `block`, `zone`, `animal`, `herd`, `water_unit`, and legacy `group` (mapped to `herd`); `ScanScreen` offers a direct **View Asset Passport** action.
- **Contract Parity:** All 8 `Passport*` DTOs (including `PassportCareCaseSummaryDto` via `activeCareCases`) are registered in `ContractTest.java` and mirrored in `frontend/src/types/api.ts`, `frontend/src/api/client.ts`, and `mobile/lib/core/network/api_client.dart`. Forward milestone date estimates are surfaced on both Web and Mobile passports via `milestones` ([§2.59](#s-2-59)).

</details>

---

<a id="s-2-71"></a>

### §2.71 Trace-to-Passport Link & Setup Presets

A calculation trace about a single asset offers **Open passport** for it, and the setup wizard has a **Modules & preset** section with three starter templates that suggest which modules to turn on. Both are web only, and the templates change nothing until an owner confirms.

<details><summary>Technical detail</summary>

- **Passport link (`TraceDrawer.tsx`, `lib/passportAccess.ts`):** shown when the run's subject is a `block`, `zone`, `herd` (also the older names `group` / `animal_group`), `animal`, or `water_unit` and has an ID. Farm-wide and other subjects (`batch`, `herd_pen`, `aqua_cohort`, and so on) get no link. It is hidden when the caller's role, farm scope, or module switches would be refused by `PassportController`.
- **Templates (`lib/presets.ts`, `components/setup/PresetSection.tsx`):** Oil palm + cattle (`crop_plantation`, `livestock`, `inventory`, `field_ops`), Aquaculture (`aquaculture`, `inventory`), and Horticulture (`crop_plantation`, `horticulture_hydroponics`, `inventory`). The lists are `PLACEHOLDER` suggestions. Starter master data is described in text only; no record is pre-filled. No template touches `water_balance@2`.
- **Applying:** the table shows current against suggested state, with `—` when the state cannot be read. Only an organization `owner` sees the apply controls, and must review and confirm. Templates only turn modules on, through `PUT /organizations/{organizationId}/modules/{moduleKey}`; other switches stay as they are. The web client sends an `Idempotency-Key`, which this route does not read: setting a switch is already repeatable.

</details>

---

<a id="s-2-54"></a>

### §2.54 90-Day Pre-Season Input & Demand Forecaster (Agri-MRP Lite)

Projects 30, 90, or 180 days of upcoming fertilizer, feed, vaccine dose, and seedling/fingerling demand against available unheld, non-expired inventory stock so managers can spot procurement shortfalls before local supply tightens. Strictly read-only and advisory: zero purchase orders, zero stock mutations, zero actuator controls, and zero payment execution.

<details><summary>Technical detail</summary>

- **Backend (`inventory/`):** Read-only `GET /api/v1/farms/{farmId}/inventory/mrp-forecast?horizonDays=90` (`horizonDays` clamped `30..180`) in `InventoryController`, backed by `MrpForecastService` and `MrpForecastDtos`. Gated by `FarmAccessGuard` (`supervisor+`, `inventory` scope) and `org_module_configs.inventory`. Disabled organization modules (`crop_plantation`, `livestock`, `aquaculture`) are omitted cleanly.
- **Preferred Fertilizer Mapping (`150_org_nutrient_item_mappings.sql`):** Org-scoped preference table mapping each nutrient (`N`, `P`, `K`) to an eligible `inv_items` row (must belong to the same organization and carry a positive recorded percentage for that nutrient) plus optional `sack_weight_kg > 0`. Exposed via `GET /api/v1/farms/{farmId}/inventory/nutrient-item-mappings` (`field_operator+` read), `PUT /api/v1/farms/{farmId}/inventory/nutrient-item-mappings/{nutrientCode}`, and `DELETE /api/v1/farms/{farmId}/inventory/nutrient-item-mappings/{nutrientCode}` (`manager+` with `inventory` and `crop` scopes, optional `Idempotency-Key`, advisory only with zero `inv_ledger` mutations or PO creation).
- **Bounded Set-Based Queries & Zero-vs-Missing Integrity:** Aggregates available unheld, non-expired stock (`not inv_lot_blocked(lot_id)` and `expires_on >= farmToday`) minus active `inv_reservations`, separate `heldQty`, and latest `inv_ledger.unit_cost_idr` in a single CTE. Four streams cover: (1) active `block_nutrient_plans` minus applied `purchased_input` entries and `fertilizer_nutrient_credits` — when a nutrient is unmapped, surfaced as `unlinked` elemental/oxide N/P/K demand; when mapped with a valid percentage (`> 0`), both demand and item percentages are normalized to elemental basis via `NutrientUnitConverter` (`P2O5 -> P × 0.4364`, `K2O -> K × 0.8301`), computing required product `kg = elemental_deficit_kg / (pct / 100)`, `ceil(kg / sack_weight_kg)` sacks (leaving sacks `null` when `sack_weight_kg` is unset), unheld stock subtraction, and shortfall kg/sacks (missing or zero `%` stays `insufficient_data` with `null` kg/sacks, never `0` or `Infinity`); (2) `lvs_ration_plans` × current head count (with `0` head flagged `insufficient_data`) and `aqua_cohorts` (`uses_feed = true`, skipping bivalves/macroalgae) using `aqua.growth@1` weight-band percentages (`isPlaceholder = true` when placeholder config is active); (3) vaccine doses reusing `VaccinationService.due(farmId)` matched against `lvs_vaccine_schedules.inv_item_id` and true unheld stock; (4) `replanting_plans` vs `nursery_batches`, planned crop `batches` (`insufficient_data` where seed count is unset), and planned `aqua_cohorts` `initial_count` (`unlinked`). Unknown or unlinked quantities remain `null` (rendered as `—`).
- **Financial Masking:** `estimatedShortfallCost` and `estimatedTotalShortfallCost` are strictly `null` below `manager` or when `ag_business` is disabled.
- **Web UI (`MrpForecastPanel.tsx`):** Added as a `90-Day Forecast (MRP)` tab inside `InventoryPanel.tsx` (`supervisor+`), featuring a compact collapsible **Preferred fertilizer items (N / P / K)** selector (`manager+` editable, read-only below `manager`), horizon switching (`30d` / `90d` / `180d`), category filter chips, a `Shortfalls only` toggle, KPI summary cards (procurement cost hidden below `manager`), a `Sacks` column alongside `kg` (rendering `—` when unmapped or missing sack weight), responsive `<640px` stacked cards, `Held: X` hints, placeholder tags, `tabular-nums`, formula-injection-safe UTF-8 CSV export via `downloadCsv` (including `Sacks` and `shortfall_sacks`), and 100% EN/ID parity in `frontend/src/i18n/{en,id}.ts`.
- **Contract Parity:** `MrpForecast`, `MrpDemandLine`, `NutrientItemMapping`, `EligibleNutrientItem`, and `NutrientItemMappingsResponse` are registered in `ContractTest.java` and mirrored in `frontend/src/types/api.ts` and `frontend/src/api/client.ts`. Upcoming forward milestone dates within the selected horizon are included via `milestones` ([§2.59](#s-2-59)).

</details>

---

<a id="s-2-56"></a>

### §2.56 Contract Farming & Livestock Caretaking (*Kemitraan*: *Inti–Plasma* & *Titip Ternak / Gaduhan*)

Supports partner-operated blocks, herds, and ponds alongside a farm's own assets. Organizations can track *inti–plasma* input advances (*saprodi*, DOC/seedlings, feed, veterinary supplies) netted against harvest buybacks, or *titip ternak / gaduhan* offspring splits (`maro_50_50`, `mertelu_1_3`, `custom_pct`, `alternate_head`) and profit splits. Strictly management settlement records with zero banking transfers or payment execution.

<details><summary>Technical detail</summary>

- **Schema & Immutability (`125_contract_farming_kemitraan.sql`):**
  - Extends `com_counterparties.party_kind` with `'partner'`.
  - Adds `ownership_mode` (`'own'`, `'inti_plasma'`, `'gaduhan'`, default `'own'`) and farm-scoped `partner_id` FK (`com_counterparties(id, farm_id)`) with consistency checks and partial indexes to `blocks`, `animal_groups`, and `water_units`.
  - Creates `com_partnerships` (with farm-scoped polymorphic trigger `check_com_partnership_asset_farm()` verifying `asset_id` belongs to `farm_id` for `block`, `herd`, or `pond`).
  - Creates append-only `com_partnership_advances`, `com_partnership_returns`, and `com_partnership_settlements` guarded by `forbid_mutation()`. Corrections use single-use void reversal rows (`voids_advance_id`, `voids_return_id` with partial unique indexes) or superseded settlement rows (`supersedes_settlement_id`).
  - RLS grants `SELECT` to `field_operator` on partnerships, advances, and returns, and restricts `com_partnership_settlements` to `manager+`; writes flow through Java API and `apply_api_policies()`.
- **Backend (`com.bumi.agropastura.commerce.partnership`):**
  - `PartnershipController` mounts `/api/v1/farms/{farmId}/commerce/partnerships` (gated by `commerce_b2b` and scope `commerce`). Read endpoints mask all `*_idr` fields below `manager`; mutations and settlement routes require `manager` and support `Idempotency-Key`.
  - `PartnershipMath` enforces zero-vs-missing semantics: any active unpriced advance or monetary return increments `unpricedItemCount` and keeps dependent totals and `netPartnerEntitlementIdr` as `null` rather than coercing to `0`. On `inti_plasma`, `netPartnerEntitlementIdr = totalGrossReturnsIdr - totalAdvancesIdr` (negative values represent carry-forward). On `gaduhan`, `netProfitIdr = totalGrossReturnsIdr - totalAdvancesIdr`, splitting positive profit by `partnerProfitSharePct` while keeping partner share `0.00` on losses.
  - Asset creation/listing in `FarmSetupService`, `HerdEventService`, and `AquacultureService` accepts optional `ownershipMode` and `partnerId` and joins `partnerName` from `com_counterparties`. Creating or activating a partnership syncs `ownership_mode` and `partner_id` onto the linked block, herd, or pond.
- **Web UI (`PartnershipTab.tsx`):** Added as a `Partnerships` (`Kemitraan`) tab in `CommercePanel.tsx` using `components/ui` primitives, bilingual EN/ID keys (`com.tab.partnerships`, `com.kind.partner`, `com.kemitraan.*`), record-only disclaimers, inline agreement/advance/return/settlement forms, append-only void and supersede actions, formula-safe CSV settlement export, and an asset ownership assignment table.
- **Demo Seed:** `supabase/seed/099_full_demo_dev_seed.sql` seeds two partner counterparties, one `inti_plasma` block agreement, and one `gaduhan` herd agreement with advances, returns/offspring split, and management settlements.

</details>

---

<a id="s-2-59"></a>

### §2.59 Harvest & Milestone Date Estimates

Provides read-only forward date estimates across four biological domains: crop harvest from remaining growing degree days (`flora.gdd`), the next oil palm harvest round, poultry flock lifecycle milestones (point-of-lay, peak lay, culling, and expected hatch), and aquaculture pond target harvest size. Estimates appear on **Asset Passport** (Web and Mobile), the **90-Day Forecast (Agri-MRP Lite)**, the **Harvest Round Planner**, and **Zone Agronomy**. Whenever required traits or recent samples are missing, dates remain `null` and render as `—` with an explicit reason rather than guessing.

<details><summary>Technical detail</summary>

- **Schema & Append-Only Traits (`132_milestone_date_traits.sql`):**
  - Adds nullable `point_of_lay_days`, `peak_lay_days`, `culling_days`, and `incubation_days` to `species_profile_versions` with range and ordering `CHECK` constraints (`point_of_lay_days < peak_lay_days < culling_days`), and appends new global `PLACEHOLDER` version rows for `POULTRY_LAYER`, `POULTRY_BROILER`, `POULTRY_KAMPUNG`, `DUCK`, and `QUAIL` (leaving non-poultry profiles `NULL`).
  - Adds nullable `placed_on` and `hatch_set_on` columns to `animal_groups` without backfilling from `created_at`.
  - Adds nullable `target_harvest_weight_g` to `aqua_profile_versions` and appends new global `PLACEHOLDER` version rows only for `CATFISH`, `BANDENG`, and `VANNAMEI` (matching the three profiles with seeded `aqua.growth@1` bands in `080_aqua_growth.sql`); all other aquaculture profiles stay `NULL`.
  - `supabase/seed/099_full_demo_dev_seed.sql` adds an idempotent demo `POULTRY_LAYER` flock with `placed_on`/`hatch_set_on` and ensures the demo aquaculture cohort has a recent `sampling` event when applicable.
- **Backend (`milestones/`, pure math & bounded queries):**
  - `MilestoneEstimatorMath` computes forward dates deterministically with zero DB/clock/forecast-weather dependencies ([§1.6.10](#s-1-6)). Crop harvest projects from remaining heat units divided by the recent 14-day accepted `flora.gdd` mean (minimum 3 readings); oil palm adds `target_rotation_days` to the latest harvest date; poultry offsets profile milestone days from `placed_on - placed_age_days` (keeping `poultry_hatch` on `hatch_set_on + incubation_days`) without guessing unassigned global profiles; aquaculture steps daily across `aqua.growth@1` weight bands from the newest non-superseded `sampling` event within `max_sample_age_days` (capped at 730 days, omitting non-fed species).
  - `MilestoneEstimatorService` uses bounded set-based SQL (one query per enabled domain on the farm forecast, zero N+1 loops) and respects `org_module_configs`.
  - Extends `HarvestRoundPlannerMath` / `HarvestPlanBlockDto` with `nextHarvestDate`, `FloraGddModule` / `GddSummaryDto` with `targetGdd`, `remainingGdd`, and `estimatedHarvestDate`, `AssetPassportDto` and `MrpForecastDto` with `milestones`, `OrgProfileService` / `HerdProfileService` / `SpeciesProfileVersion` with poultry milestone days and `weaningAgeDays` (`142`), `CoreOpsController` (`PATCH /api/v1/farms/{farmId}/animal-groups/{id}/dates`) / `HerdEventService` / `CoreOpsDtos` with `placedOn`/`hatchSetOn`, and `AquaProfileService` / `AquacultureDtos` with `targetHarvestWeightG`.
- **Web & Mobile UI (100% EN/ID Parity):**
  - Web adds reusable `MilestoneList.tsx` (cards and responsive desktop-table/mobile-cards layouts, theme tokens, `tabular-nums`, placeholder badges, em-dash fallbacks), wired into `AssetPassportDrawer.tsx` and `MrpForecastPanel.tsx` (with domain filter chips). Adds the **Next round** column in `HarvestRoundPlannerCard.tsx`, remaining GDD and estimated harvest date in `ZoneAgronomyCard.tsx`, optional poultry `placedOn`/`hatchSetOn` inputs in `HerdIntelligence.tsx`, poultry milestone preview in `ProfilesPanel.tsx`, and `targetHarvestWeightG` in `ProfileLimits.tsx`.
  - Mobile adds reusable `BumiMilestoneList` (`mobile/lib/widgets/ui/bumi_milestone_list.dart`) using `BumiCard`, `BumiStatusBadge`, `context.colors`, and `FontFeature.tabularFigures()`, wired into `asset_passport_screen.dart` with matching EN/ID ARB strings.
- **Contract Parity:** `MilestoneEstimate` is registered in `ContractTest.java` and mirrored in `frontend/src/types/api.ts`.

</details>

<a id="s-2-61"></a>

### §2.61 Backup-Power Readiness, Critical-Asset Linking & Load-Transfer Drills

Farms can link cold rooms, aquaculture water units (including intensive biofloc and RAS tanks), and irrigation pumps to standby generators registered under `equipment` (`category = 'generator'`), estimate standalone and shared-pool runtime from recorded fuel inventory or bulk fuel tank sensors, track unlinked critical assets, and log append-only load-transfer drills from both web and offline mobile. The module is strictly record-only and advisory-only, with zero breaker switching, ATS automation, or generator start/stop controls.

<details><summary>Technical detail</summary>

- **Schema & Invariants (`134_backup_power_readiness.sql`):**
  - `generator_spec_versions`: effective-dated, append-only (`forbid_mutation()`) generator specs (`rated_kva`, `rated_kw`, `fuel_consumption_l_per_hr`, `day_tank_capacity_l`, `fuel_item_id`, `fuel_tank_id`, `target_runtime_hours`, `drill_interval_days`). Insert trigger enforces `equipment.category = 'generator'`, org-scoped fuel inventory items, and farm-scoped `tanks.contents = 'fuel'`.
  - `generator_asset_links`: farm-scoped polymorphic links (`cold_room`, `water_unit`, `pump`) with `backup_role` (`primary` | `secondary`), optional `estimated_load_kw`, and `transfer_priority` (`1..99`). Unique partial index prevents duplicate active links; `DELETE` is forbidden and `UPDATE` allows only a one-way `unlinked_at`/`unlinked_by` transition.
  - `generator_transfer_drills`: append-only (`forbid_mutation()`) drill log with `outcome` (`pass` | `pass_with_issues` | `fail`), `transfer_time_sec`, `duration_min`, `load_tested_kw`, `fuel_level_before_l` / `fuel_level_after_l` (enforced `after <= before`), server-resolved `tested_assets` JSONB snapshot, and required `issues_found` when `outcome <> 'pass'`.
  - Row-level security grants read-only `SELECT` to `authenticated` (`auth_has_farm_role(farm_id, 'field_operator')`) and routes writes through `bumi_api` via `apply_api_policies()`.
- **Backend & Pure Math (`com.bumi.agropastura.backuppower`):**
  - `BackupPowerReadinessMath` computes standalone and shared-fuel-pool runtime hours, volume UOM conversion, fuel tank litre estimates from `telemetry_readings` (`channel = 'fuel_level_pct'`), connected-load utilization and overload flags, drill due status (`ok`, `due_soon`, `overdue`, `issues_last`, `failed_last`, `never_drilled`), and overall readiness (`ready`, `warning`, `critical`, `retired`). Missing inputs stay `NULL` (`—`) and set explicit `incomplete` flags.
  - `BackupPowerController` exposes 7 farm-scoped endpoints under `/api/v1/farms/{farmId}/backup-power/{overview,generators/{equipmentId}/spec-versions,links,links/{linkId}/unlink,drills}` gated by `field_ops` module + `equipment` scope (`field_operator` reads and logs drills; `supervisor+` manages specs, links, and unlinks). Zero actuator-like route words are used.
- **Web & Mobile Surfaces:**
  - Web adds the **Backup power** (`backupPower`) tab in **Work** (`FieldDataPages.tsx` → `BackupPowerPanel.tsx`) with summary KPI strip, per-generator readiness cards, spec version history, asset link/unlink dialogs, drill form, and unlinked critical assets gap list, fully localized in EN/ID.
  - Mobile adds offline-capable `BackupPowerScreen` (`/backup-power`, reachable from `EquipmentScreen` and `FieldOpsLauncherScreen`) backed by cached `backup_power_overview` documents and an append-only `backup_power_drill` offline queue mutation (`ConflictPolicy.appendOnly`), fully localized in EN/ID ARB files.
- **Contract Parity:** All 9 DTOs (`GeneratorSpec`, `GeneratorAssetLink`, `TestedAssetRef`, `TransferDrill`, `FuelItemOption`, `FuelTankOption`, `CriticalAssetOption`, `GeneratorReadiness`, `BackupPowerOverview`) are registered in `ContractTest.java` and mirrored in `frontend/src/types/api.ts`.
- **Demo Seed (`099_full_demo_dev_seed.sql`):** Seeds `GEN-01` and `GEN-02`, `FUEL-SOLAR` diesel stock (`480 L`), specs, links to `CR-1`, `P-1`, and one `water_unit` (leaving `CR-2` and `P-2` unlinked), and 2 sample drills on Farm ALPHA.

</details>

---

<a id="s-2-60"></a>

### §2.60 Resistance Rotation Warning

Adds an optional mode-of-action (`MoA`) group to both the crop-protection product catalog and generic inventory items (including veterinary treatments), and raises an advisory `RESISTANCE_ROTATION_WARNING` alert and inline warning notice whenever the same group is used three or more times in a row on a block (falling back to the zone when unassigned) or a herd. Warnings never block recording a treatment, and unclassified (`null`) treatments break the consecutive streak rather than guessing.

<details><summary>Technical detail</summary>

- **Schema & Seed (`133_resistance_rotation_warning.sql`):**
  - Adds nullable `mode_of_action_group` (max 64 trimmed chars) to `crop_protection_products` and populates starter `FRAC`/`IRAC`/`HRAC` groups on the 8 global templates from `107` without mutating `crop_protection_product_versions`.
  - Adds nullable `mode_of_action_group` to `inv_items` for veterinary medicines and spray stock items, plus lookup indexes on `crop_treatments (farm_id, zone_id, applied_at desc, id desc)` and `livestock_events (farm_id, group_id, observed_at desc, id desc) where event_type = 'treatment'`.
  - `supabase/seed/099_full_demo_dev_seed.sql` adds demo veterinary item `VET-IVM-DEMO` (`Ivermectin 1%`, `Macrocyclic Lactone (ML)`).
- **Backend (`cropprotection/`):**
  - `ResistanceRotationMath` normalizes case/whitespace, stops consecutive counting immediately on `null` or a different group, and previews upcoming applications (`DEFAULT_THRESHOLD = 3`).
  - `ResistanceRotationService` evaluates block-wide (or zone-wide if unassigned) crop treatments via `coalesce(cp_ver, cp_item, ii_direct, ii_lot)` and herd treatments via `coalesce(ii_direct, ii_lot, ii_ledger, ii_text)`, raising deduplicated `WARNING` system alerts (`RESISTANCE_ROTATION_WARNING`) without blocking writes.
  - Wired into `CropProtectionCatalogService`, `InventoryService`, `CropTreatmentService`, `HerdEventService` (now also validating and persisting `livestock_events.item_id`), and `CoreOpsController` read-only preview endpoints (`GET .../zones/{zoneId}/treatments/rotation-check` and `GET .../animal-groups/{id}/treatments/rotation-check`).
- **Web & Mobile UI (100% EN/ID Parity):**
  - Adds optional `modeOfActionGroup` input to `ProfilesPanel.tsx` (`CropProtectionCreateForm`) and `FORMS.items` (`inventory.ts`).
  - Shows MoA tags and inline pre-save/post-save advisory warning banners in `CropTreatmentForm.tsx` and adds an optional veterinary stock item selector with live rotation preview in `FieldDataPages.tsx`.
  - Registers `RESISTANCE_ROTATION_WARNING` in `frontend/src/i18n/{en,id}.ts`, `mobile/lib/core/theme/enum_formatter.dart`, and `mobile/lib/l10n/app_{en,id}.arb`.
- **Contract Parity:** `RotationWarning` and `RotationCheck` are registered in `ContractTest.java` and mirrored in `frontend/src/types/api.ts` and `frontend/src/api/client.ts`.

</details>

---

<a id="s-2-70"></a>

### §2.70 Web Productivity & Mobile Field Ergonomics

Improves daily office workflows on Web (monthly operations calendar, create/quick actions from `Ctrl+K`, shareable saved zone filter views, office wallboard mode, and QR sticker-sheet presets) and outdoor field usability on Mobile (supervisor NDEF NFC tag writing, one-tap repeat-last-entry on the feeding and irrigation forms, and high-contrast one-hand glove mode). Zero database schema or backend API contract changes are introduced.

<details><summary>Technical detail</summary>

- **Web Productivity:**
  - **QR Sticker-Sheet Presets (`frontend/src/lib/labels.ts`, `LabelsPanel.tsx`, `style.css`):** Adds preset layouts for free grid (50 × 50 mm), A4 24-up (63.5 × 33.9 mm), A4 12-up (63.5 × 72 mm), thermal roll 50 × 30 mm, and thermal roll 40 × 40 mm, plus visible select-all / clear-all controls.
  - **Create/Quick Actions in `Ctrl+K` (`QuickSearch.tsx`, `App.tsx`):** Surfaces role- and module-aware quick actions (open monthly calendar, launch office wallboard, print QR labels, log zone event, plan irrigation) when the palette opens or matches the query, with `ArrowUp`/`ArrowDown`/`Enter` keyboard navigation.
  - **Shareable Saved Filter Views (`frontend/src/lib/savedFilters.ts`, `ZoneList.tsx`):** Persists named zone filter presets (`query`, `status`, `alertsOnly`) in `localStorage` and round-trips active filters through the `?zf=` URL query parameter with a one-click copy share link button.
  - **Unified Monthly Operations Calendar (`OperationsCalendar.tsx`, `menuRegistry.ts`, `AppShell.tsx`):** Adds the `Calendar` view in the `today` navigation group, aggregating real work orders, irrigation plans, and vaccination-due rows per farm (gracefully scoped by enabled modules) with month navigation and a day-detail panel.
  - **Office Wallboard Mode (`WallboardMode.tsx`, `App.tsx`):** Full-screen live status overlay using semantic CSS tokens (`--c-page`, `--c-card`, `--c-line`, `--c-ink`), displaying KPI summary, open alerts, stressed/critical zones, live clock, 60-second auto-refresh toggle, pause/resume, and `Esc` exit. Missing device or alert states render as `—`.
- **Mobile Field Ergonomics:**
  - **Supervisor NDEF NFC Tag Writer (`nfc_reader.dart`, `scan_screen.dart`):** Adds `encodeNdefUriRecord` (NFC Forum Well-Known `RTD_URI` with prefix compression) and `NfcReader.writeUri` returning `NfcWriteResult` (`written`, `unavailable`, `readOnly`, `tooSmall`, `cancelled`, `failed`). Exposed from `ScanScreen` only when NFC hardware is available and the active farm role is `owner`, `manager`, or `supervisor`. Preserves `bumi://v1/{type}/{id}` round-trip compatibility.
  - **One-Tap Repeat Last Entry (`form_draft_store.dart`, `bumi_repeat_entry_button.dart`):** Adds per-user `LastEntryStore` inside the encrypted `LocalDatabase` (stripped of timestamps, idempotency keys, and photo paths; `null` numeric values preserved verbatim) plus a `>= 48dp` `BumiRepeatEntryButton`. The button shows on the **Feeding** and **Irrigation** forms once an entry has been saved on that phone for that farm. It copies only picks and planned amounts (herd, feed, quantity and unit; zone, line and duration), never dates, times, notes or measured values, and it skips a herd, zone, line or feed that no longer exists. A banner names what was copied and its **Clear** action takes back only those answers. Remembered entries are wiped on sign-out and on a change of person.
  - **High-Contrast One-Hand Glove Mode (`app_colors.dart`, `app_theme.dart`, `theme_mode_provider.dart`, `bumi_glove_mode_tile.dart`, `app.dart`):** Adds `AppColors.highContrast`, `BumiTheme.highContrast()` (`>= 56dp` button targets and `2px` strong borders), persisted `gloveModeProvider`, and a switch on **Profile** that applies the theme through `MaterialApp`. While it is on, a banner above the main tabs says so and offers **Turn off**.
  - **Voice notes:** not available on screen. The storage and card widgets exist, but no microphone recording is wired yet.
- **Localization:** 100% EN/ID key parity added in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb`.

</details>

---

<a id="s-2-73"></a>

### §2.73 Rain-Delay Tag on Work Orders & Palm Harvest Rounds

Operators and supervisors can mark active work orders and oil palm harvest entries as **Rain-delayed** in one tap. The server looks up that farm-local day's measured gauge rainfall via `RainGaugeLookup` and stores `NULL` (rendered as `—`) whenever no reading exists—never coercing missing rainfall to `0`.

<details>
<summary>Technical detail</summary>

- **Schema (`155_rain_delay_tags.sql`):**
  - Adds nullable `delay_reason` (`'rain_delayed'`), `delay_rainfall_mm` (`>= 0`), `delayed_at`, and `delayed_by` columns to `work_orders` with `ck_work_orders_delay`.
  - Adds append-only `palm_harvest_rain_delays` (`forbid_mutation()` trigger, RLS `field_operator` read, `bumi_api` insert) so immutable `palm_harvest_entries` rows are never updated. Ends with `call public.apply_api_policies();`.
- **Backend (`FieldOpsController`, `WorkOrderService`, `PalmHarvestController`, `PalmHarvestService`):**
  - `POST /api/v1/farms/{farmId}/work-orders/{id}/rain-delay` (`field_ops`, `FIELD_OPERATOR+`, `Idempotency-Key`) tags `assigned` or `in_progress` orders and stamps zone-then-block daily rainfall (`zoneDailyRainMm` / `blockDailyRainMm`) for the action's farm-local day. Rejects `completed` / `cancelled` orders with `409`.
  - `POST /api/v1/farms/{farmId}/palm-harvest/entries/{entryId}/rain-delay` (`crop_plantation`, `FIELD_OPERATOR+`, `Idempotency-Key`) appends a `palm_harvest_rain_delays` row for that entry's `harvest_date` using zone-then-block gauge lookup (`NULL` when absent). `entriesPage` exposes the latest rain-delay tag via a lateral join.
- **Web UI (EN/ID):** `FieldDataPages` (work orders) and `PalmHarvestPanel` (harvest log table) render a one-tap **Rain-delayed** action button and a warning badge formatted as `Rain-delayed · X mm` or `Rain-delayed · —` (`Tunda hujan · ...` in Indonesian).

</details>

---

<a id="s-2-74"></a>

### §2.74 Web Productivity & Mobile Field Ergonomics (Part 2)

Completes the remaining operational setup, lifecycle, and mobile ergonomics workflows on top of [§2.70](#s-2-70): CSV bulk onboarding import with preview, opt-in training demo farm provisioning (disabled in production), non-destructive block/zone/irrigation-line rename and soft retirement, scheduled auto-activation of `planned` crop batches by farm timezone, camera/RFID ear-tag lookup, multi-crew shared-phone PIN switching with isolated per-user queues, and offline voice-note draft metadata slots.

<details><summary>Technical detail</summary>

- **Schema (`156_asset_soft_retire.sql`):**
  - Adds `is_active` (default `true`) and `retired_at` to `blocks` and `irrigation_lines`, and `retired_at` to `zones`. Historical readings, calculation runs, and profile versions are never deleted or mutated.
  - Adds partial index `ix_batches_planned_start` on `batches (farm_id, start_date) where status = 'planned'` and finishes with `call public.apply_api_policies();`.
- **Backend (`setup/`):**
  - `AssetLifecycleService` + `SetupController` expose `GET .../lifecycle/{blocks,zones,water-lines}` (`SUPERVISOR+`) and `PATCH .../{blocks,zones,water-lines}/{id}` (`MANAGER+`) for non-destructive rename and soft retirement/restore.
  - `BatchActivationService` runs hourly (`${bumi.batch-activation.cron:0 15 * * * *}`) and via `POST .../batches/activate-due` (`MANAGER+`, `crop` scope), activating due `planned` batches in each farm's local timezone with `FOR UPDATE SKIP LOCKED` while skipping any conflict against an existing active batch on `(zone_id, subarea_key)`.
  - `DemoFarmService` exposes `POST /api/v1/organizations/{organizationId}/demo-farm` (`owner` org membership required), strictly disabled unless `bumi.demo.enabled=true` (returns access denied by default in production). Provisions a `[TRAINING]` sandbox farm without modifying production seeds.
- **Web (`frontend/`):**
  - `onboardingImport.ts` + `OnboardingImportCard.tsx`: RFC 4180 CSV parser, downloadable template, row-level validation (duplicates, invalid/negative area, blank area kept `null`, unknown soil/block refs), preview table, and deterministic per-row `Idempotency-Key` imports via existing `createBlock` / `createZone` endpoints.
  - `AssetLifecycleCard.tsx`: tabbed block/zone/line lifecycle manager with rename prompt, retire confirmation, restore button, and *Show retired* toggle inside `SetupPanel.tsx`.
  - `SetupPanel.tsx`: adds *Activate due batches* (`manager+`) and *Create training demo farm* (`owner`) actions.
- **Mobile (`mobile/`):**
  - `ear_tag_matcher.dart` + `scan_screen.dart`: normalizes camera-scanned or typed ear-tag/RFID strings (exact + trailing-digit matches) into animal passports or livestock forms while preserving `bumi://v1/{type}/{id}` QR/NFC priority.
  - `offline_session_manager.dart`: adds `CrewProfile`, `registerCrewProfile`, `listCrewProfiles`, and `switchCrewWithPin` so crew members on a shared phone can switch with their own salted PBKDF2 PIN ([§2.42](#s-2-42)) without wiping or exposing another user's queued `sync_records` or `pending_attachments`.
  - `voice_note_store.dart` + `bumi_voice_note_card.dart`: per-user encrypted draft metadata store (`60s` / `2 MB` limits) and `VoiceRecorder` abstraction with `>= 48dp` UI controls (`UnavailableVoiceRecorder` default until a native mic plugin is bundled).
- **Localization:** 100% EN/ID key parity added in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb`.

</details>

---

<a id="s-2-84"></a>

### §2.84 Mobile Permission Onboarding

After the first sign-in the mobile app walks the user through four swipeable slides (camera, photos, location, notifications), each with a farm illustration and one button to allow that permission. Nothing is required: the user can pass a single slide or skip the whole screen, and the app keeps working offline without any of these permissions.

<details><summary>Technical detail</summary>

- `PermissionsScreen` (`/permissions`) is a `PageView` with a Skip action, a pill progress indicator and one primary button per slide: Allow, then auto-advance; Next or Get Started when already granted; Open Settings after a permanent refusal.
- Photos come from the system photo picker, so that slide is always shown as allowed.
- Completion and Skip are both stored in local `app_settings` (`onboarding.permissions`), which a data wipe keeps.
- Illustrations are in `mobile/assets/onboarding/`; only the four used by the slides are bundled.

</details>

---

<a id="s-3"></a>

## 3. Open Risks & Known Gaps

This section lists only risks, limitations, and unverified surfaces that remain open on `main` today.

<a id="s-3-1"></a>

### 3.1 Open Agronomic, Veterinary & Engineering Sign-Offs (`A1`)

Migration `053_january_safety.sql` pins `water_balance` on `@1` so `water_balance@2` cannot activate automatically on unverified defaults, and both clients surface `is_placeholder` notices whenever placeholder parameters are cited. Before relying on automated thresholds in commercial production, domain specialists must review and publish verified versions for:

- **Water balance v2, salinity & hydraulics:** `crop_water_param_versions`, `soil_water_param_versions`, and `irrigation_line_attribute_versions` (`water_balance@2`, `021`), `flora.salinity@1` (`022`), and `hydraulics.line@1` (`023`).
- **Telemetry & operational risk thresholds:** `telemetry.health@1`, `telemetry.dewpoint@1`, and `telemetry.residual@1` (`015`), plus the 7 global threshold configs in `085` (`iot.sensor_limits@1`, `iot.paddock_alarm@1`, `forecast.risk@1`, `company.machine_risk@1`, `fire.dry_day@1`, `livestock.calendar@1`, and `livestock.vaccine_drafts@1` PMK/LSD schedule drafts).
- **Crop agronomy, circular NPK & hydroponics:** `flora.npk@1` (`032`), `fertilizer_policy_versions` (`043`), `crop_agronomy_param_versions` and `flora.gdd@1` / `flora.vpd@1` / `flora.disease@1` / `flora.yield@1` (`090`), `flora.hydro_solution@1` (`091`), oil palm `age_band_rules` (`084`), `harvest.trip@1` / `harvest.block@1` reconciliation tolerances (`041`), and Tier 2 Indonesian crop/soil profiles (`086`).
- **Livestock & aquaculture:** `fauna.thi@1` and `fauna.stocking@1` (`031`), `fauna.ration@1` (`042`) and the `fauna.ration@2` deficit thresholds (`112`), Tier 2 livestock `species_profile_versions` (`086`), poultry milestone day traits (`point_of_lay_days`, `peak_lay_days`, `culling_days`, `incubation_days`, `132`), `aqua.growth@1` weight-band tables (`080`), `aqua.water_quality@1` (`089`), aquaculture `target_harvest_weight_g` seeds (`CATFISH`, `BANDENG`, `VANNAMEI`, `132`), and populating verified water-quality and stocking-density limits across global `aqua_profile_versions` (`071` and Tier 2 `TILAPIA`, `GURAME`, `PATIN`, `CARP` in `086`, which currently default to `NULL`).
- **Cold chain, circular compost & batch costing:** `product_profile_versions` and `meat.carcass@1` (`092`), `cold.heat_load@1` / `cold.storage@1` / `cold.unit_cost@1` (`093`), `circular.compost@1` (`094`), and `costing.batch@1` (`095`).

<a id="s-3-2"></a>

### 3.2 Operational & Security Readiness

- **Default API database role (`S4`):** Non-superuser role `bumi_api` and `apply_api_policies()` are defined in `082` and `087`, but `bumi.security.db-rls-role` (`BUMI_DB_RLS_ROLE`) still defaults to blank in `application.yml`. All web views load under `BUMI_DB_RLS_ROLE=bumi_api` for every role, and a user from another organization could not read or change farm data through the API. Migration `118` adds the insert policies for organization-wide rows. Before flipping the default on, repeat the pass of the web forms, replace the open policies ([§4.2](#s-4-2)), and complete a phone sync pass under the role. `apply_api_policies()` grants the role only on tables with row-level security, which is every application table. The single table without a grant is PostGIS's own `spatial_ref_sys` coordinate catalog (created by `004_gis_foundation.sql:9`), which holds no farm data.
- **Repair migration `096` on existing databases:** Any persistent environment migrated through `089`–`095` must apply `096_restore_run_input_ref_types.sql` so `run_input_refs_ref_type_check` permits `'fertilizer_nutrient_credit'`, `'block_nutrient_entry'`, and `'species_profile_version'`.
- **Mobile release signing & iOS build verification (`S8`):** Android release builds intentionally fail closed until a production keystore (`android/key.properties` or `BUMI_KEYSTORE_*`) is provisioned. iOS `isExcludedFromBackup` MethodChannel and `Podfile` SQLCipher hardening are implemented ([§2.50](#s-2-50)), but macOS `pod install && flutter build ios --no-codesign` and on-device backup-attribute verification remain open. The project pins Gradle 9.1.0, which Flutter 3.50 refuses without `--android-skip-build-dependency-validation` (it needs 9.3.1 or later).
- **CI/CD, live backups, external alerting & third-party terms (`R8`):** Operational metrics (`OperationalMetrics` / `OperationalHealthIndicator`), `scripts/backup-restore-drill.sh` (including `--self-test` role stubs for `authenticated` and `bumi_api`), and `docs/ops/` runbooks are implemented ([§2.50](#s-2-50)). Remaining pre-launch prerequisites include provisioning external Prometheus/Alertmanager scraping against `/actuator/metrics`, executing a staging restore drill and scheduled production backups, automated CI pipelines, container deployment manifests, and commercial terms review for Open-Meteo and Esri satellite tiles.
- **SMS sign-in limits:** the limits are kept in memory per server instance and reset on restart. The per-IP limit uses the direct client address, so behind a reverse proxy all users share it unless `SERVER_FORWARD_HEADERS_STRATEGY` is set for a trusted proxy. Crew accounts need a phone number set in Supabase Auth, because email invites do not add one.

<a id="s-3-3"></a>

### 3.3 Built on Server, Missing UI or Prepared Only

- **Gate passes are not verified:** a scanned gate pass only pre-fills the form. Its `pass` token is stored with the record and is not checked against any issuer, and there is no screen to create or print passes ([§2.72](#s-2-72)).

<a id="s-3-4"></a>

### 3.4 Known Open Code Issues

Remaining open code issues verified on `main`. File names are unique within `backend/src/main/java`, `frontend/src`, `mobile/lib`, or `supabase/migrations`.

#### Phone app on a real device

The debug build was used on an Android 14 phone against a live server, in both languages and both themes. Signing in, the PIN, the tool screens, offline work orders, reports, and readings, and the automatic upload after reconnecting work, and offline entries keep their original time.

- **Not yet checked on a device:** restoring drafts and recovering a camera photo after Android destroys the screen or kills the process. Work-order and trip photos are queued at once and are not recovered if the app is killed while the camera is open.

#### Dispatch documents and labor export

- **Bulk handoffs skip holds.** `PostProductionService` ships lots through `pp_bulk_handoffs` without checking inventory holds.
- **Batch cost ignores piecework.** `costing.batch@1` (`CostingBatchService.queryLaborCost`) counts zone attendance only, and a farm-wide run returns `0` labor instead of missing.
- **Earnings list is capped.** `CrewService.earnings` silently stops at 500 attendance and 500 piecework rows. The labor export reads the rows itself.
- **Whole lots only.** A dispatch document cannot carry part of a lot; lot splitting is not built.
- **Direct dispatch of part of a lot.** `POST /commerce/dispatches` (`CommerceService.createDispatch`) accepts a quantity smaller than the lot and still marks the whole lot dispatched.

#### Benchmark and offline map

- **Offline map limits.** A place name using letters outside the two bundled glyph ranges, or a label file left half written, can leave that part of the offline map blank. An interrupted download starts again from the beginning.

<a id="s-3-5"></a>

### 3.5 Not Yet Verified on Live Hardware or External Services

- Procurement approvals and stock-count postings are protected by the server's role checks; the database row policies for `bumi_api` do not limit those writes by role.
- Procurement ([§2.63](#s-2-63)): the purchasing and stock-count screens have not been checked in a real browser or on a phone, including delivery photos, offline sync, and layout at large text size. A stock use that syncs after its shelf count was posted would remove the goods twice; the review screen only warns the supervisor to sync all phones first.
- Cycle scorecards ([§2.66](#s-2-66)): the target, closing and past-cycle screens have not been checked in a real browser.
- Loss sign-off ([§2.65](#s-2-65)): the web pages have not been checked in a real browser, and the photo step of the death and pond mortality forms has not been checked on a phone.
- The A4 morning briefing sheet on a real printer (the browser PDF output is correct), and pasting the copied briefing from a physical phone.
- Physical Android and iOS devices in offline field conditions (camera chunked upload, GPS lock, NDEF NFC tag scan, Shift PIN + biometric unlock, airplane-mode queue recovery).
- Web forms under `BUMI_DB_RLS_ROLE=bumi_api` that are not covered: the edit, retire, and delete buttons beside the forms for each role; the map uploads, **Profiles**, and **Devices** for roles below owner. The entry forms were saved as owner, manager, supervisor, and field operator, including the full fertilizer chain from batch to sale, the manure chain from collection to block and digester, feed mixing, irrigation node links, and the terrain and satellite uploads. Opening the 34 views is verified for all four roles in both languages at desktop and phone width; no view scrolls sideways.
- Parts of the phone app that the pass on a physical Android phone did not cover: photos, GPS, QR and NFC scanning, biometric unlock, large system text, refused and conflicting entries, manager and owner accounts, a release build, and saving the livestock, aquaculture, harvest, and stock forms.
- The batched phone download and the retry timer on a physical phone: that a saved entry causes one `/phone-cache` request, that Home and Trips match the web, and that a refused record stops the two-minute retry.
- SMS code sign-in against a live Supabase project and SMS provider, and a browser and phone pass of the new sign-in and display-name screens.
- **Crop strata water & nutrient needs ([§2.79](#s-2-79)):** water balance, fertilizer/NPK, and stage calculations cover the main crop (`subarea_key = ''`) only; water and nutrient adjustments for lower crop layers (`canopy`, `middle`, `ground`) are not calculated and require agronomic sign-off.
- Physical MQTT broker and live field hardware (soil probes, flow meters, pen climate sensors, aquaculture water-quality probes, animal GPS collars, tractor trackers).
- Offline maps: the licence for copying map extracts to phones is not confirmed and the feature must not be released until it is; the full Indonesia cut, its size and cut time, and iOS have not been tried.
- Production S3 object storage for attachments, Firebase Cloud Messaging / APNs push delivery, and a live NASA FIRMS API map key.
- **Government price feeds ([§2.67](#s-2-67)):** built and tested only against saved response shapes, never against the live PIHPS and SP2KP servers. Whether PIHPS "Semua Provinsi" stays national when one province is asked for, and which `tipe_komoditas` value SP2KP accepts, need a first live run. The agencies' terms for automated use have not been checked. The price cards have not been checked in a real browser.

---

<a id="s-4"></a>

## 4. Todo List & Future Ideas

This backlog contains **strictly unfinished work** (`S` up to 1 day · `M` several days · `L` 1+ weeks) plus unscheduled product ideas (`💡`). When any item below ships on `main`, document it in Part 2 (and Part 1 if formulas or migrations change) and delete it from Part 4.

<a id="s-4-1"></a>

### 4.1 Pre-Pilot, Sign-Off & Operations

- [ ] **Domain-expert sign-off on `PLACEHOLDER` parameters (`A1`)** `M`: agronomist, veterinarian, aquaculture specialist, refrigeration engineer, and finance review of the 38 `PLACEHOLDER` `calc_config_versions` seeds, Tier 2 crop/soil/species/product/cold-room profiles, `crop_agronomy_param_versions`, PMK/LSD vaccine schedule drafts, oil palm harvest tolerances, `NULL` water-quality/density limits on global `aqua_profile_versions`, the `care.cues` reminder windows and thresholds, the four species traits `weaning_age_days`, `dry_off_days_before_due`, `lactation_days` and `rebreed_after_days`, and the crop stage sheet (`docs/agronomy-stage-sign-off.md`) ([§3.1](#s-3-1)).
- [ ] **Manual browser + physical-phone smoke pass & `bumi_api` default flip (`S4`)** `M`: execute [docs/manual-field-test-checklist.md](docs/manual-field-test-checklist.md) against a database running `BUMI_DB_RLS_ROLE=bumi_api` (web module toggle, Audit Log, Zone diagnostics + `TraceDrawer`, fertilizer dispatch, offline mobile aquaculture reading + photo sync), then set `bumi_api` as the default in `application.yml`.
- [ ] **Provision production Android keystore & verify iOS build on macOS (`S8`)** `S`: generate the production Android upload keystore and wire `key.properties` / CI `BUMI_KEYSTORE_*` secrets; run `pod install && flutter build ios --no-codesign` on macOS and confirm `NSURLIsExcludedFromBackupKey` on `bumi_agropastura.db` per `docs/ops/mobile-release-runbook.md`.
- [ ] **Wire external monitoring & run staging restore drill (`R8`)** `S`: connect Prometheus/Alertmanager (or Grafana) scraping and alert rules from `docs/ops/monitoring-alerting.md`, and run `scripts/backup-restore-drill.sh` against a staging database snapshot.
- [ ] **CI/CD pipeline, deployment kit & backup drill** `M`: automated server, web, and Flutter 3.47+ builds on every push; container deployment templates and environment guide; configure private Supabase/S3 attachment storage in staging/production; scheduled PostgreSQL + photo backup and restore drill.
- [ ] **External data & service provisioning** `S`: verify commercial Open-Meteo and Esri satellite imagery licensing, configure production NASA FIRMS map key, and connect Firebase/APNs push project and live MQTT broker.

<a id="s-4-2"></a>

### 4.2 Active Engineering Backlog

`P0`–`P3` show priority. `D` codes refer to the evidence in [§3.4](#s-3-4).

#### Mobile Application
- [ ] **End-to-end web & mobile flow suite** `L`: start with a small check that opens every view and tab against a seeded database and fails on any `5xx` response or crashed view, then automated end-to-end daily-operations regression tests across web and Flutter 3.47+.

<a id="s-4-3"></a>

### 4.3 Future Ideas (`💡`)

Unscheduled product concepts (`💡`). Every item below requires explicit approval before implementation and must preserve all platform guardrails (advisory-only, non-diagnostic, append-only, zero payment execution).

#### Field Operations & Estate Intelligence

- [ ] 💡 **Loss and shrinkage signals** `M`: advisory outlier flags that compare tank and fuel records (`tanks`, `equipment_logs`) with tractor distance and engine hours, input use per hectare across similar blocks, loose-fruit ratios, and unusual mortality before holidays. Flags name places and periods, never people. No cross-check exists today.
- [ ] 💡 **Road, bridge, and drainage access log** `M`: append-only map incidents (`road_impassable`, `bridge_weight_limit`, `canal_blocked`, `fence_breach`) that warn the harvest round planner and truck loads when a block's route is blocked. No table holds access incidents today.
- [ ] 💡 **Fire and pest buffer around the boundary** `S`: hotspot alerts already use a configurable 1–50 km radius (`049_fire_settings.sql:7`), but measure from one farm point (`HotspotSyncService.java:71,96`). Measure from the estate boundary instead, and warn when pest scouting alerts appear on a neighboring block of the same farm.

#### IoT, Device Operations & Watch Station

- [ ] 💡 **Batch "Maintenance Round" work orders** `S`: group `BATTERY_SERVICE_DUE` and `DEVICE_STALE` devices into a single maintenance work order ordered along the estate map to cut field travel time.
- [ ] 💡 **Append-only calibration & maintenance log** `M`: immutable before/after reference readings tied to `SENSOR_BIAS_SUSPECT` alerts ([§2.10](#s-2-10)) and hardware failure tracking so drift corrections and replacements stay auditable.
- [ ] 💡 **Gateway / power-outage alert grouping** `S`: collapse simultaneous `DEVICE_STALE` events within the same block or gateway into one grouped outage alert to reduce notification noise.
- [ ] 💡 **Tractor block-coverage summary & movement alerts** `M`: per-block coverage summaries plus after-hours and estate-exit movement alerts for `TRACTOR_TRACKER` devices ([§2.16](#s-2-16)).
- [ ] 💡 **Fleet & contractor proof cross-check** `M`: compare `TRACTOR_TRACKER` and `equipment_logs` hours plus fuel draws against work orders or *borongan* progress to flag idle burn or unverified block claims (extends the tractor-coverage and fuel-drop checks here without auto-deducting pay).
- [ ] 💡 **Fuel-drop vs. logged-use cross-check** `S`: automated comparison of `FUEL_TANK` telemetry drops against `equipment_logs` and generator load-transfer drills ([§2.61](#s-2-61)), complementing the tank-and-distance loss-and-shrinkage idea above.
- [ ] 💡 **Neighbor-sensor sanity check** `S`: cross-check nearby `RAIN_GAUGE` and `WEATHER_STATION` units against each other to surface outliers, clogged funnels, stuck sensors, or local micro-faults.
- [ ] 💡 **Microclimate & spray-window cues** `S`: pair canopy/zone humidity, dew point ([§2.10](#s-2-10)), and wind-speed logs into non-diagnostic spray-drift or fungal-watch hints on field forms, complementing the forecast-based spray badges in [§2.12](#s-2-12).
- [ ] 💡 **Cold-chain door & power continuity** `M`: distinguish brief restock door openings from true thermal excursions using compressor/generator runtime context ([§2.61](#s-2-61)), and flag unlogged energy spikes.
- [ ] 💡 **Pond & biofloc/RAS pre-feed resilience cue** `S`: surface dissolved-oxygen drops, backup-power readiness ([§2.61](#s-2-61)), and recent feeding context before feed rounds.
- [ ] 💡 **Automated sensor-backed proof badges & buyer dossiers** `M`: bundle sensor-backed compliance summaries (such as cold-room compliance percentage and temperature bands from `COLD_ROOM_SENSOR`), calibration history, and `source` provenance into read-only Asset Passports ([§2.52](#s-2-52)), audit packs, and buyer dossiers.

#### Worker Mastery & Offline Mobile Field Coach Extensions
*(Core Mobile Field Coach, post-harvest SOPs/guides/drills, and opt-in supervisor badge sharing & Crew Readiness tab are live in [§2.43](#s-2-43).)*

#### Crops, Oil Palm, Biogas, Livestock & Aquaculture Ideas
- [ ] 💡 **Advisory photo FFB ripeness check** `L`: advisory-only camera oil palm FFB ripeness helper (no autonomous grading overrides).
- [ ] 💡 **Nursery culling checkpoints and mating ancestry check** `S`: 3, 6, 9, and 12-month selection checkpoints on `nursery_batches` (cull movements already exist in `062`), and a shared-ancestor notice before `LivestockService.java:243-257` records a mating.

#### Commercial, Compliance, Mobile Ergonomics & Ecosystem Ideas
- [ ] 💡 **More government price sources** `M`: adapters for Bapanas, KKP fish prices (catfish, tilapia, vannamei) and provincial Disbun oil palm TBS/FFB age-band tables on the board in [§2.67](#s-2-67).
- [ ] 💡 **EUDR plot and land-legality export** `M`: for each dispatched lot, bundle origin-block GeoJSON with six-decimal WGS84 coordinates, a polygon validity check for plots over 4 ha, and land-title type (`HGU`, `SHM`, `SKT`, `STDB`). Topology checks (`GeoMath.java:81`) and GeoJSON export (`GisController.java:237`) can be reused; land-title fields do not exist. The certification packs below stay separate.
- [ ] 💡 **Certification audit packs, carbon/circularity ledger & agrifinance dossiers** `M`: one-click auditor evidence bundles for ISPO, RSPO, IndoGAP, Halal, and NKV (lot genealogy, PHI/withdrawal logs, vaccinations, CoAs, land/permit document store with expiry reminders, workplace safety incident logs); biogas and organic-fertilizer emissions/circularity summary; and read-only yield/herd/weather export dossiers for KUR or parametric weather insurance claims (export records only; zero lending or banking).
- [ ] 💡 **Native microphone plugin & binary `.xlsx` import** `S`: optional follow-ups split from [§2.74](#s-2-74) — bundle `record`/`just_audio` for live mobile audio capture on top of `VoiceRecorder` / `VoiceNoteStore`, and add binary `.xlsx` parsing alongside the shipped CSV onboarding importer.
- [ ] 💡 **External accounting connectors, WhatsApp/Telegram bot, CV hook & read-only partner API** `L`: idempotent journal/invoice connectors for Accurate Online, Mekari Jurnal, and Odoo (accounting export only; zero payment execution); inbound/outbound WhatsApp & Telegram daily digests; confidence-tagged draft observations from external drone/barn cameras requiring human confirmation; read-only rate-limited partner API keys; and citation-backed plain-language search over stored farm records (*Ask your farm*).
