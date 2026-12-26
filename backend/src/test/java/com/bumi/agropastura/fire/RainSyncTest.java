package com.bumi.agropastura.fire;

import com.bumi.agropastura.entity.Zone;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class RainSyncTest extends FireTestBase {

    @Autowired RainSyncService service;

    private void dryHistory(int dryDays) {
        for (int i = 1; i <= dryDays; i++) rain.days.put(TODAY.minusDays(i), 0.0);
        rain.days.put(TODAY.minusDays(dryDays + 1), 30.0);
    }

    @Test
    void backfillsSixtyDaysThenOnlyAFew() {
        dryHistory(2);
        service.sync(farm.getId());
        clock.now = NOW.plusSeconds(86_400);
        service.sync(farm.getId());
        assertEquals(List.of(60, 3), rain.asked);
    }

    @Test
    void storedYesterdayIsNotAskedAgain() {
        dryHistory(2);
        service.sync(farm.getId());
        service.sync(farm.getId());
        assertEquals(1, rain.asked.size());
        assertEquals(2, service.dryDays(farm.getId()).days());
    }

    @Test
    void measuredRainMakesTheDayWet() {
        dryHistory(5);
        reading(zone(farm, "Z1"), TODAY.minusDays(3), "4.0");
        service.sync(farm.getId());
        assertEquals(new DryDayCounter.DryDays(2, false, "normal"), service.dryDays(farm.getId()));
    }

    @Test
    void measuredZeroCountsOnAFarmWithoutCoordinates() {
        Zone z = zone(bare, "Z1");
        reading(z, TODAY.minusDays(1), "0");
        reading(z, TODAY.minusDays(2), "0");
        service.sync(bare.getId());
        assertEquals(new DryDayCounter.DryDays(2, true, "normal"), service.dryDays(bare.getId()));
        assertTrue(rain.asked.isEmpty());
    }

    @Test
    void highSpellRaisesOneAlertAndRainResolvesIt() {
        dryHistory(14);
        service.sync(farm.getId());
        service.sync(farm.getId());
        var raised = alerts(farm, "FIRE_DRY_SPELL");
        assertEquals(1, raised.size());
        assertEquals("WARNING", raised.get(0).get("severity"));
        assertNull(raised.get(0).get("zone_id"));

        clock.now = NOW.plusSeconds(86_400);
        rain.days.put(TODAY, 12.0);
        service.sync(farm.getId());
        assertEquals("RESOLVED", alerts(farm, "FIRE_DRY_SPELL").get(0).get("status"));
    }

    @Test
    void anAlertClosedByHandStaysClosedForTheSameSpell() {
        dryHistory(14);
        service.sync(farm.getId());
        var id = alerts(farm, "FIRE_DRY_SPELL").get(0).get("id");
        jdbc.update("insert into alert_transitions (alert_id, from_status, to_status, actor_type, reason)"
                + " values (?, 'OPEN', 'RESOLVED', 'system', 'closed in test')", id);
        service.sync(farm.getId());
        assertEquals(1, alerts(farm, "FIRE_DRY_SPELL").size());
    }
}
