package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.SimPosition;
import com.bumi.agropastura.simulator.farm.Mover;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

/**
 * A grazing cow: it wanders with its herd inside a square paddock and lies almost still from 19:00 to 05:00.
 * Parameters: lat, lon (paddock centre), half_m (half the side), herd_seed (shared by the herd).
 */
public final class CollarSensor implements Mover {

    private static final double DAY_START_H = 5, AWAKE_S = 14 * 3600, NIGHT_SPEED = 0.05, ESCAPE_M = 40;

    private final double lat, lon, half;
    private final long herd, seed;
    private final ZoneId zone;

    public CollarSensor(Map<String, Object> params, long seed, ZoneId zone) {
        this.lat = Gps.param(params, "lat");
        this.lon = Gps.param(params, "lon");
        this.half = Gps.param(params, "half_m");
        this.herd = (long) Gps.param(params, "herd_seed");
        this.seed = seed;
        this.zone = zone;
    }

    @Override
    public SimPosition position(Instant ts, Escape escape) {
        double t = activeSeconds(ts);
        double scale = Math.min(1, half / 50);   // the amplitudes below fit a 100 m paddock
        double east = scale * (Gps.wave(herd + 1, t, 18, 1380) + Gps.wave(herd + 2, t, 4, 3000)
                + Gps.wave(seed + 1, t, 6, 420) + Gps.wave(seed + 2, t, 2, 900));
        double north = scale * (Gps.wave(herd + 3, t, 18, 1740) + Gps.wave(herd + 4, t, 4, 2600)
                + Gps.wave(seed + 3, t, 6, 480) + Gps.wave(seed + 4, t, 2, 1100));
        if (escape != null && !ts.isBefore(escape.from()) && ts.isBefore(escape.to())) {
            // walk out east over a quarter of the window, stay, walk back over the last quarter
            double p = (ts.getEpochSecond() - escape.from().getEpochSecond())
                    / (double) (escape.to().getEpochSecond() - escape.from().getEpochSecond());
            double ramp = Math.min(1, 4 * Math.min(p, 1 - p));
            east += ramp * (half + ESCAPE_M - east);
        }
        return Gps.fix(lat, lon, east, north, seed, ts);
    }

    /** Time as the cow moves through it: nights pass twenty times slower, without a jump at dusk or dawn. */
    private double activeSeconds(Instant ts) {
        long local = ts.getEpochSecond() + zone.getRules().getOffset(ts).getTotalSeconds() - (long) (DAY_START_H * 3600);
        long day = Math.floorDiv(local, 86_400);
        double inDay = Math.floorMod(local, 86_400);
        double perDay = AWAKE_S + (86_400 - AWAKE_S) * NIGHT_SPEED;
        return day * perDay + (inDay < AWAKE_S ? inDay : AWAKE_S + (inDay - AWAKE_S) * NIGHT_SPEED);
    }
}
