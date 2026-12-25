# Bumi Agropastura: scientific calculation layer and IoT integration

Date: 2026-12-18. Status: draft, waiting for approval. Companion to `2026-12-18-bumi-agropastura-concept-design.md`.
Imaginary project: every open choice was delegated to the builder and is marked **(call)**. Places where this document
deliberately departs from the formulas as originally specified are marked **(correction)** with the reason.

## 1. Intent

**The main focus of Bumi Agropastura is the scientific formula path and IoT integration.** ERP modules exist to feed
and use these calculations, not the other way round.

One deterministic, versioned calculation layer covers water and irrigation, flora, fauna, meat and carcass, cold
storage, telemetry and hydraulics, and circular operations. Each formula family is a pluggable module that reads
resolved inputs, writes a step-by-step trace, emits flags and returns results. It never mutates history, never writes a
ledger, and never commands equipment.

There are **no physical IoT devices yet**. The IoT layer is built device-agnostic and is driven by a **device
simulator** through the same ingestion path real devices will use later (section 11).

## 2. Rules every calculation module follows

1. **Pure engine.** `CalculationEngine` and modules have no DB, clock, network or randomness. A service resolves inputs
   (with provenance and quality) and persists results. Same inputs + same versions = identical output and trace.
2. **Versioned modules.** A module is `key@version` (e.g. `water_balance@2`). A formula change is a new version, never an
   edit. The version that applies to a date comes from `calc_config_versions.effective_from` **(call)**, so a re-run of
   an old date uses the version that was in force then.
3. **Versioned parameters.** Coefficients and thresholds live in immutable profile versions (crop, soil, species,
   product, cold room, device type, irrigation line, calc config). Nothing is keyed on a crop or species name in code.
4. **Missing stays missing.** A required input that is null or `missing` makes the run `incomplete`; later steps are
   traced as skipped. A missing optional input skips only the steps that need it. No 0, NaN or Infinity is ever
   produced; a would-be divide by zero is a validation failure.
5. **Explicit fallbacks.** Any fallback (Penman-Monteith -> Hargreaves, dual Kc -> single Kc) is traced, sets a flag and
   lowers result quality to `estimated`.
6. **Three-way quantities.** Planned vs actual vs effective (irrigation), predicted vs actual vs accepted (carcass,
   dispatch), ordered vs dispatched vs accepted (sales).
7. **Append-only results.** Runs have `idempotency_key` and `supersedes_run_id`. `is_latest_accepted` is unique per
   **(module_key, subject, period)**, not per module version **(call)**, so there is one current value per zone-day.
   Incomplete or failed runs never take the flag.
8. **Flags -> alerts** through the existing lifecycle (one live alert per subject + code, `OPEN -> ACKNOWLEDGED ->
   RESOLVED`, system reopen on escalation, auto-resolve only by an accepted run, every transition audited).
9. **Units.** `mm`, `°C`, `m²`, `L/min`, `kg`, `kWh`, plus `kPa`, `kg/ha`, `dS/m`, `mg/L`, `W`, `h`, `%`.
   Every trace input and output carries its unit.

## 3. Trace format v2 **(call)**

Each step produces exactly **one** output value.

```json
{ "seq": 6, "step": "crop_et", "formula": "ET_c = ET0 * (Ks * Kcb_adj + Ke)",
  "inputs": { "ET0":     {"value": 5.1,  "unit": "mm", "source": "weather_api", "quality": "imported"},
              "Ks":      {"value": 1.0,  "unit": "-"},
              "Kcb_adj": {"value": 1.166,"unit": "-"},
              "Ke":      {"value": 0.05, "unit": "-"} },
  "flagsApplied": ["HEAT_STRESS"], "outputValue": 6.202, "unit": "mm", "note": "" }
```

Skipped steps have `outputValue: null` and a `note` starting `skipped:`. v1 traces (`outputs` map) remain readable.

## 4. Runs, results, cascades

