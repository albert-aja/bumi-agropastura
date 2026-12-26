package com.bumi.agropastura.fire;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class HotspotSyncTest extends FireTestBase {

    @Autowired HotspotSyncService service;

    private static final Instant SEEN = NOW.minusSeconds(3_600);

    private int stored() {
        return jdbc.queryForObject("select count(*) from fire_hotspots where farm_id = ?", Integer.class,
                farm.getId());
    }

    private Map<String, Object> status(java.util.UUID farmId) {
        return jdbc.queryForMap("select * from fire_sync_status where farm_id = ?", farmId);
    }

    @Test
    void storesOnlyInsideTheRadius() {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 5, "nominal", SEEN), spot(SNPP, 15, "nominal", SEEN)));
        service.sync(farm.getId());
        assertEquals(1, stored());
        assertEquals("ok", status(farm.getId()).get("last_status"));
    }

    @Test
    void sameDetectionTwiceIsOneRow() {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 3, "nominal", SEEN)));
        service.sync(farm.getId());
        service.sync(farm.getId());
        assertEquals(1, stored());
    }

    @Test
    void lowConfidenceIsStoredWithoutAlert() {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 3, "low", SEEN)));
        service.sync(farm.getId());
        assertEquals(1, stored());
        assertTrue(alerts(farm, HotspotSyncService.CODE).isEmpty());
    }

    @Test
    void twoSyncsInADayGiveOneAlert() {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 3, "nominal", SEEN)));
        service.sync(farm.getId());
        clock.now = NOW.plusSeconds(3 * 3_600);
        firms.bySource.put(NOAA20, List.of(spot(NOAA20, 4, "high", NOW.plusSeconds(3_600))));
        service.sync(farm.getId());
        var raised = alerts(farm, HotspotSyncService.CODE);
        assertEquals(1, raised.size());
        assertEquals("CRITICAL", raised.get(0).get("severity"));
        assertEquals(2, jdbc.queryForObject("select (details->>'count')::int from anomaly_alerts where id = ?",
                Integer.class, raised.get(0).get("id")));
    }

    @Test
    void oneFailingSourceKeepsTheOthers() {
        firms.failing.add(SNPP);
        firms.bySource.put(NOAA20, List.of(spot(NOAA20, 3, "nominal", SEEN)));
        service.sync(farm.getId());
        assertEquals(1, stored());
        var s = status(farm.getId());
        assertEquals("failed", s.get("last_status"));
        assertNotNull(s.get("last_fetched_at"));
        assertTrue(s.get("last_error").toString().contains(SNPP));
    }

    @Test
    void allFailingLeavesLastFetchedAt() {
        service.sync(farm.getId());
        Object before = status(farm.getId()).get("last_fetched_at");
        assertNotNull(before);
        clock.now = NOW.plusSeconds(3_600);
        firms.failing.addAll(Set.of(SNPP, NOAA20, NOAA21));
        service.sync(farm.getId());
        var s = status(farm.getId());
        assertEquals("failed", s.get("last_status"));
        assertEquals(before, s.get("last_fetched_at"));
    }

    @Test
    void noCoordinatesIsSkipped() {
        service.sync(bare.getId());
        assertEquals("skipped_no_coords", status(bare.getId()).get("last_status"));
    }

    @Test
    void noKeyIsSkipped() {
        firms.configured = false;
        service.sync(farm.getId());
        assertEquals("skipped_no_key", status(farm.getId()).get("last_status"));
        assertNull(status(farm.getId()).get("last_fetched_at"));
    }

    @Test
    void laterFartherSpotKeepsNearestKm() {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 1, "nominal", SEEN)));
        service.sync(farm.getId());
        clock.now = NOW.plusSeconds(3 * 3_600);
        firms.bySource.put(SNPP, List.of(spot(SNPP, 8, "nominal", NOW.plusSeconds(3_600))));
        service.sync(farm.getId());
        var raised = alerts(farm, HotspotSyncService.CODE);
        assertEquals(1, raised.size());
        assertEquals(1, jdbc.queryForObject("select (details->>'nearestKm')::int from anomaly_alerts where id = ?",
                Integer.class, raised.get(0).get("id")));
        assertEquals(2, jdbc.queryForObject("select (details->>'count')::int from anomaly_alerts where id = ?",
                Integer.class, raised.get(0).get("id")));
    }

    @Test
    void storedRowRecordsWhenItWasFirstSeen() {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 3, "nominal", SEEN)));
        service.sync(farm.getId());
        assertEquals(NOW, jdbc.queryForObject("select created_at from fire_hotspots where farm_id = ?",
                OffsetDateTime.class, farm.getId()).toInstant());
    }
}
