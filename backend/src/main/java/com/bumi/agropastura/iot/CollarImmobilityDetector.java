package com.bumi.agropastura.iot;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Computes prolonged collar immobility / dropped-collar operational cues from append-only GPS fixes.
 * Strictly non-diagnostic: never implies veterinary or clinical conclusions, and never mutates stored fixes.
 */
public final class CollarImmobilityDetector {

    public static final int DEFAULT_THRESHOLD_MINUTES = 120;
    public static final double DEFAULT_JITTER_RADIUS_M = 8.0;
    private static final double EARTH_RADIUS_M = 6_371_000.0;

    public record TimedFix(OffsetDateTime ts, double lat, double lon, Double accuracyM, String source) {}

    public record ImmobilityState(
            boolean immobile,
            Long stationaryMinutes,
            OffsetDateTime lastKnownFixAt,
            Double lastLat,
            Double lastLon,
            Double accuracyM,
            String source
    ) {
        public static ImmobilityState empty() {
            return new ImmobilityState(false, null, null, null, null, null, null);
        }
    }

    private CollarImmobilityDetector() {}

    /**
     * Evaluates recent fixes ordered NEWEST-FIRST for one tracker.
     * Any fix beyond {@code jitterRadiusM} from the latest anchor fix resets the stationary window.
     */
    public static ImmobilityState evaluate(
            boolean isAnimalCollar,
            List<TimedFix> newestFirst,
            int thresholdMinutes,
            double jitterRadiusM
    ) {
        if (newestFirst == null || newestFirst.isEmpty()) {
            return ImmobilityState.empty();
        }
        TimedFix anchor = newestFirst.get(0);
        if (!isAnimalCollar) {
            return new ImmobilityState(false, null, anchor.ts(), anchor.lat(), anchor.lon(),
                    anchor.accuracyM(), anchor.source());
        }
        OffsetDateTime stationarySince = anchor.ts();
        for (int i = 1; i < newestFirst.size(); i++) {
            TimedFix fix = newestFirst.get(i);
            if (distanceMeters(anchor.lat(), anchor.lon(), fix.lat(), fix.lon()) <= jitterRadiusM) {
                if (fix.ts().isBefore(stationarySince)) {
                    stationarySince = fix.ts();
                }
            } else {
                break;
            }
        }
        long minutes = Math.max(0L, Duration.between(stationarySince, anchor.ts()).toMinutes());
        boolean immobile = minutes >= thresholdMinutes;
        return new ImmobilityState(
                immobile,
                minutes,
                anchor.ts(),
                anchor.lat(),
                anchor.lon(),
                anchor.accuracyM(),
                anchor.source()
        );
    }

    /** Haversine surface distance in meters. */
    public static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }
}
