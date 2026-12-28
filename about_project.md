# 🌱 Bumi Agropastura

**An advisory-only farm operations platform for plantation and livestock companies in Indonesia.**
It collects what happens in the field (by hand, from a phone without signal, or from sensors), runs versioned scientific calculations on it, and tells people what needs attention. It never controls equipment and it is not an accounting system.

> **Snapshot:** `main` at `ce88a57`, reviewed 26 December 2026 by reading the code. What was and was not run is in [§3.6](#s-3-6).
> Work on unmerged branches is described in [§3.4](#s-3-4) and is **not** counted as built.

| Part | What you find there |
|---|---|
| [**1. Overview**](#s-1) | what the product is, who uses it, how it works, how the code is laid out, and [all scientific formulas](#s-1-10) |
| [**2. Features**](#s-2) | every feature by area: a short explanation first, full technical detail folded underneath |
| [**3. State of the project**](#s-3) | what is unfinished, known issues by severity, work in progress on branches |
| [**4. Todo list**](#s-4) | what to do next, from urgent to ideas |

### 🚨 Read this first

| # | What | Why it matters | Where |
|---|---|---|---|
| 1 | **`water_balance@2` takes over on 1 January 2027** with placeholder crop, soil and threshold values | irrigation advice will rest on numbers no agronomist has confirmed. Salinity and pipe checks already use placeholders today | [§3.3 A1](#s-3-3) |
| 2 | **Irrigation approval can be bypassed in the database** | a field operator may insert an already approved plan through Supabase's own API | [§3.3 S1](#s-3-3) |
| 3 | **A farm manager can widen their own permission scopes** in the database | the scope limits do not hold against a manager | [§3.3 S2](#s-3-3) |
| 4 | **Unsent phone records can be sent under another person's name** | wrong person in the audit trail | [§3.3 D1](#s-3-3) |

### 📊 The project in numbers

| Server | Web | Phone | Data |
|---|---|---|---|
| 258 API routes in 24 controllers | 20 menu pages | 17 kinds of offline entry form | 147 tables |
| 14 calculation modules | 1,489 texts, each in English and Indonesian | 721 texts, each in English and Indonesian | 50 migration files |
| 15 background jobs, 904 tests (tested on `a45f69a`) | 160 tests in 30 files (tested on `a45f69a`) | about 158 tests in 30 files (tested on `a45f69a`) | 18 sensor and tracker types |

---

<a id="s-1"></a>

## 1. Overview

### 1.1 What problem it solves

Estate and livestock records usually live in notebooks, chat messages and separate spreadsheets. Bumi puts them in one place and answers four daily questions:

1. **What needs attention now?** Dry zones, sick or crowded herds, silent sensors, overdue work, expiring stock.
2. **What should we do about it?** For example how many millimetres of water a zone needs, and why.
3. **What was actually done?** Who recorded it, when, with which photo.
4. **Can we prove it?** Every number can be traced back to its inputs, and history is never overwritten.

### 1.2 Who uses it

| Role | Typical person | Main place | What they do |
|---|---|---|---|
| `field_operator` | field or pen crew | phone | record readings, irrigation, animal and crop events, photos, stock usage; do work orders |
| `supervisor` | block or section head | phone and web | the above, plus run calculations, approve plans, handle alerts, hold stock, create work orders |
| `manager` | estate manager | web | the above, plus devices, setup values, templates, fertilizer release, map editing |
| `owner` | company owner | web | everything in every farm of the organization |

Roles are ranked: each one can do what the role above it in this table can do. On top of the role, a **scope** (`crop`, `livestock`, `inventory`, `equipment`, `post_production`, `commerce`, `water`, `sensors`, `map`, `field_ops`) can limit a person to one kind of work, and a **module switch** can turn a whole area off for a company. `all` means unrestricted; a new scope does not silently widen an existing explicit list. Every farm route checks its scope ([§2.1](#s-2-1)).

### 1.3 A normal day

| Time | What happens | Who |
|---|---|---|
| 00:30 | yesterday's rain, temperature and ET0 are imported from the weather service for zones without a measurement | system |
| 01:00 | yesterday's water balance, pen checks and sensor checks are calculated; alerts open or close | system |
| 06:00 | crews open the phone, see their work orders and record readings, also without signal | field operator |
| 07:00 | the supervisor opens **Today** on the web: missing readings, plans waiting for approval, overdue work, open alerts | supervisor |
| Daytime | sensors send data, positions update, photos and forms sync when signal returns | system, crews |
| When a late record arrives | affected days are recalculated by themselves and later days follow | system |
| Weekly | the manager compares farms, checks stock, equipment service and reports | manager |

### 1.4 Rules that never bend

1. **Advisory only.** There is no command for a pump, valve or any machine anywhere in the code.
2. **Never guess.** A missing input stays missing. Missing required data stops the calculation as `incomplete`; it is never replaced with `0`.
3. **History is append-only.** Sensor readings, calculation runs, results and alert steps cannot be changed or deleted. A correction is a new record.
4. **Rules are versioned.** Crop, soil and calculation settings are immutable versions with a start date, so an old day can be recalculated with the rules of that day.
5. **Three kinds of irrigation stay separate:** planned (schedule), actual (logged or metered) and effective (what reached the roots).
6. **Every farm is isolated.** Each request is checked for the farm in Java. Database row security is a second wall for direct access, but it does not back up the Java check in the default setup ([§3.3 S4](#s-3-3)).
7. **Two languages.** Every text on screen exists in English and Bahasa Indonesia, in the language files and not in the code.

### 1.5 How it fits together

```mermaid
flowchart LR
  subgraph Field
    P[Phone app<br/>works offline]
    S[Sensors and trackers<br/>or the simulator]
    G[MQTT gateway]
  end
  W[Web app]
  B[MQTT bridge]
  subgraph Server
    A[REST API<br/>role, farm and module checks]
    I[Ingest<br/>device key]
    J[Background jobs]
    E[Calculation engine<br/>pure, versioned]
    O[Events outbox]
  end
  DB[(PostgreSQL + PostGIS)]
  X1[Open-Meteo weather]
  X2[NASA FIRMS hot spots]
  P --> A
  W --> A
  S --> I
  G --> B --> I
  A --> DB
  I --> DB
  J --> DB
  J --> E
  A --> E
  DB --> O --> J
  X1 --> J
  X2 --> J
```

**How one reading becomes advice**

```mermaid
flowchart LR
  R[Reading, sensor data<br/>or weather import] --> Q[Saved with source<br/>and quality]
  Q --> C{Day already<br/>calculated?}
  C -- yes --> L[Queue a<br/>late-data job]
  C -- no --> N[Nightly run]
  L --> M[Calculation module]
  N --> M
  M --> T[Result + step-by-step trace]
  T --> K[Alerts open, escalate<br/>or close]
  T --> D[Next day is<br/>recalculated if changed]
  K --> U[Web and phone]
  T --> U
```

**Worked example (version 1, made-up numbers).** A zone can hold 120 mm (field capacity) and plants wilt at 60 mm. With half of that range easy to use, the warning line is $120 - 0.5 \times (120 - 60) = 90\text{ mm}$. The day opens at 92 mm, no rain, no irrigation, and the crop uses $ET_0\ 5.0 \times K_c\ 1.1 = 5.5\text{ mm}$. The day closes at 86.5 mm, which is below 90, so the zone shows `STRESS` and the advice is to refill $120 - 86.5 = 33.5\text{ mm}$. On one hectare that is 335 m³. If the ET0 reading were missing, the run would say `incomplete` and give no advice.

### 1.6 Technology

| Layer | Used |
|---|---|
| **Server** | Java 21, Spring Boot 3.3.5, MyBatis-Plus 3.5.7, Spring Security with Supabase login tokens, Flyway (off unless `BUMI_FLYWAY_ENABLED`), Eclipse Paho for the MQTT bridge |
| **Database** | PostgreSQL 16 with PostGIS 3.4, hosted on Supabase or in Docker |
| **Geodata** | JTS and PostGIS; own readers for KML, GeoPackage and Shapefile; no GDAL or GeoServer |
| **Web** | React 18, TypeScript 5.6, Vite 5, Tailwind 4, MapLibre GL 4.7, Recharts, lucide icons, Vitest |
| **Phone** | Flutter 3.47 or newer (Dart 3.14), Riverpod, go_router, dio, sqflite, MapLibre |

### 1.7 Folders

| Folder | Content |
|---|---|
| `backend/` | API, calculation engine, background jobs, device simulator, MQTT bridge |
| `frontend/` | web app |
| `mobile/` | phone app (`android/`, `ios/`, `lib/`, `test/`) |
| `supabase/` | `migrations/` (schema, in number order) and `seed/` (demo data, **never for production**) |
| `docs/` | `superpowers/specs` (designs), `superpowers/plans` (build plans), `api/openapi.json` |
| `scripts/` | throwaway local database |
| `assets/` | logo and farm photos |

How to start everything is in [README.md](README.md).

### 1.8 Settings

| Variable | Default | What it does |
|---|---|---|
| `SUPABASE_DB_URL`, `_USER`, `_PASSWORD` | local Postgres | database connection |
| `SUPABASE_JWKS_URI` or `SUPABASE_JWT_SECRET` | none | login token check; the server refuses to start without one |
| `SUPABASE_URL`, `SUPABASE_ANON_KEY` | empty | backend auth proxy (`/api/v1/auth/*`) so the phone app never connects to Supabase |
| `BUMI_ALLOWED_ORIGINS` | `http://localhost:5173` | web addresses allowed to call the API |
| `BUMI_DB_RLS_ROLE` | empty | runs requests under a restricted database role as a second wall |
| `BUMI_JOBS_ENABLED` | `true` | calculation and alert jobs |
| `BUMI_FLYWAY_ENABLED` | `false` | let the server apply migrations |
| `BUMI_API_DOCS` | `false` | API description page, open without login when on |
| `BUMI_WEATHER_ENABLED`, `BUMI_OPEN_METEO_URL`, `BUMI_OPEN_METEO_API_KEY` | on, free service | weather. The free plan is for non-commercial use |
| `BUMI_FIRE_ENABLED`, `BUMI_FIRMS_MAP_KEY` | on, no key | fire watch; hot spots stay off without a key |
| `BUMI_ATTACHMENTS_STORAGE`, `BUMI_ATTACHMENTS_DIR`, `BUMI_S3_*` | `local` | where photos are kept |
| `BUMI_FCM_PROJECT`, `BUMI_FCM_CREDENTIALS` | empty | push messages through Firebase; off if either is blank |
| `BUMI_FIRMS_URL` | NASA FIRMS address | hot spot service address |

#### 1.8.1 What you must supply yourself

Nothing below ships with the repo. Get each value from your own accounts.

**Required**

| Where | Name | Value / where to get it |
|---|---|---|
| Server | `SUPABASE_DB_URL`, `SUPABASE_DB_USER`, `SUPABASE_DB_PASSWORD` | Supabase project, Settings, Database: JDBC address, user, password |
| Server | `SUPABASE_JWKS_URI` **or** `SUPABASE_JWT_SECRET` | JWKS: `https://<ref>.supabase.co/auth/v1/.well-known/jwks.json`; or the JWT secret from Settings, API. The server will not start without one |
| Server | `SUPABASE_URL`, `SUPABASE_ANON_KEY` | `https://<ref>.supabase.co` and anon key; used by `/api/v1/auth/*` so the phone app never talks to Supabase directly |
| Server (production) | `BUMI_ALLOWED_ORIGINS` | the web app's address; default is `http://localhost:5173` |
| Web (`frontend/.env`, copy `.env.example`) | `VITE_SUPABASE_URL` | `https://<ref>.supabase.co` |
| Web | `VITE_SUPABASE_ANON_KEY` | the anon (public) key, Settings, API |
| Web | `VITE_API_BASE_URL` | server address, e.g. `https://api.example.com/api/v1`; default is localhost |
| Mobile (`--dart-define`) | `API_BASE_URL` | server address; default `http://10.0.2.2:8080/api/v1` only works in the Android emulator (no Supabase keys on mobile) |

**Supabase steps**
- Apply `supabase/migrations` in number order, or set `BUMI_FLYWAY_ENABLED=true`.
- Create sign-in accounts by hand in Supabase Auth (invites are not built yet).
- Never load `supabase/seed/*` in production.

**Optional (the feature stays off or limited without them)**

| Feature | Name | Value / where to get it |
|---|---|---|
| Push messages | `BUMI_FCM_PROJECT`, `BUMI_FCM_CREDENTIALS` | Firebase project id; path to the service account JSON (server only) |
| Push on phone | `google-services.json` (Android, `mobile/android/app/src/main/`), `GoogleService-Info.plist` (iOS) | your own Firebase app files. The repo only has copies under `debug` and `profile`; replace them |
| Fire hot spots | `BUMI_FIRMS_MAP_KEY` | free map key from NASA FIRMS |
| Weather, commercial plan | `BUMI_OPEN_METEO_API_KEY`, `BUMI_OPEN_METEO_URL` | both needed; free plan is non-commercial only |
| Photos in S3 | `BUMI_ATTACHMENTS_STORAGE=s3`, `BUMI_S3_ENDPOINT`, `BUMI_S3_REGION`, `BUMI_S3_BUCKET`, `BUMI_S3_ACCESS_KEY`, `BUMI_S3_SECRET_KEY` | your bucket; default is local disk in `BUMI_ATTACHMENTS_DIR` |
| Second wall in the database | `BUMI_DB_RLS_ROLE` | a restricted database role |
| Offline shifts (mobile) | `OFFLINE_SHIFT_GRACE_HOURS` | hours; default 12 |

**Keep secret:** the DB password, JWT secret, service account JSON and S3 keys stay on the server. Only the web app holds `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY`; the phone app only holds `API_BASE_URL` and signs in through the server (`/api/v1/auth/*`).

### 1.9 Words used in this file

| Word | Meaning |
|---|---|
| **Zone** | the smallest irrigated area; belongs to a block, which belongs to a farm |
| **ET0 / ETc** | water the weather could evaporate / water this crop used |
| **Field capacity, wilting point** | most water the soil holds / level where plants wilt |
| **THI** | temperature-humidity index, a heat stress figure for animals |
| **ADG / FCR** | average daily gain / feed used per kg gained |
| **ABW (BJR)** | average weight of one oil palm bunch |
| **FFB (TBS)** | fresh fruit bunches of oil palm |
| **PHI** | pre-harvest interval: days to wait after spraying |
| **Withdrawal** | days to wait after treating an animal |
| **FEFO** | first expired, first out |
| **RLS** | row-level security, access rules inside the database |
| **Trace** | the step-by-step record of a calculation |
| **PMK / LSD** | foot and mouth disease / lumpy skin disease |

<a id="s-1-10"></a>

### 1.10 Formula Reference

All core scientific and operational formulas in one visible place (outside the folded technical details in Part 2). Every equation reflects the current code on `main`.

#### Water balance v1 (`water_balance@1`, [§2.4](#s-2-4))

$$
R_{\text{runoff}} = R \times f_{\text{runoff}}, \qquad R_{\text{eff}} = R - R_{\text{runoff}}, \qquad ET_c = ET_0 \times K_c
$$

$$
W_{\text{avail}} = S_{\text{open}} + R_{\text{eff}} + I_{\text{eff}} - ET_c
$$

$$
E = \max(0,\ W_{\text{avail}} - FC), \qquad D = \min(E,\ D_{\max}), \qquad W_{\text{surplus}} = E - D
$$

$$
S_{\text{close}} = \max(0,\ W_{\text{avail}} - D - W_{\text{surplus}}) \in [0, FC], \qquad T = FC - RAF \times (FC - WP)
$$

$$
\text{SENSOR\_DRIFT when } |\theta_{\text{measured}} - S_{\text{close}}| > \text{sensor\_drift\_mm}
$$

#### Water balance v2 (`water_balance@2`, [§2.40](#s-2-40))

Hargreaves fallback (when $ET_0$ is missing) and heat/exposure multiplier (heat term skipped when $ET_0$ uses Hargreaves):

$$
ET_0 = \max\!\left(0,\ 0.0023\,R_a \left(\frac{T_{\max}+T_{\min}}{2} + 17.8\right)\sqrt{T_{\max}-T_{\min}}\right)
$$

$$
HM = \max\!\left(0,\ 1 + \alpha_{\text{heat}}\max(0,\ T_{\max}-T_{\text{thresh}}) + \alpha_{\text{exp}}(\text{ExposureIndex}-1)\right)
$$

FAO-56 dual crop coefficient ($K_e = \max(0,\ K_c - K_{cb})$ fallback when dual parameters are absent; $RAW = p \cdot TAW$):

$$
K_r = \begin{cases} 1 & D_{e,\text{open}} \le REW \\ \dfrac{TEW - D_{e,\text{open}}}{TEW - REW} & \text{otherwise} \end{cases}, \qquad K_e = \max\!\left(0,\ \min\!\big(K_r(K_{c,\max}-K_{cb}),\ f_{ew}K_{c,\max}\big)\right)
$$

$$
K_s = \begin{cases} 1 & D_r \le RAW \\ \operatorname{clamp}_{[0,1]}\!\left(\dfrac{TAW - D_r}{(1-p)\,TAW}\right) & \text{otherwise} \end{cases}
$$

$$
T_{\text{act}} = ET_0\,K_s\,K_{cb}\,HM, \qquad ET_c = ET_0 \cdot \min(K_s\,K_{cb}\,HM + K_e,\ K_{c,\max})
$$

Surface depletion close (FAO-56 eq. 77; reset to $0$ when wetting $\ge TEW$) and recommended run time per line:

$$
D_e = \min\!\left(TEW,\ \max\!\left(0,\ D_{e,\text{open}} - R_{\text{eff}} - \frac{I_{\text{applied}}}{f_w}\right) + \frac{E}{f_{ew}}\right), \qquad \text{minutes} = \frac{I_{\text{rec}} \cdot \text{Area}}{Q_{\text{line}} \cdot \eta}
$$

#### Salinity & hydraulics (`flora.salinity@1`, `hydraulics.line@1`, `hydraulics.capacity@1`, [§2.41](#s-2-41))

Leaching requirement (impossible when $5\,EC_{e,\text{thresh}} - EC_w \le 0$ or $LR \ge 1$) and soil salinity excess:

$$
LR = \frac{EC_w}{5\,EC_{e,\text{thresh}} - EC_w}, \qquad \text{excess} = EC_e - EC_{e,\text{thresh}}
$$

Line flow/pressure checks and farm pump/power capacity checks:

$$
V_{\text{exp}} = Q_{\text{line}} \cdot t_{\text{run}}, \qquad V_{\text{act}} = \overline{Q}_{\text{metered}} \cdot t_{\text{metered}}, \qquad Q_{\text{ratio}} = \frac{V_{\text{act}}}{V_{\text{exp}}}, \qquad P_{\text{ratio}} = \frac{P_{\text{actual}}}{P_{\text{nominal}}}
$$

$$
\text{flow\_ratio} = \frac{\sum Q_{\text{lines}}}{\sum Q_{\max}}, \qquad \text{power\_ratio} = \frac{\sum P_{\text{pumps}}}{P_{\max}}
$$

#### Soil & block nutrient balance (`flora.npk@1` & ledger, [§2.74](#s-2-74), [§2.77](#s-2-77))

Oxide-to-element conversion and `flora.npk@1` nitrogen leaching, uptake and closing:

$$
P = 0.4364 \times \text{P}_2\text{O}_5, \qquad K = 0.8301 \times \text{K}_2\text{O}
$$

$$
N_{\text{leached}} = N_{\text{mineral,avail}} \cdot \min\!\left(1,\ \max\!\left(0,\ \frac{k_{\text{leach}} \cdot D}{W_{\text{close}} + D}\right)\right)
$$

$$
\text{uptake} = \min(\text{available},\ \text{demand}), \qquad \text{shortfall} = \max(0,\ \text{demand} - \text{available}), \qquad \text{close} = \text{available} - \text{uptake}
$$

Block fertilizer ledger balance ([§2.74](#s-2-74)):

$$
\text{closing} = \text{baseline} + \text{homemade}_{\text{after loss}} + \text{purchased} - \text{crop removal}
$$

#### Sensor trust, terrain & farm benchmark ([§2.25](#s-2-25), [§2.15](#s-2-15), [§2.23](#s-2-23))

Battery runway (slope $< 0$, $n \ge 24$), Magnus dew point ($b = 17.62$, $c = 243.12\,^\circ\text{C}$; condensation risk when $T_{\min} - T_d \le 1.0\,^\circ\text{C}$):

$$
\text{Runway days} = \frac{V_{\text{latest}} - V_{\min}}{\text{discharge rate}}, \qquad T_d = \frac{c\gamma}{b - \gamma}, \qquad \gamma = \ln\!\left(\frac{RH}{100}\right) + \frac{bT}{c + T}
$$

Soil sensor residual and persistent bias (suspect when $|\overline{r}| > 15\text{ mm}$ and $|\overline{r}| > 3\dfrac{s}{\sqrt{n}}$), Topographic Wetness Index, and benchmark KPIs:

$$
r_d = \overline{\theta}_d - S_{\text{close},d}, \qquad TWI = \ln\!\left(\frac{a}{\tan(\max(\beta,\ 0.005))}\right)
$$

$$
\text{mappedAreaHa} = \frac{\sum \text{zone area}}{10000}, \qquad \text{alertsPer100Ha} = \frac{\text{active alerts}}{\text{mappedAreaHa}} \times 100
$$

#### Livestock, ration & biogas (`fauna.*@1`, [§2.30](#s-2-30), [§2.68](#s-2-68), [§2.71](#s-2-71), [§2.73](#s-2-73))

Heat stress ($THI$), pen stocking utilization (head or biomass kg), expected feed, stock runway, and feed conversion ratio ($FCR$):

$$
THI = (1.8T + 32) - (0.55 - 0.0055\,RH)(1.8T - 26), \qquad U_{\text{pen}} = \sum_g \frac{\text{load}_g}{A_{\text{pen}} \cdot \rho_{\max,g}}
$$

$$
F_{\text{expected}} = \text{heads} \cdot \left(\sum_i r_i\right) \cdot f_{\text{temp}}, \qquad \text{runwayDays} = \frac{\max(0,\ \text{available\_kg})}{\text{farm\_daily\_need\_kg}}
$$

$$
FCR = \frac{\text{feed (kg)}}{(W_{\text{last}} - W_{\text{first}}) \times \overline{\text{heads}}}
$$

Biogas yield and manure batch draw share:

$$
\text{gasPerFedKg} = \frac{\text{gas m}^3}{\text{kg fed}}, \qquad \text{line \%} = \frac{\text{drawQuantity} \times \text{lot \%}}{\text{quantity}}
$$

#### Harvest, FFB delivery, inventory & homemade fertilizer ([§2.75](#s-2-75), [§2.76](#s-2-76), [§2.29](#s-2-29), [§2.21](#s-2-21))

Trip weight gap (`harvest.trip@1`) and FFB expected pay (`DeliveryMath`, rounded `HALF_UP` to 2 decimals):

$$
W_{\text{exp}} = \sum (\text{bunches} \times \text{avg\_kg}), \qquad \text{gap\_pct} = \frac{W_{\text{net}} - W_{\text{exp}}}{W_{\text{exp}}} \times 100
$$

$$
\text{payable\_kg} = \text{net\_kg} - \text{deduction\_kg}, \qquad \text{amount} = \text{payable\_kg} \times \text{price\_per\_kg}
$$

Inventory ledger and homemade fertilizer batch cost/packaging:

$$
\text{on hand} = \sum \text{ledger}, \qquad \text{unit cost} = \frac{\text{inputs} + \text{labor} + \text{freight}}{\text{output}}, \qquad \text{bulk draw} = \frac{\text{packs} \times \text{net}}{1 - \text{loss}}
$$

---

<a id="s-2"></a>

## 2. Features

Section numbers are **permanent names**: plans, branches and code comments point to them. So they stay with their feature and do not follow the order of this page. The next free number is **2.80**.

| Mark | Meaning |
|---|---|
| ✅ | built and part of `main` |
| 🟡 | built, but a part is missing or its values are placeholders |
| 🧪 | built, but important parts were never tried for real |
| 🗄️ | replaced by something newer, kept for history |

### Feature index

| Area | Features |
|---|---|
| [**🔐 Access, Tenancy & Platform**](#area-a) | 🟡 [2.1](#s-2-1) Companies, Farms, Sign-In and Roles · ✅ [2.18](#s-2-18) Platform Groundwork and First Phone App · ✅ [2.19](#s-2-19) Security Hardening, Migrations and Web Translation · ✅ [2.22](#s-2-22) Backend Hardening after Review · ✅ [2.50](#s-2-50) Database Rules, Batch Ingest and Test Isolation · 🧪 [2.70](#s-2-70) API Description (OpenAPI) and README · 🧪 [2.78](#s-2-78) Setup Wizard & Getting-Started Checklist |
| [**🧾 Master Data & Daily Input**](#area-b) | 🟡 [2.2](#s-2-2) Master Data, Versioned Profiles and Irrigation Network · ✅ [2.3](#s-2-3) Daily Input and Late-Data Detection · ✅ [2.34](#s-2-34) Web Setup, Device and Fertilizer Forms · ✅ [2.65](#s-2-65) Soil Tests, Line Details, Power and Start Times |
| [**💧 Water, Irrigation & the Calculation Engine**](#area-c) | ✅ [2.4](#s-2-4) Calculation Engine and Water Balance v1 · ✅ [2.5](#s-2-5) Settings by Date, Job Queue and Recalculation · 🟡 [2.40](#s-2-40) Water Balance v2 · 🟡 [2.41](#s-2-41) Salinity, Pipe and Pump Capacity Checks · ✅ [2.57](#s-2-57) Cancel an Irrigation Plan · ✅ [2.62](#s-2-62) Irrigation Schedule and Optional Weather Inputs · ✅ [2.66](#s-2-66) Network Alerts, Events, Company Settings and Trace Drawer · ✅ [2.97](#s-2-97) January Safety (v1 Pin, Unconfirmed Labels & Hardening) |
| [**🚨 Alerts**](#area-d) | ✅ [2.6](#s-2-6) Alert Lifecycle · ✅ [2.37](#s-2-37) Alert History Popup · ✅ [2.55](#s-2-55) Alert Wording in Two Languages |
| [**📡 Sensors, Devices & Trackers**](#area-e) | ✅ [2.7](#s-2-7) Devices, Ingest and Sensor Summaries · ✅ [2.24](#s-2-24) Late Sensor Data · ✅ [2.8](#s-2-8) Device Simulator and CSV Replay · ✅ [2.25](#s-2-25) Sensor Trust: Health, Dew Point and Bias · ✅ [2.31](#s-2-31) Device Health Screen · ✅ [2.45](#s-2-45) Sensor Screens · 🧪 [2.58](#s-2-58) MQTT Bridge · 🧪 [2.60](#s-2-60) Animal Collars and Tractor Tracker |
| [**🗺️ Map & Geospatial**](#area-f) | ✅ [2.11](#s-2-11) Spatial Foundation · ✅ [2.12](#s-2-12) Import and Export Formats · ✅ [2.13](#s-2-13) Interactive Farm Map · ✅ [2.14](#s-2-14) Irrigation Network on the Map · ✅ [2.15](#s-2-15) Terrain · ✅ [2.16](#s-2-16) Satellite Indices · ✅ [2.17](#s-2-17) Farm Digital Twin · ✅ [2.23](#s-2-23) Farm Comparison (Benchmark) |
| [**🌦️ Weather & Fire**](#area-g) | ✅ [2.52](#s-2-52) Weather Forecast and Import · 🧪 [2.59](#s-2-59) Fire Watch |
| [**🌾 Crops, Harvest & Compliance**](#area-h) | ✅ [2.26](#s-2-26) Crop and Herd Records in the Field · ✅ [2.63](#s-2-63) Oil Palm Harvest (Panen) · ✅ [2.67](#s-2-67) Waiting Periods after Spraying and Treatment · ✅ [2.75](#s-2-75) Harvest Reconciliation · ✅ [2.76](#s-2-76) Fresh Fruit Bunch Delivery · 🟡 [2.77](#s-2-77) Circular Soil Nutrient Balance (`flora.npk@1`) · 🧪 [2.79](#s-2-79) Production Lots · 🧪 [2.83](#s-2-83) Scouting and Health Records · 🧪 [2.84](#s-2-84) Plantation and Nursery · 🧪 [2.85](#s-2-85) Garden and Hydroponics |
| [**🐄 Livestock**](#area-i) | ✅ [2.30](#s-2-30) Animals, Breeding, Weights, Feed and Grazing · ✅ [2.61](#s-2-61) Qurban Planner · 🟡 [2.68](#s-2-68) Pen Heat Stress and Crowding · 🟡 [2.71](#s-2-71) Herd Ration and Feed Efficiency · 🧪 [2.72](#s-2-72) Vaccination: Schedules, Due List and Shots · ✅ [2.73](#s-2-73) Manure, Digesters and Gas · 🧪 [2.99](#s-2-99) Movement Trips and Papers |
| [**🛠️ Work & Equipment**](#area-j) | ✅ [2.20](#s-2-20) Work Orders, Reports and Photos · ✅ [2.27](#s-2-27) Equipment and Facilities · ✅ [2.51](#s-2-51) Work Screens: Server Side · 🟡 [2.64](#s-2-64) Equipment Service Reminders · 🧪 [2.80](#s-2-80) Crews and Attendance |
| [**📦 Inventory & Fertilizer**](#area-k) | ✅ [2.29](#s-2-29) Inventory Ledger · ✅ [2.33](#s-2-33) Web Inventory Page · ✅ [2.35](#s-2-35) Stock on the Phone · ✅ [2.43](#s-2-43) Safe Stock Retries and Consumer Checks · 🟡 [2.21](#s-2-21) Homemade Fertilizer · 🟡 [2.38](#s-2-38) Fertilizer Sale and Expiry Alerts · 🟡 [2.74](#s-2-74) Block Nutrient Balance · 🧪 [2.81](#s-2-81) Stock and Machine Cost · 🧪 [2.82](#s-2-82) Circular Internal Transfers · 🧪 [2.86](#s-2-86) Budgets and Margin |
| [**🖥️ Web App**](#area-l) | ✅ [2.46](#s-2-46) Web App Guide, Page by Page · ✅ [2.69](#s-2-69) Operations Menus · ✅ [2.42](#s-2-42) Web Design System · ✅ [2.32](#s-2-32) QR Label Printing · 🗄️ [2.9](#s-2-9) First Web App (replaced) |
| [**📱 Phone App**](#area-m) | ✅ [2.47](#s-2-47) Phone App Guide, Screen by Screen · 🧪 [2.53](#s-2-53) Offline Sign-In with a Shift PIN · 🧪 [2.28](#s-2-28) Offline Map, QR Scan and Conflict Compare · ✅ [2.44](#s-2-44) Current Phone Design and Navigation · 🗄️ [2.39](#s-2-39) First Phone Redesign (partly replaced) |
| [**🎨 Look, Language & Brand**](#area-n) | ✅ [2.49](#s-2-49) Dark Mode · ✅ [2.54](#s-2-54) Number and Date Formats · ✅ [2.56](#s-2-56) Farm Photos · ✅ [2.36](#s-2-36) Logo |
| [**📚 Reference & Testing**](#area-o) | ✅ [2.48](#s-2-48) Jobs, Calculations, API and Tables · ✅ [2.10](#s-2-10) Testing, Demo Data and Local Tools |

---

<a id="area-a"></a>

### 🔐 Access, Tenancy & Platform

Who may see and do what, and the ground rules that every other feature stands on.

<a id="s-2-1"></a>

#### 🟡 2.1 Companies, Farms, Sign-In and Roles

Companies own farms, farms hold blocks, and blocks hold zones. People sign in through Supabase and get one of four roles. Company owners and managers see every farm; supervisors and operators only the farms they were added to. The server checks farm, role and scope on each request. A scope limits a person to one kind of work: a member holding only `water` can open water and weather screens but gets a refusal on the map, sensors, field operations and every other domain. Managers and owners are never limited by scope.

<details>
<summary>Technical detail</summary>

*First recorded as: Tenancy, Authentication & RBAC*

- **Tables:** `organizations`, `organization_memberships`, `farms`, `farm_memberships`, `blocks`, `zones` (`001_v1_schema.sql`).
- **Role Hierarchy:** `owner` (4) > `manager` (3) > `supervisor` (2) > `field_operator` (1), mapped via `role_rank()` in SQL and `Role` enum in Java.
  - Org-level `owner` and `manager` automatically see and act on every farm in their organization.
  - `supervisor` and `field_operator` require an explicit `farm_memberships` row for each farm.
- **Auth Pipeline (`SecurityConfig.java`, `SecurityProperties.java`):**
  - Stateless JWT resource server verifying signature, expiry, and audience `aud=authenticated`.
  - Refuses to start if neither `SUPABASE_JWKS_URI` nor `SUPABASE_JWT_SECRET` is configured.
  - Only `/actuator/health` and `POST /api/v1/ingest` (device-key auth) bypass user JWT auth. The health path is allowed by the security rules, but the Actuator library is not installed, so it does not answer yet.
- **Authorization (`FarmAccessGuard.java`):**
  - Controllers check caller role on `{farmId}` first, then verify from the DB that every referenced `zoneId`, `snapshotId`, `alertId`, `deviceId`, `irrigationLineId`, or `planId` actually belongs to that farm.
  - **Scope enforcement (Gate 0, S3):** `requireScope(user, farm, minRole, scope)` checks the role and then the scope; `requireAnyScope(...)` accepts any of several scopes (used where the route does not yet know the domain, such as fertilizer reservation release before the reservation type is loaded). Org owners and managers bypass scopes. A membership holding `all` is unrestricted. `scopes` cannot be empty in the database (`cardinality(scopes) > 0`); a null or empty array read by Java also counts as `all`.
  - **Route to scope map:** GIS → `map`; devices, sensors, positions, tanks and cold rooms → `sensors`; irrigation, water balance, hydraulics, pumps and weather → `water`; field operations, fire watch and the member picker → `field_ops`; crop, palm harvest, livestock, vaccination, manure, fertilizer and inventory routes keep their existing domain scope, and now also on reads. The farm list and bootstrap stay unscoped because they only list which farms a person may open.
  - **Decision:** four new tokens `water`, `sensors`, `map`, `field_ops`. Existing explicit scope lists were **not** widened; a member who held only `crop` still holds only `crop`, so an owner must grant the new scopes by hand.
  - **Migration `048_scope_tokens.sql`:** widens the `ck_fm_scopes` check constraint to allow the four new tokens. Without it the database refuses to store them. It touches no rows.
  - **Team access screen (scopes editor):** Setup page, below the field setup, shows a **Team access** table to the organization **owner** only (`TeamScopes.tsx`). One row per supervisor and field operator on the selected farm, with a checkbox for each of the twelve tokens (`all`, `crop`, `livestock`, `inventory`, `equipment`, `post_production`, `commerce`, `water`, `sensors`, `map`, `field_ops`, `aquaculture`). Ticking `all` clears the rest, ticking any other token drops `all`, and the list can never be emptied (the database refuses an empty list). **Save** is enabled only after a change. Owners and managers are not listed because they always hold everything. Labels are in English and Bahasa Indonesia (`team.*` keys).
  - **API:** `GET /farms/{farmId}/members` now also returns `scopes` per member (`["all"]` for org owners and managers and for a membership with no explicit list). New `PUT /farms/{farmId}/members/{userId}/scopes` with body `{"scopes": [...]}` replaces the full list. Only an **organization owner** may call it (same rule as the `farmm_write` database policy); a manager gets 403. An empty list or an unknown token gets 400; a user without a farm membership row gets 404. The tokens are checked against `MemberService.SCOPE_TOKENS`, which must match the `ck_fm_scopes` constraint. `FarmAccessGuard.isOrganizationOwner` is the new check. The change takes effect on the member's next request.
  - **Tests:** `MemberApiTest` (needs `BUMI_IT_DB_URL`) covers scopes in the list, owner grant that takes effect on the `field_ops` route, manager refusal, and 400/404 cases; `TeamScopes.test.ts` covers the tick rules and who is editable.
  - **Tests:** one refusal-then-grant test per controller (water, field ops, members, GIS, devices and sensors, places, positions, weather, inventory, livestock, vaccination, manure, biogas, fertilizer, nutrient, palm harvest, fire) plus `FarmAccessGuardTest` for `requireAnyScope`. `backend/src/test/resources/application.properties` sets `mybatis-plus.configuration.local-cache-scope=statement` so a test that changes a membership by SQL inside its transaction is not served the old row from the MyBatis session cache.
- **RLS Policies:** `SECURITY DEFINER` helpers `auth_farm_role_rank()`, `auth_has_farm_role()`, and `auth_has_org_role()` avoid recursive RLS evaluation. Calculated tables and IoT tables (`devices`, `device_attachments`, `telemetry_readings`, `telemetry_features`) are read-only to authenticated users via RLS; the backend is the sole writer. `aggregation_state` and `aggregation_requests` have RLS enabled with zero user policies (backend-only).

</details>

<a id="s-2-18"></a>

#### ✅ 2.18 Platform Groundwork and First Phone App

The groundwork that let the product grow beyond water: more plant types including hydroponics, module switches per company, permission scopes, lots that can be traced, repeat-safe requests, and the first version of the phone app with its offline storage.

<details>
<summary>Technical detail</summary>

*First recorded as: H1 Foundation Hooks & Mobile Phase 1 Scaffold (`009_h1_foundation_hooks.sql`, `mobile/`)*

> **Update:** the four-tab phone navigation was replaced ([§2.44](#s-2-44), [§2.47](#s-2-47)). Offline PIN unlock is described in [§2.53](#s-2-53).

- **Scheduler Thread Pool (`application.yml`):** Increased `spring.task.scheduling.pool.size` from `3` to `6` to accommodate all 5 `@Scheduled` workers (`JobWorker`, `NightlyScheduler`, `AggregationService`, `TerrainWorker`, `SatelliteWorker`) plus headroom.
- **Database Migration & Dev Seed (`009_h1_foundation_hooks.sql`, `007_h1_foundation_seed.sql`):**
  - **Universal Plant Systems & Soilless/Hydroponics:** Extended `crop_profiles.category` CHECK constraint to cover `perennial_tree`, `annual_row`, `forage_grass`, `vegetable`, `fruit_orchard`, `berry_vine`, `herb_spice`, `hydroponic_leafy`, `hydroponic_fruiting`, `ornamental_nursery`, `other`. Added `growing_medium_profiles` & immutable `growing_medium_profile_versions` (`forbid_mutation()` trigger). Made `zones.soil_profile_version_id` nullable with `ck_zones_soil_or_soilless` CHECK allowing null only for `hydroponic`, `aeroponic`, `substrate`, `greenhouse_soilless`, `nursery_tray`, plus `growing_medium_profile_version_id` FK. Seeded `TOMATO_GARDEN`, `MANGO_ORCHARD`, `LETTUCE_NFT`, `NFT_SOLUTION`, and `COCO_COIR`.
  - **Extended GIS Spatial Taxonomy:** Extended `spatial_hierarchy_nodes.node_type` CHECK (`pasture`, `paddock`, `barn`, `pen`, `greenhouse`, `polyhouse`, `hydroponic_bay`, `nursery`, `processing_facility`) and `spatial_assets.asset_category` CHECK (`livestock_barn`, `milking_parlor`, `feedlot_pen`, `quarantine_pen`, `cold_room`, `silo`, `weighbridge`, `processing_plant`, `greenhouse_structure`, `nutrient_tank`).
  - **Tenant Module Feature Flags (`org_module_configs`):** Tracks 10 module keys per org (`crop_plantation`, `horticulture_hydroponics`, `livestock`, `water_iot`, `field_ops`, `inventory`, `health_biosecurity`, `ag_business` default `true`; `post_production` & `commerce_b2b` default `false`) via `trg_orgs_default_modules` + backfill.
  - **Org-Scoped Master Profiles:** Added nullable `organization_id` (`NULL` = global template) to `crop_profiles`, `soil_profiles`, `species_profiles`, `product_profiles`, and `calc_config_versions` with partial unique indexes (`ux_*_code_global`, `ux_*_code_org`) and updated SELECT RLS policies.
  - **RBAC Domain Scopes:** Added `farm_memberships.scopes text[]` (`all`, `crop`, `livestock`, `inventory`, `equipment`, `post_production`, `commerce`, default `['all']`; `water`, `sensors`, `map`, `field_ops` added by `048`) and SQL helper `auth_has_farm_scope(p_farm_id, p_scope)`.
  - **Shared Kernel Hooks:** Added `uom_definitions` (seeded standard units), `trace_lots`, append-only `trace_lot_edges`, append-only `internal_transfers` (crop↔livestock residue/manure/by-product/shared-resource ledger), `domain_events_outbox` (backend-only), and `api_idempotency_keys` (backend-only). **RLS enabled on all 9 new tables** with explicit policies (`domain_events_outbox` and `api_idempotency_keys` intentionally deny-all for PostgREST).
- **Backend Java Services & Mobile-Ready REST APIs:**
  - `StringArrayTypeHandler` (scoped outside global `config/` scan) bound to `FarmMembership.scopes`.
  - `FarmAccessGuard.effectiveScopes(userId, farmId)` and `requireScope(userId, farmId, minRole, scope)` (org `owner`/`manager` always hold `{"all"}`).
  - `ModuleConfigService` (`enabledModules`, `isEnabled`, `requireEnabled`) & `IdempotencyService` (optional SHA-256 request-hash dedup; replay on match, `409 Conflict` on payload mismatch).
  - `GET /api/v1/me/bootstrap` (`BootstrapDto` with userId, `defaultLocale` = `id` for `field_operator`, `serverTime`, farms with `role`, `scopes`, `enabledModules`).
  - `GET /api/v1/farms/{farmId}/alerts/{id}/transitions` (`AlertTransitionDto` audit timeline).
  - Optional `?updatedSince=` delta filter on `GET /farms/{farmId}/alerts` and `GET /farms/{farmId}/devices`.
  - Optional `Idempotency-Key` header wired on `POST /readings`, `/irrigation-events`, `/irrigation-plans`, and `/storage-baselines`.
  - Mandatory non-blank `reason` enforced on `POST /farms/{farmId}/alerts/{id}/resolve` when `X-Client-Platform: mobile` (`400 Bad Request`).
  - Weak SHA-256 `ETag`, `Cache-Control: private, max-age=60`, and `If-None-Match` → `304 Not Modified` on `GisController.tile` (`.mvt`).
  - **Tests:** `H1FoundationSchemaTest.java`, `H1MobileApiTest.java`, and domain-scope tests in `FarmAccessGuardTest.java`.
- **Flutter Mobile App — Phase 1 Foundation (`mobile/`):**
  - Flutter scaffold (`android`, `ios`) with `flutter_riverpod`, `go_router`, `dio`, `sqflite` (SQLite), `flutter_secure_storage`, `supabase_flutter`, `connectivity_plus`, `crypto`, `uuid`. The Material and Cupertino widgets now come from Flutter's `material_ui` and `cupertino_ui` packages, including in widget tests. The locked dependencies require Flutter >=3.47 and Dart >=3.14; Flutter 3.50.1 includes the required Dart version.
  - The app and widget tests share localization delegates from the new UI packages so built-in controls use the same English and Bahasa Indonesia locales as app messages generated from the ARB files.
  - **Bilingual EN/ID Localization:** `l10n.yaml`, `app_en.arb`, `app_id.arb` (100% key parity, zero hardcoded Dart UI copy; `field_operator` defaults to `id`).
  - **Local SQLite (`LocalDatabase`):** `sync_records` with mandatory sync metadata (`local_id`, `server_id`, `tenant_id`, `farm_id`, `record_type`, `payload_json`, `created_at`, `updated_at`, `sync_status`, `last_synced_at`, `conflict_status`, `conflict_detail`, `idempotency_key`, `retry_count`, `next_retry_at`, `last_error`), plus `cached_farms`, `cached_zones`, `cached_alerts`, `sync_cursors`, and `attachment_queue`.
  - **Offline Auth & Sync Safety:** `OfflineSessionManager` (salted SHA-256 shift PIN unlock within 12h grace window, max 24h; logout guard blocking silent discard of unsynced rows; clean wipe on confirmed logout). `SyncEngine` (mandatory JWT refresh gate pausing flush with `authRequired: true` if refresh fails; FIFO queue; exponential backoff `5s..900s`; per-entity conflict policies — zero blanket LWW).
  - **Outdoor UX & Workflow-First Shell:** 4-tab nav (`My Work`, `Tasks`, `Field Ops`, `Alerts`), persistent `SyncStatusPill`, farm switcher, EN/ID toggle, safe logout dialog, module/scope-filtered `FieldOpsLauncherScreen`, `TriStateNumberField` (distinguishes blank `null / missing` from explicit `0 / measured`), and role-aware `AlertsScreen` (`field_operator` view-only; `supervisor+` ack/resolve with mandatory reason).
  - **Mobile Verification:** `flutter analyze` **0 issues**; `flutter test` **9/9 pass** (`l10n_parity_test`, `local_database_test`, `sync_engine_test`, `offline_session_manager_test`, `tri_state_number_field_test`, `alerts_role_widget_test`).

</details>

<a id="s-2-19"></a>

#### ✅ 2.19 Security Hardening, Migrations and Web Translation

The server can apply database changes by itself when asked, can hand the signed-in user to the database as a second wall, and all older web pages were translated.

<details>
<summary>Technical detail</summary>

*First recorded as: H1 Security Hardening, Flyway & Complete Web EN/ID Localization*

- **Flyway Migration Runner (`backend/pom.xml`, `application.yml`):** Added `org.flywaydb:flyway-core` and `flyway-database-postgresql` (versions managed by Spring Boot 3.3.5). Configured opt-in `spring.flyway` (`enabled: ${BUMI_FLYWAY_ENABLED:false}`) baselined at version `009` pointing directly at `filesystem:../supabase/migrations` (`sql-migration-prefix: ""`, `sql-migration-separator: "_"`) so Supabase CLI / `scratch-db.sh` continue working unchanged while standalone deployments can migrate via Flyway.
- **Defense-in-Depth DB `SET LOCAL` Tenant Context:**
  - Added `TenantContext` (`ThreadLocal<UUID>`), `TenantContextFilter` (`OncePerRequestFilter` registered after `BearerTokenAuthenticationFilter`), and `TenantAwareDataSourceConfig` (`BeanPostProcessor` wrapping `DataSource` to apply `set_config('request.jwt.claim.sub', ...)` + optional `bumi.security.db-rls-role` with `SET LOCAL ROLE` inside transactions and guaranteed reset on `Connection.close()` for HikariCP pool safety).
  - Extended `SecurityProperties` with optional `dbRlsRole` (backward-compatible 3-arg constructor preserved) and added `X-Client-Platform` to CORS allowed headers.
  - Added `H1HardeningTest.java` verifying Flyway discovery of all 9 migrations (`001`–`009`), `DataSource` proxy `auth.uid()` propagation + cleanup, Postgres RLS isolation under `authenticated`, and `MockMvc` filter cleanup.
- **Complete Web EN/ID Localization:** Localized all 6 remaining legacy web panels (`Login.tsx` w/ login language toggle, `ZoneList.tsx`, `AlertsPanel.tsx`, `DevicesPanel.tsx`, `DailyInputForm.tsx`, `TraceViewer.tsx` + defensive `flagsApplied ?? []` / `inputs ?? {}` guards) and remaining hardcoded strings in `App.tsx`. Added 94 matching EN/ID keys in `en.ts`/`id.ts` (compile-time parity enforced) and Bahasa Indonesia assertions in `DevicesPanel.test.tsx` and `TraceViewer.test.tsx`.

</details>

<a id="s-2-22"></a>

#### ✅ 2.22 Backend Hardening after Review

Small repairs after a review: a calculation refuses to run with an unknown version, recorded steps cannot be changed afterwards, and the device list stays fast with many devices.

<details>
<summary>Technical detail</summary>

*First recorded as: Backend Hardening Follow-Ups from the F0/F1 Review (commit `1f4b08e`)*

Small correctness and robustness fixes that were left over from the F0/F1 whole-branch review. No schema change.

- **Module version check (`RunService`, `ModuleRegistry`):**
  - Before a run row is created, `RunService` looks up the resolved config's `module_version` with `ModuleRegistry.find(key, version)`. A config that points at a version no module implements fails with `IllegalStateException("unregistered module version: water_balance@N")` and **no run row is written**. Replays of an existing idempotency key are unaffected.
  - `ModuleRegistry` refuses to start when two descriptors register the same `key@version`, so a duplicate registration can never silently shadow another.
  - `POST /runs` answers `409` and a calc job fails on its first attempt (see [§2.44](#s-2-44)).
- **Immutable trace steps (`TraceStep`, `CalculationContext.step`):** a recorded Trace v2 step now keeps its own copies of `inputs` (ordered, null values allowed) and `flagsApplied`, so a caller changing its map or list afterwards cannot alter a step already in the trace. Null `inputs`/`flags` are treated as empty instead of throwing.
- **Devices (`DeviceService`):**
  - `list` is a single query (constant number of queries regardless of device count), returning the same fields as before: type code, `lastSeenAt` (`max(received_at)`), latest measured battery voltage, current attachment and target name. Tenant scoping is unchanged (`farm_id` filter plus the `(device_id, farm_id)` foreign key).
  - Current attachment = the row whose `valid_during` contains "now"; a planned future attachment is no longer reported as current. `attach` returns the row it just created.
  - `retire` closes at "now" every attachment that has started and is still open (open-ended, or ending later through a scheduled move) and sets not-yet-started attachments to an empty range. The target and creation time are kept for audit, but the planned start time of an emptied attachment is lost (Postgres normalises `[x, x)` to empty).
- **Ingest units (`IngestService`):** both the sent unit and the channel's unit are NFC-normalised before comparing (`java.text.Normalizer`), so composed vs decomposed Unicode spellings of the same unit are accepted. Only the comparison changes; the stored `unit` is the raw string.
- **Simulator CLI (`SimulatorMain`, `ScenarioLoader`, `CsvReplay`):** an unreadable `--replay` file and a malformed scenario path (`InvalidPathException`, including NUL characters) now print a clear message and exit `2`.
- **Fast test runs:** `SimulatorE2ETest` is tagged `@Tag("e2e")`. `mvn test -DexcludedGroups=e2e` skips it (it takes 2–5 min); the default `mvn test` still runs everything. No `pom.xml` change was needed.
- **Already done earlier and only re-confirmed:** farm location partial updates (`ZoneAttributeService.updateLocation` keeps omitted fields, requires latitude and longitude together, rejects an empty body) and the simulator `seq`/exit-code-3 documentation in `README.md`.
- **Tests:** `ModuleRegistryTest` (duplicate rejection), `ApiFlowTest.run_withUnregisteredModuleVersion_…` (no run row), `TraceV2Test` (copy, immutability, nulls), `DeviceApiTest` (future-dated attachments, retire, constant query count), `IngestUnitNormalizationTest`, `SimulatorMainTest` (exit `2` cases). Full backend suite on the branch: 318 run, 0 failures, 0 skipped.

</details>

<a id="s-2-50"></a>

#### ✅ 2.50 Database Rules, Batch Ingest and Test Isolation

Rules that only lived in code are now also enforced by the database, and sensor data is written in batches instead of one row at a time.

<details>
<summary>Technical detail</summary>

*First recorded as: Database Hardening, Batch Ingest & Test Isolation (`027_phase1_hardening.sql`, `IngestService`, `AggregationTest`)*

- **Why:** the code relied on rules the database did not check, ingest sent one statement per reading, and some tests could leave rows behind for others.
- **One config per start date:** `ux_calc_config_scope_effective` allows one `calc_config_versions` row per module, scope and `effective_from`. The scope is global, or one organization; an organization may start its own config on the same day as a global one.
- **Jobs point at real runs:** `calc_jobs.run_id` is a foreign key to `calculation_runs`. It stays empty until the job has run.
- **Known subjects only:** `calculation_results` and `calc_jobs` accept the same `subject_type` list as `calculation_runs`: zone, batch, herd, lot, cold_room, device, irrigation_line, pump, farm. A device can also be attached to a tank, herd pen or warehouse; no module runs on those, so no job is made for them. A module that does must first extend all three lists.
- **Missing means empty:** a `telemetry_features` row with `quality = 'missing'` cannot hold a min, max, mean, sum or time above. Sample count and completeness may still be filled.
- **Late-data index:** `(received_at, id)` on `telemetry_readings` matches the order in which aggregation walks late readings.
- **Old data:** `027` changes no rows. It fails if an old row breaks a rule (as a whole when it runs in one transaction, as Flyway does); the queries that find such rows are at the top of the file. The seeds have none.
- **Batch ingest:** a batch is written with one insert per 500 readings, still in one transaction of at most 30 seconds. A reading sent twice, earlier or in the same batch, is stored once (the first one) and counted in `duplicates`. `accepted`, `duplicates` and `rejected` mean the same as before.
- **Test isolation:** the three `AggregationTest` tests that must commit now work in the year 2001, before any other attachment, so they write only for their own farm. Clean-up also runs when a test fails, puts the aggregation watermark back as it was, and checks that no rows are left, including the default map layers and module settings that triggers add for each new farm and organization. These tests refuse to start while `aggregation_requests` holds rows, because a pass in 2001 would delete them.
- **Tests:** `Phase1HardeningSchemaTest` (each rule), `IngestBatchTest` (statements per batch), `IngestTest.mixedBatch_countsAreExact`.

</details>

<a id="s-2-70"></a>

#### 🧪 2.70 API Description (OpenAPI) and README

Developers can read every API route on a generated page. It is off by default.

<details>
<summary>Technical detail</summary>

> **Update:** regenerated via `BUMI_WRITE_API_DOCS=1 mvn test -Dtest=OpenApiTest` during the Wave 1–2 checkpoint. `docs/api/openapi.json` covers **333 paths / 431 operations**.

Developers can read every API route without reading the Java code.

- **Made from the code:** the `springdoc` library builds the description from the controllers (181 operations when added), so it follows new routes by itself.
- **Off by default:** set `BUMI_API_DOCS=true` to serve it at `/v3/api-docs` and as a page at `/swagger-ui.html`. Both then open without login, so keep it off on a server strangers can reach. The API calls still need their login.
- **Logins shown:** every route takes a Supabase user token, except the two device ingest routes, which take `X-Device-Serial` and `X-Device-Key`.
- **Saved copy:** `docs/api/openapi.json`. `OpenApiTest` fails when the saved route list falls behind; run it with `BUMI_WRITE_API_DOCS=1` to rewrite the file.
- **README:** rewritten to cover database, backend, web, phone, API description, simulator, MQTT and tests.
- **Not checked yet:** `OpenApiTest` and `OpenApiOffTest` were written but not run (tests skipped on request). The server was started once with the docs on: the description and page answered, and a farm route without login was refused. The "off by default" state was not tried.

</details>

<a id="s-2-78"></a>

#### 🧪 2.78 Setup Wizard & Getting-Started Checklist

A new customer with a one-time setup code can create a company, farm, blocks, zones, active crop batches, and irrigation water lines from the web app without running SQL. Today shows a getting-started checklist until the farm has a location, starting soil water value, active device, and first reading. *(Merged into `main` with `054_setup_codes.sql`; not tried in a browser.)*

<details>
<summary>Technical detail</summary>

- **Database (`054_setup_codes.sql`):** table `setup_codes` (`code_hash` unique SHA-256, `note`, `expires_at`, `used_at`, `used_by`, `organization_id`) with RLS enabled and no policies (backend-only). Check constraints keep `used_at`, `used_by`, and `organization_id` set together.
- **One-time code & CLI (`SetupCodes`, `SetupCodeMain`):** 12 characters from `23456789ABCDEFGHJKMNPQRSTUVWXYZ`, formatted `XXXX-XXXX-XXXX`, default expiry 14 days (`--days=1..90`, `--note=<text>`). Plain JDBC CLI reads `SUPABASE_DB_URL`, `SUPABASE_DB_USER`, `SUPABASE_DB_PASSWORD`; prints the code once and stores only its SHA-256 hex hash. Normalization ignores case, spaces, and dashes.
- **API (`SetupController`, `CompanyService`, `FarmSetupService`, `WaterNetworkService`):**
  - `POST /api/v1/setup-codes/redeem` (any signed-in user → 201 `IdDto`): locks row with `SELECT ... FOR UPDATE`, returns same company on retry by same `used_by`, refuses unknown/expired/used-by-other identically with 422 `SETUP_CODE_INVALID`. Creates organization (`trg_orgs_default_modules` seeds 10 module rows) and `owner` membership.
  - `GET /api/v1/me/bootstrap` extended with `organizations: OrganizationDto[]`.
  - `POST /api/v1/organizations/{organizationId}/farms` (org `owner` only, 403 otherwise including unknown org → 201 `IdDto`): validates both lat/lon supplied together (400), validates timezone in Java `ZoneId` and `pg_timezone_names` (422 `TIMEZONE_UNKNOWN`), duplicate farm code → 409.
  - `GET /api/v1/farms/{farmId}/setup-progress` (`SUPERVISOR` + `requireAnyScope("crop", "water", "sensors", "map")`): returns `location`, `blocks`, `zones`, `crops` (`active` batches), `waterLines`, `baseline`, `device` (excludes `retired`), `reading` (excludes rows where all three required qualities are `missing`).
  - `GET /api/v1/farms/{farmId}/setup-options`, `POST /api/v1/farms/{farmId}/blocks`, `POST /api/v1/farms/{farmId}/zones`, `POST /api/v1/farms/{farmId}/crop-batches` (`MANAGER` + scope `crop`, `Idempotency-Key` via `IdempotencyService.executeAtomic` on POSTs): soil-only zones (global + org's own versions); crop templates filtered so every stage has numeric `kc`, ordered by `lifecycle`; zone supports typed area, drawn polygon (`ZONE_OVERLAP` rolls back insert + key), or GeoJSON import via `ImportCommitRequest.newZoneSoilProfileVersionId`; non-polygon border without area → 422 `ZONE_NEEDS_AREA`; crop start date validated against farm time zone via injected `Clock` (future → 422 `CROP_START_FUTURE`), zone row locked `FOR UPDATE` (busy → 422 `ZONE_HAS_CROP`).
  - `GET /api/v1/farms/{farmId}/water-network`, `POST /api/v1/farms/{farmId}/water-lines` (`MANAGER` + scope `water`, `Idempotency-Key` via `executeAtomic`): advisory records only; XOR rule for existing ID vs new code+name on pump and manifold (400); shares must sum to at most 1 (422 `WATER_SHARE_OVER` rolls back all inserts); foreign IDs refused with 403 before inserting.
- **Web (`frontend/src/lib/wizard.ts`, `components/setup/*`, `components/GettingStarted.tsx`, `ImportWizardModal.tsx`, `SetupPanel.tsx`, `App.tsx`):**
  - Entry gate waits for both `farms()` and `bootstrap()` before deciding `code` / `farm` / `askOwner` / `app` (an API outage never shows the code screen).
  - Wizard steps: **Farm → Blocks → Zones → Crops → Water**, resuming at the first empty step via server progress. Blocks and Water can be skipped. Map picker (`MapPicker.tsx`) degrades gracefully without WebGL; coordinates and areas can always be typed. All strings in `en.ts` and `id.ts` (+92 keys each).
  - `GettingStarted` renders above Today for supervisors and above, hides completed farms and failed progress loads, hides manager-only buttons and "Continue setup" from supervisors.
- **Limits:** sign-in accounts are still created manually in Supabase (invites belong to slice B); no editing/deleting blocks, zones, or lines; no hydroponic zones until D12 is fixed; template values remain placeholder examples pending agronomy review (A1); restricted DB role (`BUMI_DB_RLS_ROLE`) cannot create companies until S4; reverting a file import removes borders but keeps created zones.
- **Verified (2026-12-26):**
  - No-seed PostGIS DB (`001`–`052` + `054`): 53 migrations applied cleanly; `SetupCodeMain` stored 64-char hash only; **36 run, 0 failed, 0 errors** (includes concurrency race, same-user retry, cross-farm refusals, real `ZoneOverlapRollbackTest` rollback, `NightlyScheduler` pickup).
  - Seeded PostGIS DB + regenerated `docs/api/openapi.json`: **63 run, 0 failed, 0 errors** (adds `GisApiTest`, `H1MobileApiTest`, `OpenApiTest`).
  - Frontend: `tsc --noEmit` and `npm run build` passed; `vitest` ran 244 tests (242 passed, 2 minor fixes applied to `MapPicker.tsx` and `GettingStarted.test.tsx`).
  - **Not tried in a browser:** no local Supabase Auth stack was available.

</details>

<a id="s-2-79"></a>

#### 🧪 2.79 Production Lots (H2 Slice 1)

Every oil palm harvest, general crop harvest, and livestock output (milk, egg, wool, live animal) creates one traceable lot inside `trace_lots` in the same transaction as the source record. Corrections void the old lot, create a replacement, and link both with a `correction` edge; lots already used downstream cannot be voided. *(On branch `feat/h2-production-lots`, awaiting merge approval; not tried in a browser or on a real phone.)*

<details>
<summary>Technical detail</summary>

- **Database (`057_production_lots.sql`):**
  - Reuses `trace_lots` and `trace_lot_edges` (no separate `production_lots` table).
  - Seeds missing UOMs `bunch`, `crate`, `piece` in `uom_definitions`; adds `'wool'` to `livestock_events.product`.
  - Adds optional `grade`, `rejected_quantity` on `palm_harvest_entries` and `rejected_quantity` on `harvest_reports`.
  - Extends `trace_lots` with structured source/quality/quarantine/lineage columns (`source_block_id`, `source_zone_id`, `source_batch_id`, `source_group_id`, `product_code`, `grade`, `rejected_quantity`, `weight_kg`, `harvested_on`, `quarantine_reason`, `quarantine_released_at/by/reason`, `corrects_lot_id`, `voided_at/by`), unique partial index `ux_trace_lots_origin (farm_id, origin_domain, origin_entity_id)`, and trigger `trg_trace_lots_immutable_core` blocking DELETE and any UPDATE to core facts (`quantity`, `uom_code`, `rejected_quantity`, `grade`, source IDs, `harvested_on`, `corrects_lot_id`, `origin_*`, `lot_code`, `lot_kind`).
  - Adds `'correction'` to `trace_lot_edges.relation_type`.
- **Backend (`com.bumi.agropastura.lots`):**
  - Deterministic lot codes: `PALM|HARV|MILK|EGG|WOOL|LVS-YYYYMMDD-<id8>`. Weight stays `NULL` for non-mass units (`bunch`, `crate`, `piece`) until weighed.
  - Integrated into `PalmHarvestService`, `CropOpsService`, `HerdEventService` (`output` events; maps lowercase `'l'` → `'L'`), and `CropTreatmentService` (retroactive treatments quarantine matching active harvest lots with `RETRO_PHI_HOLD`).
  - `POST /palm-harvest/entries` and `POST /harvest-reports` return `HarvestWriteDto { id, lotId, lotCode, lotStatus }` (backward-compatible top-level `id`).
  - `LotController` routes: `GET /farms/{farmId}/lots` (paged, filtered by status/kind/origin/date), `GET /farms/{farmId}/lots/{lotId}` (upstream & downstream trace edges), `POST /farms/{farmId}/lots/{lotId}/release` (manager + domain scope, idempotent), `POST /farms/{farmId}/lots/backfill` (manager, ≤366 days, idempotent).
  - Refuses void/correction of any lot referenced by an active child edge, `internal_transfers`, or `fertilizer_bom_lines` with `409 LOT_IN_USE`.
  - Cross-farm, role, and domain-scope checks enforced on every route (`crop`/`livestock`/`post_production`/`commerce` for reads; domain scope for release; `crop`/`livestock` for backfill).
- **Web (`frontend/src/components/LotsPanel.tsx`, `AppShell`, `App.tsx`, `en.ts`/`id.ts`):** new **Lots** page with filters, table (`—` for unweighed mass), clickable upstream/downstream trace detail, manager quarantine release, and historical backfill.
- **Phone (`mobile/lib/features/ops/*`, `app_en.arb`/`app_id.arb`):** deterministic lot code shown on harvest confirmation snackbar (`opsSavedWithLot`).
- **Verified (2026-12-26):**
  - Backend (seeded PostGIS DB, 54 migrations incl. `057` + regenerated `docs/api/openapi.json`): `ProductionLotApiTest` 9/9, `ContractTest` 4/4, `ManureApiTest` 28/28, `FertilizerApiTest` 18/18, `HarvestRunTest` 21/21, plus `HarvestCountsTest`, `LivestockApiTest`, `OpenApiTest` — 0 failures, 0 errors.
  - Frontend: `tsc --noEmit`, `npm run build`, `vitest` 248/248 effective (incl. `LotsPanel.test.tsx` 4/4, `i18n.test.ts`, `theme.test.ts`).
  - Phone (Flutter 3.50.1): `gen-l10n`, `flutter analyze` (0 issues on modified files), `flutter test` 19/19 (`production_lot_test`, `ops_test`, `field_ops_test`).

</details>

<a id="s-2-100"></a>

#### 🟡 2.100 Security Hardening: Safe Uploads, Rate Limits, Seed Guard & API DB Role

Protects the API and database before real customers onboard: fake or oversized photos are rejected, request floods are throttled per user and per device, demo seed files refuse to run outside development databases, and migration `082_api_role.sql` prepares the restricted `bumi_api` database role to remove direct Supabase writes.

<details>
<summary>Technical detail</summary>

*Plan: `docs/superpowers/plans/2026-12-26-security-before-customer.md`. Migration: `supabase/migrations/082_api_role.sql` (numbered `082` because `055_notifications.sql` already exists and `076`–`080` are reserved for aquaculture phases 2–4).*

- **Safe uploads (S7, Task 1):**
  - `PhotoCheck.require(Path, String)` verifies magic bytes (`FF D8 FF` for JPEG, `89 50 4E 47 0D 0A 1A 0A` for PNG) against the claimed content type and checks width/height via `ImageIO` reader headers only (no full decode), rejecting images over 50 MP with `NotAPhotoException` → HTTP `400` `code: "NOT_A_PHOTO"`.
  - `AttachmentService.complete` runs `PhotoCheck.require` after checksum validation; on failure, deletes the pending row and staged file.
  - `AttachmentService.init` enforces 24-hour per-user limits (`bumi.attachments.daily-max-count: 300`, `daily-max-bytes: 1073741824`; `0` disables) returning HTTP `429`. Idempotent retries of an existing `clientId` remain allowed.
  - `AttachmentCleanup` runs daily at 03:30 (guarded by `bumi.jobs.enabled`, scheduler pool raised from 15 to 16) deleting abandoned `pending` uploads older than `bumi.attachments.pending-max-age-days` (default 7): row first, then staged file.
  - Mobile `AttachmentUploader` keeps `429` photos `pending` and pauses the upload round instead of marking them rejected.
- **Request rate limits (S6, Task 2):**
  - In-memory token-bucket `RateLimiter` (`perMinute <= 0` disables, prunes keys idle > 10 minutes) and `RateLimitFilter` registered after `TenantContextFilter`.
  - Authenticated requests are limited per user (`bumi.limits.user-per-minute: 600`); `/api/v1/ingest` and `/api/v1/ingest/positions` are limited per `(X-Device-Serial, remoteAddr)` (`bumi.limits.device-per-minute: 120`) so spoofing a known serial cannot block the real device; `/actuator/health` is never limited.
  - Throttled responses return HTTP `429`, `Retry-After` header (exposed via CORS), and JSON `code: "TOO_MANY_REQUESTS"`. General test profile disables limits (`0`).
  - Mobile `SyncEngine` supports `MutationOutcome.retryableError(..., stopQueue: true)` and `ApiClient.send` sets it on HTTP `429` so records stay queued and the sync round stops cleanly.
- **Demo seed guard (S10, Task 3):**
  - All 14 files under `supabase/seed/*.sql` now start with a `do $$ begin` check refusing execution unless `bumi.allow_demo_seed = 'on'`.
  - `scripts/scratch-db.sh` sets `alter database postgres set bumi.allow_demo_seed = 'on';` before applying seeds.
  - Offline test `SeedGuardTest` verifies every seed file carries the guard and clean `$$` quoting.
- **API database role (S5, Task 6 — verified on scratch Postgres):**
  - `supabase/migrations/082_api_role.sql` creates `bumi_api` (`nologin inherit`), grants `authenticated` to it and `bumi_api` to `postgres`, revokes default write rights from `authenticated`/`anon`, and defines idempotent `public.apply_api_policies()` which moves write/`ALL` policies to `bumi_api`, fills missing CRUD policies (`auth_has_farm_role`/`auth_has_org_role`/`true`), grants DML to `bumi_api`, and revokes write grants from `authenticated`/`anon`.
  - `ApiRoleSchemaTest` (`@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")`) verifies no direct writes for `authenticated`, full CRUD policies on every RLS table, and idempotency of calling `apply_api_policies()` twice.
  - `supabase/migrations/087_api_role_post082_grants.sql` covers what `082` could not: `org_member_invites`, `org_settings` and `shift_handovers` (created by `083`–`086`) had no grants or write policies, with owner-only, manager and append-only rules. It also adds `bumi_api`-only policies for rows the server writes or reads on behalf of any farm member (trace lots and edges, alert transitions, calculation jobs and results, block profiles, field readings, harvest tickets, membership lists). Java remains the role and scope check for these.
  - `TenantContext.asServer()` runs company setup (`/setup-codes/redeem`) and the invite claim on `/me/bootstrap` without the restricted role, because the caller has no membership yet.
  - `BUMI_DB_RLS_ROLE` still defaults to empty (off). Setting it to `bumi_api` is ready for browser and phone smoke testing before the default is changed.
  - Limit: most API tests are `@Transactional`, so they take their connection before the request user is known and never switch role. The role was checked with a temporary, uncommitted change that applied it per statement. Row security can also hide rows without an error, so routes no test covers may still misbehave with the role on.
- **Verification (2026-12-28):**
  - Backend: `PhotoCheckTest` 4/4, `RateLimiterTest` 3/3, `RateLimitFilterTest` 3/3, `SeedGuardTest` 1/1 — all pass; `ApiRoleSchemaTest` 3 skipped (no Docker DB). Unrelated pre-existing `ContractTest` failures (2/4 on `livestock/trips` routes) left untouched.
  - Mobile: `rate_limit_sync_test.dart` 2/2 pass; `flutter analyze` clean on all 4 touched files.
- **Verification of the API role (2026-12-28):** scratch Postgres with all migrations through `087`. `ApiRoleSchemaTest` 5/5, `InviteClaimApiRoleTest` 1/1, `ContractTest` 4/4. Of 207 tests in the affected classes, 2 fail (`CoreOpsApiTest.headCountIsDerived_andCannotGoNegative`, `ComplianceLocksTest.lateTreatment_…`), and they fail the same way with the role off.

</details>

---

<a id="area-b"></a>

### 🧾 Master Data & Daily Input

What a farm is made of, and how daily facts get in.

<a id="s-2-2"></a>

#### 🟡 2.2 Master Data, Versioned Profiles and Irrigation Network

Crop, soil and species values are kept as versions that never change, so an old day can always be calculated the way it was. Pumps, manifolds and lines can be shared by several zones, and the database makes sure their shares never exceed 100 %. Creating these records still needs SQL.

<details>
<summary>Technical detail</summary>

*First recorded as: Master Data, Immutable Profile Versions & Hydraulic Topology*

- **Global Versioned Profiles** (protected by `forbid_mutation()` triggers):
  - `crop_profiles` / `crop_profile_versions` — seeded with `OIL_PALM`, `CORN`, `NAPIER_GRASS` (`kc`, `irrigation_cutoff`, `stages`, `heat_threshold_c`).
  - `soil_profiles` / `soil_profile_versions` — seeded with `clay`, `loam`, `sandy` (`field_capacity_mm`, `wilting_point_mm`, `max_daily_drainage_rate_mm`, `readily_available_fraction`, `runoff_factor`).
  - `species_profiles` / `species_profile_versions` — schema-ready, seeded with `CATTLE`, `GOAT` (no calculations yet).
  - `product_profiles` / `product_profile_versions` — schema-ready (F0), unseeded (for F6 cold chain/carcass).
  - `calc_config_versions` — extended in F0 (`002_calc_platform.sql`) with `effective_from` (`1970-01-01` for initial v1 rows, default `2026-01-01` for new rows) and `module_version`.
  - **Biological Catalog (data-driven `*_profile_versions` rule):** New crops and creatures are added as immutable `*_profile_versions` rows (no hardcoded species branches) across `crop_plantation`, `horticulture_hydroponics`, `livestock`, `aquaculture` (opt-in), plus reserved Phase 3 `bioconversion_substrate`. **Active Tier 1 on `main`:** `crop_plantation` (Oil Palm, Corn/Maize, Napier Grass); `horticulture_hydroponics` (starter Hydroponic Fruits & Veggies in `hort_cycles`); `livestock` (Cow beef/dairy, Goat, Sheep, Buffalo, Chicken broiler/layer); `aquaculture` opt-in (Catfish, Bandeng, Kakap, Kerapu, Shrimp Vannamei, Lobster, Green Mussel/Shell, Seaweed Cottonii/Gracilaria). **Exclusions & boundaries:** Luwak and Crocodile are out of scope (BKSDA/wildlife/biosecurity/PR risk); Wheat is post-production/grain-milling raw material only (never a field crop); `PIG` is strictly excluded from Halal estates and PT Surya Boga Nusantara supply chains.
- **Shared N:M Hydraulic Topology:**
  - `pumps` ↔ `manifolds` ↔ `irrigation_lines` ↔ `zones` via `pump_manifold_links`, `manifold_line_links`, and `zone_irrigation_lines`.
  - Constraint trigger `trg_line_allocation` enforces that `SUM(allocation_fraction)` across zones sharing an `irrigation_line_id` never exceeds `1.0` (with `1.0001` rounding margin).
  - Composite foreign keys `(entity_id, farm_id)` prevent cross-farm links at the database level.
- **Time-Bound Crop Batches:**
  - `batches` attaches a `crop_profile_version_id` and `stage` to `(zone_id, subarea_key)` over a generated `daterange(start_date, end_date, '[)')`.
  - GiST exclusion constraint `batches_no_overlap` prevents overlapping `planned` or `active` batches on the same zone/subarea.
- **Farm Geolocation & Versioned Zone Attributes (F0, `ZoneAttributeService.java`):**
  - `farms` gained `latitude` (`[-90, 90]`), `longitude` (`[-180, 180]`), and `elevation_m`. Endpoint: `POST /api/v1/farms/{farmId}/location` (`manager+`).
  - `zone_attribute_versions` stores immutable effective-dated `exposure_index` (`> 0`) and `f_cover` (`[0, 1]`). Endpoints: `POST /api/v1/farms/{farmId}/zone-attributes` (`manager+`), `GET /api/v1/farms/{farmId}/zones/{zoneId}/attributes` (`field_operator+`).

</details>

<a id="s-2-3"></a>

#### ✅ 2.3 Daily Input and Late-Data Detection

People record rain, temperature, evaporation, soil moisture, irrigation and plans. Each value carries its source and quality. A late or corrected value makes the system recalculate the affected days.

<details>
<summary>Technical detail</summary>

*First recorded as: Operational Inputs & Late-Data Detection (`InputService.java`)*

- **Tables:**
  - `field_readings`: revisioned daily readings (`rainfall_mm`, `temp_max_c`, `et0_mm`, optional `soil_moisture_mm`), each carrying `source` (`manual | weather_api | simulated | iot_sensor`) and `quality` (`measured | imported | estimated | carried_forward | missing`). Partial unique index `ux_field_readings_current` guarantees one current revision per `(zone_id, reading_date)`. SQL check constraints enforce `(quality = 'missing') = (value IS NULL)`.
  - `storage_baselines`: opening soil-water baseline as of a specific date (`source`, `quality`).
  - `irrigation_plans`: advisory planned depth per zone/date (`status`: `planned | cancelled | superseded`; `033` adds `cancelled_by`, `cancelled_at`, `cancel_reason`).
  - `irrigation_events`: logged actual irrigation with `duration_min`, optional `volume_l` (metered `volume_l` takes precedence over $\text{flow rate (L/min)} \times \text{duration (min)} \times \text{allocation fraction}$), `is_voided`, `source`, `quality`.
- **Endpoints (`ApiController.java`):**
  - `POST /api/v1/farms/{farmId}/readings` (`field_operator+`)
  - `POST /api/v1/farms/{farmId}/irrigation-events` (`field_operator+`)
  - `POST /api/v1/farms/{farmId}/irrigation-plans` (`supervisor+`)
  - `POST /api/v1/farms/{farmId}/storage-baselines` (`supervisor+`)
- **Automatic Late-Data Queueing:** Saving a reading, irrigation event, plan, or storage baseline on or before any existing `calculation_runs.calc_date` for that zone automatically enqueues a `late_data` job into `calc_jobs`.

</details>

<a id="s-2-34"></a>

#### ✅ 2.34 Web Setup, Device and Fertilizer Forms

Web forms for field setup, device management and fertilizer. An empty required number is never sent as zero, and the key of a new device is shown only once.

<details>
<summary>Technical detail</summary>

*First recorded as: Web Field Setup, Device Management & Fertilizer Pages (`SetupPanel.tsx`, `DeviceAdmin.tsx`, `FertilizerPanel.tsx`, `ApiForm.tsx`)*

> **Update:** pumps can be listed and used when attaching a device, and seven attachment target types are offered. The sidebar shows every page to every role; only the actions inside are limited by role.

Web forms for backend APIs that until now could only be called directly. No backend change. All text is in English and Bahasa Indonesia. A button or tab is shown only when the person's farm role allows it; the server still checks every request.

**Field setup tab**
- **Irrigation done** (field operator+): zone, irrigation line of that zone, date, duration, optional volume, source and quality.
- **Irrigation plan** (supervisor+): zone, optional line, plan date, planned depth in mm, note. A plan never counts as water applied.
- **Soil water baseline** (supervisor+): zone, date, stored water in mm, source and quality.
- **Zone attributes** (manager+): effective date, exposure index, crop cover 0 to 1, notes. The saved versions of the chosen zone are listed under the form.
- **Farm location** (manager+): shows the current values; latitude and longitude must be given together; empty fields are left unchanged.

**Devices tab (manager+)**
- **Register:** serial, name, type (weather station, soil probe, flow meter), simulated flag.
- **API key:** shown once after registering or rotating, with Copy, and stays until the person confirms they saved it.
- **Attach / move:** to a zone or an irrigation line, with optional meter role and start time.
- **New key** and **Retire** each ask for confirmation first.

**Fertilizer tab**
- **Batch board:** state, stock on hand, held for farm and for sale, available, unit cost, yield, estimated NPK, expiry.
- **Actions:** new batch with ingredient lines; quality check; release or hold (manager, only the moves the current state allows); send to a block; new pack type with cost items (manager); packing; reserve for a block, business buyer or retail; release a hold.
- **Also shown:** stock available for sale (hidden when the organization or role has no commerce access) and nutrient credits per block.

**Shared behaviour**
- A required number left empty is never sent as 0; Save stays disabled until the form is complete and in range.
- Irrigation, baseline and block transfer writes send an idempotency key, so saving the same, unedited entry again after a lost reply does not post twice. The other writes have no key on the server.
- **Tests:** `SetupPanel.test.tsx`, `DeviceAdmin.test.tsx`, `FertilizerPanel.test.tsx` cover form rules and render each fertilizer form in both languages. None of these pages has been tried in a real browser against a running server.

**Known limits, each needs a backend change**
- No list of SKUs: a new pack type can be picked only until the page is reloaded, or later once it has packed stock for sale.
- No list of reservations: only holds made since the page was opened can be released or used for a transfer.
- No list of blocks: only blocks drawn on the map can be chosen.
- No list of pumps: devices cannot be attached to a pump from the web.
- No list of quality checks or trace lots: past checks are not shown, and a batch ingredient cannot be linked to a source lot.

> **Update:** a batch ingredient line can now name a manure lot and, when the units differ, the quantity taken from it ([§2.73](#s-2-73)).

</details>

<a id="s-2-65"></a>

#### ✅ 2.65 Soil Tests, Line Details, Power and Start Times

More setup forms: lab soil salinity, irrigation line details and power supplies. The real start time of irrigation can be recorded, in the farm's own time zone.

<details>
<summary>Technical detail</summary>

*First recorded as: F2 Field Setup Inputs and Actual Irrigation Time*

- **Web > Field Setup:** supervisors enter lab soil saturation-extract EC (`EC_e`, dS/m) by zone and sample date, with source, quality and optional notes. This uses the existing soil-test API and does not treat bulk probe EC as a lab result.
- **Irrigation line attributes:** managers select a line linked to a farm zone and add an effective-dated version with the irrigation method and optional wetted fraction, water EC (`EC_w`) and nominal pressure. Blank measurements stay unknown; measured zero water EC stays zero.
- **Power setup:** managers register supplies and initial watt limits, add later limits by effective date, and record a farm pump's rated watt load against a supply. These records feed capacity checks; they do not command equipment. Web forms and help are in English and Bahasa Indonesia.
- **Actual irrigation (web and phone):** optionally send `startTime` on the selected `eventDate` to `POST /farms/{farmId}/irrigation-events`. The API resolves it using the farm time zone, not the device time zone, and still accepts `startedAt` instead. Unknown time stays blank, ambiguous or nonexistent local times are rejected, and recording on the phone still queues offline.
- **Validation:** focused web and Flutter tests passed, and the web production build passed. Backend tests could not run because an unrelated equipment controller change does not compile.

</details>

---

<a id="area-c"></a>

### 💧 Water, Irrigation & the Calculation Engine

The heart of the product. It keeps a daily account of the water in the soil, warns before a crop suffers, and advises how much to irrigate. Every result can be opened and read step by step.

<a id="s-2-4"></a>

#### ✅ 2.4 Calculation Engine and Water Balance v1

The first water balance. It takes yesterday's soil water, adds useful rain and irrigation, subtracts what the crop used, and compares the rest with the limits of the soil. The outcome is `OK`, `STRESS` or `CRITICAL` plus an advised refill. It stays in force for dates before 2027.

<details>
<summary>Technical detail</summary>

*First recorded as: Pure Calculation Engine & Water Balance v1 (`water_balance@1`)*

- **Pure Engine (`engine/`):**
  - `CalculationEngine`, `CalculationModule`, `FormulaStep`, `CalculationContext` have zero DB, clock, network, or random dependencies. Identical inputs + versions always yield identical outputs and traces.
- **`WaterBalanceModule` (`engine/modules/water/WaterBalanceModule.java`, 11 steps):**
  1. `input_completeness`: checks required inputs (`rainfall_mm`, `et0_mm`, `opening_storage`) and planned-but-unlogged irrigation. Missing required input halts run as `incomplete` (`DATA_INCOMPLETE`). Missing optional `temp_max_c` is noted and downstream check skipped. Opening gap > `max_opening_gap_days` raises `OPENING_STALE`.
  2. `irrigation_three_way`: computes $\text{effective} = 0$ during cutoff, else $\text{actual} \times \text{efficiency}$; raises `IRRIGATION_AFTER_CUTOFF` if water was logged during a cutoff stage, and `IRRIGATION_DEVIATES_FROM_PLAN` if actual diverges from plan beyond `plan_deviation_fraction` (default `0.2`).
  3. `effective_rain`: $R_{\text{runoff}} = R \times f_{\text{runoff}}$, $R_{\text{eff}} = R - R_{\text{runoff}}$.
  4. `crop_et`: $ET_c = ET_0 \times K_c$.
  5. `heat_check`: skipped when `temp_max_c` or `heat_threshold_c` is missing; raises `HEAT_STRESS` if `temp_max_c > heat_threshold_c`.
  6. `water_budget`: $W_{\text{avail}} = S_{\text{open}} + R_{\text{eff}} + I_{\text{eff}} - ET_c$.
  7. `drainage`: $E = \max(0,\ W_{\text{avail}} - FC)$, $D = \min(E,\ D_{\max})$, $W_{\text{surplus}} = E - D$; raises `WATERLOGGING_RISK` when $W_{\text{surplus}} > 0$.
  8. `closing_storage`: $S_{\text{close}} = \max(0,\ W_{\text{avail}} - D - W_{\text{surplus}})$ (clamped within $[0, FC]$).
  9. `stress_check`: $T = FC - RAF \times (FC - WP)$; $S_{\text{close}} < WP$ → `CRITICAL` (`BELOW_WILTING_POINT`), $S_{\text{close}} < T$ → `STRESS` (`WATER_STRESS`), else `OK`.
  10. `irrigation_recommendation`: advisory refill to `FC` when stressed and not at cutoff; else `0`.
  11. `sensor_reconcile`: compares end-of-day sensor moisture against model `closing`; raises `SENSOR_DRIFT` when $|\theta_{\text{measured}} - S_{\text{close}}| > \text{sensor\_drift\_mm}$ (default `20`).
- **Persistence & Idempotency (`RunService.java`):**
  - Endpoint: `POST /api/v1/farms/{farmId}/runs` (`supervisor+`, mandatory `Idempotency-Key` header, 1–128 chars). Replays identical `(farm_id, idempotency_key)` requests without creating new rows.
  - Serializes concurrent runs per zone via PostgreSQL advisory lock (`LockMapper`).
  - Chains revisions with `supersedes_run_id` (trigger `check_run_supersedes` verifies matching subject & date).
  - Records full input lineage in `run_input_refs` (`field_reading`, `irrigation_plan`, `irrigation_event`, `batch`, `storage_baseline`, `prior_snapshot`, `soil_profile_version`, `crop_profile_version`, `calc_config_version`).
  - Writes typed results to `water_balance_snapshots`: triggers `trg_snapshot_latest` (auto-demotes prior `is_latest_accepted` only on `accepted` insert; `incomplete` never touches it) and `trg_snapshot_guard` (immutable except `is_latest_accepted: true -> false`).
  - Generic table `calculation_results` (F0) exists with matching latest-accepted/immutability triggers and unique index `ux_results_latest` keyed on `(module_key, subject_type, subject_id, period_start, period_end)` (version-independent).
- **Trace Formats:**
  - Trace v1 (`TraceEntry`, `outputs` map) is currently emitted by `water_balance@1`.
  - Trace v2 (`engine/trace/TraceStep.java`, `TraceValue.java`) is implemented with single `outputValue`, `unit`, per-input `source`/`quality`, and `flagsApplied`, tested in `TraceV2Test.java`, ready for F2+.

</details>

<a id="s-2-5"></a>

#### ✅ 2.5 Settings by Date, Job Queue and Recalculation

The machinery around the calculations: it picks the right settings for a date, queues work, retries, and passes changes on to later days, up to 60 days.

<details>
<summary>Technical detail</summary>

*First recorded as: Calculation Platform — Config Resolution, Job Queue, Cascades & Scheduler (F0)*

> **Update:** the module registry now holds ten modules and there are fifteen scheduled jobs ([§2.48](#s-2-48)).

- **`ConfigResolver.java`:** Resolves the active `calc_config_versions` row with the latest `effective_from <= calcDate` (tie-breaking on highest `version`), so historical re-runs use the config in force on that date.
- **`ModuleRegistry.java` & `ModuleDescriptor.java`:** Central registry exposing `find(key, version)`, `dependentsOf(key)`, and `consumersOf(channel)`. Currently registers `water_balance@1` (zone subject, no dependencies, no consumed telemetry channels).
- **Job Queue (`calc_jobs`, `JobQueue.java`, `JobRequest.java`):**
  - Supports reasons: `nightly`, `late_data`, `cascade`, `dependency`, `manual`.
  - Partial unique index `ux_calc_jobs_live` deduplicates only `status = 'pending'` jobs per `(module_key, subject_type, subject_id, period_date)`, ensuring a running job cannot swallow a newer late-data enqueue.
- **Worker (`JobWorker.java`):**
  - Scheduled every 30s (`PT30S`, gated by `bumi.jobs.enabled`, runs on a dedicated 3-thread scheduling pool in `application.yml`).
  - Reclaims orphaned `running` jobs older than `bumi.jobs.lease` (`PT15M`) before claiming up to 50 jobs.
  - Sorts claimed jobs oldest `period_date` first; executes each in a `PROPAGATION_NESTED` transaction (savepoint) with max 3 attempts (`MAX_ATTEMPTS = 3`).
  - Handles `water_balance/zone` runs; records `run_id`, `status='done'`, or marks retry/`failed`.
- **Cascades (`CascadePlanner.java`, `CascadeService.java`):**
  - Captures `latestAcceptedBefore(job)` before execution so same-transaction `created_at` ties cannot confuse change detection.
  - Compares closing moisture, water status, and outputs; enqueues next day and dependent modules when outputs change, or propagates through `incomplete` days within `late_data`/`cascade` chains.
  - Enforces `bumi.jobs.max-cascade-days` (default `60`). Beyond the cap, halts propagation and raises/updates system alert `RECALC_WINDOW_EXCEEDED`, preserving the earliest `staleFrom`/`originDate`.
- **Nightly Scheduler (`NightlyScheduler.java`):**
  - Runs every 15 min (`0 */15 * * * *`).
  - For each farm whose local time (`farms.timezone`) is past `01:00`, enqueues yesterday's `water_balance` job for every active zone that has an active whole-zone batch (`subarea_key = ''`) and no existing nightly job for that date.

</details>

<a id="s-2-40"></a>

#### 🟡 2.40 Water Balance v2

The more exact water balance that starts on 1 January 2027. It separates plant use from soil evaporation, reads irrigation meters, and gives the advice in minutes per line. **Its values are placeholders ([§3.3](#s-3-3) A1).**

<details>
<summary>Technical detail</summary>

*First recorded as: Water Balance v2 (`water_balance@2`, `021`, `WaterBalanceV2Module`)*

The daily water calculation of the scientific layer (F2). Dates from **2027-01-01** run version 2; earlier dates keep version 1 unchanged.
- **Crop water use:** FAO-56 dual crop coefficient. Plant transpiration ($T_{\text{act}} = ET_0\,K_s\,K_{cb}\,HM$, $K_{cb}$) and soil surface evaporation ($K_e = \max(0,\ \min(K_r(K_{c,\max}-K_{cb}),\ f_{ew}K_{c,\max}))$, with $K_r = 1$ if $D_{e,\text{open}} \le REW$ else $\dfrac{TEW - D_{e,\text{open}}}{TEW - REW}$, and surface depletion carried via FAO-56 eq. 77: $D_e = \min(TEW,\ \max(0,\ D_{e,\text{open}} - R_{\text{eff}} - I_{\text{applied}}/f_w) + E/f_{ew})$) are worked out separately, giving $ET_c = ET_0 \cdot \min(K_s\,K_{cb}\,HM + K_e,\ K_{c,\max})$. Heat multiplier $HM = \max(0,\ 1 + \alpha_{\text{heat}}\max(0,\ T_{\max}-T_{\text{thresh}}) + \alpha_{\text{exp}}(\text{ExposureIndex}-1))$ applies to transpiration only. Stress $K_s = \operatorname{clamp}_{[0,1]}\!\left(\dfrac{TAW - D_r}{(1-p)\,TAW}\right)$ for $D_r > RAW = p \cdot TAW$ lowers use on dry soil.
- **Weather:** uses entered $ET_0$, else Hargreaves $ET_0 = \max\!\left(0,\ 0.0023\,R_a\left(\dfrac{T_{\max}+T_{\min}}{2}+17.8\right)\sqrt{T_{\max}-T_{\min}}\right)$ from min/max temperature and farm latitude (heat term skipped so heat is not counted twice). Canopy interception reduces effective rain.
- **Irrigation:** zone meter first, then logged events. A broken meter leaves the day incomplete instead of recording zero water. A zone running alone on a shared line gets the full line flow; zones running together split it by their share among those running. Without a start time the full flow counts only if no other zone used the line that day, else the fixed share.
- **Output:** tomorrow's recommended irrigation as millimetres and minutes per line ($\text{minutes} = \dfrac{I_{\text{rec}} \cdot \text{Area}}{Q_{\text{line}} \cdot \eta}$), leaching requirement ($LR = \dfrac{EC_w}{5\,EC_{e,\text{thresh}} - EC_w}$) for salty water, and a comparison with the soil moisture sensor.
- **Alerts:** `LOW_MOISTURE_WARN`, `CRITICAL_DEFICIT`, `SATURATION_RISK`, `SUSPECT_CLOG_OR_LEAK`, `MOISTURE_DROP_ANOMALY`, `ET0_HARGREAVES`, `KE_SINGLE_KC_FALLBACK`. Old version 1 alerts of a zone close on its first version 2 run.
- **Missing inputs:** nothing is filled with zero. Without canopy cover (`f_cover`) or line wetted fraction (`f_w`) the module falls back to single Kc and marks the result `estimated`.
- **API:** new fields `T_min`, RH and forecast ET0 on field readings; `POST /farms/{id}/irrigation-line-attributes`, `GET /farms/{id}/irrigation-lines/{lineId}/attributes`.
- **Clients:** web and phone show F2 alert labels in English and Bahasa Indonesia. They can enter minimum temperature, mean relative humidity and next-day forecast ET0 ([§2.62](#s-2-62)). Crop, soil and threshold values in `021` remain placeholders pending agronomist review.

</details>

<a id="s-2-41"></a>

#### 🟡 2.41 Salinity, Pipe and Pump Capacity Checks

Three daily checks: does salty soil need flushing, is a line clogged or leaking, and can the pumps and power carry the planned irrigation. They work with placeholder limits, and only their alerts are visible.

<details>
<summary>Technical detail</summary>

*First recorded as: Salinity and Hydraulics Checks (`022`-`024`, `flora.salinity@1`, `hydraulics.line@1`, `hydraulics.capacity@1`)*

> **Verified:** all nine important review findings are fixed and each has a test. The backend suite and the simulator end-to-end tests pass (24 December 2026).
- **Salinity (zone, daily):** soil tests are recorded (`POST /farms/{id}/soil-tests`); computes $LR = \dfrac{EC_w}{5\,EC_{e,\text{thresh}} - EC_w}$ (impossible when denominator $\le 0$ or $LR \ge 1$) and soil excess $= EC_e - EC_{e,\text{thresh}}$. When soil salinity is above the crop limit, `SALINITY_LEACHING_REQUIRED` says how much extra water flushes salt.
- **Line check (line, daily):** compares metered flow and pressure with expected values ($V_{\text{exp}} = Q_{\text{line}} \cdot t_{\text{run}}$, $V_{\text{act}} = \overline{Q}_{\text{metered}} \cdot t_{\text{metered}}$, $Q_{\text{ratio}} = \dfrac{V_{\text{act}}}{V_{\text{exp}}}$, $P_{\text{ratio}} = \dfrac{P_{\text{actual}}}{P_{\text{nominal}}}$). The full line flow is expected whenever at least one linked zone runs, however many run together. Low flow with high pressure raises `CLOGGED_LINE`; high flow with low pressure raises `PIPE_BURST_LEAK` (critical). It takes over the clog/leak check from water balance where the line meter covers the event.
- **Capacity check (farm, planned day):** adds up planned irrigation per time window (the full flow of every line in use) against pump flow and power supply limits ($\text{flow\_ratio} = \dfrac{\sum Q_{\text{lines}}}{\sum Q_{\max}}$, $\text{power\_ratio} = \dfrac{\sum P_{\text{pumps}}}{P_{\max}}$): `PUMP_CAPACITY_EXCEEDED`, `POWER_CAP_EXCEEDED`, `CAPACITY_UNCHECKED` (plan lacks data).
- **New records:** irrigation event start time, plan start time and duration, line nominal pressure, power supplies and their limits and loads.
- **Schedule:** runs nightly and again after late or back-dated data.
- **Limits:** advisory only; no screen or read endpoint for results, alerts only; thresholds are placeholders.

</details>

<a id="s-2-57"></a>

#### ✅ 2.57 Cancel an Irrigation Plan

A supervisor can cancel a wrong plan with a reason. The plan stays on record, and the warnings it caused are checked again.

<details>
<summary>Technical detail</summary>

*First recorded as: Cancel an Irrigation Plan (`033_irrigation_plan_cancel.sql`, `InputService.cancelPlan`)*

- **Why:** a wrong plan stayed `planned` for good, so its pump or power alert stayed until the day had passed.
- **Endpoint:** `POST /api/v1/farms/{farmId}/irrigation-plans/{planId}/cancel`, supervisor or higher, optional body `{"reason": "..."}` (up to 500 characters; blank is stored as empty). It returns the plan id.
- **Rules:** only `planned -> cancelled`. A second cancel, or a superseded plan, gets `409`. A plan of another farm, or an unknown id, gets `404`. Of two requests at the same time one gets `200` and the other `409`.
- **Kept:** the plan row is never deleted. `cancelled_by`, `cancelled_at` and `cancel_reason` say who, when and why.
- **Recalculation:** the status change and the jobs are saved in one transaction. `hydraulics.capacity` is queued for the plan's day, and for the next day when the plan ran past midnight. The check skips passed days, so for a passed day it is queued for today, which closes the old alerts. `water_balance` is queued only when that zone already has a run for the plan date.
- **Alerts that stay:** cancelling a plan does not clear `PUMP_CAPACITY_EXCEEDED` or `POWER_CAP_EXCEEDED` while another plan that day has no start time, because the day cannot be checked. The alert rule is unchanged.
- **Ignored after cancel:** the capacity check, the morning scheduler and the water balance read only `planned` rows. An irrigation event that names a cancelled plan gets `409`; no web or phone screen sends a plan id today.
- **Replacing a plan:** there is no edit or supersede endpoint; cancel it and create a new one.
- **Limits:** advisory only, nothing drives pumps or valves. Web and phone list and cancel upcoming plans ([§2.62](#s-2-62)). The database policy from `001` still lets a supervisor update `irrigation_plans` directly through Supabase, which would skip the recalculation.
- **Tests:** `IrrigationPlanCancelTest` (database and API, including two concurrent cancels), `PlanDaysTest`.

</details>

<a id="s-2-62"></a>

#### ✅ 2.62 Irrigation Schedule and Optional Weather Inputs

Plans can carry a line, start time and duration. Coming plans are listed on web and phone, and minimum temperature, humidity and forecast evaporation can be entered.

<details>
<summary>Technical detail</summary>

*First recorded as: F2 Irrigation Schedule and Optional Weather Inputs (web and phone)*

- **Plan entry:** supervisors can leave a plan unscheduled or enter a line linked to the selected zone, a farm-local start time and a duration together. The time is sent without a device time-zone conversion. Creating a plan on the phone still uses the offline queue. A plan never counts as applied water.
- **Upcoming plans:** open Field Setup > Irrigation plan on web or Field Ops > Upcoming irrigation plans on phone. The list shows zone, line, date, time and planned depth. The web also narrows the list to a selected zone. `GET /api/v1/farms/{farmId}/irrigation-plans?upcoming=true` returns only `planned` rows dated today or later in the farm's time zone, earliest date first. The unfiltered read retains history.
- **Cancellation:** supervisors confirm with a non-blank reason, up to 500 characters. Both clients use the existing audit and recalculation endpoint ([§2.57](#s-2-57)) and refresh the list after success. Phone viewing and cancellation require a connection.
- **Daily readings:** minimum air temperature, mean relative humidity and next-day forecast ET0 accept a measured or estimated value, including zero when valid. Untouched web fields and blank phone fields preserve existing data; on web, clearing an existing value explicitly marks it missing. The web API types include these reading groups, snapshot module version and closing surface depletion.
- **Verified pre-existing foundations:** F2 salinity and hydraulics engines and localized alerts already existed. F4 can reuse crop scouting's EC/pH/DO observations and the fertilizer and soil-test APIs; F5 can reuse herd, weighing and feed logging and inventory; F6 can reuse cold-room setup and sensor history; F7 can reuse fertilizer cost and nutrient records. Those inputs do not implement the F4–F7 calculation modules.
- **Validation:** focused web and Flutter tests passed, as did the changed web entrypoints' type check and Flutter analysis. The API integration test for the upcoming filter needs the seeded scratch database; live end-to-end behavior has not been verified.

</details>

<a id="s-2-66"></a>

#### ✅ 2.66 Network Alerts, Events, Company Settings and Trace Drawer

Links between calculations and the rest: alerts drawn on the water network, a list of events other parts can react to, settings per company, fewer needless sensor results, and a drawer that shows how a number came about.

<details>
<summary>Technical detail</summary>

*First recorded as: Phase 3 Bridge Infrastructure (`028_phase3_bridge_infra.sql`)*

Advisory only: nothing here controls a pump or valve. Nothing stored is deleted or compacted.

**Hydraulic links and alerts on the network**
- A pump, manifold, water source or zone can be linked to at most one hydraulic node per farm (partial unique index on `hydraulic_nodes (farm_id, linked_table, linked_id)`). `hydraulic_edges.linked_irrigation_line_id` stays non-unique: one line spans several edges. The migration backfills unlinked rows only from exact entity codes and the line link tables, never from geometry.
- `GET /api/v1/farms/{farmId}/gis/hydraulics/network` returns live (`OPEN`/`ACKNOWLEDGED`) alerts on each node and edge (`HydraulicAlertProjector`). `CLOGGED_LINE`, `PIPE_BURST_LEAK` and `SUSPECT_CLOG_OR_LEAK` go to the edges of their line and the zone intakes reached (a zone's own suspicion marks that zone only). `PUMP_CAPACITY_EXCEEDED` goes to the pumps it names; `POWER_CAP_EXCEEDED` names a supply, so its pumps are looked up from `pump_power_versions`.
- Web: the Irrigation Network panel lists "Active alerts", and the map draws affected edges and nodes in the severity colour while the panel is open (EN/ID).

**Domain events outbox (`backend/.../events/`)**
- `DomainEventPublisher` appends to `domain_events_outbox` inside the caller's transaction (it refuses to run without one). The same event type and aggregate id is stored once (`idempotency_key`).
- `OutboxDispatcher` runs every 15 s (`bumi.outbox.enabled`), takes up to 100 due rows with `FOR UPDATE SKIP LOCKED`, and delivers each in its own savepoint. `domain_event_consumptions (event_id, consumer_key)` stops a consumer running twice. A failure backs off 30 s, doubling, and after 5 attempts the row is `failed` with `last_error`.
- Events: `FERTILIZER_CREDIT_POSTED`, `INVENTORY_ISSUED` (one per ledger row), `HARVEST_RECORDED`, `LIVESTOCK_EVENT_RECORDED` (every insert path). Consumers: `audit.log` for every event, and the pen checks ([§2.68](#s-2-68)) for herd events.
- Both tables are backend only: row level security on, no policy. Events flow forward only; a consumer must never trigger an upstream calculation.
- The scheduler pool is now 15 threads, one per scheduled job.

**Intraday telemetry write skipping**
- A 15-minute job for `telemetry.health` or `telemetry.dewpoint` on the current day stores no run, input refs or result when the latest accepted result of the day (same calc config) is unchanged and the alert plan would open, resolve, re-open or re-grade nothing. The job is `done` with `run_id` null.
- Ignored when comparing: `evaluatedAt`, `minutesSinceLastSeen`, `lastReceivedAt`, `provenance.closedHoursUntil`, `provenance.batteryWindow`, `provenance.featureIds`; `batteryRunwayDays` is compared in whole days.
- Always stored: the first run of a day, closed days, requested (non-job) runs, any change, any alert transition. Incomplete results are never latest-accepted, so they are stored every tick.
- Live alerts keep a current message ("no telemetry for N min"), but `occurrence_count` now counts stored runs, not ticks.
- Device health treats a later skipped job as confirming the stored battery result, so it does not expire after one hour.

**Organization calc configs**
- `ConfigResolver.resolve(module, date, organizationId)` (and `resolveForFarm`): latest `effective_from` on or before the date wins; on the same date the organization's row beats the global one; then the higher version. A newer global default therefore replaces an older override. Version numbers are unique per organization scope.
- A config naming a module version the build does not have returns `409` with code `UNREGISTERED_MODULE_VERSION`; a calc job is `failed` on the first attempt.

**Trace drawer**
- `GET /api/v1/farms/{farmId}/calculations/runs/{runId}` (`field_operator` and up; another farm's run answers `403`): module, version, subject, date, status, outputs, flags, completeness, trace version, trace steps and input refs, for water balance snapshots and for every other module's results.
- Web: `TraceDrawer` opens over the current screen from the water value in Dashboard and Zones, and from the water status in the Digital Twin and Flora tables. Zone summaries carry `latestRunId`; twin and flora zones carry `runId`.

</details>

---

<a id="s-2-97"></a>

#### ✅ 2.97 January Safety (Water Balance v1 Pin, Unconfirmed Labels & Hardening)

Prevents unconfirmed `water_balance@2` defaults from activating automatically on 1 January 2027, flags results backed by unconfirmed placeholder values across server/web/phone, closes direct database writes for irrigation plans and farm membership scopes, and validates/isolates farm time zones across scheduled jobs and telemetry aggregation.

<details>
<summary>Technical detail</summary>

*Branch: `feat/january-safety` · Migration: `053_january_safety.sql`*

- **Placeholder detection (`053_january_safety.sql`):**
  - Added stored generated column `is_placeholder boolean not null generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored` to `calc_config_versions`, `crop_profile_versions`, `soil_profile_versions`, `crop_water_param_versions`, and `soil_water_param_versions`. Generated columns do not trigger the append-only immutability triggers.
  - A confirmed setting/parameter is simply a new version row whose `notes` do not contain `placeholder` or `pending` (case-insensitive).
- **Water balance v1 pin (A1):**
  - Added SQL helper `pin_water_balance_v1(p_org uuid)` (execute revoked from `public` and `authenticated`). It inserts an org-scoped `calc_config_versions` row for `water_balance` dated `2027-01-01` with `module_version = 1`, copying the org's own v1 config in force on `2026-12-31` (or the global v1 config if none), only when the org does not already have a row on `2027-01-01`.
  - Runs once for all existing organizations during migration `053`. Newly onboarded companies created through `CompanyService.redeem` (setup wizard `054`) also call `pin_water_balance_v1(orgId)` until v2 is confirmed.
  - **How to switch to `water_balance@2` later:** insert one new **global** `calc_config_versions` row for `water_balance` with `module_version = 2`, a later `effective_from` date, confirmed JSON config values, and `notes` without `placeholder`/`pending`. Per `ConfigResolver` precedence (§2.66), the newer global row automatically supersedes all earlier org-level pins.
- **Direct-write hardening (S1, S2):**
  - **S1:** Dropped RLS write policies `irrigation_plans_ins`, `irrigation_plans_upd`, and `irrigation_plans_del` on `irrigation_plans`; kept `irrigation_plans_sel`. The API is now the sole writer for irrigation plans. (Note: when `BUMI_DB_RLS_ROLE` is enabled under S4, the API role must gain explicit write access.)
  - **S2:** Replaced `farmm_write` on `farm_memberships` so `using` and `with check` require `exists (select 1 from farms f where f.id = farm_id and auth_has_org_role(f.organization_id, 'owner'))`. Farm managers can no longer widen their own `scopes` directly.
- **Farm time zone validation & job isolation (R1):**
  - **Database:** Pre-flight `do` block fails migration with errcode `23514` listing offending farm codes if any stored timezone is invalid. Trigger `trg_farms_timezone` (`check_farm_timezone()`) runs `before insert or update of timezone on farms` and allows only `'UTC'` or names matching `^[A-Z][A-Za-z_]+/` that exist in `pg_timezone_names`.
  - **Schedulers:** `NightlyScheduler`, `FieldModuleScheduler`, `FaunaScheduler` (added `@Slf4j`), and `TelemetryAnalyticsScheduler` isolate each farm in a private `tickFarm(...)` helper wrapped in `try/catch (RuntimeException)` with `log.error(...)`, matching `WeatherSyncWorker.eachFarm`.
  - **Aggregation:** `AggregationService.zones()` filters to farms whose timezone exists in `pg_timezone_names` and passes `ZoneId.of(...)`, logging invalid farms. `closedHours()` and `requests()` skip invalid farms (tracking `skipped` in `requests()` so skipped rows do not spin the chunk loop until the 60 s time budget expires). `lateTargets()` filters with `and f.id = any(?)` so Postgres never runs `date_trunc('day', r.ts, f.timezone)` on an invalid row.
  - **Backfilling after fixing a timezone:** because watermarks keep advancing while a farm is skipped, correct the farm's `timezone` and then insert rows into `aggregation_requests (farm_id, subject_type, subject_id, from_ts, to_ts)` for the missed period so the aggregator recomputes those hours and closed days.
- **Unconfirmed values API & UI (A1):**
  - `UnconfirmedValuesService`:
    - `run(UUID runId)`: true when `calculation_runs.calc_config_version_id` or any `run_input_refs` entry of type `calc_config_version`, `crop_profile_version`, `soil_profile_version`, `crop_water_param_version`, or `soil_water_param_version` points to a row with `is_placeholder = true`.
    - `modules(UUID farmId, LocalDate date)` / `modulesToday(UUID farmId)`: selects each module's active `calc_config_versions` row using `ConfigResolver` precedence and returns sorted module keys with `is_placeholder = true`; also includes `water_balance` when an active batch on the farm uses a placeholder `crop_profile_versions` row.
  - `RunDetailDto` gained `boolean unconfirmedValues` (last field), wired in `QueryService.runDetail`.
  - Added `GET /api/v1/farms/{farmId}/unconfirmed-modules` (`FIELD_OPERATOR` and up, farm membership checked without restricting to one domain scope so Dashboard, Zone Workspace, Herd, Sensors, and Alerts can all call it).
  - Web: added `<UnconfirmedNotice farmIds={...} prefixes={...} locale={...} />` (`frontend/src/components/UnconfirmedNotice.tsx`) and `showsUnconfirmed(...)`, fetching per farm id with `Promise.allSettled` (fails silently, ignores stale responses). Mounted on `Dashboard` (`['water_balance', 'flora.']`), `ZoneWorkspace` `Snapshots` tab (`['water_balance', 'flora.']` — avoids duplicate notice on the Alerts tab), `HerdIntelligence` (`['fauna.']`), `SensorsPage` (`['telemetry.']`), `AlertsPanel` (`null`), and `OperationsPages.AlertsPage` (`null`). `TraceDrawer` shows `unconfirmed.trace` when `run.unconfirmedValues` is true. Strings added to `frontend/src/i18n/{en,id}.ts`.
  - Mobile: `ApiClient.unconfirmedModules(farmId)` fetches `GET /api/v1/farms/{farmId}/unconfirmed-modules` during `SessionController.refreshActiveFarmOnline` and `FieldWorkController.sync`, caching the list per farm in `app_settings` (`unconfirmed:$farmId`) and surfacing it via `SessionState.unconfirmedModules` / `hasUnconfirmedValues`. `AlertsScreen` shows the localized `alertsUnconfirmedNote` warning `AppCard` (`mobile/lib/l10n/app_{en,id}.arb`) when unconfirmed modules are present or before the farm has been fetched (safe offline default), and hides it once `/unconfirmed-modules` returns `[]`. Restored `material_ui`'s `GlobalMaterialLocalizations.delegates` in `mobile/lib/l10n/app_localizations.dart` after `flutter gen-l10n`.
- **Tests & verification:**
  - `JanuarySafetySchemaTest` (15), `EquipmentApiTest.serviceInterval_canBeCleared` (8), `TriggersTest` (7), `AggregationTest` (25), `UnconfirmedValuesServiceTest` (5), `ApiFlowTest` (32, including `http_unconfirmedModules` and `@Transactional` `cutover_pinnedCompanyStaysOnV1AcrossNewYear`), frontend Vitest (232) + `tsc -b`, mobile `alerts_look_test.dart` (6) + `alerts_role_widget_test.dart`, `overhaul_ui_test.dart`, `phone_safety_test.dart`, `review_fixes_test.dart`.

</details>

---

<a id="area-d"></a>

### 🚨 Alerts

One alert per problem, from opened to closed, with a record of who did what.

<a id="s-2-6"></a>

#### ✅ 2.6 Alert Lifecycle

An alert is open, acknowledged or resolved. The same problem never opens a second one; it raises the count and can become more severe. Alerts from a calculation close by themselves when the problem is gone.

<details>
<summary>Technical detail</summary>

*First recorded as: Alert Lifecycle & Audited Transitions*

- **Tables:** `anomaly_alerts` (`OPEN -> ACKNOWLEDGED -> RESOLVED`) with partial unique index `ux_alerts_live` on `dedup_key = zone_id || ':' || code` (`where status in ('OPEN', 'ACKNOWLEDGED')`), and append-only `alert_transitions`.
- **DB-Enforced State Machine:** `apply_alert_transition()` trigger validates every move on insert into `alert_transitions` and atomically updates `anomaly_alerts.status` and `resolved_at`. Only `actor_type = 'system'` may reopen `ACKNOWLEDGED -> OPEN`.
- **Pure Diff Engine (`AlertLifecycle.java`) & `AlertService.java`:**
  - Accepted/incomplete runs upsert active alerts, bump `occurrence_count`/`last_seen_date`, escalate severity (reopening acknowledged alerts as system), and auto-resolve only alerts opened by a run (`opened_by_run_id IS NOT NULL`). System alerts (such as `RECALC_WINDOW_EXCEEDED`) stay open until a supervisor resolves them.
  - Alert dates use farm-local timezone.
- **Endpoints:**
  - `GET /api/v1/farms/{farmId}/alerts?zoneId=&includeResolved=` (`field_operator+`)
  - `POST /api/v1/farms/{farmId}/alerts/{id}/acknowledge` (`supervisor+`)
  - `POST /api/v1/farms/{farmId}/alerts/{id}/resolve` (`supervisor+`)

</details>

<a id="s-2-37"></a>

#### ✅ 2.37 Alert History Popup

A popup shows the life of an alert: each step, who made it, when and why.

<details>
<summary>Technical detail</summary>

*First recorded as: Alert History Popup (web, `AlertHistory.tsx`, `AlertsPanel.tsx`)*

Each row of a zone's Alerts table has a **History** button that opens a popup with the alert's audit trail, so a supervisor can see who acknowledged or resolved it, when and why.
- **Content:** oldest first. Each entry shows the old and new status, the local date and time, the actor and the reason (when the server recorded one; reason text is shown as stored, not translated).
- **Actor:** the API returns only a user id, so the popup shows `You`, `System` (no user id) or `User <first 8 characters of the id>`. Real names need a backend change.
- **States:** loading, empty and error. Close with the button or Escape.
- **Languages:** English and Bahasa Indonesia (`alerts.history*` and `alerts.actor*` keys).
- **Data:** existing `GET /api/v1/farms/{farmId}/alerts/{id}/transitions`; no backend change.

</details>

<a id="s-2-55"></a>

#### ✅ 2.55 Alert Wording in Two Languages

Every alert has a title and a sentence in both languages, built from the stored code and figures, so old alerts are translated too.

<details>
<summary>Technical detail</summary>

*First recorded as: Alert Wording and Server Text in Indonesian*

- **Every alert code** (28) has a title and a message in English and Indonesian on web and phone.
- **Codes plus values:** the server already stored each alert's `code` and the numbers behind it (`details`). The apps build the sentence from those, so no server or database change was needed, and old alerts are translated too.
- **Fallback:** an unknown code, or an alert missing a value, shows the server's English sentence.
- **Device and line alerts** name the device or line. Line faults show flow and pressure as a share of the expected value. Capacity alerts name the worst pump group or power supply.
- **Trace notes (web):** the calculation trace's "skipped: ..." reasons and system history reasons ("raised by run") are translated by `frontend/src/lib/traceNotes.ts`. A note not in the list stays English.
- **Not translated:** error messages returned by the API when a request is refused.
- **Code:** web `frontend/src/lib/alertText.ts` with `alertMsg.*` keys; phone `mobile/lib/features/alerts/alert_text.dart` with `alertMsg*` / `alertTitle*` keys.
- **Adding a new alert code:** add its title and message to both languages on both apps, and map its values in the two files above.

</details>

---

<a id="area-e"></a>

### 📡 Sensors, Devices & Trackers

From a device in the field to a chart, a warning or a point on the map. There are no real devices yet: everything was tried with the built-in simulator.

<a id="s-2-7"></a>

#### ✅ 2.7 Devices, Ingest and Sensor Summaries

Devices are registered, get a secret key and are attached to a place for a period. The server checks each reading, keeps the raw value, and marks bad ones as missing instead of throwing them away. Summaries per hour and day follow.

<details>
<summary>Technical detail</summary>

*First recorded as: IoT Device Registry, Ingestion & Telemetry Aggregation (F1)*

> **Update:** `cold_room`, `tank`, `herd_pen` and `warehouse` attachments are now accepted. Any sentence below that says they are rejected is history.

- **Versioned Device Types (`003_iot.sql`):** `device_types` and immutable `device_type_versions` seeded with:
  - `WEATHER_STATION` (`sample_interval_s: 300`, `stale_after_min: 30`): `temp_c`, `rh_pct`, `rain_mm`, `leaf_wetness_pct` (`time_above` threshold `50`), `battery_v` (`interval_s: 3600`).
  - `SOIL_PROBE` (`sample_interval_s: 900`, `stale_after_min: 60`): `soil_moisture_mm`, `soil_ec_ds_m`, `battery_v` (`interval_s: 3600`).
  - `FLOW_METER` (`sample_interval_s: 60`, `stale_after_min: 15`): `flow_l_min`, `volume_l`, `pressure_kpa`, `battery_v` (`interval_s: 3600`).
- **Devices & Time-Bound Attachments (`DeviceController.java`, `DeviceService.java`, `DeviceKeys.java`):**
  - `devices`: farm-scoped, unique `serial`, `status` (`active | retired`), `is_simulated`, SHA-256 hex `key_hash`, `key_rotated_at`.
  - `device_attachments`: non-overlapping `tstzrange` (`exclude using gist (device_id with =, valid_during with &&)`). Supports `zone`, `irrigation_line` (with optional `meter_role`: `line_meter | zone_meter`), and `pump`. Targets `cold_room`, `tank`, and `herd_pen` are allowed by schema check but rejected with 400 (`"attachment target not available yet"`) until F5/F6/M4/M10.
  - Endpoints: `GET /api/v1/farms/{farmId}/devices` (`field_operator+`, returns `lastSeenAt` from `max(received_at)` and `lastBatteryV`), `POST /farms/{farmId}/devices`, `POST .../devices/{id}/rotate-key`, `POST .../devices/{id}/attachments`, `POST .../devices/{id}/retire` (`manager+`).
  - The device list is one SQL query with lateral joins (type code, last seen, latest measured `battery_v`, current attachment and its target name), so its cost no longer grows with the number of devices (see [§2.22](#s-2-22)).
  - "Current attachment" means the attachment valid right now (`valid_during @> now()`); a planned future move is not shown as current until it starts.
  - Retiring a device closes every attachment still open past "now" and empties attachments that had not started yet, so a retired device never keeps a live or planned target.
  - Back-dated attachment changes (`from < last_hour_end`) insert rows into `aggregation_requests` so both old and new subjects are re-aggregated.
- **Ingestion API (`POST /api/v1/ingest`, `iot/ingest/`):**
  - `IngestBodyLimitFilter` caps request body at **2 MiB** (413 on overflow, both `Content-Length` and chunked).
  - `IngestAuthInterceptor` / `DeviceAuthService` validates `X-Device-Serial` and `X-Device-Key` (hashed, active device) **before** JSON body parsing.
  - `IngestService` (`@Transactional(timeout = 30)`, max `1000` readings/batch from `telemetry_aggregation` config):
    - Idempotent on `(device_id, channel, ts, seq)` (`seq` defaults to `0`). Rows are written with multi-row inserts, 500 rows per statement ([§2.50](#s-2-50)).
    - Rejected and **not stored**: `device_mismatch`, `unknown_channel`, `missing_timestamp`.
    - Stored in append-only `telemetry_readings` with `quality = 'missing'`, `value = null`, `raw_value` preserved, `reject_reason` set, and listed in `rejected`: `null_value`, `unit_mismatch`, `out_of_range`, `future_timestamp` (> 5 min skew).
    - Units are compared after Unicode NFC normalisation of both sides, so the same unit written in composed or decomposed form (e.g. `°C`) is not a `unit_mismatch`. The stored `unit` is still the sender's original string.
    - Sets `source` from device (`simulated` or `iot_sensor`).
    - Returns `{ accepted, duplicates, rejected: [{ index, reason }] }`. Resent stored-missing readings increment `duplicates` and remain listed in `rejected`.
- **Telemetry Aggregation (`AggregationService.java`, `FeatureMath.java`):**
  - Runs every 5 min (`PT5M`, own scheduler thread), locking singleton `aggregation_state` (`id = 1 FOR UPDATE`).
  - Processes closed UTC hours and closed farm-local days in **72-hour transactional chunks** (`MAX_CHUNK = PT72H`) until caught up or `bumi.aggregation.time-budget` (`PT60S`) is spent.
  - **Late-data pass first, every run (see [§2.24](#s-2-24)):** before catching up, each run re-checks readings received since the `last_received_at` bookmark (minus a **2-minute overlap**, `OVERLAP = PT2M`, longer than the 30 s ingest timeout) and recomputes every already-closed hour/day they touch, even while catch-up is still behind. It walks readings in `(received_at, id)` order in bounded slices, one transaction per slice, and moves the bookmark forward after each committed slice, so no run repeats finished work.
  - Drains `aggregation_requests` (from back-dated attachment changes), writing `missing` revisions if a channel no longer has attached devices.
  - Computes `min`, `max`, `mean`, `sum`, `time_above_min`, `sample_count`, `expected_count` (using per-channel `interval_s` when set, else device type `sample_interval_s`), `completeness`, and `device_ids` lineage. Features below `min_completeness` (`0.8`) are marked `quality = 'missing'`.
  - Appends revisioned rows to `telemetry_features` (immutable except `is_current: true -> false`, unique index scoped by `farm_id`) only when values change; enqueues `late_data` jobs for modules consuming changed daily channels via `ModuleRegistry.consumersOf(channel)`.

</details>

<a id="s-2-24"></a>

#### ✅ 2.24 Late Sensor Data

Readings that arrive after an hour or day was closed still correct the summary, within minutes.

<details>
<summary>Technical detail</summary>

*First recorded as: Telemetry Late-Data Catch-Up Fix (commits `02a6b31`, `819aef5`)*

Fixes a gap seen in a live simulator run: if the aggregation job closed an hour or day **before** its readings arrived (for example the backend starts, then a past week is backfilled), those periods stayed `missing` until the chunked catch-up reached "now" — hours with a long backlog.

- **Late-data pass runs first, every run:** before chunk catch-up, `AggregationService.runOnce` re-checks readings received since the `last_received_at` bookmark minus the 2-minute overlap, finds the closed hours and farm-local days they touch (only periods already processed, i.e. ending at or before `last_hour_end`; later periods are built by the normal chunks), and recomputes them with the usual rules (new revision only when values change; changed daily features enqueue `late_data` jobs).
- **Progress in slices (no stall):** readings are walked in `(received_at, id)` order, one bounded slice per transaction. After each committed slice the bookmark moves to that slice's end — but only while the slice end is at least 2 minutes older than the moment the pass started, so a still-committing ingest (30 s timeout) can never be skipped. Readings that share one `received_at` (one ingest batch) are never split across slices. Each run continues where the last one stopped, so a backlog larger than one run's 60 s budget converges over several runs instead of repeating the same work forever. Memory is bounded to one slice.
- **Failure isolation:** if the late pass fails, the error is logged, the bookmark stays at the last committed slice, and the normal chunk catch-up still runs.
- **No migration:** reuses `aggregation_state.last_received_at`.
- **Verified live:** with the backend started first and March 1–9 already closed with no readings, a 7-day simulator backfill (40 152 readings) was corrected to `measured` for zone `Z-CORN-01` and line `L-A` within about 1.5 minutes, while catch-up was still at March 15.
- **Tests (`AggregationTest`):** late readings for an already-closed period fixed on the next run while still catching up; null bookmark with existing history advances slice by slice and converges; a backlog bigger than one run's budget converges with no slice redone; one ingest batch larger than a slice is never split; a failing slice keeps earlier slices and chunks still run.
- **Known limits:** on a brand-new install the pass walks every reading once with nothing to recompute; there is no `(received_at, id)` index yet; the "latest 2 minutes" branch is checked by reasoning, not by a test.

</details>

<a id="s-2-8"></a>

#### ✅ 2.8 Device Simulator and CSV Replay

A program that behaves like real devices: weather, soil, tanks, cold rooms, pens and more, including faults such as a flat battery or a burst pipe.

<details>
<summary>Technical detail</summary>

*First recorded as: Standalone IoT Device Simulator & CSV Replay (`simulator/`)*

> **Update:** tanks, cold rooms and other sensors now have web and phone screens ([§2.45](#s-2-45)).

- Plain Java CLI (`SimulatorMain.java`) with **zero Spring or database dependencies** — communicates strictly via HTTP `POST /api/v1/ingest` using device keys (`HttpIngestSink.java`).
- Flags: `--scenario=<classpath or file>`, `--ingest-url=<url>` (default `http://localhost:8080/api/v1/ingest`), `--mode=fast|realtime|live`, `--replay=<csv>` (`CsvReplay.java`), and for live mode `--backfill-days`, `--fault-rate`.
- Exit codes: `0` all accepted, `1` any rejected (including stored as missing), `2` usage or endpoint error (also a missing/unreadable `--replay` file or a malformed scenario path, reported as a clean message instead of a stack trace), `3` any duplicates (takes precedence over `1`).
- Reading `seq` is the index among readings sharing the same `(channel, ts)`, so re-running a scenario hits the ingest idempotency key and reports duplicates (exit `3`) instead of doubling data. Reset the scratch DB (`bash scripts/scratch-db.sh`) between scenario runs.
- Batches up to 500 readings per device in `deliverAt` order.
- Deterministic physics-plausible generators (`WeatherGenerator`, `SoilProbeGenerator` coupled to rain, `FlowMeterGenerator` with scheduled windows and clog/burst faults).
- 8 built-in YAML scenarios in `backend/src/main/resources/sim/scenarios/`: `normal_week`, `heatwave`, `clogged_line`, `pipe_burst`, `battery_drain`, `sensor_silent`, `sensor_bias`, `late_data`.

##### Farm engine and live mode (`simulator/farm/`)
- **16 device types** (`018_iot_devices.sql` + `sim/types/<CODE>.yaml`; `DeviceTypeFilesTest` keeps the two equal): weather station, soil probe, flow meter, rain gauge, water quality, pump monitor, tank level, water meter, cold room, silo, pen climate, animal scale, wind, sunlight, fuel tank, egg counter. All sensors only read; nothing is controlled.
- **Where they sit:** zones, irrigation lines, pumps, and the new `tanks` (`contents` water or fuel) and `cold_rooms` records, livestock pens and inventory warehouses (new attachment target `warehouse`). `DeviceService.attach` checks every target belongs to the farm; `meterRole` stays limited to zones and lines. There is no screen or API to manage tanks and cold rooms yet.
- **Three layers:** a shared `World` (sun, wind, temperature, humidity, rain, pump schedule; pure in seed and time), sensors (own code for linked ones, a YAML recipe for the others, so a simple new sensor is a type row plus a recipe file), and `VirtualDevice` (send interval, battery that drains, dies and is replaced a day later, lost connection with later delivery, stuck/spike/drift/silence faults).
- **Linked behaviour:** rain wets soil and fills the water tank; the pump raises line flow and pump power and drains the tank; outside heat warms pens and silo; an open cold room door warms the room.
- **Separate rain channel:** rain gauges send `gauge_rain_mm`, not `rain_mm`, so a zone with a weather station is not counted twice (aggregation merges by channel name).
- **Scenarios with `engine: farm`** use this engine (`full_farm.yaml` lists every dev device); the 8 older scenarios are unchanged.
- **Live mode** (`LiveRunner`): timestamps are now, aligned to each device's interval, so a restart creates no duplicate rows. While the backend is unreachable readings are kept (20 000 per device) and sent later; a refused key stops that device only.
- **Dev seed** `011_iot_devices_seed.sql` (never production; applied by `scratch-db.sh` only with `BUMI_SIM_FARM=1`): tanks, cold rooms, a warehouse and the devices, attached from 30 days before seeding.

</details>

<a id="s-2-25"></a>

#### ✅ 2.25 Sensor Trust: Health, Dew Point and Bias

Tells whether the sensors themselves can be trusted: silent devices, batteries about to run out, risk of condensation, and soil probes that drift from the model.

<details>
<summary>Technical detail</summary>

*First recorded as: F3 Telemetry Analytics (`015_telemetry_analytics.sql`, `engine/modules/telemetry/`, `TelemetryAnalyticsService`)*

Three advisory calculation modules that turn raw sensor data into device-health and sensor-trust signals. They are the first modules to write the generic `calculation_results` table and the first that are not `water_balance`. Results and alerts show in the alert screens; device health also has its own web screen ([§2.31](#s-2-31)).

- **`telemetry.health@1` (subject: device):**
  - Runs for the farm-local "today" every 15 minutes for each active device.
  - **Stale:** minutes since the device's last received reading. `TELEMETRY_STALE` when that exceeds the device type's `stale_after_min`, or when the device has never sent anything.
  - **Battery runway:** least-squares straight line through the device's hourly `battery_v` readings over the last 7 days (slope in V/day, rounded to 1 µV/day). $\text{Runway days} = \dfrac{V_{\text{latest}} - V_{\min}}{\text{discharge rate}}$ ($V_{\min}$ = type `v_min`), counted from now, clamped at 0 once below `v_min`. Only when the battery is actually draining (slope < 0) and there are at least 24 points; otherwise runway is `null` (charging, flat or too little data is never shown as a number). `BATTERY_SERVICE_DUE` when runway < 14 days.
  - Alerts go on the zone the device is attached to **right now**, keyed per device (`zone:code:device`), so two devices on one zone never close each other's alerts. An unattached device gets a stored result but no alert. When a device moves zone, its alerts follow it.
- **`telemetry.dewpoint@1` (subject: zone with an air temperature + humidity sensor):**
  - Per hour of the day: Magnus dew point $T_d = \dfrac{c \cdot \gamma}{b - \gamma}$, $\gamma = \ln\left(\dfrac{RH}{100}\right) + \dfrac{b \cdot T}{c + T}$, $b = 17.62$, $c = 243.12$ °C, from the hour's mean temperature and mean RH.
  - `CONDENSATION_RISK` when an hour's **minimum** air temperature $T_{\min}$ satisfies $T_{\min} - T_d \le 1.0\ ^\circ\text{C}$. No leaf/surface temperature sensor exists, so minimum air temperature stands in for surface temperature (may under-warn on clear cold nights).
  - Outputs: hourly Td series, smallest depression, number of risk hours, hours skipped for missing data.
  - Runs for "today" every 15 minutes (partial day) and once for yesterday after 01:00 farm time (full day). **A partial-day run can raise or update an alert but never close it** — only a full closed day can show the risk has passed.
- **`telemetry.residual@1` (subject: zone with a soil moisture probe):**
  - For each of the last 7 days: $\text{residual} = \overline{\theta}_{\text{day}} - S_{\text{close}}$, where $\overline{\theta}_{\text{day}}$ is the daily mean soil moisture (`measured` quality only) and $S_{\text{close}}$ is that day's latest accepted water-balance closing storage.
  - Needs at least 5 paired days, else `incomplete` with no verdict.
  - `SENSOR_BIAS_SUSPECT` when $|\overline{r}| > 15$ mm **and** the bias is persistent: $|\overline{r}| > 3 \times \dfrac{s}{\sqrt{n}}$ ($\overline{r}$ = mean residual, $s$ = standard deviation). A noisy but unbiased sensor is not flagged.
  - Declared as depending on `water_balance`, so a water-balance recalculation (late data, edits) re-runs it. Zones without a soil probe are skipped and record nothing.
- **Stored results:** every run writes a `calculation_runs` row (subject device or zone, farm-local date, idempotency key, supersedes chain) and one `calculation_results` row with outputs, flags, completeness and a Trace v2 trace. Input provenance is kept in `outputs.provenance`. The database keeps exactly one latest accepted result per module/subject/period.
- **Alert safety rules:**
  - A telemetry run only touches its own module's alerts, for its own subject, and only codes it actually evaluated (e.g. a run that skipped the battery fit cannot close a battery alert).
  - A run for an older day never updates, closes, re-opens or duplicates an alert last seen on a newer day, and does not override a code already decided by a newer fully closed day. Re-runs keep acknowledgements (the occurrence count goes up instead of a new alert opening).
  - Water-balance runs were changed to only supersede and auto-resolve `water_balance` runs/alerts, so they can no longer close telemetry alerts (and vice versa). Shared alert-writing code moved to `AlertPlanApplier`.
- **Scheduling (`TelemetryAnalyticsScheduler`, every 15 min, off when `bumi.jobs.enabled=false`):** enqueues health for active devices (today), dewpoint for zones with temp + RH sensors attached now (today), and after 01:00 farm time the closed-day dewpoint and residual jobs for yesterday — once per zone and day, counting only jobs queued after that day ended. New job reason `scheduled`. `JobWorker` now dispatches by module key (`water_balance` → `RunService`, `telemetry.*` → `TelemetryAnalyticsService`).
- **Config (migration `015`):** `telemetry.health` (`battery_window_days` 7, `battery_min_points` 24, `battery_service_days` 14), `telemetry.dewpoint` (`magnus_b`, `magnus_c`, `condensation_margin_c` 1.0, `min_valid_hours` 1), `telemetry.residual` (`window_days` 7, `min_days` 5, `bias_mm` 15, `persistence_k` 3). **Placeholder defaults — need agronomy / hardware review.** `stale_after_min` and `v_min` come from the device type.
- **Tests:** `TelemetryModulesGoldenTest` (22: Magnus reference 20 °C / 50 % → Td ≈ 9.26 °C, risk margin, discharge fit and runway, charging/flat/too-few points → no runway, bias vs noise, < 5 days incomplete, no NaN/Infinity), `TelemetryAnalyticsServiceTest` (20 DB tests: stale raised then auto-resolved, battery due, unattached device, two devices per zone, device moved/detached, dewpoint and residual end-to-end, older-vs-newer day in both orders, partial day never resolves, acknowledgement kept on re-run, water/telemetry isolation both ways, JobWorker dispatch, scheduler exact job counts). Full backend suite (excluding e2e): **368 run, 0 failures**.
- **Known limits:** health and today's dewpoint re-run every 15 minutes, about 96 stored rows per device/zone per day (no retention yet); `ConfigResolver` ignores organization-specific configs (pre-existing, affects water balance too); whole-hour UTC offsets assumed for farm-local day bounds.

</details>

<a id="s-2-31"></a>

#### ✅ 2.31 Device Health Screen

The web Devices page puts what needs attention on top and shows how many days each battery has left. Unknown is never shown as zero.

<details>
<summary>Technical detail</summary>

*First recorded as: Device Health Screen (web, `DeviceHealthService`, `DevicesPanel.tsx`)*

The web Devices page now shows what the F3 health calculation ([§2.25](#s-2-25)) finds, so a manager can see which devices need attention without waiting for an alert.

- **API:** `GET /api/v1/farms/{farmId}/devices/health` (`field_operator+`, farm-scoped). Returns every non-retired device with its attachment, last seen, last battery voltage, health status and the last 7 days of battery readings (hourly average of measured `battery_v`). The number of queries does not grow with the number of devices, and only the latest health result per device is read.
- **Columns:** serial, type, attached to, last seen, battery volts, days left, a 7-day battery line and status badges (needs battery service, gone quiet, simulated).
- **Order:** needs battery service first, then gone quiet, then fewest days left; unknown days last; ties by serial.
- **"Gone quiet" is worked out on every page load** from last seen and the device type's `stale_after_min`, so it stays correct even if the background health job stops.
- **Days left is only shown when checked within the last hour.** Older results show "—" with a "not checked since" note; an existing "needs battery service" badge stays. Unknown values are never shown as 0.
- One farm failing to load does not blank the other farms; each shows its own loading and error state. All text is in English and Bahasa Indonesia.
- **Known limits:** not yet checked in a real browser; no mobile version; after a long silence a new result can drop the service badge (the gone-quiet badge still shows).

</details>

<a id="s-2-45"></a>

#### ✅ 2.45 Sensor Screens

Live cards for fields, lines, tanks, cold rooms, pens, warehouses and pumps, with colour, words and charts, on web and phone.

<details>
<summary>Technical detail</summary>

*First recorded as: Sensor Screens (IoT simulator part 2)*

The **Sensors** page shows what each place measures now and how it has been, so staff can spot a low tank or a warm cold room without reading a database.
- **Places:** every tank and cold room (also those with no sensor yet), plus each pen, warehouse, pump, field and water line that has a sensor attached. Follows the farm filter; refreshes every 60 s, and keeps the last values with a notice if a refresh fails.
- **Cards:** grouped by place type, worst first. Level is shown in words as well as colour. Rain, water volume and eggs show the total for today in the farm's time zone; door and pump show open/closed and on/off. A reading older than the sensor type's limit is greyed with its age and gets no level. With two sensors on one place, the fresh reading with the worst level is shown. A place is never "OK" while a watched value is silent (it shows "No recent data"), and values that could not be refreshed for 3 minutes lose their colour and show their age.
- **Warning limits** are fixed in `iot/SensorLimits.java` (tank below 30/15 %, cold room above 6/8 °C or door open, pen, warehouse and pump limits as in the design doc). Fields and water lines have no colour. No notifications or stored alerts.
- **Charts:** 24 h and 7 days by the hour, 30 days by the day, from `telemetry_features`; a missing period is a gap, never zero.
- **Setup:** managers add and edit tanks and cold rooms on the same page (no deleting; code and tank contents are fixed). The Devices screen can attach a sensor to a field, water line, tank, cold room, pen, warehouse or pump.
- **API:** `GET /farms/{farmId}/sensors` and `.../sensors/{targetType}/{targetId}/history`, `GET/POST/PATCH .../tanks` and `.../cold-rooms`, read-only `GET .../pumps` (the only route allowed to name a pump; nothing commands one).
- **Phone:** a Sensors button on Home opens the same cards, view only (places are set up on the web). Refreshes every 60 s, on pull and when the app comes back to the front. Offline it shows the last saved list with its save time; values older than 3 minutes lose their colour and totals stop saying "today". Losing farm access deletes the saved list. Tapping a card opens one chart per value (24 h, 7 days, 30 days): line for measurements, bars for totals and on/off minutes. Charts need a connection. English and Indonesian.
- **Recent hours first:** after a long pause, or on a fresh demo farm whose devices were attached months ago, the summary job first summarises the last 3 days, then catches up from the oldest data, so 24 h charts fill within minutes. A device moved during the catch-up has those recent hours recomputed. Limits: it helps only when the shared summary position is behind (not for one new farm on an up-to-date server), and soil drift results for those recent days may rest on short history until the catch-up passes them.
- **Chart reading:** the web tooltip is rounded to two decimals and a value with a gap on both sides gets its own dot. On the phone, tapping shows one rounded value, the lowest-to-highest range is shaded, and a door's chart counts "minutes open". A chart that the server refuses says "Could not load this chart"; "need a connection" is only for no connection.
- **Weak signal (phone):** the saved list shows at once with "Updating…", and a slow older refresh that finishes late is ignored.
- **Registering sensors (web):** the Devices screen offers all 16 sensor types, named in English and Indonesian.
- **Checked live** with the simulator: 17 places with fresh values, hourly chart points present. A day with too few readings stays a gap. Not checked: a real phone, and the web page in a browser.

</details>

<a id="s-2-58"></a>

#### 🧪 2.58 MQTT Bridge

A small program for farms whose gateway speaks MQTT. It passes messages on and keeps them safe while the server is away. It has not met a real broker yet.

<details>
<summary>Technical detail</summary>

*First recorded as: MQTT Bridge (`backend/.../mqtt/`)*

For field gateways that speak MQTT instead of HTTP. A standalone program (no Spring, like the simulator) that subscribes to a broker and forwards each message to `POST /api/v1/ingest`. It only translates: validation, deduplication and storage stay in the server, and server authentication is unchanged. The broker (for example Mosquitto) is run by the farm and is not part of this repository.

- **Topic:** `bumi/<device serial>/readings`. The payload is the ingest request body, `{"readings":[{"channel","ts","value","unit","seq"}]}`. `deviceSerial` may be left out; the bridge takes it from the topic. A different serial is passed on and rejected by the server (`device_mismatch`). A `null` value stays missing, never zero.
- **Device keys:** a `serial=key` properties file on the bridge host (`mqtt-keys.properties`, git-ignored). Keys never travel over MQTT. The file is read at start, so restart the bridge after adding a device.
- **Delivery:** QoS 1 with a persistent session and fixed client id. A message is acknowledged only after the server answered, so messages wait at the broker while the bridge is stopped. While the server is unreachable or answers 5xx, 408 or 429 the bridge retries with a growing wait (1 s doubling to 60 s). A resend is safe because ingest is idempotent.
- **Dropped and logged:** unknown device, wrong topic, unreadable payload, and any other 4xx (for example a wrong key or a batch over `max_batch`). Rejected readings inside an accepted batch are logged too.
- **Limits:** messages are forwarded one at a time, so a long outage for one device holds up the rest. The broker's own queue limit applies (Mosquitto keeps 1000 queued messages per client by default; raise `max_queued_messages` if outages can be longer). Publishers must use QoS 1 for messages to be kept. GPS positions are not bridged yet.
- **Run:** `mvn -q compile exec:java "-Dexec.mainClass=com.bumi.agropastura.mqtt.MqttBridgeMain" "-Dexec.args=--keys=mqtt-keys.properties --broker=tcp://localhost:1883"` in `backend/`. Optional `--ingest=<url>`, `--client-id=<id>`; broker login through `MQTT_USERNAME` / `MQTT_PASSWORD`.
- **Library:** Eclipse Paho MQTT v3 client.
- **Tests:** `MqttBridgeTest` (translation, drop and retry rules), `MqttBridgeMainTest` (subscribe and acknowledge order against an in-test stand-in broker). Not yet tried against a real broker.

</details>

<a id="s-2-60"></a>

#### 🧪 2.60 Animal Collars and Tractor Tracker

Cows with collars and tractors with trackers appear on the map with today's trail. An alert is raised when a cow leaves its paddock.

<details>
<summary>Technical detail</summary>

*First recorded as: Moving Things: Animal Collars and Tractor Tracker (IoT simulator part 3)*

The farm map now shows where the cows and the tractor are, and warns when a cow leaves its paddock. Positions come from simulated devices that send like real ones; there are no real devices yet.

- **Devices:** two new types, `ANIMAL_COLLAR` (fix every 60 s) and `TRACTOR_TRACKER` (every 30 s). Both also report battery once an hour. A collar is attached to one animal, a tracker to one tractor or vehicle in the equipment list. Trackers do not appear on the Sensors screens.
- **New door for positions:** `POST /api/v1/ingest/positions` with the same device key header and size limit as readings. Each fix has serial, time, latitude, longitude and accuracy. A fix is refused (with a reason) when the serial does not match the key, the device is not a tracker, time or position is missing or out of range, or the time is in the future. Sending the same fix twice is counted as a duplicate, not stored twice.
- **Storage:** table `device_positions` (migration `030_iot_positions.sql`), append-only: rows cannot be changed or deleted, one row per device and time.
- **Reading:** `GET /api/v1/farms/{farmId}/positions` gives each tracker's name, latest fix, battery, a "stale" mark (no fix for 15 minutes) and an "outside" mark. `GET .../positions/{deviceId}/track` gives today's path.
- **Paddock alarm:** alert `PADDOCK_EXIT`. A cow must be seen inside the paddock before the alarm can arm; three fixes in a row outside raise it, three fixes back inside resolve it, and all three must be from the last 15 minutes. A fix with accuracy worse than 100 m is ignored. A person can resolve it by hand. It is checked when fixes arrive and by a sweep every 5 minutes. A failure in the alarm never loses the positions.
- **Web map:** cow and tractor markers (grey when stale, warning colour when outside). Tap one for name, last seen, battery, paddock warning and today's trail. A checkbox hides them. Updates every 15 s while the page is visible. The alert sentence is in English or Indonesian.
- **Phone map:** the same markers, card and trail, with an "Animals & tractors" switch in the layers sheet. Online only: offline it says "Positions need a connection" instead of showing old places as current.
- **Card details:** the battery volts follow the app language (`4,1 V` in Indonesian). If today's trail cannot be loaded, for example after a collar is taken off, the markers still update.
- **Simulator:** cows graze inside a 100 m square and move little at night; the tractor drives from the shed and works the field 07-11 and 13-16. `full_farm.yaml` has five collars (`SIM-COL-01` to `05`) and one tracker (`SIM-TRK-TR01`). `--mode=live --escape=SIM-COL-01` walks that cow out of the paddock 5 minutes after start for 20 minutes, to show the alarm. A random collar fault is either offline or escape.
- **Local demo data:** `supabase/seed/012_gps_iot_devices_seed.sql` (a pasture paddock, five cows, the six devices). Loaded by the scratch database only with `BUMI_SIM_FARM=1`. Its device keys are public dev keys: never load it in production.
- **Not checked yet:** the last test runs were skipped on request. Backend and simulator code compiles and the demo data loads, but the full backend suite has not passed since the simulator was written, nothing was run after merging `main` (web build and phone analyze are clean), and there was no end-to-end run, browser check or phone check.

</details>

---

<a id="area-f"></a>

### 🗺️ Map & Geospatial

The farm drawn to scale, with history, layers and analysis. Everything runs on open-source parts inside the own database.

<a id="s-2-11"></a>

#### ✅ 2.11 Spatial Foundation

Borders of farms, blocks, zones and assets are stored with their history. Areas are measured in the correct metric grid for each part of Indonesia. Files can be imported with a preview and undone.

<details>
<summary>Technical detail</summary>

*First recorded as: Geospatial Intelligence — Phase 1A Spatial Foundation (`004_gis_foundation.sql`, `gis/`)*

- **PostGIS & Multi-UTM Indonesia Strategy:**
  - Enables `postgis` extension (compatible with both Docker `postgis/postgis:16-3.4` and Supabase Cloud `extensions` schema).
  - `farms` gained `utm_srid` (`32601..32760`) and `enforce_non_overlapping_zones` (default `true`).
  - Canonical geometry storage is `EPSG:4326` (`geometry(Geometry, 4326)`); `source_srid` is preserved on every version.
  - Helper function `utm_srid_for_point(lon, lat)` (SQL + Java `GeoMath.utmSridForPoint`) derives exact UTM zone across Indonesia (zones 46–54 N/S, e.g., West Java `EPSG:32748`, Central Kalimantan `EPSG:32749`). Metric area/perimeter/length are calculated in UTM (never raw degrees), falling back to `::geography` when geometry spans > 6°.
- **Configurable Hierarchy & Spatial Assets:**
  - `spatial_hierarchy_nodes`: optional parent-child nodes (`farm`, `estate`, `sub_estate`, `division`, `block`, `plot`, `zone`, `agricultural_zone`) with optional 1:1 links to existing `farms`, `blocks`, `zones` via unique partial index `ux_shn_linked`.
  - `spatial_assets`: physical non-plot assets (`warehouse`, `water_source`, `reservoir`, `water_storage`, `irrigation_canal`, `pipeline`, `pump_station`, `manifold_node`, `irrigation_line`, `irrigation_outlet`, `irrigation_zone`, `drainage_channel`, `road`, `sensor_station`, `custom`) with optional links to `pumps`, `manifolds`, `irrigation_lines`, `devices`, or `zones`.
- **Append-Only Versioned Geometries (`spatial_feature_versions`):**
  - Supports `farm`, `block`, `zone`, `hierarchy_node`, `spatial_asset` with contiguous non-overlapping `tstzrange` (`exclude using gist`).
  - DB constraints enforce `ST_IsValid(geom)`, `not ST_IsEmpty(geom)`, and `not isempty(valid_during)`.
  - Guard trigger `trg_sfv_guard` forbids `DELETE` and allows `UPDATE` only for demoting `is_current: true -> false` and closing `valid_during` upper bound.
  - Non-overlapping zone validation (`ST_Relate(..., '2********')`) rejects interior overlap while permitting shared touching borders when `farms.enforce_non_overlapping_zones = true`.
- **Flora Spatial Integration (Non-Duplicating):**
  - `run_input_refs.ref_type` extended to allow `'spatial_feature_version'`. `RunService.resolve(...)` records the active polygon version ID in force on `calc_date` when present (100% backward compatible if a zone has no polygon).
  - Saving a zone polygon **never silently overwrites** `zones.area_m2`; the API returns `areaDiscrepancyPct` and exposes explicit `POST /api/v1/farms/{farmId}/gis/zones/{zoneId}/sync-area` (`manager+`).
- **Native PostGIS Vector Tiles & Map Layers:**
  - `spatial_layers` stores per-farm layer definitions, groups, source kinds, zoom bounds, and styles (`name_key` ready for EN/ID i18n).
  - `GisMvtService` serves `GET /api/v1/farms/{farmId}/gis/tiles/{layerCode}/{z}/{x}/{y}.mvt` (`application/vnd.mapbox-vector-tile`) via `ST_AsMVT` + `ST_TileEnvelope`, filtered strictly by `farm_id` inside the subquery and returned with `Cache-Control: private, max-age=60` (no GeoServer needed for Phases 1–3).
- **Staged Import / Export (`spatial_imports`, `ImportFileParser.java`, `GisImportExportService.java`):**
  - Supports Phase 1A formats **GeoJSON** (RFC 7946 `FeatureCollection`, `Feature`, raw `Geometry`, optional CRS detection) and **CSV** (lat/lon columns or WKT column, UTF-8 BOM + RFC-4180 quote handling).
  - Enforces safety caps: `25 MiB` max file, `10,000` features max, `50,000` vertices/feature max.
  - Workflow: upload & validate (JTS + PostGIS `ST_IsValid`) → preview → idempotent commit (`Idempotency-Key`) → append-only revert (demotes imported versions and re-appends prior geometry without `DELETE`).
  - Export supports GeoJSON and CSV (with WKT + SRID + metric attributes).
- **Security, RLS & Contract Compliance:**
  - All routes under `/api/v1/farms/{farmId}/gis/...` are RBAC-gated via `FarmAccessGuard` (`field_operator+` read/tile/measure/search, `supervisor+` export/import list, `manager+` write/import commit/revert/sync-area) and pass `ContractTest` (zero actuator-like URLs, all 10 new GIS DTOs mirrored in `frontend/src/types/api.ts`).
  - PostgreSQL RLS enabled on all 5 spatial tables; `spatial_feature_versions` and `spatial_imports` are read-only via RLS (backend is sole writer).
  - Bonus F1 security fix included in `004_gis_foundation.sql`: `revoke select (key_hash) on devices from authenticated;`.
  - `scripts/scratch-db.sh` hardened to bind `127.0.0.1:55432`, fail loudly on empty migrations dir, and wait on TCP readiness (avoiding Postgres Docker entrypoint initdb restart race).
- **Dev Seed (`003_gis_dev_seed.sql`) & Tests:**
  - Seeds realistic polygons for Farm `ALPHA` (West Java, `EPSG:32748`) and Farm `BRAVO` (Central Kalimantan, `EPSG:32749`), matching `zones.area_m2` exactly.
  - Added `GeoMathTest`, `ImportFileParserTest`, `GisSchemaTest` (PostGIS + triggers + RLS), and `GisApiTest` (CRUD, UTM accuracy, overlap rules, MVT tiles, measure/search, import/commit/idempotency/revert/export, Flora provenance, cross-farm isolation).

</details>

<a id="s-2-12"></a>

#### ✅ 2.12 Import and Export Formats

Import and export of KML, GeoPackage and Shapefile next to GeoJSON and CSV, protected against harmful files.

<details>
<summary>Technical detail</summary>

*First recorded as: Geospatial Intelligence — Phase 1B Extended Import/Export Formats & Default Layers (`005_gis_default_layers.sql`, `gis/format/`)*

- **Automatic Default Spatial Layers (`005_gis_default_layers.sql`):**
  - Adds `seed_default_spatial_layers()` trigger function (`SECURITY DEFINER`, `set search_path = public`) attached via `trg_farms_default_spatial_layers` (`after insert on farms`), inserting 4 default layers (`farms`, `blocks`, `zones`, `assets`) with `on conflict (farm_id, code) do nothing`.
  - Backfills existing farms missing any of the 4 default layers so new and seeded farms behave identically.
- **Zero-GeoTools Vector Codecs (`backend/src/main/java/com/bumi/agropastura/gis/format/`):**
  - Added lightweight `org.xerial:sqlite-jdbc:3.46.1.3` (no GeoTools/GDAL dependency bloat).
  - `ExportFeatureRow`: shared projection record (`subjectType`, `subjectId`, `code`, `name`, `version`, `sourceSrid`, `calcSrid`, `areaM2`, `perimeterM`, `lengthM`, `centroidLon`, `centroidLat`, `wkt`) for CSV, GeoPackage, and KML exports.
  - `KmlCodec`: pure JDK XML DOM + JTS KML 2.2 codec supporting `Point`, `LineString`, `Polygon` (with `innerBoundaryIs` holes), `MultiGeometry`, `ExtendedData` (`<Data>`), and `SchemaData` (`<SimpleData>`). XXE-hardened (`disallow-doctype-decl`, external entities/DTDs disabled, `FEATURE_SECURE_PROCESSING`, `XInclude`/`expandEntityReferences` off, namespace-aware DOM).
  - `GeoPackageCodec`: OGC GeoPackage 1.3 vector codec (`sqlite-jdbc` + JTS WKB/GPB). Validates SQLite magic header, opens uploaded `.gpkg` strictly read-only on a temp file deleted immediately in `finally` (closing JDBC `Connection` before reading/deleting on Windows), discovers first vector layer, detects SRID from `gpkg_geometry_columns`/GPB header, and exports full GeoPackage 1.3 schema (`PRAGMA application_id = 0x47504B47`, `user_version = 10300`, `gpkg_spatial_ref_sys`, `gpkg_contents`, `gpkg_geometry_columns`, `features`).
  - `ShapefileCodec`: pure JDK `ZipInputStream` + `ByteBuffer` + JTS ESRI Shapefile (`.zip`) reader. Extracts strictly in memory (never writes zip entries to disk), hardened against Zip-Slip (`..`, leading `/` `\`, `:`) and zip bombs (max 100 entries, 100 MiB uncompressed, max 50x ratio above 1 MiB). Parses `.prj` (`AUTHORITY["EPSG",...]` and `UTM_Zone_NN[NS]`), `.cpg` charset, `.dbf` attributes (skipping deleted rows), and `.shp` types `0,1,3,5,8,11,13,15,18,21,23,25,28` stripped to 2D with ESRI winding order (CW outer shell, CCW hole).
- **Parser & Export Service Wiring:**
  - `ImportFileParser`: detects `.gpkg` (`geopackage`), `.kml` (`kml`), `.zip` (`shapefile`), rejects bare `.shp` with clear guidance to upload a `.zip` containing `.shp`, `.dbf`, and `.prj`, and decodes UTF-8/BOM only for text formats (`geojson`, `csv`) so binary payloads stay intact.
  - `GisImportExportService`: extended `exportFeatures` to support `gpkg`/`geopackage` (`application/geopackage+sqlite3`, `farm-<farmId>.gpkg`) and `kml` (`application/vnd.google-earth.kml+xml`, `farm-<farmId>.kml`) with defensive JDBC type conversion (`toExportRows`). Reuses existing `/api/v1/farms/{farmId}/gis/imports`, `.../commit`, `.../revert`, and `/export` endpoints (no URL changes).
- **Verification & Tests:**
  - Added `KmlCodecTest` (geometries, holes, `ExtendedData`/`SchemaData`, XXE rejection, round-trip), `GeoPackageCodecTest` (`GPKG` app_id header, non-SQLite rejection, custom UTM `32748` detection, round-trip), and `ShapefileCodecTest` (synthetic `.shp`/`.dbf`/`.prj` mixed geometries + CW shell/CCW hole, `.prj` EPSG/UTM detection, Zip-Slip/zip-bomb/missing-`.shp` rejection).
  - Extended `ImportFileParserTest` (`.gpkg`/`.kml`/`.zip` detection + `.shp` guidance), `GisSchemaTest` (`newFarm_autoSeedsDefaultSpatialLayers`), and `GisApiTest` (end-to-end MockMvc upload/commit/revert for `.gpkg`, `.kml`, and UTM `32748` `.zip` verifying canonical `EPSG:4326` reprojection plus `?format=gpkg` and `?format=kml` export round-trips).

</details>

<a id="s-2-13"></a>

#### ✅ 2.13 Interactive Farm Map

The interactive map: layers, search, measuring, drawing, history of a shape and an import wizard.

<details>
<summary>Technical detail</summary>

*First recorded as: Geospatial Intelligence — Phase 2 Interactive Farm Map UI (`MapLibre GL JS` & EN/ID i18n)*

> **Update:** satellite imagery from Esri is now the default basemap ([§2.42](#s-2-42)).

- **Open-Source Web Mapping (`frontend/package.json`, `frontend/src/components/map/`):**
  - Installed `maplibre-gl@^4.7.1`, dynamically imported inside `FarmMapView.tsx` so Vite code-splits MapLibre into its own chunk (`802 kB` raw / `218 kB` gzip) and Vitest stays fast in `node` environment.
  - Supports 3 zero-cost open-source basemaps (`OSM`, `OpenTopoMap`, `Blank` canvas) with zero ArcGIS/paid API key dependencies and zero external glyph URL requirement.
  - **JWT-scoped `transformRequest`:** attaches `Authorization: Bearer <token>` strictly when `url.startsWith(API_BASE)` so tokens never leak to public basemap tile hosts.
- **Bilingual i18n Module (`frontend/src/i18n/`):**
  - Added `en.ts`, `id.ts`, and `index.ts` covering header navigation, all GIS layer names/groups, basemaps, search, inspector, measure/draw tools, asset categories, and Import Wizard copy with 100% EN/ID key parity.
  - `defaultLocaleForRole` defaults `field_operator` to Bahasa Indonesia (`id`) and supervisory/management roles to English (`en`), persisted in `localStorage` (`bumi.locale`) and toggled via compact `EN | ID` switch in `App.tsx`.
- **Typed GIS Client & Contract Compliance (`frontend/src/api/client.ts`, `frontend/src/types/api.ts`):**
  - Added `gisSummary`, `gisLayers`, `gisHierarchy`, `gisAssets`, `gisCreateAsset`, `gisFeatures`, `gisFeatureHistory`, `gisAddFeatureVersion`, `gisSyncZoneArea`, `gisMeasure`, `gisSearch`, `gisImports`, `gisUploadImport` (`postMultipart`), `gisCommitImport` (`Idempotency-Key`), `gisRevertImport`, `gisExport` (`downloadBlob`), and `gisTileUrl`.
  - Audited against `GisController.java` and Java DTOs by `ContractTest` (4/4 passing).
- **Interactive Map Components (`frontend/src/components/map/`):**
  - `mapGeometry.ts`: pure TS helpers (`buildMapStyle`, `layerStyleProps`, `parseCoordSearch`, `buildDraftGeometry`, `buildDraftFeatureCollection`, Haversine `estimateDistanceM`, spherical `estimateAreaM2`, locale-aware `formatArea`/`formatDistance`/`formatCoords`).
  - `MapLayerPanel.tsx`: basemap switcher, grouped MVT layers with visibility toggles, opacity sliders, color swatch legends, feature count badges, and asset category filter (15 categories).
  - `MapSearchBar.tsx`: code/name text search and `lat, lon` point-in-polygon coordinate search with fly-to navigation.
  - `FeatureInspector.tsx`: displays UTM metrics (`calcSrid`, area/ha, perimeter, length, centroid, `sourceSrid`, `sourceType`), clickable version history with map preview, Flora zone water-balance card with **"View Flora water balance"** link to `TraceViewer`, area discrepancy warning + `manager+` **"Sync zone area"** action, and `manager+` **"Edit geometry"** action.
  - `MeasureDrawToolbar.tsx`: distance/area measurement with live client preview and PostGIS UTM verification (`gisMeasure`), plus `manager+` Point/LineString/Polygon creation (`gisCreateAsset`) and geometry version editing (`gisAddFeatureVersion`).
  - `ImportWizardModal.tsx`: 3-step staged import UI (`.geojson`, `.json`, `.csv`, `.gpkg`, `.kml`, `.zip`) with validation summary, issues list, feature preview table, attribute mapping, idempotent commit (`crypto.randomUUID()`), import history table, and append-only revert for `manager+`.
  - `FarmMapView.tsx`: integrates toolbar (farm selector, UTM badge, mode switcher, Fit Farm, Import, Export `geojson`/`csv`/`gpkg`/`kml`), collapsible layer panel, MVT vector layers with dynamic visibility/opacity/category filters, highlight & draft GeoJSON overlays, `NavigationControl`, metric `ScaleControl`, and pointer coordinate/zoom HUD.
- **Verification & Tests:**
  - Added `frontend/src/i18n/i18n.test.ts` (3 tests: EN/ID parity, interpolation, role default), `mapGeometry.test.ts` (5 tests: coord parser, draft auto-close, geodesic estimates, zero-ArcGIS styles, formatters), and `MapPanels.test.tsx` (4 SSR tests: `MapLayerPanel`, `FeatureInspector` RBAC, `MeasureDrawToolbar`, `ImportWizardModal`).
  - Vitest: 27/27 pass; `tsc -b && vite build`: exit 0; Backend `ContractTest`: 4/4 pass.

</details>

<a id="s-2-14"></a>

#### ✅ 2.14 Irrigation Network on the Map

The water network as a real graph from source to zone. One click shows everything upstream or downstream. Connections are entered, never guessed from distance.

<details>
<summary>Technical detail</summary>

*First recorded as: Geospatial Intelligence — Phase 3 Irrigation & Flora Spatial Integration (`006_gis_hydraulics.sql`)*

- **Explicit Hydraulic Topology Schema (`006_gis_hydraulics.sql`, `004_gis_hydraulics_seed.sql`):**
  - Adds `water_sources`, `hydraulic_nodes`, and `hydraulic_edges` with farm-scoped composite FKs, `from_node_id <> to_node_id` check, indexes (`ix_ws_farm`, `ix_hn_farm_kind`, `ix_he_farm_from`, `ix_he_farm_to`), and RLS (`field_operator` select, `manager` write).
  - Enforces strict architectural invariant: **hydraulic connectivity is modeled strictly via explicit `hydraulic_edges`, never inferred from geometric proximity**.
  - Updates `seed_default_spatial_layers()` and backfills existing farms with `flora_water` (`geojson`, z-order `32`, default hidden) and `irrigation` (`mvt_vector`, z-order `35`, default visible).
  - Repeatable dev seed `004_gis_hydraulics_seed.sql` wires `WS-01 -> P-1/P-2 -> M-1/M-2 -> L-A/L-B/L-C -> Z-CORN-01/Z-NAPIER-01/Z-CORN-02` on ALPHA (`EPSG:32748`, where `M-1` feeds `Z-CORN-01` & `Z-NAPIER-01` only — NOT geometrically adjacent `Z-CORN-02`) and `WS-B1 -> P-9 -> M-9 -> L-9 -> Z-PALM-01` on BRAVO (`EPSG:32749`).
- **Backend Graph Tracer, MVT Layer & Flora Aggregator (`gis/`):**
  - Entities & mappers: `WaterSource`, `HydraulicNode`, `HydraulicEdge` + `WaterSourceMapper`, `HydraulicNodeMapper`, `HydraulicEdgeMapper`.
  - `HydraulicGraph.java`: pure cycle-safe BFS (`downstream`, `upstream`, `both`) returning deduplicated upstream/downstream node IDs, traversed edge IDs, reached zone IDs, and `connectedWaterSourceCountForZone(zoneId)`.
  - `GisMvtService` & `SpatialQueryDao`: adds `irrigation` MVT tile layer, `queryCurrentGeometriesForSubjects`, `existsInFarmTable`, and `queryFloraZoneSpatialRows` (reads existing `water_balance_snapshots` with `is_latest_accepted = true` — **never duplicates Flora calculation math**).
  - `GisHydraulicsService` & `GisController`: adds farm-scoped, RBAC-gated endpoints (`ContractTest`-compliant, zero actuator keywords):
    - `GET/POST /farms/{farmId}/gis/water-sources`
    - `GET /farms/{farmId}/gis/hydraulics/network`
    - `POST /farms/{farmId}/gis/hydraulics/nodes`
    - `POST /farms/{farmId}/gis/hydraulics/edges`
    - `GET /farms/{farmId}/gis/hydraulics/trace/{nodeId}?direction=both|downstream|upstream`
    - `GET /farms/{farmId}/gis/flora-water-balance?date=YYYY-MM-DD`
- **Frontend Choropleth & Hydraulics UI (`frontend/src/components/map/`, `frontend/src/i18n/`):**
  - Extended `api.ts`, `client.ts`, and EN/ID dictionaries (`en.ts`, `id.ts`) with full 100% key parity for Phase 3.
  - `mapGeometry.ts`: adds `floraColorForZone` (neutral `#90a4ae` for missing snapshots so unavailable data is never mistaken for stress/healthy), `floraLegendStops`, `buildFloraChoroplethGeoJson`, and `buildHydraulicTraceGeoJson`.
  - `IrrigationNetworkPanel.tsx`: 3-tab drawer (`Topology & trace` with node BFS tracing + coverage gap counts, `Flora comparison` with choropleth metric selector + optional snapshot date + zone comparison table & Flora link, `Manage` forms gated to `manager+`).
  - `FarmMapView.tsx`: adds `Hydraulics & Flora` toggle button and MapLibre GeoJSON overlays `bumi-flora-choropleth` and `bumi-hydraulic-trace`.
- **Verification & Tests:**
  - Added `HydraulicGraphTest.java` (diamond DAG directionality, dedup, cycle termination, invalid direction), extended `GisSchemaTest.java` (6 default layers + self-loop/cross-farm FK + RLS), extended `GisApiTest.java` (full E2E hydraulics + M-1 vs Z-CORN-02 isolation + `irrigation` MVT + Flora spatial integration), extended `mapGeometry.test.ts` and `MapPanels.test.tsx`.
  - Verified green against live PostGIS 3.4 (`scripts/scratch-db.sh` applied `001`–`006` + seeds `001`–`004` cleanly):
    - Backend unit/contract + PostGIS IT suite (`ContractTest`, `HydraulicGraphTest`, `GeoMathTest`, `ImportFileParserTest`, `KmlCodecTest`, `GeoPackageCodecTest`, `ShapefileCodecTest`, `WaterBalanceGoldenTest`, `ApiFlowTest`, `MapperSmokeTest`, `SeedSmokeTest`, `GisApiTest`, `GisSchemaTest`): **100/100 pass**, `BUILD SUCCESS` (after splitting `GisSchemaTest.hydraulics_rlsIsolatesBetweenFarms` from aborted tx and running Flora check on `Z-NAPIER-01` which has seeded `2026-03-01` plan + metered event).
    - Frontend `npm test`: **29/29 pass**; `tsc -b && vite build`: **exit 0**.

</details>

<a id="s-2-15"></a>

#### ✅ 2.15 Terrain

Slope, direction, wetness and run-off per zone from an elevation file. A help for judgement, not a flood model.

<details>
<summary>Technical detail</summary>

*First recorded as: Geospatial Intelligence — Phase 4 Terrain & Environmental Intelligence (`007_gis_terrain.sql`, `gis/terrain/`)*

- **Separated Source / Run / Derived Schema (`007_gis_terrain.sql`, `005_gis_terrain_seed.sql`):**
  - `terrain_datasets`: farm-scoped DEM registry (`copernicus_glo30`, `srtm_30m`, `demnas_id`, `drone_photogrammetry`, `lidar`, `geotiff_upload`, `ascii_grid_upload`, `survey_points`, `other`) with `bbox_geom` GiST index, optional `tile_url_template` (COG/XYZ/TiTiler), SHA-256 checksum, and inline `grid_payload` for `.asc`/`.csv` grids.
  - `spatial_processing_runs`: versioned async job ledger (`terrain_zonal_v1`, `sentinel2_indices_v1`, `hydrology_export_v1`), idempotent on `(farm_id, idempotency_key)`, with `trg_spr_no_delete` forbidding deletion.
  - `zone_terrain_stats`: append-only derived zonal stats referencing exact `spatial_feature_version_id`, `run_id`, and `terrain_dataset_id`, partial unique `ux_zts_current`, and `trg_zts_guard` allowing only `is_current: true -> false`.
  - RLS enabled on all 3 tables (`terrain_datasets`: `field_operator` select / `manager` write; `spatial_processing_runs` & `zone_terrain_stats`: read-only via RLS, backend worker is sole writer).
  - Updated `seed_default_spatial_layers()` and backfilled farms with `'terrain'` (`geojson`, z-order `33`, default hidden) → **7 default layers/farm**.
  - Repeatable seed `005_gis_terrain_seed.sql`: seeds `DEM-ALPHA-GLO30` (West Java highland `760–782 m`) and `DEM-BRAVO-DEMNAS` (Central Kalimantan lowland `22–26 m`), baseline completed runs, and initial `zone_terrain_stats`.
- **Pure Java DEM Parser & Terrain Analyzer (`backend/src/main/java/com/bumi/agropastura/gis/terrain/`):**
  - `DemGrid.java`: Esri ASCII Grid (`.asc`) and regular `lon,lat,elevation_m` CSV parser (`MAX_CELLS = 250_000`), bilinear interpolation, `cos(lat)` metric spacing for `EPSG:4326`, JSON payload round-trip.
  - `TerrainAnalyzer.java`: Horn (1981) 3×3 finite-difference slope (deg/pct) and aspect (0–360° clockwise from N, `-1` flat), D8 steepest-descent flow accumulation, Topographic Wetness Index ($TWI = \ln\left(\dfrac{a}{\tan(\max(\beta,\ 0.005))}\right)$), FAO/agronomic slope/aspect/drainage/runoff classifiers, and `centroid_bilinear` fallback for tiny plots. Explicitly documented as **DEM terrain heuristics, separate from advanced hydrodynamic modeling**.
- **Async Worker & REST API (`GisTerrainService`, `TerrainWorker`, `GisController`):**
  - `POST /farms/{farmId}/gis/terrain/runs` returns `202 Accepted` and **only enqueues** a `queued` run (idempotent on `Idempotency-Key`, zero raster math in HTTP request thread).
  - `TerrainWorker` (`@Scheduled`, toggleable via `bumi.gis.terrain-worker-enabled`) claims queued jobs via `FOR UPDATE SKIP LOCKED` and executes `GisTerrainService.executeRun(...)`.
  - Endpoints (`ContractTest`-compliant, RBAC-gated):
    - `GET/POST /farms/{farmId}/gis/terrain/datasets` & `POST .../datasets/upload` (`.asc`/`.csv`)
    - `GET/POST /farms/{farmId}/gis/terrain/runs` & `POST .../runs/{runId}/retry`
    - `GET /farms/{farmId}/gis/terrain/zones` & `GET .../zones/{zoneId}/history`
- **Frontend Choropleth & Terrain Panel (`frontend/src/components/map/`, `frontend/src/i18n/`):**
  - Extended `api.ts`, `client.ts`, `en.ts`/`id.ts` (100% EN/ID key parity), and `mapGeometry.ts` (`terrainColorForZone`, `buildTerrainChoroplethGeoJson` with neutral grey `#90a4ae` for missing data).
  - Added `TerrainIntelligencePanel.tsx` (3 tabs: `Overview`, `Datasets & runs`, `Manage` gated to `manager+`) with explicit advisory hydrology separation disclaimer.
  - Wired `Terrain` toggle button and mutually-exclusive `bumi-terrain-choropleth` layer into `FarmMapView.tsx`.
- **Verification & Tests:**
  - Added `TerrainAnalyzerTest.java` (4 unit tests), extended `GisSchemaTest.java` (7 default layers + `no_delete` + RLS), extended `GisApiTest.java` (end-to-end upload `.asc` → queue `202` → idempotent replay → `executeRun` → zonal stats & history), extended `mapGeometry.test.ts` and `MapPanels.test.tsx`.
  - Verified green against live PostGIS 3.4 (`scripts/scratch-db.sh` applied `001`–`007` + seeds `001`–`005`):
    - Backend suite (14 classes: `ContractTest`, `TerrainAnalyzerTest`, `HydraulicGraphTest`, `GeoMathTest`, `ImportFileParserTest`, `KmlCodecTest`, `GeoPackageCodecTest`, `ShapefileCodecTest`, `GisSchemaTest`, `GisApiTest`, `ApiFlowTest`, `WaterBalanceGoldenTest`, `SeedSmokeTest`, `MapperSmokeTest`): **107/107 pass**, `BUILD SUCCESS`.
    - Frontend `npm test`: **31/31 pass**; `tsc -b && vite build`: **exit 0**.

</details>

<a id="s-2-16"></a>

#### ✅ 2.16 Satellite Indices

Plant and water indices per zone from satellite scenes. Cloudy pixels stay unknown and are never read as a sick crop.

<details>
<summary>Technical detail</summary>

*First recorded as: Geospatial Intelligence — Phase 5 Satellite & Remote Sensing Intelligence (`008_gis_satellite.sql`, `gis/satellite/`)*

- **Cloud-Safe Schema & Seed (`008_gis_satellite.sql`, `006_gis_satellite_seed.sql`):**
  - `satellite_observations`: farm-scoped scene metadata (`sentinel_2a/2b/2c`, `landsat_8/9`, `planet_scope`, `drone_multispectral`, `other`), `L2A`/`L1C`/`SR`/`ortho`, cloud %, 10 m default resolution, STAC/URI refs, `footprint_geom` GiST index, and inline `band_samples_json`.
  - `vegetation_index_results`: append-only zonal `NDVI`, `NDWI`, `EVI` stats linked to `observation_id`, `run_id` (`spatial_processing_runs`), and `spatial_feature_version_id`. Enforces DB invariant **`(observation_quality in ('cloudy_masked','missing','out_of_footprint')) = (ndvi_mean is null and ndwi_mean is null and evi_mean is null)`** so unavailable/cloudy pixels are never conflated with stressed or healthy crops. Guard trigger `trg_vir_guard` forbids `DELETE` and allows only `is_latest: true -> false`.
  - RLS enabled (`satellite_observations`: `field_operator` select / `manager` write; `vegetation_index_results`: read-only via RLS, backend worker is sole writer).
  - Updated `seed_default_spatial_layers()` and backfilled farms with `'vegetation'` (`geojson`, z-order `34`, default hidden) → **8 default layers/farm**.
  - Repeatable seed `006_gis_satellite_seed.sql`: seeds 3 Sentinel-2 L2A scenes on ALPHA (`2026-02-15` clear, `2026-02-25` heavy cloud with NULL indices on `Z-NAPIER-01`/`Z-CORN-02`, `2026-03-01` clear growth) and 2 scenes on BRAVO.
- **Pure Java Index & Cloud-Masking Engine (`VegetationIndexCalculator.java`):**
  - Masks Sentinel-2 L2A SCL classes (valid: `{2,4,5,6,7}`; invalid cloud/shadow: `{0,1,3,8,9,10,11}`), auto-scales integer DN (`> 1.5` divided by `10000`), computes `NDVI`, `NDWI`, `EVI` clamped to `[-1, 1]`, emits `null` indices when `validRatio < 0.30` (`cloudy_masked`) or `total == 0` (`missing`), and outputs advisory `suggestedFCover` only on valid/partial-cloud observations.
  - Parses uploaded CSV band samples (`zone_code,b02,b03,b04,b08,scl`, max `100,000` rows).
- **Async Worker & REST API (`GisSatelliteService`, `SatelliteWorker`, `GisController`):**
  - `POST /farms/{farmId}/gis/satellite/runs` returns `202 Accepted` and **only enqueues** a `queued` run (`sentinel2_indices_v1`, idempotent on `Idempotency-Key`). `SatelliteWorker` (`@Scheduled`, toggleable via `bumi.gis.satellite-worker-enabled`) executes runs asynchronously via `FOR UPDATE SKIP LOCKED`.
  - Endpoints (`ContractTest`-compliant, RBAC-gated):
    - `GET/POST /farms/{farmId}/gis/satellite/observations` & `POST .../observations/upload`
    - `GET/POST /farms/{farmId}/gis/satellite/runs` & `POST .../runs/{runId}/retry`
    - `GET /farms/{farmId}/gis/satellite/indices?date=YYYY-MM-DD`
    - `GET /farms/{farmId}/gis/satellite/compare?dateA=YYYY-MM-DD&dateB=YYYY-MM-DD`
    - `GET /farms/{farmId}/gis/satellite/zones/{zoneId}/history`
- **Frontend Panel & Non-Diagnostic Choropleth (`frontend/src/components/map/`, `frontend/src/i18n/`):**
  - Extended `api.ts`, `client.ts`, `en.ts`/`id.ts` (100% EN/ID parity), and `mapGeometry.ts` (`satelliteColorForZone`, `satelliteDeltaColor`, `buildSatelliteChoroplethGeoJson`, `buildSatelliteDeltaChoroplethGeoJson` — always neutral `#90a4ae` for cloudy/missing/non-comparable zones).
  - Added `SatelliteIntelligencePanel.tsx` (3 tabs: `Indices`, `Compare`, `Scenes` w/ `manager+` upload/queue) displaying an explicit non-diagnostic disclaimer (`NOT definitive crop-health diagnoses` / `BUKAN diagnosis definitif`).
  - Wired `Satellite` toggle button and mutually-exclusive `bumi-satellite-choropleth` layer into `FarmMapView.tsx`.
- **Verification & Tests:**
  - Added `VegetationIndexCalculatorTest.java` (4 unit tests), extended `GisSchemaTest.java` (8 default layers, cloudy null CHECK, `no_delete`, RLS), extended `GisApiTest.java` (end-to-end CSV upload → queue `202` → idempotent replay → `executeRun` → `valid` vs `cloudy_masked` NULL check → date compare → zone history), extended `mapGeometry.test.ts` and `MapPanels.test.tsx`.
  - Verified green against live PostGIS 3.4 (`scripts/scratch-db.sh` applied `001`–`008` + seeds `001`–`006`):
    - Backend suite (15 classes): **115/115 pass**, `BUILD SUCCESS`.
    - Frontend `npm test`: **33/33 pass**; `tsc -b && vite build`: **exit 0**.

</details>

<a id="s-2-17"></a>

#### ✅ 2.17 Farm Digital Twin

One view of the whole farm on any past date: water, crop, satellite, terrain, network, sensors and alerts, with hints that combine them.

<details>
<summary>Technical detail</summary>

*First recorded as: Geospatial Intelligence — Phase 6 Farm Digital Twin (`gis/twin/`, `DigitalTwinPanel.tsx`)*

- **Unified Temporal Read-Model (Zero Schema or Flora Duplication):**
  - Synthesizes every operational & spatial domain at any historical `asOf` date strictly from existing tables: `zones`, `blocks`, `spatial_feature_versions` (`valid_during @> asOfEndTs`), `batches`/`crop_profiles` (`period @> asOfDate`), `water_balance_snapshots` (`is_latest_accepted = true`), `field_readings` (rainfall/`temp_max`/`et0`), `anomaly_alerts`, `hydraulic_nodes`/`hydraulic_edges` (via `HydraulicGraph`), `zone_terrain_stats` (joined on `coalesce(run.finished_at, stat.created_at) <= asOfEndTs`), `vegetation_index_results` (cloud-safe), and active `device_attachments`.
  - No new DB migration required; reuses `001`–`008` cleanly.
- **Pure Cross-Domain Insight Engine (`DigitalTwinAnalyzer.java`):**
  - Classifies each zone's condition band: `attention` (STRESS/CRITICAL or active alerts), `watch` (unconnected hydraulics, waterlogging-prone, or high/very_high runoff), `no_data` (no Flora snapshot & no valid satellite NDVI), or `optimal`.
  - Emits severity-sorted advisory insights: `WATER_DEFICIT_HOTSPOT`, `HYDRAULIC_COVERAGE_GAP`, `RUNOFF_IRRIGATION_RISK`, `WATERLOGGING_COMPOUND_RISK`, `CANOPY_CLOUD_BLIND` (informational only — never crop stress), and `IOT_COVERAGE_GAP`.
- **REST API (`GisDigitalTwinService`, `GisController`, `SpatialQueryDao`):**
  - `GET /farms/{farmId}/gis/digital-twin/state?asOf=YYYY-MM-DD`: unified zone state, KPIs, condition counts, and cross-domain insights.
  - `GET /farms/{farmId}/gis/digital-twin/timeline`: chronological event feed across geometry, crop, Flora, satellite, terrain, and alert domains (limit 60) plus selectable `availableDates`.
  - `GET /farms/{farmId}/gis/digital-twin/compare?dateA=YYYY-MM-DD&dateB=YYYY-MM-DD`: zone-by-zone historical deltas (geometry version change, area delta, crop stage shift, Flora closing mm delta, NDVI delta, alert delta).
  - All endpoints RBAC-gated (`FIELD_OPERATOR+`), tenant-isolated, and `ContractTest`-verified.
- **Frontend Panel & Condition Overlay (`frontend/src/components/map/`, `frontend/src/i18n/`):**
  - Extended `api.ts`, `client.ts`, `en.ts`/`id.ts` (100% EN/ID key parity), and `mapGeometry.ts` (`twinConditionColor`, `buildDigitalTwinChoroplethGeoJson`).
  - Added `DigitalTwinPanel.tsx` (3 tabs: `State` with `asOf` date picker + KPI pills + insights + unified zone table & Flora link, `Timeline` jumping `asOf` date on click, `Compare` delta table) with explicit advisory/missing-data disclaimer.
  - Wired `Digital twin` toggle button and mutually-exclusive `bumi-twin-choropleth` layer into `FarmMapView.tsx`.
  - A 4th `Benchmark` tab compares this farm with the other farms of the same organization (see [§2.23](#s-2-23)).
- **Verification & Tests:**
  - Added `DigitalTwinAnalyzerTest.java` (2 unit tests covering all 6 insights + severity sort + condition bands), extended `GisApiTest.java` (`phase6DigitalTwin_endToEnd`), extended `mapGeometry.test.ts` and `MapPanels.test.tsx`.
  - Verified green against live PostGIS 3.4:
    - Backend suite (16 classes: `ContractTest`, `DigitalTwinAnalyzerTest`, `VegetationIndexCalculatorTest`, `TerrainAnalyzerTest`, `HydraulicGraphTest`, `GeoMathTest`, `ImportFileParserTest`, `KmlCodecTest`, `GeoPackageCodecTest`, `ShapefileCodecTest`, `GisSchemaTest`, `GisApiTest`, `ApiFlowTest`, `WaterBalanceGoldenTest`, `SeedSmokeTest`, `MapperSmokeTest`): **118/118 pass**, `BUILD SUCCESS` (after joining `zone_terrain_stats` with `spatial_processing_runs.finished_at` for accurate historical `asOf` lookup).
    - Frontend `npm test`: **35/35 pass**; `tsc -b && vite build`: **exit 0**.

</details>

<a id="s-2-23"></a>

#### ✅ 2.23 Farm Comparison (Benchmark)

Compares farms of the same company on the same date, with medians and ranks. Other companies are never visible.

<details>
<summary>Technical detail</summary>

*First recorded as: Digital Twin — Same-Organization Benchmark (commits `1e76494`, `055751a`)*

Compares one farm with the other farms of the same organization on the same date, using the existing twin state. No new table or migration.

- **API:** `GET /api/v1/farms/{farmId}/gis/digital-twin/benchmark?asOf=YYYY-MM-DD`.
  - Needs `FIELD_OPERATOR+` on `{farmId}`.
  - Compared farms = the farms the caller can access (`FarmAccessGuard.accessibleFarmsInSameOrganization`) that belong to the **same organization** as `{farmId}`. The organization comes from the caller's own access list, never from the request. Farms of another organization never appear. The service also checks every compared farm's organization itself and refuses (`403`) if any differs, so a future caller cannot leak across organizations.
  - When `asOf` is omitted it uses the same default as the `State` tab: the reference farm's latest twin event date, otherwise today (UTC). Every farm is evaluated at that one date for a like-for-like comparison.
  - **Cap:** at most **25 farms** per request: the reference farm first, then the others by farm code. The response carries `totalPeerFarms` and `truncated`.
- **Metrics per farm (pure class `gis/twin/DigitalTwinBenchmark.java`):**
  - `zones`; $\text{mappedAreaHa} = \dfrac{\sum \text{zone area}}{10000}$ (GIS area, else recorded area).
  - `attentionShare`, `watchShare`, `optimalShare`, `noDataShare`: each is $\dfrac{\text{zones in that condition band}}{\text{total zones}}$.
  - $\text{waterStressShare} = \dfrac{\text{zones in STRESS or CRITICAL}}{\text{zones with a known water status}}$.
  - `meanNdvi` = mean NDVI over zones with **valid** satellite data (same validity rule as the twin, now shared as `DigitalTwinAnalyzer.isValidSatellite`).
  - $\text{alertsPer100Ha} = \dfrac{\text{active alerts}}{\text{mapped area (ha)}} \times 100$.
  - $\text{hydraulicCoverage} = \dfrac{\text{hydraulically connected zones}}{\text{total zones}}$; $\text{floraCoverage} = \dfrac{\text{zones with a Flora snapshot}}{\text{total zones}}$.
  - **Missing stays missing:** a zero denominator or absent input gives `null`, never `0` or `NaN`.
  - Rounding: shares 4 decimals, hectares and per-100-ha 2 decimals, NDVI 3 decimals.
- **Medians and ranks:** each metric gets the organization **median** over non-null values and a **rank** per farm (1 = best, ties share a rank: 1, 1, 3). Lower is better for `attention`/`watch`/`noData`/`waterStress` shares and `alertsPer100Ha`; higher is better for `optimalShare`, `meanNdvi`, `hydraulicCoverage`, `floraCoverage`; `zones` and `mappedAreaHa` are informational and unranked. Null values get no rank.
- **Web UI (`DigitalTwinPanel.tsx` → `Benchmark` tab, `DigitalTwinBenchmarkTable.tsx`):** one row per farm with the reference farm highlighted, a medians row, each cell as `value (#rank)`. Shares and coverages show as percentages with 2 decimals (`25.00%`) so what is shown matches the precision used for ranking. Unknown values show `—`. A "Showing N of M farms" note appears when capped. Out-of-date responses (when the date changes quickly) are dropped. All strings are in both `en.ts` and `id.ts`.
- **Tests:** `DigitalTwinBenchmarkTest` (metric math, nulls, medians, competition ranks, cap), `GisApiTest` (owner sees all org farms, farm-scoped operator only their farms, another organization never, stranger/unknown farm `403`, cross-organization peers refused, cap), `ContractTest` pairs, `DigitalTwinBenchmark.test.tsx`.
- **Known limits:** each compared farm costs one full twin state computation (bounded by the 25-farm cap); shares are ranked on 4-decimal values.

</details>

---

<a id="area-g"></a>

### 🌦️ Weather & Fire

Looking ahead, and early warning in the dry season.

<a id="s-2-52"></a>

#### ✅ 2.52 Weather Forecast and Import

A 7-day forecast per farm, and yesterday's weather filled in where nobody measured. A measured value always wins, and a forecast is never used as an observation.

<details>
<summary>Technical detail</summary>

*First recorded as: Weather Bundle (`025_weather_bundle.sql`, `backend/.../weather/`, web, mobile)*

A 7-day Open-Meteo forecast for planning, and an automatic import of yesterday's weather into the zones' daily readings. Advisory only; nothing is switched.
- **Forecast is not observation:** forecasts live in `weather_forecasts` (one row per farm and day, newest fetch wins) and are never copied into `field_readings` or read by a calculation. `weather_sync_status` keeps one row per farm (`ok`, `failed`, `skipped_no_coords`, last successful fetch, last imported day). Users may only read both tables (RLS); the backend is the only writer.
- **Provider:** `WeatherProvider` / `OpenMeteoWeatherProvider`; one request gives yesterday and seven days by the farm's coordinates, elevation and time zone. Timeouts 5 s / 10 s. A value the service does not send (or an impossible one) is stored as NULL, never 0. Stored error text never holds the URL or API key. Settings: `bumi.weather.enabled`, `forecast-interval` (`PT6H`), `open-meteo.base-url` / `api-key` (`BUMI_OPEN_METEO_URL`, `BUMI_OPEN_METEO_API_KEY`; a commercial plan needs both). The free plan is for non-commercial use.
- **Schedules:** forecasts every 6 hours; every 15 minutes, farms past 00:30 local time that have not imported yesterday do so, ahead of the 01:00 water balance. A farm without coordinates is skipped. The scheduler pool is 8 threads.
- **Import rules (`WeatherReadingMerger`), field by field for rainfall, maximum temperature and ET0:** an empty field is filled as `weather_api / imported`; an earlier import is refreshed if the value changed; anything measured, estimated or simulated is never touched; a maximum below the stored minimum is not filled; no change means no new revision. Writes go through `InputService`, so a day that already has a run is queued for `late_data` recalculation.
- **A blank field no longer erases an imported value:** saving a reading with rainfall, maximum temperature or ET0 left empty keeps the imported value (web, mobile and offline queue). An imported value can be replaced, not blanked. Writers of one zone day take a database advisory lock, so an import cannot overwrite a reading saved at the same moment.
- **API:** `GET /farms/{farmId}/weather/forecast` (field operator up), `POST /farms/{farmId}/weather/sync` (manager up, forecast plus yesterday), `GET /farms/{farmId}/zones/{zoneId}/readings/{date}` (current reading with provenance, 204 when none).
- **Web:** Dashboard forecast card per farm (icon, rain and chance, high/low, wind, ET0, `Forecast · Open-Meteo` badge, age, `Out of date` after 12 h, `Refresh` for managers, link to Field Setup → Farm location when coordinates are missing). Zones shows a dashed `Next 48h` strip (today plus tomorrow; a dash if either day lacks the value). Daily Input now loads the day's stored values and marks imported ones `Weather API · Imported`; typing over one records it as a manual measurement.
- **Mobile:** forecast cached in SQLite (`cached_weather_forecasts`, schema 3) at sign-in and each farm sync, never failing the sync. Home shows 3 days (7 on request) with `Last synced`, or `Location not set`. Past days are not shown.
- **Known limits:** only yesterday is imported, so a server outage longer than a day leaves a gap; a zone added after that day's import is not backfilled; minimum temperature, humidity and forecast ET0 are not imported into readings.

</details>

<a id="s-2-59"></a>

#### 🧪 2.59 Fire Watch

Counts days without rain, watches for satellite hot spots near the farm and guides patrols with GPS and photos. Hot spots, patrols, the read routes, the web summary and the phone patrol queue are now covered by tests; a real NASA key and a real phone walk are still untried.

<details>
<summary>Technical detail</summary>

*First recorded as: Fire Watch (`034_fire_watch.sql`, `backend/.../fire/`, web, mobile)*

> **Update (follow-ups plan, task 1 and 2):** tests written for everything that had none, and fault D10 fixed.
> - **Server** (`backend/src/test/.../fire/`, 40 fire tests, all pass): `FirmsParseTest` (6, no database: columns read by header name, missing column → failure, empty file, low/nominal/high confidence, satellite name, time from `acq_date` + `acq_time`), `HotspotSyncTest` (10: radius filter, distance and compass direction, resending the same detection stores one row, one alert per farm per day, low confidence never alerts, a later and farther hot spot keeps the nearest distance in the alert, stored rows record when they were first seen, failed fetch keeps old rows and records the error, no key → "not set up"), `PatrolTest` (6: start, stop, finish, repeated phone ids are harmless, "smoke: yes" needs a photo or note and raises one critical alert, stops on a finished patrol are refused), `FireApiTest` (4: summary and patrol routes, field operator can read, module off → refused, the NASA key never appears in any reply). `FireTestBase` now has a fake FIRMS feed (per satellite, can fail) so no test calls NASA.
> - **D10 fixed** in `HotspotSyncService`: the day's alert now re-reads the stored rows for that farm-day (not low confidence, first seen today in the farm's time zone) and reports their count and the **nearest** distance and direction. Before, each newly found spot overwrote the numbers, so a later, farther spot replaced the nearest one. Rows now store `created_at` and sync status times from the service clock, not the database clock, so "today" is right in tests and on the server.
> - **Web** (`FireWatchPage.test.tsx`, 5 tests): the summary block was split out as `FireSummaryView` (dry days, level, hot spot count, last update, the "not a confirmed fire" note, the "feed not set up" and "fetch failed" notices). A small helper `latestOnly()` makes sure that when the user switches farms quickly, only the last farm's answer is shown (an older, slower answer or error is dropped).
> - **Phone** (`mobile/test/fire_test.dart`, 5 tests): a double tap on Start makes one patrol; an open patrol is found again by a fresh controller (app restart); start, stop and finish are queued in that order on the same patrol; a stop without GPS is sent without `lat`/`lon`; a stop photo is held back until its stop has synced.
> - **Whole suites on this branch:** server 435 run, 13 failed — all 13 fail the same way on a clean `main` (`ApiFlowTest` 2, `ContractTest` 3, `EquipmentApiTest` 1, `FertilizerApiTest` 1, `NutrientApiTest` 4, `FieldOpsApiTest` 1, `GisApiTest` 1), none in fire watch. Web 187 of 187 and the production build pass. Phone: `flutter analyze` shows one deprecation note only; `flutter test` passes except `crop_treatment_test.dart` "harvest form warns for a held zone and still saves", which fails the same way on `main`.
> - **Still needs a person (task 3):** run one real FIRMS fetch with a key and check the column names against NASA's file; walk one offline patrol on an Android phone (airplane mode, photos, back online).

> **Update (follow-ups plan, task 4): settings per organization** (`049_fire_settings.sql`, `FireSettingsService`, `FireSettingsCard.tsx`).
> - **What can be set:** hot spot radius (1 to 50 km, one decimal), "watch" from N dry days (1 to 59) and "high" from N dry days (2 to 60); watch must be below high. The 1 mm wet-day rule stays fixed. One row per organization in `fire_settings`; **no row means the defaults 10 km / 7 / 14**. The old server property `bumi.fire.radius-km` is gone.
> - **Who:** everyone who can open fire watch can read the settings (`GET …/fire/settings` returns the values plus `isDefault`, `canEdit`, `updatedAt`). Only an **organization** owner or manager may change them (`PUT …/fire/settings`), because one change reaches every farm of the organization; a farm-level manager who is only a field operator in the organization gets 403. Bad values get 400 (the web form checks the same limits first).
> - **What changes at once:** saving re-checks the dry-spell alert on every farm of the organization: raising "high" above the current spell resolves the open `FIRE_DRY_SPELL` alert, lowering it raises one. A spell that is only "at least N" (the count stopped on a day without data) neither raises nor resolves, as before. A **smaller radius hides farther hot spots at once** (the summary, the map and the day's alert count only spots within the radius); a **larger radius only finds new ones** on the next fetch, because NASA's feed reaches back 2 days.
> - **Screens:** the summary now also returns `radiusKm`, `watchDays`, `highDays` (optional for older clients), and the web disclaimer shows them ("looked for within 5 km… watch from 3 dry days, high from 9"). The web Fire watch page has a **settings card** under the figures: three number fields, "Applies to all farms of the organization", Save, "Use defaults" (saves 10/7/14), last change time, and a note that a smaller radius hides farther spots. Without edit rights the fields are greyed out with "Only an organization owner or manager can change these." After saving, the page reloads the summary. The phone needs no change: it shows the level the server sends.
> - **Tests:** `FireSettingsTest` (8: defaults, two organizations apart, 400 cases, 403 for a farm-only manager, radius 5 hides an 8 km spot, radius 20 stores a 15 km spot on the next sync, raising "high" resolves a known spell but not an "at least" one); web `FireSettingsCard.test.tsx` (4) and one more `FireWatchPage` test for the disclaimer. Fire tests 48 of 48.
> - **Reading rights (RLS):** members of the organization, or of any of its farms, may read `fire_settings`; only the server writes.

> **Update (follow-ups plan, task 5): who gets a message, and the message rows** (`050_notifications.sql`, `backend/.../notify/`). Nothing is sent to a phone yet; that is task 6 (Firebase) and task 7 (phone).
> - **Tables:** `push_tokens` (one row per phone token: owner, `android`/`ios`, language `en`/`id`, last seen; a token is unique, so a phone signed into a new user moves to that user), `notification_prefs` (one row per user, `fire` on by default; no row = on), `notification_deliveries` (one row per message per phone: event, farm, user, channel `push`/`whatsapp`, address = token, title, body, route `/fire?farmId=…`, status `pending`/`sent`/`failed`/`expired`, attempts, next try, `expires_at`, last error; unique per event + channel + address). Users can only read their own preferences; tokens and deliveries are server-only.
> - **Two new events** in the outbox (same transaction as the alert, so no alert without its event and the other way round): `FIRE_SMOKE_REPORTED` (one per patrol stop with "smoke or fire: yes"; payload seen time, reporter, note) and `FIRE_HOTSPOT_FOUND` (payload seen time, km, compass direction, count today, day). A stop resent by the phone gives no second event.
> - **When a hot spot sends a message:** the first hot spot (not low confidence) of the farm's day sends one; later ones that day send another **only if at least 2 km closer** than the nearest already sent (9 km, then 8 km → nothing; then 6 km → another). This also works after someone resolved the day's alert: the alert stays resolved, but a much closer spot still sends a message.
> - **Nothing older than 24 hours:** a smoke stop synced more than a day late, or a satellite detection made more than 24 hours ago, still raises its alert but sends no message. A message that has not gone out 24 hours after the sighting expires (task 6).
> - **Who gets it** (`RecipientQuery`, the same rules as farm access): owners and managers of the organization get every farm; supervisors and field operators only farms they are members of; the highest of the two counts. Smoke → everyone on the farm with field operator or above, **except the person who reported it**. Hot spot → supervisor and above. People who turned fire messages off, or who left the organization, get nothing. A person with two phones gets two rows.
> - **Text** follows each phone's language (`notifications_en.properties`, `notifications_id.properties`): smoke "Smoke or fire reported (farm)" / "Laporan asap atau api (farm)" with place, time in the farm's time zone and note; hot spot "Satellite hot spot near (farm)" with distance, direction (N/NE… or U/TL…), count, time, and always **"Not a confirmed fire." / "Belum tentu kebakaran."**
> - **API** (`NotificationController`, any signed-in user, about themselves): `PUT /api/v1/me/push-token` `{token, platform, locale}` (registers or moves the token to the caller), `DELETE /api/v1/me/push-token` `{token}` (only your own), `GET` and `PUT /api/v1/me/notification-prefs` `{fire}`.
> - **No network inside the outbox:** the handler only writes delivery rows, because the outbox dispatcher holds one database transaction for the whole batch. Sending is a separate worker (task 6).
> - **Tests:** `FireNotificationTest` (13: org owner without a farm row included, org field operator without a farm row not, removed user not, reporter and opted-out excluded, two phones two rows, hot spots skip field operators, smoke resent = one event, smoke 25 h old = alert without event, hot spot 9 → 8 → 6 km = 1, 1, 2 events, hot spot seen 25 h ago = alert without event, dispatching twice = no extra rows and text per language with route and expiry, hot spot text "Not a confirmed fire" / "Belum tentu kebakaran", a token registered by user B leaves user A, preferences default on and can be turned off). Fire tests 61 of 61.

> **Update (follow-ups plan, task 6): sending through Firebase** (`notify/PushClient`, `FcmPushClient`, `DeliveryWorker`).
> - **How a message leaves:** every 15 s (`DeliveryWorker`, runs when `BUMI_JOBS_ENABLED` is on) the server first marks pending rows past `expires_at` as **expired** (never sent), then takes up to 20 due rows in a short transaction (`for update skip locked`) and moves their next try 2 minutes ahead, so a second server cannot take the same rows while they are being sent. Sending happens **outside** any database transaction, through Firebase Cloud Messaging HTTP v1 (`POST /v1/projects/{project}/messages:send`, high priority on Android and iOS, 10 s timeout). Each message carries the route `/fire?farmId=…` and the farm id, so a tap can open the right Fire watch screen.
> - **Answers:** sent → `sent`. A temporary problem (quota, server error, network, our own credentials) → try again after 30 s, then 60, 120, 240; the **5th failure** marks the row `failed`. Firebase saying the token is dead — 404 `UNREGISTERED`, 403 `SENDER_ID_MISMATCH`, or 400 "not a valid FCM registration token" (checked against https://firebase.google.com/docs/cloud-messaging/error-codes) — marks the row `failed` with `TOKEN_GONE` and **deletes the token**, so that phone is not tried again. One row that crashes does not stop the others.
> - **Settings:** `BUMI_FCM_PROJECT` (Firebase project id) and `BUMI_FCM_CREDENTIALS` (path to the service account JSON, kept on the server only). If either is blank, push is off: one line is logged at start, rows stay pending and expire 24 hours after the sighting, everything else works. New server library `com.google.auth:google-auth-library-oauth2-http` turns the service account into an access token (refreshed only when it runs out).
> - **Clean-up:** a user's tokens and preferences are removed with the user (`on delete cascade` to `auth.users`).
> - **Tests:** `DeliveryWorkerTest` (8: sent once; retry waits 30/60/120/240 s and fails after 5; dead token deleted; past expiry → expired and not sent; without Firebase rows wait and then expire; a second worker during a send takes nothing; one crashing row does not stop the next; a hot spot goes all the way from the FIRMS feed to a phone of an organization owner), `FcmPushClientTest` (Firebase answer sorting). Fire and notification tests 70 of 70. A real send needs the Firebase project (task 7 step 1).

> **Update (follow-ups plan, tasks 8 and 9): fixed patrol points and daily visits** (`051_fire_patrol_points.sql`, `PatrolPointService`, `PatrolPointsCard.tsx`, `point_list.dart`).
> - **Data model:** `fire_patrol_points` stores farm checkpoints (`name` 1–100 chars, unique per farm among active points, `latitude`, `longitude`, `radius_m` default 50 checked 10–500, optional `note`, `created_by`, `created_at`, `retired_at`). Points are **retired, never deleted**, so historical patrol rounds keep their checkpoint names. `fire_patrol_stops` gains nullable `point_id` (composite FK `(point_id, farm_id)` prevents cross-farm links) and server-computed `point_distance_m`. RLS: field operators and above can read; only the server writes.
> - **Proof rule:** a stop counts as visiting a point when linked by `pointId`, even without GPS. Location is marked **proven** when `point_distance_m <= radius_m + min(accuracy_m, 50)`; stops farther away or without GPS still count as visited but show **"Place not proven"**. Multiple stops on the same day count as proven if any one of them is proven.
> - **Day & visibility rules:** visits are grouped by the **stop's own timestamp (`at`) in the farm's time zone**, not sync time, so a stop walked at 23:50 and synced after midnight still counts for the earlier day. A point created on day D is absent from day D−1; a point retired on day D remains on day D and disappears from day D+1 onward; an offline stop referencing a point retired before sync is still accepted and retains the point's name.
> - **API** (under `/api/v1/farms/{farmId}/fire`): `GET /points` (active points), `POST /points`, `PUT /points/{id}`, `POST /points/{id}/retire` (supervisor and above), `GET /points/visits?date=` (defaults to farm today; unvisited sorted first, then by name). `StopRequest` gains optional `pointId`, and `StopDto` returns optional `pointId`, `pointName`, `pointDistanceM`, `pointProven` so older phones stay compatible.
> - **Web:** `PatrolPointsCard` on the Fire watch page shows a date picker, unsynced-phones disclaimer, empty-farm guidance, "Not visited (n)" first then "Visited (n)" with "Place proven" / "Place not proven" badges, and add/edit/retire controls. `FireMap` supports `pointUnvisited` / `pointVisited` marker colours (`theme/colors.ts`) and click-to-place coordinates (`onPick`) when the form is open. Patrol stop cards show the checkpoint badge, distance in metres, and proof status.
> - **Phone:** caches visits in `fire_points` with the farm's date (`farmLocalDate`). `mergePointVisits` rolls over at the farm's midnight and merges unsynced local `fire_stop` mutations so a visited point leaves the unvisited list immediately while offline. `PointList` sorts unvisited first and nearest-first when GPS resolves; `StopForm` adds a point picker that preselects the nearest point within its radius while keeping "No fixed point" available. Older servers without the endpoint leave the screen unchanged.
> - **Small bug fixed during testing:** `PatrolService.addStop` replaced `r.answers().containsValue(null)` with `values().stream().anyMatch(Objects::isNull)` so immutable `Map.of(...)` inputs never throw `NullPointerException`.
> - **Tests:** `PatrolPointTest` (8: unvisited, 30 m proven / 400 m & no-GPS unvisited, two stops with one proven, sort order, 23:50 farm-time stop synced next day, created/retired date bounds & offline stop to retired point, foreign farm & operator write refusals, 50 m accuracy allowance cap), `FireSchemaTest` RLS check, `PatrolPointsCard.test.tsx` (3), and mobile tests in `mobile/test/fire_test.dart` (offline point merge, farm-midnight rollover, nearest-in-radius helper, older-server screen render).

> **Update (follow-ups plan, tasks 10 and 11 step 1): Canadian FWI fire weather index** (`052_fire_weather.sql`, `FireWeatherIndex`, `OpenMeteoFireWeatherClient`, `FireWeatherSyncService`, `FireWeatherCard`).
> - **Equations & equatorial factors:** pure Java `FireWeatherIndex` implements the six Canadian FWI outputs (`FFMC`, `DMC`, `DC`, `ISI`, `BUI`, `FWI`) from Van Wagner & Pickett (1985) / Van Wagner (1987), using latitude-adjusted day-length factors from `cffdrs` / Lawson & Armitage (2008) so equatorial latitudes (10°S–10°N) hold constant `Le = 9.0` and `Lf = 1.4` instead of Canadian seasonal values.
> - **Daily weather sync:** `OpenMeteoFireWeatherClient` requests hourly `temperature_2m`, `relative_humidity_2m`, `wind_speed_10m` (km/h) and `precipitation` in the farm's time zone. Noon inputs are taken at 12:00 local time and `rain_24_mm` sums the 24 hourly values ending at noon. Any day with a missing/null value is omitted; today is kept only from 13:00 local time onward so forecasts are never stored as observed.
> - **Chain & settling rules:** `FireWeatherSyncService` fetches outside any DB transaction (92 days on first run, at least 3 days on later runs) and recomputes forward from the first changed day. A missing day **never** gets guessed — it restarts the chain from `START (85, 6, 15)` with a new `chain_start`, flagged `settling = true` for 52 days (the drought code time lag). Runs hourly inside `FireSyncWorker.scheduledRain` wrapped in `try/catch`, so a weather-index error never blocks rain sync.
> - **API & storage:** `fire_weather_days` (PK `(farm_id, weather_date)`, RLS read for `field_operator`, backend writes only). `FireSummaryDto` gains nullable `fireWeather` (latest row, 6 codes, 4 noon inputs, `settling`, chronological `history` up to 14 days).
> - **Screens:** Web adds an FWI KPI tile (`–` when missing, never `0`) and `FireWeatherCard` showing all 6 codes, noon weather inputs, plain driver explanation, "Still settling" notice, "Old data" warning (>2 days behind `asOf`), and a Recharts 14-day line chart styled with CSS variables. Phone `FireCard` shows one concise FWI line with `–` when absent, `still settling`, and `old data` notices. **No low/moderate/high/extreme danger class is shown** until Indonesian limits are confirmed (task 11 step 2).
> - **Tests:** `FireWeatherIndexTest` (3: published April test row ±0.1, constant equatorial `Le`/`Lf`, finite non-negative extremes at 100% RH / 0 wind / 200 mm rain), `FireWeatherSyncTest` (5: parser noon/24h/missing/13:00 cutoff, 92-day backfill & forward recompute, gap restarts chain & 52-day settling flag, no-coords skip, worker failure isolation), `FireSchemaTest` RLS check, `FireApiTest` (`fireWeather` null and chronological history), `FireWatchPage.test.tsx` (null shows `–`, 6 codes + settling + stale without class), and `FireCard` widget test in `mobile/test/fire_test.dart`.
> - **Still needs a person (task 11 steps 2–3):** confirm Indonesian class limits with an agronomist or BMKG source and compare one farm's values against BMKG's public FWI map.

> **Update (follow-ups plan, task 7 code): fire messages on the phone** (`mobile/lib/core/push/push_service.dart`, `features/notifications/push_widgets.dart`).
> - **Firebase on the phone:** packages `firebase_core` and `firebase_messaging`. Android asks for `POST_NOTIFICATIONS` (Android 13+). Android `applicationId` is `com.bumi.agropastura.dev` for `debug`/`profile` and `com.bumi.agropastura.prd` for `release` (iOS `com.bumi.agropastura`) (namespace stays `com.bumi.agropastura.bumi_mobile`). The Google services Gradle plugin is applied **only when a `google-services.json` naming a `com.bumi.agropastura.` app exists** in `android/app/` or `android/app/src/{debug,profile,release}/`, and Firebase client configs are gitignored (`**/google-services.json`, `**/GoogleService-Info.plist`), so without them the app builds and runs with push off (desktop, web and tests are always off). **The app ID changed on 28 December 2026, so push is off until new Android apps `com.bumi.agropastura.dev` and `.prd` are added in the Firebase console and their files downloaded.** A debug APK with the old files builds, with push off. The phone uses Firebase registration tokens, because the server sends by token; the newer installation-id API in `firebase_messaging` 17 needs a manifest opt-in and turns tokens off, so it is not used yet.
> - **When the phone asks:** never at app start. The first time the **Fire watch** screen opens the app asks once for permission (remembered in the secure store; asked again after sign-out because the store is wiped). Later the user can tap **Allow** in Profile → Preferences.
> - **Token:** sent to `PUT /api/v1/me/push-token` with platform and the app language after an online sign-in (only if permission is already given), right after the user allows messages, whenever Firebase gives a new token, and when the language is switched (so message text follows the app language). Sign-out first tries `DELETE /api/v1/me/push-token` (5 s limit, failures ignored, e.g. offline) and then **always** deletes the Firebase token, so the phone stops getting the old user's messages even if the server was not reached.
> - **Profile tile "Fire messages":** with permission, a switch for `fire` in `/me/notification-prefs` (shows a "could not save" note when offline). If the user refused, a hint says to allow notifications in the phone settings. If Firebase is not set up in this build, a hint says phone messages are not set up.
> - **Receiving:** tapping a message (app closed or in the background) switches to the message's farm if the user has it and opens Fire watch (new route `/fire`). A message while the app is open shows a banner with **Open** and starts a sync, so the new stop or hot spot shows up. A tap before sign-in is ignored.
> - **Tests:** `mobile/test/push_test.dart` (11): token after sign-in and on refresh; nothing before permission; sign-out deletes on server and in Firebase; offline sign-out still deletes in Firebase; refusal asked once and nothing sent; allowing sends at once; no Firebase config is safe; profile hint for refused and for not set up; tap opens Fire watch for that farm (also from a cold start); open-app banner and sync. Still needs: `src/release/google-services.json` for release builds, server `BUMI_FCM_PROJECT` / `BUMI_FCM_CREDENTIALS`, and the real phone-to-phone timing check (step 4).

Early warning for dry-season fire: nearby satellite hot spots, days without rain, and patrol rounds with proof.

**Not yet verified with real services:** the FIRMS column names were not checked against NASA's attribute table (the site refused automated reading); the parser reads by header name and records a failure if they differ. No patrol has been walked on a real phone.

- **Dry days.** An hourly job stores each farm's daily rain from Open-Meteo (first run backfills 60 days). A measured field reading in any zone also counts and can only make a day wetter. A dry day has less than 1 mm. The count runs back from yesterday in the farm's time zone; a day with no data stops it and shows "at least N". Levels: normal below 7 days, watch from 7, high from 14 (our own defaults, not an official standard). Reaching high raises one farm-level `FIRE_DRY_SPELL` alert per dry spell; rain resolves it.
- **Hot spots.** Every 3 hours the server asks NASA FIRMS (VIIRS S-NPP, NOAA-20, NOAA-21 near-real-time) for detections and keeps those within the organization's radius (default 10 km, see the task 4 update above) of the farm point, with distance and compass direction. New detections that are not low confidence raise one critical `FIRE_HOTSPOT` alert per farm per day. A hot spot is never called a confirmed fire. Set `BUMI_FIRMS_MAP_KEY` (free, https://firms.modaps.eosdis.nasa.gov/api/map_key/); without it the screens say the feed is not set up and the rest still works. A failed fetch keeps older results and says so.
- **Patrols (phone).** Home shows a fire watch card when field operations is on. Fire watch screen: Start patrol, Add stop wherever the crew stands, Finish. Each stop takes GPS automatically (or is saved as "no location"), five yes/no questions that must all be answered (smoke or fire seen, dry fuel, fire break clear, water source usable, people burning nearby), a note and up to 3 photos. "Smoke or fire: yes" needs a photo or note and raises a critical alert once synced, and (task 5) queues a message for everyone else on the farm; phones receive it once tasks 6 and 7 are live. Everything queues offline with phone-made ids, so resending is harmless; photos wait for their stop. An unfinished patrol survives a restart.
- **Web.** New "Fire watch" menu (one farm at a time): dry days, risk level, hot spot count and last update, map and table of hot spots, patrol list, and a patrol's stops with map, answers, notes and photos. The web does not create patrols.
- **API** (`/api/v1/farms/{farmId}/fire`, field operator and above, needs the field operations module): `GET summary`, `GET patrols`, `GET patrols/{id}`, `POST patrols`, `POST patrols/{id}/stops`, `POST patrols/{id}/finish`. Photos use the existing upload with subject `fire_stop`. Users can only read the new tables (RLS); the backend writes.
- **Settings:** `BUMI_FIRE_ENABLED` (default true), `BUMI_FIRMS_MAP_KEY`, `BUMI_FIRMS_URL`, and for push messages `BUMI_FCM_PROJECT`, `BUMI_FCM_CREDENTIALS` (task 6). Open-Meteo's free tier is for non-commercial use.
- **Migration:** numbered 034, after `033_irrigation_plan_cancel.sql`.
- **Map colours:** the fire map marker colours are kept in `frontend/src/theme/colors.ts`, like every other colour in the web app.

</details>

---

<a id="area-h"></a>

### 🌾 Crops, Harvest & Compliance

What grows, what was harvested, and whether it was allowed to be.

<a id="s-2-26"></a>

#### ✅ 2.26 Crop and Herd Records in the Field

Offline forms for scouting, harvest, feeding, weighing, treatment, births, deaths and moves. The server refuses milk, eggs or sales from a treated or quarantined herd.

<details>
<summary>Technical detail</summary>

*First recorded as: Mobile Phase 3 — Core Agricultural Operations (`014_core_operations.sql`, `mobile/lib/features/ops/`)*

**Data**
- Append-only `crop_observations` (EC, pH, dissolved oxygen, water temperature, pest/disease, severity), `harvest_reports` (kg, t, bunch, crate, piece; grade) and `livestock_events`.
- `livestock_pens` (with quarantine pens), `animal_groups` ($\text{head count} = \text{initial} + \text{births} - \text{deaths} - \text{live output}$), `quarantine_holds`. Seed `009_core_operations_seed.sql`.

**API** (`/api/v1/farms/{farmId}`; scopes `crop` / `livestock` and matching tenant modules)
- `POST /crop-observations`, `/harvest-reports`; `GET /irrigation-lines`.
- `GET|POST /pens`, `/animal-groups` (create: supervisor+); `POST /animal-groups/{id}/events` (feeding, weighing, health, treatment, vaccination, birth, mortality, movement, output); `POST .../quarantine` and `.../quarantine/release` (supervisor+).
- `409` with reason: milk/egg/live output during a withdrawal period or quarantine, moving a quarantined group out of quarantine pens, head count below zero. Holds are judged by the time the event happened. Events are idempotent on a client UUID.
- Irrigation plans (supervisor+) and actual irrigation events stay separate endpoints and screens.

**Mobile**
- One field-driven form for: daily reading, actual irrigation, irrigation plan, scouting, harvest, feeding, weighing, health/treatment/vaccination, output, birth/death, movement. All queued offline.
- Blank numbers stay missing, never `0`. Held herds show a warning. A refused treatment, movement, birth or death holds that herd's later records; a refused output or crop record does not.
- Saving a daily reading replaces the zone's entry for that day (form says so).

**Limits:** not tried on a physical device. The first limits are gone: animals are registered ([§2.30](#s-2-30)), pre-harvest and late withdrawal checks exist ([§2.67](#s-2-67)), and the web handles quarantine ([§2.69](#s-2-69)).
**Plan:** `docs/superpowers/plans/2026-12-23-mobile-phase3-core-ops.md`.

</details>

<a id="s-2-63"></a>

#### ✅ 2.63 Oil Palm Harvest (Panen)

Oil palm harvest per block: bunches, average bunch weight, yield per hectare, losses, harvest rotation and figures per planting year. Unweighed harvests never distort the average.

<details>
<summary>Technical detail</summary>

*First recorded as: Oil Palm Harvest (Panen) (`036_oil_palm_harvest.sql`, `backend/.../palm/`, web, mobile)*

- **Database (`supabase/migrations/036_oil_palm_harvest.sql`):**
  - Added nullable `planting_year` (`1950..2100`) and `target_rotation_days` (`1..60`) on `blocks` (mapped in `Block.java`).
  - Added append-only `palm_harvest_entries` (`forbid_mutation()` trigger, RLS read-only `field_operator+`, composite `(block_id, farm_id)` and `(zone_id, farm_id)` FKs, indexes on `(farm_id, harvest_date desc)` and `(farm_id, block_id, harvest_date desc)`).
  - Client-generated `id` enables safe offline idempotent retries. Optional `total_weight_kg`, `unharvested_bunches`, `uncollected_bunches`, `loose_fruit_loss_kg`, `harvester_name`, and `note` stay `NULL` when unrecorded — never coerced to `0`. Observed `0` bunches or `0` losses are valid.
- **Pure Math & Zero-vs-Missing Integrity (`PalmHarvestMath.java`):**
  - **ABW / BJR (`kg/bunch`):** divides summed `total_weight_kg` strictly by bunches from **weighed entries only**, so unweighed entries never dilute average bunch weight.
  - **Yield (`t/ha`):** `totalWeightKg * 10 / areaM2` (`null` when weight or positive area is missing). For planting-year cohorts and farm totals, yield aggregates strictly across blocks that have **both** weighed kg and positive area.
  - **Harvest rotation:** deduplicates distinct harvest dates in the selected period to compute `avgRotationDays` and `latestRotationDays`; computes `daysSinceLastHarvest` from all-time latest harvest `<= to` and flags `rotationOverdue` when `daysSinceLastHarvest > targetRotationDays`.
  - **Losses & Loss %:** `totalBunchLosses = unharvested + uncollected` (`null` if both unrecorded); `lossRatePct = totalBunchLosses * 100 / (harvestedBunches + totalBunchLosses)`.
  - **Planting-year cohorts:** ascending `byPlantingYear` aggregation with unassigned (`null`) blocks grouped last.
- **Backend API (`PalmHarvestController.java`, `PalmHarvestService.java`, `PalmHarvestDtos.java`):**
  - Gated by `crop_plantation` tenant module; writes also require `crop` scope.
  - `GET /api/v1/farms/{farmId}/palm-harvest/blocks` (`field_operator+`)
  - `POST /api/v1/farms/{farmId}/palm-harvest/blocks/{blockId}/profile` (`supervisor+`, updates `plantingYear`, `targetRotationDays`, optional `areaM2`, optional `palmCount`)
  - `GET /api/v1/farms/{farmId}/palm-harvest/entries` (`field_operator+`, optional `blockId`, `from`, `to`, `limit`)
  - `POST /api/v1/farms/{farmId}/palm-harvest/entries` (`field_operator+`, atomic `Idempotency-Key` support via `IdempotencyService.executeAtomic`)
  - `GET /api/v1/farms/{farmId}/palm-harvest/summary` (`field_operator+`, defaults to last 90 days in farm timezone)
  - DTOs registered in `ContractTest.java`.
- **Web UI (`frontend/src/components/PalmHarvestPanel.tsx`, `frontend/src/lib/palmHarvest.ts`):**
  - Added **Palm harvest / Panen sawit** navigation view (`AppShell.tsx`, `App.tsx`, `Sprout` icon, single-farm scope).
  - Date-range filter + 5 KPI cards (Total bunches, Weighed FFB t, ABW/BJR kg, Yield t/ha, Bunch losses + loss rate %; missing values display `—`).
  - 3 tabs: **By block** (yield, ABW, losses, rotation avg/latest, overdue badge, inline `supervisor+` block profile editor), **By planting year** (cohort table + Recharts yield bar chart), and **Harvest log** (idempotent panen entry form keeping blank optionals `null` + recent entries table).
  - Full 65/65 EN/ID localization parity (`en.ts`, `id.ts`).
  - **Palms per hectare and yield per palm:** migration `081_block_palm_count.sql` adds nullable `blocks.palm_count` (must be above 0). The block profile editor has a new **Palms on block** field; a blank value keeps the stored count (it cannot be cleared from the screen). The **By block** table gains three columns: **Palms**, **Palms/ha** (`palmCount * 10000 / areaM2`, 1 decimal) and **Yield (kg/palm)** (weighed kg in the chosen period / `palmCount`, 2 decimals). Palms/ha needs a count and an area; kg/palm needs weighed kg and a count; otherwise the cell shows `—`. The count is a manual figure on the block and is not tied to the plantation stands' palm-count ledger. API: `palmCount` (1..1,000,000) in the profile request; `palmCount` on `PalmBlockDto`; `palmCount`, `palmsPerHa`, `kgPerPalm` on `PalmBlockSummaryDto`. Tests: `PalmHarvestMathTest` (both formulas and their null cases), updated `PalmHarvestPanel.test.tsx` fixtures.
- **Mobile UI (`OpsAction.palmHarvest`):**
  - Offline caching of farm blocks (`palm_block` via `api_client.dart` + `field_work_controller.dart`), append-only sync policy (`sync_engine.dart`).
  - New **Oil Palm Harvest / Panen Kelapa Sawit** tile inside `FieldOpsLauncherScreen` (`crop_plantation` + `crop` scope) opening `OpsScreen` with `TriStateNumberField` for optional weight & loose-fruit losses and `0`-valid integer fields for bunch counts & unharvested/uncollected losses. Mapped in `SyncSheet` and `ProfileScreen`, full EN/ID ARB parity.
- **Verification:**
  - `PalmHarvestMathTest` (direct `javac`/`java` JUnit runner, 5/5 passed).
  - Frontend: `PalmHarvestPanel.test.tsx` (3/3 passed), `tsc -b && vite build` passed, `palm.*`/`nav.palm` EN/ID keys 65/65 match.
  - Mobile: `flutter gen-l10n` & `flutter analyze --no-pub` 0 issues; EN/ID ARB parity 621/621 match (`palm_harvest_test.dart` added; `flutter test --no-pub` currently blocked on this host by Dart 3.12 vs `pubspec.yaml` `^3.14.0`).

</details>

<a id="s-2-67"></a>

#### ✅ 2.67 Waiting Periods after Spraying and Treatment

After spraying, the zone is on hold until the waiting days are over. A harvest inside that time is refused on the web; from an offline phone it is accepted and flagged. Late records are checked backwards, for crops and for treated animals.

<details>
<summary>Technical detail</summary>

*First recorded as: Compliance Locks: Pre-Harvest Interval and Late-Recorded Withdrawal (`029_compliance_locks.sql`)*

Advisory and record gates only. No treatment, harvest or livestock event is ever changed or deleted. All day checks use the farm's calendar (`farms.timezone`), both ends included.

**Crop treatments**
- `POST /api/v1/farms/{farmId}/zones/{zoneId}/treatments` (`field_operator`+, `crop` scope, `Idempotency-Key`): product, time applied, `phiDays` (required, 0 to 3650), optional inventory item and notes. The server stores the farm-local `applied_date` and `phi_until_date`. `GET` returns the treatments and `activePhiUntilDate`. Zone summaries carry the same date.
- `crop_treatments` and `compliance_conflicts` are append-only, readable by farm members, written only by the backend. `harvest_reports` stays immutable; a harvest inside an interval is linked in `compliance_conflicts`.

**Harvest gate**
- A harvest inside an interval sent without `X-Client-Platform: mobile` answers `409` with code `PHI_HOLD_ACTIVE`, `phiUntilDate` and `treatmentId`.
- From mobile (offline sync) it is stored (`201`), linked, and raises `CRITICAL` `PHI_CONFLICT_ON_HARVEST`. A retry of a stored harvest always succeeds.
- A treatment that arrives after the harvest raises `CRITICAL` `RETROACTIVE_PHI_CONFLICT`. Harvest and treatment of one zone are serialised.

**Late-recorded livestock withdrawal (`WithdrawalAuditService`)**
- When an event with withdrawal days is recorded, the herd's `output`, `sale`, `cull` and `transfer_out` events inside the period are found, following moved heads into receiving herds, including through further moves. Later produce, sales, culls and moves are checked against earlier treatments too, so records on a receiving herd are caught in any order.
- One `CRITICAL` `RETROACTIVE_WITHDRAWAL_CONFLICT` per treatment, with `eventIds` and `downstreamGroupIds`. A resolved alert opens again only if a new event turns up.

**Closing compliance alerts**
- Only a supervisor or above, with a non-blank reason. Calculation runs skip them and a database trigger refuses a system close.

**Mobile**
- New "Crop Treatment (Spray)" field action, queued offline and sent in zone order before later harvests. The harvest form warns while an interval runs, from the cached zone date or a treatment still queued, and still saves.

**Web**
- Hold badge on the zone list and zone header, a "Crop treatment" form in Field Setup, and words for the new alert codes (EN/ID). Resolving a compliance alert needs a note.

</details>

<a id="s-2-75"></a>

#### ✅ 2.75 Harvest Reconciliation

Compares what the crew counted in the field (both oil palm harvest entries and general harvest reports), what went on each truck, and what the mill weighed, to show where fruit goes missing. Built end to end across database (`041_harvest_reconciliation.sql`), calculation engine, API, web page, and offline phone forms.

<details>
<summary>Technical detail</summary>

*`041_harvest_reconciliation.sql`, `backend/.../harvest/`, `backend/.../palm/`, `engine/modules/harvest/`, `frontend/src/components/HarvestPanel.tsx`, `mobile/lib/features/harvest/`. Plan: `docs/superpowers/plans/2026-12-25-harvest-reconciliation.md`.*

**Records & views** (append-only: a correction is a new row with `corrects_id`, a cancellation sets `voided = true`; `root_id` stays fixed for the whole chain)
- `mills`, `bunch_weights`, `harvest_settings` (latest `created_at` wins), `truck_loads`, `truck_load_lines`, `mill_tickets` (enforcing `tare_kg >= 0`, `net_kg = gross_kg - tare_kg > 0`, and `deduction_kg <= gross_kg - tare_kg`), and `harvest_write_offs`.
- `041` preserves older subject types (`herd_pen` from `031` on `calculation_runs`, `calculation_results`, `calc_jobs`; `fire_stop` from `034` on `attachments`) and adds `truck_load`, `mill_ticket`, and lineage refs (`truck_load`, `mill_ticket`, `bunch_weight`).
- `palm_harvest_entries` gained `corrects_id`, `voided`, and same-farm FK `(corrects_id, farm_id)` plus `current_palm_harvest_entries`. `PalmBlockDto` and `PalmBlockSummaryDto` expose each block's active `zones` so web and phone auto-fill single-zone blocks and require a zone on multi-zone blocks.
- Combined count views (`security_invoker = true`): `placed_palm_harvests` fills null `zone_id` when a block has exactly one zone; `current_harvest_counts` unions placed palm entries with `bunch` harvest reports (palm wins when both exist for the same zone and day); `unplaced_palm_harvests` collects palm entries on multi-zone blocks without a zone so `HarvestRunner.block` marks `harvest_date .. harvest_date + uncollected_days` as `notComparedDays` instead of raising false `HARVEST_OVERLOADED`.

**Calculations & review**
- `harvest.trip@1`: $W_{\text{exp}} = \sum (\text{bunches} \times \text{avg\_kg})$; $\text{gap\_pct} = \dfrac{W_{\text{net}} - W_{\text{exp}}}{W_{\text{exp}}} \times 100$. Alerts: `HARVEST_WEIGHT_GAP` (> 3% WARNING, > 10% CRITICAL, exclusive), `HARVEST_TICKET_MISSING` (> 24 h), `HARVEST_NOT_INDEPENDENT` (same original recorder across loads and either palm entries or harvest reports, tracing `corrects_id` back to the root row). Thresholds are placeholder rows in `calc_config_versions`.
- `harvest.block@1`: FIFO comparison of `current_harvest_counts` against loaded bunches and `harvest_write_offs`. Alerts: `HARVEST_NOT_COLLECTED` (> 2 days overdue) and `HARVEST_OVERLOADED`.
- **Review & write-off (`HarvestReviewService`):** closing any `HARVEST_*` alert requires a reason (`miscount`, `spill`, `rotten`, `theft_suspected`, `other`; free text is stored as `other: <text>`). Reviewed gap/overload signatures stay closed (`AlertScope.blocked`) until facts change; live alerts are never blocked so their numbers stay current. Resolving `HARVEST_NOT_COLLECTED` inserts a `harvest_write_offs` row from `details.overdueBunches` in the same transaction and re-queues `harvest.block`.

**Access & visibility**
- Database RLS restricts `mill_tickets`, `bunch_weights`, `harvest_write_offs`, `harvest_settings`, and `attachments` for `mill_ticket` to `supervisor`+.
- API guards hide `HARVEST_*` alerts (`AlertService.list(..., includeHarvest)`), harvest alert transitions (`ApiController.alertTransitions`), harvest runs (`ApiController.runDetail`), and `mill_ticket` attachment downloads (`FieldOpsController.content`) from field operators while still allowing operators with `crop` scope to upload ticket photos. `QueryService.zoneSummaries` and `SpatialQueryDao` (zone `alert_count` and digital twin timeline) exclude `HARVEST_%` alerts.
- `CropOpsService.harvests` reads `current_harvest_reports` so corrected and cancelled reports no longer appear.

**API** (`/api/v1/farms/{farmId}`): `mills`, `bunch-weights`, `harvest-settings`, `truck-loads` (`?open=true`), `mill-tickets`, `harvest-reconciliation?from&to` (<= 92 days; photos span the ticket's entire `root_id` chain; fixed query count; `beyondLimit` from `flags.alertCodes`; `weighedBeforeLoaded` and `excluded` from `provenance`), and `truck-loads/{rootId}/history` (all versions oldest first with `user_profiles.display_name` and latest trace).

**Web & phone screens (EN/ID)**
- **Web (`HarvestPanel.tsx`, view `Harvest`, hidden from field operators & `#/harvest` redirected):** tabs for **Trips**, **Blocks**, **Field counts** (lists both palm entries and harvest reports with Correct and Cancel), **Payment** ([§2.76](#s-2-76)), and **Setup** (mills, bunch weights, start date). Drawer shows ticket photos, `TraceSteps`, history, reason picker on alert resolve, ticket entry/correction, and Cancel record confirmation. Polls every 15 s while any row is calculating.
- **Phone (`truck_load_screen.dart`, `mill_ticket_screen.dart`):** offline `appendOnly` queue sharing group `load:<loadId>` (`truck_load` sets `holdOnRefusal: true`). `AttachmentUploader` holds `mill_ticket` photos until their ticket record (`localId`) has synced. Swapped weights (`gross <= tare`) disable Save with an inline error. Zero gap or price info shown on the phone.

**Tests:** `HarvestSchemaTest`, `HarvestTripGoldenTest`, `HarvestBlockGoldenTest`, `HarvestCountsTest`, `HarvestRecordApiTest`, `HarvestRunTest`, `HarvestReviewTest`, `HarvestVisibilityTest`, `HarvestReconciliationApiTest`, `PalmHarvestPanel.test.tsx`, `DeliveryPanel.test.tsx`, `palm_harvest_test.dart`, `harvest_test.dart`.

**Known limits:** thresholds are placeholders awaiting field review; `HARVEST_TICKET_MISSING` arrives 24–48 h after loading via the daily run; fruit cut before the start date and loaded after it can raise a false `HARVEST_OVERLOADED`.

</details>

<a id="s-2-76"></a>

#### ✅ 2.76 Fresh Fruit Bunch Delivery (Grading & Ticket Prices)

Records mill grading cuts and ticket prices on weighbridge tickets and calculates expected pay per trip on the fly. Payment figures are never stored and are hidden from operators and the phone app.

<details>
<summary>Technical detail</summary>

*`046_fruit_delivery.sql`, `backend/.../harvest/{DeliveryMath,DeliveryService,DeliveryController}.java`, `frontend/src/components/DeliveryPanel.tsx`, `frontend/src/lib/delivery.ts`, `mobile/lib/features/harvest/`. Plan: `docs/superpowers/plans/2026-12-26-fruit-bunch-delivery.md`.*

**Note on migration numbering:** `046_fruit_delivery.sql` must run after `041_harvest_reconciliation.sql` because both tables hold foreign keys referencing `mill_tickets(id, farm_id)`.

**Data (`046_fruit_delivery.sql`, append-only)**
- `mill_ticket_gradings(ticket_id, farm_id, reason, kg, percent, recorded_by, created_at)`: keyed to the exact ticket version (`ticket_id`), PK `(ticket_id, reason)`. Six allowed reasons: `unripe`, `rotten`, `long_stalk`, `dirt`, `water`, `other`. `kg > 0`, optional `percent` in `(0, 100]`. When provided on `POST /mill-tickets`, duplicate reasons are refused (400) and `sum(kg)` must equal `deductionKg` exactly via `BigDecimal.compareTo` (400: `grading rows must add up to the deduction`). RLS: `supervisor`+.
- `ticket_prices(id, farm_id, ticket_root_id, price_per_kg, currency='IDR', priced_on, note, corrects_id, voided, recorded_by, created_at)` with `created_at default clock_timestamp()` and view `current_ticket_prices`. Linked to `ticket_root_id` so correcting a ticket keeps its price (and flags `changedSincePriced = true` when `ticket.created_at > price.created_at`), while cancelling and entering a brand-new ticket loses the old price (`no_price`). RLS: `supervisor`+ AND scope `commerce`.

**Formulas & statuses (`DeliveryMath`)**
- $\text{payable\_kg} = \text{net\_kg} - \text{deduction\_kg}$ (null if either is null).
- $\text{amount} = \text{payable\_kg} \times \text{price\_per\_kg}$, rounded `HALF_UP` to 2 decimals (null if either is null).
- Pay status priority (lowercase JSON): `no_ticket` → `no_deduction` ("Cut not entered") → `no_price` ("Not priced") → `priced`. Missing deduction is never treated as zero; explicit `0` is known.
- Totals in `GET /fruit-deliveries`: `netKg` covers all trips with a ticket; `deductionKg` / `deductionPct` cover only trips with a known cut; `payableKg` / `amount` / `avgPricePerKg` cover only priced trips. Empty backing sets return `null`, never `0`.

**Access & API**
- `GET /api/v1/farms/{farmId}/fruit-deliveries?from&to` (<= 92 days) and `POST /api/v1/farms/{farmId}/ticket-prices` require `supervisor`+, scopes `crop` AND `commerce`, and module `crop_plantation` (`commerce_b2b` is **not** required).
- No price or amount fields are returned by `/harvest-reconciliation` or `/truck-loads`, and no price field exists on the phone app. Never reads or writes `calculation_*` tables.

**Web & phone screens (EN/ID)**
- **Web:** `HarvestPanel.tsx` adds a **Payment** tab gated by `canSeePayment(scopes)` loaded from `api.bootstrap()` (hidden until loaded or on error). `DeliveryPanel.tsx` shows KPI totals (`priced of total`, net, cut %, expected amount, avg price), grading cut totals by reason, and trip table with a drawer showing the ticket photo beside figures plus **Add price** / **Correct price**. Ticket entry/correction shows live `gradingDifference` and disables Save until rows match the cut.
- **Phone:** `mill_ticket_screen.dart` adds a collapsible **Cut details (optional)** section for the six reasons (`kg` + optional `%`). `buildMillTicket` returns null if grading rows do not match `deductionKg`, omits `grading` when empty, and omits `percent` when blank.

**Tests:** `DeliveryMathTest` (7), `TicketGradingTest` (7), `DeliveryApiTest` (5), `DeliveryPanel.test.tsx` (2 delivery + 3 harvest tests), `harvest_test.dart` (6 tests incl. `ticketPhoto_waitsForItsTicket` & EN/ID swapped-weight widget test).

**Before full rollout / real-ticket checklist:** check 3–5 real tickets per mill to verify whether (1) one trip can have two tickets, (2) any mill gives cuts only as percent without kg, (3) freight or tax is deducted on the same ticket, or (4) any cut reason falls outside the six listed.

**Not included:** freight, tax, invoices, contracts, price lists, two tickets per trip, or OCR reading of ticket photos.

</details>

---

<a id="area-i"></a>

### 🐄 Livestock

Animals one by one or per herd, with a head count that always adds up.

<a id="s-2-30"></a>

#### ✅ 2.30 Animals, Breeding, Weights, Feed and Grazing

Animals with ear tags, parents, matings and births; weights and daily gain; rations, feeding from stock and grazing. A herd can never drop below zero or below its number of tagged animals.

<details>
<summary>Technical detail</summary>

*First recorded as: H2 / D3 Livestock Intelligence (`017_livestock.sql`, `backend/.../livestock/`)*

Individual animals, head changes, weighing and ADG/FCR, rations, feeding, breeding and grazing. The web screens are in [§2.69](#s-2-69).
- **One herd registry and one ledger:** herds are the `animal_groups` of [§2.26](#s-2-26), created and listed through `/animal-groups`. Every head change, weighing and feeding is a `livestock_events` row, so the mobile app and the livestock API see the same head count.
- **Head count:** `initial_head` plus every event. The sign of each event is defined once, in the SQL function `livestock_head_delta`. New event types: `purchase`, `sale`, `cull`, `adjustment` (signed, needs a reason), `transfer_in`, `transfer_out`. A death is stored as `mortality`.
- **Head count rules (both APIs):** never negative on any day, and never below the number of registered active animals. So on a fully tagged herd a death or live-animal sale must name the animal (see below), otherwise it is refused with `409`.
- **Mobile animal picking:** the app downloads the tagged animals with the herds, so it works offline. On a death or a live-animal sale the crew can pick a tag; the head count is then fixed at 1 and the animal becomes `dead` or `sold`. "Not a tagged animal" keeps the old count-only report. Animals already named in a report waiting to sync are not offered again. The server refuses an animal that is in another herd or already gone, and it shows in the conflict list with its tag (EN and ID).
- **Quarantine and withdrawal:** sales are refused under a quarantine hold or a treatment withdrawal period. Moving heads out of such a herd is refused too, so a lock cannot be avoided by moving animals to a clean herd. Culling is refused during a withdrawal period but allowed under quarantine (disease control). A backdated event is refused if a lock overlaps any part of that day.
- **Dates:** the day of an event is the farm's calendar day (`farms.timezone`), for both APIs.
- **Animal registry (`lvs_animals`):** ear tag (unique per farm), optional RFID (unique per organization), sex, birth date, dam and sire. Only the current herd and status (`active`, `sold`, `dead`, `culled`) can change. Registering identifies a head already counted.
- **Movements:** heads or one named animal move between herds of the same species as a paired `transfer_out` / `transfer_in`. This differs from the mobile `movement` event, which moves a whole herd to another pen.
- **Breeding and calving:** matings (natural or AI) store an expected due date from species gestation (cattle 283, buffalo 310, goat 150, sheep 147, pig 114 days). A birth adds the live born to the dam's herd and registers tagged offspring with lineage.
- **Birth and heat calendar:** `GET /farms/{farmId}/livestock/breeding-calendar` (same read rule as the mating list) returns dates computed from the recorded matings; nothing new is stored. For each dam only the **latest** mating counts, and only while no offspring of that dam has been registered with a birth date on or after that mating. Per dam: a **heat check** at mating date + one oestrous cycle (cattle, buffalo, goat, pig, horse 21 days; sheep 17), the day she would return to heat if not pregnant, and the **expected birth** (the stored due date). Species without a cycle (for example rabbit) get no heat check; species without a gestation figure get no due date. A heat check stays listed 7 days after its date, an overdue birth 60 days, then both drop. Dams that are no longer active are left out, and so are matings older than 400 days. A birth that was only counted (no tagged offspring) cannot close a mating, so its dates stay until they age out. Web: **Livestock → Operations → Breeding** shows the calendar above the mating records (date, dam tag, what, and a badge: today, in N days, N days ago), in English and Bahasa Indonesia. Tests: `LivestockMathTest` (cycle length, date order, latest mating only, delivered dams, grace windows, species without figures).
- **Weighing, ADG and FCR:** stored as average kg per head, like the mobile weighing form, so both sources count. Mobile weighings carry no sample size: on a day that has sized samples only those are used. ADG compares the first and last weighing days; $FCR = \dfrac{\text{feed (kg)}}{\text{gain per head} \times \text{mean head count of those days}}$, and is an estimate.
- **Rations and feeding:** ration plans give kg per head per day per feed item and the herd's daily need. A feeding through this API also draws the quantity from D6 inventory (FEFO) in the same transaction and needs a mass unit. Mobile feedings in kg count toward FCR but do not draw stock. The same feed logged in both places counts twice; record it once.
- **Grazing rotation:** enter and exit a paddock (`blocks`), one at a time per herd. Pens ([§2.26](#s-2-26)) are housing.
- **Aquaculture:** `fish` herds are refused unless `bumi.livestock.aquaculture-enabled=true` (default off), on both APIs.
- **Safety of retries:** head events, movements, births, weighings and feedings accept an `Idempotency-Key` header.
- **API (`/api/v1/farms/{farmId}/livestock`):** `animals`, `head-events`, `movements`, `matings`, `births`, `weighings`, `rations`, `feedings`, `grazing` (and `grazing/{id}/exit`), `groups/{groupId}/ration`, `groups/{groupId}/performance`. Reads need `field_operator`; writes need the `livestock` scope and module; feeding also needs `inventory`. Registry, rations, matings and purchase/sale/cull/adjustment need `supervisor`.
- **Tests:** `LivestockMathTest` (pure) and `LivestockApiTest` (DB-backed), including shared head count between both APIs and the quarantine and withdrawal locks.
- **Changed from the first D3 design:** species are those of [§2.26](#s-2-26) (chickens, ducks and quail are `poultry`; no shrimp) and herds have no purpose field. A local database that was made with the first draft must be rebuilt.
- **Not done:** phone screens for registry, breeding, rations and grazing, herd purpose (meat, dairy, ...), vet records other than vaccination ([§2.72](#s-2-72)) (D8), milk/egg/wool output lots (D4), and grazing capacity rules.

</details>

<a id="s-2-61"></a>

#### ✅ 2.61 Qurban Planner

For Idul Adha: which animals will be old and heavy enough on the date, and which buyer reserved which one. A planning aid, not a certificate.

<details>
<summary>Technical detail</summary>

*First recorded as: Qurban Planner (`035_qurban_planner.sql`, livestock API, web Livestock page)*

Planners can set an Idul Adha target date and species, then compare active registered animals against required age and projected weight.

- **Persisted plans.** `lvs_qurban_plans` stores plan name, target date, species, minimum age, minimum weight and assumed daily gain (`adg_kg_day`). Plans are farm-scoped and listed newest target date first.
- **Age fit.** Age is measured in completed calendar months on the target date. A missing birth date leaves age unknown and prevents a fit result.
- **Weight projection.** The latest individual weighing in kg, dated on or before the earlier of the farm's current day and the target day, supplies the baseline. Projected weight = measured weight + assumed gain × days from weighing to target. Group averages are never substituted. Weight and age checks are planning estimates, not health or Qurban certification.
- **Buyer reservation.** Supervisors and above with the livestock scope can reserve eligible animals in current plans and cancel reservations. `lvs_qurban_reservations` stores the buyer name and optional contact; contacts are not exposed through direct user DB reads. One active hold per animal per plan is enforced by a partial unique index. Cancellation frees the spot without deleting history.
- **Web UI and API.** Select a farm and open Livestock to create or view a plan, see weighing dates, compare projected weights and manage buyer holds in English or Bahasa Indonesia. The livestock module must be enabled. Under `/api/v1/farms/{farmId}/livestock/qurban`, `GET/POST /plans` lists or creates plans, `POST /reservations` holds a candidate and `POST /reservations/{id}/cancel` releases the hold.

</details>

<a id="s-2-68"></a>

#### 🟡 2.68 Pen Heat Stress and Crowding

Two checks per pen: heat stress from temperature and humidity, and crowding from floor space. Limits are placeholders, and results are visible only as alerts.

<details>
<summary>Technical detail</summary>

*First recorded as: Pen Heat Stress and Stocking Density (`031_fauna_thi_stocking.sql`, `fauna.thi@1`, `fauna.stocking@1`)*

Two advisory checks per livestock pen. They never control fans or misters and are not a veterinary diagnosis. **Every threshold is a placeholder pending veterinary and husbandry review.**

**Data**
- Pens can be calculation subjects (`herd_pen`). `livestock_pens.area_m2` is optional. An unknown area stays empty and makes the stocking check incomplete.

**Heat stress (`fauna.thi@1`)**
- Per closed hour, from the pen climate sensor: $THI = (1.8T+32) - (0.55-0.0055\,RH)(1.8T-26)$. At 30 °C and 70 % RH it is 81.38.
- The most heat-sensitive species in the pen sets the mild and critical lines (cattle 72/80, buffalo 74/82, goat 75/83, sheep 74/82, pig 74/82, poultry 72/78).
- One valid hour can raise an alert. A finished day clears a heat alert only with at least 12 valid hours. A running day never clears one.
- `fish`, `other`, or no valid hour: the run is incomplete and decides nothing. An emptied pen clears its heat alerts.

**Stocking (`fauna.stocking@1`)**
- Each group uses a share of the floor: head against head/m², or (poultry) head × average weight against kg/m². The shares of all groups add up: $U_{\text{pen}} = \sum_g \dfrac{\text{load}_g}{A_{\text{pen}} \cdot \rho_{\max,g}}$.
- From 0.90 it warns (`OVERCROWDING_WARN`), from 1.05 it also asks to split (`BATCH_SPLIT_DUE`).
- Defaults: cattle 0.25 head/m², buffalo 0.20, goat and sheep 0.67, pig 1.0, poultry 30 kg/m².
- A group's weight is its latest group weighing. Single-animal weighings are not used.

**History**
- A past day uses the pen, head count and weight of that day, not of today. A group registered later is left out unless it has events by then.

**When it runs**
- Heat: every 15 minutes for today, and once after 01:00 for yesterday. Late sensor data re-runs it.
- Stocking: once after 01:00 for yesterday; at once after a new group, a new measured pen or an area change; and after any herd event, for every day from the event date (up to 60 days, then `RECALC_WINDOW_EXCEEDED`).

**API**
- `POST /pens` takes `areaM2`; `PATCH /pens/{penId}` sets it (supervisor and up). `GET /pens/analytics` gives each pen's latest results with `runId` for the trace drawer.
- Web and mobile show the four alert codes in English and Indonesian. The web herd screen does not show pen analytics yet.

</details>

<a id="s-2-72"></a>

#### 🧪 2.72 Vaccination: Schedules, Due List and Shots

Which animal needs which PMK or LSD shot, and when. The crew records shots per ear tag or per head count, on the web or offline on the phone, and an alert opens when a shot is due. **Checked:** the database tests pass (28 December 2026, [§3.6](#s-3-6)); no screen was opened.

<details>
<summary>Technical detail</summary>

*`039_vaccination.sql`, `backend/.../livestock/vaccine/`. Design: [vaccination and movement](docs/superpowers/specs/2026-12-26-vaccination-and-movement-design.md), part A. Part B (trips and papers) is built in [§2.99](#s-2-99); shot history now follows `lvs_animal_line(uuid)` across farms.*

**Schedules**
- One schedule per farm and disease. Saved versions never change; the newest one that has started applies. Turning a schedule off also cancels versions saved for a later date. Turning it on again replaces planned "off" days after the new start date; later versions that are on stay. A start date older than the version in force is refused with `409`.
- The app offers two **drafts**. A draft gives no due dates and no alerts. A manager checks the numbers with a vet, enters the vet's name and the date, and turns it on.

  | | PMK draft | LSD draft |
  |---|---|---|
  | Species | cattle, buffalo, goat, sheep, pig | cattle, buffalo |
  | First shot, mother not vaccinated | 90 days old | any age |
  | First shot, mother vaccinated | 90 days old | 180 days old |
  | Second shot after | 28 days | none |
  | Repeat after | 180 days | 365 days |
  | Meat waiting days | empty | 21 |

- ⚠️ **The PMK numbers come from search summaries, not from the full papers.** The LSD numbers come from the Ausvet sheet (2023), which names cattle only; buffalo is our own choice. A vet must confirm both.

**Recording a shot**
- One shot is one `vaccination` row in the herd ledger, plus a detail row (disease, dose, batch, expiry, who gave it) and one row per named animal. The client makes the id, so a retry never saves twice.
- Name tagged animals, give a count of untagged heads, or both. Refused: a future date, a species the disease does not cover, more untagged heads than the herd had that day, or an animal that was not on the farm that day.
- An animal that moved, was sold or died **after** the shot day is still accepted. If it stands in another herd now, that herd gets the meat waiting period too.
- Waiting days are filled in from the schedule and can be changed. The whole herd is held, as for any treatment. An expired vaccine is saved with a warning.
- "Given elsewhere" is for shots from before the animal came here. They count for due dates and hold no herd.
- **Other diseases** are recorded in the general herd form on the web, or with "Other disease" on the phone, for any species. They are plain herd events with the vaccine name and a note, and get no due dates.
- Shots without a disease show as "disease unknown", only for herds that PMK or LSD covers. A supervisor can name them once; a shot for another disease needs no naming. A supervisor can void a mistake with a reason. The ledger row and its waiting period stay, to be safe.

**Due dates** (farm calendar days, shots that are not voided)
- **Tagged animal:** first shot by age, second shot after the gap, then repeats. No birth date and no shot: "unknown", never a guess. If the mother is not recorded, or has no shot on record before the birth, the later first age is used and the row says "mother unknown".
- **Untagged heads:** one row per herd and disease. The app keeps groups of heads with their next dose and date. When heads leave, they are taken from the group with the latest date, so a late group never shrinks by a guess.
- **States:** overdue, due soon (14 days), partly done, unknown, postponed, up to date. A supervisor can postpone a row to a date with a reason; it comes back by itself.
- **Limits:** the second dose of an untagged newborn is not followed. If heads leave and as many others arrive between two shots, the app cannot see it. Tagging a calf that was born untagged after the herd's last shots can leave a "partly done" row until it is postponed or the next full round is given.

**Alert `VACCINATION_DUE`**
- Checked every hour, one per herd and disease. Critical when something is overdue, a warning when something is due within 14 days or partly done. It closes when nothing is due or the schedule is turned off. Unknown and postponed rows stay silent. If the livestock module is turned off, an open alert stays open.

**Screens**
- **Web**, Livestock page, tab "Vaccination": counters, filters, tick rows and "Record shots", schedules, old shots to name, and history per herd with void. The form to register an animal asks which herd shots it got; nothing is ticked beforehand. The general herd event form keeps "vaccination" for other diseases, with a hint that PMK and LSD shots belong in this tab.
- **Phone:** choose "vaccination" in the health form, also offline. "Vaccination due" shows the server's list from the last sync, with its time. Animals in a shot not sent yet are marked "recorded, not sent". The phone works out no dates itself. The dose is suggested from that list, and waiting days come from the schedule; both can be changed. "Second" is not offered when the schedule has one dose only. For a herd that PMK and LSD do not cover, only "Other disease" is offered. A shot of an earlier day is stamped 21:00, so the meat hold does not end too early. A refused shot can only be discarded and entered again. Two limits: the shot day follows the phone's time zone, not the farm's, and a late entry cannot name an animal that has been sold or died since.

**Who may do what:** everyone on the farm reads; an operator with the `livestock` scope records shots; a supervisor names, voids and postpones; a manager saves schedules. The livestock module must be on. The routes are in [§2.48](#s-2-48).

</details>

---

<a id="s-2-71"></a>

#### 🟡 2.71 Herd Ration and Feed Efficiency

Each night the system compares what a herd was planned to eat with what was logged, checks how many days of feed are left, and works out feed conversion. It only advises: it never feeds, never controls a machine and never diagnoses.

| Warning | When |
|---|---|
| **Feed intake dropped** | the last 3 logged days (within 5) are each below 80 % of the expected feed |
| **Feed stock running low** | usable stock covers fewer than 7 days (critical below 3) for the whole farm |
| **Feed conversion worsened** | feed per kg of weight gained is above the limit of the species |

All limits are **placeholders until a veterinarian or nutritionist has reviewed them**.

<details>
<summary>Technical detail</summary>

*Merged into `main` on 2026-12-26, not pushed. Module `fauna.ration@1` (subject `herd`, trace v2), migration `042_fauna_ration.sql`, demo data `seed/014_fauna_ration_seed.sql`.*

- **Expected feed:** $F_{\text{expected}} = \text{heads} \cdot \left(\sum_i r_i\right) \cdot f_{\text{temp}}$, i.e. head count of that day × sum of the ration plan in force × heat factor from the pen's `fauna.thi@1` result of the same day (mild 0.90, critical 0.75, else 1.0). The result used is recorded in `run_input_refs` as `prior_result`; the migration adds that type to the constraint without restating the list.
- **Missing is never zero:** a day without a logged feeding stays empty. A day with a feeding in `l` or `piece` stays empty too, never a partial sum. Missing data never closes an open warning.
- **Unfinished day:** today's run judges stock only, not intake or conversion.
- **Stock:** ledger balance minus expired lots and active reservations, in kg, over the daily need of all herds using the item: $\text{runwayDays} = \dfrac{\max(0,\ \text{available\_kg})}{\text{farm\_daily\_need\_kg}}$. Judged only for today and yesterday, and only with the inventory module on. One warning per herd lists every low item in `items[]`.
- **Conversion:** $FCR = \dfrac{\text{feed\_kg}}{(W_{\text{last}} - W_{\text{first}}) \cdot \overline{\text{heads}}}$; group weighings only, within 30 days, at least 14 days apart, with a gain and logged feed. With gaps in the feed log it may still raise, but does not clear.
- **Emptied or sold herd:** expects nothing and closes its warnings; the nightly run keeps visiting it until then. `fish`, `other` and herds without a plan are reported incomplete.
- **When it runs:** nightly after 01:00 farm time for yesterday; on ledger events (from the event date, limited by `bumi.jobs.max-cascade-days`); when a ration plan is saved; after a pen's finished heat day.
- **API:** `GET /api/v1/farms/{farmId}/animal-groups/analytics` (field operator or higher, livestock module).
- **Web (`#/livestock`):** new first tabs **Herds** (totals, herd table with quarantine, withdrawal and ration badges, herd drawer with hold/release, ration plan, performance and ledger) and **Pens and climate** (heat and space badges, add pen, edit area). Badges open the calculation trace. The menu entry is hidden when the livestock module is off.
- **Phone:** names and icons for the three warnings.
- **Limits:** releasing a quarantine takes no reason, because the server has no field for it. Neither the new screens nor the warnings have been tried in a browser or on a phone.
- **Tested:** 15 module tests and 7 database tests for the ration pass; all 167 web tests and the web build pass; English and Indonesian phone keys match (637 each). The full server run is **not complete**: one run had 920 tests with 405 database tests skipped by a missing setting, and 2 failures in `ContractTest` that `main` already has; the repeat with the setting was stopped on request. Phone analysis and tests were not run (Flutter 3.44 here, 3.47 needed).

</details>

<a id="s-2-73"></a>

#### ✅ 2.73 Manure, Digesters and Gas

Manure collected from a pen becomes stock with a known origin. It goes straight into a fertilizer batch, or through a biogas digester first. What comes out of the digester (digestate) is stock again, and gas and electricity are logged per digester. Manure from quarantined animals stays blocked until a manager releases it.

```
Pen -> manure lot ------------------> fertilizer batch -> block
           |                             ^
           +-> digester -> digestate ----+
                   |
                   +-> gas and electricity log
```

Energy is only logged and reported. It does not change the cost of a batch.

<details>
<summary>Technical detail</summary>

*Migration `040_manure_and_biogas.sql`, server code in `backend/.../manure/`, web screen in `frontend/src/components/ManurePanel.tsx` & `frontend/src/lib/manure.ts`, phone actions in `mobile/lib/features/ops/ops_forms.dart`. Plan: `docs/superpowers/plans/2026-12-26-biogas-and-manure.md`.*

Tasks 1 to 5 of `docs/superpowers/plans/2026-12-26-biogas-and-manure.md` are complete across API, database, web screen, and offline phone entry.

**Web screen & review (Task 4):**
- `ManurePanel` shows manure lots in stock (with `Held`, `Digestate`, and `Voided` badges, "show used up" toggle, N/P/K with `—` for `null`), digester picker + date-range summary KPIs + gas logs table, role-gated action tabs (`collect`, `feed`, `digestate`, `gas` for `field_operator`; `digester`, `discard`, `void` for `supervisor`; `release` for `manager`), and retire/void modals.
- Fixed date-range gap: when `from > to`, the panel now displays a translated `manure.badRange` error notice instead of silently blanking totals.
- Fertilizer batch recipe lines include optional `sourceTraceLotId` (filtered to usable, unheld lots) and `drawQuantity`; if the `livestock` module is off or refused, the batch form still works without the lot picker.
- Tests added in `frontend/src/components/ManurePanel.test.tsx` (EN/ID SSR render with no raw `manure.*` keys, action/field label translation, `null` → `—`, role filtering, held/voided/empty lot filtering, `gasReady`, `FERT.batch.lines` fields, stable retry UUIDs).

**Phone offline entry (Task 5):**
- Added `OpsAction.manure`, `OpsAction.digesterFeed`, and `OpsAction.gasLog` **before `OpsAction.feed`** so `isLivestock` and `isEquipment` stay `false` for them.
- Added `FieldKind.digester` and `FieldKind.manureLot`; cached docs `digester` and `manure_lot` (with `syncedAt`) are fetched inside the `livestock` scope and module guard (`api.digesters`, `api.manureLots(farmId, available: true)`).
- Offline queues use the client UUID as record `id` for safe resend: `manure` groups by `penId` (`POST /manure/lots`), `digesterFeed` groups by `digesterId` (`POST /biogas/digesters/{id}/feeds`), and `gasLog` groups by `digesterId` (`POST /biogas/digesters/{id}/logs`).
- `OpsScreen` filters out held/voided/empty lots, shows "Stock shown as of last sync", explains when no synced lots are available that offline-collected lots must sync first, and keeps Save disabled for `gasLog` until `gasM3` or `electricityKwh` is entered (`0` counts as a value; blank fields are omitted).
- Added EN/ID strings in `mobile/lib/l10n/app_{en,id}.arb` and unit tests in `mobile/test/manure_test.dart`.
- **Verification (2026-12-28):** backend `ContractTest` (4/4), frontend `vitest` (68 files, 304/304 including `ManurePanel.test.tsx`), frontend `tsc -b && vite build`, mobile `manure_test.dart` (6/6) + `l10n_parity_test.dart` (1/1), and `flutter analyze` on touched mobile files all passed. Live browser check, real-phone check, and full Docker DB test run remain pending.

**One collection is one lot.** A lot is one pen, one date and one form: `solid` in kg or `liquid` in L. The amount is
marked `measured` or `estimated` by the person; the app never guesses kg per head. N, P and K percent are optional and
stay empty when unknown. Every lot also gets a trace lot (`livestock_output`, origin `livestock`) coded
`M-<pen code>-<yyyyMMdd>-<first 8 characters of the id>`.

**Tables:**
- `manure_lots`: the lot. `kind` is `manure` (from a pen) or `digestate` (from a digester). Only the release and void
  columns may change, each set once; rows cannot be deleted.
- `manure_movements`: append-only ledger (`collected`, `to_fertilizer`, `to_digester`, `discarded`, `voided`). Stock on
  hand is the sum of a lot's movements and is never stored.
- `biogas_digesters`: code, name, volume, retention days; only `retired_on` may be set, once.
- `biogas_logs`: gas m3 and/or electricity kWh per digester and day; only the void columns may be set, once.
- Row-level security gives `authenticated` users `select` only, for field operators of the farm. All writes go through
  the Java API.

**Endpoints** (`/api/v1/farms/{farmId}`, module `livestock`; writes need the `livestock` scope):

| Endpoint | Role | Result |
|---|---|---|
| `POST /manure/lots` `{id, penId, collectedOn, form, quantity, basis, nPct?, pPct?, kPct?, note?}` | field operator | 201 `{id}` |
| `GET /manure/lots?available=true\|false` | field operator | lots, newest collection first, with `onHand`, `held`, `voided` |
| `POST /manure/lots/{id}/discard` `{id, quantity, movedOn, reason}` | supervisor | 200 `{onHand}` |
| `POST /manure/lots/{id}/void` `{reason}` | supervisor | 200 |
| `POST /manure/lots/{id}/release` `{reason}` | manager | 200 |

`available=true` returns lots that are not voided and have something left; held lots are included with `held: true`.

**Rules:**
- "Today" is the farm's day (`farms.timezone`), so an early-morning record in Indonesia is accepted while the server
  is still on yesterday in UTC. A collection date after today is refused (400).
- Records carry a client UUID. Sending the same collection again returns the same lot (also when both arrive at the
  same moment); the same id with other content is 409. The same holds for a discard: same id, lot, quantity and date
  returns the amount left without taking more. A movement id reused for another batch or digester is 409.
- The release columns (when, who, why) are all empty or all filled, and so are the void columns of lots and gas logs.
  A discard or void movement cannot be stored without a reason. The database enforces both.
- Amounts and N/P/K are rounded half up at 4 decimals.
- A lot can never go below zero; users of one lot are served one at a time by a row lock (409 when not enough is left).
- A movement date must be between the collection date and today (400).
- **Quarantine hold:** manure is held when it comes from a quarantine pen, or from a pen holding a herd with a
  quarantine hold that covers the collection day. A hold entered later also holds the lot. A held lot cannot be drawn
  for a batch or digester (409) but may be discarded. A manager releases it with a reason; releasing a lot that is not
  held is 409.
- **Void** fixes a mistake: only while nothing has been taken from the lot (else 409). It posts the whole quantity back
  out as `voided`.
- Trace lot status: `quarantined` while held at collection, `active` after release, `consumed` when nothing is left,
  `voided` when voided.
- `ManureLotService.draw` is the one way to take stock; the fertilizer recipe line and the digester feed both use it.

**Drawing into a fertilizer batch** (`POST /fertilizer/batches`, §2.21; role supervisor, module and scope `inventory`
as before). A recipe line takes from stock when its `sourceTraceLotId` is the trace lot of a manure lot. The line's
`quantity` stays the amount in the recipe, in the batch unit (kg for solid, L for liquid). The new optional
`drawQuantity` (above zero, at most 4 decimals) is the amount that leaves the lot, in the lot's unit.

| Case | Result |
|---|---|
| `sourceKind` is not `internal_manure` | 400 |
| Lot and batch unit are the same | `drawQuantity` defaults to `quantity`; a different value is 400 |
| Units differ (solid manure into a liquid batch) | `drawQuantity` is required, else 400 |
| `drawQuantity` on a line without a manure lot | 400 |
| Lot collected after the batch's `startedOn`, or `startedOn` after today on the farm | 400 |
| Lot held for quarantine, voided, or without enough left | 409 |
| Lot of another farm | 403 |

- **N/P/K:** a blank value on the line is filled from the lot, rounded half up at 4 decimals:
  $\text{line \%} = \dfrac{\text{drawQuantity} \times \text{lot \%}}{\text{quantity}}$. For example 50 kg of 2 % N
  manure in a 200 L line gives 0.5 % N. A filled value above 100 is 400. A typed value wins, also a typed 0. When the
  lot's value is unknown the line is stored as 0, as before.
- The batch's estimated N/P/K (`est_n_pct`, `est_p_pct`, `est_k_pct`) counts the filled values.
- The batch and all its draws are one transaction: if one line is refused, no batch is made and no lot changes. Lots are
  drawn in lot id order, so two batches that share lots cannot deadlock. Two lines on the same lot are two draws.
- Each draw posts a `to_fertilizer` movement dated `startedOn` with the batch id as reference. The trace edge stores the
  drawn amount in the lot's unit (lines without a manure lot still store the recipe amount in the batch unit).

**Limits:**
- `startedOn` is also checked against the server's day (`@PastOrPresent`, older than this feature). On a UTC server a batch dated today is refused before 07:00 WIB.
- No web or phone field for choosing a lot yet; only the API sends `sourceTraceLotId` and `drawQuantity` (Task 4).
- A batch cannot be cancelled, so a wrong draw cannot be put back into the lot.
- Lots carry no cost; the line's `unitCost` is still typed, and is applied to `quantity`, not to `drawQuantity`.
- `drawQuantity` is not kept on the recipe line, only on the movement and the trace edge.
- The app does not check that the recipe amount makes sense against the drawn amount when the units differ.

**Digesters, digestate and the gas log** (`manure/BiogasService`, same controller, module and scope as above). A lot is
either fed straight into a batch or goes through a digester first; what comes out (digestate) is a lot again, and the
digester's gas and electricity are logged by day. Energy is logged only: it does not change the cost of a batch.

| Endpoint (under `/biogas`) | Role | Result |
|---|---|---|
| `POST /digesters` `{code, name, volumeM3?, retentionDays}` | supervisor | 201 `{id}`; code already used on the farm is 409 |
| `GET /digesters` | field operator | digesters by code, with `retiredOn` |
| `POST /digesters/{id}/retire` `{retiredOn}` | supervisor | 200; a second time is 409 |
| `POST /digesters/{id}/feeds` `{id, lotId, quantity, fedOn}` | field operator | 201 `{onHand}` of the lot |
| `POST /digesters/{id}/digestate` `{id, collectedOn, form, quantity, basis, nPct?, pPct?, kPct?, note?}` | field operator | 201 `{id}` of the new lot |
| `POST /digesters/{id}/logs` `{id, loggedOn, gasM3?, electricityKwh?, gasUse?, note?}` | field operator | 201 `{id}` |
| `GET /digesters/{id}/logs?from&to` | field operator | entries, newest day first, voided ones with `voided: true` |
| `GET /digesters/{id}/summary?from&to` | field operator | `gasM3`, `electricityKwh`, `fedKg`, `fedL`, `digestateKg`, `digestateL`, `gasPerFedKg`, `daysLogged` |
| `POST /logs/{id}/void` `{reason}` | supervisor | 200; a second time is 409 |

- **Digesters:** `retentionDays` is 1 to 365. Volume is optional. An unknown digester, or one of another farm, is 403.
  Retiring needs a date that is not after today. A retired digester refuses feeds, digestate and log entries dated
  after `retiredOn` (409); late records from on or before that day are still accepted.
- **Days:** feeds, digestate, log entries and the retirement date are checked against the farm's day; later is 400.
- **Feed:** a `to_digester` movement on the lot with the digester as its reference; there is no separate feed table. All
  lot rules apply (held, voided or not enough left is 409). The record id is the movement id: the same feed again takes
  nothing more, also after the digester was retired; the same id with other content is 409.
- **Digestate:** an ordinary lot of kind `digestate`, coded `D-<digester code>-<yyyyMMdd>-<first 8 characters of the
  id>`, never held. It can go into a fertilizer batch, be discarded or be voided like any lot (void uses the lot
  endpoint). The same id again returns the same lot.
- **Trace:** a digestate lot gets one `processed_into` edge (source domain `livestock`, no quantity or unit) from each
  lot fed into that digester between `collectedOn - retentionDays` and `collectedOn`, both days included. No feed in
  that window: the lot is saved without edges. Phone records arrive late, so a feed saved after the digestate also adds
  the missing edge to every digestate lot of that digester, not voided, collected between `fedOn` and
  `fedOn + retentionDays`.
- **Gas log:** at least one of gas and electricity. 0 is a real value, empty means unknown. Both are rounded half up at
  3 decimals. `gasUse` is optional: `cooking`, `generator`, `heating`, `flared` or `other`. The same id with the same
  content returns the same entry, also after it was voided; other content is 409. Entries are never edited, only voided
  with a reason.
- **Period:** `from` and `to` are both required, both days included, at most 366 days (else 400).
- **Summary:** voided entries and voided digestate lots are left out. Fed amounts are the `to_digester` movements in the
  period, by the lot's unit. A sum with nothing in it is `null`, not 0. `daysLogged` counts days with an entry that is
  not voided. Gas per kg fed is rounded half up at 4 decimals:

  $\text{gasPerFedKg} = \dfrac{\text{gas m}^3 \text{ in the period}}{\text{kg fed in the period}}$

  It is `null` when gas is unknown, when nothing was fed in kg, or when anything was fed in L in the period.

**Limits of the biogas part:**
- A digester mixes its content, so a trace edge means the digestate "may contain" that lot, not that it holds a share.
- Digestate fed back into the digester it came from is not traced (no edge either way), so the trace cannot loop there.
  Two digesters that feed each other's digestate on one same day could still record a loop.
- Gas lags behind feeding: gas per kg fed is "in this period" only and misleads for short periods.
- A retirement date earlier than records already saved is accepted; those records stay.
- No web or phone screen yet (Tasks 4 and 5).

**Known limits:**
- A late quarantine hold on a herd that has already moved out of the pen is not seen.
- A hold entered late shows the lot as `held`, but its trace lot status stays `active`.
- A movement id that was already used on another lot is refused (409).

**Tests:** `manure/ManureApiTest` (28): stock and trace lot, repeated and simultaneous posts, farm day, liquid lots,
N/P/K and rounding, quarantine at collection and late, release, discard limits and repeats, void, draws, another farm,
disabled module, missing scope, RLS, database checks and guard triggers. The
simultaneous-post test commits one small lot to the test database, because an append-only ledger cannot be cleaned up.

`manure/ManureToBatchTest` (16): draws in the same and in different units, filled N/P/K and the batch estimate, trace edges,
refused draws, one lot on two lines, real rollback, and two batches on one lot. The lot lock order is not tested.

`manure/BiogasApiTest` (21): digesters, feeds and repeats, held lots, trace window, late and repeated feeds, recirculated
digestate, digestate into a batch, gas log rules, period limits, summary sums and rounding, retirement, farm day,
another farm, roles, missing scope and disabled module. Simultaneous requests on one digester are not tested.

**Web screen** (`ManurePanel.tsx`, `lib/manure.ts`): Livestock page, tab **Manure & biogas**, in English and Bahasa
Indonesia. Unknown values show as `—`.
- **Manure in stock:** lot code and note, pen or digester it came from, date, left of collected, measured or estimated,
  N / P / K, and badges for digestate, held and voided. "Show used up" off lists lots not voided with something left;
  on lists every lot.
- **Digesters and gas:** pick a digester (retired ones stay listed and are marked) and a period, by default the last 30
  days including the farm's today. Totals: gas m³, electricity kWh, fed kg and L, digestate kg and L, gas per kg fed,
  days logged. Below them the gas log: date, gas, kWh, use, note, voided. Supervisors can void an entry (reason
  required) and retire a digester (date).
- **Actions:** collect, feed, take out digestate, gas log (field operator); new digester, discard, void a lot
  (supervisor); release a held lot (manager). A button the role cannot use is not shown. A missing `livestock` scope
  shows the server's error on save.
- **Which lots are offered:** feeding takes lots not held, not voided, with something left. Release takes held lots.
  Void takes lots nothing was taken from. Discard takes lots with stock, held ones included.
- **Forms:** dates start at the farm's today. Blank numbers are not sent. Gas log saves once gas or kWh is filled; 0 is
  a value. The record id is the form's retry key, so saving again after a lost answer repeats the same record.
- **Fertilizer page:** each ingredient line can pick a manure lot (code, left, unit) and a "taken from lot" quantity,
  needed only when the lot's unit differs from the batch's. A lot needs source "Own manure". Blank N, P and K use the
  lot's values; unknown counts as 0. If the lot list is refused, the page works without the picker.

**Limits of the web screen:** leaving the tab clears a half-filled form and its retry key. The lot list and pickers are
not paged or searchable. The gas log period is at most 366 days. Not checked in a browser.

**Web tests:** none were written for this screen and none were run for this task (skipped on the user's request). Only
the type check and production build (`npm --prefix frontend run build`) passed. The four new `ContractTest.java` pairs
(`ManureLot`, `Digester`, `GasLog`, `BiogasSummary`) pass (28 December 2026, [§3.6](#s-3-6)).

</details>

<a id="area-j"></a>

### 🛠️ Work & Equipment

Who does what, with proof, and machines that get their service in time.

<a id="s-2-20"></a>

#### ✅ 2.20 Work Orders, Reports and Photos

Work orders with checklists, and inspection or problem reports with GPS and photos. Everything works offline; large photos continue where they stopped.

<details>
<summary>Technical detail</summary>

*First recorded as: Mobile Phase 2 — Field Operations (`010_field_operations.sql`, `mobile/lib/features/work/`)*

> **Update:** queued photos now show as thumbnails on the phone. The web Reports page shows uploaded photos ([§2.69](#s-2-69)); the phone still cannot open them.

**Data**
- `work_orders` + `work_order_checklist_items`: status `assigned -> in_progress -> completed` (or `cancelled`), priority, due date, assignee, start/completion time and note.
- `field_report_templates`: append-only versions, global or per organization; fields are JSON (`text`, `number`, `boolean`, `choice`). `field_reports`: append-only, with optional GPS position and accuracy.
- `attachments`: metadata only; bytes on local disk under `bumi.attachments.dir` (default `data/attachments`). RLS is read-only for `authenticated`. Seed `008_field_operations_seed.sql`.

**API** (`/api/v1/farms/{farmId}`, module `field_ops`)
- `GET|POST /work-orders` (create: supervisor+), `POST /work-orders/{id}/begin`, `/complete`, `/checklist/{itemId}`. Operators act only on their own or unassigned orders.
- `GET|POST /report-templates` (publish: manager+), `GET|POST /field-reports` (answers validated against the template).
- Resumable upload: `POST /attachments/init` (idempotent on a client UUID, returns bytes received), `PUT /attachments/{id}/chunks?offset=` (256 KiB), `POST /attachments/{id}/complete` (size and SHA-256 check). JPEG/PNG up to 10 MB.
- State only moves forward; a repeated action is a no-op; a contradiction returns `409` with the reason. Device timestamps are kept, rejected if more than 5 minutes in the future. Required checklist items must be done before completion.

**Mobile**
- `My Work` (own open orders: overdue, then high priority, then due date), `Tasks`, work order screen (start, checklist, photo, note, complete, report a problem), report/inspection form built from the template.
- GPS is read only when the user taps the button. Photos are resized to 1600 px / quality 70, queued apart from data, and resumed by offset.
- The sync engine is wired to the network: flush on reconnect and after each action, order kept within one work order or report, refused changes listed with reason and discard.

**Limits:** a photo is lost if Android kills the app while the camera is open; not tried on a physical device.
**Plan:** `docs/superpowers/plans/2026-12-23-mobile-phase2-field-ops.md`.

</details>

<a id="s-2-27"></a>

#### ✅ 2.27 Equipment and Facilities

Tractors, pumps, generators and buildings with hours, fuel, maintenance, breakdown and repair. A meter reading that cannot be true is refused.

<details>
<summary>Technical detail</summary>

*First recorded as: Mobile Phase 4 (part 1) — Equipment & Facilities (`016_equipment_operations.sql`)*

**Data and API**
- `equipment` (tractor, vehicle, pump, generator, implement, facility, other) and append-only `equipment_logs`. Seed `010_equipment_seed.sql`.
- `GET /equipment`, `POST /equipment` (supervisor+), `GET|POST /equipment/{id}/logs`. Module `field_ops`, scope `equipment`. Records only; nothing commands a machine.
- Log types: engine hours, fuel, maintenance, breakdown, repair. Current hours and status (operational / under repair / retired) are derived. A reading that does not fit between earlier and later ones returns `409`. A breakdown stays open until a repair says "back in service". Facilities take no hours or fuel.

**Mobile**
- Offline equipment list searchable by code, name or place; four actions on the shared Phase 3 form.

**Limits:** no log history view on mobile (API exists); the web can register equipment and add logs ([§2.69](#s-2-69)) but has no retire button (API in [§2.51](#s-2-51)).
**Plan:** `docs/superpowers/plans/2026-12-23-mobile-phase4-equipment.md`.

</details>

<a id="s-2-51"></a>

#### ✅ 2.51 Work Screens: Server Side

The server side of the web work screens: member names, photo viewing, cancelling, herd history, work on a herd or machine, and photo storage in S3.

<details>
<summary>Technical detail</summary>

*First recorded as: Unify Ops, slice 1: backend (`026_unify_ops.sql`, `backend/.../storage/`)*

Everything the web and phone screens for field work, livestock and equipment need. Records only; nothing commands a machine.

**Database (`026`):** `livestock_pens.capacity` (optional, above 0, display only); `work_orders.equipment_id` and `group_id` (a work order has at most one of zone, equipment, herd); `attachments.storage_provider` and `storage_key`; `user_profiles` (display names, backend only).

**Endpoints** (under `/api/v1/farms/{farmId}`, same module, scope and role gates as their neighbours):
- `GET /members` (`field_operator+`): farm members and org owners and managers with role and display name.
- `GET /attachments/{id}/content` (`field_operator+`, `field_ops`): streams a finished photo (`inline`, `private, max-age=300`). Other farm `403`, unfinished upload `409`, missing file `404`, store unreachable `502`.
- `POST /work-orders/{id}/cancel` (`supervisor+`): from `assigned` or `in_progress` only.
- `GET /report-templates?all=true`: every visible version; each carries `global`.
- `GET /animal-groups/{id}/events` (newest 500, oldest first) and `GET /animal-groups/{id}/quarantine` (hold history).
- `POST /equipment/{id}/retire` (`supervisor+`): one way.

**Behaviour changes:**
- Work orders take `equipmentId` or `groupId` as a target and return `targetName`, `createdAt` and `attachments`. `assignedTo` must be a member of the farm. An equipment target needs the `equipment` scope; a herd target needs the `livestock` scope and module.
- Field reports return `createdAt` (server time) and `attachments`. A new photo on a work order moves its `updatedAt` so sync sees it.
- Choice fields may carry `optionLabels` (`code -> {labelEn, labelId}`); `options` stay plain codes and answers stay codes, so older apps keep working. Seeded `PROBLEM` is now version 2 with both languages.
- A new herd needs `initialHead`; new equipment needs `initialHours` unless it is a facility. A blank is refused, never stored as 0.
- `GET /me/bootstrap` stores the caller's name from the sign-in token (`user_metadata.full_name`, `name`, else the email before `@`). A member who has not signed in since has no name.

**Photo storage:** chunks are staged in `bumi.attachments.dir`. `BUMI_ATTACHMENTS_STORAGE` is `local` (default) or `s3`; `s3` needs `BUMI_S3_ENDPOINT`, `BUMI_S3_REGION`, `BUMI_S3_BUCKET` (private), `BUMI_S3_ACCESS_KEY`, `BUMI_S3_SECRET_KEY`, and startup fails if one is blank. Each row records where it was written, so switching back keeps old photos readable while the S3 settings stay.

**Web contract:** types and client calls are in `types/api.ts` and `api/client.ts`, checked by `ContractTest`.

**Limits:** the web screens are in [§2.69](#s-2-69), the phone ones are still missing; a real S3 or Supabase Storage service has not been tried; upload staging is per server instance.
**Design and plan:** `docs/superpowers/specs/2026-12-24-unify-ops-design.md`, `docs/superpowers/plans/2026-12-25-unify-ops-backend.md`.

</details>

<a id="s-2-64"></a>

#### 🟡 2.64 Equipment Service Reminders

Service reminders by engine hours or days. The phone works out what is due, also without signal. Saving a reminder works on a real database since 26 December 2026: the update statement gives the date and the hour meter an explicit type (`::timestamptz`, `::numeric`).

<details>
<summary>Technical detail</summary>

*First recorded as: Equipment Service Reminders (`038_equipment_service_intervals.sql`, equipment API, phone)*

> **Update:** the server tests ran on 26 December 2026 ([§3.6](#s-3-6)) and found that saving failed on a real database, because `case when … then ? else null end` gave the date no type. Fixed in `EquipmentService`; `EquipmentApiTest.serviceInterval…` passes.

Supervisors and above can configure one reminder interval per equipment unit from the phone's Equipment screen: engine hours for metered equipment, or days for any unit (including facilities). Choosing "No reminder" clears the interval. Server validates interval values, role, farm scope, facility meter limits and retired status. `POST /api/v1/farms/{farmId}/equipment/{id}/service-interval` requires `Idempotency-Key`; retries replay the original baseline instead of resetting it.

When interval is saved, baseline starts at the device-recorded setting time and server-derived engine meter at that time; future clock values are rejected. Later maintenance log resets baseline to its observed time and meter (or latest known meter at that time). Equipment list returns cadence and baseline fields; phone caches them with equipment, computes due state offline, and shows due units under **My Work** with current meter/threshold or due date. New settings queue through existing offline sync path. All new UI text is localized in English and Bahasa Indonesia. Reminders are advisory and do not create or command work.

**Verification:** frontend production build and targeted Dart analysis passed. Flutter widget tests could not run on this host: installed Dart 3.12 cannot compile app's required Dart 3.14 language version. Backend tests were not run because Maven and a Maven wrapper are unavailable.

</details>

<a id="s-2-80"></a>

#### 🧪 2.80 Crews and Attendance

Farm crews, external contractors, daily attendance, piece-rate output, versioned pay rates, worker earnings summaries, and formula-safe CSV export for external payroll. Money/earnings calculation and export only — no banking or payment disbursement.

<details>
<summary>Technical detail</summary>

*First recorded as: H2 Slice 2 Crews & Attendance (`058_crews_attendance.sql`, `backend/.../crews/`, web **Crews** tab in `WorkPage`)*

**Database (`supabase/migrations/058_crews_attendance.sql`):**
- Idempotently inserts count UOMs (`bunch`, `crate`, `piece`) into `uom_definitions` so migration `058` runs cleanly even without unmerged `057_production_lots.sql`.
- `crews` — farm-scoped crew groups (`code`, `name`, `foreman_name`, `active`, unique `(farm_id, code)`).
- `crew_workers` — employees and contractors (`worker_kind` in `employee|contractor`, optional `contractor_company`, `user_id`, `pay_basis` in `daily|piece|mixed`, optional `daily_rate_idr`, `currency`, `active`).
- `crew_piece_rates` — append-only versioned rates (`task_code`, `uom_code`, `rate_per_unit`, `effective_from`, optional `crew_id` override; farm-wide when `crew_id is null`). Unique index on `(farm_id, coalesce(crew_id, zero-uuid), task_code, uom_code, effective_from)`. Guarded by `forbid_mutation()`.
- `crew_attendance` — append-only daily logs (`status` in `present|half_day|absent|leave`, optional `hours_worked` 0–24, optional `block_id`/`zone_id`, `corrects_id`, `voided`). Guarded by `forbid_mutation()`; current state read via `current_crew_attendance` (`security_invoker = true`, excludes voided and superseded rows).
- `crew_piece_entries` — append-only piece-rate outputs (`task_code`, `quantity`, `uom_code`, optional `block_id`/`zone_id`/`work_order_id`, `corrects_id`, `voided`). Guarded by `forbid_mutation()`; current state read via `current_crew_piece_entries` (`security_invoker = true`).
- **RLS:** enabled on all 5 tables; read-only policies for `authenticated` (`supervisor` for crews/workers/attendance/piece entries, `manager` for piece rates). Writes revoked from `authenticated` and go exclusively through the Java API.

**Backend (`backend/src/main/java/com/bumi/agropastura/crews/`):**
- All routes live under `/api/v1/farms/{farmId}/crews` and enforce both `field_ops` permission scope and `field_ops` module enabled (`ModuleConfigService`).
- **Supervisors (`field_ops`):** `GET`/`POST /crews`, `GET`/`POST /crews/workers` (pay rates hidden/stripped for supervisors), `GET`/`POST /crews/attendance`, `GET`/`POST /crews/piece-entries`. Mutating `POST` routes require `Idempotency-Key` via `IdempotencyService.executeAtomic`.
- **Managers/Owners (`field_ops`):** `PATCH /crews/workers/{workerId}` (rate/basis/crew/active updates), `GET`/`POST /crews/piece-rates`, `GET /crews/earnings?from=...&to=...` (`EarningsSummaryDto`).
- **Earnings & missing-rate rules:**
  - Daily pay counts `present` (1×) and `half_day` (0.5×) against `daily_rate_idr` when `pay_basis` is `daily` or `mixed`. Missing rate → `MISSING_DAILY_RATE`.
  - Piece pay resolves the newest `crew_piece_rates` row with `effective_from <= work_date`, preferring a crew-specific override over a farm-wide rate. Missing rate → `MISSING_PIECE_RATE:<task>:<uom>`.
  - Any missing rate flags the worker `incomplete: true` with `totalPayIdr: null` — never coerced to `0`. `EarningsSummaryDto` reports `incompleteCount` alongside `knownTotalPayIdr` for complete workers.
- **OpenAPI & Contract:** `docs/api/openapi.json` regenerated; `Crew`, `CrewWorker`, `PieceRate`, `CrewAttendance`, `CrewPieceEntry`, `WorkerEarnings`, and `EarningsSummary` DTO↔TS pairs registered in `ContractTest`.

**Web UI (`frontend/src/components/CrewsPanel.tsx`):**
- Added as a **Crews** tab inside **Work** (`FieldDataPages.tsx`, visible to supervisors+; sidebar count unchanged).
- Tabs: **Roster** (crews & workers; pay rate fields visible only to managers), **Attendance** (log/correct/void daily records), **Piece output** (log/correct/void piece entries), and **Earnings** (manager-only summary, incomplete badges, missing-rate reasons, piece-rate editor, and formula-safe payroll CSV export via `downloadCsv`).
- Exports `CrewsView` for SSR testing (`CrewsPanel.test.tsx`, EN & ID).
- All strings localized in `frontend/src/i18n/en.ts` and `id.ts` (`work.crews` + `crews.*`). No raw hex colors outside `theme/colors.ts`.

**Verification (26 December 2026, branch `feat/h2-crews-attendance`, not merged/pushed):**
- PostGIS scratch DB: 55 migrations (`001`–`054`, `058`) + seeds (skipping `*_iot_devices_seed.sql`) applied cleanly.
- Backend: `CrewsApiTest` 5/5 passed, `OpenApiTest` 3/3 passed (plus OpenAPI regeneration), `ContractTest` 4/4 passed.
- Frontend: `tsc --noEmit` 0 errors, `vitest` 251/251 passed (including `CrewsPanel.test.tsx`, `i18n.test.ts`, `theme.test.ts`), `npm run build` (`tsc -b && vite build`) passed.
- Not tried in a browser (no local Supabase Auth stack). No mobile screens in this slice.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h2-crews-attendance-design.md`, `docs/superpowers/plans/2026-12-26-h2-crews-attendance.md`.

</details>

---

<a id="area-k"></a>

### 📦 Inventory & Fertilizer

Stock that can be explained to the last kilogram.

<a id="s-2-29"></a>

#### ✅ 2.29 Inventory Ledger

Stock per warehouse, bin and lot as a ledger that only grows. The lot that expires first goes out first, expired stock is never issued, and stock can be held for a job.

<details>
<summary>Technical detail</summary>

*First recorded as: H2 / D6 Resource & Inventory Intelligence (`012_inventory_ledger.sql`, `backend/.../inventory/`)*

> **Update:** web ([§2.33](#s-2-33)) and phone ([§2.35](#s-2-35)) screens exist, and consumer references are checked ([§2.43](#s-2-43)).

First slice of the H2 domain set. Covers the generic stock of feed, seed, crop protection, veterinary, fuel, spare parts, packaging and other items. Fertilizer keeps its own batch ledger from `011`; this module does not replace it.
- **Data:** `inv_warehouses` and `inv_bins` belong to one farm. `inv_items` is the organization-wide catalog (category check, `uom_code` FK to `uom_definitions`). `inv_lots` is per farm and item, with an optional `expires_on`. `inv_ledger` is the append-only stock ledger: one signed row per lot and bin, with check constraints per movement type (receipt and transfer-in positive, issue and transfer-out negative, adjustment needs a reason). `inv_reservations` fixes its quantity at creation; only `fulfilled_quantity` and `status` move, forward only (`active` to `fulfilled` or `released`).
- **Immutability:** ledger, warehouse, bin, item and lot rows use the `forbid_mutation` trigger. Expiry of an existing lot cannot change; a receipt with a different expiry gets `409`.
- **On hand and availability:** $\text{on hand} = \sum \text{ledger}$. Lots with `expires_on` before today are *expired*: they are counted separately and never issued or promised. $\text{Available} = \text{usable on hand} - \text{remaining quantity of active holds}$.
- **FEFO (`FefoAllocator`, pure logic):** earliest expiry first, lots without expiry last, then lot and bin id for a stable order. Stock can be split across bins. Expired lots are skipped.
- **Reservations hold stock:** a hold can only be drawn by its own reservation. Other consumers see the stock as taken. Issuing against a reservation fulfils it; the status becomes `fulfilled` when the full quantity is drawn.
- **Concurrency:** every stock-changing call locks the item row (`select ... for update`), so two issues of one item run one after another.
- **API (`/api/v1/farms/{farmId}/inventory`):** catalog (`warehouses`, `bins`, `items`), movements (`receipts`, `issues`, `transfers`, `adjustments`), holds (`reservations`, `reservations/{id}/release`), reads (`stock`, `items/{itemId}/lots`, `reservations`). Reads need `field_operator`. Catalog, receipts, adjustments and holds need `supervisor`. Issues and transfers need `field_operator`. Every write needs the `inventory` scope, and the `inventory` module must be enabled for the organization.
- **Reference fields:** issues and holds carry `reference_type` (`work_order`, `zone`, `herd`) and `reference_id`. The ids are checked since [§2.43](#s-2-43).
- **Tests:** `FefoAllocatorTest` (5 pure unit tests, always run). `InventoryApiTest` (6 DB-backed tests, env-gated like the fertilizer suite): FEFO order, over-issue refused, reservation holds stock from others, release gives stock back, expiry lock, transfer and negative-adjustment guard. Verified on a fresh scratch DB with all migrations applied.
- **Not done:** procurement intake / goods receipt note (GRN), costing and valuation, automatic consumption from work orders (only the reference fields exist), cycle counting, and linking to fertilizer stock.
- **Plan / context:** [§4.10](#s-4-10). D6 is the root dependency for D3, D5, D8 and D9.

</details>

<a id="s-2-33"></a>

#### ✅ 2.33 Web Inventory Page

The web Inventory page for all of that, limited by role.

<details>
<summary>Technical detail</summary>

*First recorded as: Web Inventory Page (`frontend/src/components/InventoryPanel.tsx`)*

- **Where:** web app > `Inventory` tab, EN/ID, per farm.
- **Stock table:** on hand, expired (highlighted), held and available per item; click an item to see its lots and expiry dates.
- **Actions:** receive, issue, hold, move between bins, correct (reason required, may be negative), and create item, warehouse or bin. Issue and hold are tied to a work order, zone or animal group picked from a list.
- **Roles:** operators see only issue and move; supervisors and above see everything. The server enforces module, scope and role; most refusals show only a short status such as `Conflict` ([§2.43](#s-2-43)).
- **Input rules:** a blank quantity is never sent as `0`; save stays disabled until required fields are filled and while saving.
- **Holds:** active holds are listed with a release button.
- **Since extended:** movement history, stock per bin and CSV export ([§2.69](#s-2-69)).
- **Limits:** stock movements and holds carry an idempotency key ([§2.43](#s-2-43)); creating an item, warehouse or bin does not.

</details>

<a id="s-2-35"></a>

#### ✅ 2.35 Stock on the Phone

The crew looks up stock offline and records what was used. The phone never changes the balance itself.

<details>
<summary>Technical detail</summary>

*First recorded as: Mobile Phase 4 (part 2) — Stock Lookup & Usage (`mobile/lib/features/stock/`)*

Field crews see warehouse stock offline and record what they used. Mobile only; it uses the inventory API of [§2.29](#s-2-29).
- **Stock lookup:** balance per item (available, on hand, expired) as last downloaded, searchable by code or name. Shown when the farm has the `inventory` module.
- **Usage:** pick an item, a quantity and what it was used for (work order, zone or herd). Requires the `inventory` scope. A warning shows when the quantity exceeds the last known available stock; the server decides.
- **No local balance:** the cached balance is never changed. Usage still in the queue is shown separately as "Waiting to send".
- **Never sent twice:** the app was written before the server could de-duplicate ([§2.43](#s-2-43)), so it checks the server is reachable, holds the record for review before sending, and resends only when the server certainly did nothing. A lost or server-error answer stays in the sync sheet until the user checks the balance and discards it.
- **Refusals:** appear in the sync sheet and the side-by-side compare, but without the server's reason ([§2.43](#s-2-43)).
- **Languages:** English and Bahasa Indonesia (`stock*` keys in the `.arb` files).
- **Not checked:** on a real device or against a running server.

</details>

<a id="s-2-43"></a>

#### ✅ 2.43 Safe Stock Retries and Consumer Checks

Sending the same stock movement twice moves stock once, and stock can only go to something that exists on the farm.

<details>
<summary>Technical detail</summary>

*First recorded as: Safe Inventory Retries and Consumer Checks (`IdempotencyService.executeAtomic`, `InventoryService`)*

A retry that sends the same key cannot move stock twice, and stock can only be booked to something that exists on the farm.
- **Key:** `POST /inventory/issues`, `receipts`, `transfers`, `adjustments` and `reservations` accept an optional `Idempotency-Key` header, 1 to 128 characters; a blank or longer key gets `400`. Without the header they work as before.
- **Same key again:** same content returns the first answer and writes nothing; different content gets `409`. Keys are kept per farm and endpoint in `api_idempotency_keys` (`009`); no migration.
- **One transaction:** the key is claimed first, then stock is written, then the answer is saved, all or nothing. Two retries at the same moment give one deduction: the second waits and gets the first answer. A refused request leaves no key, so it can be sent again with the same key.
- **Other endpoints:** readings, irrigation events, plans, baselines, livestock and fertilizer keep the older handling (key saved after the action).
- **Consumer check:** on an issue or hold, the work order, zone or herd (animal group) must exist on that farm. An unknown id and another farm's id both get `404`. Other types still get `400`.
- **Web:** when a save gets no answer or a server error, the inventory form keeps its key for that farm and action, even if the entry is then edited. Saving again records the entry only if the first one never arrived; otherwise the form says the earlier entry was already recorded. A notice with **Start a new entry** stays until the result is known; use it for a second, real entry, because saving the same content again only repeats the first answer. Leaving or reloading the page loses the key: check the stock first.
- **Key reuse answer:** the `409` carries `code: IDEMPOTENCY_KEY_REUSED`, on every endpoint that takes these keys. Other inventory refusals reach the browser without their reason, so the form shows only `Conflict` or `Not Found`.
- **Mobile:** sends one fixed key per queued usage, but still holds a usage with a lost answer for review and never resends it ([§2.35](#s-2-35)). Entering it again by hand makes a new key.
- **Tests:** `InventoryApiTest` covers replay on all five endpoints, six requests at once, changed content, retry after a refusal, rollback after a ledger write, key length and consumer checks; `InventoryPanel.test.tsx` covers the key rules against a fake server, not the form in a browser.

</details>

<a id="s-2-21"></a>

#### 🟡 2.21 Homemade Fertilizer

Manure and residue become fertilizer in batches with a recipe, cost, quality check and release. It then goes to the own blocks or is packed for sale. Quality limits await an agronomist.

<details>
<summary>Technical detail</summary>

*First recorded as: Dual-Track Homemade Fertilizer (`011_fertilizer_dual_track.sql`, `backend/.../fertilizer/`)*

> **Update:** a web screen ([§2.34](#s-2-34)) and sale dispatch ([§2.38](#s-2-38)) now exist. Dispatch has no web button yet.

The migration is `011` because `002` was already taken.

- **Two tracks:** an internal circular loop (manure/residue -> fertilizer -> estate block) and an optional surplus sale track (B2B/retail). The internal loop needs module `inventory`; anything touching a customer also needs module `commerce_b2b` (off by default) and the `commerce` farm scope.
- **Batches and BOM:** a batch lists its inputs (`internal_manure`, `internal_residue`, `purchased_booster`) with quantity, cost and N/P/K %, plus output quantity, labor and inbound freight. Yield % is stored. $\text{Unit cost} = \dfrac{\text{inputs} + \text{labor} + \text{freight}}{\text{output}}$. The batch is also a `trace_lots` row, linked to source lots when given. Solid batches are in kg, liquid in L.
- **Manure from stock:** a BOM line whose `sourceTraceLotId` is a manure lot takes that amount from the lot (rules in [§2.73](#s-2-73)). Its blank N/P/K are filled from the lot, and the batch estimate uses the filled values.
- **Lot states:** `CURING`, `QA_HOLD`, `INTERNAL_READY`, `SELLABLE`, `DEPLETED`, enforced in Java and by a database trigger, each change audited in `fertilizer_lot_transitions`. A batch becomes `DEPLETED` by itself when nothing is left.
- **QA release rules (`QaPolicy`, outside the calculation engine):** judged on the latest QA log. Solid: cured >= 21 days, temperature <= 40 C, moisture <= 50 %, C:N <= 25. Liquid: cured >= 14 days. Sale also needs a lab certificate, lab N-P-K and a future expiry date. **These thresholds are starting defaults; an agronomist must confirm them.** An optional weighed quantity on release posts curing loss and raises the unit cost.
- **Estimated vs lab NPK:** block nutrient credits (`fertilizer_nutrient_credits`, always `ESTIMATED`) come from the BOM; buyers only ever see lab values. The estimate assumes no nutrient is lost during curing, so nitrogen is likely overstated.
- **Internal transfer:** posts an append-only `internal_transfers` row ($\text{cost} = \text{quantity} \times \text{unit cost} + \text{freight}$) and the block's N/P/K credit. Safe to retry with `Idempotency-Key`.
- **Packaging:** SKUs (`bulk`, `tote`, `bag`) with bagging loss % and per-pack material/labor costs. Packing draws $\text{bulk} = \dfrac{\text{packs} \times \text{net}}{1 - \text{loss}}$, and gives a cost per pack. Packs stay traceable to their batch; availability is listed first-expiry-first.
- **Reservations:** bulk or packed holds. Stock held for a block cannot be taken by a sale, by packing or by another transfer (`409`). Customer holds need a `SELLABLE`, in-date batch. Holds can be released.
- **Stock ledger:** `fertilizer_stock_movements` is append-only; $\text{on hand} = \sum \text{movements}$. Historical calculation runs, harvest records and earlier ledger rows are not changed.
- **Security:** RLS is read-only for app users on every new table; customer holds are hidden without the `commerce` scope; all writes go through the API with role checks.
- **API (`/api/v1/farms/{farmId}/fertilizer`):** `batches`, `batches/{id}`, `batches/{id}/qa-logs`, `batches/{id}/disposition`, `internal-transfers`, `nutrient-credits`, `skus`, `packing-runs`, `reservations`, `reservations/{id}/release`, `commercial/availability`.
- **Tests:** `FertilizerApiTest` (DB-backed, 11 cases) and `FertilizerMathTest`.
- **Not done:** a phone screen, a web button for sale dispatch, and a soil NPK balance that reads the credits (in progress, [§3.4](#s-3-4)).

</details>

<a id="s-2-38"></a>

#### 🟡 2.38 Fertilizer Sale and Expiry Alerts

Ships sold fertilizer and warns 30 days before a batch expires. Shipping has no web form yet.

<details>
<summary>Technical detail</summary>

*First recorded as: Fertilizer Sale Dispatch and Expiry Alerts (`019`, `020`, `backend/.../fertilizer/`)*

Ships sold fertilizer and warns before stock goes past its shelf life. Backend and database only.

**Sale dispatch**
- **What it does:** ships a customer (`b2b` or `retail`) hold, all at once or in parts, in bulk or in packs. Block holds are moved with internal transfers, not sold.
- **API:** `POST /api/v1/farms/{farmId}/fertilizer/reservations/{id}/dispatch` (`supervisor+`, `commerce` scope, `commerce_b2b` module) with `dispatchDate`, `unitPrice` (per bulk unit or per pack), optional `quantity` or `packs` (omit to ship what is left), optional `freightCost` and `documentRef`. `GET .../fertilizer/dispatches` lists the latest 500.
- **Recorded:** revenue, cost of goods (batch unit cost, or average pack cost), freight and currency in `fertilizer_dispatches`, which is append-only. Freight left out takes this shipment's share of the freight quoted on the hold.
- **Stock:** a `sale_out` movement is posted. The hold becomes `fulfilled` when fully shipped, and the batch `DEPLETED` when neither bulk nor packs are left. Held packs now count only what is not yet shipped.
- **Refused:** a batch that is not `SELLABLE` (for example on QA hold) or past its shelf life, more than is left on the hold, or a released or fulfilled hold. Retries with the same `Idempotency-Key` post once.

**Expiry alerts**
- **What it does:** raises a `FERTILIZER_EXPIRY` alert for a batch that still has stock and whose latest QA log expiry is 30 days away or less (`bumi.fertilizer.expiry-warning-days`). `WARNING` first, `CRITICAL` in the last 7 days and after expiry.
- **How:** an hourly job (off with `bumi.jobs.enabled=false`) uses the shared alert lifecycle: one live alert per batch, no repeat count inflation within a day, an acknowledged alert reopens when it escalates, and it resolves when the stock is gone or the date moves out.
- **Farm-level alerts:** batches have no zone, so `020` lets `anomaly_alerts.zone_id` be empty. They are returned by `GET /farms/{farmId}/alerts`. The mobile app's `AlertItem.zoneId` is optional, so it lists them like any other alert. On the web, the `farmId` the client adds for the cross-farm action queue lives in `QueueAlert`, so `Alert` stays equal to the backend DTO (`ContractTest`).
- **Tests:** dispatch and expiry cases in `FertilizerApiTest`.
- **Not done:** web screens for dispatch. The web action queue lists these under the farm's name; there is no screen to open from them. Alert wording: [§2.55](#s-2-55).

</details>

---

<a id="s-2-74"></a>

#### 🟡 2.74 Block Nutrient Balance, Season Plans and Fertilizer Limits

Each company sets its own release limits and nitrogen loss. Each block has a nitrogen, phosphorus and potassium balance and a season plan, with a warning when the fertilizer held for it falls short.

<details>
<summary>Technical detail</summary>

*`043_fertilizer_policies.sql`, `044_block_nutrient_entries.sql`, `045_block_nutrient_plans.sql`, `backend/.../fertilizer/`. [Plan](docs/superpowers/plans/2026-12-26-fertilizer-follow-ups.md).*

> **Status:** the last changes (review fixes and the P/K unit label) compile but were merged without running the tests.

Migrations are `043` to `045`.

**Policy per organization (`043_fertilizer_policies.sql`)**
- **What it does:** each organization sets its own QA release limits (curing days, temperature, moisture, C:N) and the nitrogen lost from solid and liquid batches. Without a policy the built-in values apply: 21 / 14 days, 40 C, 50 %, 25, 30 % and 15 % loss. **These are starting values, not sourced figures.**
- **Versions:** append-only, each with an effective date (past dates allowed) and optionally the reviewer's name and date. QA release uses the policy in force today, and the release transition stores which one.
- **API:** `GET` / `POST /api/v1/farms/{farmId}/fertilizer/policy`. Anyone on the farm reads; only a manager adds a version.

**Block nutrient balance (`044_block_nutrient_entries.sql`, `NutrientBalanceService`)**
- **What it does:** keeps a kg N/P/K ledger per block: $\text{closing} = \text{soil baseline} + \text{homemade}_{\text{after loss}} + \text{purchased} - \text{crop removal}$. Only inputs are stored; the balance is computed on read.
- **Baseline:** the newest soil baseline on or before the asked date. Movements of that day count. Without one the status is `NO_BASELINE` and there is no closing figure. A closing below zero is shown as it is: it points to a missing entry.
- **Nitrogen loss:** taken from the policy in force on the day of each transfer, so a corrected, backdated policy also corrects old estimates. The stored credits are never changed. P and K keep the form used in the batch recipe (see the agronomist sheet).
- **Entries:** soil baseline, purchased fertilizer and crop removal are typed in as kg. They are append-only; a wrong one is voided once. Retries with the same `Idempotency-Key` post once.
- **API:** `GET .../fertilizer/nutrient-balances?asOf=`, `GET` / `POST .../fertilizer/nutrient-entries`, `POST .../nutrient-entries/{id}/void`. Entries need supervisor or higher.

**Season plan and coverage (`045_block_nutrient_plans.sql`, `NutrientPlanService`)**
- **What it does:** a manager plans kg N/P/K for a block between two dates. The app shows what already reached the block in those dates (homemade, nitrogen after loss, plus purchased), what is still held for it, and the shortfall.
- **Which holds count:** active block holds, what is not yet shipped, on batches that are not used up and not past shelf life. Batches still curing or on QA hold count. A hold with a needed-by date counts for the season containing that date; without one it counts only for the block's earliest plan that is not over.
- **Rules:** plans are made or cancelled, never edited. Active plans of one block may not overlap (`409`).
- **API:** `GET .../fertilizer/nutrient-plans`, `POST .../nutrient-plans`, `POST .../nutrient-plans/{id}/cancel`.

**Shortfall alert (`NutrientPlanAlerts`)**
- **What it does:** raises `NUTRIENT_PLAN_SHORT` when a block's season plan is not covered, from 30 days before the season (`bumi.fertilizer.plan-warning-days`) until it ends. Always `WARNING`, farm-level, one live alert per plan.
- **Clears:** when the plan is covered, cancelled or over. Runs daily at 05:40 (off with `bumi.jobs.enabled=false`).
- **Wording:** web and phone, English and Bahasa Indonesia, naming only the nutrients that are short.

**Web screens (`NutrientPanel.tsx`, on the Fertilizer page, English and Bahasa Indonesia)**
- **Balance table:** per block, baseline date, homemade (estimated), nitrogen lost, purchased, removed and balance. Without a baseline it says so instead of showing zero.
- **Season plans:** planned, given, held, still needed, and Covered / Short in words. A manager can cancel a plan.
- **Forms:** entries (supervisor and up), plans and policy (manager). The policy form starts from the values in force. Typed entries are listed, filtered by block, and can be voided.
- **Warning:** shown until the policy has a reviewer: the QA limits and nitrogen loss are starting values.
- **Not checked:** not yet tried in a real browser against a running server (sign-in needs a Supabase project). No phone screens; the phone only shows the alert.

**After review (compiled only, tests not run)**
- Only an organization manager or owner can change the QA limits and nitrogen loss; a manager of a single farm cannot.
- Block holds are listed from the server (`GET .../fertilizer/reservations`), so they can still be transferred against or released after a page reload.
- Entry dates, reviewer date, the default "as of" date and the policy in force now follow the farm's time zone. Older fertilizer dates (batch start, transfer, dispatch) and the daily alert sweep still use the server's date.

**P/K unit label (compiled only, tests not run)**
- A batch recipe and a typed entry can say whether P and K are element or oxide (P2O5, K2O). The column is `pk_unit` (`element` / `oxide` / empty) on `fertilizer_batches`, `block_nutrient_entries` and `fertilizer_nutrient_credits`; a credit copies its batch's label.
- Empty means unknown. Older rows are unknown. Confirm them once via `POST .../fertilizer/nutrient-entries/{id}/confirm-pk-unit` or `.../nutrient-credits/{id}/confirm-pk-unit` (supervisor+, DB trigger allows only `pk_unit: NULL -> element|oxide`, all other mutations stay forbidden).
- Values are stored as entered. The balance and season plan here still add them up without converting, so mixed units are summed as they are. `flora.npk@1` ([§2.77](#s-2-77)) converts per row when it reads, excluding NULL rows for P and K.

</details>

<a id="s-2-77"></a>

#### 🟡 2.77 Circular Soil Nutrient Balance (`flora.npk@1`, Phase 4C)

Daily advisory balance of elemental N, P and K (kg/ha) per zone, fed by laboratory soil tests and the block fertilizer ledger ([§2.74](#s-2-74)). Never edits equipment or valve state.

<details>
<summary>Technical detail</summary>

**Database (`032_flora_npk_balance.sql`, `047_flora_npk_ledger.sql`, seed `013_soil_npk_seed.sql`)**
- `032` (independent of ledger tables `043` to `045`): makes `soil_tests.ec_e_ds_m` nullable, adds `available_n_kg_ha`, `available_p_kg_ha`, `available_k_kg_ha`, `organic_n_kg_ha`, `sample_depth_cm`, `bulk_density_g_cm3`, `input_unit` (`kg_ha` | `mg_kg`), `pk_basis` (`elemental` | `oxide`), `raw_input`, and `ck_soil_tests_has_measurement`; dynamically appends `prior_result`, `water_balance_snapshot`, `fertilizer_nutrient_credit`, `block_nutrient_entry` to `run_input_refs_ref_type_check`; seeds placeholder `calc_config_versions` for `flora.npk@1` (`organic_n_release_rate`, `organic_p_availability`, `organic_k_availability`, `k_leach`, `leach_warn_kg_ha`, `min_n/p/k_kg_ha`, `daily_uptake_kg_ha`). Nitrogen loss is NOT in `calc_config_versions`; it comes from `fertilizer_policy_versions`.
- `047`: re-appends the 4 ref types to `run_input_refs_ref_type_check` (fresh DBs run `041` after `032`, which overwrites the constraint) and replaces the append-only trigger on `block_nutrient_entries` and `fertilizer_nutrient_credits` with `guard_pk_unit_confirm()` (permits only one-time `UPDATE` of `pk_unit` from `NULL` to `'element'` or `'oxide'`; all deletes and other updates remain rejected with `'append-only'`).
- Critical salinity fix: `SoilTestService.resolve` and `FieldModuleScheduler.salinityZones` filter `ec_e_ds_m IS NOT NULL` so NPK-only soil tests never hide EC from `flora.salinity@1`.

**Pure Engine & Ledger Integration**
- `NutrientUnitConverter`: converts `oxide` to elemental ($P = 0.4364 \times \text{P}_2\text{O}_5$, $K = 0.8301 \times \text{K}_2\text{O}$), accepts both `'element'` (ledger) and `'elemental'` (soil tests), and converts `mg_kg` → `kg_ha` ($\text{mg/kg} \times \text{depth\_cm} \times \text{bulk\_density} \times 0.1$).
- `FloraNpkModule` (`flora.npk@1`, subject `zone`, Trace v2): independent per-nutrient anchoring from newest of prior accepted closing or latest soil test (partial tests keep unmeasured nutrients and `organic_n` carries forward or stays `null` if unknown). Reads homemade `fertilizer_nutrient_credits` (using `FertilizerPolicyService.nLossFraction` on `credit_date` for batch `form`: default 30% solid / 15% liquid) and `block_nutrient_entries` (`kind = 'purchased_input'`, skipping voids/voided; `soil_baseline` and `crop_removal` ignored). Block totals split proportionally across active zones ($\text{area\_m}^2 / \text{block\_total\_active\_area\_m}^2$). Rows with `pk_unit IS NULL` keep N and exclude P/K (`unconfirmedPkRows` flag).
- Leaching & uptake: $N_{\text{leached}} = N_{\text{mineral,avail}} \cdot \min\!\left(1,\ \max\!\left(0,\ \dfrac{k_{\text{leach}} \cdot D}{W_{\text{close}} + D}\right)\right)$ using accepted `water_balance` `drainageMm` and closing water. Missing drainage skips leaching, sets `nLeachedKgHa = null`, and never closes `NUTRIENT_DEFICIT`. Separates $\text{uptake} = \min(\text{available},\ \text{demand})$, $\text{shortfall} = \max(0,\ \text{demand} - \text{available})$, and $\text{close} = \text{available} - \text{uptake}$. Raises `NUTRIENT_DEFICIT` and `FERTILIZER_LEACH_LOSS`.
- Registration & cascade: registered in `ModuleRegistry` depending on `water_balance`; nightly enqueue via `FieldModuleScheduler` for active zones; `NutrientCascade` forwards changes day-by-day up to yesterday (`bumi.jobs.max-cascade-days`, raising `RECALC_WINDOW_EXCEEDED` beyond cap). Single `FERTILIZER_CREDIT_POSTED` handler (`FertilizerCreditNutrientHandler`) plus `NutrientBalanceService` add/void/confirm hooks enqueue affected block zones via `NutrientRecalcService.lateBlockInput` and raise `UNALLOCATED_FERTILIZER_CREDIT` WARNING when a block has no active zones.

**API (`SoilNutrientController`, `fertilizer/NutrientController`)**
- `POST /api/v1/farms/{farmId}/soil-tests` (`supervisor+`, `crop` scope, `crop_plantation` module)
- `GET /api/v1/farms/{farmId}/zones/{zoneId}/soil-tests` (`field_operator+`)
- `GET /api/v1/farms/{farmId}/zones/{zoneId}/nutrient-balance` (`field_operator+`, returns latest accepted `flora.npk@1` result, `runId` for TraceDrawer, closing/uptake/shortfall/credits/purchased/leached/flags)
- `POST /api/v1/farms/{farmId}/fertilizer/nutrient-entries/{id}/confirm-pk-unit` (`supervisor+`, `inventory` scope)
- `POST /api/v1/farms/{farmId}/fertilizer/nutrient-credits/{id}/confirm-pk-unit` (`supervisor+`, `inventory` scope)

**Web & Mobile**
- Web: extended Soil Test form (`SetupPanel.tsx`, `lib/setup.ts`) with optional NPK, unit, basis, depth, bulk density, and recent history table; `ZoneNpkCard.tsx` mounted on Zones workspace (`Traceable` link opens `TraceDrawer`); `Confirm Element` / `Confirm Oxide` buttons on NULL-unit rows in `NutrientPanel.tsx` and `FertilizerPanel.tsx`. Full EN/ID parity (`en.ts`, `id.ts`, `alertText.ts`).
- Mobile: EN/ID alert titles, enum labels, and formatted messages for `NUTRIENT_DEFICIT`, `FERTILIZER_LEACH_LOSS`, and `UNALLOCATED_FERTILIZER_CREDIT` (`app_en.arb`, `app_id.arb`, `enum_formatter.dart`, `alert_text.dart`).

**Verification on `feat/flora-npk` (2026-12-26)**
- Scratch DB (`scripts/scratch-db.sh` on `bumi-pg-p4c:55433`): all migrations through `047_flora_npk_ledger.sql` + seed `013_soil_npk_seed.sql` applied cleanly.
- Backend: `FloraNpkGoldenTest` 11/11, `FloraNpkServiceTest` 10/10, `FloraNpkApiTest` 6/6, `FertilizerApiTest` 17/17, `ContractTest#dtoFieldNames_matchTypescriptInterfaces` 1/1 (0 failures, 0 errors).
- Frontend: Vitest 34/34 files (179/179 tests), `tsc -b && vite build` passed.
- Mobile: `flutter gen-l10n` passed, `flutter analyze` 0 errors (1 pre-existing deprecation info in `test/crop_treatment_test.dart`), `l10n_parity_test.dart` + `alerts_look_test.dart` 4/4 passed.
- Pre-existing failures observed on merged `main` (not modified here): `NutrientApiTest` (`activeBlockHoldsAreListed_soTheyCanStillBeUsedAfterAReload`, `policyStartsOnTheFarmsCalendar`), `ApiFlowTest.http_roleBoundaries_operatorCannotRunPlanOrAck`, `ContractTest` (`frontendRoutes_existInTheController` for `crop-stage-durations`, `everyControllerRoute_isFarmScoped_andThereAreNoActuatorRoutes` for `FireController /patrols`).

</details>

<a id="s-2-81"></a>

#### 🧪 2.81 Stock and Machine Cost

Unit cost on inventory receipts carried automatically through FEFO issues, transfers, and adjustments, plus fuel, maintenance/repair, and linked spare-part costs per machine. Cost recording, valuation, and formula-safe CSV export only — no general ledger, no banking, and no payment disbursement. Missing costs stay `null` / `incomplete: true`, never coerced to `0`.

<details>
<summary>Technical detail</summary>

*First recorded as: H2 Slice 3 Stock and Machine Cost (`059_stock_machine_cost.sql`, `inventory/`, `EquipmentService`, web Inventory **Costs** tab + Work → Equipment cost summary)*

**Database (`supabase/migrations/059_stock_machine_cost.sql`):**
- `inv_ledger`: adds nullable `unit_cost_idr` (`>= 0`), `total_cost_idr` (`>= 0`), and `currency` (`default 'IDR'`). Append-only trigger remains intact.
- Extends `reference_type` CHECK constraints on `inv_ledger` and `inv_reservations` to allow `'equipment'`.
- `equipment_logs`: adds nullable `cost_idr` (`>= 0`), `unit_fuel_price_idr` (`>= 0`), `currency` (`default 'IDR'`), `vendor_name` (`<= 120` chars), and `inv_ledger_id` FK to `inv_ledger(id)`. Check `ck_equipment_logs_fuel_price` restricts `unit_fuel_price_idr` to `log_type = 'fuel'`.
- Adds indexes (`if not exists`): `ix_inv_ledger_farm_created`, `ix_inv_ledger_ref`, `ix_equipment_logs_farm_observed`.

**Backend:**
- **Inventory costing (`InventoryDtos`, `InventoryService`, `InventoryController`):**
  - Optional `unitCostIdr` on `POST /inventory/receipts` (5-arg constructor retained for compatibility).
  - Weighted-average receipt cost per lot: if a lot has any receipt missing `unit_cost_idr`, the lot unit cost is `null`.
  - Automatically carries lot unit cost to FEFO issues, transfers, and adjustments (`INVENTORY_ISSUED` outbox payload includes `unitCostIdr`/`totalCostIdr` when known). Any unpriced allocated lot sets `costIncomplete: true` and `totalCostIdr: null`.
  - `'equipment'` added as valid consumer table.
  - Field operators receive `null` for cost fields on lots, movements, and issue responses; supervisors+ see unit/total costs.
  - `GET /api/v1/farms/{farmId}/inventory/cost-summary?from=...&to=...` (manager + `inventory` scope/module) returns item stock valuation and issued costs grouped by consumer in farm local date.
- **Equipment costing (`EquipmentDtos`, `EquipmentService`, `EquipmentController`):**
  - Optional `costIdr`, `unitFuelPriceIdr` (fuel logs only; auto-calculates `fuelLitres * unitFuelPriceIdr` when `costIdr` omitted), `vendorName`, and `invLedgerId` (validated against farm `issue` rows) on `POST /equipment/{id}/logs`.
  - Operators sending cost fields get `403`; reads mask cost/vendor/ledger fields to `null` for operators.
  - `GET /api/v1/farms/{farmId}/equipment/cost-summary?from=...&to=...` (manager + `equipment` scope + `field_ops` module) aggregates fuel, maintenance/repair, and unlinked `inv_ledger` issues to `equipment` (excluding rows already linked by `equipment_logs.inv_ledger_id` to prevent double counting). Units with unpriced fuel/maintenance/repair logs or unpriced linked issues report `incomplete: true`, `totalCostIdr: null`, `costPerHourIdr: null`.
- **OpenAPI & Contract:** `docs/api/openapi.json` regenerated; `InvLot`, `InvMovement`, `InvAllocation`, `InvIssueResult`, `InvItemCost`, `InvConsumerCost`, `InvCostSummary`, `EquipmentLog`, `EquipmentUnitCost`, and `EquipmentCostSummary` registered in `ContractTest`.

**Web UI (`InventoryCostSection.tsx`, `EquipmentCostSection.tsx`, `InventoryPanel.tsx`, `InventoryMovements.tsx`, `FieldDataPages.tsx`):**
- Receipt form accepts optional `unitCostIdr` (allows `0`, omits blank); consumer selector supports **Equipment**.
- Lots drawer and movement table show unit/total costs (`—` when null); movement CSV export includes `unitCostIdr` and `totalCostIdr`.
- Manager-only **Costs** tab in **Inventory** shows date-filtered KPI cards, incomplete warning banner, stock valuation by item, issued cost by consumer, and CSV export (`downloadCsv`).
- **Work → Equipment** tab adds supervisor+ optional `costIdr`, `unitFuelPriceIdr` (on fuel logs), and `vendorName` inputs, Cost/Vendor columns on logs, and a manager-only machine cost summary card with CSV export.
- All strings localized in `frontend/src/i18n/en.ts` and `id.ts`.

**Verification (26 December 2026, branch `feat/h2-stock-machine-cost` off `merge/h2-slices-1-2`, not merged/pushed):**
- PostGIS scratch DB: 57 migrations (`001`–`054`, `057`, `058`, `059`) + seeds (skipping `*_iot_devices_seed.sql`) applied cleanly.
- Backend: `StockMachineCostApiTest` 3/3, `ContractTest` 4/4, `OpenApiTest` 3/3, `InventoryApiTest` + `EquipmentApiTest` 27/27 (0 failures/errors/skipped).
- Frontend: `tsc --noEmit` 0 errors, `vitest` 258/258 passed (including `CostSummary.test.tsx`, `InventoryMovements.test.tsx`, `i18n.test.ts`, `theme.test.ts`), `npm run build` passed (36.45s).
- Not tried in a browser (no local Supabase Auth stack). No mobile screens in this slice.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h2-stock-machine-cost-design.md`, `docs/superpowers/plans/2026-12-26-h2-stock-machine-cost.md`.

</details>

<a id="s-2-82"></a>

#### 🧪 2.82 Circular Internal Transfers

Internal farm loops linking crop, horticulture/hydroponics, livestock, post-production, and inventory (`residue_to_feed`, `manure_to_soil`, `byproduct_to_feed`, `shared_resource`, `other`) with atomic stock moves, manure draws, trace lots, lineage edges, and cost tracking. Recording, valuation, and CSV export only — no banking or payment disbursement. Missing costs stay `null` / `incomplete: true`, never coerced to `0`.

<details>
<summary>Technical detail</summary>

*First recorded as: H2 Slice 4 Circular Internal Transfers (`060_internal_transfers.sql`, `backend/.../transfers/`, web **Transfers** tab in `InventoryPanel.tsx`)*

**Database (`supabase/migrations/060_internal_transfers.sql`):**
- Extends `manure_movements.kind` CHECK to include `'to_soil'` (requires `reference_id`).
- Extends append-only `internal_transfers` with nullable `source_trace_lot_id`, `manure_lot_id` (FK to `manure_lots(id, farm_id)`), `inv_item_id`, `inv_bin_id`, `inv_ledger_id`, `stock_action` (`receive|issue`), `corrects_id`, and `voided`.
- Creates `current_internal_transfers` view (`security_invoker = true`, excludes voided/superseded rows) and grants `select` to `authenticated`.
- Adds indexes (`if not exists`): `ux_internal_transfers_corrects`, `ix_internal_transfers_farm_kind`.

**Backend (`backend/src/main/java/com/bumi/agropastura/transfers/`):**
- Adds `DomainEventPublisher.INTERNAL_TRANSFER_RECORDED` and internal `InventoryService` helpers (`receiveWithLedger`, `issueWithLedger`) exposing inserted `inv_ledger.id`.
- `POST /api/v1/farms/{farmId}/transfers` (supervisor+, `Idempotency-Key` via `executeAtomic`): validates UOM, farm-scoped origin/dest entities, and source lot status (blocks `voided`/`quarantined` with `409`). In one transaction: draws manure lot via `ManureLotService.draw(..., "to_soil", ...)` if `manureLotId` given; executes inventory receipt or FEFO issue if `stockAction` given (inheriting issued cost only when complete); inserts `XFER-YYYYMMDD-<id8>` lot in `trace_lots`; writes `internal_transfer` edge in `trace_lot_edges` when sourced from a lot; inserts `internal_transfers`; publishes `INTERNAL_TRANSFER_RECORDED` to `domain_events_outbox`.
- `GET /api/v1/farms/{farmId}/transfers` (field_operator+, costs masked to `null` for operators) lists current transfers filtered by `from`, `to`, `kind`.
- `GET /api/v1/farms/{farmId}/transfers/summary?from=...&to=...` (manager+) summarizes counts and costs by `transfer_kind`, flagging unpriced rows as `incomplete: true` with `totalCostIdr: null`.
- `InternalTransfer`, `TransferKindSummary`, and `TransferSummary` DTO pairs registered in `ContractTest`.

**Web UI (`frontend/src/components/TransfersSection.tsx`, `InventoryPanel.tsx`):**
- Adds **Transfers** tab to **Inventory** with date/kind filters, manager+ KPI summary and incomplete warning banner, formula-safe CSV export (`downloadCsv`), supervisor+ create form with domain presets and optional inventory receipt/issue move, and pure `TransfersView` for SSR testing (`TransfersSection.test.tsx`).
- All strings localized in `frontend/src/i18n/en.ts` and `id.ts` (`inv.transfers`, `xfer.*`).

**Verification (26 December 2026, branch `feat/h2-transfers` stacked on `feat/h2-stock-machine-cost`):**
- Ran before skip: 58 migrations (`001`–`054`, `057`–`060`) + seeds applied, Java compiled, `tsc --noEmit` 0 errors.
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h2-transfers-design.md`, `docs/superpowers/plans/2026-12-26-h2-transfers.md`.

</details>

<a id="s-2-83"></a>

#### 🧪 2.83 Scouting and Health Records

Structured pest scouting, veterinarian visit logs, inventory stock-lot links on crop and livestock treatments, and a manager-only audit evidence pack with formula-safe CSV export. **Advisory only — never diagnoses pests, crop diseases, or animal health conditions.** Optional vet visit costs track farm costs only (no banking or payment disbursement); missing costs stay `null` / `incomplete: true`, never coerced to `0`.

<details>
<summary>Technical detail</summary>

*First recorded as: H2 Slice 5 Scouting and Health Records (`061_scouting_health.sql`, `backend/.../health/`, web **Scouting & Audit** tab in `CropsPage`, **Vet visits** tab in `LivestockPanel`)*

**Database (`supabase/migrations/061_scouting_health.sql`):**
- `pest_scouting_records` — append-only (`forbid_mutation()`) observations per block/zone (`category` in `pest|disease|weed|nutrient_sign|other`, `agent_name`, `severity` in `low|medium|high|critical`, optional `affected_pct`, `sample_count`, `observed_signs`, `advisory_action`, `corrects_id`, `voided`). Read current state via `current_pest_scouting_records` (`security_invoker = true`).
- `vet_visits` — append-only (`forbid_mutation()`) visit logs (`group_id`, `animal_id` → `lvs_animals`, `vet_name`, `vet_license`, `reason`, `observed_signs`, `advisory_note`, `follow_up_date`, optional `visit_cost_idr`, `inv_lot_id`, `inv_ledger_id`, `withdrawal_days`, `corrects_id`, `voided`). Read current state via `current_vet_visits` (`security_invoker = true`).
- Extends `crop_treatments` with nullable `inv_lot_id`, `inv_ledger_id`, `quantity_used`, `uom_code` and `livestock_events` with nullable `inv_lot_id`, `inv_ledger_id`.
- RLS enabled on both new tables with read-only `field_operator` select policies; writes revoked from `authenticated`.

**Backend (`backend/src/main/java/com/bumi/agropastura/health/`, `CropTreatmentService`, `HerdEventService`):**
- `CropTreatmentService` & `HerdEventService` validate farm-scoped `invLotId` (matching `inventoryItemId` when both supplied) and `invLedgerId` (`movement_type = 'issue'`) and return stock-lot links on `TreatmentDto` / `LivestockEventDto` (preserving existing constructors for compatibility).
- `/api/v1/farms/{farmId}/health`:
  - `GET /scouting` (`field_operator+`, scope `crop|compliance`) and `POST /scouting` (`field_operator+` create, `supervisor+` correct/void, `Idempotency-Key` via `executeAtomic`).
  - `GET /vet-visits` (`field_operator+`, scope `livestock|compliance`; `visitCostIdr` & `currency` masked to `null` for operators) and `POST /vet-visits` (`supervisor+`, `Idempotency-Key`).
  - `GET /audit-pack?from=...&to=...` (`manager+`, scope `compliance|crop|livestock`) bundles scouting, stock-linked crop & livestock treatments, PHI conflicts, vet visits (`knownVetCostIdr`, `unpricedVetVisitCount`, `vetCostIncomplete`), herd quarantine holds + quarantined production lots, and explicit `advisoryDisclaimer`.
- Registered in `ContractTest`: `Treatment`, `PestScoutingRecord`, `VetVisit`, `AuditTreatmentItem`, `AuditConflictItem`, `AuditQuarantineItem`, `AuditEvidencePack`.

**Web UI (`HealthScoutingSection.tsx`, `VetVisitsSection.tsx`, `OperationsPages.tsx`, `LivestockPanel.tsx`):**
- **Crops → Scouting & Audit** tab: advisory disclaimer banner, pest scouting form & table (supervisor+ void button), manager+ audit evidence pack KPIs, linked treatment table, incomplete vet-cost warning, and CSV export.
- **Livestock → Vet visits** tab: advisory disclaimer banner, supervisor+ record form (optional withdrawal days & cost IDR), table with incomplete cost badges, void button, and CSV export.
- All strings localized in `frontend/src/i18n/en.ts` and `id.ts` (`crop.scouting`, `livestock.vetVisits`, `health.*`).

**Verification (26 December 2026, branch `feat/h2-scouting-health` from `main` `f3830d5`, not merged/pushed):**
- Backend compile & contracts: 465 main + 161 test Java files compiled cleanly; `ContractTest` **4/4** passed.
- Frontend: `npm ci` (205 pkgs), `tsc --noEmit` **0 errors**, `vitest` **261/261** passed (including `HealthRecords.test.tsx`, `i18n.test.ts`, `theme.test.ts`), `npm run build` passed (16.75s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- Not tried in a browser (no local Supabase Auth stack). No mobile screens in this slice.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h2-scouting-health-design.md`, `docs/superpowers/plans/2026-12-26-h2-scouting-health.md`.

</details>

<a id="s-2-84"></a>

#### 🧪 2.84 Plantation and Nursery

Plantation stands grouped by planting age (`immature`, `young_mature`, `prime`, `old`, `replant_due`), append-only palm counts (`census`, `infill`, `mortality`, `cull`, `replant_clear`), nursery seedling batches with atomic transplant into stands, and replanting plans with nursery shortfall tracking. Planning and cost-tracking with CSV export only — no banking or payment disbursement. Missing costs stay `null` / `incomplete: true`, never coerced to `0`.

<details>
<summary>Technical detail</summary>

*First recorded as: H2 Slice 6 Plantation and Nursery (`062_plantation_nursery.sql`, `backend/.../plantation/`, web **Plantation & Nursery** tab in `PalmHarvestPanel.tsx`)*

**Database (`supabase/migrations/062_plantation_nursery.sql`):**
- `plantation_stands` — block-linked stands (`stand_code`, `planting_year`, `crop_variety`, `area_ha`, `initial_palm_count`, `status`).
- `plantation_palm_counts` — append-only (`forbid_mutation()`) ledger (`census`, `infill`, `mortality`, `cull`, `replant_clear`).
- `nursery_batches` — seedling batches (`stage` in `pre_nursery|main_nursery|ready|depleted|closed`, `sown_on`, `expected_ready_on`, `initial_seedlings`, optional `unit_cost_idr`).
- `nursery_movements` — append-only (`forbid_mutation()`) ledger (`sown`, `transfer_main`, `cull`, `mortality`, `transplant_out`).
- `replanting_plans` — planned year, target seedlings, optional `nursery_batch_id`, `status` (`planned|approved|in_progress|completed|cancelled`), optional `estimated_cost_idr`.
- RLS enabled on all 5 tables with read-only `field_operator` select policies; writes revoked from `authenticated`.

**Backend (`backend/src/main/java/com/bumi/agropastura/plantation/`):**
- `/api/v1/farms/{farmId}/plantation` (`crop` scope + `crop_plantation` module):
  - `GET /stands`, `POST /stands` (`supervisor+`), `POST /stands/{standId}/counts` (`supervisor+`, row-locked non-negative enforcement).
  - `GET /nursery/batches`, `POST /nursery/batches` (`supervisor+`), `POST /nursery/batches/{batchId}/movements` (`supervisor+`; `transplant_out` with `destStandId` atomically inserts an `infill` count into the target stand and marks empty batches `depleted`).
  - `GET /replanting-plans`, `POST /replanting-plans` (`manager+`), `PATCH /replanting-plans/{planId}` (`manager+`). Computes live `seedlingShortfall` against linked nursery batch.
  - `GET /summary` (`field_operator+`; costs masked to `null` for operators) returns age-group buckets, live seedlings, replanting target, and `costIncomplete` flag.
- Registered in `ContractTest`: `PlantationStand`, `NurseryBatch`, `ReplantingPlan`, `AgeGroupBucket`, `PlantationSummary`.

**Web UI (`frontend/src/components/PlantationSection.tsx`, `PalmHarvestPanel.tsx`):**
- Adds **Plantation & Nursery** tab inside **Palm harvest** with sub-tabs: **Stands & Age Groups**, **Nursery**, and **Replanting**.
- KPI cards, incomplete replanting cost warning banner, role-gated create forms, formula-safe CSV exports (`downloadCsv`), and pure `PlantationView` for SSR testing (`PlantationSection.test.tsx`).
- All strings localized in `frontend/src/i18n/en.ts` and `id.ts` (`palm.tabPlantation`, `plant.*`).

**Verification (26 December 2026, branch `feat/h2-plantation-nursery` from `main` `f3830d5`, not merged/pushed):**
- Backend compile & contracts: 465 main + 161 test Java files compiled cleanly; `ContractTest` **4/4** passed.
- Frontend: `npm ci` (205 pkgs), `tsc --noEmit` **0 errors**, `vitest` **260/260** passed (including `PlantationSection.test.tsx`, `i18n.test.ts`, `theme.test.ts`), `npm run build` passed (15.78s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- Not tried in a browser (no local Supabase Auth stack). No mobile screens in this slice.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h2-plantation-nursery-design.md`, `docs/superpowers/plans/2026-12-26-h2-plantation-nursery.md`.

</details>

<a id="s-2-85"></a>

#### 🧪 2.85 Garden and Hydroponics

Short-cycle garden beds, greenhouse soil, and hydroponic systems (NFT, DWC, drip substrate, aeroponic) with reusable growing medium profiles, cycle tracking, yield logging, and append-only EC/pH/temperature/reservoir readings. Advisory only: out-of-range flags compare readings against each cycle's target bounds and never diagnose plant disease. *(On branch `feat/h2-garden-hydroponics`, awaiting DB tests and merge approval; not tried in a browser.)*

<details>
<summary>Technical detail</summary>

*First recorded as: H2 Slice 7 Garden and Hydroponics (`063_garden_hydroponics.sql`, `backend/.../horticulture/`, web **Garden & Hydro** tab in `CropsPage`)*

- **Database (`supabase/migrations/063_garden_hydroponics.sql`):**
  - Reuses `growing_medium_profiles` and `growing_medium_profile_versions` (`009`); idempotently seeds 4 global v1 templates (`nft_leafy`, `dwc_raft`, `coco_drip`, `rockwool_slab`).
  - Creates `hort_cycles` (zone-scoped short cycles, system kind, medium version FK, dates, plant count, inherited or overridden EC/pH target ranges, status, `yield_kg`).
  - Creates append-only `hort_nutrient_readings` (`forbid_mutation()` trigger, `corrects_id` void/correction lineage, `ux_hort_nutrient_readings_corrects`) and view `current_hort_nutrient_readings` (`security_invoker = true`).
  - Enables RLS with read-only `field_operator` select policies; revokes direct writes from `authenticated`.
- **Backend (`backend/src/main/java/com/bumi/agropastura/horticulture/`):**
  - Routes under `/api/v1/farms/{farmId}/horticulture` require scope `crop` and module `horticulture_hydroponics`: `GET/POST /media` (`MANAGER` write, idempotent), `GET/POST /cycles` & `PATCH /cycles/{cycleId}` (`SUPERVISOR` write, idempotent create, inherits medium target bounds), `GET/POST /readings` (`FIELD_OPERATOR`, idempotent, advisory `ecOutOfRange`/`phOutOfRange`), `GET /summary`.
  - Registers `GrowingMedium`, `HortCycle`, `NutrientReading`, and `HortSummary` in `ContractTest`; adds `HorticultureApiTest`.
- **Web UI (`frontend/src/components/HorticultureSection.tsx`, `OperationsPages.tsx`):**
  - Adds **Garden & Hydro** tab to **Crops** with sub-tabs (`Cycles`, `Nutrient readings`, `Growing media`), KPI summary, advisory notice, out-of-range badges, formula-safe CSV export (`downloadCsv`), cycle creation & completion with yield prompt, reading logging & append-only voiding, manager medium creation, pure `HorticultureView` SSR tests (`HorticultureSection.test.tsx`), and full EN/ID localization (`crop.garden`, `hort.*`).
- **Verified offline (26 December 2026):** backend 465 main + 161 test Java compiled, `ContractTest` 4/4 pass; frontend `npm ci` (205 pkgs), `tsc --noEmit` 0 errors, `vitest` 56/56 files (**262/262** tests), `npm run build` pass (48.55s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h2-garden-hydroponics-design.md`, `docs/superpowers/plans/2026-12-26-h2-garden-hydroponics.md`.

</details>

<a id="s-2-86"></a>

#### 🧪 2.86 Budgets and Margin

Manager/owner-only cost and margin management across the farm: append-only manual expenses and income entries, period budgets vs actual variance, organization-level overhead allocation policy (`area_ha` / `head_days` / `output_kg`, `direct_cost` / `equal`), and batch/herd/farm margin rollups combining expenses, stock issues, crew labour, direct equipment logs, and internal transfers. **Money/cost management and CSV export only — no banking, payment disbursement, or general ledger.** Missing costs stay `null` with `incomplete: true` and explicit `missingReasons`, never coerced to `0`. *(On branch `feat/h2-budgets-margin`, awaiting DB tests and merge approval; not tried in a browser.)*

<details>
<summary>Technical detail</summary>

*First recorded as: H2 Slice 8 Budgets and Margin (`064_budgets_margin.sql`, `backend/.../finance/`, web **Finance** page `FinancePanel.tsx`)*

- **Database (`supabase/migrations/064_budgets_margin.sql`):**
  - `finance_allocation_policies`: organization-level `crop_basis`, `livestock_basis`, `overhead_split`, `currency`.
  - Append-only `farm_expenses` and `farm_income` (`forbid_mutation()` trigger, `corrects_id` void/correction lineage) with views `current_farm_expenses` and `current_farm_income` (`security_invoker = true`).
  - `farm_budgets`: period, category (`all` or expense category), target (`farm|block|zone|batch|herd`), planned amount, status (`draft|active|archived`).
  - Manager-only RLS policies on all 4 tables; direct writes revoked from `authenticated`.
- **Backend (`backend/src/main/java/com/bumi/agropastura/finance/`):**
  - Routes under `/api/v1/farms/{farmId}/finance` require `Role.MANAGER` + any operational scope + module `ag_business`: `GET/PUT /allocation-policy`, `GET/POST /expenses`, `GET/POST /income`, `GET/POST /budgets`, `PATCH /budgets/{budgetId}`, `GET /budgets/variance`, `GET /margin`.
  - Margin rollup pulls `current_farm_expenses`, `inv_ledger` (`movement_type = 'issue'`), `CrewService.earnings`, `equipment_logs` (`inv_ledger_id is null` to prevent double counting), `current_internal_transfers`, and `current_farm_income`. Allocates farm overhead across crop batches and herds using `head_days` (`livestock_head_delta` + `livestock_day`), `area_ha`, or `output_kg`.
  - Registers `AllocationPolicy`, `FarmExpense`, `FarmIncome`, `FarmBudget`, `BudgetVariance`, `UnitMargin`, and `FinanceMarginSummary` in `ContractTest`; adds `FinanceApiTest`.
- **Web UI (`frontend/src/components/FinancePanel.tsx`, `AppShell.tsx`, `App.tsx`):**
  - Adds manager-only **Finance** nav page hidden when role < `manager` or `ag_business` is disabled, with tabs (`Margin`, `Expenses`, `Income`, `Budgets`, `Cost policy`), money-management disclaimer, incomplete-cost warning banners & badges, formula-safe CSV export (`downloadCsv`), pure `FinanceView` SSR tests (`FinancePanel.test.tsx`), and full EN/ID localization (`nav.finance`, `fin.*`).
- **Verified offline (26 December 2026):** backend 465 main + 161 test Java compiled, `ContractTest` 4/4 pass; frontend `npm ci` (205 pkgs), `tsc --noEmit` 0 errors, `vitest` **262 passed, 0 failed**, `npm run build` pass (16.71s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h2-budgets-margin-design.md`, `docs/superpowers/plans/2026-12-26-h2-budgets-margin.md`.

</details>

<a id="s-2-87"></a>

#### 🧪 2.87 Role Dashboards (Owner, Manager, Supervisor)

Read-only role-based overviews built from H2 records and `FaunaAnalyticsService`, embedded above **Today**: **Owner** (multi-farm rollup + incomplete-cost propagation), **Manager** (farm margin/budget KPIs, lots, labour, equipment, work orders, pen heat stress), and **Supervisor** (daily attendance, upcoming/overdue work orders, lots, equipment down, pen heat stress — **zero money/cost/rate/margin numbers**). Pen heat stress is advisory only (never controls barn equipment). **No new SQL migration.** *(On branch `feat/h3-role-dashboards` stacked on `feat/h2-budgets-margin`; not tried in a browser.)*

<details>
<summary>Technical detail</summary>

*First recorded as: H3 Slice 9 Role Dashboards (`backend/.../dashboard/`, web `RoleDashboardSection.tsx` in `Dashboard.tsx`)*

- **Backend (`backend/src/main/java/com/bumi/agropastura/dashboard/`):**
  - `GET /api/v1/farms/{farmId}/dashboards/supervisor?date=` (`Role.SUPERVISOR` + operational scope; no money/cost/rate/margin fields).
  - `GET /api/v1/farms/{farmId}/dashboards/manager?from=&to=` (`Role.MANAGER` + operational scope; includes finance block when `ag_business` is enabled).
  - `GET /api/v1/farms/{farmId}/dashboards/owner?from=&to=` (`Role.OWNER`; aggregates `accessibleFarmsInSameOrganization` and sets org `totalCostIdr`/`marginIdr` to `null` with `incomplete: true` if any farm has missing costs).
  - Reuses `FinanceService`, `CrewService`, `FaunaAnalyticsService`, and `ModuleConfigService`. Registers all 7 DTOs in `ContractTest`; adds `RoleDashboardApiTest`.
- **Web UI (`frontend/src/components/RoleDashboardSection.tsx`, `Dashboard.tsx`):**
  - Pure `RoleDashboardView` for SSR testing (`RoleDashboardSection.test.tsx`), role-gated tabs, date/range filters, incomplete-cost warning banners, advisory **Pen Heat Stress** table, formula-safe CSV export (`downloadCsv`), and full EN/ID localization (`roledash.*`).
- **Verified offline (26 December 2026):** backend 468 main + 162 test Java compiled, `ContractTest` 4/4 pass; frontend `npm ci` (205 pkgs), `tsc --noEmit` 0 errors, `vitest` 57/57 files (**265/265** tests), `npm run build` pass (18.41s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h3-role-dashboards-design.md`, `docs/superpowers/plans/2026-12-26-h3-role-dashboards.md`.

</details>

<a id="s-2-88"></a>

#### 🧪 2.88 Forecasts and Risk

Statistical range projections for **crop yield** (`kg`), **forage** (`kg`), **milk** (`L`), and **eggs** (`piece`) built from historical `trace_lots`, plus advisory unusual-value risk flags (`HIGH_REJECT_RATE`, `OUTPUT_OUTLIER_HIGH`/`LOW`, `MORTALITY_SPIKE`, `EXTREME_WATER_CHEMISTRY`). Insufficient history (`< 4` samples or `< 28` days span) stays `sufficientData: false` with `null` estimates — never coerced to `0`. Advisory only; never diagnoses disease. **No new SQL migration.** *(Integrated on `merge/h2-h3-slices-5-10`, merged into local `main`; not tried in a browser.)*

<details>
<summary>Technical detail</summary>

*First recorded as: H3 Slice 10 Forecasts and Risk (`backend/.../forecast/`, web `ForecastRiskSection.tsx` in `Dashboard.tsx`)*

- **Backend (`backend/src/main/java/com/bumi/agropastura/forecast/`):**
  - `GET /api/v1/farms/{farmId}/forecasts/summary?lookbackDays=180&horizonDays=30` (`Role.SUPERVISOR` + operational scope; `lookbackDays` 30–730, `horizonDays` 7–180).
  - Weekly bucket mean ± `1.28 * sampleStd` projected over `horizonDays / 7.0` (floored at `0`) plus half-window `trendPct`.
  - Risk flags sorted `CRITICAL` first then newest `observedOn` (capped at 100): high reject rate (>15% warn, >30% crit), output outliers (`|z| >= 2.5` warn, `>= 3.5` crit), 7-day rolling mortality spike (>=3 head warn, >=5 crit), extreme pH (<4.5 or >8.5) / EC (>4.0 mS/cm).
  - Registers `StreamForecast`, `UnusualValueFlag`, and `ForecastRiskSummary` in `ContractTest`; adds offline `ForecastMathTest` and DB `ForecastApiTest`.
- **Web UI (`frontend/src/components/ForecastRiskSection.tsx`, `Dashboard.tsx`):**
  - Embedded below `RoleDashboardSection` on **Today** for supervisors and above, with horizon selector (`14/30/60/90d`), advisory notice, range table, unusual-value flags table, formula-safe CSV export (`downloadCsv`), pure `ForecastRiskView` SSR tests (`ForecastRiskSection.test.tsx`), and full EN/ID localization (`forecast.*`).
- **Verified offline (26 December 2026, full combined tree `merge/h2-h3-slices-5-10`):** backend 481 main + 168 test Java compiled, `ContractTest` **4/4**, `ForecastMathTest` **4/4**; frontend `tsc --noEmit` **0 errors**, `vitest` 61/61 files (**273/273** tests), `npm run build` pass (19.68s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h3-forecasts-risk-design.md`, `docs/superpowers/plans/2026-12-26-h3-forecasts-risk.md`.

</details>

<a id="s-2-89"></a>

#### 🧪 2.89 Post-Production: Bulk Storage, Processing, Quality & Recall

Complete **H4 (Slices 11–13)** behind organization module switch **`post_production` (OFF by default)** and scope **`post_production`**: bulk storage units (silos, tanks, cold rooms, warehouse bays) with advisory sensor history, grading/packing splits, mass-balanced processing runs (`input = output + loss`), append-only Certificates of Analysis (CoA), forward/backward recall trace with downstream quarantine cascade, and bulk handoff with an optional per-organization default buyer stored in `org_settings.default_handoff_buyer_name` (replaced the former hardcoded `"PT Surya Boga Nusantara"` default in Wave 2 PR 6). Records and CSV export only — no banking or payment disbursement; sensor alerts advise only. *(Merged into `main`.)*

<details>
<summary>Technical detail</summary>

*First recorded as: H4 Slices 11–13 Post-Production (`065`–`067`, `backend/.../postproduction/`, web **Post-prod** view `PostProductionPanel.tsx`)*

- **Database:**
  - `supabase/migrations/065_post_production_storage.sql`: `pp_storage_units` (optional FK to `cold_rooms`/`tanks`), append-only `pp_storage_movements`, `pp_grading_runs`, and `pp_grading_outputs`.
  - `supabase/migrations/066_post_production_processing.sql`: append-only `pp_processing_runs` (SQL mass-balance check `abs(total_input_kg - (total_output_kg + loss_kg)) <= 0.001`), `pp_processing_inputs`, and `pp_processing_outputs`.
  - `supabase/migrations/067_post_production_quality_recall.sql`: append-only `pp_coa_records` (`current_pp_coa_records` view), `pp_bulk_handoffs` (recipient default now read from `org_settings.default_handoff_buyer_name`, nullable; Wave 2 PR 6 removed hardcoded `"PT Surya Boga Nusantara"`), and `pp_bulk_handoff_lots`.
  - RLS enabled on all 10 tables (read-only `field_operator`; direct writes revoked from `authenticated`).
- **Backend (`backend/src/main/java/com/bumi/agropastura/postproduction/`):**
  - Routes under `/api/v1/farms/{farmId}/post-production` enforce `Role` + `post_production` scope + `modules.requireEnabled(orgId, "post_production")`.
  - Emits `POST_PRODUCTION_PROCESSED`, `LOT_RECALL_QUARANTINED`, and `BULK_HANDOFF_DISPATCHED` to `domain_events_outbox`.
  - Recursive CTE recall trace walks `trace_lot_edges` upstream & downstream, listing affected storage units, CoAs, and handoffs; quarantine cascade updates downstream non-voided lots and marks affected handoffs `recalled`.
  - Masks processing costs and handoff values to `null` for non-managers. Blocks quarantined/voided lots and failed CoAs on handoff.
  - Registers 9 DTOs in `ContractTest`; adds offline `PostProductionMathTest` and DB `PostProductionApiTest`.
- **Web UI (`frontend/src/components/PostProductionPanel.tsx`, `AppShell.tsx`, `App.tsx`):**
  - **Post-prod** nav view hidden (and redirected to Dashboard) unless `modulesByFarm[farmId].post_production === true`.
  - Tabs: **Storage & grading**, **Processing** (with live mass-balance badge), **Quality & CoA**, **Recall trace** (upstream/downstream + Manager+ quarantine cascade), **Bulk handoff** (recipient prefilled only if `org_settings.default_handoff_buyer_name` is set, CSV export).
  - Pure `PostProductionView` SSR tests (`PostProductionPanel.test.tsx`), full EN/ID localization (`nav.postprod`, `pp.*`).
- **Verified offline (26 December 2026):** backend 484 main + 170 test Java compiled, `ContractTest` **4/4**, `PostProductionMathTest` **3/3**; frontend `npm ci` (205 pkgs), `tsc --noEmit` **0 errors**, `vitest` **62/62 files (275/275 tests)** (after `'80.0%'` → `'80%'` test assertion fix), `npm run build` pass (51.18s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h4-post-production-design.md`, `docs/superpowers/plans/2026-12-26-h4-post-production.md`.

</details>

<a id="s-2-90"></a>

#### 🧪 2.90 Horizon 5 — Selling (`commerce_b2b`, Slices 14–16)

B2B commercial records and repeat-safe plain CSV accounting export, strictly gated by org module switch `commerce_b2b` (**OFF by default** in `009_h1_foundation_hooks.sql`) and scope token `commerce` (`048_scope_tokens.sql`). **Commercial record management and CSV export only — NO banking, NO payment processing or disbursement, NO double-entry general ledger.** Missing prices stay `null` (`Unpriced` in UI), never coerced to `0`. *(Merged into `main`; DB tests & OpenAPI pending Docker; not tried in a browser.)*

<details>
<summary>Technical detail</summary>

*First recorded as: H5 Selling (`068`–`070`, `backend/.../commerce/`, web **Commerce** page `CommercePanel.tsx`)*

- **Database (`supabase/migrations/068`–`070`):**
  - `068_commerce_contacts_contracts.sql` (Slice 14): `com_counterparties` (`customer | supplier | both`, code, name, tax ID, contact, payment terms days, active; RLS `field_operator` select, API write `manager`), `com_contracts` (`sale | purchase`, nullable `unit_price_idr`, min/max qty, validity dates, status; `manager`-only RLS), `com_quotes` (optional contract link, auto-calculated `total_amount_idr` when priced; `manager`-only RLS).
  - `069_commerce_orders_dispatch.sql` (Slice 15): `com_orders` and `com_order_lines` (composite tenant FKs; `supervisor` select with prices masked by API), append-only `com_weighbridge_tickets` (`forbid_mutation()` trigger, generated `net_kg = gross_kg - tare_kg`, `deduction_kg <= net_kg`, `corrects_id` correction chain, optional FKs to `truck_loads(id, farm_id)` and `mill_tickets(id, farm_id)` from `041_harvest_reconciliation.sql`, `current_com_weighbridge_tickets` view with `security_invoker = true`), and append-only `com_lot_dispatches` (links orders, active `trace_lots`, and optional weighbridge tickets).
  - `070_commerce_invoices_export.sql` (Slice 16): `com_invoices` (commercial record with `total_idr = subtotal_idr + tax_idr`, `currency = 'IDR'`, `guard_com_invoice_core()` trigger restricting edits to valid status transitions `draft -> issued|voided`, `issued -> exported|voided`, `exported -> voided` and forbidding delete), append-only `com_export_batches` (`target_system = 'plain_csv'`, partial unique `ux_com_export_batches_idem` on `(farm_id, idempotency_key)`), and append-only `com_export_batch_items` (`unique (farm_id, invoice_id)` guarantees **no invoice can ever be exported twice**). Manager-only RLS.
- **Backend (`backend/src/main/java/com/bumi/agropastura/commerce/`, `DomainEventPublisher`):**
  - Outbox constants: `COMMERCE_ORDER_CONFIRMED`, `COMMERCE_LOT_DISPATCHED`, `COMMERCE_EXPORT_BATCH_CREATED`.
  - Base path `/api/v1/farms/{farmId}/commerce` (no actuator-word segments). Every endpoint enforces `guard.requireScope(user, farmId, minRole, "commerce")` AND `modules.requireEnabled(orgId, "commerce_b2b")`.
  - Price masking: `summary` and `orders` mask money totals/prices to `null` for supervisors (`pricesMasked: true`); `contracts`, `quotes`, `invoices`, and `export-batches` require `Role.MANAGER`.
  - Quarantined/voided/already-dispatched `trace_lots` are blocked (`409 Conflict`); active lot dispatch marks `trace_lots.status = 'dispatched'` and emits `COMMERCE_LOT_DISPATCHED`.
  - Export batches support idempotent replay by `Idempotency-Key` and deduplicated snapshot rows; re-exporting an already-exported invoice returns `409 Conflict`.
  - Pure math validators (`computeWeighbridgeNet`, `computeOrderLineTotal`, `computeInvoiceTotals`, `selectExportableInvoiceIds`) tested offline in `CommerceMathTest`. Registers 11 DTO pairs in `ContractTest`; adds DB integration test `CommerceApiTest`.
- **Web UI (`frontend/src/components/CommercePanel.tsx`, `AppShell.tsx`, `App.tsx`, `types/api.ts`, `api/client.ts`, `en.ts`, `id.ts`):**
  - **Commerce** nav view (`ShoppingBag` icon) hidden and redirected to `Dashboard` unless `modulesByFarm[farmId].commerce_b2b === true`.
  - 5 role-aware tabs: **Contacts & Contracts**, **Orders & Dispatch**, **Weighbridge**, **Invoices**, **Accounting Export** (one-click formula-safe plain CSV download via `downloadCsv`), plus explicit `Notice tone="warn"` non-banking/no-payment disclaimer.
  - Pure `CommerceView` SSR tests (`CommercePanel.test.tsx`) and full EN/ID localization (`nav.commerce`, `com.*`).
- **Verified offline (26 December 2026):** backend 484 main + 170 test Java compiled, `CommerceMathTest` **6/6**, `ContractTest` **4/4**; frontend `npm ci` (205 pkgs), `tsc --noEmit` **0 errors**, `vitest` 62/62 files (**276/276** tests), `npm run build` pass (24.88s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- **Design and plan:** `docs/superpowers/specs/2026-12-26-h5-commerce-design.md`, `docs/superpowers/plans/2026-12-26-h5-commerce.md`.

</details>

<a id="s-2-91"></a>

#### 🧪 2.91 Horizon 6 — Whole Company Analytics (Slices 17–20)

Read-only executive analytics and stateless what-if margin simulation built directly over existing H1–H5 records (**no new SQL migration**): **Season Comparison** (Slice 17), **What-If Planning** (Slice 18), **Machine Failure Warning** (Slice 19, advisory only — **zero money fields**, visible to supervisors), and **Sustainability Report** (Slice 20, water & nutrient intensity per tonne + circular reuse share). Missing costs and zero-output denominators stay `null` / `incomplete: true` (never coerced to `0`). Advisory & cost-management only — no banking, no payment processing, no general ledger, no equipment control. *(Merged into `main`; DB test & OpenAPI pending Docker; not tried in a browser.)*

<details>
<summary>Technical detail</summary>

*First recorded as: H6 Slices 17–20 Whole Company (`backend/.../company/`, web **Company** view `CompanyAnalyticsPanel.tsx`)*

- **Backend (`backend/src/main/java/com/bumi/agropastura/company/`):**
  - Base path `/api/v1/farms/{farmId}/company` (zero actuator words). No new SQL migrations.
  - `GET /season-comparison?aFrom=&aTo=&bFrom=&bTo=` (`Role.MANAGER` + operational scope + `ag_business`): compares Season A vs Season B yield (`trace_lots.weight_kg`), income, known/exact cost, margin, `costPerKgIdr`, `marginPerKgIdr`, and deltas across `accessibleFarmsInSameOrganization` for org managers/owners (or single farm). Propagates `incomplete`.
  - `POST /what-if` (`Role.MANAGER` + operational scope + `ag_business`): stateless simulation over `FinanceService.marginSummary()` plus `current_farm_expenses` (`utilities` as water cost, `feed` as feed cost, remainder floored at `0` as other known cost). Applies bounded deltas (`waterCostDeltaPct` `-80..300`, `feedCostDeltaPct` `-80..300`, `priceDeltaPct` `-80..300`, `yieldDeltaPct` `-80..200`); keeps `projectedTotalCostIdr`, `projectedMarginIdr`, and `marginDeltaIdr` as `null` when baseline is incomplete while still computing `knownCostDeltaIdr`.
  - `GET /machine-risk?asOf=&lookbackDays=365` (`Role.SUPERVISOR` + `equipment | field_ops | crop | livestock` scope; **no `ag_business` gate, zero money fields**): advisory `0..100` risk score over non-retired `equipment` + `equipment_logs` (`CURRENTLY_DOWN` +45, `FREQUENT_BREAKDOWNS` +18/+30, `HIGH_DOWNTIME` +12/+25, `OVERDUE_MAINTENANCE` +10/+20, `HIGH_USAGE_HOURS` +15). Sparse records (`< 3` logs or `< 30d` span, not down) return `insufficient_data`.
  - `GET /sustainability?from=&to=` (`Role.MANAGER` + operational scope): aggregates `trace_lots` tonnes, `irrigation_events` (`volume_l / 1000`, non-voided), `block_nutrient_entries` (`purchased_input`, non-voided), `fertilizer_nutrient_credits` (reused NPK `kg`), and `current_internal_transfers` (`manure_to_soil`, `residue_to_feed`, `byproduct_to_feed` converting `t`/`kg`), computing `m³/t`, `kg/t`, and `nutrientReuseSharePct` (`null` on zero denominator).
  - Pure math helpers tested offline in `CompanyAnalyticsMathTest`; registers 8 DTO pairs in `ContractTest`; adds DB test `CompanyAnalyticsApiTest`.
- **Web UI (`frontend/src/components/CompanyAnalyticsPanel.tsx`, `AppShell.tsx`, `App.tsx`, `types/api.ts`, `api/client.ts`, `en.ts`, `id.ts`):**
  - **Company** nav view (`Building2` icon) hidden and redirected to `Dashboard` for `field_operator`.
  - Role-aware tabs: supervisors see **Machine Risk** only; managers & owners see **Season Comparison**, **What-If Planning**, **Machine Risk**, and **Sustainability** with formula-safe CSV downloads (`downloadCsv`) and advisory banners.
  - Pure `CompanyAnalyticsView` SSR tests (`CompanyAnalyticsPanel.test.tsx`) and full EN/ID localization (`nav.company`, `h6.*`).
- **Verified offline (27 December 2026):** backend 494 main + 175 test Java compiled, `CompanyAnalyticsMathTest` **5/5**, `ContractTest` **4/4**; frontend `npm ci` (205 pkgs), `tsc --noEmit` **0 errors**, `vitest` **65/65 files (283/283 tests)**, `npm run build` pass (20.54s).
- **Database tests and saved API description:** verified on scratch PostGIS, 28 December 2026 ([§3.6](#s-3-6)). Not tried in a browser.
- **Design and plan:** `docs/superpowers/specs/2026-12-27-h6-company-analytics-design.md`, `docs/superpowers/plans/2026-12-27-h6-company-analytics.md`.

</details>

<a id="s-2-92"></a>

#### 🧪 2.92 Unified Feeding Service & Stock Shortfall Ledger

Routes both web (`POST /api/v1/farms/{farmId}/livestock/feedings`) and mobile (`POST /api/v1/farms/{farmId}/animal-groups/{id}/events`, type `feeding`, optional `itemId`) through one transactional `FeedingService` (`072_feeding_stock.sql`). Never rejects field truth when feed stock is short, unlinked (free-text phone entry), or when the `inventory` module is switched off. *(Built on `feat/feeding-stock` PR 1 and `feat/feeding-ui` PR 2 of the feeding & species profiles plan; awaiting PR 3–5 and merge.)*

<details>
<summary>Technical detail</summary>

*First recorded as: Feeding PR 1 (`072_feeding_stock.sql`, `FeedingService.java`, `FeedingController.java`) and PR 2 (web & mobile feed picker + unsettled feedings view)*

- **Database (`supabase/migrations/072_feeding_stock.sql`):**
  - Append-only `lvs_feeding_stock_entries` (`forbid_mutation()`, `status` in `posted | short | unlinked | inventory_off | settled`, `settle_mode` in `draw | link_existing | no_stock`, `no_stock` requires non-blank `reason`) and `lvs_feeding_ledger_links` (unique `inv_ledger_id` so one stock issue pairs with at most one feeding).
  - Security-invoker view `current_lvs_feeding_stock` returns the latest entry per `event_id`. Pre-`072` feedings have no entry and are not flagged in bulk.
- **Inventory & Feeding (`InventoryService.issueAvailable`, `FeedingService`, `FeedingController`):**
  - Locks `animal_groups` row, checks duplicate `eventId` / `Idempotency-Key` (`executeAtomic` on `/livestock/feedings`), then locks `inv_items` and draws `min(wanted, unreserved usable stock)` in FEFO order.
  - **Known limit:** Lot expiry is judged on the farm-local feeding day (so backdated offline feedings still draw stock that was good on that day), while the `inv_ledger` row is dated `now()`, so its cost falls on the sync day in finance rollups.
  - Free-text phone feedings (`itemId == null`) save as `unlinked`; `inventory` module off saves as `inventory_off`.
  - Supervisor endpoints: `GET /api/v1/farms/{farmId}/livestock/feedings/unsettled` (unsettled feedings + unlinked `feed` herd issues) and `POST /api/v1/farms/{farmId}/livestock/feedings/{eventId}/settle` (`draw | link_existing | no_stock`, `Idempotency-Key`).
- **Finance (`FinanceService.marginSummary`):**
  - Herds with `short`, `unlinked`, or `inventory_off` feedings in `[from, to)` add `"unsettled_feedings"` to `missingReasons` and mark `incomplete: true`.
  - Transfer rollup excludes stock-moving transfers (`and inv_ledger_id is null`) so herd costs come strictly from `inv_ledger` without double-counting.
- **Web (`feat/feeding-ui`, PR 2):**
  - `frontend/src/types/api.ts` adds `FeedingResult`, `UnsettledFeeding`, `UnlinkedHerdIssue`, and `UnsettledFeedingsResponse`; `frontend/src/api/client.ts` updates `recordLivestockFeeding` (returns `FeedingResult`, optional `Idempotency-Key`) and adds `unsettledFeedings` / `settleFeeding`.
  - `LivestockOperations.tsx` filters inventory items to `category === 'feed'`, auto-fills unit, includes a "Not in the list" toggle (with graceful fallback to typed name + unit when inventory is unavailable/empty), shows a plain-word shortfall notice after saving, and renders `<UnsettledFeedings />`.
  - `components/livestock/UnsettledFeedings.tsx` (+ pure SSR `UnsettledFeedings.test.tsx`) shows asked/drawn/missing kg, hides settle controls from `field_operator`, requires a reason for `no_stock`, and supports `draw`, `link_existing`, and `no_stock`.
  - `FieldDataPages.tsx` removes `'feeding'` from the generic herd event `<select>`, defaults to `'weighing'`, and links to the Livestock tab (`feed.movedHint`). All 23 `feed.*` strings are matched in `en.ts` and `id.ts`.
- **Mobile (`feat/feeding-ui`, PR 2):**
  - `ApiClient.invItems(farmId)` and `FieldWorkController` cache `category == 'feed'` items locally as `'feed_item'` (`feedItems`).
  - `ops_forms.dart` adds `FieldKind.feedItem` and `unlistedFeed` (`'__unlisted__'`), sending `itemId` + item unit when picked and omitting `itemId` when unlisted or replaying legacy queued payloads. `ops_screen.dart` hides the dropdown when the cache is empty so typed fields show; `ops_labels.dart` maps `'itemId'`; `app_en.arb` / `app_id.arb` add `opsFeedNotInList`.
  - `mobile/test/ops_test.dart` covers picked item, unlisted feed, and legacy queued feeding replay.
- **Verified:**
  - PR 1 scratch Postgres (`bumi-pg-pr1`, 27 December 2026): 77/77 tests passed (`ContractTest`, `FeedingServiceTest`, `FeedingApiTest`, `FinanceApiTest`, `LivestockApiTest`, `CoreOpsApiTest`, `InventoryApiTest`, `TransfersApiTest`, `FaunaRationServiceTest`) + `OpenApiTest` 3/3.
  - PR 2 web (27 December 2026): `tsc --noEmit` 0 errors, Vitest 67/67 files (291/291 tests, incl. `UnsettledFeedings.test.tsx` 3/3 & `i18n.test.ts` 3/3), `npm run build` 22.00s.
  - PR 2 mobile (27 December 2026): `flutter gen-l10n` passed, `flutter analyze` 0 issues in PR 2 files (1 pre-existing info lint in `test/crop_treatment_test.dart:10:1`), `flutter test` 204 passed / 1 pre-existing failure in `test/crop_treatment_test.dart` (matches PR 0 baseline 201 passed, 1 failed).

</details>

<a id="s-2-93"></a>

#### 🧪 2.93 Inventory Lot Holds & Trace-Lot Quarantine Propagation

Blocks held inventory lots from FEFO issue, reservation, feeding, and ration runway using a single database definition (`inv_lot_blocked(uuid)` / `inv_lot_block_reason(uuid)`). A quarantine or void on a linked `trace_lot` or any of its ancestors through `trace_lot_edges` propagates automatically to stock lots already received into inventory. *(Built on `feat/lot-holds`, PR 3 of the feeding & species profiles plan, stacked on `feat/feeding-ui`; awaiting PR 4–5 and merge.)*

<details>
<summary>Technical detail</summary>

*First recorded as: Feeding PR 3 (`073_inventory_lot_holds.sql`, `LotHoldTest.java`)*

- **Database (`supabase/migrations/073_inventory_lot_holds.sql`):**
  - Append-only `inv_lot_hold_events` (`forbid_mutation()`, `action` in `hold | release`, non-blank `reason` up to 500 chars) and append-only `inv_lot_trace_links` (`primary key (inv_lot_id, trace_lot_id)`), backfilled from `internal_transfers` rows where `stock_action = 'receive'`.
  - Stable SQL functions `inv_lot_block_reason(p_lot uuid)` (`'manual' | 'trace_lot' | null`) and `inv_lot_blocked(p_lot uuid)`. Walks `trace_lot_edges` ancestors with recursive `union` (not `union all`) so cycles terminate.
  - Adds `held_stock_present boolean not null default false` to `lvs_feeding_stock_entries` and refreshes `current_lvs_feeding_stock` (`security_invoker = true`). Read-only RLS policies for `field_operator`.
- **Backend (`InventoryService`, `InventoryController`, `TransferService`, `FaunaRationService`, `FeedingService`):**
  - `POST /api/v1/farms/{farmId}/inventory/lots/{lotId}/hold` and `/release` (supervisor+, body `{reason}`). Cross-farm lot ids return `403`. Manual release never lifts a trace-lot hold.
  - `InventoryService.stockLots`, `InventoryService.stock`, and `FaunaRationService.stock` all exclude `inv_lot_blocked(l.lot_id)` so issue, reserve, feeding, and ration runway agree. Bin transfers, counts, and negative adjustments remain allowed.
  - `TransferService` calls `inventory.linkTraceLot` for both the transfer lot and `sourceTraceLotId` on `receive` transfers.
  - `LotDto` gains `blocked` and `blockReason`; `FeedingDto` and `UnsettledFeedingDto` gain `heldStockPresent`. Feeding when only held stock is available saves as `short` with `heldStockPresent = true` and sorts first in the unsettled list.
- **Web (`feat/lot-holds`, PR 3):**
  - `InventoryPanel.tsx` renders `LotListSection` with held badges (`inv.heldManual` / `inv.heldTrace`) and inline supervisor Hold / Release controls (Release shown only for manual holds). `UnsettledFeedings.tsx` displays the `feed.heldStockPresent` warning badge. All EN/ID strings matched in `en.ts` and `id.ts`.
- **Verified (27 December 2026):**
  - Scratch Postgres (`bumi-pg-pr3`, `55435`, `001`–`073` + `081`): `LotHoldTest` **9/9** + `InventoryApiTest`, `TransfersApiTest`, `FaunaRationServiceTest`, `FeedingServiceTest`, `FeedingApiTest`, `OpenApiTest` (**42/42**) — **51/51 backend tests passed**.
  - Web: `tsc --noEmit` 0 errors, Vitest **67/67 files (293/293 tests)**, `npm run build` **27.99s**.

</details>

<a id="s-2-94"></a>

#### 🧪 2.94 Species Traits, Private Org Profile Versions & Soilless Zones

Closes the cross-organization RLS read leak on `crop_profile_versions`, `soil_profile_versions`, and `species_profile_versions`, adds optional biological trait columns to `species_profile_versions` (Tier 1 seeds only, unconfirmed placeholders), and makes soilless zones safe across the zone list, water balance, and nightly scheduler. *(Built on `feat/species-traits`, PR 4 of the feeding & species profiles plan, stacked on `feat/lot-holds`.)*

<details>
<summary>Technical detail</summary>

*First recorded as: Feeding PR 4 (`074_species_traits.sql`, `SpeciesProfileSchemaTest.java`, `SoillessZoneTest.java`)*

- **Database (`supabase/migrations/074_species_traits.sql`):**
  - Replaces `crop_v_read`, `soil_v_read`, and `spec_v_read` so versions are readable only when the parent profile is global (`organization_id is null`) or the signed-in user belongs to its organization, and grants `select` on the profile/version tables to `authenticated`.
  - Adds `species_key` (required, same check list as `animal_groups.species`) and nullable `purpose` (`meat | egg | dairy | breeder`) on `species_profiles`; backfills `cattle` and `goat`.
  - Adds nullable traits on `species_profile_versions`: `tracking_mode`, `tracking_unit` (includes `'colony'`), `uses_feed`, `feed_mode` (`uses_feed = false` permits only `none` or null), `harvest_mode`, `output_types` (locked to `'milk' | 'egg' | 'wool' | 'live_animal'` matching `ck_livestock_events_product`), `allowed_event_types`, and `enabled_calc_modules` (rejects entries containing `@`).
  - Seeds Tier 1 global versions only (`CATTLE` v2, `GOAT` v2, plus `CATTLE_BEEF`, `CATTLE_DAIRY`, `POULTRY_BROILER`, `POULTRY_LAYER` v1, all marked `"PLACEHOLDER pending veterinary/husbandry review"`). All v1 rows remain untouched with null traits.
- **Backend & Web:**
  - `SpeciesProfile` and `SpeciesProfileVersion` map the new columns (`StringArrayTypeHandler` for `text[]`).
  - `QueryService.zoneSummaries` returns null `soilCode`, `fieldCapacityMm`, and `wiltingPointMm` for soilless zones; `RunService.resolveDay` throws `RunFailure("zone has no soil profile")` (captured as `status = "failed"`, `errorDetail = "zone has no soil profile"`); `NightlyScheduler` skips zones without a soil profile.
  - Web `types/api.ts` allows nullable soil fields; `ZoneList.tsx` and `ZoneWorkspace.tsx` display `zones.soilless` (EN `"Soilless"`, ID `"Tanpa tanah"`) and omit FC/WP reference lines when null.
- **Verified (27 December 2026):**
  - Scratch Postgres (`bumi-pg-pr4`, `55436`, `001`–`074` + `081` + seeds): `ContractTest` **4/4**, `SeedSmokeTest` (**11 → 15** profiles), `SpeciesProfileSchemaTest` **4/4**, `SoillessZoneTest` **4/4**.
  - Web: `tsc --noEmit` 0 errors, Vitest **67/67 files (293/293 tests)**, `npm run build` **31.97s**.

</details>

<a id="s-2-95"></a>

#### 🧪 2.95 Dated Herd Profiles & Purpose-Aware Analytics

Assigns an immutable `species_profile_version` to a herd from an effective date so earlier days preserve their prior profile. Skips weight-gain FCR for non-terminal herds (e.g. layers, dairy), resolves threshold keys cleanly with species fallback, cites `species_profile_version` in run provenance, and unconditionally refuses new `fish` herds in livestock. *(Built on `feat/herd-profiles`, PR 5 of the feeding & species profiles plan, stacked on `feat/species-traits`.)*

<details>
<summary>Technical detail</summary>

*First recorded as: Feeding PR 5 (`075_herd_profile_assignments.sql`, `HerdProfileService.java`, `HerdProfileTest.java`)*

- **Database (`supabase/migrations/075_herd_profile_assignments.sql`):**
  - Append-only `herd_profile_assignments` (`forbid_mutation()`), validated by `guard_herd_profile_assignment()` trigger enforcing herd belongs to farm, profile belongs to global or same org, and `species_profiles.species_key = animal_groups.species`. Read-only RLS for `field_operator`.
  - Widens `run_input_refs_ref_type_check` to include `'species_profile_version'`.
- **Backend (`HerdProfileService`, `LivestockController`, `Fauna*`, `HerdEventService`):**
  - `GET /api/v1/farms/{farmId}/livestock/profiles`, `GET` / `POST /api/v1/farms/{farmId}/livestock/groups/{groupId}/profile` (POST: supervisor+). Assigning queues `fauna.ration`, `fauna.thi`, and `fauna.stocking` from `effective_from` through today (bounded by `maxCascadeDays`, reason `'manual'`).
  - `FaunaStockingModule.Group` and `FaunaRationModule.RationInput` gain optional `thresholdKey` (and `harvestMode` on ration) with legacy overloads so herds without a profile produce identical outputs with no `thresholdKey` emitted. Non-terminal herds skip weight-gain FCR with `"weight-gain feed conversion does not fit this herd's purpose"`; appetite and feed runway continue to run.
  - `FaunaAnalyticsService` omits a herd from a pen module only if its profile's `enabled_calc_modules` explicitly excludes that module. Both analytics and ration services cite `species_profile_version` in `run_input_refs`.
  - `HerdEventService.createGroup` removes `bumi.livestock.aquaculture-enabled` and always returns `400` pointing new `fish` herds to the aquaculture module. Existing fish herds remain readable.
- **Web (`feat/herd-profiles`, PR 5):**
  - `HerdIntelligence.tsx` adds exported `SpeciesProfileSelect` (default `"Not set"` / `"Belum diatur"`, filtered by species) inside the herd creation drawer, assigning the chosen profile dated today on save. Matched EN/ID keys in `en.ts` and `id.ts`.
- **Verified (27 December 2026):**
  - Scratch Postgres (`bumi-pg-pr5`, `55437`, `001`–`075` + `081` + seeds): `HerdProfileTest` **8/8**, `LivestockApiTest` **22/22**, `FaunaRationServiceTest` **7/7**, `ContractTest` **4/4**, `FaunaRationModuleTest`, `FaunaStockingModuleTest`, `OpenApiTest` — all passed.
  - Web: `tsc --noEmit` 0 errors, Vitest **67/67 files (294/294 tests)**, `npm run build` **27.34s**.

</details>

<a id="area-l"></a>

### 🖥️ Web App

The desk view for supervisors, managers and owners.

<a id="s-2-46"></a>

#### ✅ 2.46 Web App Guide, Page by Page

Every page: what it shows, and what each role can do there.

<details>
<summary>Technical detail</summary>

The sidebar holds **32 views across 6 groups** (`today`, `land_water`, `crops`, `animals`, `work_stock`, `company`), driven by the single typed registry in `frontend/src/lib/menuRegistry.ts` together with the hash-route guard and Quick Search (`Ctrl/Cmd+K`). Empty groups are hidden automatically. The top bar has the farm picker, connection status, theme picker ([§2.49](#s-2-49)), quick search (Ctrl/Cmd+K) and the `EN | ID` switch. The open page is kept in the address (`#/zones`), so back, refresh and links work.

"Everyone" means no role limit was found on the page; the server still checks each request.

| Page (address) | What you see | What you can do, and from which role |
|---|---|---|
| Sign in | logo, farm photo, language | email and password |
| **Today** (`dashboard`) | role dashboards (Owner org rollup, Manager margin/ops, Supervisor ops with zero money), advisory pen heat stress, getting-started checklist, key figures, forecast, missing readings, plans waiting for approval, overdue work, coming crop stages, open alerts, shift handover logbook (`ShiftHandoverPanel`) | open the record behind each line; log shift handover: everyone; role tabs follow access level; continue setup & refresh weather: manager |
| **Alerts** (`alerts`) | all farms, also closed ones, with filters, history, and collapsible bilingual **Response playbook** checklists (`alertPlaybooks.ts`) with `#/help` Care Encyclopedia links | acknowledge, resolve, and create work order from playbook: supervisor |
| **Irrigation** (`irrigation`) | planned, done and advised water per month and zone | propose a plan: everyone; approve: supervisor |
| **Crops** (`crops`) | scouting, pest scouting & audit evidence pack, harvests, stage timeline, yields, garden & hydroponic short cycles, growing media, nutrient readings | record & nutrient readings: everyone; void scouting & short cycles: supervisor; stage length, growing media & audit evidence pack/CSV: manager |
| **Work** (`work`) | work orders, equipment and logs (with cost/vendor), machine cost summary, pens, herds, quarantine, crews, contractors, attendance, piece-rate output, earnings | start, finish, log: everyone; create and cancel, equipment cost fields, crews/attendance/piece entries: supervisor; machine cost summary, pay rates, earnings summary, payroll CSV export: manager |
| **Reports** (`reports`) | submitted field reports with photos, templates | publish a template: manager |
| **Morning round** (`morning`) | one grid with all zones, printable day sheet | save readings: everyone; also calculate: supervisor |
| **Compare** (`compare`) | soil moisture of up to four zones side by side | choose zones |
| **Field guide** (`help`) | plain explanations of field terms plus searchable bilingual **Species & Crop Care Encyclopedia** (advisory, non-diagnostic) showing active farm profile numbers | read |
| **Zones** (`zones`) | zone cards, soil water history, calculation trace, next 48 hours, alerts | daily input: everyone; calculate, handle alerts: supervisor |
| **Map** (`map`) | satellite map with layers, water network, terrain, satellite indices, digital twin, animals and tractors | measure: everyone; export: supervisor; draw and import: manager |
| **Sensors** (`sensors`) | live cards per place, charts for 24 hours, 7 and 30 days | tanks and cold rooms: manager |
| **Devices** (`devices`) | online, stale and simulated counts, battery and days left | register, attach, change key, retire: manager |
| **Inventory** (`inventory`) | stock, lots, bins, movements (with costs), holds, circular transfers, cost valuation and issued cost by consumer | issue, move: everyone (costs hidden); receive (optional unit cost), hold, correct, transfers: supervisor (view everyone, summary/CSV export manager); cost summary and CSV export: manager |
| **Palm harvest** (`palm`) | bunches, average bunch weight, yield, losses, rotation, by block and planting year; plantation stands, age groups, palm counts, nursery batches, replanting plans | record a harvest: everyone; block details, stands, palm counts, nursery: supervisor; replanting plans: manager |
| **Finance** (`finance`) | budgets vs actual, manual expenses & income, overhead allocation policy, batch/herd/farm margin rollup, CSV export (no banking/payments) | manager and owner only |
| **Palm harvest** (`palm`) | bunches, average bunch weight, yield, losses, rotation, by block and planting year | record a harvest: everyone; block details: supervisor |
| **Lots** (`lots`) | production lots from oil palm, crop harvests, and livestock outputs; filters, trace links, quarantine holds | view: everyone; release & backfill: manager |
| **Post-production** (`postprod`, **off by default**) | bulk storage units & advisory sensors, grading/packing splits, mass-balanced processing, CoA quality papers, forward/backward recall + quarantine, bulk handoff (configurable default buyer in `org_settings`), CSV export | gated by `post_production` switch + scope; view: everyone (costs/values masked); grading/processing/CoA: supervisor; storage units, recall quarantine, handoff: manager |
| **Modules** (`modules`) | organization module switches (all 11 keys; `water_iot` and `health_biosecurity` labeled informational/idle) with disable confirmation and live bootstrap refresh | owner only (no module gate) |
| **Team** (`team`) | organization members, DB-only pending invites (auto-claimed on bootstrap), role edits, farm assignments, 12-scope editor, soft deactivation with last-owner protection | owner only |
| **Settings** (`settings`) | active calculation configs (`calc_config_versions`) and org operational defaults (`org_settings.default_handoff_buyer_name`); appends new immutable versions | manager and owner |
| **Audit log** (`auditlog`) | append-only operational history (alert transitions, fertilizer dispositions, inventory ledger, lot holds, aquaculture profile changes) with filters, expandable details, and CSV export | manager and owner |
| **Profiles** (`profiles`) | biological profile editor for `crop`, `soil`, and `species` (clone global profile, publish immutable versions with validation; read-only note for Aquaculture → Profile Limits) | manager and owner |
| **Livestock** (`livestock`) | animals, breeding, weights, rations, grazing, performance, Qurban plans, manure and biogas, vet visits | weigh, feed, graze: everyone; the rest & vet visits (view costs/record/void/CSV): supervisor; manure: field work everyone, discard, void and digesters supervisor, release manager |
| **Labels** (`labels`) | QR labels for zones, herds, equipment, work orders | print |
| **Setup** (`setup`) | eleven forms: irrigation done, plan, treatment, soil water start, soil test, zone values, farm location, line values, power; buttons for Setup wizard and Add a farm | by form, from field operator to manager; wizard: manager; add farm: owner |
| **Fertilizer** (`fertilizer`) | batches, quality checks, packs, credits, stock for sale (a batch line can take from a manure lot) | most actions: supervisor; release and pack types: manager |
| **Fire watch** (`fire`) | dry days, risk level, hot spots, patrols with photos | view only |

</details>

<a id="s-2-69"></a>

#### ✅ 2.69 Operations Menus

The largest web extension: Today, Alerts, Irrigation, Crops, Livestock, Work, Reports, Morning round and Compare, plus quick search, filters, paged lists, numeric CSV export, module-scoped water staleness markers, mobile drawer shell, and accessible queue cards.

<details>
<summary>Technical detail</summary>

*First recorded as: Web Operations Menus*

- **Navigation and Today:** Added dedicated sidebar views for Today, Alerts, Irrigation, Crops, Livestock, Work, Reports, and morning rounds while retaining existing Zones, Map, Sensors, Devices, Inventory, Fertilizer, Setup, Team, Palm, and Qurban views. Today combines missing zone readings, irrigation plans awaiting approval, incomplete runs, overdue work, open alerts, and upcoming crop stages; queue entries link directly to the relevant record or workflow.
- **Alerts and irrigation:** Alerts now span all farm scopes and include farm-level and resolved history, with farm, status, severity, date filters, and named actors. Irrigation view filters planned, completed, and advised water by month and zone. Field operators can submit plans in `pending_approval`; only supervisor approval makes a plan active, and cancellation remains audited.
- **Crops:** Added crop scouting and harvest entry, yield summaries, lifecycle stage timelines, and per-stage duration inputs. Forecasts follow only explicitly ordered crop lifecycle stages and configured durations; profiles without that order intentionally show no forecast.
- **Livestock and work:** Livestock view now combines animal registry, breeding records, individual/group weighings, ration planning, feed issue through inventory, grazing entry/exit, and performance metrics; existing pen, group, and quarantine workflows remain in Work, and Qurban planning stays available. Work supports creating, assigning, starting, completing, and cancelling orders, plus equipment logs. Reports view publishes bilingual templates, reads submitted reports, and loads authenticated photo attachments.
- **Morning round and navigation:** Morning round uses farm-local dates/time zone, submits zone readings, reports partial failures and incomplete calculations, and prints a one-zone daily sheet. Ctrl/Cmd+K searches zones, devices, inventory items, and map places; query/hash deep links preserve selected records from search, alerts, and QR targets.
- **Analysis and inventory:** Added side-by-side moisture comparison for up to four zones and localized plain-language explanations for field terms. Inventory now displays movement history and stock by bin and exports CSV with formula-injection escaping. Zone, device, alert, and snapshot lists support filters/pagination; snapshot history highlights stale periods associated with `RECALC_WINDOW_EXCEEDED`.
- **UI gaps hardening (`013_list_indexes.sql`, server paging, web polish):**
  - **Database indexes:** `013_list_indexes.sql` adds `ix_alerts_farm_seen` on `anomaly_alerts (farm_id, last_seen_date desc, created_at desc, id desc)` and `ix_inv_ledger_farm_created` on `inv_ledger (farm_id, created_at desc, id desc)`.
  - **Server filters and offset paging:** `GET /farms/{farmId}/alerts` adds optional `status`, `severity`, `from`, `to`, `limit` (1–200), and `offset` with `id desc` tie-breaking (`status` overrides `includeResolved`; unknown `status`/`severity` returns `400`). `GET /farms/{farmId}/zones/{zoneId}/snapshots` adds optional `offset` with `id desc` tie-breaking. `GET /farms/{farmId}/inventory/movements` adds optional `q` (literal `position(lower(?))` match on item code, item name, or lot code so `%` and `_` are plain text), `category`, `type`, farm-timezone `from`/`to` dates (`(l.created_at at time zone f.timezone)::date`), `limit` (1–500), and `offset`.
  - **Complete alert access & compliance reasons:** Shared `lib/paging.ts` (`PAGE_LIMIT = 200`, `mergePage`, `fetchAll`) prevents duplicate rows when records shift between pages. `App.loadAll` fetches all open alerts per farm so Today and staleness markers never miss rows past 200. `AlertsPage` applies server-side filters, queries farms via `Promise.allSettled` with a partial-failure notice (`alerts.farmsFailed`), provides "Load more" (`ui.loadMore`), warns when text search only covers loaded rows (`alerts.searchLoadedOnly`), displays translated alert labels via `formatEnumLabel`, and shares `AlertActionDialog` with `AlertsPanel` and `ActionQueue` to enforce reasons for `PHI_CONFLICT_ON_HARVEST`, `RETROACTIVE_PHI_CONFLICT`, and `RETROACTIVE_WITHDRAWAL_CONFLICT`.
  - **CSV & inventory movements:** Extracted `lib/csv.ts` (`toCsv`, `downloadCsv`) so numeric quantities stay unquoted (e.g. `-5` exports as `-5`, not `'-5`) while strings starting with formula characters (`=`, `+`, `-`, `@`, `\t`, `\r`) remain escaped. Split movements into a lazy `InventoryMovements` tab with 300 ms debounced search, type and date filters, localized `inv.movementType.*` labels, "Load more", and full filtered CSV export via `fetchAll` (showing `inv.exportCut` if capped). Bin Stock now filters by the shared search query and category (`filterBinStock`).
  - **Zone, snapshot & device lists:** Added `lib/zoneFilter.ts` (`filterZones`, `pageOf`) with water-status (`OK`, `STRESS`, `CRITICAL`, `none`) and `alertsOnly` filters in `ZoneList`; plain data refreshes preserve the current page while filter changes reset to page 1 and selection changes jump to `pageOf`. Snapshots gain "Load older days" (`workspace.loadOlder`) with stale-response protection via `zoneIdRef`. `DevicesPanel` filters `lastSeenAt` in the farm's time zone (`seenBetween` via `farmLocalDate`).
  - **Module-scoped water staleness:** `lib/staleness.ts` (`waterStaleFrom`, `isStale`) counts only unresolved `RECALC_WINDOW_EXCEEDED` alerts for the zone whose `details.moduleKey` is `water_balance` or absent, taking the earliest valid `YYYY-MM-DD` `staleFrom`. Stale periods render as a Recharts `ReferenceArea` shaded in `var(--c-warnSoft)`, a `WARNING` badge in `ZoneHeader` and `ZoneList`, and row tags in the snapshot table.
  - **Phone & tablet layout:** `AppShell` renders a 280 px fixed left drawer at `<= 900 px` with backdrop, `Escape` close, focus movement/return, and `visibility: hidden` when closed; `.collapse-btn` hides on narrow screens while `.menu-btn`, quick search, and the status dot (with visually hidden text) stay visible. Moved `<= 640 px` rules from `style.css` into `@layer components` of `theme/theme.css` so they win over legacy specificity, added `100dvh` height and `@media (pointer: coarse)` 44 px / 16 px touch sizing, and auto-scrolls `.right` into view when opening a zone on narrow viewports.
  - **Queue cards & real CSS colour check:** Added `QueueCard` (text severity badge, zone pill/button suppressed for farm-level alerts, translated title, message, last-seen date) and `queueCounts` on `Dashboard` with a `dash.viewAllAlerts` button when more than 6 items are open. Replaced literal `#222` and `rgb(...)` values in `style.css` with theme variables (`printInk`/`printBg` in `theme/colors.ts` keep printed daily sheets dark on white in dark mode), and updated `theme.test.ts` to read `style.css` and `theme/theme.css` via `readFileSync`.
- **Responsive Today queue:** KPI cards and action groups use theme tokens, wrapping links, and single-column touch targets on narrow screens; queue labels remain readable without horizontal overflow.
- **Data contracts and localization:** `037_web_menu_operations.sql` adds irrigation approval state and configured crop-stage durations. Livestock block lookup is farm-scoped and guarded by the livestock module; web forms use existing livestock APIs for animal, mating, weight, ration, feeding, grazing, and performance data. New UI labels exist in English and Bahasa Indonesia; farm-local date formatting avoids UTC-day drift.
- **Validation:** Verified on branch `feat/ui-gaps-hardening` against scratch DB `bumi-pg-ui` (port `55434`, all migrations including `013_list_indexes.sql` applied cleanly): frontend `npx vitest run` passed (**203/203**), `npx tsc -b` passed with 0 errors, and `npm run build` succeeded. Targeted backend checks passed for `H1HardeningTest` (Flyway discovery with `013_list_indexes.sql`), `InventoryApiTest` (**18/18**, 0 skipped), and all 5 new `ApiFlowTest` paging/filter tests (0 skipped). Full backend suite (`mvn test -Dtest=!SimulatorE2ETest`): **1124 run, 33 failures, 10 errors, 0 skipped** — zero failures in UI-gaps changes; all failures/errors were pre-existing or unrelated (`ApiFlowTest.http_roleBoundaries`, `ContractTest`, `OpenApiTest`, `EquipmentApiTest` D11, `ComplianceLocksTest`/`CoreOpsApiTest`/`LivestockApiTest` 422s, `NutrientApiTest`, `FireSchemaTest`, `FaunaAnalyticsServiceTest`/`FaunaRationServiceTest` `ck_calc_jobs_subject_type`, `HarvestRunTest`). Live browser checks at `375×812`, `768×1024`, and `1280×800` were not run because `chrome_devtools` MCP is unavailable in this session and no local Supabase `.env` credentials exist for signed-in views.

</details>

<a id="s-2-42"></a>

#### ✅ 2.42 Web Design System

The common look of the web app: colours, cards, tables, charts and the page frame.

<details>
<summary>Technical detail</summary>

*First recorded as: Web UI/UX Overhaul (`frontend/src/theme/`, `components/ui/`, `components/shell/`)*

Visual redesign of the whole web app. API contracts, auth headers, role rules and the advisory-only rule are unchanged. Where an older web section ([§2.9](#s-2-9), [§2.13](#s-2-13)) describes layout, this section replaces it.
- **Design system:** every colour lives in `theme/colors.ts` (a test rejects hex codes anywhere else); `theme/theme.css` holds component styles; Tailwind 4, Plus Jakarta Sans, Fraunces on the sign-in headline, lucide-react icons, Recharts. Shared parts in `components/ui/`: cards, KPI cards, status badges, tables, empty states, notices, progress bars, segmented tabs, modal, slide-over drawer, skeleton loader.
- **Readable words:** `lib/format.ts` turns backend codes into words in English and Indonesian (`FLOW_METER` shows as `Flow Meter`). API calls keep the raw codes.
- **App shell:** collapsible left sidebar (icons, active state, open-alert count, user, role, sign out); top bar with page title area, one farm selector (remembered; Dashboard, Zones and Devices offer "All farms"), connection status and `EN | ID` switch. The open screen is kept in the address (`#/zones`), so back and refresh work.
- **Sign in:** split screen with a farm photo ([§2.56](#s-2-56)), headline, tagline and three highlights.
- **Dashboard (new):** zones, water stress, open alerts and devices reporting; soil-water table per zone; "Needs action" list. A value with no data shows `—`, never a made-up zero.
- **Zones:** action queue cards with severity stripe; Acknowledge and Resolve open a note dialog (note is optional and sent as `reason`); zone summary strip; closing-moisture chart with field capacity and wilting point lines; result tiles and trace; daily input with source and quality per value, empty stays missing.
- **Map:** full-width map with satellite basemap by default (Esri World Imagery; OSM, Topo, Blank kept), one floating toolbar, floating layer panel, slide-over panels for water network, terrain, satellite and digital twin.
- **Devices:** total, online, stale and simulated counts; type icons; status pills; retire and key change ask in a dialog.
- **Inventory:** summary tiles, search and category filter, available-share bar, lot tags, new entry in a side drawer.
- **Labels, Field setup, Fertilizer:** same card, table, tab and form style; label search.
- **Errors:** a server error with no message now still shows a warning.

</details>

<a id="s-2-32"></a>

#### ✅ 2.32 QR Label Printing

Prints QR labels that the phone can scan.

<details>
<summary>Technical detail</summary>

*First recorded as: Web QR Label Printing (`frontend/src/components/LabelsPanel.tsx`)*

- **Where:** web app > `Labels` tab, EN/ID. Pick a farm and a kind (zone, animal group, pen, equipment, work order), untick what is not needed, print.
- **Content:** each label carries a QR with `bumi://v1/{type}/{id}` (the format the mobile scanner accepts), the name, the code and the kind, 50 mm wide. Page header and controls are hidden in print.
- **Rules:** retired equipment and completed or cancelled work orders get no label. Data comes from the existing APIs, so module and scope access rules apply. Pen labels load from `/farms/{farmId}/pens` (`Pen` / `Kandang`).
- **Library:** `qrcode-generator` (in-browser; nothing is sent to any outside service).
- **Limits:** one fixed label size.

</details>

<a id="s-2-9"></a>

#### 🗄️ 2.9 First Web App (replaced)

The first web version, kept for history. [§2.42](#s-2-42) and [§2.46](#s-2-46) describe the current one.

<details>
<summary>Technical detail</summary>

> **Update:** the screens described here were replaced by [§2.42](#s-2-42) and [§2.46](#s-2-46). Read those for how the web app works now.

- **`Login.tsx`:** Supabase email/password sign-in.
- **`App.tsx`:** Header with view switcher (`Zones` | `Devices`), user email, sign-out. Loads all accessible farms, zones, and open alerts on mount; loads devices per farm when viewing `Devices`.
- **`ActionQueue.tsx`:** Cross-farm live alert queue sorted by severity (`CRITICAL` → `WARNING` → `INFO`), then `OPEN` before `ACKNOWLEDGED`, then latest `lastSeenDate`. Click selects zone; `supervisor+` gets inline Acknowledge/Resolve buttons.
- **`ZoneList.tsx`:** Zone list cards displaying code, name, water status badge, open alert count badge, farm, active crop/stage, soil code, area, and latest closing storage vs FC/WP.
- **`TraceViewer.tsx`:** Snapshot detail card with acceptance/water status badges, missing/optional/non-measured summaries, active flag badges, 3-way irrigation cards (planned/actual/effective), balance metrics (opening, ETc, R_eff, drainage, advisory refill, closing), and expandable step-by-step calculation trace supporting **both Trace v1 and Trace v2**.
- **`DailyInputForm.tsx`:** Daily reading entry (`rainfall_mm`, `temp_max_c`, `et0_mm`, `soil_moisture_mm`) with per-field source and quality selectors; empty values are explicitly sent as `null` + `'missing'`. Save-only for `field_operator`; save-and-run (with `crypto.randomUUID()` `Idempotency-Key`) for `supervisor+`.
- **`AlertsPanel.tsx`:** Zone-scoped alert table with "include resolved" toggle, occurrence count/date range, and `supervisor+` Ack/Resolve buttons.
- **`DevicesPanel.tsx`:** Per-farm table showing serial, type code, attachment target (+ `meterRole`), relative `lastSeenAt` (flagged `stale` after 30 min), battery voltage, and `simulated` badge.
- **`api/client.ts`, `lib/roles.ts`, `lib/supabase.ts`, `types/api.ts`:** Typed fetch client attaching Supabase JWT, role-rank helper, and shared TypeScript DTOs (audited against Java DTOs by `ContractTest.java`).

</details>

---

<a id="area-m"></a>

### 📱 Phone App

Made for the field: works without signal, large buttons, both languages.

<a id="s-2-47"></a>

#### ✅ 2.47 Phone App Guide, Screen by Screen

Every screen, and what it does without signal.

<details>
<summary>Technical detail</summary>

The app works without signal. Records are saved on the phone, shown at once, and sent when a connection returns. The header pill shows the sync state.

| Screen | What it does | Without signal |
|---|---|---|
| Sign in | email and password, then downloads farms and permissions. With a shift PIN, the app opens on the PIN screen instead | yes, with the shift PIN ([§2.53](#s-2-53)) |
| Home (My Work) | counters, my work orders, quick buttons (reading, irrigation, issue, sensors, scan, all tools), zone cards | shows saved data |
| Tasks and work order | filters; start, tick checklist, complete, add photos | yes, queued |
| Report and inspection | form built from a server template, optional GPS point and photos | yes, queued |
| Record forms | 17 kinds of crop, water, livestock and equipment records; dates within 60 days; comma decimals accepted | yes, queued |
| Field Ops launcher | tiles filtered by module and permission scope | yes |
| Map | farm zones coloured by alerts, search, zone actions, location button | saved zones; background map needs signal |
| Alerts | filters; supervisor+ acknowledge and resolve; operators can report an issue | read only |
| Stock and Use | look up stock, record usage ([§2.35](#s-2-35)) | usage needs care after a lost reply ([§2.43](#s-2-43)) |
| Equipment | search and log hours, fuel, maintenance, breakdown, repair | queued |
| Scan | read a QR label and jump to the item | yes for saved items |
| Sensors | latest values and charts ([§2.45](#s-2-45)) | last saved list |
| Irrigation plans | coming plans; supervisor+ cancels | no |
| Fire watch | start a patrol, add stops with GPS and photos, finish ([§2.59](#s-2-59)) | yes, queued |
| Profile | sync queue, conflicts, photos, Sync now, farm, language and theme switch ([§2.49](#s-2-49)), sign out | yes |

</details>

<a id="s-2-53"></a>

#### 🧪 2.53 Offline Sign-In with a Shift PIN

The crew can reopen the app without signal using a PIN, up to 12 hours after the last online sign-in.

<details>
<summary>Technical detail</summary>

*First recorded as: Offline Sign-In with a Shift PIN (phone)*

A crew member can close the app in a place with no signal and open it again.
- **Set up:** Profile, under offline storage: **Set PIN** (6 digits, typed twice; a 4 or 5 digit PIN made earlier still opens the app until it is changed). The same place changes it.
- **Use:** when a PIN exists and the last online sign-in is at most 12 hours old (build setting, 1 to 24), the app opens on the PIN screen. It shows saved farms, zones and work, and queues new records. **Sign in with email instead** is on the same screen.
- **Safety:** the PIN is stored salted and hashed in the phone's secure storage. Five wrong tries in a row remove it. Another user signing in removes it. Signing out removes it. Unlocking never skips server sign-in: queued records are sent only with a valid login token of the same user.
- **Limits:** after the 12 hours the phone needs signal and an email sign-in. A short PIN protects against a casual finder, not against someone who can read the phone's storage.
- **Checked:** tests for the PIN rules, the start-up screen and the setup dialog; phone analyzer and all tests. **Not checked** on a real device in airplane mode.

**Fingerprint or face unlock (added to this feature)**

- **What it does:** a shortcut for the PIN. On the PIN screen a **Use fingerprint or face** button appears, and the system prompt opens by itself when the screen opens. A good scan opens the app the same way a right PIN does. Cancel the prompt and the PIN field is still there.
- **Turn on:** Profile, offline storage, switch **Fingerprint or face unlock**. The switch shows only when a PIN exists **and** the phone has a sensor with at least one enrolled fingerprint or face. Turning it on asks for one good scan first.
- **Rules that stay the same:** the PIN is still required and still works. The 12 hour window (`OFFLINE_SHIFT_GRACE_HOURS`) is checked before the prompt, and after it the phone needs signal and an email sign-in. Another user signing in, signing out, or five wrong PINs removes the PIN **and** the switch, so setting a new PIN later starts with biometric off. Changing the PIN keeps the switch. Unlocking never skips server sign-in.
- **Fingerprint or face only:** the prompt does not accept the phone's own screen PIN or pattern, so someone who knows that code cannot open the shift.
- **How it is built:** `local_auth`; `BiometricService` ([biometric_service.dart](mobile/lib/core/auth/biometric_service.dart)) wraps the plugin and answers false on any plugin error. The on/off flag lives in secure storage (`bumi.biometric_unlock`) next to the PIN hash. Android: `MainActivity` now extends `FlutterFragmentActivity` and the manifest asks `USE_BIOMETRIC`. iOS: `NSFaceIDUsageDescription` in `Info.plist`. Texts are in both language files.
- **Checked:** a test for the flag (needs a PIN, survives a PIN change, removed with the PIN after five wrong tries); phone analyzer and tests. **Not checked** on a real phone or with Face ID; the system prompt itself is not covered by tests.

**Remember language and farm (added to this feature)**

- **Language:** the EN | ID choice is saved on the phone when it is tapped. The app opens in that language after a restart and on the sign-in and PIN screens, and **signing out does not reset it**. The server's default language (`defaultLocale`) only applies when nobody on this phone ever picked one.
- **Farm:** the farm a person last opened is saved per person (`farm:<userId>`). The next sign-in or PIN unlock opens that farm. If the person lost access to it, or it is gone, the app opens the first farm in the list.
- **Where it lives:** a new table `app_settings` (key, value) in the phone database, schema version 4 (existing phones add it on update). `clearAll` after sign-out deliberately leaves it alone, since these are preferences and not farm data. A save that fails is ignored and never breaks a screen.
- **Checked:** tests that settings are saved, replaced and survive `clearAll`, and that a language pick is read back by a fresh app start; phone analyzer. **Not checked:** the farm memory has no test yet, and nothing was tried on a real phone.

**Slow PIN hash (security fix S9)**

- **Problem:** the PIN was stored as one SHA-256 pass with a salt. A PIN has only 10,000 to 1,000,000 values, so someone who copied the stored hash could try them all in well under a second.
- **Now:** PBKDF2-HMAC-SHA256 with 100,000 rounds (`OfflineSessionManager.defaultPinIterations`), a random 16 byte salt, stored as `pbkdf2-sha256$<rounds>$<hex>`. Each guess costs 100,000 HMAC calls, so trying all 6 digit PINs takes hours or days on a phone-class chip instead of a blink. The hash runs in a separate isolate so the screen does not freeze, and the hashes are compared in constant time.
- **Phones that already have a PIN:** the old plain hash still verifies once, and is replaced by the new form on that unlock. Nobody has to set a new PIN.
- **Limits:** a short PIN is still weak against someone who can read the secure storage; the five-wrong-tries removal only protects against tries made through the app. Rounds are kept in the stored text, so the number can be raised later without breaking old PINs (an old hash is not re-upgraded to a higher count). Timing on a real phone was not measured.
- **Checked:** tests for the new stored form, a different hash for the same PIN with a new salt, and an old-style PIN that opens once and is upgraded; analyzer.

**Protect phone data (security fix S8)**

Three gaps, three fixes:

- **Encrypted phone database.** The database (`bumi_agropastura.db`: queued records, cached farms, zones, alerts, documents, weather, settings) is now encrypted with SQLCipher (`sqflite_sqlcipher`). A random 256-bit key is made on first start and kept in the phone's secure storage (Android Keystore / iOS Keychain) under `bumi.db_key`. Someone who copies the file (a rooted phone, a backup, a lost-phone image) sees noise without the key.
- **Phones that already hold a plain database:** on the next start the file is detected as readable, every table is copied into a new encrypted file (`sqlcipher_export`, schema version kept), and the new file replaces the old. Queued records survive. If the key is ever lost or the file cannot be opened, the file is deleted and made again empty: nothing in it could be read anyway, and the next sync downloads farm data again (records still waiting to be sent would be lost).
- **The key survives sign-out.** Sign-out empties the database but keeps the file, so the key must stay. `OfflineSessionManager.wipeSession` now clears everything in secure storage **except** `bumi.db_key`.
- **No cloud backup.** Android: `allowBackup="false"`, `fullBackupContent="false"` and `res/xml/data_extraction_rules.xml` that excludes everything from cloud backup and device-to-device transfer (Android 12+). The database, session and PIN never leave the phone.
- **Sign-out ends the session.** After push messages are switched off, `confirmSignOutAndWipe` calls `POST /api/v1/auth/logout` on the server (which forwards to Supabase Auth) and clears local tokens. With no signal the local copy is still removed. Before this, the refresh token stayed on the phone after "sign out".
- **Backend-only auth (no Supabase in mobile):** `supabase_flutter` and `SUPABASE_URL`/`SUPABASE_ANON_KEY` were removed from the mobile app. Mobile signs in, refreshes expired JWTs, and signs out solely through `POST /api/v1/auth/login`, `/auth/refresh`, and `/auth/logout` (`AuthController` on the backend proxies to Supabase Auth). Refresh tokens are stored in OS secure storage (`bumi.refresh_token`) and wiped on sign-out.
- **Tests and desktop** still open a plain file through an explicit `DatabaseFactory`, so all existing tests work unchanged. Test added: sign-out wipe keeps only the database key.
- **Not checked:** nothing was run on a real phone, so the in-place encryption of an existing plain database, the key-lost recovery and the Supabase sign-out are untried. **iOS:** the database is not yet excluded from iCloud/iTunes backup (needs a native flag on the file) and there is no `Podfile` in the repo yet, so the iOS build of SQLCipher is unchecked. If R8/minify is switched on for release later, add `-keep class net.sqlcipher.** { *; }`.

</details>

<a id="s-2-28"></a>

#### 🧪 2.28 Offline Map, QR Scan and Conflict Compare

The farm map without internet, scanning of QR labels, and a side-by-side view when the server refuses a record.

<details>
<summary>Technical detail</summary>

*First recorded as: Mobile Phase 5 (part 1) — Offline Map, QR Labels & Conflict Compare (`mobile/lib/features/map/`, `scan/`)*

> **Update:** labels can be printed from the web ([§2.32](#s-2-32)) and the phone map has online basemaps ([§2.44](#s-2-44)).

**Offline farm map (Field Ops > Farm Map)**
- `maplibre_gl` draws the farm's current GeoJSON (`GET /farms/{farmId}/gis/features`), cached in SQLite on every sync. No base tiles and no tile server, so it works with no connection.
- Farm, block, zone and asset shapes are coloured by type; the view fits the data; tapping a shape shows name, code and area; `My location` reads GPS only on tap.

**QR labels and NFC tags (Field Ops > Scan QR Label)**
- `mobile_scanner` reads QR labels and `nfc_manager` (`4.4.0`) + `nfc_manager_ndef` (`1.1.0`) passively read NFC tags (`bumi://v1/{type}/{id}`) on the same screen when device NFC is enabled. Any other content is rejected and never opened.
- Supported types: `work_order`, `equipment`, `group`, `pen` and `zone`.
- **NDEF decoding (`mobile/lib/features/scan/nfc_reader.dart`):** pure `decodeNdefRecord` / `decodeNdefRecords` handles NFC Forum `RTD_URI` (full prefix table, `0x00` no-prefix for `bumi://`), UTF-8 `RTD_TEXT`, and `Absolute URI` records; prefers the first record that parses as a valid `ScanTarget`; ignores empty/malformed payloads safely. Hardware access sits behind injectable `NfcReader` / `nfcReaderProvider` for widget testing.
- **Platform config:** Android manifest adds `android.permission.NFC` and `<uses-feature android:name="android.hardware.nfc" android:required="false"/>` so phones without NFC can still install the app; iOS `Info.plist` adds bilingual `NFCReaderUsageDescription`. Localized hints (`scanNfcReady`, `scanHintWithNfc`) appear in EN/ID when NFC is available.
- **Pen actions:** scanning a `pen` QR label or NFC tag (requires `livestock` scope and cached pen) offers moving a herd into that pen (`/ops/movement?toPenId={id}`, prefilled in `OpsScreen`) plus quick livestock actions (`feed`, `weight`, `health`, `output`, `birthDeath`) with herd subtitle for every cached group currently in that pen.
- A work order opens directly; equipment, herd, pen or zone offer their actions with the record pre-filled. Only records cached for the active farm and inside the user's scope are offered.
- **Tested:** mobile `scan_test.dart` (5/5), `phase5_test.dart` and `l10n_parity_test.dart` pass; web `LabelsPanel.test.tsx` (4/4) and full web test suite (35/35 files, 186/186 tests) pass. `flutter analyze` reports 0 issues in changed files (1 pre-existing info deprecation in `test/crop_treatment_test.dart:10`).

**Conflict compare (Sync sheet > tap a refused change)**
- Shows the values the user sent (names instead of ids, translated) next to what the server holds now (work order status; herd head count, quarantine, withdrawal; equipment hour meter). Discard stays a separate, explicit action.

**Limits:** no basemap imagery; herd/equipment/zone compare uses the last download; map, camera and physical NFC tag reading not tried on a physical device yet.

</details>

<a id="s-2-44"></a>

#### ✅ 2.44 Current Phone Design and Navigation

The current look and navigation of the phone app: My Work, Map, Alerts and Profile.

<details>
<summary>Technical detail</summary>

*First recorded as: Mobile Institutional AgTech UI/UX Overhaul (`mobile/lib/theme/`, `mobile/lib/widgets/ui/`, all screens)*

- **Design System & Outdoor-First Theme:**
  - `mobile/lib/core/theme/app_colors.dart` aligned 1:1 with web palette (`#F7F7F2` canvas, `#FFFFFF` cards with `1px solid #E5E7EB` hairline border and `16px` radius, `#1B3B2B` Deep Forest Green primary / `#142D20` pressed, `#4E6E58` sage / `#EDF3EF` tint, outdoor high-contrast semantic dots/tints `#16A34A`/`#D97706`/`#DC2626`/`#0284C7`). Zero color literals exist anywhere outside `app_colors.dart` (`theme_test.dart`).
  - `BumiTheme` (`mobile/lib/core/theme/app_theme.dart` + barrel `mobile/lib/theme/bumi_theme.dart`) applies `FontFeature.tabularFigures()` across typography, enforces `48dp×48dp` minimum touch targets (`52dp` buttons & inputs), flat elevation-0 bordered cards, and editorial serif headline reserved strictly for the Login hero (`"Plan the estate. Record the field. Trace every batch."`).
  - `enum_formatter.dart` (`describeEnum` / `formatEnumLabel`) maps raw backend enums (`TELEMETRY_STALE`, `DATA_INCOMPLETE`, `FLOW_METER`, `OIL_PALM`, sources, qualities, statuses) into localized EN/ID human labels with icons and tones, plus Title Case fallback.
- **Reusable UI Kit (`mobile/lib/widgets/ui/`):**
  - `BumiCard` (flat 1px border + optional `3.5px` left status accent bar), `BumiStatusBadge`, `BumiSyncBanner` (`Synced Xm ago` / `Offline · N queued` / `Sync failed · Tap to retry` / `Sign in to sync`), `BumiQuickActionButton`, `BumiNumericField` (explicit Zero-vs-Missing integrity: blank stays `null`/`missing`, typing `0` shows `Recorded` + `"0 is recorded as observed zero"`, inline `Measured`/`Estimated` chips + `Manual` source badge), `BumiBottomSheet` / `showBumiSheet`, `BumiEmptyState`, `BumiSkeleton` / `BumiCardSkeleton`, and `BumiLangToggle` (`EN | ID` segmented pill).
  - Existing `core/widgets/` (`AppCard`, `StatusChip`, `SyncStatusPill`, `TriStateNumberField`, `ActionTile`, `EmptyState`, `ErrorBanner`, `FloatingNavBar`, `KpiCard`, `IconBadge`) now delegate to or mirror these tokens without breaking API compatibility.
- **Navigation Shell, Sync Tracking & Auth:**
  - `MobileShell` updated to 4 workflow-first tabs (`My Work`, `Map`, `Alerts`, `Profile`) inside the dark-forest `FloatingNavBar`, with `Tasks` (`/tasks`) and `Field Ops` (`/field-ops`) cleanly pushed with AppBars & back buttons.
  - Persistent top farm-context switcher + `SyncStatusPill` (`SessionState.lastSyncedAt` / `syncFailed` updated by `FieldWorkController._syncOnce()` and `SessionController.refreshActiveFarmOnline`). Safe sign-out check extracted as shared `confirmAndSignOut`.
  - `LoginScreen` features full-bleed paddy hero with dark-green gradient scrim, crisp logo lockup (decorative image excluded from duplicate screen-reader semantics), top-right `EN | ID` pill, editorial serif headline, password visibility toggle, and `#F7F7F2` bottom card. `OfflinePinScreen` refreshed with centered `BumiCard` and tabular masked PIN input.
- **Screen-by-Screen Overhaul:**
  - **My Work (`home_screen.dart`):** Hero strip with honest field condition/weather badge (never fake numbers), overlapping 4-KPI card, role/module-gated Quick Capture row (`Log Reading`, `Log Irrigation`, `Report Issue`, `Scan QR`, `All Tools`), left-accent `WorkOrderTile` cards with zone pills, horizontal Assigned Zones carousel with status badges & quick-action bottom sheet, and top 3 `AlertSummaryCard` items.
  - **Interactive Map (`farm_map_screen.dart`, `farm_geo.dart`):** Full-bleed MapLibre map defaulting to **Satellite** (Esri World Imagery) when online and **Offline** blank style when offline, with Street/Topo/Offline basemap switcher & layer toggles (Zones/Blocks/Assets), alert-colored polygon fills, floating white circular controls (Layers, Fit Bounds, explicit on-tap GPS Recenter), and `DraggableScrollableSheet` featuring search + zone list + Zone Detail card (`Area`, `Open Alerts`, `Type`, `Log Reading`, `Log Irrigation`, `View Tasks`).
  - **Alerts (`alerts_screen.dart`, `alert_summary_card.dart`):** Filter chips (`All`, `Critical`, `Warning`, `Open`) with counts, `3.5px` colored left border, humanized titles + icons, zone pill (`Farm-wide` when `zoneId == null`), occurrence badge, and `BumiBottomSheet` for Acknowledge/Resolve (`supervisor+`, required non-empty resolution reason preserved). `field_operator` sees read-only details + `Report Issue` CTA.
  - **Contextual Forms & Secondary Screens:** `OpsScreen` displays visually distinct banners for Actual Execution (`irrigation_events`) vs Advisory Schedule (`irrigation_plans`) and groups context fields in `BumiCard`s above individual `TriStateNumberField` cards. `WorkOrderScreen` adds accent header, Required/Optional checklist labels, local photo thumbnail strip (`errorBuilder`-safe, non-blocking `"Queued upload"` badge), and `Log Consumption` shortcut. `ReportScreen` adds explicit GPS coordinates + privacy hint and removable photo thumbnail strip. `StockScreen`/`StockUseScreen` add append-only consumption notice. `TasksScreen` adds filter chips (`All`/`Open`/`Overdue`/`Done`). `EquipmentScreen`, `ScanScreen`, `FieldOpsLauncherScreen`, and `SyncSheet` upgraded with `BumiCard` / `BumiBottomSheet` / live sync sections.
  - **Profile & Sync Queue (`profile_screen.dart`):** Dedicated Tab 4 with live `BumiSyncBanner`, last sync timestamp, Conflicts/Pending/Photos queue previews & compare dialog, `Sync Now`, Account/Role/Shift badge & farm switcher, `EN | ID` toggle, Offline Storage counts + PIN readiness check, and safe Logout button.
- **Localization & Verification:** 100% EN/ID ARB key parity (`flutter gen-l10n`, `l10n_parity_test.dart`), `flutter analyze --no-pub` 0 issues, `flutter test` **92/92 passed** (including new `test/overhaul_ui_test.dart`).

</details>

<a id="s-2-39"></a>

#### 🗄️ 2.39 First Phone Redesign (partly replaced)

The first redesign, partly replaced by [§2.44](#s-2-44).

<details>
<summary>Technical detail</summary>

*First recorded as: Mobile UI Revamp (`mobile/lib/core/theme/`, `mobile/lib/core/widgets/`)*

> **Update:** partly replaced by [§2.44](#s-2-44), for example Field Ops is no longer a bottom tab.

The field app shares the web visual system. Design: `docs/superpowers/specs/2026-12-24-mobile-ui-revamp-design.md`.

- **One colour file.** `core/theme/app_colors.dart` holds every hex code, the same values as the web; `test/theme_test.dart` fails if a colour appears elsewhere.
- **One theme.** `core/theme/app_theme.dart`: bundled Inter font, white 20 dp cards, pill buttons at least 52 dp high, rounded inputs, sheets and dialogs.
- **Shared widgets.** Cards, status chips (colour plus word), headings, list rows, action tiles, number card, buttons with a bottom action bar, empty/error/loading states, sheets and dialogs. Screens are built only from these.
- **Floating bottom bar and sync pill.** The bar shows the name of the selected tab only (others stay readable by screen readers and on long press); the sync pill keeps its five states as tinted chips.
- **Frame.** Dark green top bar (farm selector, sync pill, scan button, menu with language and sign out) over the floating bottom bar.
- **Home.** Photo header running under the top bar with the date, title and role; one card with queued, conflicts, open alerts and zones, each with an icon; then my work and active alerts (severity, message, code) with "See all". The Field Ops shortcut button is gone (the tab does it).
- **Sign-in.** Full-screen farm photo with the logo and the headline "Crops, herds, and field proof — in one place.", form in a rounded panel; PIN unlock uses the same components.
- **Work.** Task cards show status, overdue and priority as worded chips; checklist in one card; start, complete and save sit in a bottom bar above the keyboard.
- **Field Ops.** Tiles two to a row (one with large text) under the same module, scope and role gates; entry forms use shared cards and a bottom Save bar. The measured-value field no longer overflows on a narrow screen.
- **Alerts and sync.** Severity as a coloured chip with its word, shared dialogs for acknowledge, resolve and record comparison, same supervisor-only rule.
- **Stock and equipment.** Expired and waiting-to-send quantities and equipment status are chips; consumption saves from a bottom bar. The old outdoor button is gone.
- **Map and scan.** Full-screen map with layer colours from the colour file, round location button and area sheet; scanner with a viewfinder frame.
- **Photos.** Bundled photos (`mobile/assets/photos/`, see CREDITS.md) for sign-in, Home and the Field Ops section banners; placeholders until the farm has its own. The crop section banner shows the corn seedlings, or the vegetable beds on a farm without the plantation module (horticulture only). The livestock section banner shows the Holstein barn. The resource section keeps the paddy fields.
- **Photo library.** 31 farm photos sit in `assets/images/` at the repo root, ready for the web and phone apps. The first six: `cattle-jersey-feeding.jpg` and `cattle-holstein-feeding.jpg` (dairy barns), `poultry-chickens.jpg`, `corn-seedlings.jpg`, `vegetable-beds.jpg` and `soil-in-hands.jpg`. Each is a JPEG with a long edge of 1920 px (260 KB to 1.1 MB). `assets/images/CREDITS.md` records photographer and Unsplash id (Unsplash License). Photos of things the app does not cover (horse, vineyards) or of cool-climate Western farms were left out. Where they are shown: see [§2.56](#s-2-56).
  - **Added 26 December 2026 (25 photos, about 14 MB; some are now on screens, see [§2.56](#s-2-56)):**
    - Oil palm: `oil-palm-road`, `oil-palm-rows`, `oil-palm-aerial`, `oil-palm-loose-fruit` (loose fruit, brondolan), `oil-palm-tractor` (also fits equipment and the tractor tracker).
    - Livestock: `cattle-cut-grass-feeding` (cut-and-carry feeding), `cattle-grazing`, `cattle-zebu`, `dairy-milking`, `goats-pen`, `sheep-flock` (both fit the Qurban planner), `eggs-tray`.
    - Water and weather: `irrigation-sprinkler`, `irrigation-drip-line`, `irrigation-canal`, `rain-clouds`, `field-sensor` (weather sensor mast).
    - Other crops and people: `hydroponics-greenhouse`, `nursery-seedlings`, `farmer-paddy`, `fields-aerial`, `drone-spraying`.
    - Resources and risk: `warehouse-sacks` (inventory), `compost-hands` (homemade fertilizer), `land-fire` (Fire Watch).
  - **How to use one:** make a reduced copy (900 px long edge) in `mobile/assets/photos/` or `frontend/src/assets/`, and credit it in that folder's `CREDITS.md`. The phone bundles every file in its photo folder, so copy only what a screen shows.
  - **Not found under a free license:** napier grass, a harvested palm fruit bunch, a cold room and an irrigation pump. Take these on the farm.

</details>

---

<a id="area-n"></a>

### 🎨 Look, Language & Brand

Small things that make the apps pleasant to use.

<a id="s-2-49"></a>

#### ✅ 2.49 Dark Mode

Light, dark or automatic, for night rounds. Prints stay light.

<details>
<summary>Technical detail</summary>

*First recorded as: Dark Mode for Night Rounds (web and phone)*

- **Choice:** `Auto` (follows the computer or phone, the default), `Light` or `Dark`. Web: a picker on the sign-in page and in the top bar. Phone: Profile, under preferences. The choice is remembered on the device (web `localStorage` key `bumi.theme`, phone secure storage key `theme_mode`). The phone sign-in screen has no picker; it uses the saved choice or follows the phone.
- **Web:** `theme/colors.ts` holds two sets with the same keys, `ui` and `uiDark`; `theme/mode.ts` picks one, writes the CSS variables and follows system changes. Charts read the variables, so they change at once. Printing is always light, so QR labels stay scannable. The logo sits on a light plate.
- **Phone:** `AppColors` is a Flutter theme extension with `light` and `dark` values, read as `context.colors`. `onBrand` is text on a brand-colour fill; `onDark` is white text on the side colour, photos and the camera.
- **Also fixed:** the small icons on the web sign-in panel were drawn huge, over the headline.
- **Checked:** contrast tests (4.5:1 or better) for the main dark text and background pairs on both apps; web tests and build; phone analyzer and tests. The web sign-in page and a sample layout were looked at in a browser.
- **Not checked:** signed-in web pages with real data, and the phone app on a device or emulator.
- **Limits:** map tiles (satellite, street) and map shapes are not darkened, and map colours already drawn do not change until the map is opened again.

</details>

<a id="s-2-54"></a>

#### ✅ 2.54 Number and Date Formats

Numbers and dates follow the chosen language: `1.234,5` or `1,234.5`.

<details>
<summary>Technical detail</summary>

*First recorded as: Indonesian Number and Date Formats (web and phone)*

- **Numbers:** with Bahasa Indonesia, numbers read `1.234,5`; with English, `1,234.5`. This covers readings, soil water, stock balances and lots, fertilizer costs and nutrients, map and satellite values, chart axes and tooltips, battery voltage, engine hours, map area.
- **Dates:** shown as `25 Des 2026` / `25 Dec 2026` (the phone's English form is `Dec 25, 2026`) for snapshots, alerts, expiry dates, credits and conflict comparisons. The calendar day is never shifted by the viewer's time zone.
- **Missing stays missing:** an unknown value shows `—`, never `0`.
- **Unchanged on purpose:** coordinates, identifiers (for example `EPSG:32748`) and what is typed into forms keep the dot.
- **Code:** web `frontend/src/lib/locale.ts` (`fmtNum`, `fmtFixed`, `fmtDate`); phone `mobile/lib/core/format.dart` (`formatNumber`, `formatDay`).

</details>

<a id="s-2-56"></a>

#### ✅ 2.56 Farm Photos

Farm photos on sign-in, web pages, phone screens and entry forms. They are placeholders until the farm has its own.

<details>
<summary>Technical detail</summary>

*First recorded as: Farm Photos on Screens*

- **Web sign-in:** a rice paddy photo (CC0) replaces the drawn scenery, with a dark wash so the text stays readable.
- **Web Zones:** a corn seedling photo above the action queue.
- **Web pages:** a photo strip on top of Palm harvest (palm road), Livestock (goats), Fire Watch (land fire), Inventory (sacks), Fertilizer (compost) and Sensors (sensor mast), and rain clouds on each weather forecast card. The page list is `PAGE_PHOTOS` in `App.tsx`. All are decorative (empty alt text), so there is nothing to translate.
- **Phone screens:** the same strip (`PhotoStrip` in `core/widgets/photo_banner.dart`) on Fire Watch, stock lookup, Sensors and Equipment.
- **Phone forms:** a photo strip on entry forms: soil (readings), sprinkler (irrigation), drip line (irrigation plan), palm loose fruit (palm harvest), seedlings (scouting), vegetable beds (harvest), dairy barns (feed, movement, weight, health), chickens (output, births and deaths), tractor (engine hours, fuel). Maintenance and fault forms have none, because they also serve facilities.
- **Files:** reduced copies in `mobile/assets/photos/` and `frontend/src/assets/`, credited in each folder's `CREDITS.md`. They are placeholders until the farm has its own.
- **Limit:** the web has no equipment or horticulture screen, so no tractor or hydroponics photo there.

**Checks for 2.54 to 2.56.** Web type check and tests passed before the sign-in and Zones photos were added; the phone analyzer passed before the form photos were added. After that, tests and builds were skipped on request. Phone tests were not run for these changes, and no screen was looked at.

**Checks for the added page and screen photos (26 December 2026).** Web type check, 160 tests and build passed. The phone app was not analyzed or tested: it needs Dart 3.14 and this computer has 3.12, so the edited files were only parsed. The new strip pushes content down, so a phone screen test may need a scroll. No screen was looked at.

</details>

<a id="s-2-36"></a>

#### ✅ 2.36 Logo

The logo in all places, from one source file.

<details>
<summary>Technical detail</summary>

*First recorded as: Brand Logo on Web & Mobile (`assets/logo/logo.png`)*

The one source image is `assets/logo/logo.png` (emblem plus "BUMI AGROPASTURA" lettering). Smaller copies were generated from it for each use; if the source changes, they must be regenerated.
- **Web sign-in:** full logo above the form. It replaces the text heading, and is read by screen readers as the app name.
- **Web header:** the emblem, on a white circle so the dark green stays visible, next to the app name.
- **Web browser tab & home screen:** `favicon.png` and `apple-touch-icon.png` in `frontend/public/`.
- **Mobile sign-in:** full logo in place of the tractor icon and app title (`mobile/assets/logo.png`).
- **Mobile app icon:** the emblem on white, all Android densities and iOS sizes.
- **Mobile start screen:** full logo centred on white (Android launch background and iOS launch image), white in dark mode too.
- **Checked:** web tests and build, Flutter analyze and tests, web sign-in and header viewed in a browser. **Not** tried on a phone or emulator. Android has no adaptive icon, so newer launchers may show the icon inside a shape with a margin.

</details>

---

<a id="area-o"></a>

### 📚 Reference & Testing

For developers.

<a id="s-2-48"></a>

#### ✅ 2.48 Jobs, Calculations, API and Tables

All background jobs, calculation modules, API routes and tables in one place.

<details>
<summary>Technical detail</summary>

**Scheduled jobs.** `BUMI_JOBS_ENABLED=false` turns the calculation and alert jobs off.

| Job | How often | What it does |
|---|---|---|
| Terrain worker, satellite worker | 10 s | process uploaded elevation files and satellite scenes |
| Outbox dispatcher | 15 s | delivers events to their consumers |
| Job worker | 30 s | runs queued calculations |
| Telemetry aggregation | 5 min | hourly and daily sensor summaries |
| Paddock alarm | 5 min | checks animals outside their paddock |
| Nightly scheduler | 15 min | after 01:00 farm time, queues yesterday's water balance |
| Telemetry analytics | 15 min | device health, dew point, sensor bias |
| Field modules | 15 min | pump capacity, irrigation line and salinity checks |
| Fauna scheduler | 15 min | pen heat today, heat and crowding for yesterday |
| Weather import | 15 min | after 00:30 farm time, imports yesterday |
| Rain sync | 1 h | daily rain for the dry-day count |
| Fertilizer expiry | 1 h | opens and closes expiry alerts |
| Vaccination due | 1 h | opens and closes `VACCINATION_DUE` alerts ([§2.72](#s-2-72)) |
| Hot spot sync | 3 h | NASA FIRMS detections near each farm |
| Weather forecast | 6 h | 7-day forecast |

**Calculation modules**

| Module | Subject | Answers |
|---|---|---|
| `water_balance@1`, `@2` | zone, day | how much water is left, and how much to give ([§2.4](#s-2-4), [§2.40](#s-2-40)) |
| `flora.salinity@1` | zone, day | does the soil need flushing ([§2.41](#s-2-41)) |
| `hydraulics.line@1` | line, day | is a line clogged or leaking ([§2.41](#s-2-41)) |
| `hydraulics.capacity@1` | farm, day | can pumps and power carry the plans ([§2.41](#s-2-41)) |
| `telemetry.health@1` | device | is it silent, is the battery running out ([§2.25](#s-2-25)) |
| `telemetry.dewpoint@1` | zone | risk of condensation ([§2.25](#s-2-25)) |
| `telemetry.residual@1` | zone | does the soil sensor drift from the model ([§2.25](#s-2-25)) |
| `fauna.thi@1` | pen | heat stress ([§2.68](#s-2-68)) |
| `fauna.stocking@1` | pen | crowding ([§2.68](#s-2-68)) |
| `fauna.ration@1` | herd | expected feed, feed stock runway, feed conversion ([§2.71](#s-2-71)) |
| `flora.npk@1` | zone, day | elemental N/P/K balance, leaching and shortfall ([§2.77](#s-2-77)) |
| `harvest.trip@1` | truck load | expected vs weighbridge weight gap ([§2.75](#s-2-75)) |
| `harvest.block@1` | zone | uncollected and overloaded bunches ([§2.75](#s-2-75)) |

**API routes.** Read from the controllers; `…` stands for `/api/v1/farms/{farmId}`. All need sign-in except the two device ingest routes. The saved OpenAPI file ([§2.70](#s-2-70)) lists 181 operations and is behind this list.

- **GisController** (47): `GET …/gis/summary`, `GET …/gis/hierarchy`, `POST …/gis/hierarchy`, `GET …/gis/assets`, `POST …/gis/assets`, `GET …/gis/features`, `GET …/gis/features/{subjectType}/{subjectId}/history`, `POST …/gis/features/{subjectType}/{subjectId}/versions`, `POST …/gis/zones/{zoneId}/sync-area`, `GET …/gis/layers`, `POST …/gis/layers`, `GET …/gis/tiles/{layerCode}/{z}/{x}/{y}.mvt`, `POST …/gis/measure`, `GET …/gis/search`, `GET …/gis/imports`, `POST …/gis/imports`, `POST …/gis/imports/{importId}/commit`, `POST …/gis/imports/{importId}/revert`, `GET …/gis/export`, `GET …/gis/water-sources`, `POST …/gis/water-sources`, `GET …/gis/hydraulics/network`, `POST …/gis/hydraulics/nodes`, `POST …/gis/hydraulics/edges`, `GET …/gis/hydraulics/trace/{nodeId}`, `GET …/gis/flora-water-balance`, `GET …/gis/terrain/datasets`, `POST …/gis/terrain/datasets`, `POST …/gis/terrain/datasets/upload`, `GET …/gis/terrain/runs`, `POST …/gis/terrain/runs`, `POST …/gis/terrain/runs/{runId}/retry`, `GET …/gis/terrain/zones`, `GET …/gis/terrain/zones/{zoneId}/history`, `GET …/gis/satellite/observations`, `POST …/gis/satellite/observations`, `POST …/gis/satellite/observations/upload`, `GET …/gis/satellite/runs`, `POST …/gis/satellite/runs`, `POST …/gis/satellite/runs/{runId}/retry`, `GET …/gis/satellite/indices`, `GET …/gis/satellite/compare`, `GET …/gis/satellite/zones/{zoneId}/history`, `GET …/gis/digital-twin/state`, `GET …/gis/digital-twin/timeline`, `GET …/gis/digital-twin/compare`, `GET …/gis/digital-twin/benchmark`
- **ApiController** (31): `GET /api/v1/me/bootstrap`, `GET /api/v1/farms`, `GET …/zones`, `GET …/zones/{zoneId}/snapshots`, `GET …/zones/{zoneId}/readings/{date}`, `GET …/irrigation-plans`, `GET …/irrigation-events`, `GET …/snapshots/{id}`, `GET …/calculations/runs/{runId}`, `GET …/alerts`, `GET …/alerts/{id}/transitions`, `POST …/readings`, `POST …/irrigation-events`, `POST …/irrigation-plans`, `POST …/irrigation-plans/{planId}/approve`, `POST …/irrigation-plans/{planId}/cancel`, `POST …/storage-baselines`, `POST …/runs`, `POST …/alerts/{id}/acknowledge`, `POST …/alerts/{id}/resolve`, `POST …/zone-attributes`, `GET …/zones/{zoneId}/attributes`, `POST …/irrigation-line-attributes`, `GET …/irrigation-lines/{lineId}/attributes`, `POST …/soil-tests`, `GET …/zones/{zoneId}/soil-tests`, `GET …/power-supplies`, `POST …/power-supplies`, `POST …/power-supplies/{supplyId}/limits`, `POST …/power-supplies/{supplyId}/loads`, `POST …/location`
- **CoreOpsController** (20): `POST …/crop-observations`, `POST …/harvest-reports`, `POST …/zones/{zoneId}/treatments`, `GET …/zones/{zoneId}/treatments`, `GET …/crop-observations`, `GET …/harvest-reports`, `GET …/crop-stage-timeline`, `PUT …/crop-stage-durations`, `GET …/irrigation-lines`, `GET …/pens`, `POST …/pens`, `PATCH …/pens/{penId}`, `GET …/pens/analytics`, `GET …/animal-groups`, `POST …/animal-groups`, `GET …/animal-groups/{id}/events`, `GET …/animal-groups/{id}/quarantine`, `POST …/animal-groups/{id}/events`, `POST …/animal-groups/{id}/quarantine`, `POST …/animal-groups/{id}/quarantine/release`
- **LivestockController** (20): `POST …/livestock/animals`, `GET …/livestock/animals`, `GET …/livestock/blocks`, `POST …/livestock/head-events`, `POST …/livestock/movements`, `POST …/livestock/matings`, `GET …/livestock/matings`, `POST …/livestock/births`, `POST …/livestock/weighings`, `POST …/livestock/rations`, `GET …/livestock/groups/{groupId}/ration`, `POST …/livestock/feedings`, `GET …/livestock/groups/{groupId}/performance`, `POST …/livestock/grazing`, `POST …/livestock/grazing/{id}/exit`, `GET …/livestock/grazing`, `POST …/livestock/qurban/plans`, `GET …/livestock/qurban/plans`, `POST …/livestock/qurban/reservations`, `POST …/livestock/qurban/reservations/{id}/cancel`
- **VaccinationController** (9): `POST …/livestock/vaccinations`, `GET …/livestock/vaccinations`, `GET …/livestock/vaccinations/unnamed`, `POST …/livestock/vaccinations/unnamed/{eventId}`, `POST …/livestock/vaccinations/{id}/void`, `POST …/livestock/vaccinations/postpone`, `GET …/livestock/vaccinations/due`, `GET …/livestock/vaccine-schedules`, `POST …/livestock/vaccine-schedules`
- **InventoryController** (17): `POST …/inventory/warehouses`, `GET …/inventory/warehouses`, `POST …/inventory/bins`, `GET …/inventory/bins`, `POST …/inventory/items`, `GET …/inventory/items`, `POST …/inventory/receipts`, `POST …/inventory/issues`, `POST …/inventory/transfers`, `POST …/inventory/adjustments`, `POST …/inventory/reservations`, `POST …/inventory/reservations/{id}/release`, `GET …/inventory/reservations`, `GET …/inventory/stock`, `GET …/inventory/movements`, `GET …/inventory/bin-stock`, `GET …/inventory/items/{itemId}/lots`
- **FieldOpsController** (14): `GET …/work-orders`, `POST …/work-orders`, `POST …/work-orders/{id}/begin`, `POST …/work-orders/{id}/cancel`, `POST …/work-orders/{id}/complete`, `POST …/work-orders/{id}/checklist/{itemId}`, `GET …/report-templates`, `POST …/report-templates`, `GET …/field-reports`, `POST …/field-reports`, `POST …/attachments/init`, `PUT …/attachments/{id}/chunks`, `POST …/attachments/{id}/complete`, `GET …/attachments/{id}/content`
- **FertilizerController** (14): `POST …/fertilizer/batches`, `GET …/fertilizer/batches`, `GET …/fertilizer/batches/{id}`, `POST …/fertilizer/batches/{id}/qa-logs`, `POST …/fertilizer/batches/{id}/disposition`, `POST …/fertilizer/internal-transfers`, `GET …/fertilizer/nutrient-credits`, `POST …/fertilizer/skus`, `POST …/fertilizer/packing-runs`, `POST …/fertilizer/reservations`, `POST …/fertilizer/reservations/{id}/release`, `POST …/fertilizer/reservations/{id}/dispatch`, `GET …/fertilizer/dispatches`, `GET …/fertilizer/commercial/availability`
- **PlaceController** (7): `GET …/tanks`, `POST …/tanks`, `PATCH …/tanks/{id}`, `GET …/cold-rooms`, `POST …/cold-rooms`, `PATCH …/cold-rooms/{id}`, `GET …/pumps`
- **EquipmentController** (6): `GET …/equipment`, `POST …/equipment`, `POST …/equipment/{id}/retire`, `POST …/equipment/{id}/service-interval`, `GET …/equipment/{id}/logs`, `POST …/equipment/{id}/logs`
- **FireController** (8): `GET …/fire/summary`, `GET …/fire/settings`, `PUT …/fire/settings`, `GET …/fire/patrols`, `GET …/fire/patrols/{id}`, `POST …/fire/patrols`, `POST …/fire/patrols/{id}/stops`, `POST …/fire/patrols/{id}/finish`
- **NotificationController** (4, under `/api/v1/me`, no farm): `PUT /push-token`, `DELETE /push-token`, `GET /notification-prefs`, `PUT /notification-prefs`
- **DeviceController** (6): `GET …/devices`, `GET …/devices/health`, `POST …/devices`, `POST …/devices/{id}/rotate-key`, `POST …/devices/{id}/attachments`, `POST …/devices/{id}/retire`
- **PalmHarvestController** (5): `GET …/palm-harvest/blocks`, `POST …/palm-harvest/blocks/{blockId}/profile`, `GET …/palm-harvest/entries`, `POST …/palm-harvest/entries`, `GET …/palm-harvest/summary`
- **HarvestController** (11): `GET/POST …/mills`, `GET/POST …/bunch-weights`, `GET/POST …/truck-loads`, `POST …/mill-tickets`, `GET/PUT …/harvest-settings`, `GET …/harvest-reconciliation`, `GET …/truck-loads/{rootId}/history`
- **DeliveryController** (2): `GET …/fruit-deliveries`, `POST …/ticket-prices`
- **IngestController** (2): `POST /`, `POST /`
- **PositionController** (2): `GET …/positions`, `GET …/positions/{deviceId}/track`
- **SensorController** (2): `GET …/sensors`, `GET …/sensors/{targetType}/{targetId}/history`
- **WeatherController** (2): `GET …/weather/forecast`, `POST …/weather/sync`
- **MemberController** (1): `GET …/members`

**Tables: 127**, by the migration that creates them:

| Migration | Tables |
|---|---|
| `001_v1_schema.sql` | `organizations`, `organization_memberships`, `farms`, `farm_memberships`, `blocks`, `crop_profiles`, `crop_profile_versions`, `soil_profiles`, `soil_profile_versions`, `species_profiles`, `species_profile_versions`, `calc_config_versions`, `zones`, `pumps`, `manifolds`, `irrigation_lines`, `pump_manifold_links`, `manifold_line_links`, `zone_irrigation_lines`, `batches`, `field_readings`, `storage_baselines`, `irrigation_plans`, `irrigation_events`, `calculation_runs`, `run_input_refs`, `water_balance_snapshots`, `anomaly_alerts`, `alert_transitions` |
| `002_calc_platform.sql` | `calculation_results`, `zone_attribute_versions`, `product_profiles`, `product_profile_versions`, `calc_jobs` |
| `003_iot.sql` | `device_types`, `device_type_versions`, `devices`, `device_attachments`, `telemetry_readings`, `telemetry_features`, `aggregation_state`, `aggregation_requests` |
| `004_gis_foundation.sql` | `spatial_hierarchy_nodes`, `spatial_assets`, `spatial_imports`, `spatial_feature_versions`, `spatial_layers` |
| `006_gis_hydraulics.sql` | `water_sources`, `hydraulic_nodes`, `hydraulic_edges` |
| `007_gis_terrain.sql` | `terrain_datasets`, `spatial_processing_runs`, `zone_terrain_stats` |
| `008_gis_satellite.sql` | `satellite_observations`, `vegetation_index_results` |
| `009_h1_foundation_hooks.sql` | `growing_medium_profiles`, `growing_medium_profile_versions`, `org_module_configs`, `uom_definitions`, `trace_lots`, `trace_lot_edges`, `internal_transfers`, `domain_events_outbox`, `api_idempotency_keys` |
| `010_field_operations.sql` | `work_orders`, `work_order_checklist_items`, `field_report_templates`, `field_reports`, `attachments` |
| `011_fertilizer_dual_track.sql` | `fertilizer_batches`, `fertilizer_bom_lines`, `fertilizer_qa_logs`, `fertilizer_lot_transitions`, `fertilizer_skus`, `fertilizer_packaging_boms`, `fertilizer_packing_runs`, `fertilizer_reservations`, `fertilizer_stock_movements`, `fertilizer_nutrient_credits` |
| `012_inventory_ledger.sql` | `inv_warehouses`, `inv_bins`, `inv_items`, `inv_lots`, `inv_ledger`, `inv_reservations` |
| `014_core_operations.sql` | `crop_observations`, `harvest_reports`, `livestock_pens`, `animal_groups`, `livestock_events`, `quarantine_holds` |
| `016_equipment_operations.sql` | `equipment`, `equipment_logs` |
| `017_livestock.sql` | `lvs_animals`, `lvs_ration_plans`, `lvs_matings`, `lvs_grazing` |
| `018_iot_devices.sql` | `tanks`, `cold_rooms` |
| `019_fertilizer_sale_dispatch.sql` | `fertilizer_dispatches` |
| `021_water_balance_v2.sql` | `irrigation_line_attribute_versions`, `crop_water_param_versions`, `soil_water_param_versions` |
| `022_flora_salinity.sql` | `soil_tests` |
| `024_hydraulics_capacity.sql` | `power_supplies`, `power_supply_versions`, `pump_power_versions` |
| `025_weather_bundle.sql` | `weather_forecasts`, `weather_sync_status` |
| `026_unify_ops.sql` | `user_profiles` |
| `028_phase3_bridge_infra.sql` | `domain_event_consumptions` |
| `029_compliance_locks.sql` | `crop_treatments`, `compliance_conflicts` |
| `030_iot_positions.sql` | `device_positions` |
| `034_fire_watch.sql` | `fire_rain_days`, `fire_hotspots`, `fire_sync_status`, `fire_patrols`, `fire_patrol_stops` |
| `049_fire_settings.sql` | `fire_settings` (one row per organization; no row = defaults) |
| `050_notifications.sql` | `push_tokens`, `notification_prefs`, `notification_deliveries` (fire messages per phone) |
| `051_fire_patrol_points.sql` | `fire_patrol_points`, plus `point_id` and `point_distance_m` on `fire_patrol_stops` |
| `052_fire_weather.sql` | `fire_weather_days` (daily Canadian FWI inputs, 6 codes, `chain_start`) |
| `035_qurban_planner.sql` | `lvs_qurban_plans`, `lvs_qurban_reservations` |
| `036_oil_palm_harvest.sql` | `palm_harvest_entries` |
| `037_web_menu_operations.sql` | `farm_crop_stage_durations` |
| `041_harvest_reconciliation.sql` | `mills`, `bunch_weights`, `harvest_settings`, `truck_loads`, `truck_load_lines`, `mill_tickets`, `harvest_write_offs` |
| `046_fruit_delivery.sql` | `mill_ticket_gradings`, `ticket_prices` |
| `039_vaccination.sql` | `lvs_vaccine_schedules`, `lvs_vaccinations`, `lvs_vaccination_animals`, `lvs_vaccine_postponements` |

`027`, `031`, `033` and `038` change existing tables only; `013` adds list indexes only.

</details>

<a id="s-2-10"></a>

#### ✅ 2.10 Testing, Demo Data and Local Tools

How the project is tested, the demo data and the throwaway local database.

<details>
<summary>Technical detail</summary>

*First recorded as: Testing, Dev Seeds & Local Tooling*

- **Backend Tests (`backend/src/test/java/`):**
  - Pure unit/contract tests: `WaterBalanceGoldenTest` (GT-01..06 + incomplete), `TraceV2Test`, `ContractTest` (Java↔TS DTO & SQL alignment), `FarmAccessGuardTest`, `SecurityConfigTest`, `ApplicationConfigTest`, `DeviceKeysTest`, `FeatureMathTest`, `IngestBodyLimitFilterTest`, `IngestUnitNormalizationTest`, `CascadePlannerTest`, `ModuleRegistryTest`, `DigitalTwinBenchmarkTest`, `CsvReplayTest`, `HttpIngestSinkTest`, `SimulationTest`, `SimulatorMainTest`.
  - Fast run without the slow simulator end-to-end test: `mvn test -DexcludedGroups=e2e` (`SimulatorE2ETest` is tagged `e2e`).
  - DB-backed integration tests (using `BUMI_IT_DB_URL` / `_USER` / `_PASSWORD`, `BUMI_IT_SEEDED=1`): `ApiFlowTest`, `MapperSmokeTest`, `SeedSmokeTest`, `CalcPlatformSchemaTest`, `ConfigResolverTest`, `JobQueueTest`, `CascadeServiceTest`, `TriggersTest`, `IotSchemaTest`, `DeviceApiTest`, `IngestTest`, `AggregationTest`, `SimulatorE2ETest`.
- **Frontend Tests (`frontend/src/components/`):** `ActionQueue.test.ts`, `TraceViewer.test.tsx`, `DevicesPanel.test.tsx`, `map/DigitalTwinBenchmark.test.tsx` (Vitest) + `tsc -b && vite build`.
- **Dev Seeds & Scripts:**
  - `supabase/seed/001_v1_dev_seed.sql`: repeatable org, 2 farms (`ALPHA`, `BRAVO`), 4 dev users (`owner@bumi.test`, `manager@bumi.test`, `supervisor@bumi.test`, `operator@bumi.test`, password `bumi-dev-123`; supervisor/operator restricted to `ALPHA`), blocks, zones, shared N:M irrigation topology, batches, baselines, readings, plans, events.
  - `supabase/seed/002_iot_dev_seed.sql`: 3 simulated devices on Farm `ALPHA` (`SIM-WS-01`, `SIM-SP-CORN-01`, `SIM-FM-LA-01`) with public dev keys attached from `2026-03-01 00:00+07`.
  - `DevSeedRunner.java`: optional `--spring.profiles.active=dev-seed` runner to compute seeded days.
  - `scripts/scratch-db.sh` & `scripts/scratch-db.env`: clean Docker Postgres 16 container `bumi-pg` on port `55432`, creates minimal `auth` schema, applies all migrations and seeds in order.

</details>

---

<a id="s-3"></a>

<a id="s-2-98"></a>

#### 🧪 2.98 Aquaculture, Phases 1–3: Foundation, Profile Limits, Water Alerts and Feed from Stock

Records and advice for fish, shrimp, lobster, shellfish and seaweed. It is kept apart from livestock. **No pump, aerator, feeder or other equipment is controlled.** In `main`, migration `071`. Not tried in a browser.

**Who can use it.** Three things must all be true: the organization has the module `aquaculture` on (off by default), the member's farm scope includes `aquaculture` or `all`, and the role is high enough. An organization owner switches the module with `PUT /api/v1/organizations/{organizationId}/modules/{moduleKey}`, body `{"enabled": true}`. The owner-only Modules page has the switch ([§2.102](#s-2-102)). The web menu appears only when the module is on.

**Commodities.** Nine global starter profiles: `CATFISH`, `BANDENG`, `KERAPU`, `KAKAP`, `VANNAMEI`, `LOBSTER`, `GREEN_MUSSEL`, `COTTONII`, `GRACILARIA`. An organization can have its own profiles. Every water limit and density limit is empty until an expert confirms it. Bivalves and seaweed are never fed; the database enforces this. Profile versions are added on the Profiles tab and through the versions API (Task 1 below).

**Water units.** Earthen pond, biofloc tank, RAS tank, marine cage, raft rack or longline plot, with fresh, brackish or marine water. Volume, area, depth and line length are optional.

**Cohorts.** A batch stocked into one unit.
- Monoculture uses the slot `default`. Polyculture cohorts share a unit under different slot names.
- Two live cohorts cannot hold the same slot in the same period, and monoculture never shares a unit with polyculture.
- The end day is free for the next cohort.
- A live cohort that has passed its planned end date still blocks new cohorts until it is closed.
- States: planned → active or cancelled; active → quarantined, harvested or cancelled; quarantined → active or cancelled. A `stocking` event activates a planned cohort.
- A stocking density over the profile limit shows a warning and never blocks. With no limit, size or stocked figure it shows nothing. It is worked out per cohort, not summed over a shared unit.

**Water quality.** Temperature, dissolved oxygen, pH, salinity and ammonia, per unit. An unmeasured value stays empty, never zero. A reading with no values at all is marked `missing`. Sending the same unit and time again makes a new revision; the old one is kept.

**Events.** Stocking, sampling, mortality, feeding, treatment, partial harvest, full harvest and seaweed drying yield.
- Nothing is edited or deleted. A mistake is fixed by a new event that points to the old one, once, with the same type.
- `full_harvest` closes the cohort (`harvested`, end date = harvest day). Correcting that event does not reopen it.
- A harvested cohort accepts only drying yield and corrections.
- A treatment needs withdrawal days and a note. From the treatment day until that day plus the withdrawal days, harvest is refused, both by event and by status change. A quarantined cohort cannot be harvested.
- Water readings and events need an `Idempotency-Key`; a repeat with the same key returns the first answer.

**Web.** Menu **Aquaculture** with three tabs: units and cohorts; water quality; feeding, sampling and harvest. English and Indonesian. The old `fish` choice was removed from the herd form.

**Left out on purpose.** No calculation engine or sensor hook. No harvest grading screen (Phase 3 task 5, not built). Phone screens and feed from stock are built in Tasks 3 and 4 below.

**Task 1 — Profile limits and module switch (`076_aqua_profile_changes.sql`).**
- **Schema (`076_aqua_profile_changes.sql`):** append-only table `aqua_cohort_profile_changes` (`id`, `farm_id`, `cohort_id` composite FK to `aqua_cohorts`, `from_version_id`, `to_version_id`, non-blank `reason`, `changed_by`, `created_at`, `forbid_mutation()` trigger, read-only RLS with `aquaculture` scope).
- **Backend (`AquaProfileService.java`):** `profiles(farmId)` moved out of `AquacultureService`. Added:
  - `GET /api/v1/farms/{farmId}/aquaculture/aqua-profiles/{profileId}/versions` (field operator) — lists versions visible to the organization, newest first.
  - `POST /api/v1/farms/{farmId}/aquaculture/aqua-profiles/{profileId}/copy` (farm owner) — copies a global starter profile into an organization-owned profile with version 1; second copy returns 409; other organization's profile returns 403.
  - `POST /api/v1/farms/{farmId}/aquaculture/aqua-profiles/{profileId}/versions` (farm owner) — appends an immutable version to an organization-owned profile (global profiles refused with 403; `min > max` refused with 400; empty limits stay `NULL`). Running cohorts remain pinned to their existing version.
  - `PATCH /api/v1/farms/{farmId}/aquaculture/cohorts/{cohortId}/profile-version` (supervisor) — moves a `planned`, `active`, or `quarantined` cohort to another visible version in the same `commodity_group`, inserts an audit row in `aqua_cohort_profile_changes`, and returns updated density status.
- **DTO:** `AquaCohortDto` (and TS `AquaCohort`) now includes `profileVersionId` and `profileVersionNo`.
- **Module switch:** reused the existing owner-only `ModulesPanel.tsx` and `GET/PUT /api/v1/organizations/{orgId}/modules` added in `c029830` (no duplicate screen created).
- **Web UI (`ProfileLimits.tsx`, `AquaculturePanel.tsx`):** added **Profiles** tab for copying global starter profiles and adding versioned limits (blank fields serialized as `null`, never `0`). Cohorts table shows `v{profileVersionNo}` and a supervisor **Move version** action with required reason. EN/ID strings added with full key parity.
- **Owner-confirmed references:** water-quality and stocking limits will come from Indonesian SNI / KKP guidelines (reviewed by aquaculture lead); feeding/growth tables for Task 8 remain blocked until signed-off feed supplier technical manuals are provided. Initial Phase 2 testing targets `CATFISH`.

**Task 2 — Water-limit alerts (no new migration).**
- **Backend (`WaterLimitAlerts.java`):** farm-level `WARNING` alert (`AQUA_WATER_LIMIT`, dedup key `{farmId}:AQUA_WATER_LIMIT:{waterUnitId}:{metric}`) checked in the same transaction as `AquacultureService.addReading`, `changeStatus`, `record` (on `stocking` activation and `full_harvest` close), and `AquaProfileService.moveCohort`.
  - Metrics checked: `temp_c`, `do_mg_l`, `ph`, `salinity_psu`, `nh3_mg_l`. Details include `waterUnitId`, `unitCode`, `metric`, `value`, `min`, `max`, `readingAt`, and `cohortCodes`.
  - Band rule (polyculture A3): strictest band across all live cohorts (`active` or `quarantined`) in the unit — highest non-null minimum and lowest non-null maximum. Unset limits are ignored; values equal to a limit are valid.
  - Reading rule: evaluates only the newest current non-simulated reading within the last 24 hours that **has** that metric. Older late-synced bad readings do not raise alerts. Missing metrics (or no fresh reading) keep any open alert open rather than falsely resolving it.
  - Resolution: closes via `AlertPlanApplier` + `AlertLifecycle.plan` when the judged value returns inside the band or no live cohort remains in the unit.
- **Web & mobile:** `AquaculturePanel.tsx` highlights out-of-band non-simulated water-quality cells with `Low`/`High` (`Rendah`/`Tinggi`) text badges as well as color (`strictestWaterBand`, `waterValueStatus`). Added `alertMsg.AQUA_WATER_LIMIT` to web `en.ts`/`id.ts` and `alertMsgAquaWaterLimit` to mobile `app_en.arb`/`app_id.arb`.

**Task 3 — Phone screens (no new SQLite table, no new migration).**
- **Models & pure rules (`mobile/lib/features/aquaculture/aqua_models.dart`):** `WaterUnit`, `AquaCohort`, `canShowAquacultureMenu` (module `aquaculture` enabled AND scope `aquaculture` or `all`), `eventTypesForCohort` (`feeding` hidden when `usesFeed == false`; `drying_yield` only for `macroalgae`), `isEventTypeDisabled` (harvest disabled while `withdrawalActive`), `shouldHoldAquaEventOnRefusal` (`treatment`, `mortality`, `cutting_harvest`, `full_harvest`), `buildWaterReadingBody` (empty `TriStateReadingValue` omitted; typed `0` sent as `0`), and `buildCohortEventBody`.
- **Forms & screen (`aqua_forms.dart`, `aqua_screen.dart`):** 3 tabs (`Water`, `Events`, `Held`). Water form uses five `TriStateNumberField`s and asks "Nothing measured?" before saving when all are blank. Event form shows the withdrawal end date and disables harvest during active withdrawal. Held tab lists refused (`syncStatus == 'conflict'`) `aqua_reading`/`aqua_event` records. Creating units and cohorts stays on the web.
- **Offline sync & launcher:** `api_client.dart` adds `waterUnits`/`aquaCohorts`. `field_work_controller.dart` caches them in existing `cached_docs` (`water_unit`, `aqua_cohort`), exposes them on `FieldWorkState`, and queues `aqua_reading` (group = unit id) and `aqua_event` (group = cohort id) with `holdOnRefusal`. Launcher shows **Aquaculture** (`/aquaculture` in `app.dart`) only when enabled and scoped. Full EN/ID ARB key parity regenerated with `flutter gen-l10n`.

**Task 4 — Feed from stock (`077_aqua_feeding_stock.sql`).**
- **Schema (`077_aqua_feeding_stock.sql`):** widens `ck_inv_ledger_reference_type` to include `'aqua_cohort'` (leaving `inv_reservations` unchanged); creates append-only `aqua_feeding_stock_entries` (`forbid_mutation()`, `status` in `posted | short | unlinked | inventory_off | settled`, `settle_mode` in `draw | link_existing | no_stock`, `held_stock_present`, `no_stock` requires non-blank `reason`) and `aqua_feeding_ledger_links` (unique `inv_ledger_id`, `forbid_mutation()`); adds `current_aqua_feeding_stock` (`security_invoker = true`) view with read-only RLS (`field_operator`).
- **Backend (`AquaFeedingService.java`, `InventoryService.java`, `AquacultureService.java`, `AquacultureController.java`):** generalizes `InventoryService.issueAvailable` to accept `(referenceType, referenceId)` with `"aqua_cohort"` registered in `CONSUMERS` (`FeedingService` passes `"herd"`). `CohortEventRequest` gains optional `itemId` (allowed only on `feeding`, must be category `feed` with unit `kg`). Short stock saves the feeding with status `short` and never refuses it; held lots are never drawn. Corrections (`correctsEventId != null`) draw or return nothing automatically and are saved as `unlinked` with the ancestor event's stock lines surfaced in `priorLedgerLines` (Review Focus #4). Supervisor endpoints: `GET /api/v1/farms/{farmId}/aquaculture/feedings/unsettled` and `POST /api/v1/farms/{farmId}/aquaculture/feedings/{eventId}/settle` (`draw | link_existing | no_stock`, `Idempotency-Key`); `link_existing` on a correction accepts ledger lines already linked to the superseded ancestor without duplicating the unique `aqua_feeding_ledger_links` row. Feedings recorded before `077` have no stock entry and display as `Not checked`.
- **Web & mobile:** `AquaculturePanel.tsx` adds a `feed` (`kg`) item selector with *"Not in the list (leave unlinked)"*, stock status badges on feeding rows, and `AquaUnsettledFeedings.tsx` (supervisor-only settle controls with `priorLedgerLines` for corrections). Mobile `aqua_forms.dart` / `aqua_models.dart` reuse cached `fieldWorkProvider.feedItems` filtered to `kg` and send `itemId` only when selected on a `feeding`.
- **Contract & OpenAPI:** `CohortEvent`, `AquaLedgerLine`, `AquaUnsettledFeeding`, `AquaUnsettledFeedingsResponse`, and `AquaSettleResult` registered in `ContractTest.java`; `docs/api/openapi.json` regenerated with `BUMI_WRITE_API_DOCS=1`.

**Task 5 — Harvest lots and size grades (`078_aqua_harvest_lots.sql`).**
- **Schema (`078_aqua_harvest_lots.sql`):** widens `trace_lots_lot_kind_check` to include `'aquaculture_output'` (preserving all existing values); creates append-only `aqua_harvest_grades` (`id`, `farm_id`, `event_id` FK to `aqua_cohort_events`, `size_class` 1–40 chars, `weight_kg > 0`, optional `count_qty > 0`, unique `(event_id, size_class)`, `forbid_mutation()`, read-only RLS with `aquaculture` scope).
- **Lot integration (`ProductionLotService.java`, `LotController.java`):** adds `ORIGIN_AQUACULTURE = "aquaculture_output"`, `onAquacultureOutput(...)` (code prefix `AQU`, product = profile code; count-only harvests keep `weight_kg = NULL`, `uom_code = 'head'`; links `origin_lot_id` with `harvest_origin` edge; corrections void old lot and add `correction` edge, refusing with 409 `LOT_IN_USE` when already used in `trace_lot_edges`, `internal_transfers`, `fertilizer_bom_lines`, `com_lot_dispatches`, or `pp_processing_inputs`), and `quarantineLotsForRetroactiveAquaTreatment(...)` (`status = 'quarantined'`, `quarantine_reason = 'RETRO_WITHDRAWAL_HOLD'` for active harvest lots inside `[treatedDay, treatedDay + withdrawalDays)`). `LotController` enforces `aquaculture` (or `post_production`/`commerce`/`all`) scope on `list`, `detail`, and `release` of `aquaculture_output` lots (an operator with only `livestock` scope receives 403).
- **Events & validation (`AquacultureService.java`, `AquacultureDtos.java`):** `CohortEventRequest` accepts optional `grades` (`HarvestGrade`); `CohortEventDto` returns `lotId`, `lotCode`, `lotStatus`, and `grades`. Grades are allowed only on `cutting_harvest` / `full_harvest`, require a harvest weight, forbid duplicate `sizeClass`, and must not exceed `weightKg` (remainder shown as ungraded). `drying_yield` makes no lot. Old harvests get no lot in bulk.
- **Web UI (`AquaculturePanel.tsx`, `LotsPanel.tsx`, EN/ID):** adds harvest size-grade input rows, shows `lotCode` / `lotStatus` / grade breakdown + ungraded remainder in the events table, and adds `aquaculture_output` to the lot kind filter and labels.

**Task 6 — Feed conversion and cohort cost (no new migration).**
- **Performance API (`CohortPerformanceService.java`, `GET /api/v1/farms/{farmId}/aquaculture/cohorts/{cohortId}/performance`):** accessible to `FIELD_OPERATOR` with zero money fields. All queries exclude superseded events (`corrects_event_id`). Stocked figures come from `stocking` events when present, otherwise from `aqua_cohorts` initial values (never both). `aliveCount = max(0, stocked - dead - harvested)`; any death or harvest missing `count_qty` sets `aliveCount = null` with `count_incomplete`. Harvested cohorts have `standingKg = 0`; growing cohorts use the newest non-superseded sample, marking `old_sample` (while still computing `standingKg`) when older than 14 days (**Review Focus #5**). Follows A6: `fcr = feedKg / (harvestedKg + standingKg - stockedKg)`, returning `null` with explicit `missing` reasons (`no_stocked_weight`, `no_harvest_weight`, `no_sample`, `count_incomplete`, `no_gain`) whenever incomplete or non-positive. Corrected feedings count once (**Review Focus #4**). Non-fed cohorts (`uses_feed = false`) return `feedKg = null`, `fcr = null`, and empty `missing`.
- **Finance integration (`FinanceService.java`, `FinanceDtos.java`):** adds `aquaCohorts` (`unitType = "aqua_cohort"`) to `FinanceMarginSummaryDto`, summing direct `inv_ledger` issues with `reference_type = 'aqua_cohort'` (finance roles only). Unsettled feedings (`short`, `unlinked`, `inventory_off`) add `unsettled_feedings`; each cohort carries `overhead_not_allocated` since farm overhead is not spread over aquaculture cohorts in this task.
- **Web UI (`CohortPerformance.tsx`, `AquaculturePanel.tsx`, EN/ID):** renders survival, standing weight with `sampledOn` + `Old sample` warning badge, FCR vs target (hidden for `usesFeed = false`), and plain-language EN/ID labels for every missing reason. Registered `CohortPerformance` in `ContractTest.java`.

**Task 7 — Water probes (`079_water_probes.sql`).**
- **Schema (`079_water_probes.sql`):** widens `device_attachments_target_type_check` to include `'water_unit'` (preserving all existing values); seeds `WATER_QUALITY` **v2** (v1 already exists for irrigation/hydroponics with `water_ph`/`water_ec_ds_m`/`water_temp_c`) with channels `temp_c` (−5 to 60), `do_mg_l` (0 to 50), `ph` (0 to 14), `salinity_psu` (0 to 100), and `battery_v` (no NH3 channel — stays manual/lab), `sample_interval_s = 900`, `stale_after_min = 60`; makes `water_quality_readings.recorded_by` nullable with CHECK constraint `ck_wqr_recorded_by` (`recorded_by is not null or source = 'iot_sensor'`).
- **Backend (`ProbeReadings.java`, `AggregationService.java`, `DeviceService.java`, `DeviceController.java`, `IotDtos.java`):** `ProbeReadings.fromHour(...)` converts completed hourly `telemetry_features` means into one `water_quality_readings` row (`source = 'iot_sensor'`, `recorded_by = null`, `nh3_mg_l = null`), creates a new revision only on changed values, never overwrites manual/lab/imported/simulated readings at the same timestamp, skips empty hours, and triggers `WaterLimitAlerts.check`. `AggregationService` invokes `fromHour` after hourly aggregation for `water_unit`. `DeviceController.attach` enforces both `sensors` and `aquaculture` (role + scope + module enabled) for `water_unit` attachments.
- **Web UI (`WaterUnitChart.tsx`, `AquaculturePanel.tsx`, `DeviceAdmin.tsx`, `deviceAdmin.ts`, EN/ID):** per-metric SVG trend charts (`tempC`, `doMgL`, `ph`, `salinityPsu`, `nh3MgL`) using `theme/colors.ts` tokens (`ui.okSoft`, `ui.water`) with the strictest live-cohort band shaded and null readings left as visible gaps (never bridged or coerced to 0). Adds `water_unit` to the device attachment target selector.

**Task 8 — Biomass and feed advice (`080_aqua_growth.sql`, `aqua.growth@1`).**
- **Schema (`080_aqua_growth.sql`):** widens `calculation_runs_subject_type_check`, `ck_results_subject_type`, and `ck_calc_jobs_subject_type` to include `'aqua_cohort'` (preserving all existing values from `041_harvest_reconciliation.sql`). Seeds placeholder `calc_config_versions` row (`notes = 'PLACEHOLDER pending aquaculture technician review'`) with weight-band feeding (% BW/day) and daily growth (%/day) rates for `CATFISH`, `BANDENG`, and `VANNAMEI` (`KERAPU`, `KAKAP`, and `LOBSTER` deliberately absent to exercise `no_config`).
- **Engine & service (`AquaGrowthModule.java`, `AquaGrowthService.java`, `AquacultureController.java`):** extends `TelemetryModule` (Trace v2) and implements `ModuleRunner` via `ModuleRunRecorder` (same-day reruns automatically supersede old `calculation_results` rows). `GET /api/v1/farms/{farmId}/aquaculture/cohorts/{cohortId}/growth` grows weight from the newest non-superseded sample for at most 30 days (`>30` → `no_recent_sample` with null numbers), withholds `feedAdviceKg` when the newest non-simulated DO or temperature reading within 24h is outside the cohort's band (`check_water_first`), excludes held lots from `feedStockDays` (null when inventory is off), skips `uses_feed = false` cohorts, and never enters Task 6 FCR.
- **Web & mobile:** surfaces the estimate, sample date, placeholder badge/notice, and plain-language EN/ID reasons on `CohortPerformance.tsx` (hidden for `usesFeed = false`). Adds `AquaGrowth`, `api_client.aquaCohortGrowth`, and EN/ID ARB keys on mobile. Registered `AquaGrowth` in `ContractTest.java`.

**Still open.** Combined web and phone manual smoke test (see [§4.9](#s-4-9)).

**Checked (26 December 2026).** The 23 aquaculture tests passed; the web tests (62 files) and web build passed. The full server suite on clean `main` ran once before this work: 1,384 tests, 19 failed or errored. Seven `061`–`064` era test classes were then fixed (one real bug: replanting plans crashed when a nursery batch was linked) and passed on their own. The stale cleanup in `CompanyConcurrencyTest` was changed but not rerun. `JobQueueTest.worker_isIdempotentOnRetry` still fails, as it did on `main`. **The full suite has not run since this work, or since the merge into `main`** (stopped on request). Phone tests were not run.

<a id="s-2-99"></a>

#### 🧪 2.99 Movement Trips and Papers (Part B)

*`056_movement_trips.sql`, `backend/.../livestock/HerdLedger.java`, `backend/.../livestock/trip/`, `frontend/src/components/livestock/TripsPanel.tsx` (+ `TripEditor`, `TripPapers`, `TripView`, `TripLeave`, `TripArrival`, `TripPrint`), `mobile/lib/features/ops/{trips_screen,trip_detail_screen}.dart`. Design: [vaccination and movement](docs/superpowers/specs/2026-12-26-vaccination-and-movement-design.md), section 5. Builds on Vaccination Part A ([§2.72](#s-2-72)).*

- **Database (`056_movement_trips.sql`):**
  - `lvs_trips` (client UUID, `organization_id`, `farm_id`, unique `code` `T-<n>`, `purpose` in `sale|slaughter|own_farm|there_and_back`, `route` in `within_regency|between_regencies|between_provinces|between_islands`, `species`, `dest_farm_id` required iff `own_farm` and ≠ `farm_id`, destination text, vehicle/driver, `planned_on`, `note`, `status` in `draft|left|closed|cancelled`, `left_on`, `left_by`, `left_warnings jsonb`, `closed_on`, `closed_by`).
  - `lvs_trip_animals` (`open` partial unique index on `animal_id` so one animal cannot be on two open trips; `outcome` in `came_back|arrived|died|missing`, `outcome_reason`, `new_animal_id`).
  - `lvs_trip_heads` (untagged head counts per herd with `came_back`, `arrived`, `lost`, `lost_reason`; sum ≤ `heads`).
  - `lvs_trip_papers` (`type` in `vet_certificate|entry_letter|exit_letter|quarantine|health_letter|other`; `vet_certificate` requires `issued_on` and `valid_until` ≤ `issued_on + 30` days; `other` requires `name`).
  - `livestock_events.trip_id` FK with partial index.
  - `lvs_animals.previous_id` unique self-FK, `status` adds `'moved'`, unique `(farm_id, tag)` and `(organization_id, rfid)` replaced with active-only partial unique indexes so returning or arriving animals keep their tag history.
  - `lvs_animal_line(uuid)` recursive SQL function returning an animal and all earlier records across farms.
  - `attachments.subject_type` check extended to allow `trip_paper` while preserving `mill_ticket` from `041`. Max 5 photos per paper with row lock in `AttachmentService`.
  - Triggers: trips are never deleted, `closed`/`cancelled` trips are frozen, `left_on`/`left_by`/`left_warnings` are immutable once set, papers are immutable on update, and child rows can only be deleted while `status = 'draft'`.
  - RLS: `field_operator` select on `farm_id`; `lvs_trips`, `lvs_trip_animals`, `lvs_trip_heads` also readable by `dest_farm_id`.
- **Shared Ledger & Part A Link:**
  - `HerdLedger` extracted from `LivestockService` with `today`, `lockGroup`, `insertEvent(..., tripId, ...)`, `at`, `window`, `requireNotFuture`, `requireNotQuarantined`, `requireNoWithdrawal`, `requireFreeToLeave`, `isQuarantined`, `isUnderWithdrawal`, `requireNotAway`, `untaggedAway`, `untaggedAvailable`, `insertLinkedAnimal`.
  - `LivestockService.headEvent` checks `requireNotAway` for non-death events and `move` checks `requireNotAway` for the source herd.
  - `VaccinationService.liveShots(farmId)` merges prior-farm shots via `previous_id` in one extra recursive query (deduplicated by `shotId:rootId`), and adds `lastShots(Collection<UUID>)` for trips.
  - `HerdOnDay.requireAnimals` treats `transfer_out` with non-null `trip_id` as leaving the farm; plain `transfer_out` stays an internal herd move.
- **Sale Block:** `LivestockService.headEvent` rejects `sale` and `HerdEventService.record` rejects `output` with `product = 'live_animal'` (after the retry check) with `ConflictException`: `"Sales are recorded as a trip by a supervisor on the web. / Penjualan dicatat sebagai perjalanan oleh supervisor di web."`.
- **Paper Rules (`PaperRules`) & Checks (`TripChecks`):** Permentan 17/2023 (articles 4, 14, 27): `within_regency` (none; `health_letter` optional), `between_regencies` (`vet_certificate`, `entry_letter`), `between_provinces` (`vet_certificate`, `entry_letter`, `exit_letter`), `between_islands` (`vet_certificate`, `quarantine`). Blocks: `NO_ANIMALS`, `QUARANTINE`, `WITHDRAWAL` (skipped for `there_and_back`), `ANIMAL_GONE`, `ANIMAL_MOVED`, `NOT_ENOUGH_HEADS`, `AWAY`. Warnings: `PAPER_MISSING`, `PAPER_EXPIRED`, `CERTIFICATE_REUSED`, `SHOT_LATE`, `SHOT_UNKNOWN` (from `VaccinationService.due`).
- **Routes (`/api/v1/farms/{farmId}/livestock/trips`):** `GET /` (`?all=true`), `GET /destinations`, `GET /arriving`, `GET /{id}?on=date`, `POST /`, `PUT /{id}`, `POST /{id}/cancel`, `POST /{id}/papers`, `DELETE /{id}/papers/{paperId}`, `POST /{id}/leave`, `POST /{id}/close`, `POST /{id}/came-back`, `POST /{id}/arrive`. Read: `FIELD_OPERATOR`; write: `SUPERVISOR` with scope `livestock`; `leave`/`close`/`came-back`/`arrive` require `Idempotency-Key`. Lock order: trip row → herds in `TreeSet<UUID>` order → animals.
- **Web (`Trips` tab in `LivestockPanel`):** `TripsPanel` (arriving section on top when non-empty, list, open in place), `TripEditor` (client UUID retained on retry, destination farm picker for `own_farm`, route regulation source line), `TripPapers` (status badges, auto `+30d` on `vet_certificate`), `TripLeave` (re-checks on date change, disables on blocks, per-warning tick boxes, summary of heads recorded as sold/moved/away), `TripArrival` (receiving herd, per-animal outcome with `newTag`/reason, untagged head count + lost reason), `TripView` (checks, animals + `lastShots`, close/came-back/cancel), `TripPrint` (A4 Bahasa Indonesia default with independent English switch, always prints `"Bukan sertifikat resmi. Disiapkan oleh peternakan."`, missing facts print `"belum ada data"`, repeating `thead`). Print CSS uses `body.printing-trip` so labels and morning sheet print rules are untouched.
- **Phone (Flutter):** removed `live_animal` from `OpsAction.output` options (kept labels so old queued records remain readable/discardable); cached trips as `trip` docs in their own `try/catch` (older server won't break sync); added `TripsScreen` (`/trips`), `TripDetailScreen` (`/trips/:id`) with launcher tile; paper photos cached at `getDatabasesPath()/trip_photos/<attachmentId>` and wiped on `clearAll()`; new photos queued with `queuePhoto('trip_paper', paperId, path)` showing waiting state.
- **Fix (28 December 2026):** clearing the phone data now looks for `trip_photos` next to the open database, so it works with any database factory (tests `local_database_wipe_test.dart`). The "photo waiting" line on a trip uses the theme's warning colour. All 224 phone tests pass and the analyzer is clean.
- **Existing tests affected by sale block:** any test recording a direct `sale` or `live_animal` output without a trip (e.g. `LivestockApiTest`, `CoreOpsApiTest`, `ComplianceLocksTest`, `mobile/test/ops_test.dart`) needs updating or skipping to go through trips.
- **Limits:** app tracks and prints papers only — it never issues official certificates. Weights, matings, Qurban reservations, and trackers are not copied to linked animal rows on return/arrival.

<a id="s-2-101"></a>

#### 2.101 Web Menu Registry, Role/Scope/Module Gating & Aquaculture Missing-Limits Notice

*`frontend/src/lib/menuRegistry.ts`, `frontend/src/components/shell/AppShell.tsx`, `frontend/src/components/QuickSearch.tsx`, `frontend/src/App.tsx`, `frontend/src/components/AquaculturePanel.tsx`. Built in Wave 1 PR 1 (no SQL migration).*
- **Single Source of Truth (`menuRegistry.ts`):** All 31 web views are defined in one typed registry across 6 navigation groups (`today`, `land_water`, `crops`, `animals`, `work_stock`, `company`), with `minRole`, optional `scopes`, optional `modules`, and `singleFarm`.
- **Three Synchronized Surfaces:** `getVisibleMenuGroups` drives the collapsible sidebar in `AppShell`, `canAccessMenuItem` guards hash routes in `App.tsx` (preventing unauthorized panels from mounting or firing API calls), and `getVisibleMenuItems` drives `Ctrl/Cmd+K` Quick Search navigation hits. An optional `hiddenIds` hook can only exclude views, never grant access.
- **Zero-vs-Missing Integrity (`AquaculturePanel.tsx`):** `hasWaterQualityLimits` and `MissingLimitsNotice` display an explicit EN/ID advisory warning banner whenever an active cohort's profile has all water-quality limit bounds unset (`null`), plus a compact `No limits` badge on affected cohort rows.

<a id="s-2-102"></a>

#### 2.102 Organization Module Switches, Team Management & Reference Lists

*`083_team_memberships.sql`, `OrgModuleController`, `ModuleConfigService`, `OrgTeamController`, `OrgTeamService`, `FarmScope`, `ReferenceController`, `ReferenceService`, `EnumParityTest`, `ModulesPanel.tsx`, `TeamPanel.tsx`, `DeviceAdmin.tsx`. Built in Wave 1 PRs 2–4.*

- **Organization Module Switches (PR 2):** Adds `GET /api/v1/organizations/{organizationId}/modules` (org `manager+`) alongside owner-only `PUT /{moduleKey}` returning `OrgModuleConfigDto` (`moduleKey`, `enabled`, `defaultEnabled`, `updatedAt`, `updatedBy`). The owner-only **Modules** page refreshes `/api/v1/me/bootstrap` immediately after toggling so sidebar groups, route guards, and Quick Search update live. Switches `water_iot` and `health_biosecurity` carry honest informational badges noting they do not gate backend routes yet.
- **Team & Memberships (PR 3, `083_team_memberships.sql`):** Adds soft revocation (`revoked_at`, `revoked_by`) to `organization_memberships` and `farm_memberships`, adds lowercased-indexed `user_profiles.email`, updates all four `auth_*` RLS helpers (`auth_farm_role_rank`, `auth_has_farm_role`, `auth_has_org_role`, `auth_has_farm_scope`) to enforce `revoked_at IS NULL`, and adds DB-only `org_member_invites` (no Supabase Auth Admin API calls). Owner-only endpoints under `/api/v1/organizations/{organizationId}/team` support listing, adding existing users immediately, creating pending invites auto-claimed transactionally on `GET /api/v1/me/bootstrap`, revoking pending invites, updating org roles/deactivation (with `409 LAST_OWNER_REQUIRED` protection and cascade to farm memberships), and assigning farms with the 12 domain scopes.
- **Reference Lists & Enum Parity (PR 4):** Consolidates the 12 scope tokens into `FarmScope` enum and adds `GET /api/v1/farms/{farmId}/reference-lists` (`field_operator+`) serving sorted `uom_definitions`, `device_types` (including GPS trackers `ANIMAL_COLLAR` and `TRACTOR_TRACKER`), `stockCategories`, `roles`, and `scopes`. `DeviceAdmin` consumes the endpoint and adds EN/ID labels for both GPS tracker types. `EnumParityTest` statically verifies exact role and scope parity across SQL, Java, TypeScript, and Dart.

<a id="s-2-103"></a>

#### 2.103 Versioned Profile Traits, Calculation Settings & Org Profile Editor

*`084_profile_breeding_and_palm_traits.sql`, `085_calc_settings_and_org_defaults.sql`, `RuntimeCalcConfig`, `CalcConfigController`/`Service`, `OrgProfileController`/`Service`, `SettingsPanel.tsx`, `ProfilesPanel.tsx`. Built in Wave 2 PRs 5–7.*

- **Breeding & Oil-Palm Age Traits (PR 5, `084`):** Adds nullable `gestation_days` and `oestrous_cycle_days` to `species_profile_versions` and nullable `age_band_rules jsonb` to `crop_profile_versions`, appending new immutable global versions marked `PLACEHOLDER` without modifying existing rows. Removes dead `horse` and `rabbit` constants from `LivestockMath`. `LivestockService` resolves traits in order: dated `herd_profile_assignments`, latest global `species_profile_versions` (keeping explicit `NULL`), then fallback constants for unseeded species (`buffalo`, `sheep`, `pig`). `PlantationService` resolves `OIL_PALM` `age_band_rules` (org override, global, then default `3/7/18/24`).
- **Calculation Settings & Org Defaults (PR 6 & 6b, `085`):** Tightens `calc_config_versions` RLS (`cfg_read`) to block cross-org reads, seeds 7 global placeholder configs (`iot.sensor_limits`, `iot.paddock_alarm`, `forecast.risk`, `company.machine_risk`, `fire.dry_day`, `livestock.calendar`, `livestock.vaccine_drafts`), creates `org_settings` (`default_handoff_buyer_name`), removes the hardcoded `"PT Surya Boga Nusantara"` default from `PostProductionService` and `PostProductionPanel`, and rewires all 7 consumers via `RuntimeCalcConfig` with org-override precedence and safe fallbacks. The manager **Settings** page views active configs and appends new org versions without altering historical runs.
- **Company Profile Editor (PR 7):** Adds `/api/v1/organizations/{organizationId}/profiles/{domain}` (`crop | soil | species`) for listing global and org profiles, viewing immutable version history, cloning global profiles into org-owned `v1` (`409` on duplicate), and appending validated `version = max + 1` onto org-owned profiles (`403` on global/cross-org). **Profiles** UI provides Crops / Soils / Livestock species tabs and points aquatic profiles to Aquaculture → Profile Limits.

<a id="s-2-104"></a>

#### 2.104 Indonesian Tier 2 Seeds, Care Encyclopedia, Alert Playbooks & Shift Handover

*`086_indonesian_seeds_and_shift_handover.sql`, `ShiftHandoverController`/`Service`, `careEncyclopedia.ts`, `CareEncyclopediaPanel.tsx`, `alertPlaybooks.ts`, `AlertsPanel.tsx`, `ShiftHandoverPanel.tsx`, `mobile/lib/features/help/care_guide_{data,screen}.dart`. Built in Wave 2 PR 8 & PR 8b.*

- **Tier 2 Seeds & Shift Handovers (`086`):** Seeds 9 crops (`PADI`, `RUBBER`, `COCOA`, `COFFEE`, `COCONUT`, `CASSAVA`, `CHILI`, `SHALLOT`, `BANANA`), 5 soils (`peat`, `ultisol`, `latosol`, `andosol`, `alluvial`), 6 species (`BUFFALO`, `SHEEP`, `POULTRY_KAMPUNG`, `DUCK`, `QUAIL`, opt-in non-Halal `PIG`), 4 aqua profiles (`TILAPIA`, `GURAME`, `PATIN`, `CARP` with all water-quality limits kept `NULL`), and 5 local Indonesian trade UOMs (`kuintal`, `sak`, `karung`, `kg_ha`, `L_ha`). All new profile versions carry `PLACEHOLDER` notes; Luwak, Crocodile, and field Wheat are excluded. Adds append-only `shift_handovers` (`forbid_mutation()`, `SELECT` RLS for `field_operator+`, writes revoked from `authenticated`).
- **Shift Handover API & Today Card:** `GET`/`POST /api/v1/farms/{farmId}/shift-handovers` (`field_operator+`, `Idempotency-Key` supported) stores server-computed live counts (`openCriticalAlerts`, `unsettledFeedings`, `pendingIrrigationPlans`) in `snapshot_json` and renders on the **Today** dashboard.
- **Care Encyclopedia & Alert Playbooks (Web + Mobile):** Adds 20 bilingual (EN/ID) entries in `Field guide (#/help)` with domain filters, search, Halal exclusion note on `PIG`, and non-diagnostic disclaimer. Adds 6 bilingual 3–5 step response playbooks in `AlertsPanel` with `#/help` link and supervisor+ "Create work order from playbook" shortcut. Bundles an offline read-only `/care-guide` screen in the mobile app accessible from the Profile screen.

<a id="s-2-105"></a>

#### 🟡 2.105 Phone Safety: Own Records Only, Fresh Data & Release Signing

Work recorded on a phone is only ever sent by the person who recorded it, and signing out keeps it for them. The app syncs by itself, shows how old its data is, says what really went wrong, and can no longer be released signed with the debug key.

<details>
<summary>Technical detail</summary>

*Plan: `docs/superpowers/plans/2026-12-26-phone-safety.md`. Phone only, no server change and no database migration.*

- **Record owner (D1):** local database version 5 adds `user_id` to `sync_records` and `attachment_queue`. Rows from before the update belong to the person who signed in last. Reads, counts and uploads see the current person's rows only; other people's work is shown as a count on the profile page. A running sync is cut off at sign-out or change of person, and each sync client only sends with its own person's token. An open fire patrol is kept per person.
- **Sign-out:** "Sign out and keep" is the main choice; deleting unsent work is a second choice asked twice. Downloaded data is always cleared.
- **Daily reading (D4):** blank values are left out and a typed zero is sent. Because the server writes a new revision of the day, the phone reads the stored reading just before sending and fills the blanks from it.
- **Reports and photos (D7):** the report is queued before its photos.
- **Fresh data (M2, M3):** open alerts of every farm are replaced on each sync, without using the phone clock. Sync starts on return to the app, every 2 minutes while work waits and every 15 minutes otherwise. Each download is its own step: a refused one does not stop the others, and only a missing reply marks the phone offline. Home, alerts and map show "Data from {time}", in the warning colour after 24 hours.
- **Offline window (M4):** 72 hours from the last successful contact with the server (`--dart-define=OFFLINE_SHIFT_GRACE_HOURS`, 1 to 72).
- **Messages (M5, M6):** discarding a refused record or photo asks first; a failed alert action shows why; sign-in tells an unreachable server apart from a wrong password.
- **Release (M1):** the app is named "Bumi Agropastura". Release builds are signed from `android/key.properties` or `BUMI_KEYSTORE_*` variables and fail without them; a release build whose `API_BASE_URL` is not `https` shows a single explanation screen.
- **Not done:** no test on a real phone, and the owner still has to make the signing key. The stock usage resend (M8) is unchanged.
- **Verification (2026-12-28):** `flutter analyze` 0 issues; `flutter test` 239 passed, 0 failed. A release build without a key stops with the signing message. The project's Gradle 9.1.0 is below what Flutter 3.50 asks for, so Android builds need `--android-skip-build-dependency-validation` until Gradle is upgraded.

</details>

---

<a id="s-2-106"></a>

#### 2.106 Audit Log, Zone Diagnostics, Fertilizer Dispatch & Web Resilience

*`AuditLogController`/`Service`/`Dtos`, `AuditLogPanel.tsx`, `ZoneDiagnosticsCard.tsx`, `FertilizerPanel.tsx`, `ErrorBoundary.tsx`, `App.tsx`, `docs/api/openapi.json`. Built in Phase 3 PR 2 (`feat/p3-audit-web-gaps`).*

- **Audit Log API & Screen (no new SQL migration):** Adds read-only `GET /api/v1/farms/{farmId}/audit-log` (`manager+`, `403` for lower roles and cross-tenant callers) unioning existing append-only history tables (`alert_transitions`, `fertilizer_lot_transitions`, `inv_ledger`, `inv_lot_hold_events`, `aqua_cohort_profile_changes`) with `user_profiles.email` lookup. Supports `from`, `to`, `actorId`, `entityType`, `action` filters, and `limit`/`offset` pagination. `AuditLogPanel.tsx` adds the `AuditLog` view (`minRole: 'manager'`, `singleFarm: true`, 32 total views in `menuRegistry.ts`) with expandable row details, formula-safe CSV export (`downloadCsv`, `farmTodayIso` date bounds), and bilingual EN/ID labels.
- **Zone Salinity & Hydraulics Diagnostics:** Adds `GET /api/v1/farms/{farmId}/zones/{zoneId}/diagnostics` (`field_operator+`, `water` scope + zone-in-farm guard) returning the latest `flora.salinity@1` zone run, latest `hydraulics.line@1` runs for lines linked via `zone_irrigation_lines`, and latest `hydraulics.capacity@1` farm run, each flagging `acceptanceStatus` (`accepted` / `incomplete`) and `hasPlaceholders` (via `calc_config_versions.notes` and `flags`). `ZoneDiagnosticsCard.tsx` renders on the **Zones → Snapshots** tab with click-to-open `TraceDrawer` (`runId`).
- **Fertilizer Sale Dispatch UI:** Wires the existing `POST /api/v1/farms/{farmId}/fertilizer/reservations/{id}/dispatch` (with `Idempotency-Key`) and `GET /api/v1/farms/{farmId}/fertilizer/dispatches` endpoints into `FertilizerPanel.tsx` as the new **Dispatch sale** action tab and **Recent dispatches** table, keeping role/scope gating intact.
- **Web Resilience & Code Splitting (`W6`, `W5`):** Adds reusable `components/ui/ErrorBoundary.tsx` wrapping all top-level routes in `App.tsx` (keyed by `${view}:${farmId}`) with a calm EN/ID recovery screen, "Reload view", and "Back to Today" actions. Converts 22 heavy top-level route panels in `App.tsx` to `React.lazy` + `<Suspense fallback={<SkeletonLoader />}>`, cutting the main Vite JS bundle from **2,027.62 kB** (`560.79 kB` gzip) down to **1,501.45 kB** (`433.43 kB` gzip) — **-526.17 kB (-25.9%) raw / -127.36 kB (-22.7%) gzip**.
- **Contracts & Verification:** All 5 new DTOs (`AuditLogEntry`, `AuditLogPage`, `DiagnosticRun`, `ZoneDiagnostics`, `FertDispatch`) registered in `ContractTest`, `docs/api/openapi.json` regenerated (`BUMI_WRITE_API_DOCS=1`). Backend tests: `AuditLogApiTest` (2/2), `ContractTest` (4/4), `OpenApiTest` (3/3) green on scratch Postgres `bumi-pg-p3b`. Frontend: `tsc --noEmit` 0 errors, Vitest **83/83 files (341/341 tests)** green, `npm run build` green.

<a id="s-2-107"></a>

#### 2.107 Irrigation Planner: Auto-Suggestions, Reject & Replace (`088`)

- **Advisory suggestion lifecycle (`supabase/migrations/088_irrigation_planner.sql`):**
  - Widens `irrigation_plans.status` to `suggested | pending_approval | planned | rejected | cancelled | superseded` (dedicated `suggested` status separates system advice from operator-submitted `pending_approval` requests).
  - Adds `source` (`manual | system_suggested`), `source_snapshot_id`, `rejected_by/at`, `reject_reason`, `superseded_by_plan_id`, `superseded_by/at`, `replace_reason`, completeness checks, and partial unique index `ux_irrigation_plans_live_suggestion` on `(zone_id, plan_date) where status = 'suggested'`.
  - Adds `guard_irrigation_plans()` trigger: blocks `DELETE`, keeps core facts immutable, enforces valid state transitions, and allows the one-time `superseded_by_plan_id` backfill (`NULL -> newId`) on a `superseded` row within the superseding transaction.
- **Backend (`IrrigationPlannerService`, `InputService`, `RunService`, `ApiController`):**
  - Hooked into `RunService` after accepted `water_balance` snapshots (`calcDate + 1 >= farmToday`): creates/refreshes a `suggested` plan when `recommendedIrrigationMm > 0` and not in harvest cutoff; skips when a `planned`/`pending_approval` plan or matching `rejected` plan already exists; retires an untouched `suggested` row on `deficit_cleared` or `harvest_cutoff`.
  - **Collision-free replacement order:** on recalculation change or supervisor `replace`, marks the old row `superseded` first (clearing `ux_irrigation_plans_live_suggestion`), inserts the new row, then backfills `superseded_by_plan_id` in the same transaction.
  - Endpoints (`SUPERVISOR`, `water` scope): `POST .../irrigation-plans/{planId}/approve` (now accepts `suggested` or `pending_approval`), `POST .../irrigation-plans/{planId}/reject` (reason required), and `POST .../irrigation-plans/{planId}/replace` (atomic supersede + approved `planned` row, recalculating `water_balance` and `hydraulics.capacity` across old and new dates). `GET .../irrigation-plans` adds optional `?status=` filter and attaches `candidateLines` (standalone estimated run duration per linked line from `area_m2 * depth_mm / (flow_rate_l_min * eta)`).
  - **Guardrails:** zero actuator/pump/valve control endpoints; preserves planned vs actual vs effective separation; events cannot be logged against `cancelled`, `rejected`, or `superseded` plans.
- **Web (`IrrigationPlans.tsx`, `client.ts`, `types/api.ts`, `en.ts`, `id.ts`):**
  - Status tabs (`Suggested`, `Pending approval`, `Planned`, `History`) with counts, candidate line duration hints, source/status badges, 1-click **Approve**, **Reject** modal (reason required), **Replace** modal (pre-filled with depth, date, candidate line picker + estimated duration, optional schedule time, reason required), and **Cancel** modal.
- **Verification:** `088_irrigation_planner.sql` verified clean on scratch PostGIS (`001`–`088` + seeds); `IrrigationPlannerTest` 5/5 passed, `IrrigationPlanCancelTest`, `HydraulicsCapacityRunTest`, `ApiFlowTest`, `ContractTest`, `OpenApiTest` (regenerated `docs/api/openapi.json`) all passed (`JanuarySafetySchemaTest#owner_canStillWriteMemberships` failed pre-existing, unrelated to `088`); Web `tsc --noEmit` 0 errors, Vitest `84/84` files (`343/343` tests), `npm run build` OK.

<a id="s-2-108"></a>

#### 2.108 Aquaculture Water Quality & Emerson Ammonia (`aqua.water_quality@1`, `089`)

- **Schema (`supabase/migrations/089_aqua_water_quality_calc.sql`):**
  - Adds `tan_mg_l` (`numeric check (tan_mg_l between 0 and 1000)`) to `water_quality_readings` and updates `ck_wqr_missing` to include `tan_mg_l`. Documents nitrogen-basis units (`mg/L TAN`, `mg/L NH3-N`) on `water_quality_readings` and `aqua_profile_versions`.
  - Ensures `notes` and `is_placeholder` generated column exist on `aqua_profile_versions`.
  - Widens `subject_type` on `calculation_runs`, `calculation_results`, `calc_jobs` with `'water_unit'`, and `run_input_refs_ref_type_check` with `'water_quality_reading'`, `'aqua_cohort'`, `'aqua_profile_version'` (preserving `041`/`080` values).
  - Seeds `calc_config_versions` for `aqua.water_quality@1` (`freshness_window_hours: 24`, `overcrowding_warn_ratio: 0.90`, `nh3_basis: "NH3-N"`, `PLACEHOLDER pending aquaculture veterinary review`) and ends with `call public.apply_api_policies();`.
- **Pure calculation engine (`AquaWaterQualityModule`, `aqua.water_quality@1`, subject `water_unit`):**
  - Implements Emerson (1975) unionized ammonia ionization strictly on **nitrogen basis (`mg/L TAN` → `mg/L NH3-N`)**: `pKa = 0.09018 + 2729.92 / (T_c + 273.15)`, `f = 1 / (10^(pKa - pH) + 1)`, `NH3-N = TAN * f`.
  - Simultaneous `temp_c` + `ph` required for `TAN`; missing either leaves the step skipped (`c.skipV2(...)`) and marks the run `incomplete` (never assumes defaults or mixes timestamps).
  - Evaluates strictest polyculture band across live (`active`/`quarantined`) cohorts for `temp_c`, `do_mg_l`, `ph`, `salinity_psu`, and `nh3_n` (`value == limit` is OK), plus optional standing biomass density check.
  - Trace v2 explicitly carries `"mg/L TAN"` and `"mg/L NH3-N"` units. Registered in `ModuleRegistry`.
- **Single alert path & API (`WaterLimitAlerts`, `AquaWaterQualityService`, `AquacultureController`):**
  - `WaterLimitAlerts` remains the sole alert writer (no duplicate alerts): reuses `AquaWaterQualityModule.emerson(...)` when a fresh non-simulated reading has `tan_mg_l` + `temp_c` + `ph` and no direct `nh3_mg_l`, preserves `simulated` exclusion, 24-hour freshness window (stale/missing metrics keep open alerts open), and closing-last-cohort resolution.
  - `AquaWaterQualityService` runs `aqua.water_quality@1` with `AlertScope.raise = false` for `GET .../water-units/{unitId}/water-quality/analysis` and `POST .../water-units/{unitId}/water-quality/run`, both gated by `aquaculture` module switch + `aquaculture` farm scope.
  - `WaterReadingDto` / `WaterReadingRequest` / `WaterQualityAnalysisDto` expose `tanMgL`, `computedNh3NMgL`, `tanUnit: "mg/L TAN"`, and `nh3Unit: "mg/L NH3-N"`.
- **Web (`AquaculturePanel.tsx`, `types/api.ts`, `en.ts`, `id.ts`):**
  - Adds `TAN (mg/L TAN)` optional input field and updates NH3 label explicitly to `NH3-N (mg/L NH3-N)` in EN and ID; updates `WaterUnitChart.test.tsx`.
- **Verification:** `089_aqua_water_quality_calc.sql` applied clean on scratch PostGIS (`001`–`089` + seeds); backend **103/103** passed (`AquaWaterQualityGoldenTest` 3/3, `AquacultureWaterQualityCalcTest` 1/1, `AquacultureAlertTest`, `AquacultureProbeTest`, all other `Aquaculture*Test`, `ContractTest`, `OpenApiTest` with regenerated `docs/api/openapi.json`); Web `tsc --noEmit` 0 errors, Vitest OK, `npm run build` OK.

---

<a id="s-2-109"></a>

#### 2.109 Data Correctness: Safe Retries, Farm Dates & Honest Loading

Sending the same entry twice now saves it once, dates follow the farm's clock, and the web says what really failed.

<details>
<summary>Technical detail</summary>

*No database migration and no API shape change.*

- **Claim the key first (D2):** `IdempotencyService.execute` now claims the `Idempotency-Key` in the same transaction as the work, so it behaves like `executeAtomic`. This covers readings, irrigation events and plans, storage baselines, livestock head events, movements, births and weighings, fertilizer transfers and dispatches, nutrient entries and voids, and trip leave, close, came-back and arrive. A blank key still runs directly.
- **Farm date for expiry (D8):** `FertilizerExpiryAlerts` checks each farm against its own timezone and skips, with a log line, a farm whose timezone is unusable.
- **Web retries (D3):** every keyed web request goes through `sendHeld`: the same entry sent again after a lost reply or server error keeps its key. Record ids and timestamps stamped per click are ignored in that comparison. A changed entry gets a new key, and Inventory keeps its stricter hold. Held keys do not survive a page reload.
- **Farm-local dates (D5):** `farmTodayIso` in `frontend/src/lib/farmDate.ts` sets date defaults and filters on farm screens.
- **Zone switching (D6):** late history and alert replies for the previous zone are dropped.
- **Loading (W2):** farms load one by one; a banner names a failed farm and offers Retry. "Connection problem" shows only when no reply came back.
- **Not done:** fertilizer batch, QA log, disposition, pack size, packing run and reservation writes take no `Idempotency-Key` at all. Not checked in a browser.
- **Verification (2026-12-29):** backend suite 1627 tests, 11 failing exactly as on `main` without this change; web `tsc` 0 errors, 354 tests passed, build succeeded.

</details>

---

<a id="s-2-110"></a>

#### 2.110 F4 Crops Part A: GDD, VPD, Microclimate Risk & FAO-33 Yield (`090`)

- **Schema (`supabase/migrations/090_flora_agronomy_modules.sql`):**
  - Adds immutable, effective-dated `crop_agronomy_param_versions` (`forbid_mutation()`, `is_placeholder` generated column, read-only RLS for `authenticated`). Seeds `PLACEHOLDER` params for `CORN`, `NAPIER_GRASS`, and `OIL_PALM` (`OIL_PALM` omits `gdd` so `flora.gdd@1` skips cleanly).
  - Widens `run_input_refs_ref_type_check` with `'crop_agronomy_param_version'`, `'telemetry_feature'`, `'water_balance_snapshot'`, `'prior_result'` (preserving `089` values).
  - Seeds `calc_config_versions` for `flora.gdd@1`, `flora.vpd@1`, `flora.disease@1`, and `flora.yield@1` (`PLACEHOLDER pending agronomic review`) and ends with `call public.apply_api_policies();`.
- **Pure calculation engine (`backend/.../engine/modules/flora/`):**
  - `FloraGddModule` (`flora.gdd@1`, subject `batch`): `GDD_day = max(0, (min(T_max, T_upper) + T_min)/2 - T_base)` with day-by-day cumulative carry (`GddCascade` mirrors `NutrientCascade`); emits `STAGE_TRANSITION_DUE` / `HARVEST_WINDOW_OPEN`; skips cleanly when crop omits `gdd`; missing `prior_gdd_cum` or weather stays `incomplete`.
  - `FloraVpdModule` (`flora.vpd@1`, subject `zone`): FAO-56 eq. 11–19. Prefers `RH_min`/`RH_max` (`resultQuality = "measured"`); `RH_mean` fallback emits `VPD_RH_MEAN_FALLBACK` and sets `completeness.resultQuality = "estimated"`.
  - `FloraDiseaseModule` (`flora.disease@1`, subject `zone`): rolling-window triangular wet-hour temperature response index (`nonDiagnostic: true`). Strictly advisory microclimate risk index — never diagnoses plant disease.
  - `FloraYieldModule` (`flora.yield@1`, subject `batch`): FAO-33 multiplicative stage yield forecast strictly requiring `water_balance@2` separated transpiration (`tActMm`/`tPotMm`). Under the `053` v1 pin, returns `incomplete` with `missing: ["water_balance_v2_transpiration"]` (zero single-ET fallback).
- **Platform, API & Web (`ModuleRegistry`, `GddCascade`, `FloraAgronomyService`, `SoilNutrientController`, `ZoneAgronomyCard.tsx`):**
  - Registered all 4 modules in `ModuleRegistry`; added `GddCascade`; exposed `GET /api/v1/farms/{farmId}/zones/{zoneId}/agronomy` (gated by `crop` scope + `crop_plantation` module).
  - Added `ZoneAgronomyCard.tsx` (GDD progress, VPD with estimated fallback badge, non-diagnostic microclimate risk disclaimer, FAO-33 v2 requirement note, click-to-open `TraceDrawer`) with 100% EN/ID parity (`agro.*` in `en.ts`/`id.ts`) and token colors only.
- **Verification:** `090_flora_agronomy_modules.sql` applied clean on scratch PostGIS (`001`–`090` + seeds); backend **101/101** passed (`FloraAgronomyGoldenTest` 4/4 after stage-exit threshold fix, `WaterBalance*Test`, `ContractTest`, `OpenApiTest` with regenerated `docs/api/openapi.json`); Web `tsc --noEmit` 0 errors, Vitest OK (incl. `ZoneAgronomyCard.test.tsx`), `npm run build` OK.

<a id="s-2-111"></a>

#### 2.111 F4 Crops Part B: Hydroponic Nutrient Solution (`flora.hydro_solution@1`, `091`)

- **Schema (`supabase/migrations/091_hydro_nutrient_solution.sql`):**
  - Reuses existing H2 Slice 7 tables (`063_garden_hydroponics.sql`: `growing_medium_profiles`, `growing_medium_profile_versions`, `hort_cycles`, `hort_nutrient_readings`). Zero duplicate cycle or reading tables.
  - Adds optional `reservoir_capacity_l` (`> 0`), `source_water_ec_ms_cm` (`>= 0`, nullable — unknown stays `NULL`, never assumed `0`), and `flush_interval_days` (`1..90`) to `hort_cycles`.
  - Widens `subject_type` on `calculation_runs`, `calculation_results`, `calc_jobs` with `'hort_cycle'`, and `run_input_refs_ref_type_check` with `'hort_cycle'`, `'hort_nutrient_reading'`, `'growing_medium_profile_version'`.
  - Seeds `calc_config_versions` for `flora.hydro_solution@1` (`ab_ml_per_l_per_ms_cm: 5.0`, `temp_comp_alpha_per_c: 0.02`, `do_min_mg_l: 5.0`, `temp_max_c: 26.0`, `max_ec_drift_before_flush_pct: 25.0`, `ec_already_compensated: true`, `PLACEHOLDER pending hydroponic agronomic review`), and ends with `call public.apply_api_policies();`.
- **Pure engine (`FloraHydroSolutionModule`, `flora.hydro_solution@1`, subject `hort_cycle`):**
  - Temperature-compensated `EC@25°C` (`ec_already_compensated` default `true`).
  - Below `target_ec_min`: advisory Stock A/B concentrate top-up (skips dosing when volume or factor is missing; reminds operator never to mix concentrates neat).
  - Above `target_ec_max`: explicitly labeled **drain-and-replace at constant reservoir volume $V_L$** (`V_replace = V_L * (EC - EC_target) / (EC - EC_source)`); skips when `source_water_ec_ms_cm` is `null`; guards `EC_source >= EC_target` by skipping dilution and emitting `HYDRO_SOURCE_WATER_EC_TOO_HIGH`.
  - pH band check (direction only — never guesses acid/base volume without alkalinity titration), warm-solution check (`HYDRO_SOLUTION_WARM`), DO check (`HYDRO_DO_LOW`), and flush schedule (`full_change` / `replace` / `flush` vs `flush_interval_days`).
- **Platform, API, Web & Mobile:**
  - Registered in `ModuleRegistry`; added `HydroSolutionService` + `GET .../horticulture/cycles/{cycleId}/solution-advice` + `POST .../horticulture/cycles/{cycleId}/solution-advice/run` (`horticulture_hydroponics` + `crop` scope).
  - Added `HydroSolutionCard.tsx` + `HydroSolutionCard.test.tsx` (`Traceable` link, placeholder badge, explicit constant-volume drain-and-replace & Stock A/B safety notes, 100% EN/ID parity, token colors only).
  - Added `hydroFlag*` EN/ID translations in `mobile/lib/l10n/app_{en,id}.arb`.
- **Verification:** Offline backend `FloraHydroSolutionGoldenTest` + `ContractTest` **7/7 passed**; Web `tsc --noEmit` 0 errors, Vitest OK (incl. `HydroSolutionCard.test.tsx` 2/2), `npm run build` OK (23.05s); Mobile `flutter gen-l10n` OK, `flutter analyze` 0 issues, `l10n_parity_test.dart` **1/1 passed**. **Pending Docker Desktop:** migration `091` apply, `HorticultureApiTest`, and `OpenApiTest` (`docs/api/openapi.json` regen) could not run because Docker Desktop daemon was offline (`npipe:////./pipe/dockerDesktopLinuxEngine` not found).

<a id="s-2-112"></a>

#### 2.112 F6 Cold Chain Part A: Product Profiles, Simple Lot Entry & `meat.carcass@1` (`092`)

- **Schema (`supabase/migrations/092_carcass_and_cold_lots.sql`):**
  - Extends `product_profile_versions` with `effective_from` and `is_placeholder` generated column; seeds 5 global `PLACEHOLDER` templates (`BEEF_CARCASS`, `GOAT_SHEEP_CARCASS`, `POULTRY_CARCASS`, `CHILLED_MILK`, `FRESH_PRODUCE`) using `where not exists` to respect the existing partial unique index on `(code, organization_id)`.
  - Creates `cold_chain_lots` (1:1 backed by `trace_lots`) and append-only `cold_lot_movements` (`forbid_mutation()`, `cut_breakdown jsonb` typo fixed, `ux_cold_shrink_per_day` partial unique index for idempotent daily shrink posting, `recorded_by` nullable only for run-backed `SHRINK_ADJ`).
  - Widens `run_input_refs_ref_type_check` with `'product_profile_version'`, `'cold_chain_lot'`, `'cold_lot_movement'`; seeds `meat.carcass@1` (`mass_tolerance_kg: 0.5`, `PLACEHOLDER pending veterinary review`); ends with `call public.apply_api_policies();`.
- **Pure engine (`MeatCarcassModule`, `meat.carcass@1`, subject `lot`):**
  - `LW_shrunk = LW * (1 - shrink_pct)` → `HCW = LW_shrunk * dressing_pct_of_shrunk_lw` → `CCW = HCW * (1 - s_cooler)` → predicted `saleable`, `bone`, `trim`, `offal`.
  - Mass-balance check (`|CCW - (saleable + bone + trim)| <= mass_tolerance_kg`, else `MASS_BALANCE_MISMATCH`); 3-way predicted vs `PROCESS_OUT` actual vs `DISPATCH_OUT.buyer_accepted_kg`; `costPerKgHcw` / `costPerKgCcw` (`null` when cost incomplete).
- **Module gating & API (`ColdChainController`, `ColdChainService`):**
  - **Zero dependency on `post_production` or `water_iot`:** `meat.carcass@1` routes require `livestock` module + `livestock` scope; lot/movement routes accept `inventory`, `sensors`, or `livestock` scope; cost fields masked to `null` below `MANAGER`.
  - Routes under `/api/v1/farms/{farmId}/cold-chain`: `GET /product-profiles`, `GET/POST /lots`, `GET/POST /lots/{lotId}/movements`, `GET /lots/{lotId}/carcass`, `POST /lots/{lotId}/carcass/run`.
- **Web (`ColdChainLotsCard.tsx`, `types/api.ts`, `api/client.ts`, `en.ts`, `id.ts`):**
  - Reusable `CarcassYieldBody` with 3-way comparison, `MASS_BALANCE_MISMATCH` badge, placeholder badge, `Traceable` link, 100% EN/ID parity, token colors only.
- **Verification:** Scratch PostGIS (`bumi-pg-f6a`, port `55492`, `?stringtype=unspecified`) applied `001`–`092` (including `091` from Slice 3B!) + all seeds cleanly; backend **13/13 passed** (`MeatCarcassGoldenTest` 3/3, `ColdChainApiTest` 1/1 after `trace_lots.status = 'active'` fix, `HorticultureApiTest` catch-up from Slice 3B, `ContractTest`, `OpenApiTest` with regenerated `docs/api/openapi.json`); Web `tsc --noEmit` 0 errors, Vitest **88/88 files (362/362 tests)**, `npm run build` OK (34.16s).

#### 2.113 F6 Cold Chain Part B: Cold Room Physics, MKT & Unit Cost (`093`)

- **Schema (`supabase/migrations/093_cold_storage_physics.sql`):**
  - Effective-dated, append-only `cold_room_spec_versions` (`forbid_mutation()`, `is_placeholder` generated column, `compressor_run_time_h` 1–24, `surfaces jsonb`, `defrost_windows jsonb`, `defrost_heat_kwh_day`) and `cold_room_rate_versions` (`forbid_mutation()`, `is_placeholder` generated column, `tariff_per_kwh`, `maintenance_per_day`, `labor_per_day`, `currency`).
  - Append-only `cold_room_energy_logs` (manual daily `kwh` fallback when no IoT kWh channel is attached).
  - Widens `run_input_refs_ref_type_check` with `'cold_room_spec_version'`, `'cold_room_rate_version'`, `'cold_room_energy_log'`; seeds `calc_config_versions` for `cold.heat_load@1`, `cold.storage@1`, and `cold.unit_cost@1` (`PLACEHOLDER pending refrigeration review`); ends with `call public.apply_api_policies();`.
- **Pure engine (`engine/modules/cold/`, subject `cold_room`, registered in `ModuleRegistry`):**
  - `ColdHeatLoadModule` (`cold.heat_load@1`): transmission (`Q_trans`), psychrometric moist-air infiltration (`Q_inf`, kJ/kg → J/kg ×1000), product pull-down (sensible above/below freezing + latent freezing load), internal equipment load, daily capacity check (`REFRIGERATION_CAPACITY_SHORT`), and peak pull-down check (`PULLDOWN_CAPACITY_SHORT`).
  - `ColdStorageModule` (`cold.storage@1`): Mean Kinetic Temperature (MKT, ΔH = 83.144 kJ/mol), scheduled defrost-window suppression (`DEFROST_CYCLE_NORMAL` suppresses `TEMP_OUT_OF_BAND`), `HUMIDITY_LOW_SHRINK_RISK`, `DOOR_OPEN_SPIKE`, `HOLD_AGING_WARN`, `TELEMETRY_STALE`, and strict no-double-shrink compounding (`balance_open_day * daily_storage_shrink_pct` strictly *after* entry date).
  - `ColdUnitCostModule` (`cold.unit_cost@1`): daily mass-day allocation across active lots; empty room retains fixed cost with `lotAllocations: []` (no divide-by-zero); missing `kwh_day` or `tariff_per_kwh` returns `incomplete`.
- **Service & API (`ColdStorageService`, `ColdStorageDtos`, `ColdChainController`):**
  - Routes under `/api/v1/farms/{farmId}/cold-chain`: `GET /rooms`, `GET/POST /rooms/{roomId}/specs`, `GET/POST /rooms/{roomId}/rates`, `GET/POST /rooms/{roomId}/energy-logs`, `GET/POST /rooms/{roomId}/heat-load(/run)`, `GET/POST /rooms/{roomId}/storage(/run)`, `GET/POST /rooms/{roomId}/unit-cost(/run)`.
  - Open **without** `post_production` or `water_iot` module gates; cost fields masked to `null` below `MANAGER`; `ModuleRunRecorder.after(...)` posts at most one idempotent `SHRINK_ADJ` movement per `(lot_id, calc_date)` using `ux_cold_shrink_per_day`.
- **Web & Mobile:**
  - Web `ColdChainPanel.tsx` (+ `ColdChainPanel.test.tsx`) with tabs *Carcass & Cold Lots*, *Cold Room Physics & MKT*, and *Specs & Product Profiles*, `Traceable` links, 100% EN/ID parity in `en.ts`/`id.ts`, token colors only.
  - Mobile EN/ID cold-storage alert labels (`coldFlag*`) added to `app_en.arb`/`app_id.arb` with regenerated `app_localizations*.dart`.
- **Verification:** Scratch PostGIS (`localhost:55432`, `?stringtype=unspecified`) applied `001`–`093` + all seeds cleanly; backend **12/12 passed** (`ColdStorageGoldenTest` 3/3, `ColdChainApiTest` 1/1, `OpenApiTest` 3/3 with regenerated `docs/api/openapi.json`, `ColdStorageApiTest` 1/1, `ContractTest` 4/4); Web `tsc --noEmit` 0 errors, Vitest **89/89 files (364/364 tests)**, `npm run build` OK (1m 2s); Mobile `flutter gen-l10n` OK, `flutter analyze` 0 issues, `l10n_parity_test.dart` 1/1.

#### 2.114 F7 Circular & Cost Part A: Compost Curing & Nutrient Balance (`circular.compost@1`, `094`)

- **Schema (`supabase/migrations/094_circular_compost_calc.sql`):**
  - Reuses existing `fertilizer_batches`, `fertilizer_bom_lines`, `manure_lots`, and `fertilizer_qa_logs` (zero duplicate batch/ledger tables).
  - Adds nullable `feedstock_type`, `cn_ratio`, and `moisture_pct` columns on `fertilizer_bom_lines` (`NULL` stays `NULL`).
  - Widens `subject_type` on `calculation_runs`, `calculation_results`, `calc_jobs` with `'fertilizer_batch'` and `run_input_refs_ref_type_check` with `'fertilizer_batch'`, `'manure_lot'`, `'fertilizer_qa_log'` (preserving all `091`/`093` values).
  - Seeds `calc_config_versions` for `circular.compost@1` (`volatilization_n_loss_fraction`, `thermophilic_min_temp_c`, `thermophilic_min_days`, `cn_target_min/max`, `moisture_min/max_pct`, `n_field_volatilization_loss`, and `feedstock_defaults`) marked `PLACEHOLDER pending agronomic and composting review`; ends with `call public.apply_api_policies();`.
- **Pure engine (`CircularCompostModule`, `circular.compost@1`, subject `fertilizer_batch`):**
  - Registered in `ModuleRegistry.java`; zero DB/clock/network calls; reuses `NutrientUnitConverter` for `element` vs `oxide` conversion.
  - Strict zero-vs-missing integrity: unmeasured lines with a configured feedstock default set `estimated = true` and `MANURE_NUTRIENT_ESTIMATED`; unmeasured lines without a default return `incomplete` (never `0`/`NaN`/`Infinity`).
  - Computes curing N loss vs conserved P/K, cured elemental `%`, `n_org_after_field_loss_kg` matching `flora.npk@1` to 4 decimals, blended C:N ratio, mean moisture, and distinct thermophilic QA days (`>= 55 °C`).
  - Flags: `COMPOST_CN_IMBALANCE`, `COMPOST_THERMOPHILIC_SHORT`, `MANURE_NUTRIENT_ESTIMATED`, `COMPOST_MOISTURE_OUT_OF_BAND`.
- **Service & API (`CircularCompostService`, `CircularCompostDtos`, `FertilizerController`):**
  - **No double-counting in `flora.npk@1`:** never posts a second row into `fertilizer_nutrient_credits`.
  - Endpoints: `GET /api/v1/farms/{farmId}/fertilizer/batches/{id}/compost-analysis` and `POST .../compost-analysis/run`, gated by existing `FertilizerAccess`.
  - Fixed `loadLatestConfig()` to parse `config::text` via `ObjectMapper` instead of casting PGobject to `Map`.
- **Web (`CompostAnalysisCard.tsx`, `types/api.ts`, `api/client.ts`, `en.ts`, `id.ts`):**
  - Click-to-open `TraceDrawer` (`Traceable`), placeholder/estimated/flag badges, 100% EN/ID parity, token colors only.
- **Verification:** Scratch PostGIS (`localhost:55432`, `?stringtype=unspecified`) applied `001`–`094` + all seeds cleanly; backend **38/38 passed** (`CircularCompostGoldenTest`, `CircularCompostApiTest`, `*Fertilizer*Test`, `*Transfer*Test`, `ContractTest`, `OpenApiTest` with regenerated `docs/api/openapi.json`); Web `tsc --noEmit` 0 errors, Vitest **90/90 files (366/366 tests)**, `npm run build` OK (42.29s). Windows junction unlinked (`Test-Path` = `False`).

#### 2.115 Mobile "Field Coach" (Just-in-Time SOPs, Offline Visual Guides, Mixing/Ration Helper & "Why Did This Flag?" Micro-Explainers)

100% offline-first, advisory-only operational coaching embedded directly into mobile field forms and alerts (`mobile/` only — zero SQL migrations, backend, or web changes).

<details><summary>Technical detail</summary>

- **Just-in-Time *"Cara Benar"* SOP Drawer (`sop_data.dart`, `cara_benar_sheet.dart`):**
  - `FieldCoachChip` + `CaraBenarSheet` (`BumiBottomSheet`, 48dp+ touch targets, `context.colors` tokens only) attached to **Livestock Feeding** (tailored by selected group `species`/`purpose`), **Crop Spraying**, **Aquaculture Water Reading**, **Crop Harvest**, and **Oil Palm Harvest**, with 4 numbered steps, a 1-line **"Watch out for..."** (*Hindari kesalahan ini*) warning card, and a direct link to the offline `CareGuideScreen`.
- **Offline Visual Field Guides (`visual_guides_sheet.dart`):**
  - Pure-Flutter vector/swatch cheat sheets with zero remote image URLs: **Body Condition Score (BCS 1–5)** (`BcsGuideSheet`, interactive 1–5 gauge bars + tap-to-inspect detail on Livestock Weighing & Health), **Oil Palm FFB Ripeness (*Fraksi 00–5*)** (`PalmFraksiGuideSheet`, optimal *Fraksi 2–3* badges on Palm Harvest), and **Pond Water Color & Fish/Shrimp Behavior** (`PondWaterGuideSheet`, swatches + gasping/lethargy cues on Aquaculture Water Reading).
- **Pure Mixing & Ration Split Helper (`field_coach_math.dart`, `mixing_ration_sheet.dart`):**
  - Zero-UI/zero-DB math helpers (`calculateSprayerDilution`, `calculateRationByHead`, `calculateRationFromTotal`) rejecting `null`, `<= 0`, `NaN`, and `Infinity` without auto-filling or coercing blank inputs to `0`.
  - Surfaced via `SprayerDilutionSheet` (`15 L` / `16 L` / `20 L` quick chips + custom tank volume, dose/L, tank count) in Crop Treatment, and `RationSplitSheet` (headcount pre-filled from selected herd if cached, or total kg mode + forage %) in Livestock Feeding with an explicit **"Copy total to form"** button that only populates `quantity` when tapped with a valid non-null result.
- ***"Why Did This Flag?"* Micro-Explainers (`flag_explainers.dart`, `why_flag_expander.dart`):**
  - Bilingual lookup (`lookupFlagExplainer`) covering PHI/withdrawal holds (`PHI_HOLD_ACTIVE`, `PHI_CONFLICT_ON_HARVEST`, `RETROACTIVE_PHI_CONFLICT`, `WITHDRAWAL_HOLD_ACTIVE`, `RETROACTIVE_WITHDRAWAL_CONFLICT`), livestock/aqua alerts (`FAUNA_HEAT_MILD`, `FAUNA_HEAT_CRITICAL`, `APPETITE_DROP_ALERT`, `OVERCROWDING_WARN`, `AQUA_HIGH_AMMONIA`, `AQUA_LOW_DO`, `AQUA_PH_OUT_OF_RANGE`), and crop/water alerts (`MOISTURE_DROP_ANOMALY`, `SUSPECT_CLOG_OR_LEAK`, `NUTRIENT_DEFICIT`, `DATA_INCOMPLETE`), wired to `AlertsScreen` cards and PHI/withdrawal banners in `OpsScreen` and `AquaEventForm`.
- **60-Second Offline Field Drills & Local Skill Badges (`drills/`):**
  - Pure catalog & scoring engine (`drill_data.dart`, `drill_engine.dart`): 6 bilingual 3-question (~60s) advisory drills (*Safe Spraying & PHI*, *Smart Livestock Feeding*, *Heat Stress & Withdrawal Safety*, *Oil Palm Ripeness & Loose Fruit*, *Pond Water & Fish/Shrimp Stress*, *Honest Field Records: Zero vs. Missing*) with 3/3 badge pass logic and non-regressing retry merge (`mergeDrillProgress`).
  - User-scoped local persistence (`drill_progress_store.dart`): stores `DrillProgress` per `userId` in `LocalDatabase` (`app_settings` key `field_drills:<userId>`) and wipes cleanly on `SessionController.signOut()`.
  - Hub & Runner UI (`field_drills_screen.dart`, `drill_runner_screen.dart`): `/field-drills` hub (`X / 6` badges, `BumiStatusBadge`, `>= 48dp` targets), 3-step runner with immediate **Why** feedback, summary badge/retry card, and entry points on `ProfileScreen` (live badge count) and `CareGuideScreen` (*Try a 60s Field Drill*).
- **Localization & Verification:** 100% EN/ID parity in `app_en.arb` and `app_id.arb` (`flutter gen-l10n`), `flutter analyze --no-pub` 0 issues, `field_coach_test.dart`, `field_drills_test.dart`, `l10n_parity_test.dart`, and `theme_test.dart` passing.

</details>

#### 2.116 F7 Circular & Cost Part B: Batch Costing & Break-Even (`costing.batch@1`, `095`)

- **Schema (`supabase/migrations/095_costing_batch_calc.sql`):**
  - Widens `run_input_refs_ref_type_check` with `'farm_expense'`, `'farm_income'`, `'internal_transfer'`, `'inv_ledger'`, `'finance_allocation_policy'` (preserving all `094` values).
  - Seeds `calc_config_versions` for `costing.batch@1` (`currency: "IDR"`, `default_target_margin_pct: 0.0`) marked `PLACEHOLDER pending finance and pricing review`; ends with `call public.apply_api_policies();`.
- **Pure engine (`CostingBatchModule`, `costing.batch@1`, registered in `ModuleRegistry.java`):**
  - Zero DB/clock/network calls; rolls up `stock + labor + equipment + internalTransfers + coldStorage + directExpenses + overhead`.
  - **No double-counting & separate by-products:** excludes `inv_ledger_id`-linked equipment logs; keeps `byProductRevenue` strictly separate from primary lot cost (never silently discounted).
  - **Strict zero-vs-missing:** missing cost bucket or `missingReasons` returns `null` + `incomplete`; zero/missing `outputKg` skips `unit_cost` without divide-by-zero (`null`, no `NaN`/`Infinity`).
  - **Guardrails:** computes `unitCostPerKg` and `breakevenPricePerKg` (`P_breakeven`), flagging `QUOTE_BELOW_BREAKEVEN` and `NEGATIVE_MARGIN`.
- **Service & API (`CostingBatchService`, `CostingBatchDtos`, `FinanceController`):**
  - **Strictly `MANAGER+` gated** via `requireFinance(auth, farmId)` (`403` for lower roles).
  - Routes: `GET /api/v1/farms/{farmId}/finance/costing/{subjectType}/{subjectId}` and `POST .../run` (supporting `batch`, `herd`, `lot`, `aqua_cohort`).
  - Uses exact `current_farm_expenses.expense_date`, `current_farm_income.income_date`, and `equipment_logs.observed_at` columns.
- **Web (`BatchCostingCard.tsx`, `types/api.ts`, `api/client.ts`, `en.ts`, `id.ts`):**
  - Manager-only batch costing & break-even view with separate by-product line, `QUOTE_BELOW_BREAKEVEN` / `NEGATIVE_MARGIN` / placeholder badges, `Traceable` link, 100% EN/ID parity, token colors only.
- **Verification:** Scratch PostGIS (`bumi-pg`, `localhost:55432`, `?stringtype=unspecified`) applied `001`–`095` + all seeds cleanly; backend **25/25 passed** (`CostingBatchGoldenTest` 3/3, `CostingBatchApiTest` 1/1, `*Finance*Test`, `*Commerce*Test`, `ContractTest` 4/4, `OpenApiTest` 3/3 with regenerated `docs/api/openapi.json`); Web `tsc --noEmit` 0 errors, Vitest **91/91 files (368/368 tests)**, `npm run build` OK (49.97s). Windows junction unlinked (`Test-Path` = `False`).

## 3. State of the Project

<a id="s-3-1"></a>

### 3.1 Built on the server, missing a screen

| Gap | Today | Effect |
|---|---|---|
| **Creating the basics** | no route or screen creates organizations, farms, blocks, zones, crop batches, pumps, manifolds, lines or memberships | a new customer needs SQL. **The biggest product gap** |
| **Pen heat and crowding** | API and a web client call exist, no page uses them; pen area has no field | results are visible only as alerts |
- Module switches `water_iot` and `health_biosecurity` are informational only and turn nothing off yet (`ag_business`, `post_production`, `commerce_b2b`, `aquaculture`, `crop_plantation`, `livestock`, `inventory`, and `field_ops` already gate routes).
- `product_profiles` is still empty. `species_profiles` now supplies breeding traits and is editable via org clones in **Profiles**.
- Events for fertilizer credits, stock issues and harvests are published, but only written to the log. Herd events are the only ones that trigger work (pen checks).

<a id="s-3-3"></a>

### 3.3 Known issues

Found by reading the code on `a45f69a`. *(inferred)* means the code points to it but nobody has reproduced it.

🔴 fix before real use · 🟠 fix soon · 🟡 improve

**Agronomy**

| ID | | Issue | Where |
|---|---|---|---|
| A1 | 🔴 | Placeholder values. `water_balance@1` pin (`053`) and web/phone "example values" labels are built ([§2.97](#s-2-97)), so `water_balance@2` will not switch on by itself on 2027-01-01. Agronomy, salinity, pipe, battery, pen heat/crowding and fertilizer quality values still need expert review | `021` to `023`, `015`, `031`, `053` |

**Security**

| ID | | Issue | Where |
|---|---|---|---|
| S4 | 🟠 | The server uses a privileged database role and the restricted role is off by default, so one forgotten Java check exposes data | `application.yml` |
| S6 | 🟠 | No rate limit anywhere. Ingest at least checks the device key first and caps size | whole API |
| S7 | 🟠 | Uploaded photos are checked for size and checksum, not for being a real image. No limit per user, no clean-up of half uploads | `AttachmentService` |
| S10 | 🟠 | Demo seeds hold a known password and public device keys. Only a comment keeps them out of production | `supabase/seed` |

**Data correctness**

| ID | | Issue | Where |
|---|---|---|---|
| D12 | 🟠 | The zone list fails for a farm with a zone without soil (hydroponics): the server always looks up a soil template *(found by reading, not tried)* | `QueryService.java:43` |

**Reliability and speed**

| ID | | Issue | Where |
|---|---|---|---|
| R2 | 🟠 | A database error or crash in a terrain or satellite run undoes its attempt count, so it can block the queue forever *(inferred)* | `TerrainWorker`, `SatelliteWorker` |
| R3 | 🟠 | Sensor readings and positions are kept forever and cannot be deleted by design | `003`, `030` |
| R4 | 🟠 | Alerts, zone snapshots, and stock movements now support offset paging. Harvests (500) and reports (100) still have no way to reach older rows; plans, events, work orders, and animals have no limit at all | list routes |
| R5 | 🟡 | The refusal reason is lost for 23 kinds of error, so users see only a status such as `Conflict` | `ApiExceptionHandler` |
| R6 | 🟡 | Sign-in runs several queries per farm; work order lists load photo references for the whole farm; Today sends two requests per zone | several |
| R7 | 🟡 | A second index on sensor arrival time costs every write and helps nothing | `003`, `027` |
| R8 | 🟠 | No health page (allowed in the security rules, library not installed), no monitoring, CI, deployment files or backup plan | operations |

**Web experience**

| ID | | Issue |
|---|---|---|
| W3 | 🟠 | Every page is shown to every role and company, also when nothing in it is allowed |
| W4 | 🟠 | Dialogs do not keep keyboard focus inside. The page language is always announced as English |
| W5 | 🟡 | All pages load at once: about 1.4 MB of script before compression, plus 0.8 MB for the map |
| W6 | 🟡 | `FarmMapView.tsx` has 1,473 lines (route `ErrorBoundary` now prevents blanking the whole app) |
| W7 | 🟡 | Work order status and priority show as raw codes |

**Phone experience**

| ID | | Issue |
|---|---|---|
| M8 | 🟡 | A stock usage with a lost reply waits for a person, although the server can now handle a safe resend |

<a id="s-3-4"></a>

### 3.4 Work in progress on branches

On 28 December 2026 every feature branch was merged into `main`, so none is open. Other sessions may start new branches; check before acting.


**Migration number register.** On 26 December 2026 the migration files were numbered again, because no lasting database had run them yet. They now run from `001` to `048` without gaps. The eleven empty placeholder files are gone. The order and the SQL did not change.

**Rules.** A new file takes the next free number after the highest one. Its final number is chosen when the branch is merged, not before; the planned numbers below are only a proposal. **Once a lasting database has run these files, never rename, reorder or edit one again.** From then on every change is a new file. Throwaway databases made before this change must be built again with `scripts/scratch-db.sh`.

| Number | Owner |
|---|---|
| `001` to `048` | in `main` |
| `049`, `050` | fire watch follow-ups, in `main` (settings, notifications) |
| `051`, `052` | fire watch follow-ups, in `main` (patrol points, fire weather) |
| `053` | January safety, in `main` |
| `054` | setup codes, setup wizard, in `main` |
| `055` | security: database role for the API (planned) |
| `056` | movement trips and papers, vaccination part B (`056_movement_trips.sql`, [§2.99](#s-2-99)) |
| `057` | production lots, in `main` |
| `058` | crews and attendance, in `main` |
| `059` | stock and machine cost, in `main` |
| `060` | circular internal transfers, in `main` |
| `061` | scouting and health records, in `main` |
| `062` | plantation and nursery, in `main` |
| `063` | garden and hydroponics, in `main` |
| `064` | budgets and margin, in `main` |
| `065` | post-production bulk storage & grading, in `main` |
| `066` | post-production processing mass balance, in `main` |
| `067` | post-production CoA, recall & bulk handoff, in `main` |
| `068` | H5 commerce contacts, contracts & quotes, in `main` |
| `069` | H5 commerce orders, weighbridge tickets & lot dispatch, in `main` |
| `070` | H5 commerce invoices & repeat-safe CSV export batches, in `main` |
| `071` | aquaculture foundation, in `main` ([§2.98](#s-2-98)) |
| `072` | feeding stock entries & ledger links, in `main` (`a4b875c` / `cff3a40`; PR 1 verified on scratch DB) ([§2.92](#s-2-92)) |
| `073` | inventory lot holds & trace-lot links, in `main` (`a4b875c` / `922d2e5`; PR 3 verified on scratch DB) ([§2.93](#s-2-93)) |
| `074` | species traits, private org profile RLS & Tier 1 seeds, in `main` (`a4b875c` / `c64b7fa`; PR 4 verified on scratch DB) ([§2.94](#s-2-94)) |
| `075` | dated herd profile assignments & `species_profile_version` refs, in `main` (`a4b875c` / `820778e`; PR 5 verified on scratch DB) ([§2.95](#s-2-95)) |
| `076` | aquaculture cohort profile change log (`076_aqua_profile_changes.sql`), built, in `main` ([§2.98](#s-2-98)) |
| `077` | aquaculture feed from stock (`077_aqua_feeding_stock.sql`), built, in `main` ([§2.98](#s-2-98)) |
| `078` | aquaculture harvest lots & size grades (`078_aqua_harvest_lots.sql`), built, in `main` ([§2.98](#s-2-98)) |
| `079` to `080` | planned, nothing built: aquaculture phase 4 ([plan](docs/superpowers/plans/2026-12-27-aquaculture-next-phases.md)). Take the next free number when merging |
| `081` | block palm count (`blocks.palm_count`), built, in `main` (palm harvest, `PalmHarvestPanel`) |
| `082` | API DB role (`082_api_role.sql`), built, in `main` |
| `083` | soft membership revocation, `user_profiles.email`, RLS updates & `org_member_invites` (Wave 1 PR 3; verified on scratch DB) ([§2.102](#s-2-102)) |
| `084` | breeding traits on `species_profile_versions` & `age_band_rules` on `crop_profile_versions` (Wave 2 PR 5; verified on scratch DB) ([§2.103](#s-2-103)) |
| `085` | `calc_config_versions` RLS hardening, 7 global placeholder configs & `org_settings` (Wave 2 PR 6; verified on scratch DB) ([§2.103](#s-2-103)) |
| `086` | Tier 2 Indonesian placeholder seeds (35 total crop/soil/species profiles, 4 NULL-limit aqua profiles, 5 trade UOMs) & append-only `shift_handovers` (Wave 2 PR 8; verified on scratch DB) ([§2.104](#s-2-104)) |
| `087` | API role grants and policies for tables and writes after `082` (`087_api_role_post082_grants.sql`), built |
| `088` to `095` | irrigation planner, aquaculture water quality, crop agronomy, nutrient solution, carcass and cold lots, cold room physics, circular compost, batch costing, in `main` |
| `096` | repair only: puts back three `run_input_refs` types dropped by `089` to `095` (`096_restore_run_input_ref_types.sql`), in `main` |

**Old numbers.** Commit messages, open branches and finished plans may still use them:

| Old | New |
|---|---|
| `001` to `012` | the same |
| `013` to `017`, `024` to `029` | removed, they were empty |
| `018` | `013` |
| `019` to `023` | `014` to `018` (minus 5) |
| `030` to `053` | `019` to `042` (minus 11) |
| `054` to `057` | `049` to `052` |
| `058` to `061` | `043` to `046` (minus 15) |
| `066`, `067` | `047`, `048` (minus 19) |

**Plans ready, not started** (in `docs/superpowers/plans/`): [business horizons](docs/superpowers/plans/2026-12-26-business-horizons-roadmap.md) (approved), [fire watch follow-ups](docs/superpowers/plans/2026-12-26-fire-watch-follow-ups.md). Setup wizard slice A is merged into `main` ([plan](docs/superpowers/plans/2026-12-26-start-without-sql-a.md)).

**Already in `main`, can be cleaned up:** `feat/iot-gps`, `feat/new-web-menus`, `merge/open-branches`, `feature/qurban-planner`, `feat/field-ops-banners`, `feat/phase3-bridge`, `feat/phase4a-compliance`, `feat/phase4b-fauna`, `feat/phase4d-ration`, `feat/vaccination`, `feat/biogas-manure`, `feat/fertilizer-follow-ups`, `feat/flora-npk`, `feat/nfc-and-pen-qr`.

<a id="s-3-5"></a>

### 3.5 Design questions

- **Two water network models.** Calculations use `pumps`, `manifolds` and `irrigation_lines`. The map uses `water_sources`, `hydraulic_nodes` and `hydraulic_edges`. They are linked, not merged, so they can drift apart.
- **Two doors to the data.** The web and phone use the API, but the database also allows direct writes ([S1, S2, S5](#s-3-3)). Closing the direct door is simpler than keeping two sets of rules equal.
- **Two harvest books.** Oil palm entries and general harvest reports are separate. Reconciliation has a rule for days that have both; reports do not.
- **One server only.** Upload pieces sit on the server's own disk, so running several servers needs shared storage.
- **Correcting a setting from its own start date** is impossible: rows cannot be edited and only one is allowed per date.

<a id="s-3-6"></a>

### 3.6 What has been checked

**Latest full server run (28 December 2026, branch `fix/p3-green-backend-baseline` with `main` at `eb07be7` merged in)**

Fresh scratch PostGIS 16-3.4 (`bumi-pg-p3`), migrations `001` to `096` with the demo seeds, `BUMI_IT_SEEDED=1`, `BUMI_IT_DB_URL` ending in `?stringtype=unspecified`.

| Part | Run | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|
| All server tests, including the simulator end-to-end test | 1,660 | 0 | 0 | 0 |
| of which `OpenApiTest` (saved API description unchanged) | 3 | 0 | 0 | 0 |
| of which `ContractTest` | 4 | 0 | 0 | 0 |

Web and phone tests were not run for this check.

The run before the fixes, on `194f21c`, had 18 failures. Three were faults in the server:

- **Calculation inputs refused (`089` to `095`).** Those migrations rewrote the list of allowed input types in `run_input_refs` and dropped `fertilizer_nutrient_credit`, `block_nutrient_entry` and `species_profile_version`, so a fertilizer (NPK) calculation with a credit or nutrient entry failed, and so would a calculation citing a species profile. `096_restore_run_input_ref_types.sql` puts them back, and `RunInputRefTypesTest` fails if a later migration drops a type the code writes.
- **Yield jobs that could never run.** A finished water balance queued `flora.yield`, which works on a planting batch, against a zone, so the job always failed. `CascadePlanner` now queues only dependents of the same subject type.
- **Too few scheduler threads.** There are 19 scheduled jobs and the pool had 16. It now has 19, and `ApplicationConfigTest` counts the jobs itself.

The rest were tests behind the code: upload tests sent bytes that are not a picture, three database-rule tests did not know that writes belong to the `bumi_api` role since `082`, and one counted the soil profiles from before `086`.

**Run for this review, on `a45f69a`:**

| Part | Result |
|---|---|
| Database | all migrations and demo data load into an empty database without errors |
| Server tests | 904 run on a real PostgreSQL, **899 passed, 5 failed**, none skipped. The slow simulator end-to-end test was left out |
| Web tests and type check | all 160 passed |
| Phone tests | **not run**: the Flutter on the search path is 3.44, the app needs 3.47 or newer. A second copy, 3.50.1, sits in the user's home folder and works |

**The five failures (all fixed on 26 December 2026)**

A later full server run on a scratch PostgreSQL with every migration: **1219 run, 0 failed, 49 skipped**. Fixes:

| Test | What was done |
|---|---|
| `EquipmentApiTest.serviceInterval…` | **a real fault**, fixed in `EquipmentService`: the update statement now types the date and the hour meter |
| `ApiFlowTest.http_roleBoundaries…` | test updated: an operator may propose an irrigation plan ([§2.69](#s-2-69)); it is saved as `pending_approval` |
| `ContractTest.frontendRoutes…` | test now reads `PUT`, `PATCH` and `DELETE` calls, class-level addresses, query suffixes in template strings |
| `ContractTest.everyControllerRoute…` | test adds the class-level address (the fire watch sets it on the whole class); a patrol "stop" is a checkpoint, not an actuator |
| `ContractTest.dtoFieldNames…` | web types fixed: `EquipmentLog` no longer claims `correctsId`/`voided` (the API never sends them); `PalmBlock` gains `zones` |
| `OpenApiTest.savedCopy…` | `docs/api/openapi.json` regenerated |
| `NutrientApiTest` (two) | one read another farm's holds as an operator who cannot open that farm, now a manager; one deleted append-only rows, now switches the trigger off for its own transaction |
| `OpenMeteoParserTest.malformedBody…` | flaky 500 ms read timeout on a cold HTTP client, raised to 1.5 s |

**Full run on `449680a` (27 December 2026), with aquaculture in `main`**

Run on a clean copy of `main` with a new scratch database (every migration and demo seed). Each failure was run again on `780ce46`, the commit before the aquaculture merge: **all fail the same way there, so the merge added none.**

| Part | Result |
|---|---|
| Server tests, all including the simulator end-to-end test | 1,430 run, **1,426 passed**, 4 did not, none skipped |
| Web type check, tests, build | passed; 280 of 280 tests |
| Phone analyze and tests | 201 passed, 1 failed; 1 analyze note |

| Old failure | Cause |
|---|---|
| `crop_treatment_test.dart`, held zone case (phone) | fixed: migrated import to `package:material_ui/material_ui.dart`; `flutter analyze` clean, 6/6 tests pass |

`ContractTest` passed (4 of 4). Commit `764610c` (team scopes) landed during the run and is **not** covered.

**Never tried so far:** a real phone, a real sensor or tracker, a real MQTT broker, S3 photo storage, a NASA key for hot spots, and most signed-in web pages in a browser with real data.

**Phase 3 PR 1 DB Verification Sweep (28 December 2026, `feat/p3-db-sweep`)**

Run against an isolated fresh PostGIS 16-3.4 container (`bumi-pg-p3`, port `55478`, all 86 migrations `001`–`054`, `056`–`086` + demo seeds applied cleanly, `BUMI_IT_DB_URL` with `?stringtype=unspecified`, `BUMI_IT_SEEDED=1`).

| Suite / Area | Classes | Run | Failed | Errors | Skipped |
|---|---|---:|---:|---:|---:|
| H2–H6 (`060`–`070`) | `TransfersApiTest` (3), `HealthAuditApiTest` (3), `PlantationApiTest` (2), `HorticultureApiTest` (2), `FinanceApiTest` (4), `PostProductionApiTest` (2), `PostProductionMathTest` (3), `CommerceApiTest` (4), `CommerceMathTest` (6) | 29 | 0 | 0 | 0 |
| Vaccination (`039`) & Movement Trips (`056`) | `VaccinationSchemaTest` (5), `LivestockApiTest` (22), `CoreOpsApiTest` (8), `ComplianceLocksTest` (14) | 49 | 0 | 0 | 0 |
| Core contracts & jobs | `ContractTest` (4), `OpenApiTest` (3), `EnumParityTest` (2), `SeedSmokeTest` (5), `JobQueueTest` (8) | 22 | 0 | 0 | 0 |
| **Total** | **18 test classes** | **100** | **0** | **0** | **0** |

Fixes made during the sweep:
- `PostProductionApiTest.java`: inserted `(id)` only into `auth.users` (matching all other DB tests, since adding `email` to `scripts/scratch-db.sh` triggers the full GoTrue branch in `001_v1_dev_seed.sql`).
- `LivestockService.java` (real bug): `requireNotAway()` was running on `purchase` and positive `adjustment` events, blocking adding heads to an empty herd with `409 Conflict`. Restricted the check to `cull` and negative `adjustment`.
- `ComplianceLocksTest`, `CoreOpsApiTest`, `LivestockApiTest`: updated pre-`056` assertions that posted direct `sale` or `live_animal` output events without a movement trip (keeping the `056` sale-trip guard intact).

---

<a id="s-4"></a>

## 4. Todo List & Recommendations

Most pressing first. Finished items move to §2 with an explanation and leave this list.
**Size:** `S` up to a day · `M` some days · `L` a week or more. Codes such as `S1` point to [§3.3](#s-3-3). 💡 marks an idea that nobody has approved yet. Which plan file belongs to which item, and the proposed build order: [plan index](docs/superpowers/plans/README.md).

<a id="s-4-1"></a>

### 🔴 4.1 Now: before 1 January 2027

Migration `053` (the `water_balance@1` pin, unconfirmed labels and hardening, [§2.97](#s-2-97)) is in `main`. Apply it to every live database before 2027-01-01 00:00 farm time.

- [ ] **Agronomist review of `flora.npk@1` placeholder defaults** `S`: confirm mineralization, P/K availability, `k_leach`, uptake rates and deficit thresholds in `032_flora_npk_balance.sql`. *Needs a person: agronomist.*
- [ ] 💡 **Optional zone field on block nutrient ledger** `M`: let `block_nutrient_entries` / transfers target one zone when fertilizer is not spread across the whole block.
- [ ] 💡 **P/K unit label on season nutrient plans** `S`: `block_nutrient_plans` targets currently carry no `pk_unit` and `NutrientBalanceService` sums mixed units without conversion.

<a id="s-4-2"></a>

### 🟠 4.2 Before a real customer

**Security**

Items S4 to S7, S10 and the fingerprint unlock have one plan: [Security before a customer](docs/superpowers/plans/2026-12-26-security-before-customer.md) (Tasks 1–6 done; Task 7 open).

- [ ] **Run requests under `bumi_api` by default** `M` (S4, Task 7): first set `BUMI_DB_RLS_ROLE=bumi_api` on a real database, open every web page and do one phone sync, then change the default.
- [ ] **Keep the phone database out of iOS backup** `S` (S8 leftover): set the "do not back up" flag on `bumi_agropastura.db`, and build SQLCipher on iOS once the `Podfile` exists.
- [ ] 💡 **Two-step sign-in for owners and managers** `M`.
- [ ] 💡 **Dependency and secret scanning** `S` in the CI pipeline.

**Phone**

The offline and freshness items are built ([§2.105](#s-2-105)); testing on real phones is still open. Plan: [Phone safety](docs/superpowers/plans/2026-12-26-phone-safety.md).

- [ ] **Test on a real Android and iPhone** `M`: camera, GPS, offline unlock, sync after signal returns.

**Running it**
- [ ] **CI pipeline** `M`: build and test server, web and phone on every push.
- [ ] **Deployment kit** `M`: container files, sample settings, step-by-step guide, migration order.
- [ ] **Backups and a restore drill** `M` for the database and photos.
- [ ] **Monitoring** `M` (R8): health page, job backlog, failed jobs, sensor delay, error alerts.
- [ ] **Run the full phone tests** `S` on Flutter 3.47 or newer. The build computer has 3.44.
- [ ] **End-to-end tests** `L` for the main daily flows on web and phone.
- [ ] **Data retention rule** `M` (R3): keep full sensor detail for some months, then summaries only. Positions add about 10,000 rows a day for six trackers.
- [ ] **Stuck map jobs** `S` (R2): count the attempt in its own transaction.
- [ ] **Licences for real use** `S`: Open-Meteo's free plan is non-commercial; check the terms of Esri's satellite pictures.

**Manual Field Test Checklist (For You After PR 2 Merges — §4.2)**

Printable checklist and run log: [docs/manual-field-test-checklist.md](docs/manual-field-test-checklist.md).

Since the agent can't test on a physical phone, run this quick 10-minute smoke pass once PR 2 is on `main`:

- **Browser (Web):** Sign in as owner, toggle a module, open Audit Log, check a Zone's Salinity/Line results + TraceDrawer, dispatch a Fertilizer batch, and confirm the lazy-loaded pages and Error Boundary behave cleanly.
- **Physical Android/iOS (Offline Field Test):** Put the phone in Airplane Mode, log one Aquaculture water reading (leaving oxygen blank and typing 0 for NH₃) + one Field report/photo, turn signal back on, confirm sync succeeds with zero duplicates, and verify both records appear on the Web screen.

<a id="s-4-3"></a>

### 🏗️ 4.3 Finish what is in progress

- [ ] **Vaccination: try it for real** `M` ([§2.72](#s-2-72)): database tests pass. Still left: open the web and phone screens in both languages with real data, and write tests for the parts the current ones do not cover.
- [ ] **Movement trips: browser/phone checks and extras** `S` ([§2.99](#s-2-99)): database tests pass. Still left: test leave/arrive/came-back and print in browser and phone, update `mobile/test/ops_test.dart`. Ideas: buyer and price on a sale trip, expiry warning days before a certificate ends, QR code on the printed list opening the trip.
- [ ] **Vaccination: vet check** `S`: a vet confirms or corrects the PMK and LSD drafts, and the "mother unknown" rule. *Needs a person: vet.*
- [ ] 💡 **Vaccination comforts** `S`: "select all" in the due list, correct a voided shot without a second herd event, edit and resend a refused shot on the phone, name an animal that has left since the shot on the phone (needs a leaving date from the server), use the farm's time zone on the phone, mark the phone list as old when a refresh fails after sending.
- [ ] 💡 **Vaccine stock** `M`: draw doses from inventory when a shot is recorded, and show how many doses the next 30 days need.
- [ ] **Check the ration feature** `S` ([§2.71](#s-2-71)): phone tests, and a try of the Herds and Pens screens in a browser with real data.
- [ ] 💡 **Biogas energy value** `M`: price per m³ and kWh by date, monthly savings, optional credit to batch cost.
- [ ] 💡 **Low-gas alert** `S`: alert when daily gas falls well below a digester's own recent average.
- [ ] 💡 **Manure per head per day** `S`: compare collected manure by pen against head count to spot missed collections.
- [ ] 💡 **Gas meter IoT device type** `M`: ingest biogas meter readings automatically.
- [ ] 💡 **Direct manure/digestate spreading** `M`: apply raw manure or digestate directly onto a block with nutrient credit.
- [ ] 💡 **QR label per manure lot** `S`: print/scan labels for traceability.

**Feeding, phase 2** ([§2.92](#s-2-92) to [§2.95](#s-2-95) are built; the [plan](docs/superpowers/plans/2026-12-26-feeding-and-species-profiles.md) lists the remaining work)


- [ ] **Later, phase 2** `L`: feed nutrient values, automatic quality hold on home-grown feed, `fauna.ration@2` on dry matter, feed mixing on top of processing runs.

*Set aside on purpose:* stacked crops in one zone, a parent field on herds (trace links do this), pasture biomass limits, and partner farms (these will use the H5 contacts).

**Fire watch** ([plan](docs/superpowers/plans/2026-12-26-fire-watch-follow-ups.md), in build order)
- [ ] **1. Real-world check** (task 3; tests and D10 are done, see [§2.59](#s-2-59)): one real FIRMS fetch with a key, one offline patrol walked on an Android phone. *Needs a person: FIRMS key, Android phone.*
- [ ] **3. Push on smoke and nearby hot spots** (code done: server tasks 5–6 and phone task 7, Android `debug`/`profile` `google-services.json` still made for the old ID, so it must be replaced for `com.bumi.agropastura.dev`, see [§2.59](#s-2-59)). *Needs a person:* add `src/release/google-services.json` (`bumi.agropastura.prd`) for release builds, set `BUMI_FCM_PROJECT` / `BUMI_FCM_CREDENTIALS` on the server, then check on real phones (app closed, screen locked) that a smoke stop from phone A reaches phone B in under a minute after sync, and write down the time. Later: iOS (APNs key, `GoogleService-Info.plist`).
- [ ] **5. Fire weather class limits & BMKG check** (code done: tasks 10 and 11 step 1, see [§2.59](#s-2-59)): confirm Indonesian low-to-extreme class limits and compare one farm against BMKG's public FWI map. *Needs a person: agronomist or BMKG source.*
- [ ] 💡 **Missed-point reminder** to the supervisor in the late afternoon; needs step 3 live on phones.
- [ ] 💡 **QR/NFC checkpoint proof** for fixed patrol points under dense canopy where GPS accuracy is weak.
- [ ] 💡 **CSV export of daily FWI history** on the Fire watch page so agronomists can compare values directly with BMKG records.

<a id="s-4-4"></a>

### 🧭 4.4 Start without SQL: setup and administration

Built in four slices: **A** setup wizard and getting-started list (done in `main`, [§2.78](#s-2-78)), **B** team page, display names and module switches (after S2 is closed), **C** audit log, calculation settings and company profiles, **D** the rest.

- [ ] **Team page** `L`: invite by email or phone number, set role, farms, switch modules, block a lost phone (folds in the existing 12-scope editor — `all` + 11 domain tokens — already on the Setup page; see **Master data, access & care encyclopedia** #3 in [§4.11](#s-4-11)).
- [ ] **Module switches that work** `M`: hide pages that a role or company cannot use (W3), and give the two idle switches (`water_iot`, `health_biosecurity`) an effect (see [§4.11](#s-4-11) #1–2).
- [ ] **Calculation settings page** `M`: managers change thresholds with a start date instead of SQL, including how to correct a setting from its own start date (see [§4.11](#s-4-11) #6).
- [ ] **Company profiles** `M`: copy a global crop or soil template into an own version and publish it (see [§4.11](#s-4-11) #7).
- [ ] **Phone sign-in by SMS code** `M` for field crews.
- [ ] **Display name editing** `S`.
- [ ] 💡 **Bulk import from Excel** `M` for animals, stock and equipment, with a preview before saving.
- [ ] 💡 **Demo farm button** `S`: a safe practice farm for training.
- [ ] 💡 **Edit and retire blocks, zones and lines** `M`: correct a typing mistake without SQL; the wizard only adds.
- [ ] 💡 **Planned crops that begin by themselves** `S`: nothing turns a `planned` batch into an `active` one today, so the wizard refuses future dates.

<a id="s-4-5"></a>

### 🖥️ 4.5 Web


- [ ] **Accessibility pass** `M` (W4): focus stays in dialogs, page language follows the choice, larger text and contrast checks, confirm before releasing holds.
- [ ] **Faster first load** `S` (W5 leftover): route lazy-loading (`React.lazy` + `<Suspense>`) done in Phase 3 PR 2 (-526.17 kB main JS chunk). Remaining: one overview request for Today (R6).
- [ ] **Words instead of codes** `S` (W7).
- [ ] **Trace drawer everywhere** `S`: open it from alert cards and the map, and translate step names.
- [ ] **Devices polish** `S`: loading state, live "last seen", correct text for a time in the future; a larger battery chart; the history of each device's places, including cancelled moves.
- [ ] **Tracker setup** `S`: attach a collar or tractor tracker from the Devices page.
- [ ] **History for farm-level alerts** `S`: past paddock exits, not only open ones.
- [ ] **Condensation and sensor bias charts** `M`, linked from the alert.
- [ ] **Compliance page** `M`: held harvests and affected herd events in one list, with export; conflicts also on the herd card.
- [ ] **Split `FarmMapView.tsx`** `M` (W6).
- [ ] **Stacked cards for wide tables on phones** `M`: turn wide tables into stacked cards below 640 px instead of horizontal scrolling.
- [ ] **Own farm photos** `S`: replace the placeholders, starting with napier grass, palm fruit bunches, the pump house and the cold room.
- [ ] 💡 **Calendar page** `M`: work, irrigation, harvest rounds, vaccinations, service and births on one month view.
- [ ] 💡 **Create from quick search** `S`: Ctrl+K also starts a work order, reading or stock issue.
- [ ] 💡 **Saved views** `S`: keep filters and share them by link.
- [ ] 💡 **Wallboard mode** `S`: large, self-refreshing Today for an office screen.
- [ ] 💡 **"Why am I seeing this?"** `S` on each alert: cause, evidence and usual next step in plain words.

<a id="s-4-6"></a>

### 📱 4.6 Phone

- [ ] **Water card per zone** `M`: last soil water, advised millimetres and minutes, with its date.
- [ ] **Still missing today** `S`: zones without a reading and herds without feeding.
- [ ] **Drafts** `M` that survive the camera or a closed app, and a "sent today" list with server confirmation.
- [ ] **Prefill** `S` zone and work order from the current task.
- [ ] **Alert detail page** `M` with map, history, names and "create a task".
- [ ] **Supervisor tools** `M`: create and assign work orders, soil test, line and power forms.
- [ ] **Resend stock usage by itself** `S` (M8).
- [ ] **Material and transfer requests** `M`; needs a server route.
- [ ] **Push messages** `M` for alerts, including a cow leaving its paddock. *Needs a Firebase or Apple project.*
- [ ] **Offline background map** `L`: packs per farm and vector tiles for large farms.
- [ ] **Alerts and work orders as pins on the map** `S`.
- [ ] 💡 **Write NFC tags from phone** `S`: let supervisors program blank NDEF NFC tags with `bumi://v1/{type}/{id}` directly from the app without a third-party NFC writer.
- [ ] **Photo viewer, report list and report detail** `M`; choice answers in both languages.
- [ ] **Device health and farm comparison** `M`, compact.
- [ ] **Matching fonts** `S`: bundle Plus Jakarta Sans and Fraunces.
- [ ] **Small text** `S`: nothing below 12 px.
- [ ] **Quiet the tap warning** `S` in `work_screens_widget_test.dart`.
- [ ] 💡 **Repeat last entry** `S`: yesterday's feed or reading in one tap.
- [ ] 💡 **Voice notes** `M` on reports and work orders.
- [ ] 💡 **One-hand crew mode** `M`: very large buttons and icons, few words, for gloves and sunlight.
- [ ] 💡 **Shared phone mode** `M`: several crew members on one phone, each with an own PIN and queue. Needs queue ownership first.
- [ ] 💡 **Read an ear tag with the camera or an RFID reader** `L`.

<a id="s-4-7"></a>

### 🔬 4.7 Calculations

- [ ] **Run the yield forecast by itself** `S`: `flora.yield` works on planting batches, and nothing queues it when a water balance changes. Queue it for the batches of that zone.

- [ ] **Run the tests on the block nutrient work** `S` ([§2.74](#s-2-74)): nothing ran after the review fixes and the P/K label. Also try the web screens in a browser.
- [ ] **Confirm the P/K unit of older entries and batches** `S`, and stop the balance adding element to oxide.
- [ ] **Small review findings** `S` ([§2.74](#s-2-74)): retry of an entry may error, future policy versions are not listed, a tiny shortfall shows as 0, plan list slows with many plans.
- [ ] **Purchased fertilizer from stock issues** `M` and **crop removal from harvest weight** `M`, instead of typing them.
- [ ] **Agronomist, vet and engineer review** `M`: every placeholder in `015`, `021` to `023` and `031`, and the fertilizer limits. Poultry and pigs need their own heat index.
- [ ] **Pen heat follow-ups** `S`: close or flag a heat alert when its sensor is removed; warn the day before from the forecast.
- [ ] **Compliance follow-ups** `M`: hold the stock of a held harvest; take waiting days from the product list.
- [ ] **Skip unchanged runs** `S`: yesterday's dew point is stored again all day, and incomplete results on every pass.
- [ ] **Weather** `M`: a block's own rain gauge wins over the import; import minimum temperature and humidity; fill missed days after an outage or for a new zone.
- [ ] 💡 **Forecast check** `M`: compare last week's forecast and advice with what happened, and show how far off they were.

<a id="s-4-8"></a>

### 🗄️ 4.8 Server and data

- [ ] **Pages for long lists** `M` (R4) and **fewer queries** `M` (R6).
- [ ] **Total row counts for paged list endpoints** `S`: return totals alongside alerts, snapshots, and movements so users know exact remaining counts without altering mobile array compatibility.
- [ ] **Server-side alert text search** `S`: search translated/stored alert messages and zone names on the server so search covers unloaded pages.
- [ ] **Send refusal reasons to clients** `S` (R5), with a code so both languages can show it.
- [ ] **Drop the extra index** `S` (R7): `idx_telemetry_readings_received`.
- [ ] **One water network model** `L` ([§3.5](#s-3-5)), and editing of nodes and edges from the web.
- [ ] **Events screen** `M`: failed events with a retry button, and the first business use (a lot for each harvest).
- [ ] **A hold and its consumer must match** `S`: an issue on a hold may name another consumer today.
- [ ] **Store one spelling of each unit** `S` in sensor data.
- [ ] **Photo storage follow-ups** `S`: correct error codes when S3 fails, one transaction for photo and work order, refuse retired equipment as a target.
- [ ] **Late sensor data tuning** `S`: skip the walk on a new install; test the "latest 2 minutes" case.
- [ ] **MQTT bridge** `M`: try a real broker, carry GPS positions, do not let one device hold up the rest.
- [ ] **Simulator polish** `M`: keep tank, soil and battery levels after a restart; soil settings per zone; correct average for wind direction; no egg noise at night; quieter warnings for pens and cold rooms.
- [ ] **Check trackers end to end** `S`: run the simulator with `--escape=SIM-COL-01`; expect one paddock alert that opens and closes.
- [ ] **Camera detection** `L` (simulator part 4): fake results first (animal count, disease, pests), a real model later.
- [ ] 💡 **API access for partners** `M`: read-only keys per company with limits and a log.

<a id="s-4-9"></a>

### 🗺️ 4.9 Map

- [ ] **Show what is already stored** `S`: hierarchy, assets, terrain and satellite history.
- [ ] **Comparison over time** `M`: each farm's figures per week or season, with CSV.
- [ ] **Faster comparison** `M`: one query instead of a full calculation per farm, so more than 25 farms fit.
- [ ] **More in the digital twin** `L`: livestock, stock, work orders and cost.
- [ ] **Large raster files** `L`: a separate worker for full satellite scenes and elevation models.
- [ ] 💡 **Automatic satellite pictures** `L`: fetch new Sentinel-2 scenes and point out zones that changed most.

**Aquaculture, phases 3 and 4** ([§2.98](#s-2-98), [plan](docs/superpowers/plans/2026-12-27-aquaculture-next-phases.md); one pull request per task)

- [ ] **Phase 2 smoke test** `S`: combined web and phone manual smoke test of the daily-use screens ([§2.98](#s-2-98)).

*Phase 3, stock, lots and cost:*

*(All Phase 3 tasks complete.)*

*Phase 4, sensors and advice:*

*(All Phase 4 tasks complete — placeholder tables pending technician sign-off.)*
- [ ] 💡 **Pond preparation and water exchange log** `S`.
- [ ] 💡 **Fish health records** `M` in the health module.

<a id="s-4-10"></a>

### 📈 4.10 Business roadmap (H2 to H6)

[Approved plan](docs/superpowers/plans/2026-12-26-business-horizons-roadmap.md): 20 slices, cost and margin only, no general ledger. All 20 slices are merged into `main` (details in [§2.1](#s-2-1), [§2.78](#s-2-78) and [§2.79](#s-2-79) to [§2.91](#s-2-91)). Database tests and `openapi.json` pass (28 December 2026); screens are not tried in a browser.

<a id="s-4-11"></a>

### 💡 4.11 New ideas

Nobody has scheduled these. Check any outside data source or regulation before building.

**Master data, access & care encyclopedia**

Wave 1–2 is built ([§2.101](#s-2-101) to [§2.104](#s-2-104)). `078`–`080` remain reserved for Aquaculture Phases 3–4 ([§4.9](#s-4-9)). Remaining follow-ups: expert sign-off on `PLACEHOLDER` seeds and config values, and populating safe water-quality limits for the 4 Tier 2 aquaculture profiles.

**Oil palm**
- [ ] **Two tickets for one trip** `M`: allow split weighings when one load goes across two mill tickets.
- [ ] **Freight and tax on a trip** `M`: optional transport cost and withholding tax deductions alongside grading cuts.
- [ ] **Compare mills by cut % and price** `S`: aggregate average grading cut % and net effective price per mill over a date range.
- [ ] **Match mill payments received** `M`: record bank settlement amounts against expected delivery amounts to flag short-pays (management record only, no payment processing).
- [ ] **Export deliveries to CSV** `S`: download the filtered Payment table as CSV with Indonesian/English headers.
- [ ] **Harvest thresholds per organization** `S`: resolve `harvest.trip` and `harvest.block` placeholder limits via org config versions.
- [ ] 💡 **Link block palm count to the plantation ledger** `S`: `blocks.palm_count` is typed by hand; derive it from `plantation_palm_counts` when stands exist, and let the screen clear it.
- [ ] **Stale bunch weight sample reminder** `S`: flag blocks whose latest `bunch_weights` sample is outdated.
- [ ] **Field review of placeholder harvest thresholds & real-ticket check** `S`: validate the 3% / 10% gap, 24 h ticket delay, 2-day uncollected limits, and 3–5 real mill tickets from every mill used.

**Company Analytics (`H6`)**
- [ ] **Saved what-if scenario presets** `S`: allow managers to store and compare named scenarios (e.g., drought, fertilizer spike) in localStorage or a small table.
- [ ] **Preventive maintenance reminders from machine risk** `S`: surface high-risk machines on the Supervisor Morning Round screen to schedule work orders earlier.

**Commerce (`commerce_b2b`)**
- [ ] **Contract & quote create forms in UI** `S`: add inline creation forms for contracts/quotes and multi-line order builder in `CommercePanel`.
- [ ] **Weighbridge link pickers** `S`: dropdown selectors to link `truck_loads`, `mill_tickets`, and active `trace_lots` (instead of pasting lot UUID).
- [ ] **Overdue harvest round alert** `S`, using the rotation already calculated.
- [ ] **Peat water table** `M`: readings per block with limits.
- [ ] 💡 **Harvest round planner** `M`: next blocks to cut, crew and trucks needed, from rotation and crop forecast.
- [ ] 💡 **Ripeness check by photo** `L`: help the crew grade bunches, advice only.

**Business, commercial & supply chain**
- [ ] **Commodity price board (via Maitre D + manual fallback)** `M`: consume official Indonesian reference prices (Kemendag SP2KP, KKP fish prices, optional Bapanas producer prices) from Maitre D into an append-only reference table, paired with manual entry for provincial Disbun TBS/FFB and local buyer quotes; tag by `market_level` (`producer` | `wholesale` | `retail`), show read-only benchmarks on Margin, Quotes, Harvest, and Aquaculture screens, and add manager price-threshold alerts (reference-only; never revalues posted stock, transfers, or invoices).
- [ ] **Contract farming (*inti–plasma* / *kemitraan*)** `L`: support partner-operated blocks, herds, and ponds (`ownership_mode`, `partner_id` linked to `com_counterparties`), tracking input advances (*saprodi*, DOC, feed) and netting them against harvest/output settlements as management records. This one item covers both ***inti–plasma* contract farming** (input advances netted against the harvest buyback) and **livestock caretaking (*titip ternak* / *gaduhan*)** (profit or offspring split after deducting feed and veterinary advances), strictly as management records with zero payment execution.
- [ ] **Procurement & supplier scoring (PR → PO → GRN)** `L`: extend purchase requests (`Stock, work and people`) with advisory draft PRs from low stock/feed runway, purchase orders, Goods Receipt Notes (GRN) with quantity/quality variance checks, and supplier lead-time/rejection scorecards.
- [ ] **Agrifinance & parametric insurance dossiers** `M`: read-only, tamper-evident export packs (yield history, head-count ledger, weather/drought history, margin summary) for KUR/bank underwriting or parametric weather claims (export records only; no banking, lending, or payment execution).
- [ ] **Land tenure, leases & legal documents** `M`: extend `Document store` (`Rules and audits`) with HGU/SHM/lease parcel boundaries and land-lease cost allocation across blocks and estates.

**Scientific & biological depth**
- [ ] **Cold chain & carcass physics (F6)** `L`: activate `product_profiles` with `meat.carcass@1` (live weight → HCW → CCW → saleable yield with mass-balance check) and `cold.heat_load@1` / `cold.storage@1` / `cold.unit_cost@1` (compounding shrink, Mean Kinetic Temperature, remaining shelf-life %, mass-day cost allocation).
- [ ] **Extended flora agronomy (F4)** `L`: add `flora.gdd@1` (Growing Degree Days), `flora.vpd@1` (Vapor Pressure Deficit for greenhouses/polyhouses), `flora.disease@1` (leaf-wetness fungal risk), and FAO-33 `flora.yield@1` (water-stress yield impact).
- [ ] **Shared-space & polyculture cost allocation** `M`: explicit input and cost-splitting rules (`slot_share_pct` or biomass share) for co-located systems such as cattle grazing under oil palm (silvopasture), *mina padi*, and polyculture ponds (e.g., shrimp + bandeng).
- [ ] **Self-calibrating profile suggestions** `M`: when actual weighbridge, harvest, or slaughter outcomes (or soil probes) persistently diverge from model predictions, prompt managers with an advisory diff to mint a new immutable `*_profile_version` (human confirmation required; never mutates old versions).

**Compliance, certification & sustainability**
- [ ] **Certification audit packs (ISPO / RSPO / IndoGAP / Halal / NKV)** `M`: bundle existing immutable lot genealogy, PHI/withdrawal logs, vaccination history, attendance, and CoAs into structured auditor-ready exports with completeness checklists (extending `Rules and audits`).
- [ ] **Carbon, methane & circularity ledger** `M`: turn existing biogas production meters, manure-to-fertilizer nutrient credits, and synthetic-fertilizer offsets into estate emissions-intensity and circularity reports.

**Ecosystem & external integrations**
- [ ] **Direct Indonesian accounting connectors** `M`: extend `domain_events_outbox` beyond plain CSV batches to push idempotent journal, invoice, and cost summaries directly to Accurate Online, Mekari Jurnal, or Odoo (management & accounting export only; no payment execution).
- [ ] **Advisory computer-vision ingestion hook** `M`: standardized endpoint for external cameras or drones (barn head count, leaf disease, and FFB ripeness/bunch count) landing detections as confidence-tagged draft observations requiring human confirmation (advisory only).
- [ ] **WhatsApp / Telegram manager digest & alert bot** `M`: extend `WhatsApp messages` (`Messages and insight`) with Telegram support, daily morning-round digests (critical alerts, water deficits, fire-watch hits, missing readings), and interactive priority checks or alert acknowledgements from chat.

**Biological catalog (Tier 2 — approved future profiles, add as `*_profile_versions` data later)**
- [ ] **Crop plantation (Tier 2), remaining** `M`: Orange (Citrus), Durian, Avocado, Pineapple, Mango, Ginger and Turmeric, Black Pepper (excludes Wheat, tracked only as post-production raw material). Built in `086`: Paddy Rice, Rubber, Cocoa, Coffee, Coconut, Cassava, Chili, Shallot, Banana.
- [ ] **Horticulture & hydroponics (Tier 2)** `S`: Grapes, Strawberry, and expanded Hydroponic Fruits & Veggies.
- [ ] **Livestock (Tier 2), remaining** `M`: Bees (*Trigona* / Honeybees with `tracking_unit = 'colony'`, `uses_feed = false`). Duck, Quail and Pig are built in `086`; the Pig rule (opt-in only, off for Halal estates) still needs a check.
- [ ] **Aquaculture opt-in (Tier 2), remaining** `S`: Eel (*Sidat* / *Belut*), Oyster. Nila, Gurame, Patin and Ikan Mas are built in `086` with empty limits.
- [ ] **Bioconversion & substrate (`bioconversion_substrate`, Phase 3)** `L`: Maggot (BSF — organic waste → QA-gated protein feed lot for poultry/fish + frass) and Mushrooms (*Jamur Tiram* / *Merang*). (Luwak and Crocodile remain permanently out of scope.)

**Rules and audits**
- [ ] **Spraying and fertilizing records** `M` for ISPO and RSPO: product, dose, protective equipment, re-entry and waiting days.
- [ ] 💡 **Evidence folder** `M`: one download per audit with records, photos, maps and who signed.
- [ ] 💡 **Origin statement per lot** `L`: plot borders and harvest dates for buyers who ask for proof of origin.
- [ ] 💡 **Document store** `M`: land papers, permits and certificates with expiry reminders.
- [ ] 💡 **Safety and incident reports** `M`: accidents, near misses, protective equipment checks.

**Stock, work and people**
- [ ] **Low-stock limits** `S` with a tile on Today and a reorder list.
- [ ] 💡 **Purchase requests and goods receipt** `M`: ask, approve, receive with photo.
- [ ] 💡 **Stock count** `M`: count by phone, compare, correct with a reason.
- [ ] 💡 **Repeating work** `M`: templates that create work orders on a schedule, or from an alert.
- [ ] 💡 **Handover note between shifts** `S`.

**Animals**
- [ ] 💡 **Register births that were only counted** `S`: a birth recorded without tagged offspring leaves its mating open on the breeding calendar until the dates age out; link a birth to its mating to close it.
- [ ] 💡 **Milk and egg curves** `M` per herd, with a warning on a sudden drop.
- [ ] 💡 **Sale planner** `M`: when each animal reaches its target weight, reusing the Qurban projection.
- [ ] 💡 **Paddock rest days and grass left** `M`.

**Messages and insight**
- [ ] **WhatsApp messages** `M`: daily summary and critical alerts in Bahasa Indonesia.
- [ ] **Reports by schedule** `M`: water per zone, data gaps and calculation audit as CSV or PDF by email.
- [ ] 💡 **Weekly digest for owners** `S`: five figures, what changed, what is late.
- [ ] 💡 **Data quality score** `M` per farm: missing readings, silent sensors, late entries.
- [ ] 💡 **Water and energy use** `M`: litres and kWh per hectare and tonne, against last season.
- [ ] 💡 **Ask your farm** `L`: questions in plain words, answered only from stored records with links to them. Optional, never needed for daily work.
- [ ] 💡 **Label sheet sizes** `S` for common sticker paper.

**💡 Field operations & estate intelligence**
- [ ] 💡 **Biosecurity gate & visitor log** `M`: gives the idle `health_biosecurity` switch a purpose (see `Module switches that work`, [§4.4](#s-4-4)) with an append-only gate log: offline mobile and QR check-in for feed trucks, buyers and visitors, recording vehicle plate, wheel-dip/disinfection check and last farm visited, to reduce PMK/ASF/WSSV outbreak risk. Operational log only, non-diagnostic.
- [ ] 💡 **90-day pre-season input & demand forecaster (Agri-MRP lite)** `M`: project 90–180 days of fertilizer, feed, vaccine dose and seedling/fingerling demand from active and planned batches, herds and cohorts, using pinned `*_profile_versions` against warehouse stock to flag procurement gaps early (could feed `Procurement & supplier scoring` in [§4.10](#s-4-10)).
- [ ] 💡 **Weather-window spray & fertilizer advisory** `S`: use the existing 7-day Open-Meteo forecast (rain, wind, temperature, humidity) to show advisory badges on Today, Crops and Fertilizer (*Good spray window*, *High wind drift risk*, *Rain wash-off risk*); no new migration. The stored forecast is daily, so a *within 6 h* wash-off warning would additionally need hourly forecast data.
- [ ] 💡 **Single-page Asset Passport (block, animal or pond)** `M`: one read-only drawer opened from a QR or ear-tag scan, showing chronological lineage, yield or average daily gain, active withdrawal and QA holds, cost rollup and trace lots in one place.
- [ ] 💡 **1-click WhatsApp-ready Morning Briefing** `S`: combine `shift_handovers`, critical alerts, unsettled feedings, overdue work orders and pending irrigation plans on Today, with a *"Copy for WhatsApp (EN/ID)"* button and a printable A4 view. No external API keys, unlike the sending options under `WhatsApp messages`.
- [ ] 💡 **Automatic cycle post-mortem scorecard** `M`: when a crop batch, flock or aquaculture cohort closes (`harvested`), generate a read-only scorecard comparing planned and actual duration, survival or yield, FCR, cost per kg and the top 3 alerts, to guide next-cycle `*_profile_versions` tuning (complements `Self-calibrating profile suggestions`).

**💡 Worker mastery & offline field coaching (mobile)**
- [ ] 💡 **"Common mistakes" tips on work-order checklists** `S`: an optional one-line *"Watch out for…"* hint per checklist step, turning daily work orders into repetition training.
- [ ] 💡 **Sync drill completion badges to Web for supervisor visibility** `S`: optional sync of local Field Drill skill badges to the backend so supervisors can view team completion on Web.
