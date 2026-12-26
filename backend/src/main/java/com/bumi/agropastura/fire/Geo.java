package com.bumi.agropastura.fire;

/** Small-distance helpers, good enough within a few hundred kilometres. */
final class Geo {

    private static final double EARTH_KM = 6371.0;
    private static final String[] POINTS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    private Geo() {
    }

    static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_KM * Math.asin(Math.sqrt(a));
    }

    /** Compass direction from the first point to the second. */
    static String bearing8(double lat1, double lon1, double lat2, double lon2) {
        double east = (lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2));
        double degrees = Math.toDegrees(Math.atan2(east, lat2 - lat1));
        return POINTS[(int) Math.floorMod(Math.round(degrees / 45), 8L)];
    }

    /** west, south, east, north around a point. */
    static double[] bbox(double lat, double lon, double km) {
        double dLat = Math.toDegrees(km / EARTH_KM);
        double dLon = dLat / Math.max(0.01, Math.cos(Math.toRadians(lat)));
        return new double[]{lon - dLon, lat - dLat, lon + dLon, lat + dLat};
    }
}
