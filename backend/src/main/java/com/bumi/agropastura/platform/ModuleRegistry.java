package com.bumi.agropastura.platform;

import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Component
public class ModuleRegistry {

    private final List<ModuleDescriptor> descriptors;

    public ModuleRegistry(List<ModuleDescriptor> descriptors) {
        this.descriptors = List.copyOf(descriptors);
        Set<String> seen = new HashSet<>();
        for (ModuleDescriptor d : this.descriptors) {
            if (!seen.add(d.key() + "@" + d.version())) {
                throw new IllegalStateException("duplicate module descriptor: " + d.key() + "@" + d.version());
            }
        }
    }

    public Optional<ModuleDescriptor> find(String key, int version) {
        return descriptors.stream().filter(d -> d.key().equals(key) && d.version() == version).findFirst();
    }

    /** True when more than one version of the module exists, so its date decides which one applies. */
    public boolean isVersioned(String key) {
        return descriptors.stream().filter(d -> d.key().equals(key)).count() > 1;
    }

    public List<ModuleDescriptor> dependentsOf(String key) {
        return descriptors.stream().filter(d -> d.dependsOn().contains(key)).toList();
    }

    public List<ModuleDescriptor> consumersOf(String channel) {
        return descriptors.stream().filter(d -> d.consumesChannels().contains(channel)).toList();
    }

    @org.springframework.context.annotation.Configuration
    static class Modules {
        @Bean
        ModuleDescriptor waterBalanceV1() {
            return new ModuleDescriptor("water_balance", 1, "zone", List.of(), Set.of());
        }

        /**
         * In force from calc_config_versions.effective_from (2027-01-01). Reads the zone's soil probe and zone meter;
         * a zone feature on a date still governed by version 1 enqueues nothing (AggregationService).
         */
        @Bean
        ModuleDescriptor waterBalanceV2() {
            return new ModuleDescriptor("water_balance", 2, "zone", List.of(),
                    Set.of("soil_moisture_mm", "volume_l", "flow_l_min"));
        }

        /** Per device: staleness and battery runway. Re-run every 15 min by TelemetryAnalyticsScheduler. */
        @Bean
        ModuleDescriptor telemetryHealthV1() {
            return new ModuleDescriptor("telemetry.health", 1, "device", List.of(), Set.of());
        }

        /** Per zone with temp + RH: hourly Magnus dew point and condensation risk; re-run on late temp/RH data. */
        @Bean
        ModuleDescriptor telemetryDewpointV1() {
            return new ModuleDescriptor("telemetry.dewpoint", 1, "zone", List.of(), Set.of("temp_c", "rh_pct"));
        }

        /** Per zone with a soil probe: sensor vs water-balance residual; re-run when water or soil moisture changes. */
        @Bean
        ModuleDescriptor telemetryResidualV1() {
            return new ModuleDescriptor("telemetry.residual", 1, "zone", List.of("water_balance"),
                    Set.of("soil_moisture_mm"));
        }

        /** Per line with a flow meter: clog, burst or suspicion; late line telemetry re-runs it (and water, LineRecalcService). */
        @Bean
        ModuleDescriptor hydraulicsLineV1() {
            return new ModuleDescriptor("hydraulics.line", 1, "irrigation_line", List.of(), Set.of("flow_l_min", "pressure_kpa"));
        }

        /** Per farm and planned day (InputService, PowerSupplyService, daily run): planned flow and power against the rated values. */
        @Bean
        ModuleDescriptor hydraulicsCapacityV1() {
            return new ModuleDescriptor("hydraulics.capacity", 1, "farm", List.of(), Set.of());
        }

        /** Per pen with a climate sensor: heat stress of the animals in it; late pen temp/RH re-runs it. */
        @Bean
        ModuleDescriptor faunaThiV1() {
            return new ModuleDescriptor("fauna.thi", 1, "herd_pen", List.of(), Set.of("temp_c", "rh_pct"));
        }

        /** Per pen, nightly and on herd or pen changes (FaunaRecalcService): floor space against head or biomass. */
        @Bean
        ModuleDescriptor faunaStockingV1() {
            return new ModuleDescriptor("fauna.stocking", 1, "herd_pen", List.of(), Set.of());
        }

        /** Per herd, nightly and on ledger or ration changes (FaunaRationTrigger); re-run after its pen's heat day. */
        @Bean
        ModuleDescriptor faunaRationV1() {
            return new ModuleDescriptor("fauna.ration", 1, "herd", List.of("fauna.thi"), Set.of());
        }

        /** Dry matter, protein and energy on top of @1; FaunaRationService picks it when the herd's feed has nutrient specs. */
        @Bean
        ModuleDescriptor faunaRationV2() {
            return new ModuleDescriptor("fauna.ration", 2, "herd", List.of("fauna.thi"), Set.of());
        }

        /** @2 with pregnancy and lactation feed factors; FaunaRationService picks it when a factor is set. */
        @Bean
        ModuleDescriptor faunaRationV3() {
            return new ModuleDescriptor("fauna.ration", 3, "herd", List.of("fauna.thi"), Set.of());
        }