**Generic model (M0 schema change):** `calculation_runs` gains `subject_type` (`zone | batch | herd | lot | cold_room |
device | irrigation_line | pump | farm`), `subject_id`, `module_key`, `module_version`. New `calculation_results`
(period, acceptance status, `is_latest_accepted`, outputs, flags, completeness, trace).
`water_balance_snapshots` stays as the water module's typed result table.

**Cadence:** daily per farm timezone (water, flora, rations); hourly windows (cold storage, telemetry health);
on event (carcass, heat load when a room spec or its load changes).

**Late data cascades forward (call).** A job queue holds `(module_key, subject, period)` with a dedupe key.
- A late or corrected input re-runs that period and then every later period of the same module for that subject,
  in order, up to the latest calculated period. Each re-run is a new run superseding the old one.
- When a source module's result changes, every module that depends on it re-runs for the affected periods. The
  dependency graph is declared per module: NPK, yield and compost read water; ration reads THI.
- The cascade is capped at `max_cascade_days` (calc config, default 60). Periods beyond the cap are marked
  `stale` and raise `RECALC_WINDOW_EXCEEDED` for a supervisor to trigger manually.
- Alerts are re-evaluated by each re-run through the normal lifecycle.

**v1 -> v2 cutover (call):**
- `water_balance@2` becomes effective from a configured date.
- Day 1 of v2 may open from the last accepted v1 closing (basis `v1_snapshot`, traced). Both versions keep storage
  within [0, FC], so the values are compatible.
- A one-off migration closes open alerts whose codes exist only in v1 (`WATER_STRESS`, `BELOW_WILTING_POINT`,
  `WATERLOGGING_RISK`, `SENSOR_DRIFT`). Each closing is a system transition with reason "replaced at v2 cutover". The
  next v2 run raises the v2 codes if the condition still holds.
- The existing v1 tests are renamed `WB1-GT-01..06`; the new set below becomes `GT-01..06`.

## 5. Module catalogue

### 5.1 `water_balance@2`

Daily, per zone. Symbols: `M` root-zone soil water (mm); `FC`, `WP` (mm, from the soil version); `TAW = FC - WP`;
`p` = readily available fraction; `RAW = p * TAW`.

