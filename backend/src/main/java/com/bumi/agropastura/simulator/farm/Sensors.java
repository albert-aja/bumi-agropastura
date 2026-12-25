package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.farm.sensors.*;

import java.time.ZoneId;
import java.util.Map;

/** Linked sensor types have their own code; every other type is described by its file alone. */
public final class Sensors {
    private Sensors() {
    }

    public static Sensor create(DeviceType type, Map<String, Object> params, long seed, ZoneId zone) {
        return switch (type.code()) {
            case "WEATHER_STATION" -> new WeatherSensor();
            case "SOIL_PROBE" -> new SoilSensor(params, seed, zone);
            case "FLOW_METER" -> new FlowSensor(params, seed);
            case "RAIN_GAUGE" -> new RainGaugeSensor();
            case "PUMP_MONITOR" -> new PumpSensor(params, seed);
            case "TANK_LEVEL" -> new TankSensor(params);
            case "COLD_ROOM_SENSOR" -> new ColdRoomSensor(seed, zone);
            case "WIND_SENSOR" -> new WindSensor();
            case "SUNLIGHT_SENSOR" -> new SunlightSensor();
            case "ANIMAL_COLLAR" -> new CollarSensor(params, seed, zone);
            case "TRACTOR_TRACKER" -> new TractorSensor(params, seed, zone);
            default -> new RecipeSensor(type, seed, zone);
        };
    }
}
