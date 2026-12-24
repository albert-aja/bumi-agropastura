package com.bumi.agropastura.simulator.farm;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.SplittableRandom;

/** The shared farm every sensor reads from. Pure in (seed, t): restarts and call order change nothing. */
public final class World {
    private static final int SLOT_S = 300;

    private final long seed;
    private final ZoneId zone;
    private final double rainP;

    public World(long seed, ZoneId zone, double rainProbabilityPerDay) {
        this.seed = seed;
        this.zone = zone;
        this.rainP = rainProbabilityPerDay;
    }

    /** rainMm is the rain in the 5-minute slot containing t. */
    public record Weather(double tempC, double rhPct, double rainMm, double windMs, double windDirDeg,
                          double solarWm2, double leafWetPct) {}

    public Weather weather(Instant t) {
        ZonedDateTime local = t.atZone(zone);
        double h = local.toLocalTime().toSecondOfDay() / 3600.0;
        long slot = Math.floorDiv(t.getEpochSecond(), SLOT_S);
        SplittableRandom r = random(slot, 1);
        double rain = rain(local, slot);
        double warmth = (1 - Math.cos(Math.PI * phase(h))) / 2;
        double temp = 23 + 9 * warmth + r.nextDouble(-0.3, 0.3) - (rain > 0 ? 2 : 0);
        double rh = 95 - 35 * warmth;
        if (rain > 0) rh = Math.max(rh, 92);
        double wind = Math.max(0, 1 + 3 * warmth + r.nextDouble(-0.8, 0.8));
        double dir = Math.floorMod(random(Math.floorDiv(slot, 36), 2).nextInt(360) + r.nextInt(-15, 16), 360);
        double solar = h <= 6 || h >= 18 ? 0 : 950 * Math.sin(Math.PI * (h - 6) / 12) * (rain > 0 ? 0.3 : 1);
        return new Weather(temp, rh, rain, wind, dir, solar, rain > 0 || rh > 90 ? 90 : 10);
    }

    public boolean pumpOn(Instant t) {
        LocalTime lt = t.atZone(zone).toLocalTime();
        int m = lt.getHour() * 60 + lt.getMinute();
        return (m >= 360 && m < 420) || (m >= 1020 && m < 1065);
    }

    /** At most one shower of 1 to 3 hours per local day. */
    private double rain(ZonedDateTime local, long slot) {
        SplittableRandom day = random(local.toLocalDate().toEpochDay(), 3);
        if (day.nextDouble() >= rainP) return 0;
        int duration = day.nextInt(12, 37), start = day.nextInt(288 - duration);
        int slotOfDay = local.toLocalTime().toSecondOfDay() / SLOT_S;
        if (slotOfDay < start || slotOfDay >= start + duration) return 0;
        return 0.1 + random(slot, 4).nextDouble() * 4.9;
    }

    private SplittableRandom random(long key, int salt) {
        return new SplittableRandom(seed ^ (key * 0x9E3779B97F4A7C15L) ^ (salt * 0xC2B2AE3D27D4EB4FL));
    }

    /** 0 at 06:00 (coolest), 1 at 14:00: rises over 8 h, falls over 16 h. */
    private static double phase(double h) {
        if (h >= 6 && h <= 14) return (h - 6) / 8.0;
        double since = h > 14 ? h - 14 : h + 10;
        return 1 - since / 16.0;
    }
}
