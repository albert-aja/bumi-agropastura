package com.bumi.agropastura.fire;

import com.bumi.agropastura.entity.FarmMembership;
import com.bumi.agropastura.entity.OrganizationMembership;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class FireSettingsTest extends FireTestBase {

    @Autowired FireSettingsService service;
    @Autowired RainSyncService rainSync;
    @Autowired HotspotSyncService hotspots;

    private String url(UUID farmId) {
        return "/api/v1/farms/" + farmId + "/fire/settings";
    }

    private ResultActions get(UUID farmId, UUID user) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get(url(farmId)).with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    private ResultActions put(UUID farmId, UUID user, double radius, int watch, int high) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.put(url(farmId)).with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"radiusKm\":" + radius + ",\"watchDays\":" + watch + ",\"highDays\":" + high + "}"));
    }

    /** Organization field operator who manages the farm itself. */
    private UUID farmOnlyManager() {
        UUID user = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", user);
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(user); om.setRole("field_operator");
        orgMembers.insert(om);
        FarmMembership fm = new FarmMembership();
        fm.setFarmId(farm.getId()); fm.setUserId(user); fm.setRole("manager");
        farmMembers.insert(fm);
        return user;
    }

    private void dryHistory(int dryDays, boolean knownStart) {
        for (int i = 1; i <= dryDays; i++) rain.days.put(TODAY.minusDays(i), 0.0);
        if (knownStart) rain.days.put(TODAY.minusDays(dryDays + 1), 30.0);
    }

    @Test
    void noRowGivesDefaults() throws Exception {
        assertEquals(new FireSettingsService.FireSettings(10, 7, 14), service.forFarm(farm.getId()));
        get(farm.getId(), user("field_operator")).andExpect(status().isOk())
                .andExpect(jsonPath("$.radiusKm").value(10.0))
                .andExpect(jsonPath("$.watchDays").value(7))
                .andExpect(jsonPath("$.highDays").value(14))
                .andExpect(jsonPath("$.isDefault").value(true))
                .andExpect(jsonPath("$.canEdit").value(false))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()));
    }

    @Test
    void organizationsKeepSeparateValues() throws Exception {
        UUID manager = user("manager");
        put(farm.getId(), manager, 5, 3, 9).andExpect(status().isOk())
                .andExpect(jsonPath("$.isDefault").value(false))
                .andExpect(jsonPath("$.canEdit").value(true));
        assertEquals(new FireSettingsService.FireSettings(5, 3, 9), service.forFarm(bare.getId()));
        assertEquals(FireSettingsService.DEFAULTS, service.forFarm(foreign.getId()));
        get(farm.getId(), manager).andExpect(jsonPath("$.radiusKm").value(5.0))
                .andExpect(jsonPath("$.updatedAt").value(notNullValue()));
    }

    @Test
    void badValuesAre400() throws Exception {
        UUID manager = user("manager");
        put(farm.getId(), manager, 10, 7, 7).andExpect(status().isBadRequest());
        put(farm.getId(), manager, 10, 9, 7).andExpect(status().isBadRequest());
        put(farm.getId(), manager, 0.5, 7, 14).andExpect(status().isBadRequest());
        put(farm.getId(), manager, 51, 7, 14).andExpect(status().isBadRequest());
        assertEquals(FireSettingsService.DEFAULTS, service.forFarm(farm.getId()));
    }

    @Test
    void farmManagerWhoIsOrganizationFieldOperatorCannotEdit() throws Exception {
        UUID user = farmOnlyManager();
        get(farm.getId(), user).andExpect(status().isOk()).andExpect(jsonPath("$.canEdit").value(false));
        put(farm.getId(), user, 5, 3, 9).andExpect(status().isForbidden());
        assertEquals(FireSettingsService.DEFAULTS, service.forFarm(farm.getId()));
    }

    @Test
    void smallerRadiusHidesAStoredFartherSpot() throws Exception {
        UUID manager = user("manager");
        firms.bySource.put(SNPP, List.of(spot(SNPP, 8, "high", NOW.minusSeconds(3_600))));
        hotspots.sync(farm.getId());
        String summary = "/api/v1/farms/" + farm.getId() + "/fire/summary";
        mvc.perform(MockMvcRequestBuilders.get(summary).with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(jsonPath("$.hotspots", hasSize(1)));
        put(farm.getId(), manager, 5, 7, 14).andExpect(status().isOk());
        mvc.perform(MockMvcRequestBuilders.get(summary).with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(jsonPath("$.hotspots", hasSize(0)))
                .andExpect(jsonPath("$.radiusKm").value(5.0));
    }

    @Test
    void largerRadiusStoresAFartherSpotOnTheNextSync() throws Exception {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 15, "high", NOW.minusSeconds(3_600))));
        hotspots.sync(farm.getId());
        assertEquals(0, jdbc.queryForObject("select count(*) from fire_hotspots where farm_id = ?", Integer.class,
                farm.getId()));
        put(farm.getId(), user("manager"), 20, 7, 14).andExpect(status().isOk());
        hotspots.sync(farm.getId());
        assertEquals(1, jdbc.queryForObject("select count(*) from fire_hotspots where farm_id = ?", Integer.class,
                farm.getId()));
    }

    @Test
    void raisingHighAboveAKnownSpellResolvesTheAlert() throws Exception {
        dryHistory(14, true);
        rainSync.sync(farm.getId());
        assertEquals("OPEN", alerts(farm, "FIRE_DRY_SPELL").get(0).get("status"));
        put(farm.getId(), user("manager"), 10, 7, 20).andExpect(status().isOk());
        assertEquals("RESOLVED", alerts(farm, "FIRE_DRY_SPELL").get(0).get("status"));
        assertEquals("watch", rainSync.dryDays(farm.getId()).level());
    }

    @Test
    void raisingHighAboveAnAtLeastSpellLeavesTheAlertOpen() throws Exception {
        dryHistory(14, false);
        rainSync.sync(farm.getId());
        assertTrue(rainSync.dryDays(farm.getId()).atLeast());
        assertEquals("OPEN", alerts(farm, "FIRE_DRY_SPELL").get(0).get("status"));
        put(farm.getId(), user("manager"), 10, 7, 20).andExpect(status().isOk());
        assertEquals("OPEN", alerts(farm, "FIRE_DRY_SPELL").get(0).get("status"));
    }
}
