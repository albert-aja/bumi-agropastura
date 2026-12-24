package com.bumi.agropastura.simulator;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Scenario definition (mapped from YAML by {@link ScenarioLoader}). Event from/to are local date-times in {@code timezone}. */
public record ScenarioSpec(String name, long seed, LocalDate start, int days, String timezone,
                           List<DeviceSpec> devices, List<EventSpec> events, boolean farm) {

    public ScenarioSpec(String name, long seed, LocalDate start, int days, String timezone,
                        List<DeviceSpec> devices, List<EventSpec> events) {
        this(name, seed, start, days, timezone, devices, events, false);
    }

    public record DeviceSpec(String serial, String key, String type, Map<String, Object> params) {
    }

    public record EventSpec(String type, String device, String from, String to, double magnitude) {
    }
}
