# IoT Simulator Part 1 (Base) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 16 simulated device types that behave like real hardware and can stream live data into the existing ingest API.

**Architecture:** A migration adds tanks, cold rooms and 13 device types. The simulator gains a "farm engine" (shared world → sensor → virtual device) used by scenarios marked `engine: farm` and by a new live mode. The 3 existing generators and 8 scenarios stay untouched.

**Tech Stack:** Java 21, Spring Boot 3.3.5 (backend only), SnakeYAML, JUnit 5, PostgreSQL (Docker scratch DB), Maven.

**Spec:** `docs/superpowers/specs/2026-12-24-iot-simulator-part1-design.md` (read the type table in §1; it is not repeated here).

## Global Constraints

- Branch `feat/iot-simulator-base`; never commit on `main`.
- `simulator/` has no Spring or database imports; it talks only HTTP `POST /api/v1/ingest`.
- No actuator or command endpoints. No new screens, alerts or calculations.
- The 8 existing scenarios and `fast`/`realtime` modes produce the same output as before; existing simulator tests pass unchanged.
- Channel names and units exactly as in spec §1. `gauge_rain_mm` stays separate from `rain_mm`.
- Dev keys and dev devices only in `supabase/seed/`, never in `migrations/`.

Paths below: `SIM` = `backend/src/main/java/com/bumi/agropastura/simulator`, `TEST` = `backend/src/test/java/com/bumi/agropastura`.

**Test commands** (in `backend/`): `mvn test "-Dtest=ClassName"`. DB tests need first, in Git Bash at repo root: `bash scripts/scratch-db.sh && source scripts/scratch-db.env`. Without it they are skipped, which does **not** count as passing. Maven path on this machine: see README "Run F0/F1".

## Review Focus

1. Backend down at start or for hours: live mode keeps running, buffer stays bounded, data arrives after recovery (Task 8).
2. One device with a wrong key (401/403): that device is reported and dropped, the others keep sending (Task 8).
3. Computer sleeps in live mode: missed slots are sent on wake, up to the buffer cap, with no future timestamps (Task 8).
4. `--backfill-days` negative, non-number or above 365: usage error, exit 2 (Task 8).
5. Misspelled device type or missing type file in a scenario: clear message naming it, exit 2 (Task 7).

---

### Task 1: Migration

**Files:** Create `supabase/migrations/018_iot_devices.sql`; Test `TEST/iot/IotDeviceSchemaTest.java` (same DB setup and gating as `TEST/iot/IotSchemaTest.java`).

**Interfaces — Produces:** tables `tanks(id, farm_id, code, name, contents, capacity_l)`, `cold_rooms(id, farm_id, code, name)`; 13 `device_types` codes with version 1.

- [ ] Write tests:
  - `sixteenDeviceTypes`: `select count(*) from device_types` = 16.
  - `tankContentsChecked`: inserting `contents='milk'` fails; `water` and `fuel` succeed.
  - `warehouseIsAnAttachmentTarget`: attachment with `target_type='warehouse'` inserts.
  - `tanksAndColdRoomsCannotBeDeleted`: delete raises.
  - `newTablesHaveRlsPolicies`: `pg_policies` has a row for each of `tanks`, `cold_rooms`.
- [ ] Run; expect FAIL (relation does not exist).
- [ ] Write the migration. Both tables: `unique (farm_id, code)`, `unique (id, farm_id)`, `capacity_l numeric(12,2) check (capacity_l > 0)`, RLS select policy and grant copied from the loop at the end of `017_livestock.sql`, a delete-blocking trigger (updates stay allowed). Replace the `device_attachments_target_type_check` constraint to add `warehouse`. Device types follow the insert shape in `003_iot.sql`: `agg` = `["sum"]` for `gauge_rain_mm`, `volume_l`, `egg_count`; `["mean","time_above"]` with `threshold` 0.5 for `running`, `door_open`; `["min","max","mean"]` otherwise; `battery_v` as in 003; `sample_interval_s` from the spec; `stale_after_min` = 3 × interval in minutes, at least 15; battery `{"v_min":3.3,"v_max":4.2}`. Limits (min..max): `gauge_rain_mm` 0..200, `water_ph` 0..14, `water_ec_ds_m` 0..20, `water_temp_c` 0..60, `power_kw` 0..500, `vibration_mm_s` 0..50, `motor_temp_c` -20..150, flags 0..1, `level_pct`/`fill_pct`/`fuel_level_pct`/`rh_pct` 0..100, `temp_c` -30..60, `flow_l_min` 0..5000, `volume_l` 0..1000000, `nh3_ppm` 0..100, `co2_ppm` 0..10000, `last_weight_kg` 0..2000, `wind_speed_m_s` 0..60, `wind_dir_deg` 0..360, `solar_w_m2` 0..1400, `egg_count` 0..100000.
- [ ] Run; expect PASS. Commit `feat(iot): add tank, cold room and 13 device types`.