| # | Step | Formula / rule |
|---|---|---|
| 1 | `input_completeness` | required: rainfall, ET0 **or** Hargreaves inputs, `M_open`; optional: `T_max`, `T_min`, `RH`, sensor moisture, flow and pressure |
| 2 | `et0_method` | use imported FAO-56 Penman-Monteith ET0. If missing and `T_max`, `T_min`, farm latitude are known: Hargreaves `ET0 = 0.0023 * Ra * (T_mean + 17.8) * sqrt(T_max - T_min)`, `Ra` (mm/day equivalent) from latitude and day of year (FAO-56 eq. 21). Flag `ET0_HARGREAVES`. Neither: incomplete |
| 3 | `heat_multiplier` | `HM = 1 + alpha_heat * max(0, T_max - T_thresh) + alpha_exp * (ExposureIndex - 1)`. **(correction)** The heat term is **omitted when ET0 is Hargreaves**: Hargreaves is temperature-driven, so the heat would be counted twice. The exposure term always applies (station-to-zone microclimate). `T_max` missing: heat term skipped, traced. Flag `HEAT_STRESS` when `T_max > T_thresh` |
| 4 | `surface_evaporation` | FAO-56 two-layer model kept in the same snapshot **(call)**. Surface depletion `De` (mm) is carried day to day like `M`. `Kr = 1` if `De_open <= REW`, else `(TEW - De_open) / (TEW - REW)`. `few = min(1 - f_cover, f_w)`, where `f_w` comes from the irrigation line's method (drip ≈ 0.3, sprinkler 1.0) on irrigated days and is 1.0 on rain-only days. `Ke = min(Kr * (Kc_max - Kcb), few * Kc_max)`. `Kc_max` is a crop-profile constant **(call: no wind or RH_min inputs needed)**. Unknown `De_open`: Ke uses the single-Kc fallback for that day (flag `KE_SINGLE_KC_FALLBACK`). The next wetting of ≥ `TEW` resets `De = 0`, a physically known state, so nothing is guessed |
| 5 | `water_stress` | `Dr = FC - M_open`. `Ks = 1` if `Dr <= RAW`, else `(TAW - Dr) / ((1 - p) * TAW)`, clamped to [0, 1] |
| 6 | `crop_et` | **(correction)** The heat multiplier applies to transpiration only: `Kcb_adj = Kcb * HM`. `ET_c = ET0 * (Ks * Kcb_adj + Ke)`, with `Ks * Kcb_adj + Ke` capped at `Kc_max`. Persisted for yield: `T_act = ET0 * Ks * Kcb_adj`, `T_pot = ET0 * Kcb_adj`. Crops without dual-Kc parameters use `ET0 * Kc(stage) * HM` (traced `single_kc`). At `harvest_ready` the profile's harvest controls apply |
| 7 | `effective_rain` | interception `I_c = min(rain, interception_capacity_mm * f_cover)`; `R_eff = (rain - I_c) * (1 - runoff_factor)` |
| 8 | `irrigation_three_way` | planned = approved plans; actual = events (a zone meter's volume wins over line flow × minutes × running share, see below); `I_applied = actual * eta`; at a stage with harvest cutoff, `I_applied = 0` and `IRRIGATION_AFTER_CUTOFF` is raised |
| 9 | `drainage` | **(correction: FAO-56 eq. 88 order.)** `W = M_open + R_eff + I_applied - ET_c`. `excess = max(0, W - FC)`. `D = min(max_daily_drainage_rate_mm, excess)`. `surface_excess = excess - D` (runoff or ponding, which leaves the balance and is reported). Leaching water drains here like any other excess |
| 10 | `closing_moisture` | `M_close = max(0, W - D - surface_excess)`, so `M_close ∈ [0, FC]` and the mass balance closes: `M_open + R_eff + I_applied = ET_c + D + surface_excess + (M_close - M_open)`. `De_close` updated per FAO-56 eq. 77 |
| 11 | `recommendation` | **(correction: the recommendation is for tomorrow (call), from the closing state, so today's irrigation is not recommended again.)** `M_target = WP + target_fraction(stage) * TAW`. `Deficit = max(0, M_target - M_close)`. When a forecast ET0 is imported: `Deficit = max(0, M_target - (M_close - ET0_fc * Kc_est))` (traced). Salinity: `I_rec = Deficit / (1 - LR)`. `Duration_min = (I_rec * Area_m2) / (FlowRate_L_per_min * eta)`, `FlowRate = line flow` (the zone is assumed to run alone; it takes longer while other zones run on the line), one value per candidate line. Cutoff stage: 0 |
| 12 | `sensor_residual` | when end-of-day sensor moisture exists: `moisture_delta_vs_sensor_mm = M_measured - M_close` |
| 13 | `hydraulic_check` | only for a **zone** meter **(call)**: `Q_ratio = metered_volume / (judged_by_line + line_flow * running_share * minutes)`, over the minutes that ran on that day. A line meter is evaluated by `hydraulics.line` instead: windows it judges (usable flow with a known pressure ratio, or a fault found) enter with their metered litres (`judged_by_line`), the others with their expected litres. Open windows on a line with a fault are left out: the check then only reports too little water for the other lines, and otherwise decides nothing. If no other open window is left, this step defers to `hydraulics.line` (traced) |

**Running share (owner decision 2026-12-24).** A zone that runs alone on a line gets the full line flow (running share 1),
not its fixed share. Zones that run together split the flow by their share among those running:
`running_share = share / Σ shares of the running zones`. Example, L-A at 100 L/min with shares 0.6 / 0.4: the 0.4 zone runs
120 min, the 0.6 zone joins for the last 60 min: `100 * (60 * 1 + 60 * 0.4) = 8,400 L`. Without a start time it is unknown
who ran together: a zone that was the line's only user that day gets the full flow, otherwise every zone keeps its fixed share.
A newly logged irrigation re-runs the other zones that used the line on those days.

**Suspect lines.** A zone's `SUSPECT_CLOG_OR_LEAK` stores the lines it is about (`lineIds`, merged when it fires again). It
resolves only on a day whose checked or line-judged irrigation includes all of them.

| Flag | Rule (thresholds in calc config / profiles) |
|---|---|
| `HEAT_STRESS` | `T_max > T_thresh` |
| `LOW_MOISTURE_WARN` | `M_close < FC - RAW` |
| `CRITICAL_DEFICIT` | `M_close < WP` or `Ks < ks_critical` |
| `SATURATION_RISK` | `surface_excess > 0` |
| `SUSPECT_CLOG_OR_LEAK` | `Q_ratio` outside `[q_low, q_high]` and not deferred to `hydraulics.line` (zone subject) |
| `MOISTURE_DROP_ANOMALY` | sensor drop vs previous day exceeds the model's drop by more than `drop_tolerance_mm` |
| `DATA_INCOMPLETE`, `ET0_HARGREAVES`, `KE_SINGLE_KC_FALLBACK`, `OPENING_STALE`, `IRRIGATION_AFTER_CUTOFF`, `IRRIGATION_DEVIATES_FROM_PLAN` | as described |

**Golden scenarios (all hand-calculated):** GT-01 heat multiplier on Kcb and `HEAT_STRESS`; GT-02 `LOW_MOISTURE_WARN`
with tomorrow's recommendation and duration on a shared line; GT-03 `CRITICAL_DEFICIT` with `Ks < 1`;
GT-04 `SATURATION_RISK` with interception and capped drainage (mass balance asserted); GT-05 `SUSPECT_CLOG_OR_LEAK`
from a zone meter; GT-06 `MOISTURE_DROP_ANOMALY` with sensor residual. Plus incomplete cases (missing rain; missing ET0
with and without Hargreaves inputs; planned-but-unlogged irrigation; no opening) and the Hargreaves no-double-heat case.

### 5.2 Flora

| Module | Formula | Inputs | Parameters | Flags |
|---|---|---|---|---|
| `flora.gdd@1` | `GDD_day = max(0, (min(T_max, T_upper) + T_min)/2 - T_base)`, cumulated per batch from planting | daily T_max, T_min | crop: `T_base`, `T_upper`, GDD per stage, harvest-window GDD | `STAGE_TRANSITION_DUE`, `HARVEST_WINDOW_OPEN` |
| `flora.vpd@1` | `es(T) = 0.6108 * exp(17.27T / (T + 237.3))`; `es = (es(T_max) + es(T_min)) / 2`; `ea = es * RH_mean / 100` (or from RH_max/RH_min when available, FAO-56 eq. 17); `VPD = es - ea` | T_max, T_min, RH | crop: VPD band, humidity-risk band | `HIGH_TRANSPIRATION_STRESS`, `FUNGAL_HUMIDITY_RISK` |
| `flora.npk@1` | two pools per nutrient **(call)**: mineral (soluble) and organic. `N_org_close = N_org_open + N_organic_applied - N_mineralized`; `N_min_close = N_min_open + N_fertilizer + N_mineralized - N_uptake - N_leached`; `N_mineralized = k_min * N_org_open`; `N_leached = leach_coeff * N_min_open * D / (M_close + D)`. P and K use the same shape with their own coefficients | fertilizer and manure applications, water result (`D`, `M_close`), stage | crop: uptake per stage (kg/ha/day); soil: leach coefficient; product: nutrient content, `k_min` | `NUTRIENT_DEFICIT`, `FERTILIZER_LEACH_LOSS` |
| `flora.disease@1` | risk index = Σ hourly `w(T)` over hours with leaf wetness, rolling window; `w(T)` is a triangular response over the disease's temperature band | hourly leaf wetness and T (telemetry) | disease profiles per crop: T band, threshold, window | `SPRAY_ADVISORY`, `HIGH_BLIGHT_RISK` |
| `flora.salinity@1` | `LR = EC_w / (5 * EC_e_threshold - EC_w)`, fed to step 11 of water | irrigation water EC, soil EC_e | crop: EC_e threshold | `SALINITY_LEACHING_REQUIRED` |
| `flora.yield@1` | **(correction)** FAO-33 per stage on transpiration: `1 - Ya/Ym = Ky * (1 - ΣT_act / ΣT_pot)` over the stage; stages combined multiplicatively; rolling heat-stress days apply a profile penalty | `T_act`, `T_pot` from water results; heat days | crop: Ky per stage, Ym, heat penalty | `YIELD_FORECAST_DROP` |

NPK needs a soil-test baseline for the mineral pool. Without one, that zone's NPK run is incomplete; the organic pool
starts from tracked manure/compost applications. Oil palm profiles omit GDD parameters, and `flora.gdd` skips them
(traced).

### 5.3 Fauna

| Module | Formula | Inputs | Parameters (species version) | Flags |
|---|---|---|---|---|
| `fauna.thi@1` | default `THI = (1.8T + 32) - (0.55 - 0.0055 RH) * (1.8T - 26)`; a species may name another formula id | T, RH (hourly or daily max) | formula id, mild/critical thresholds | `FAUNA_HEAT_MILD`, `FAUNA_HEAT_CRITICAL` |
| `fauna.ration@1` | `DMI = Σ head * weight * dmi_pct(stage) * thi_factor(THI)`; as-fed = DMI / DM%; `FCR = feed_kg / gain_kg` over a window; water = `water_l_per_kg_dmi * DMI * temp_factor(T)`; feed runway = stock / need; tank runway = level / demand | head-count ledger, weighings, intake logs, feed stock, tank level | `dmi_pct`, THI curve, DM% per feed, water factors, FCR target | `FEED_INVENTORY_LOW`, `APPETITE_DROP_ALERT`, `FCR_DEGRADED`, `DRINKING_TANK_LOW` |
| `fauna.stocking@1` | density = biomass_kg / area_m²; projected over N days at the growth rate | heads, weights, area | max density, horizon | `OVERCROWDING_WARN`, `BATCH_SPLIT_DUE` |
| `aqua.water_quality@1` (feature flag, off) | `f = 1 / (10^(pKa - pH) + 1)`, `pKa = 0.09018 + 2729.92 / (T + 273.15)`; `NH3 = TAN * f`; biomass per m³ | pH, T, TAN, DO | NH3 limit, DO minimum, max kg/m³ | `TOXIC_AMMONIA_ALERT`, `AERATOR_REQUIRED` (advice only), `OVERCROWDING_WARN` |

### 5.4 Meat and carcass (`meat.carcass@1`, advisory)

- `LW_shrunk = LiveWeight * (1 - shrink_pct)`; **`dressing_pct` is defined on shrunk live weight** (profile field
  `dressing_pct_of_shrunk_lw`) **(call)**.
- `HCW = LW_shrunk * dressing_pct`; `CCW = HCW * (1 - s_cooler)`; `SaleableMeat_kg = CCW * saleable_yield_pct`.
- Bone, trim and offal are explicit predicted lines. Mass balance: `CCW = saleable + bone + trim` within
  `mass_tolerance_kg`, else `MASS_BALANCE_MISMATCH`.
- **No double shrink (correction):** `s_cooler` covers the carcass chill until CCW is weighed (`PROCESS_OUT`).
  `cold.storage` shrink applies only from that point.
- Predicted vs actual (weighed `PROCESS_OUT` lines) vs accepted (buyer weights). Lot cost per kg HCW and CCW from
  finance postings.

### 5.5 Cold storage

Cold rooms are physical assets with versioned specs: volume, `U * A` per surface, design band, installed capacity (W),
defrost schedule and heat, compressor design run time (h/day).

| Module | Formula | Flags |
|---|---|---|
| `cold.heat_load@1` | all terms in **W** **(correction: infiltration needs × 1000 when Δh is in kJ/kg)**. `Q_product` = sensible (`m * cp * ΔT`) plus latent (`m * L_f`) for freezing, over the pull-down time. `Q_trans = Σ U*A*ΔT`. `Q_inf = ACH_day * V * ρ_air * Δh * 1000 / 86400`, with `Δh` from psychrometrics (outdoor T/RH from weather, room T/RH from telemetry or the design spec). `Q_equip`: fans, lights, people, forklifts. Two checks **(call)**: **daily** `Q_daily_kWh = Σ loads * 24 + defrost heat`, `required_W = Q_daily_kWh * 1000 / run_time_h`, compared to installed capacity; **peak** pull-down `Q_product_peak + Q_trans + Q_inf + Q_equip` compared to installed capacity | `REFRIGERATION_CAPACITY_SHORT` (daily), `PULLDOWN_CAPACITY_SHORT` (peak) |
| `cold.storage@1` | **(correction)** shrink compounds on the **current ledger balance**: `shrink_day = balance_open_day * s_daily`, posted as one `SHRINK_ADJ` per lot per day (idempotent), applied only after `PROCESS_OUT`/`CHILL_IN`. MKT: `T_mk = (ΔH/R) / -ln(Σ exp(-ΔH / (R * T_i)) / n)`, T in K, ΔH default 83.144 kJ/mol. Excursion minutes outside the band | `TEMP_OUT_OF_BAND`, `HUMIDITY_LOW_SHRINK_RISK`, `DOOR_OPEN_SPIKE`, `DEFROST_CYCLE_NORMAL` (suppresses `TEMP_OUT_OF_BAND` inside a scheduled defrost window), `HOLD_AGING_WARN`, `TELEMETRY_STALE` |
| `cold.unit_cost@1` | **(call: allocation by mass-days)** `C_day = kWh_room * tariff + maintenance_day + labor_day`; lot share per day `= C_day * lot_kg / occupied_kg`; lot cost = Σ over days held; also cost per kg-day | — |

Product parameters (cp above and below freezing, latent heat, freezing point, band, `s_daily`, max hold days) live in
product profile versions.

### 5.6 Telemetry, hydraulics, circular, costing

| Module | Formula | Flags |
|---|---|---|
| `telemetry.health@1` | stale if no value for `stale_after_min` (device-type profile); battery runway days = `(V_now - V_min) / discharge_rate`, linear fit over N days | `TELEMETRY_STALE`, `BATTERY_SERVICE_DUE` |
| `telemetry.dewpoint@1` | Magnus: `γ = ln(RH/100) + bT/(c + T)`, `T_d = cγ / (b - γ)`, b = 17.62, c = 243.12 °C | `CONDENSATION_RISK` |
| `telemetry.residual@1` | `|M_measured - M_predicted|` over a window; separates persistent bias from noise | `SENSOR_BIAS_SUSPECT` |
| `hydraulics.line@1` | line subject. Expected flow = the full line flow whenever at least one linked zone runs, however many run together (owner decision 2026-12-24); the split over the zones is the running share of 5.1. `Q_ratio = Q_actual / Q_expected` with pressure: low flow + high pressure -> clog; high flow + low pressure -> burst. A flow outside the band whose pressure is unknown or matches neither pattern raises `SUSPECT_CLOG_OR_LEAK` (WARNING) on the line, so it is never silent | `CLOGGED_LINE`, `PIPE_BURST_LEAK`, `SUSPECT_CLOG_OR_LEAK` |
| `hydraulics.capacity@1` | per time window: `Σ Q_i <= Q_pump_max` per pump, `Q_i` = the full flow of each line on which at least one linked zone runs; `Σ P_i <= P_power_max` per supply; plans carry start time and duration | `PUMP_CAPACITY_EXCEEDED`, `POWER_CAP_EXCEEDED`, `CAPACITY_UNCHECKED` (plan without start time) |
| `circular.compost@1` | manure kg × nutrient content -> `N_organic_applied` for the zone's NPK organic pool | — |
| `costing.batch@1` | `unit_cost = Σ costs / output_kg`; `margin = revenue - Σ costs` from finance postings | `NEGATIVE_MARGIN` |

## 6. ERP boundary: movement types

Calculation modules never post. Owning modules post `RECEIVE`, `CONSUME`, `TRANSFER`, `HARVEST_IN`, `PROCESS_OUT`,
`CHILL_IN`, `SHRINK_ADJ`, `DISPATCH_OUT`, `RETURN_IN`. Each movement has quantity, unit, lot, source document, actor and
reason; a reversal is an opposite movement linked to the original. Until the full ERP modules exist, the inputs the
formulas need (fertilizer and manure applied, feed stock, head counts, weighings, tariffs) come from **minimal entry
forms or the simulator** **(call)**.

## 7. New inputs and master data

| Need | Source |
|---|---|
| `T_min`, `RH`, wind, radiation, forecast ET0 | farm weather import |
| Farm latitude, longitude, elevation | new columns on `farms` |
| `ExposureIndex`, `f_cover` | versioned zone agronomic attributes, set at setup |
| `f_w` | irrigation line method (versioned line attribute) |
| Leaf wetness, soil moisture, soil EC, flow, pressure, cold-room T/RH, door, kWh, tank level, battery | devices (section 11) |
| Irrigation water EC, soil tests (mineral N, P, K, EC_e) | lab results entered or imported, with date and quality |
| Product thermal and shrink parameters | product profile versions |
| Cold-room specs | asset specs (versioned) |
| Tariffs | rate tables versioned by date |

## 8. Build order (formula and IoT first) **(call)**

1. **F0 Platform for calculations:** generic runs and results, trace v2, job queue with cascades, farm location,
   versioned zone attributes, product profiles, and the module-version-by-date rule.
2. **F1 IoT ingestion and simulator** (section 11). Every later module is developed against simulated streams.
3. **F2 `water_balance@2`** with cutover, `flora.salinity`, `hydraulics.line`, `hydraulics.capacity`.
4. **F3 telemetry modules** (`health`, `dewpoint`, `residual`).
5. **F4 flora** (`gdd`, `vpd`, `disease`, `npk`, `yield`) plus a minimal fertilizer/manure entry.
6. **F5 fauna** (`thi`, `ration`, `stocking`) plus minimal herd, weighing and feed-stock entry; aquaculture behind a flag.
7. **F6 cold storage and carcass** plus minimal lot and movement entry.
8. **F7 circular and costing**, then the full ERP modules (inventory, livestock, sales, work, finance) in the order
   given in the concept doc, replacing the minimal forms.

## 9. Testing

- Golden tests per module with hand-calculated values and a stated tolerance, plus missing-required (incomplete),
  missing-optional (step skipped), fallback, and "no NaN/Infinity in output or trace".
- Property tests: water mass balance closes and `M ∈ [0, FC]`; carcass mass balance; ledgers never go negative
  without a flag; identical inputs give identical traces; a cascade re-run of unchanged inputs changes nothing.
- Reference checks against published worked examples: FAO-56 (Hargreaves, Ks, Ke, Ra), THI, Magnus dew point, MKT,
  Emerson ammonia.
- **Simulator scenarios as end-to-end tests:** each scenario must produce exactly its expected flags and no others.

## 10. Left to the builder

- Table names, time-series storage layout, job scheduling mechanics.
- Seed parameter values, each labelled a placeholder pending agronomy, veterinary or refrigeration review.
- Flag-to-severity mapping, provided `*_CRITICAL`, `CRITICAL_DEFICIT`, `TOXIC_AMMONIA_ALERT`, `PIPE_BURST_LEAK` are
  `CRITICAL`.

## 11. IoT integration and device simulator

**Goal:** real devices can be plugged in later without changing formulas, screens or tests. Until then the simulator
is the only device.

**Device registry (F0/F1):**
- `device_types`: versioned profile with channels, units, valid ranges, sampling interval, `stale_after_min`, and
  battery model.
- `devices`: farm, type version, serial, status, and **what it is attached to**: zone, line (as a line meter or a zone
  meter), pump, cold room, tank or herd pen. Attachments are time-bound, so a moved sensor keeps a correct history.
- Credentials: one API key per device, stored hashed, scoped to its farm, rotatable. Devices never use user JWTs.

**Ingestion (one path for everything):**
- `POST /api/v1/ingest` takes a batch of `{device_serial, channel, ts, value, unit, seq}`, authenticated by device key.
- Idempotent on `(device, channel, ts, seq)`. Raw readings are append-only.
- Response `{accepted, duplicates, rejected:[{index, reason}]}`. Accepted extensions (F1): a reading without `ts` is
  rejected with reason `missing_timestamp` and **not stored** (ts is part of the idempotency key); a resent reading
  that was stored as `missing` counts as a duplicate **and** is still listed in `rejected` with its reason, so the
  sender sees the same verdict on every resend.
- Each reading is validated against the type's range and unit. Out-of-range values are stored with quality `missing`
  and a reason, never dropped silently.
- `source` is set from the device (`iot_sensor`, or `simulated` for the simulator); quality is `measured`, or
  `estimated` after gap-filling, which only the aggregation step may do and which is traced.
- Aggregation jobs build the hourly and daily features the modules read (min, max, mean, sum, wet hours, door-open
  minutes), each with completeness (share of expected samples) and lineage to the raw rows. A daily feature below
  `min_completeness` is `missing`. Expected samples use the channel's own `interval_s` when the device type defines
  one (e.g. hourly `battery_v`), else the type's sampling interval. A back-dated attachment change re-aggregates the
  already aggregated hours and days of both the old and the new subject.
- Late data: every aggregation run first recomputes the already aggregated hours and farm-local days (ending at or
  before `last_hour_end`) touched by readings received since `last_received_at` minus a 2-minute overlap (longer than
  the 30 s ingest transaction timeout), also while catch-up is still behind. It walks those readings in
  `(received_at, id)` order in slices of 1000 readings plus the rest of the last reading's `received_at` tie group (an
  ingest transaction is never split), one transaction each, with the time budget checked between slices. Invariant: every reading with `received_at <= last_received_at - 2 min` (including readings not yet
  committed) is aggregated. A slice that completes all readings up to `b`, with `b` at least 2 minutes before the
  database time at which the run read the max `received_at` (M), sets `last_received_at = b + 2 min`, so the next run
  starts at `b` and a backlog larger than one run's budget converges without redoing finished slices. When the walk
  reaches M, `last_received_at` becomes M. A failing late slice is logged and does not block the chunks.
- An MQTT bridge (later) only translates MQTT messages into the same ingestion call.

**Simulator (F1):**
- A separate process (Spring profile or CLI) that registers simulated devices for a farm and posts through
  `/api/v1/ingest` with their keys. It has no back door into the database.
- Physics-plausible generators: diurnal T/RH curves, rain events, soil moisture that follows the water model plus
  noise, flow and pressure per line, cold-room temperature with defrost cycles, door events, battery discharge.
- **Scenario files** (YAML) script deviations: `normal_week`, `heatwave`, `clogged_line`, `pipe_burst`,
  `door_left_open`, `defrost_normal`, `battery_drain`, `sensor_silent`, `sensor_bias`, `ammonia_spike` (aqua),
  `late_data` (backfill that triggers a cascade).
- Deterministic with a seed, so scenario runs are repeatable tests.
- **CSV replay:** recorded data (real or from another farm) can be replayed through the same path with its original
  timestamps.
- UI: a Devices screen shows each device, its attachment, freshness, battery and source (`simulated` badge).