        /** Per zone, nightly: leaching requirement and soil salinity; re-run by soil tests and line attributes. */
        @Bean
        ModuleDescriptor floraSalinityV1() {
            return new ModuleDescriptor("flora.salinity", 1, "zone", List.of(), Set.of());
        }

        /** Per zone, nightly and on soil tests, ledger inputs and drainage changes: elemental N, P and K balance. */
        @Bean
        ModuleDescriptor floraNpkV1() {
            return new ModuleDescriptor("flora.npk", 1, "zone", List.of("water_balance"), Set.of());
        }

        /** Per truck load: mill weight against bunches loaded; re-run by loads, tickets, bunch weights and reports. */
        @Bean
        ModuleDescriptor harvestTripV1() {
            return new ModuleDescriptor("harvest.trip", 1, "truck_load", List.of(), Set.of());
        }

        /** Per zone: bunches harvested against bunches loaded; re-run by loads, reports and the daily scheduler. */
        @Bean
        ModuleDescriptor harvestBlockV1() {
            return new ModuleDescriptor("harvest.block", 1, "zone", List.of(), Set.of());
        }

        /** Per aquaculture cohort: estimated weight, biomass and feed advice from newest sample + water check. */
        @Bean
        ModuleDescriptor aquaGrowthV1() {
            return new ModuleDescriptor("aqua.growth", 1, "aqua_cohort", List.of(), Set.of());
        }

        /** Per water unit: Emerson unionized ammonia (mg/L NH3-N), water limits and biomass density. */
        @Bean
        ModuleDescriptor aquaWaterQualityV1() {
            return new ModuleDescriptor("aqua.water_quality", 1, "water_unit", List.of(), Set.of());
        }

        /** Per batch: daily and cumulative Growing Degree Days (forward day-by-day cascade on temp edits). */
        @Bean
        ModuleDescriptor floraGddV1() {
            return new ModuleDescriptor("flora.gdd", 1, "batch", List.of(), Set.of("temp_c"));
        }

        /** Per zone: daily Vapor Pressure Deficit (FAO-56 eq. 17 or RH_mean fallback eq. 19). */
        @Bean
        ModuleDescriptor floraVpdV1() {
            return new ModuleDescriptor("flora.vpd", 1, "zone", List.of(), Set.of("temp_c", "rh_pct"));
        }

        /** Per zone: rolling-window microclimate risk index (advisory, non-diagnostic). */
        @Bean
        ModuleDescriptor floraDiseaseV1() {
            return new ModuleDescriptor("flora.disease", 1, "zone", List.of(), Set.of("leaf_wetness_pct", "temp_c"));
        }

        /** Per batch: FAO-33 multiplicative yield forecast (strict water_balance@2 transpiration only). */
        @Bean
        ModuleDescriptor floraYieldV1() {
            return new ModuleDescriptor("flora.yield", 1, "batch", List.of("water_balance"), Set.of());
        }

        /** Per hort_cycle: hydroponic EC@25°C, Stock A/B top-up & constant-volume drain-and-replace advice. */
        @Bean
        ModuleDescriptor floraHydroSolutionV1() {
            return new ModuleDescriptor("flora.hydro_solution", 1, "hort_cycle", List.of(), Set.of());
        }

        /** Per lot: carcass yield, mass-balance check and 3-way predicted/actual/accepted comparison. */
        @Bean
        ModuleDescriptor meatCarcassV1() {
            return new ModuleDescriptor("meat.carcass", 1, "lot", List.of(), Set.of());
        }

        /** Per cold room: transmission, psychrometric infiltration, product pull-down and capacity checks. */
        @Bean
        ModuleDescriptor coldHeatLoadV1() {
            return new ModuleDescriptor("cold.heat_load", 1, "cold_room", List.of(), Set.of());
        }

        /** Per cold room: MKT, scheduled defrost suppression, humidity/door/aging checks and daily shrink. */
        @Bean
        ModuleDescriptor coldStorageV1() {
            return new ModuleDescriptor("cold.storage", 1, "cold_room", List.of(),
                    Set.of("temp_c", "rh_pct", "door_open"));
        }

        /** Per cold room: daily mass-day energy + maintenance + labor cost allocation across active lots. */
        @Bean
        ModuleDescriptor coldUnitCostV1() {
            return new ModuleDescriptor("cold.unit_cost", 1, "cold_room", List.of(), Set.of());
        }

        /** Per fertilizer_batch: scientific compost nutrient, C:N, moisture and thermophilic QA balance. */
        @Bean
        ModuleDescriptor circularCompostV1() {
            return new ModuleDescriptor("circular.compost", 1, "fertilizer_batch", List.of(), Set.of());
        }

        /** Per production unit (batch/herd/lot/aqua_cohort): unit cost, break-even floor price and margin. */
        @Bean
        ModuleDescriptor costingBatchV1() {
            return new ModuleDescriptor("costing.batch", 1, "batch", List.of(), Set.of());
        }
    }
}