### Task 2: Attach to the new targets

**Files:** Modify `backend/.../iot/DeviceService.java` (`attach`, ~line 85), `backend/.../dto/IotDtos.java` (`AttachRequest` pattern); Test `TEST/iot/DeviceApiTest.java`.

- [ ] Tests:
  - `attach_acceptsNewTargets`: for `tank`, `cold_room`, `herd_pen`, `warehouse` owned by the farm → 201.
  - `attach_rejectsForeignNewTargets`: each owned by another farm → 403; unknown id → 403.
  - `attach_meterRoleRejectedForNewTargets`: `meterRole` with `tank` → 400.
  - In `attach_rejectsForeignTargets`, the random `cold_room` id now expects 403 (remove the "not available yet" assertion).
- [ ] Run; expect FAIL.
- [ ] Implement: table map `tank→tanks`, `cold_room→cold_rooms`, `herd_pen→livestock_pens`, `warehouse→inv_warehouses`; pattern adds `warehouse`. Remove `NOT_AVAILABLE` if unused.
- [ ] Run; expect PASS. Commit `feat(iot): attach devices to tanks, cold rooms, pens and warehouses`.

### Task 3: Type catalog and recipe sensor

**Files:** Create `SIM/farm/DeviceType.java`, `SIM/farm/Sensor.java`, `SIM/farm/RecipeSensor.java`, `backend/src/main/resources/sim/types/<CODE>.yaml` (16 files); Test `TEST/simulator/farm/RecipeSensorTest.java`, `TEST/iot/DeviceTypeFilesTest.java`.

**Interfaces — Produces:**
```java
public record DeviceType(String code, int intervalS, Map<String, Channel> channels) {
    public record Channel(String unit, double min, double max, Map<String, Object> recipe) {}
    public static Optional<DeviceType> load(String code); // classpath sim/types/<code>.yaml
}
public interface Sensor { Map<String, Double> sample(Instant ts, World world); } // channel -> value, no battery_v
public final class RecipeSensor implements Sensor { public RecipeSensor(DeviceType type, long seed, ZoneId zone); }
```
`World` comes from Task 4; define an empty `final class World` here and fill it there.

Recipe keys per channel, all optional: `base`, `daily_swing`, `peak_hour`, `noise`, `drift_per_hour`, `reset_at`, `reset_to`, `from_hour`/`to_hour`/`on_value` (value inside the window, `base` outside), `integer: true`. `battery_v` is not listed in the files.

- [ ] Tests: `staysInsideLimits` (every recipe type, 7 days of samples), `peaksAtPeakHour`, `driftResets` (value jumps to `reset_to` after reaching `reset_at`), `onWindowOnlyInsideHours`, `sameSeedSameSeries`. `DeviceTypeFilesTest.filesMatchDatabase` (DB test): for every `device_types` row, file exists and its channel set (minus `battery_v`), units, limits and interval equal `device_type_versions`.
- [ ] Run; expect FAIL.
- [ ] Implement; drift makes the sensor stateful, samples arrive in time order. Noise comes from a `SplittableRandom(seed)`.
- [ ] Run; expect PASS. Commit `feat(sim): device type files and recipe sensor`.

### Task 4: World

**Files:** Create/fill `SIM/farm/World.java`; Test `TEST/simulator/farm/WorldTest.java`.

**Interfaces — Produces:**
```java
public final class World {
    public World(long seed, ZoneId zone, double rainProbabilityPerDay);
    public record Weather(double tempC, double rhPct, double rainMm, double windMs, double windDirDeg,
                          double solarWm2, double leafWetPct) {}
    public Weather weather(Instant t); // rainMm = rain in the 5-minute slot containing t
    public boolean pumpOn(Instant t);  // local 06:00-07:00 and 17:00-17:45
}
```
Pure functions of `(seed, t)`: no state, so restarts and device order do not change the weather.

- [ ] Tests: `deterministic` (two instances, same answers in any order), `solarZeroAtNight`, `rainRaisesHumidity` (mean `rhPct` in rainy slots > dry slots), `noRainWhenProbabilityZero`, `pumpFollowsSchedule` (06:30 true, 12:00 false, 17:30 true, 17:50 false).
- [ ] Run; FAIL. Implement. Run; PASS. Commit `feat(sim): shared farm world`.

### Task 5: Linked sensors

**Files:** Create `SIM/farm/sensors/{WeatherSensor,SoilSensor,FlowSensor,RainGaugeSensor,PumpSensor,TankSensor,ColdRoomSensor,WindSensor,SunlightSensor}.java`, `SIM/farm/Sensors.java`; Test `TEST/simulator/farm/SensorsTest.java`.

