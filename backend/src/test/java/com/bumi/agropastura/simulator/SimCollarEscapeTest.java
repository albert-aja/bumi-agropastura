package com.bumi.agropastura.simulator;

import com.bumi.agropastura.simulator.farm.FarmEngine;
import com.bumi.agropastura.simulator.farm.VirtualDevice;
import com.bumi.agropastura.simulator.farm.World;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the {@code --escape=SIM-COL-01} scenario end-to-end on the simulator side:
 * armed inside window -> sustained outside window (>5m beyond 50m paddock) -> return inside,
 * plus exact JSON serialization (including null accuracyM preservation).
 */
class SimCollarEscapeTest {

    private static final double PADDOCK_LAT = -6.913443;
    private static final double PADDOCK_LON = 107.607491;
    private static final double HALF_M = 50.0;
    private static final double MIN_MARGIN_M = 5.0;

    @Test
    void escapeSimCol01ArmsExitsAndReturnsToPaddock() {
        ScenarioSpec base = ScenarioLoader.load("sim/scenarios/full_farm.yaml");
        Instant now = Instant.parse("2026-12-25T03:00:00Z"); // 10:00 local Asia/Jakarta
        ScenarioSpec escaped = SimulatorMain.withEscape(base, "SIM-COL-01", now);

        VirtualDevice collar = FarmEngine.devices(escaped, 0.0).stream()
                .filter(d -> d.serial().equals("SIM-COL-01"))
                .findFirst().orElseThrow();
        World world = FarmEngine.world(escaped);

        List<SimReading> fixes = new ArrayList<>();
        // 0..4m: armed inside; 5..24m: escape window; 25..30m: back inside
        for (int min = 0; min <= 30; min++) {
            Instant ts = now.plusSeconds(min * 60L);
            collar.tick(ts, world).stream()
                    .filter(r -> r.position() != null)
                    .forEach(fixes::add);
        }

        assertThat(fixes).hasSize(31);
        long armedInside = fixes.subList(0, 5).stream()
                .filter(f -> eastOffsetM(f.position().lon()) <= HALF_M + MIN_MARGIN_M)
                .count();
        assertThat(armedInside).isGreaterThanOrEqualTo(3);

        // Peak escape (minutes 10..20 = p in [0.25, 0.75]): outside paddock beyond margin
        long clearlyOutside = fixes.subList(10, 21).stream()
                .filter(f -> eastOffsetM(f.position().lon()) > HALF_M + MIN_MARGIN_M)
                .count();
        assertThat(clearlyOutside).isGreaterThanOrEqualTo(3);

        // After escape window (minutes 26..30): back inside
        long backInside = fixes.subList(26, 31).stream()
                .filter(f -> eastOffsetM(f.position().lon()) <= HALF_M + MIN_MARGIN_M)
                .count();
        assertThat(backInside).isGreaterThanOrEqualTo(3);

        // Last collar position captured for state persistence
        assertThat(collar.lastPosition()).isNotNull();
        assertThat(collar.lastPosition().ts()).isEqualTo(now.plusSeconds(30 * 60L));

        // JSON serialization preserves null accuracyM without coercing to 0
        SimReading missingAccuracy = new SimReading("SIM-COL-01", "position", now, null, null, 0, now,
                new SimPosition(PADDOCK_LAT, PADDOCK_LON, null));
        String json = HttpIngestSink.positionsBody(List.of(missingAccuracy));
        assertThat(json).contains("\"accuracyM\":null");
        assertThat(json).contains("\"deviceSerial\":\"SIM-COL-01\"");
    }

    private static double eastOffsetM(double lon) {
        return Math.abs(lon - PADDOCK_LON) * 111_320.0 * Math.cos(Math.toRadians(PADDOCK_LAT));
    }
}

