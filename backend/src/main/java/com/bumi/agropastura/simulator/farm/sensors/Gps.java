package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.SimPosition;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.util.Map;
import java.util.SplittableRandom;

/** Flat-earth metres around a point, plus the receiver's noise. Good for a farm, not for a continent. */
final class Gps {

    private static final double M_PER_DEGREE = 111_320, NOISE_M = 1.5;

    private Gps() {
    }

    static double param(Map<String, Object> params, String name) {
        if (!params.containsKey(name)) throw new IllegalArgumentException("tracker needs the parameter " + name);
        return GenContext.num(params, name, 0);
    }

    /** A slow wander in [-amplitude, amplitude], different for every seed. */
    static double wave(long seed, double seconds, double amplitude, double periodS) {
        return amplitude * Math.sin(2 * Math.PI * (seconds / periodS + new SplittableRandom(seed).nextDouble()));
    }

    /** The fix reported at {@code ts} for a tracker {@code east}, {@code north} metres from the origin. */
    static SimPosition fix(double lat, double lon, double east, double north, long seed, Instant ts) {
        SplittableRandom r = new SplittableRandom(seed ^ (ts.getEpochSecond() * 0x9E3779B97F4A7C15L));
        double n = north + r.nextDouble(-NOISE_M, NOISE_M), e = east + r.nextDouble(-NOISE_M, NOISE_M);
        return new SimPosition(round(lat + n / M_PER_DEGREE, 1e7),
                round(lon + e / (M_PER_DEGREE * Math.cos(Math.toRadians(lat))), 1e7), round(r.nextDouble(3, 5), 10));
    }

    static double east(double lon, double originLon, double originLat) {
        return (lon - originLon) * M_PER_DEGREE * Math.cos(Math.toRadians(originLat));
    }

    static double north(double lat, double originLat) {
        return (lat - originLat) * M_PER_DEGREE;
    }

    private static double round(double v, double scale) {
        return Math.round(v * scale) / scale;
    }
}