**Interfaces — Produces:** `static Sensor Sensors.create(DeviceType type, Map<String,Object> params, long seed, ZoneId zone)`: code sensor for those 9 types, `RecipeSensor` for any other. `PEN_CLIMATE` and `SILO_SENSOR` follow outside temperature through a recipe key `follows_outside: <0..1>` added to `RecipeSensor` (`value += factor * (tempC - 27)`).

- [ ] Tests, all with a fixed seed:
  - `everySensorInsideLimits`: all 16 types, 3 days.
  - `rainRaisesTankLevel`, `pumpLowersTankLevel`, `rainRaisesSoilMoisture`.
  - `pumpRaisesFlowAndPower`: flow > 0, `power_kw` > 0, `running` = 1 when on; all 0 when off.
  - `rainGaugeMatchesWorld`: `gauge_rain_mm` equals `weather(t).rainMm()`.
  - `openDoorWarmsColdRoom`.
  - `penFollowsOutsideHeat`.
- [ ] Run; FAIL. Implement (`SoilSensor`, `FlowSensor`, `WeatherSensor` reuse the formulas and `params` of the matching generator in `SIM/generators/`, stepped one sample at a time; do not edit the generators). Run; PASS. Commit `feat(sim): linked sensors`.

### Task 6: Virtual device

**Files:** Create `SIM/farm/VirtualDevice.java`; Test `TEST/simulator/farm/VirtualDeviceTest.java`.

**Interfaces — Produces:**
```java
public final class VirtualDevice {
    public VirtualDevice(ScenarioSpec.DeviceSpec spec, DeviceType type, Sensor sensor,
                         List<ScenarioSpec.EventSpec> events, ZoneId zone, double faultRatePerDay, long seed);
    /** Readings stamped ts, in time order; deliverAt is later than ts while offline. Empty when silent or dead. */
    public List<SimReading> tick(Instant ts, World world);
    public String serial(); public String key(); public int intervalS();
}
```
Battery: starts 4.2 V (`params.battery_v0`), loses 0.0002 V/h (`params.drain_v_per_h`), times `battery_drain` magnitude inside its window; reported hourly; at ≤ 3.3 V the device sends nothing. Event types: `silence`, `offline` and `late` (held to window end), `stuck` (repeats first value of window), `spike` (+magnitude), `drift` (+magnitude per hour), `battery_drain`. Faults never touch `battery_v`; results are clamped to channel limits; `seq` is 0. Random faults: per day with probability `faultRatePerDay`, one of offline/stuck/spike for 15–120 minutes.

- [ ] Tests: `batteryDrains`, `deadBatterySendsNothing`, `offlineKeepsTimestampAndDelaysDelivery`, `silenceDropsReadings`, `stuckRepeats`, `spikeClampedToMax`, `driftGrows`, `zeroFaultRateNeverFaults` (30 days).
- [ ] Run; FAIL. Implement. Run; PASS. Commit `feat(sim): real-device behaviour`.

### Task 7: `engine: farm` scenarios

**Files:** Modify `SIM/ScenarioSpec.java`, `SIM/ScenarioLoader.java`, `SIM/Simulation.java`; create `SIM/farm/FarmEngine.java`; Test `TEST/simulator/farm/FarmEngineTest.java`.

**Interfaces — Produces:** `ScenarioSpec` gains last component `boolean farm` and keeps a 7-argument constructor (`farm=false`). `static List<VirtualDevice> FarmEngine.devices(ScenarioSpec s, double faultRatePerDay)`; `static List<SimReading> FarmEngine.run(ScenarioSpec s)` (window `[start, start+days)`, fault rate 0, sorted like `Simulation.run`). `Simulation.run` returns `FarmEngine.run(s)` when `s.farm()`, else its current code.

- [ ] Tests:
  - `farmScenarioProducesAllTypes`: YAML with `engine: farm` and one device per type yields readings for all 16 serials.
  - `newTypeWithoutFarmEngineRejected`: message contains `engine: farm`.
  - `unknownTypeRejected`: type `TANK_LEVL` → `IllegalArgumentException` containing `TANK_LEVL`.
  - `newEventTypesNeedFarmEngine`: `stuck` in a non-farm scenario is rejected.
  - Existing `SimulationTest` passes unchanged.
- [ ] Run; FAIL. Implement: a type is known if it is one of the 3 legacy ones or (farm only) `DeviceType.load(code)` is present. Run; PASS. Commit `feat(sim): farm engine scenarios`.

### Task 8: Live mode

**Files:** Create `SIM/farm/LiveRunner.java`; modify `SIM/SimulatorMain.java` (`Mode.LIVE`, options `backfill-days`, `fault-rate`, usage text), `SIM/IngestException.java` (add `int status()`, 0 for I/O failure); Test `TEST/simulator/farm/LiveRunnerTest.java`, `TEST/simulator/SimulatorMainTest.java`.

