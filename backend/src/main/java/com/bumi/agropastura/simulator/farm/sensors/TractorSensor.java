package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.SimPosition;
import com.bumi.agropastura.simulator.farm.Mover;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;

/**
 * A tractor: parked at the shed, out 07:00-11:00 and 13:00-16:00, driving a field up and down in rows.
 * Parameters: shed_lat, shed_lon, field_lat, field_lon (centre), width_m, height_m.
 */
public final class TractorSensor implements Mover {

    private static final double SPEED_M_S = 2, ROW_M = 6, TRANSIT_S = 300;
    private static final int[][] SHIFTS_H = {{7, 11}, {13, 16}};

    private final double shedLat, shedLon, fieldLat, fieldLon, width, height;
    private final long seed;
    private final ZoneId zone;

    public TractorSensor(Map<String, Object> params, long seed, ZoneId zone) {
        this.shedLat = Gps.param(params, "shed_lat");
        this.shedLon = Gps.param(params, "shed_lon");
        this.fieldLat = Gps.param(params, "field_lat");
        this.fieldLon = Gps.param(params, "field_lon");
        this.width = Gps.param(params, "width_m");
        this.height = Gps.param(params, "height_m");
        this.seed = seed;
        this.zone = zone;
    }

    @Override
    public SimPosition position(Instant ts, Escape escape) {
        int now = LocalTime.ofInstant(ts, zone).toSecondOfDay();
        double east = 0, north = 0;   // metres from the shed
        for (int[] shift : SHIFTS_H) {
            double in = now - shift[0] * 3600.0, length = (shift[1] - shift[0]) * 3600.0;
            if (in < 0 || in >= length) continue;
            double[] p;
            double out = 1;   // share of the way from the shed to the field
            if (in < TRANSIT_S) {
                p = row(0);
                out = in / TRANSIT_S;
            } else if (in >= length - TRANSIT_S) {
                p = row((length - 2 * TRANSIT_S) * SPEED_M_S);
                out = (length - in) / TRANSIT_S;
            } else {
                p = row((in - TRANSIT_S) * SPEED_M_S);
            }
            east = out * p[0];
            north = out * p[1];
        }
        return Gps.fix(shedLat, shedLon, east, north, seed, ts);
    }

    /** Metres east and north of the shed after driving {@code driven} metres of rows from the south-west corner. */
    private double[] row(double driven) {
        int rows = (int) (height / ROW_M) + 1;
        long pass = (long) (driven / width);
        double along = driven - pass * width;
        double x = pass % 2 == 0 ? along : width - along;
        long r = pass % (2L * rows);
        double y = (r < rows ? r : 2L * rows - 1 - r) * ROW_M;   // to the far side, then back
        return new double[]{Gps.east(fieldLon, shedLon, shedLat) - width / 2 + x,
                Gps.north(fieldLat, shedLat) - height / 2 + y};
    }
}