**Interfaces — Produces:**
```java
public final class LiveRunner {
    interface Sleeper { void sleep(Duration d) throws InterruptedException; }
    LiveRunner(List<VirtualDevice> devices, World world, IngestSink sink, Clock clock, Sleeper sleeper, PrintStream out);
    void run(int backfillDays, BooleanSupplier keepRunning);
}
```
Behaviour: slots are multiples of each device's interval since the epoch; each loop ticks every slot ≤ now not yet ticked; sends due readings in batches of ≤ 500 per device. A failed send with status 0 or ≥ 500 keeps the readings for the next loop; 400/401/403 reports the device and drops it. Buffer cap 20 000 readings per device, oldest dropped with one warning line. `--fault-rate` default 0.05. `--mode=live` requires an `engine: farm` scenario and ignores its `start`/`days`.

- [ ] Tests with a fake `Clock`, `Sleeper` and `IngestSink`:
  - `neverSendsFutureTimestamps`
  - `restartResendsSameTimestamps`: two runners at the same clock produce identical `(serial, channel, ts, seq)` keys.
  - `backfillStartsNDaysAgo`
  - `outageKeepsThenDelivers`: sink throws status 0 for 2 hours, then every reading arrives exactly once.
  - `bufferIsCapped`
  - `badKeyDropsOnlyThatDevice`
  - `clockJumpCatchesUp`
  - `SimulatorMainTest`: `--backfill-days=-1`, `=abc`, `=366` and `--mode=live` with `normal_week` each exit 2.
- [ ] Run; FAIL. Implement. Run; PASS, including existing `SimulatorMainTest` and `HttpIngestSinkTest`. Commit `feat(sim): live mode`.

### Task 9: Dev seed and `full_farm`

**Files:** Create `supabase/seed/011_iot_devices_seed.sql`, `backend/src/main/resources/sim/scenarios/full_farm.yaml`; Test `TEST/simulator/farm/FullFarmTest.java`.

Seed for farm `ALPHA` (`c0000000-0000-0000-0000-000000000001`), fixed UUIDs, `on conflict do nothing`, header and key hashing as in `002_iot_dev_seed.sql`: water tanks `WT-1`, `WT-2`; fuel tank `FT-1`; cold rooms `CR-1`, `CR-2`; warehouse `WH-SIM`. Pens come from `009_core_operations_seed.sql`, zones/lines/pumps from `001_v1_dev_seed.sql`. One device per type for every suitable target (zone types per `ALPHA` zone; `FLOW_METER` per line; `WATER_QUALITY` per line and water tank; `TANK_LEVEL` per water tank; `FUEL_TANK` per fuel tank; pen types per pen). Serials `SIM-<TYPE ABBR>-<target code>`, key `bk_dev_` + serial lowercased with `-` → `_`; reuse the 3 existing devices, do not duplicate them. Attached from `2026-03-01 00:00+07`.

- [ ] Tests: `scenarioLoads` (every one of the 16 types present); `scenarioMatchesSeed` (DB test: each scenario serial exists, its `key_hash` equals `DeviceKeys.hash(key)`, type matches, and it has an open attachment).
- [ ] Run; FAIL. Write seed and scenario. Run; PASS.
- [ ] Full suite on a fresh scratch DB: `mvn test`. Expected: all pass, `SimulatorE2ETest` included. If the new seed breaks or badly slows existing tests, exclude `011_iot_devices_seed.sql` in `scripts/scratch-db.sh` behind `BUMI_SIM_FARM=1`, apply it inside `FullFarmTest`, and document the variable in README.
- [ ] Commit `feat(sim): dev farm with all device types`.

### Task 10: Live check and docs

**Files:** Modify `README.md` (section "Run F0/F1"), `about_project.md`.

- [ ] Fresh scratch DB, start backend (README step 2), then in `backend/`:
  `mvn -q compile exec:java "-Dexec.args=--scenario=sim/scenarios/full_farm.yaml --mode=live --backfill-days=2"`.
  Expected: batches accepted, `rejected: []`, new lines keep appearing each minute.
- [ ] Verify: `docker exec bumi-pg psql -U postgres -c "select t.code, count(*) from telemetry_readings r join devices d on d.id=r.device_id join device_type_versions v on v.id=d.device_type_version_id join device_types t on t.id=v.device_type_id group by 1 order by 1"` shows 16 rows. Stop the simulator, start it again: no errors.
- [ ] README: live mode command and the two new flags. `about_project.md`: move "part 1" from the todo list to a detailed section above (§2.8 update), per `CLAUDE.md`.
- [ ] Commit `docs: IoT simulator part 1`.
